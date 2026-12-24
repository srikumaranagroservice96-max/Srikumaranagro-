// ============================================================================
// SRI KUMARAN AGRO SERVICE — FARMER DIGITAL PASSBOOK ENGINE (PHASE 5)
// Pure, deterministic financial calculation, bill-wise detail, CSV & PDF builders.
// Zero external npm dependencies (reuses pure-Node PDF generator in whatsappService.js).
//
// Accounting convention (strict):
//   - Purchase bill (debit) increases amount owed by farmer.
//   - Payment received (credit) decreases amount owed by farmer.
//   - Debit adjustment / upward bill correction increases amount owed.
//   - Credit adjustment / downward bill correction decreases amount owed.
//   - Payment reversal (debit) increases amount owed back up.
//   - Running balance = opening_balance + cumulative_debits - cumulative_credits.
// ============================================================================

import { generateSimplePdfBuffer, formatAmount } from './whatsappService.js';

export const STATEMENT_MODES = new Set([
  'monthly',
  'date_range',
  'all',
  'outstanding_bills',
]);

export function roundMoney(val) {
  const n = Number(val || 0);
  if (!Number.isFinite(n)) return 0;
  return Math.round((n + Number.EPSILON) * 100) / 100;
}

export function normalizeStatementMode(raw) {
  const v = String(raw || 'all').trim().toLowerCase();
  if (v === 'complete' || v === 'history' || v === 'full') return 'all';
  if (v === 'outstanding' || v === 'unpaid' || v === 'outstanding_bill') return 'outstanding_bills';
  return STATEMENT_MODES.has(v) ? v : 'all';
}

export function resolveStatementRange({ mode, from, to, nowDate = new Date() }) {
  const isoFrom = /^\d{4}-\d{2}-\d{2}$/.test(String(from || '')) ? String(from) : null;
  const isoTo = /^\d{4}-\d{2}-\d{2}$/.test(String(to || '')) ? String(to) : null;
  const m = normalizeStatementMode(mode);

  if (m === 'monthly' && !isoFrom && !isoTo) {
    const year = nowDate.getUTCFullYear();
    const month = String(nowDate.getUTCMonth() + 1).padStart(2, '0');
    const lastDay = new Date(Date.UTC(year, nowDate.getUTCMonth() + 1, 0)).getUTCDate();
    return {
      mode: m,
      from: `${year}-${month}-01`,
      to: `${year}-${month}-${String(lastDay).padStart(2, '0')}`,
      label: `Monthly Statement (${year}-${month})`,
    };
  }
  if (m === 'date_range' && (isoFrom || isoTo)) {
    return {
      mode: m,
      from: isoFrom,
      to: isoTo,
      label: `Date Range (${isoFrom || 'Start'} to ${isoTo || 'Today'})`,
    };
  }
  if (m === 'outstanding_bills') {
    return {
      mode: m,
      from: null,
      to: null,
      label: 'Outstanding Bills Statement',
    };
  }
  return {
    mode: m,
    from: isoFrom,
    to: isoTo,
    label: isoFrom || isoTo ? `Statement (${isoFrom || 'Start'} to ${isoTo || 'Today'})` : 'Complete Account History',
  };
}

/**
 * Maps a raw public.account_ledger row to one of the 6 canonical Phase 5 transaction types.
 */
export function classifyLedgerTransaction(row) {
  const et = String(row?.entry_type || '').toLowerCase();
  const ref = String(row?.reference_number || '').toUpperCase();
  const desc = String(row?.description || '').toLowerCase();
  const debit = roundMoney(row?.debit_amount);
  const credit = roundMoney(row?.credit_amount);

  if (et === 'reversal') {
    if (row?.payment_id || desc.includes('rcpt') || desc.includes('payment') || ref.includes('RCP') || ref.includes('PAY')) {
      return 'Payment Reversal';
    }
    return 'Bill Correction';
  }
  if (et === 'adjustment') {
    if (desc.includes('bill correction') || desc.includes('correction')) {
      return 'Bill Correction';
    }
    return credit > 0 && debit === 0 ? 'Credit Adjustment' : 'Debit Adjustment';
  }
  if (et === 'credit') {
    if (desc.includes('reversal') || desc.includes('cancel')) return 'Bill Correction';
    if (desc.includes('credit note') || desc.includes('rebate') || desc.includes('discount adjustment')) return 'Credit Adjustment';
    return 'Payment Received';
  }
  if (et === 'debit') {
    if (row?.bill_id || desc.includes('bill') || desc.includes('purchase') || ref.startsWith('SKAS-INV') || ref.startsWith('INV-') || ref.startsWith('B-')) {
      return 'Purchase Bill';
    }
    return debit > 0 ? 'Debit Adjustment' : 'Credit Adjustment';
  }
  return debit > 0 ? 'Debit Adjustment' : 'Credit Adjustment';
}

