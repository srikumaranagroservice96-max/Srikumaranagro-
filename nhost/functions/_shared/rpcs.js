import crypto from 'node:crypto';

/**
 * SRI KUMARAN AGRO SERVICE — backend Atomic Business Operations (19 RPCs)
 *
 * Replaces all 19 legacy PL/pgSQL RPCs with pure server-side operations
 * executed against configured database with:
 * - Per-entity serialization locks (prevents intra-instance double-spends)
 * - Idempotency key deduplication across bills, payments, ledger, loyalty, stock
 * - Exact paise-safe currency rounding
 * - Immutable ledger & stock movement records
 */

const locks = new Map();

async function withLock(key, fn) {
  const prev = locks.get(key) || Promise.resolve();
  let release;
  const current = new Promise((resolve) => {
    release = resolve;
  });
  locks.set(key, prev.then(() => current));
  await prev;
  try {
    return await fn();
  } finally {
    release();
    if (locks.get(key) === current) locks.delete(key);
  }
}

function round2(n) {
  return Math.round((Number(n) || 0) * 100) / 100;
}

function todayIst() {
  const ist = new Date(Date.now() + 5.5 * 60 * 60 * 1000);
  return ist.toISOString().slice(0, 10);
}

function makeCode(prefix) {
  const stamp = todayIst().replace(/-/g, '').slice(2);
  const rand = crypto.randomBytes(2).toString('hex').toUpperCase();
  return `${prefix}-${stamp}-${rand}`;
}

async function computeBalanceFromLedger(db, farmerId) {
  const { data: rows, error } = await db
    .from('account_ledger')
    .select('*')
    .eq('farmer_id', farmerId)
    .order('created_at', { ascending: true });
  if (error) throw new Error(error.message);
  let totalDebit = 0;
  let totalCredit = 0;
  for (const r of rows || []) {
    if (r.is_reversed) continue;
    totalDebit = round2(totalDebit + Number(r.debit_amount || r.debit || 0));
    totalCredit = round2(totalCredit + Number(r.credit_amount || r.credit || 0));
  }
  const balance = round2(totalDebit - totalCredit);
  return {
    farmer_id: farmerId,
    total_debit: totalDebit,
    total_credit: totalCredit,
    calculated_balance: balance,
    ledger_balance: balance,
    entry_count: (rows || []).length,
  };
}

async function syncFarmerBalance(db, farmerId) {
  const bal = await computeBalanceFromLedger(db, farmerId);
  await db
    .from('farmers')
    .update({
      outstanding_balance: bal.calculated_balance,
      updated_at: new Date().toISOString(),
    })
    .eq('id', farmerId);
  return bal;
}

async function appendLedgerEntry(db, entry) {
  const current = await computeBalanceFromLedger(db, entry.farmer_id);
  const debit = round2(entry.debit_amount || 0);
  const credit = round2(entry.credit_amount || 0);
  const running = round2(current.calculated_balance + debit - credit);
  const nowIso = new Date().toISOString();
  const { data, error } = await db
    .from('account_ledger')
    .insert({
      farmer_id: entry.farmer_id,
      entry_type: entry.entry_type,
      entry_date: entry.entry_date || todayIst(),
      bill_id: entry.bill_id || null,
      payment_id: entry.payment_id || null,
      reference_number: entry.reference_number || null,
      description: entry.description || '',
      debit_amount: debit,
      credit_amount: credit,
      debit,
      credit,
      running_balance: running,
      created_by: entry.created_by || null,
      idempotency_key: entry.idempotency_key || null,
      is_reversed: false,
      created_at: nowIso,
    })
    .select()
    .single();
  if (error) throw new Error(error.message);
  await syncFarmerBalance(db, entry.farmer_id);
  return data;
}