export function computePassbookLedger({
  farmer,
  ledgerRows = [],
  bills = [],
  payments = [],
  from = null,
  to = null,
  statementMode = 'all',
  sortOrder = 'asc',
}) {
  const safeFarmer = farmer || {};
  const cancelledBills = new Set((bills || []).filter((b) => b.is_cancelled).map((b) => String(b.bill_number || '')));
  const billById = new Map((bills || []).map((b) => [b.id, b]));
  const payById = new Map((payments || []).map((p) => [p.id, p]));
  const payByRef = new Map((payments || []).map((p) => [String(p.receipt_number || ''), p]));
  const reversedIds = new Set(
    (ledgerRows || [])
      .filter((r) => String(r.entry_type || '').toLowerCase() === 'reversal' && r.reverses_entry_id)
      .map((r) => r.reverses_entry_id),
  );

  // Strict chronological ordering
  const sorted = [...(ledgerRows || [])].sort((a, b) => {
    const da = String(a.txn_date || a.created_at || '');
    const db = String(b.txn_date || b.created_at || '');
    if (da !== db) return da.localeCompare(db);
    return String(a.created_at || '').localeCompare(String(b.created_at || ''));
  });

  const baseOpening = roundMoney(safeFarmer.opening_balance);
  let running = baseOpening;
  let openingForPeriod = baseOpening;
  let totalPurchases = 0;
  let totalPayments = 0;
  let creditAdjustments = 0;
  let debitAdjustments = 0;
  let billCorrectionsNet = 0;
  let paymentReversalsTotal = 0;
  let lastTxnDate = null;
  const transactions = [];

  for (const row of sorted) {
    const txnDate = String(row.txn_date || row.created_at || '').slice(0, 10);
    const debit = roundMoney(row.debit_amount);
    const credit = roundMoney(row.credit_amount);
    running = roundMoney(running + debit - credit);

    if (from && txnDate < from) {
      openingForPeriod = running;
      continue;
    }
    if (to && txnDate > to) {
      continue;
    }

    const txnType = classifyLedgerTransaction(row);
    if (txnType === 'Purchase Bill') {
      totalPurchases = roundMoney(totalPurchases + debit);
    } else if (txnType === 'Payment Received') {
      totalPayments = roundMoney(totalPayments + credit);
    } else if (txnType === 'Credit Adjustment') {
      creditAdjustments = roundMoney(creditAdjustments + credit);
    } else if (txnType === 'Debit Adjustment') {
      debitAdjustments = roundMoney(debitAdjustments + debit);
    } else if (txnType === 'Bill Correction') {
      billCorrectionsNet = roundMoney(billCorrectionsNet + debit - credit);
    } else if (txnType === 'Payment Reversal') {
      paymentReversalsTotal = roundMoney(paymentReversalsTotal + debit);
    }

    const ref = String(row.reference_number || '');
    const linkedBill = row.bill_id ? billById.get(row.bill_id) : null;
    const linkedPay = row.payment_id ? payById.get(row.payment_id) : payByRef.get(ref);
    const isReversed = reversedIds.has(row.id);

    let status = 'Posted';
    if (cancelledBills.has(ref) || linkedBill?.is_cancelled) {
      status = 'Cancelled';
    } else if (isReversed) {
      status = 'Reversed';
    } else if (String(row.entry_type || '').toLowerCase() === 'reversal') {
      status = 'Reversal Entry';
    } else if (linkedPay?.status) {
      status = String(linkedPay.status).replace(/^./, (c) => c.toUpperCase());
    } else if (linkedBill) {
      status = String(linkedBill.balance_due) <= 0.01 ? 'Paid' : (Number(linkedBill.amount_paid || 0) > 0 ? 'Partial' : 'Credit Due');
    }

    lastTxnDate = txnDate;
    transactions.push({
      id: row.id,
      txn_date: txnDate,
      reference_number: ref,
      txn_type: txnType,
      entry_type: String(row.entry_type || ''),
      description: row.description || txnType,
      debit_amount: debit,
      credit_amount: credit,
      running_balance: running,
      stored_running_balance: row.running_balance != null ? roundMoney(row.running_balance) : running,
      bill_id: row.bill_id || linkedBill?.id || null,
      payment_id: row.payment_id || linkedPay?.id || null,
      reverses_entry_id: row.reverses_entry_id || null,
      is_reversed: isReversed,
      status,
    });
  }

  const outstandingBills = (bills || [])
    .filter((b) => !b.is_cancelled && roundMoney(b.balance_due) > 0.01)
    .sort((a, b) => String(a.bill_date || '').localeCompare(String(b.bill_date || '')))
    .map((b) => ({
      id: b.id,
      bill_number: b.bill_number || '',
      bill_date: String(b.bill_date || '').slice(0, 10),
      due_date: b.due_date ? String(b.due_date).slice(0, 10) : null,
      total_amount: roundMoney(b.total_amount),
      amount_paid: roundMoney(b.amount_paid),
      balance_due: roundMoney(b.balance_due),
      status: b.status || (roundMoney(b.amount_paid) > 0 ? 'partial' : 'credit_outstanding'),
    }));

  const fullLedgerBalance = roundMoney(
    baseOpening + sorted.reduce((acc, r) => acc + roundMoney(r.debit_amount) - roundMoney(r.credit_amount), 0),
  );
  const cachedBalance = roundMoney(safeFarmer.outstanding_balance);
  const balanceDrift = roundMoney(cachedBalance - fullLedgerBalance);

  const periodClosing = transactions.length > 0
    ? transactions[transactions.length - 1].running_balance
    : openingForPeriod;

  const outputTxns = sortOrder === 'desc' ? [...transactions].reverse() : transactions;

  return {
    farmer_id: safeFarmer.id || '',
    farmer_code: safeFarmer.farmer_code || '',
    full_name: safeFarmer.full_name || '',
    mobile_number: safeFarmer.mobile_number || '',
    village: safeFarmer.village || '',
    district: safeFarmer.district || '',
    opening_balance: openingForPeriod,
    account_opening_balance: baseOpening,
    total_purchases: totalPurchases,
    total_payments: totalPayments,
    credit_adjustments: creditAdjustments,
    debit_adjustments: debitAdjustments,
    bill_corrections_net: billCorrectionsNet,
    payment_reversals: paymentReversalsTotal,
    net_adjustments: roundMoney(debitAdjustments - creditAdjustments + billCorrectionsNet + paymentReversalsTotal),
    outstanding_balance: cachedBalance,
    computed_ledger_balance: fullLedgerBalance,
    balance_drift: balanceDrift,
    credit_limit: roundMoney(safeFarmer.credit_limit),
    available_credit: Math.max(0, roundMoney(roundMoney(safeFarmer.credit_limit) - cachedBalance)),
    closing_balance: statementMode === 'all' && !from && !to ? fullLedgerBalance : periodClosing,
    last_transaction_date: lastTxnDate,
    period_from: from,
    period_to: to,
    statement_mode: normalizeStatementMode(statementMode),
    transactions: outputTxns,
    outstanding_bills: outstandingBills,
  };
}

export function buildBillDetail({ bill, items = [], allocations = [], paymentsById = new Map(), directPayments = [] }) {
  const safeBill = bill || {};
  const paymentHistory = [];
  const seenPaymentIds = new Set();

  for (const alloc of allocations || []) {
    const p = paymentsById.get(alloc.payment_id);
    if (!p) continue;
    seenPaymentIds.add(p.id);
    paymentHistory.push({
      payment_id: p.id,
      receipt_number: p.receipt_number || '',
      payment_date: String(p.payment_date || '').slice(0, 10),
      payment_mode: p.payment_mode || 'cash',
      amount_paid: roundMoney(p.amount_paid),
      allocated_amount: roundMoney(alloc.allocated_amount),
      status: p.status || 'confirmed',
      reference_note: p.reference_note || '',
    });
  }

  // Fallback for payments directly linked to the bill on creation without allocation rows
  for (const p of directPayments || []) {
    if (seenPaymentIds.has(p.id)) continue;
    paymentHistory.push({
      payment_id: p.id,
      receipt_number: p.receipt_number || '',
      payment_date: String(p.payment_date || '').slice(0, 10),
      payment_mode: p.payment_mode || 'cash',
      amount_paid: roundMoney(p.amount_paid),
      allocated_amount: roundMoney(p.amount_paid),
      status: p.status || 'confirmed',
      reference_note: p.reference_note || '',
    });
  }

  paymentHistory.sort((a, b) => a.payment_date.localeCompare(b.payment_date));

  const totalAmount = roundMoney(safeBill.total_amount);
  const amountPaid = roundMoney(safeBill.amount_paid);
  const balanceDue = roundMoney(
    safeBill.balance_due != null ? safeBill.balance_due : Math.max(0, totalAmount - amountPaid),
  );

  return {
    id: safeBill.id || '',
    bill_number: safeBill.bill_number || '',
    bill_date: String(safeBill.bill_date || '').slice(0, 10),
    due_date: safeBill.due_date ? String(safeBill.due_date).slice(0, 10) : null,
    subtotal: roundMoney(safeBill.subtotal),
    total_discount: roundMoney(safeBill.total_discount),
    total_gst: roundMoney(safeBill.total_gst),
    total_amount: totalAmount,
    amount_paid: amountPaid,
    remaining_balance: balanceDue,
    payment_mode: safeBill.payment_mode || 'credit',
    status: safeBill.is_cancelled
      ? 'cancelled'
      : (balanceDue <= 0.01 ? 'paid' : (amountPaid > 0 ? 'partial' : (safeBill.status || 'credit_outstanding'))),
    notes: safeBill.notes || '',
    items: (items || []).map((it) => ({
      id: it.id || '',
      product_name: it.product_name || '',
      brand: it.brand || '',
      pack_size: it.pack_size || '',
      quantity: Number(it.quantity || 0),
      unit_price: roundMoney(it.unit_price),
      discount_amount: roundMoney(it.discount_amount),
      gst_percent: Number(it.gst_percent || 0),
      line_total: roundMoney(it.line_total),
    })),
    payment_history: paymentHistory,
  };
}