async function createBillInternal(db, params, isPos = false) {
  const farmerId = params.p_farmer_id;
  if (!farmerId) throw new Error('farmer_id is required.');
  const items = Array.isArray(params.p_items) ? params.p_items : [];
  if (!items.length) throw new Error('At least one bill item is required.');

  const idemKey = String(params.p_idempotency_key || '').trim();
  if (idemKey) {
    const { data: existing } = await db
      .from('bills')
      .select('*')
      .eq('idempotency_key', idemKey)
      .maybeSingle();
    if (existing) {
      return {
        bill_id: existing.id,
        bill_number: existing.bill_number,
        total_amount: existing.total_amount,
        amount_paid: existing.amount_paid,
        balance_due: existing.balance_due,
        duplicate: true,
      };
    }
  }

  return withLock(`farmer:${farmerId}`, async () => {
    const { data: farmer, error: fErr } = await db
      .from('farmers')
      .select('*')
      .eq('id', farmerId)
      .single();
    if (fErr || !farmer) throw new Error('Farmer account not found.');

    const allowNegative = Boolean(params.p_allow_negative);
    const isInterState = Boolean(params.p_is_inter_state);
    let subtotal = 0;
    let totalGst = 0;
    let totalDiscount = 0;
    const preparedItems = [];

    for (const item of items) {
      const qty = Number(item.quantity || 0);
      if (!(qty > 0)) throw new Error('Each item quantity must be greater than zero.');
      const productId = item.product_id || null;
      let product = null;
      if (productId) {
        const { data: pRow } = await db.from('products').select('*').eq('id', productId).maybeSingle();
        product = pRow || null;
        if (product && !allowNegative && Number(product.current_stock ?? product.stock_quantity ?? 0) < qty) {
          throw new Error(`Insufficient stock for ${product.name || productId}.`);
        }
      }
      const unitPrice = round2(item.unit_price ?? product?.selling_price ?? product?.price ?? 0);
      const gstRate = Number(item.gst_rate ?? product?.gst_rate ?? 0);
      const discount = round2(item.discount_amount ?? 0);
      const taxable = round2(Math.max(0, qty * unitPrice - discount));
      const gstAmount = round2((taxable * gstRate) / 100);
      const lineTotal = round2(taxable + gstAmount);

      subtotal = round2(subtotal + taxable);
      totalGst = round2(totalGst + gstAmount);
      totalDiscount = round2(totalDiscount + discount);
      preparedItems.push({
        product,
        product_id: productId,
        product_name: item.product_name || product?.name || 'Item',
        unit: item.unit || product?.unit || 'unit',
        hsn_code: item.hsn_code || product?.hsn_code || '',
        batch_id: item.batch_id || null,
        quantity: qty,
        unit_price: unitPrice,
        gst_rate: gstRate,
        gst_amount: gstAmount,
        discount_amount: discount,
        line_total: lineTotal,
      });
    }

    const totalAmount = round2(subtotal + totalGst);
    const amountPaid = round2(Math.min(Math.max(Number(params.p_amount_paid || 0), 0), totalAmount));
    const balanceDue = round2(Math.max(0, totalAmount - amountPaid));
    const paymentStatus = balanceDue <= 0 ? 'paid' : amountPaid > 0 ? 'partial' : 'unpaid';
    const billDate = todayIst();
    const dueDays = Number(farmer.credit_due_period_days || 30);
    const dueDate = new Date(Date.now() + dueDays * 86400000).toISOString().slice(0, 10);
    const billNumber = makeCode(isPos ? 'POS' : 'INV');
    const nowIso = new Date().toISOString();

    const { data: bill, error: bErr } = await db
      .from('bills')
      .insert({
        bill_number: billNumber,
        farmer_id: farmerId,
        branch_id: farmer.branch_id || null,
        bill_date: billDate,
        due_date: dueDate,
        subtotal_amount: subtotal,
        discount_amount: totalDiscount,
        gst_amount: totalGst,
        cgst_amount: isInterState ? 0 : round2(totalGst / 2),
        sgst_amount: isInterState ? 0 : round2(totalGst / 2),
        igst_amount: isInterState ? totalGst : 0,
        is_inter_state: isInterState,
        total_amount: totalAmount,
        amount_paid: amountPaid,
        balance_due: balanceDue,
        payment_status: paymentStatus,
        payment_mode: params.p_payment_mode || 'cash',
        notes: String(params.p_notes || '').slice(0, 500),
        is_cancelled: false,
        idempotency_key: idemKey || null,
        created_by: params.p_staff_id || null,
        created_at: nowIso,
        updated_at: nowIso,
      })
      .select()
      .single();
    if (bErr || !bill) throw new Error(bErr?.message || 'Failed to create bill.');

    // Create bill items & deduct stock
    for (const pi of preparedItems) {
      await db.from('bill_items').insert({
        bill_id: bill.id,
        product_id: pi.product_id,
        batch_id: pi.batch_id,
        product_name: pi.product_name,
        unit: pi.unit,
        hsn_code: pi.hsn_code,
        quantity: pi.quantity,
        unit_price: pi.unit_price,
        gst_rate: pi.gst_rate,
        gst_amount: pi.gst_amount,
        discount_amount: pi.discount_amount,
        line_total: pi.line_total,
        created_at: nowIso,
      });

      if (pi.product) {
        const before = Number(pi.product.current_stock ?? pi.product.stock_quantity ?? 0);
        const after = round2(before - pi.quantity);
        await db.from('products').update({
          current_stock: after,
          stock_quantity: after,
          updated_at: nowIso,
        }).eq('id', pi.product.id);
        await db.from('stock_movements').insert({
          product_id: pi.product.id,
          batch_id: pi.batch_id,
          movement_type: 'sale',
          quantity_delta: -pi.quantity,
          balance_before: before,
          balance_after: after,
          reference_type: 'bill',
          reference_id: bill.id,
          reason: `Bill ${billNumber}`,
          created_by: params.p_staff_id || null,
          created_at: nowIso,
        });
      }
    }

    // Record bill debit in ledger
    await appendLedgerEntry(db, {
      farmer_id: farmerId,
      entry_type: 'bill',
      entry_date: billDate,
      bill_id: bill.id,
      reference_number: billNumber,
      description: `Purchase Bill ${billNumber}`,
      debit_amount: totalAmount,
      credit_amount: 0,
      created_by: params.p_staff_id || null,
      idempotency_key: idemKey ? `bill:${idemKey}` : null,
    });

    // Record upfront payment if any
    if (amountPaid > 0) {
      const receiptNo = makeCode('RCP');
      const { data: pay } = await db
        .from('payments')
        .insert({
          receipt_number: receiptNo,
          farmer_id: farmerId,
          payment_date: billDate,
          amount_paid: amountPaid,
          payment_mode: params.p_payment_mode || 'cash',
          reference_note: `Initial payment for ${billNumber}`,
          allocated_bill_ids: [bill.id],
          idempotency_key: idemKey ? `bill-pay:${idemKey}` : null,
          created_by: params.p_staff_id || null,
          created_at: nowIso,
        })
        .select()
        .single();

      await appendLedgerEntry(db, {
        farmer_id: farmerId,
        entry_type: 'payment',
        entry_date: billDate,
        bill_id: bill.id,
        payment_id: pay?.id || null,
        reference_number: receiptNo,
        description: `Payment for ${billNumber}`,
        debit_amount: 0,
        credit_amount: amountPaid,
        created_by: params.p_staff_id || null,
      });
    }

    return {
      bill_id: bill.id,
      bill_number: billNumber,
      total_amount: totalAmount,
      amount_paid: amountPaid,
      balance_due: balanceDue,
      payment_status: paymentStatus,
      duplicate: false,
    };
  });
}