function escapeCsvCell(val) {
  const raw = String(val ?? '');
  const s = /^[=+\-@\t\r]/.test(raw) ? `'${raw}` : raw;
  if (/[",\n\r]/.test(s)) {
    return `"${s.replace(/"/g, '""')}"`;
  }
  return s;
}

export function buildPassbookCsv({ passbook, business = {} }) {
  const lines = [];
  lines.push(['SRI KUMARAN AGRO SERVICE', 'Farmer Digital Passbook Statement'].map(escapeCsvCell).join(','));
  if (business.phone) lines.push(['Shop Contact', business.phone].map(escapeCsvCell).join(','));
  lines.push(['Farmer', passbook.full_name, 'Account ID', passbook.farmer_code].map(escapeCsvCell).join(','));
  lines.push(['Mobile', passbook.mobile_number, 'Location', `${passbook.village}, ${passbook.district}`].map(escapeCsvCell).join(','));
  lines.push(['Opening Balance', passbook.opening_balance.toFixed(2), 'Closing Balance', passbook.closing_balance.toFixed(2)].map(escapeCsvCell).join(','));
  lines.push(['Total Purchases', passbook.total_purchases.toFixed(2), 'Total Payments', passbook.total_payments.toFixed(2)].map(escapeCsvCell).join(','));
  lines.push('');
  lines.push(['Date', 'Bill / Receipt No', 'Type', 'Description', 'Credit (INR)', 'Debit (INR)', 'Balance (INR)', 'Status'].map(escapeCsvCell).join(','));

  for (const txn of passbook.transactions || []) {
    lines.push([
      txn.txn_date,
      txn.reference_number,
      txn.txn_type,
      txn.description,
      txn.credit_amount > 0 ? txn.credit_amount.toFixed(2) : '',
      txn.debit_amount > 0 ? txn.debit_amount.toFixed(2) : '',
      txn.running_balance.toFixed(2),
      txn.status,
    ].map(escapeCsvCell).join(','));
  }
  return lines.join('\r\n');
}

export function buildPassbookPdfBuffer({ passbook, business = {}, statementLabel = 'Complete Account History' }) {
  const shopName = business.business_name || 'SRI KUMARAN AGRO SERVICE';
  const shopPhone = business.phone || '';
  const shopAddr = business.address || '';
  const generatedOn = new Date().toISOString().slice(0, 10);

  const lines = [
    `Statement: ${statementLabel}`,
    `Generated On: ${generatedOn}`,
    shopPhone || shopAddr ? `Contact: ${[shopPhone, shopAddr].filter(Boolean).join(' | ')}` : '',
    '----------------------------------------------------------------',
    `Farmer: ${passbook.full_name} (${passbook.farmer_code})`,
    `Mobile: ${passbook.mobile_number}  |  Location: ${[passbook.village, passbook.district].filter(Boolean).join(', ') || '—'}`,
    '----------------------------------------------------------------',
    `Opening Balance : Rs.${formatAmount(passbook.opening_balance)}`,
    `Total Purchases : Rs.${formatAmount(passbook.total_purchases)}`,
    `Total Payments  : Rs.${formatAmount(passbook.total_payments)}`,
    `Credit Adjust.  : Rs.${formatAmount(passbook.credit_adjustments)}`,
    `Debit Adjust.   : Rs.${formatAmount(passbook.debit_adjustments)}`,
    `Closing Balance : Rs.${formatAmount(passbook.closing_balance)}`,
    '----------------------------------------------------------------',
  ].filter((l) => l !== '');

  if (passbook.statement_mode === 'outstanding_bills') {
    lines.push('Bill No        | Date       | Due Date   | Paid       | Balance');
    lines.push('----------------------------------------------------------------');
    const bills = passbook.outstanding_bills || [];
    if (bills.length === 0) {
      lines.push('No outstanding bills. Account balance is clear.');
    } else {
      for (const b of bills) {
        const line = [
          String(b.bill_number).slice(0, 14).padEnd(14),
          String(b.bill_date).slice(0, 10).padEnd(10),
          String(b.due_date || '—').slice(0, 10).padEnd(10),
          formatAmount(b.amount_paid).padStart(10),
          formatAmount(b.balance_due).padStart(10),
        ].join(' | ');
        lines.push(line);
      }
    }
  } else {
    lines.push('Date       | Bill/Receipt  | Description      | Credit   | Debit    | Balance');
    lines.push('----------------------------------------------------------------');
    const txns = passbook.transactions || [];
    if (txns.length === 0) {
      lines.push('No transactions found for the selected period.');
    } else {
      for (const t of txns) {
        const desc = String(t.description || t.txn_type).replace(/\s+/g, ' ').slice(0, 16).padEnd(16);
        const cr = t.credit_amount > 0 ? formatAmount(t.credit_amount) : '-';
        const dr = t.debit_amount > 0 ? formatAmount(t.debit_amount) : '-';
        lines.push(
          `${String(t.txn_date).slice(0, 10)} | ${String(t.reference_number).slice(0, 13).padEnd(13)} | ${desc} | ${cr.padStart(8)} | ${dr.padStart(8)} | ${formatAmount(t.running_balance)}`,
        );
      }
    }
  }

  lines.push('----------------------------------------------------------------');
  lines.push('Note: Read-only verified ledger. Debit increases due; Credit decreases due.');
  lines.push('Errors are corrected only via authorized, audited reversal/adjustment entries.');

  return generateSimplePdfBuffer({
    title: shopName,
    subtitle: `Farmer Digital Passbook — ${statementLabel}`,
    lines,
  });
}