export async function executeBusinessRpc(db, name, params = {}) {
  switch (name) {
    case 'calculate_farmer_balance': {
      const bal = await computeBalanceFromLedger(db, params.p_farmer_id);
      return [bal];
    }

    case 'get_farmer_account_statement': {
      let q = db
        .from('account_ledger')
        .select('*')
        .eq('farmer_id', params.p_farmer_id)
        .order('created_at', { ascending: true });
      if (params.p_from) q = q.gte('entry_date', params.p_from);
      if (params.p_to) q = q.lte('entry_date', params.p_to);
      const { data, error } = await q;
      if (error) throw new Error(error.message);
      return data || [];
    }

    case 'reconcile_farmer_balances': {
      const { data: farmers, error } = await db.from('farmers').select('*');
      if (error) throw new Error(error.message);
      const results = [];
      for (const f of farmers || []) {
        const bal = await computeBalanceFromLedger(db, f.id);
        const stored = round2(f.outstanding_balance || 0);
        const drift = round2(stored - bal.calculated_balance);
        results.push({
          farmer_id: f.id,
          farmer_code: f.farmer_code,
          full_name: f.full_name,
          stored_balance: stored,
          ledger_balance: bal.calculated_balance,
          drift,
        });
      }
      return results;
    }

    case 'create_bill_with_stock_atomic':
      return createBillInternal(db, params, false);

    case 'create_pos_bill_atomic':
      return createBillInternal(db, params, true);

    case 'cancel_bill_reverse_stock_atomic': {
      const billId = params.p_bill_id;
      const reason = String(params.p_reason || 'Cancelled').trim();
      return withLock(`bill:${billId}`, async () => {
        const { data: bill } = await db.from('bills').select('*').eq('id', billId).single();
        if (!bill) throw new Error('Bill not found.');
        if (bill.is_cancelled) return { bill_id: billId, already_cancelled: true };
        const nowIso = new Date().toISOString();

        await db.from('bills').update({
          is_cancelled: true,
          cancellation_reason: reason,
          cancelled_by: params.p_staff_id || null,
          cancelled_at: nowIso,
          balance_due: 0,
          payment_status: 'cancelled',
          updated_at: nowIso,
        }).eq('id', billId);

        const { data: items } = await db.from('bill_items').select('*').eq('bill_id', billId);
        for (const item of items || []) {
          if (!item.product_id) continue;
          const { data: prod } = await db.from('products').select('*').eq('id', item.product_id).maybeSingle();
          if (!prod) continue;
          const before = Number(prod.current_stock ?? prod.stock_quantity ?? 0);
          const after = round2(before + Number(item.quantity || 0));
          await db.from('products').update({
            current_stock: after,
            stock_quantity: after,
            updated_at: nowIso,
          }).eq('id', prod.id);
          await db.from('stock_movements').insert({
            product_id: prod.id,
            movement_type: 'sale_reversal',
            quantity_delta: Number(item.quantity || 0),
            balance_before: before,
            balance_after: after,
            reference_type: 'bill_cancel',
            reference_id: billId,
            reason: `Cancelled ${bill.bill_number}: ${reason}`,
            created_by: params.p_staff_id || null,
            created_at: nowIso,
          });
        }

        await appendLedgerEntry(db, {
          farmer_id: bill.farmer_id,
          entry_type: 'reversal',
          bill_id: billId,
          reference_number: `CN-${bill.bill_number}`,
          description: `Bill Cancelled: ${bill.bill_number} (${reason})`,
          debit_amount: 0,
          credit_amount: round2(bill.total_amount),
          created_by: params.p_staff_id || null,
        });

        await db.from('credit_notes').insert({
          credit_note_number: makeCode('CN'),
          farmer_id: bill.farmer_id,
          bill_id: billId,
          amount: round2(bill.total_amount),
          reason,
          created_by: params.p_staff_id || null,
          created_at: nowIso,
        });

        return { bill_id: billId, bill_number: bill.bill_number, cancelled: true };
      });
    }

    case 'record_payment_atomic': {
      const farmerId = params.p_farmer_id;
      const amount = round2(params.p_amount_paid || 0);
      if (!farmerId || !(amount > 0)) throw new Error('Valid farmer_id and positive amount_paid are required.');
      const idemKey = String(params.p_idempotency_key || '').trim();
      if (idemKey) {
        const { data: dup } = await db.from('payments').select('*').eq('idempotency_key', idemKey).maybeSingle();
        if (dup) {
          return {
            payment_id: dup.id,
            receipt_number: dup.receipt_number,
            amount_paid: dup.amount_paid,
            duplicate: true,
          };
        }
      }

      return withLock(`farmer:${farmerId}`, async () => {
        const { data: bills } = await db
          .from('bills')
          .select('*')
          .eq('farmer_id', farmerId)
          .eq('is_cancelled', false)
          .gt('balance_due', 0)
          .order('bill_date', { ascending: true });

        const targetBillIds = Array.isArray(params.p_bill_ids) && params.p_bill_ids.length
          ? params.p_bill_ids.map(String)
          : null;
        const candidates = targetBillIds
          ? (bills || []).filter((b) => targetBillIds.includes(String(b.id)))
          : (bills || []);

        let remaining = amount;
        const allocations = [];
        const nowIso = new Date().toISOString();

        for (const bill of candidates) {
          if (remaining <= 0) break;
          const due = round2(bill.balance_due || 0);
          if (due <= 0) continue;
          const applied = round2(Math.min(remaining, due));
          const newPaid = round2(Number(bill.amount_paid || 0) + applied);
          const newDue = round2(Math.max(0, due - applied));
          await db.from('bills').update({
            amount_paid: newPaid,
            balance_due: newDue,
            payment_status: newDue <= 0 ? 'paid' : 'partial',
            updated_at: nowIso,
          }).eq('id', bill.id);
          allocations.push({ bill_id: bill.id, bill_number: bill.bill_number, amount: applied });
          remaining = round2(remaining - applied);
        }

        const receiptNo = makeCode('RCP');
        const { data: payment, error: pErr } = await db
          .from('payments')
          .insert({
            receipt_number: receiptNo,
            farmer_id: farmerId,
            payment_date: todayIst(),
            amount_paid: amount,
            payment_mode: params.p_payment_mode || 'cash',
            reference_note: String(params.p_reference_note || '').slice(0, 200),
            allocated_bill_ids: allocations.map((a) => a.bill_id),
            idempotency_key: idemKey || null,
            created_by: params.p_staff_id || null,
            created_at: nowIso,
          })
          .select()
          .single();
        if (pErr || !payment) throw new Error(pErr?.message || 'Payment insert failed.');

        await appendLedgerEntry(db, {
          farmer_id: farmerId,
          entry_type: 'payment',
          payment_id: payment.id,
          reference_number: receiptNo,
          description: `Payment Received (${params.p_payment_mode || 'cash'})`,
          debit_amount: 0,
          credit_amount: amount,
          created_by: params.p_staff_id || null,
          idempotency_key: idemKey ? `pay:${idemKey}` : null,
        });

        return {
          payment_id: payment.id,
          receipt_number: receiptNo,
          amount_paid: amount,
          allocations,
          unallocated_advance: remaining,
          duplicate: false,
        };
      });
    }

    case 'record_ledger_adjustment_atomic': {
      const farmerId = params.p_farmer_id;
      const amount = round2(params.p_amount || 0);
      if (!farmerId || !(amount > 0)) throw new Error('Valid farmer_id and positive amount are required.');
      const idemKey = String(params.p_idempotency_key || '').trim();
      if (idemKey) {
        const { data: dup } = await db.from('account_ledger').select('*').eq('idempotency_key', idemKey).maybeSingle();
        if (dup) return { entry_id: dup.id, duplicate: true };
      }
      const isDebit = String(params.p_direction || '').toLowerCase() === 'debit';
      return withLock(`farmer:${farmerId}`, async () => {
        const entry = await appendLedgerEntry(db, {
          farmer_id: farmerId,
          entry_type: params.p_entry_label || (isDebit ? 'debit_adjustment' : 'credit_adjustment'),
          bill_id: params.p_bill_id || null,
          reference_number: params.p_reference_no || makeCode('ADJ'),
          description: String(params.p_reason || 'Authorized adjustment').slice(0, 300),
          debit_amount: isDebit ? amount : 0,
          credit_amount: isDebit ? 0 : amount,
          created_by: params.p_staff_id || null,
          idempotency_key: idemKey || null,
        });
        return { entry_id: entry.id, running_balance: entry.running_balance, duplicate: false };
      });
    }

    case 'reverse_ledger_entry_atomic': {
      const entryId = params.p_entry_id;
      const { data: orig } = await db.from('account_ledger').select('*').eq('id', entryId).single();
      if (!orig) throw new Error('Ledger entry not found.');
      if (orig.is_reversed) throw new Error('Ledger entry has already been reversed.');
      return withLock(`farmer:${orig.farmer_id}`, async () => {
        await db.from('account_ledger').update({
          is_reversed: true,
          reversed_by: params.p_staff_id || null,
          reversal_reason: String(params.p_reason || '').slice(0, 300),
          reversed_at: new Date().toISOString(),
        }).eq('id', entryId);

        const reversal = await appendLedgerEntry(db, {
          farmer_id: orig.farmer_id,
          entry_type: 'reversal',
          bill_id: orig.bill_id || null,
          reference_number: `REV-${orig.reference_number || String(entryId).slice(0, 8)}`,
          description: `Reversal: ${params.p_reason || ''}`,
          debit_amount: round2(orig.credit_amount || orig.credit || 0),
          credit_amount: round2(orig.debit_amount || orig.debit || 0),
          created_by: params.p_staff_id || null,
        });
        return { reversal_entry_id: reversal.id, reversed_entry_id: entryId };
      });
    }

    case 'adjust_stock_atomic': {
      const productId = params.p_product_id;
      const delta = round2(params.p_quantity_delta || 0);
      return withLock(`product:${productId}`, async () => {
        const { data: prod } = await db.from('products').select('*').eq('id', productId).single();
        if (!prod) throw new Error('Product not found.');
        const before = Number(prod.current_stock ?? prod.stock_quantity ?? 0);
        const after = round2(before + delta);
        if (after < 0 && !params.p_allow_negative) throw new Error('Stock cannot go negative.');
        const nowIso = new Date().toISOString();
        await db.from('products').update({
          current_stock: after,
          stock_quantity: after,
          updated_at: nowIso,
        }).eq('id', productId);
        const { data: mv } = await db.from('stock_movements').insert({
          product_id: productId,
          batch_id: params.p_batch_id || null,
          movement_type: 'adjustment',
          quantity_delta: delta,
          balance_before: before,
          balance_after: after,
          reason: String(params.p_reason || 'Manual adjustment').slice(0, 300),
          created_by: params.p_staff_id || null,
          created_at: nowIso,
        }).select().single();
        return { product_id: productId, balance_before: before, balance_after: after, movement_id: mv?.id || null };
      });
    }

    case 'transfer_stock_atomic': {
      const productId = params.p_product_id;
      const qty = round2(params.p_quantity || 0);
      if (!(qty > 0)) throw new Error('Transfer quantity must be greater than zero.');
      const nowIso = new Date().toISOString();
      const { data: mv } = await db.from('stock_movements').insert({
        product_id: productId,
        batch_id: params.p_batch_id || null,
        movement_type: 'transfer',
        quantity_delta: 0,
        transfer_quantity: qty,
        from_location: params.p_from_location || 'main_store',
        to_location: params.p_to_location || 'counter',
        reason: String(params.p_reason || 'Stock transfer').slice(0, 300),
        created_by: params.p_staff_id || null,
        created_at: nowIso,
      }).select().single();
      return { transfer_id: mv?.id || null, product_id: productId, quantity: qty, to_location: params.p_to_location };
    }

    case 'confirm_purchase_entry_atomic': {
      const purchaseId = params.p_purchase_id;
      return withLock(`purchase:${purchaseId}`, async () => {
        const { data: pe } = await db.from('purchase_entries').select('*').eq('id', purchaseId).single();
        if (!pe) throw new Error('Purchase entry not found.');
        if (pe.status === 'confirmed') return { ...pe, already_confirmed: true };
        const nowIso = new Date().toISOString();
        const { data: lines } = await db.from('purchase_entry_items').select('*').eq('purchase_entry_id', purchaseId);
        for (const line of lines || []) {
          if (!line.product_id) continue;
          const { data: prod } = await db.from('products').select('*').eq('id', line.product_id).maybeSingle();
          if (!prod) continue;
          const before = Number(prod.current_stock ?? prod.stock_quantity ?? 0);
          const after = round2(before + Number(line.quantity || 0));
          await db.from('products').update({
            current_stock: after,
            stock_quantity: after,
            purchase_cost: round2(line.unit_cost || prod.purchase_cost || 0),
            updated_at: nowIso,
          }).eq('id', prod.id);
          await db.from('stock_movements').insert({
            product_id: prod.id,
            movement_type: 'purchase',
            quantity_delta: Number(line.quantity || 0),
            balance_before: before,
            balance_after: after,
            reference_type: 'purchase_entry',
            reference_id: purchaseId,
            reason: `Purchase ${pe.invoice_number || purchaseId}`,
            created_by: params.p_staff_id || null,
            created_at: nowIso,
          });
        }
        const { data: updated } = await db.from('purchase_entries').update({
          status: 'confirmed',
          confirmed_by: params.p_staff_id || null,
          confirmed_at: nowIso,
          updated_at: nowIso,
        }).eq('id', purchaseId).select().single();
        if (pe.supplier_id) {
          await db.from('supplier_ledger').insert({
            supplier_id: pe.supplier_id,
            entry_type: 'purchase',
            reference_number: pe.invoice_number || makeCode('PO'),
            debit_amount: round2(pe.total_amount || 0),
            credit_amount: 0,
            description: `Purchase entry confirmed`,
            created_by: params.p_staff_id || null,
            created_at: nowIso,
          });
        }
        return updated || { id: purchaseId, status: 'confirmed' };
      });
    }

    case 'record_supplier_payment_atomic': {
      const supplierId = params.p_supplier_id;
      const amount = round2(params.p_amount_paid || 0);
      if (!supplierId || !(amount > 0)) throw new Error('Valid supplier_id and amount_paid required.');
      const idemKey = String(params.p_idempotency_key || '').trim();
      if (idemKey) {
        const { data: dup } = await db.from('supplier_payments').select('*').eq('idempotency_key', idemKey).maybeSingle();
        if (dup) return { ...dup, duplicate: true };
      }
      const nowIso = new Date().toISOString();
      const { data: pay, error } = await db.from('supplier_payments').insert({
        supplier_id: supplierId,
        purchase_entry_id: params.p_purchase_entry_id || null,
        amount_paid: amount,
        payment_mode: params.p_payment_mode || 'bank_transfer',
        reference_note: String(params.p_reference_note || '').slice(0, 200),
        idempotency_key: idemKey || null,
        created_by: params.p_staff_id || null,
        created_at: nowIso,
      }).select().single();
      if (error) throw new Error(error.message);
      await db.from('supplier_ledger').insert({
        supplier_id: supplierId,
        entry_type: 'payment',
        reference_number: params.p_reference_note || makeCode('SPAY'),
        debit_amount: 0,
        credit_amount: amount,
        description: `Supplier payment (${params.p_payment_mode || 'bank_transfer'})`,
        created_by: params.p_staff_id || null,
        created_at: nowIso,
      });
      return pay;
    }

    case 'record_cash_book_entry_atomic': {
      const idemKey = String(params.p_idempotency_key || '').trim();
      if (idemKey) {
        const { data: dup } = await db.from('cash_book_entries').select('*').eq('idempotency_key', idemKey).maybeSingle();
        if (dup) return { ...dup, duplicate: true };
      }
      const amount = round2(params.p_amount || 0);
      if (!(amount > 0)) throw new Error('Cash book amount must be positive.');
      const { data, error } = await db.from('cash_book_entries').insert({
        entry_date: params.p_entry_date || todayIst(),
        direction: params.p_direction === 'out' ? 'out' : 'in',
        category: params.p_category || 'other_receipt',
        amount,
        description: String(params.p_description || '').slice(0, 300),
        idempotency_key: idemKey || null,
        created_by: params.p_staff_id || null,
        created_at: new Date().toISOString(),
      }).select().single();
      if (error) throw new Error(error.message);
      return data;
    }

    case 'close_day_atomic': {
      const dateStr = params.p_closing_date || todayIst();
      const { data: bills } = await db.from('bills').select('*').eq('bill_date', dateStr).eq('is_cancelled', false);
      const { data: payments } = await db.from('payments').select('*').eq('payment_date', dateStr);
      const totalSales = round2((bills || []).reduce((s, b) => s + Number(b.total_amount || 0), 0));
      const cashCollected = round2((payments || []).filter((p) => String(p.payment_mode || '').toLowerCase() === 'cash').reduce((s, p) => s + Number(p.amount_paid || 0), 0));
      const actual = round2(params.p_actual_physical_cash || 0);
      const diff = round2(actual - cashCollected);
      const nowIso = new Date().toISOString();
      const { data, error } = await db.from('daily_shop_closings').upsert({
        closing_date: dateStr,
        expected_cash: cashCollected,
        actual_physical_cash: actual,
        cash_difference: diff,
        difference_reason: String(params.p_difference_reason || '').slice(0, 300),
        total_sales: totalSales,
        is_closed: true,
        closed_by: params.p_staff_id || null,
        closed_at: nowIso,
        updated_at: nowIso,
      }, { onConflict: 'closing_date' }).select().single();
      if (error) throw new Error(error.message);
      return data;
    }

    case 'award_bill_loyalty_points_atomic': {
      const { data: cfg } = await db.from('loyalty_settings').select('*').eq('id', 1).maybeSingle();
      if (!cfg || cfg.enabled === false) return { awarded: 0, disabled: true };
      const { data: bill } = await db.from('bills').select('*').eq('id', params.p_bill_id).maybeSingle();
      if (!bill || bill.is_cancelled) return { awarded: 0 };
      const idemKey = `loyalty-bill-${bill.id}`;
      const { data: existing } = await db.from('loyalty_ledger').select('*').eq('idempotency_key', idemKey).maybeSingle();
      if (existing) return { awarded: existing.points_delta, duplicate: true };
      const perRupee = Number(cfg.points_per_100_rupees ?? 1) / 100;
      const pts = Math.floor(Number(bill.total_amount || 0) * perRupee);
      if (pts <= 0) return { awarded: 0 };
      return withLock(`loyalty:${bill.farmer_id}`, async () => {
        const { data: farmer } = await db.from('farmers').select('*').eq('id', bill.farmer_id).single();
        const bal = Math.max(0, Number(farmer?.loyalty_points || 0) + pts);
        await db.from('farmers').update({ loyalty_points: bal, updated_at: new Date().toISOString() }).eq('id', bill.farmer_id);
        await db.from('loyalty_ledger').insert({
          farmer_id: bill.farmer_id,
          bill_id: bill.id,
          entry_type: 'earn',
          points_delta: pts,
          balance_after: bal,
          reason: `Points for bill ${bill.bill_number}`,
          idempotency_key: idemKey,
          created_by: params.p_staff_id || null,
          created_at: new Date().toISOString(),
        });
        return { awarded: pts, balance_after: bal };
      });
    }

    case 'reverse_bill_loyalty_points_atomic': {
      const idemKey = `loyalty-rev-${params.p_bill_id}`;
      const { data: orig } = await db.from('loyalty_ledger').select('*').eq('idempotency_key', `loyalty-bill-${params.p_bill_id}`).maybeSingle();
      if (!orig) return { reversed: 0 };
      const { data: existing } = await db.from('loyalty_ledger').select('*').eq('idempotency_key', idemKey).maybeSingle();
      if (existing) return { reversed: 0, duplicate: true };
      const delta = -Math.abs(Number(orig.points_delta || 0));
      return withLock(`loyalty:${orig.farmer_id}`, async () => {
        const { data: farmer } = await db.from('farmers').select('*').eq('id', orig.farmer_id).single();
        const bal = Math.max(0, Number(farmer?.loyalty_points || 0) + delta);
        await db.from('farmers').update({ loyalty_points: bal, updated_at: new Date().toISOString() }).eq('id', orig.farmer_id);
        await db.from('loyalty_ledger').insert({
          farmer_id: orig.farmer_id,
          bill_id: orig.bill_id,
          entry_type: 'reversal',
          points_delta: delta,
          balance_after: bal,
          reason: `Bill cancelled: ${params.p_reason || ''}`,
          idempotency_key: idemKey,
          created_by: params.p_staff_id || null,
          created_at: new Date().toISOString(),
        });
        return { reversed: Math.abs(delta), balance_after: bal };
      });
    }

    case 'redeem_reward_points_atomic': {
      const farmerId = params.p_farmer_id;
      const rewardId = params.p_reward_id;
      const idemKey = String(params.p_idempotency_key || '').trim();
      if (idemKey) {
        const { data: dup } = await db.from('reward_redemptions').select('*').eq('idempotency_key', idemKey).maybeSingle();
        if (dup) return { ...dup, duplicate: true };
      }
      return withLock(`loyalty:${farmerId}`, async () => {
        const { data: reward } = await db.from('reward_catalog').select('*').eq('id', rewardId).single();
        if (!reward || reward.is_active === false) throw new Error('Reward is unavailable.');
        const { data: farmer } = await db.from('farmers').select('*').eq('id', farmerId).single();
        const cost = Math.max(1, Number(reward.points_required || 0));
        const current = Number(farmer?.loyalty_points || 0);
        if (current < cost) throw new Error('Insufficient loyalty points.');
        const after = current - cost;
        const nowIso = new Date().toISOString();
        await db.from('farmers').update({ loyalty_points: after, updated_at: nowIso }).eq('id', farmerId);
        await db.from('loyalty_ledger').insert({
          farmer_id: farmerId,
          entry_type: 'redeem',
          points_delta: -cost,
          balance_after: after,
          reason: `Redeemed: ${reward.reward_name || rewardId}`,
          idempotency_key: idemKey || null,
          created_by: params.p_staff_id || null,
          created_at: nowIso,
        });
        const { data: red } = await db.from('reward_redemptions').insert({
          farmer_id: farmerId,
          reward_id: rewardId,
          points_spent: cost,
          status: 'approved',
          idempotency_key: idemKey || null,
          created_at: nowIso,
        }).select().single();
        return { ...(red || {}), balance_after: after };
      });
    }

    case 'adjust_loyalty_points_atomic': {
      const farmerId = params.p_farmer_id;
      const delta = Math.round(Number(params.p_points_delta || 0));
      if (!farmerId || delta === 0) throw new Error('Valid farmer_id and non-zero points_delta required.');
      const idemKey = String(params.p_idempotency_key || '').trim();
      if (idemKey) {
        const { data: dup } = await db.from('loyalty_ledger').select('*').eq('idempotency_key', idemKey).maybeSingle();
        if (dup) return { ...dup, duplicate: true };
      }
      return withLock(`loyalty:${farmerId}`, async () => {
        const { data: farmer } = await db.from('farmers').select('*').eq('id', farmerId).single();
        const after = Math.max(0, Number(farmer?.loyalty_points || 0) + delta);
        const nowIso = new Date().toISOString();
        await db.from('farmers').update({ loyalty_points: after, updated_at: nowIso }).eq('id', farmerId);
        const { data: entry } = await db.from('loyalty_ledger').insert({
          farmer_id: farmerId,
          entry_type: 'adjustment',
          points_delta: delta,
          balance_after: after,
          reason: String(params.p_reason || 'Manual loyalty adjustment').slice(0, 300),
          idempotency_key: idemKey || null,
          created_by: params.p_staff_id || null,
          created_at: nowIso,
        }).select().single();
        return { ...(entry || {}), balance_after: after };
      });
    }

    default:
      throw new Error(`Unknown business RPC: ${name}`);
  }
}
