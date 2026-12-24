import {
  apiFetch, downloadAuthenticatedFile, escHtml, fmtInr, fmtDate, fmtDateTime,
  statusBadge, roleLabel,
} from './api.js';

export async function renderPassbook(el, ctx) {
  const fRes = await apiFetch('/api/admin/farmers');
  const farmers = fRes.items || [];
  let farmerId = ctx.state.passbookFarmerId || farmers[0]?.id || '';
  if (farmerId && !farmers.some((f) => f.id === farmerId)) farmerId = farmers[0]?.id || '';
  ctx.state.passbookFarmerId = farmerId;

  let pb = null;
  if (farmerId) {
    pb = await apiFetch(`/api/admin/passbook/${encodeURIComponent(farmerId)}`);
  }
  const canAdjust = ['master_admin', 'branch_manager'].includes(ctx.user.role);

  el.innerHTML = `
    <div class="toolbar">
      <select id="pbFarmerSelect" class="select" style="max-width:340px">
        ${farmers.length ? farmers.map((f) => `<option value="${escHtml(f.id)}" ${f.id === farmerId ? 'selected' : ''}>${escHtml(f.full_name)} (${escHtml(f.farmer_code)}) — ${fmtInr(f.outstanding_balance)}</option>`).join('') : '<option value="">No farmers</option>'}
      </select>
      <div class="spacer"></div>
      ${pb ? `
        <button id="pbPdfBtn" class="btn btn-secondary btn-sm">PDF Statement</button>
        <button id="pbCsvBtn" class="btn btn-secondary btn-sm">Export CSV</button>
        <button id="pbWaBtn" class="btn btn-soft btn-sm">WhatsApp Statement</button>
        ${canAdjust ? '<button id="pbAdjBtn" class="btn btn-primary btn-sm">+ Adjustment</button>' : ''}
      ` : ''}
    </div>

    ${pb ? `
      <div class="kpi-grid">
        <div class="kpi-card"><div class="kpi-label">Opening Balance</div><div class="kpi-value">${fmtInr(pb.opening_balance)}</div></div>
        <div class="kpi-card"><div class="kpi-label">Total Purchases (Debit)</div><div class="kpi-value">${fmtInr(pb.total_purchases)}</div></div>
        <div class="kpi-card accent"><div class="kpi-label">Total Payments (Credit)</div><div class="kpi-value">${fmtInr(pb.total_payments)}</div></div>
        <div class="kpi-card ${Number(pb.closing_balance) > 0 ? 'warn' : ''}"><div class="kpi-label">Closing Balance</div><div class="kpi-value">${fmtInr(pb.closing_balance)}</div><div class="kpi-sub">Drift: ${fmtInr(pb.balance_drift || 0)}</div></div>
      </div>

      <div class="panel">
        <div class="panel-head"><h3>Digital Passbook — ${escHtml(pb.full_name || '')}</h3><span class="mono text-subtle">${escHtml(pb.farmer_code || '')}</span></div>
        <div class="table-wrap">
          ${(pb.transactions || []).length ? `
            <table>
              <thead><tr><th>Date</th><th>Ref #</th><th>Type</th><th>Description</th><th class="num">Debit</th><th class="num">Credit</th><th class="num">Balance</th></tr></thead>
              <tbody>
                ${pb.transactions.map((t) => `
                  <tr>
                    <td>${fmtDate(t.txn_date)}</td>
                    <td class="mono">${escHtml(t.reference_number || '—')}</td>
                    <td>${escHtml(t.txn_type || t.entry_type || '—')}</td>
                    <td>${escHtml(t.description || '')}</td>
                    <td class="num ${Number(t.debit_amount) > 0 ? 'text-danger' : ''}">${Number(t.debit_amount) > 0 ? fmtInr(t.debit_amount) : '—'}</td>
                    <td class="num ${Number(t.credit_amount) > 0 ? 'text-success' : ''}">${Number(t.credit_amount) > 0 ? fmtInr(t.credit_amount) : '—'}</td>
                    <td class="num fw-600">${fmtInr(t.running_balance)}</td>
                  </tr>`).join('')}
              </tbody>
            </table>` : '<div class="empty-state">No passbook transactions for this farmer yet.</div>'}
        </div>
      </div>` : '<div class="empty-state">Select a farmer to inspect their digital passbook.</div>'}`;

  el.querySelector('#pbFarmerSelect')?.addEventListener('change', (e) => {
    ctx.state.passbookFarmerId = e.target.value;
    ctx.reload();
  });
  el.querySelector('#pbPdfBtn')?.addEventListener('click', () =>
    ctx.runAction(() => downloadAuthenticatedFile(`/api/admin/passbook/${farmerId}/statement.pdf`, `SKAS_Statement_${farmerId.slice(0, 8)}.pdf`))
  );
  el.querySelector('#pbCsvBtn')?.addEventListener('click', () =>
    ctx.runAction(() => downloadAuthenticatedFile(`/api/admin/passbook/${farmerId}/export.csv`, `SKAS_Passbook_${farmerId.slice(0, 8)}.csv`))
  );
  el.querySelector('#pbWaBtn')?.addEventListener('click', () =>
    ctx.runAction(async () => {
      await apiFetch('/api/admin/whatsapp/send-statement', { method: 'POST', body: { farmer_id: farmerId } });
      ctx.toast('WhatsApp statement queued/sent.');
    })
  );
  el.querySelector('#pbAdjBtn')?.addEventListener('click', () => {
    ctx.openModal({
      title: 'Authorized Ledger Adjustment',
      body: `
        <div class="alert alert-warning">All manual debit/credit adjustments are atomic, immutable, and permanently audited.</div>
        <form id="mAdj">
          <div class="form-grid">
            <div class="field"><label>Direction *</label>
              <select class="select" name="direction"><option value="credit">Credit (Reduce Due)</option><option value="debit">Debit (Increase Due)</option></select>
            </div>
            <div class="field"><label>Amount (₹) *</label><input class="input" type="number" name="amount" min="0.01" step="0.01" required /></div>
          </div>
          <div class="field"><label>Label</label><input class="input" name="entry_label" placeholder="e.g. Discount / Interest / Opening Correction" /></div>
          <div class="field"><label>Authorized Reason (min 5 chars) *</label><textarea class="textarea" name="reason" minlength="5" required></textarea></div>
        </form>`,
      confirmText: 'Post Adjustment',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mAdj'));
        await apiFetch(`/api/admin/passbook/${farmerId}/adjust`, {
          method: 'POST',
          body: {
            direction: fd.get('direction'),
            amount: Number(fd.get('amount')),
            entry_label: fd.get('entry_label'),
            reason: fd.get('reason'),
            idempotency_key: `ADJ-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
          },
        });
        ctx.toast('Ledger adjustment posted.');
        ctx.reload();
      },
    });
  });
}

export async function renderCorrections(el, ctx) {
  const res = await apiFetch('/api/admin/correction-requests');
  const items = res.items || [];
  ctx.setBadge('corrections', items.filter((r) => ['pending', 'open', 'submitted'].includes(String(r.status || '').toLowerCase())).length);

  el.innerHTML = `
    <div class="panel">
      <div class="panel-head"><h3>Account Correction Requests (${items.length})</h3></div>
      <div class="table-wrap">
        ${items.length ? `
          <table>
            <thead><tr><th>Date</th><th>Farmer</th><th>Type</th><th>Description</th><th>Status</th><th>Admin Notes</th><th>Action</th></tr></thead>
            <tbody>
              ${items.map((r) => `
                <tr>
                  <td>${fmtDate(r.created_at)}</td>
                  <td><strong>${escHtml(r.farmers?.full_name || '—')}</strong></td>
                  <td>${escHtml(r.request_type || '—')}</td>
                  <td>${escHtml(r.description || '')}</td>
                  <td>${statusBadge(r.status)}</td>
                  <td>${escHtml(r.admin_notes || '—')}</td>
                  <td><button class="btn btn-soft btn-sm" data-corr="${escHtml(r.id)}">Update</button></td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No account correction requests submitted yet.</div>'}
      </div>
    </div>`;

  const byId = new Map(items.map((r) => [r.id, r]));
  el.querySelectorAll('[data-corr]').forEach((b) => b.onclick = () => {
    const r = byId.get(b.dataset.corr);
    ctx.openModal({
      title: 'Update Correction Request',
      body: `
        <form id="mCorr">
          <div class="field"><label>Status</label>
            <select class="select" name="status">
              <option value="under_review" ${r.status === 'under_review' ? 'selected' : ''}>Under Review</option>
              <option value="resolved" ${r.status === 'resolved' ? 'selected' : ''}>Resolved</option>
              <option value="rejected" ${r.status === 'rejected' ? 'selected' : ''}>Rejected</option>
            </select>
          </div>
          <div class="field"><label>Admin Notes</label><textarea class="textarea" name="admin_notes">${escHtml(r.admin_notes || '')}</textarea></div>
        </form>`,
      confirmText: 'Save',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mCorr'));
        await apiFetch(`/api/admin/correction-requests/${r.id}`, {
          method: 'PATCH',
          body: { status: fd.get('status'), admin_notes: fd.get('admin_notes') },
        });
        ctx.toast('Correction request updated.');
        ctx.reload();
      },
    });
  });
}

export async function renderProducts(el, ctx) {
  const tab = ctx.state.prodTab || 'catalog';
  const canWrite = ['master_admin', 'branch_manager', 'stock_manager'].includes(ctx.user.role);
  const canAdjust = ['master_admin', 'stock_manager'].includes(ctx.user.role);

  const [pRes, lowRes, poRes] = await Promise.all([
    apiFetch('/api/admin/products'),
    tab === 'low' ? apiFetch('/api/inventory/low-stock').catch(() => ({ items: [] })) : Promise.resolve({ items: [] }),
    tab === 'purchases' && canAdjust ? apiFetch('/api/inventory/purchases').catch(() => ({ items: [] })) : Promise.resolve({ items: [] }),
  ]);
  const products = pRes.items || [];
  const lowItems = lowRes.items || [];
  const purchases = poRes.items || [];

  el.innerHTML = `
    <div class="tabs">
      <button class="tab-btn ${tab === 'catalog' ? 'active' : ''}" data-ptab="catalog">Products Catalog (${products.length})</button>
      <button class="tab-btn ${tab === 'low' ? 'active' : ''}" data-ptab="low">Low Stock Alerts</button>
      ${canAdjust ? `<button class="tab-btn ${tab === 'purchases' ? 'active' : ''}" data-ptab="purchases">Purchase Orders</button>` : ''}
    </div>

    ${tab === 'catalog' ? `
      <div class="toolbar">
        <div class="spacer"></div>
        ${canWrite ? '<button id="addProdBtn" class="btn btn-primary btn-sm">+ Add Product</button>' : ''}
      </div>
      <div class="panel">
        <div class="table-wrap">
          ${products.length ? `
            <table>
              <thead><tr><th>Product</th><th>Category</th><th>SKU</th><th class="num">Price</th><th class="num">GST%</th><th class="num">Stock</th><th>Status</th><th>Actions</th></tr></thead>
              <tbody>
                ${products.map((p) => `
                  <tr>
                    <td><strong>${escHtml(p.name)}</strong><div class="text-subtle" style="font-size:11px">${escHtml(p.brand || '')} ${escHtml(p.pack_size || '')}</div></td>
                    <td>${escHtml(p.category || '—')}</td>
                    <td class="mono">${escHtml(p.sku || '—')}</td>
                    <td class="num">${fmtInr(p.selling_price)}</td>
                    <td class="num">${Number(p.gst_percent || 0)}%</td>
                    <td class="num fw-600">${Number(p.current_stock || 0)}</td>
                    <td>${statusBadge(p.stock_status || 'active')}</td>
                    <td>${canAdjust ? `<button class="btn btn-secondary btn-sm" data-adj-prod="${escHtml(p.id)}" data-name="${escHtml(p.name)}">Adjust Stock</button>` : '—'}</td>
                  </tr>`).join('')}
              </tbody>
            </table>` : '<div class="empty-state">No products added yet.</div>'}
        </div>
      </div>` : ''}

    ${tab === 'low' ? `
      <div class="panel">
        <div class="panel-head"><h3>Low Stock Products (${lowItems.length})</h3></div>
        <div class="table-wrap">
          ${lowItems.length ? `
            <table>
              <thead><tr><th>Product</th><th class="num">Current Stock</th><th class="num">Alert Level</th><th>Status</th></tr></thead>
              <tbody>
                ${lowItems.map((p) => `<tr><td><strong>${escHtml(p.name)}</strong></td><td class="num text-danger fw-600">${Number(p.current_stock || 0)}</td><td class="num">${Number(p.min_stock_alert_level || 0)}</td><td>${statusBadge('low')}</td></tr>`).join('')}
              </tbody>
            </table>` : '<div class="empty-state">All products are above minimum stock alert levels.</div>'}
        </div>
      </div>` : ''}

    ${tab === 'purchases' ? `
      <div class="panel">
        <div class="panel-head"><h3>Supplier Purchase Orders (${purchases.length})</h3></div>
        <div class="table-wrap">
          ${purchases.length ? `
            <table>
              <thead><tr><th>Invoice #</th><th>Date</th><th>Supplier</th><th class="num">Total</th><th>Status</th><th>Action</th></tr></thead>
              <tbody>
                ${purchases.map((po) => `
                  <tr>
                    <td class="mono">${escHtml(po.invoice_number || po.id?.slice(0, 8))}</td>
                    <td>${fmtDate(po.purchase_date || po.created_at)}</td>
                    <td>${escHtml(po.suppliers?.supplier_name || po.supplier_name || '—')}</td>
                    <td class="num">${fmtInr(po.total_amount)}</td>
                    <td>${statusBadge(po.status || 'draft')}</td>
                    <td>${po.status !== 'confirmed' ? `<button class="btn btn-primary btn-sm" data-confirm-po="${escHtml(po.id)}">Confirm Stock In</button>` : 'Confirmed'}</td>
                  </tr>`).join('')}
              </tbody>
            </table>` : '<div class="empty-state">No supplier purchase orders recorded yet.</div>'}
        </div>
      </div>` : ''}`;

  el.querySelectorAll('[data-ptab]').forEach((b) => b.onclick = () => {
    ctx.state.prodTab = b.dataset.ptab;
    ctx.reload();
  });
  el.querySelector('#addProdBtn')?.addEventListener('click', () => {
    ctx.openModal({
      title: 'Add New Product',
      body: `
        <form id="mAddProd">
          <div class="form-grid">
            <div class="field"><label>Product Name *</label><input class="input" name="name" required /></div>
            <div class="field"><label>Brand</label><input class="input" name="brand" /></div>
            <div class="field"><label>Category</label><input class="input" name="category" value="Fertilizer" /></div>
            <div class="field"><label>Pack Size</label><input class="input" name="pack_size" placeholder="e.g. 50 kg" /></div>
            <div class="field"><label>SKU</label><input class="input" name="sku" /></div>
            <div class="field"><label>Selling Price (₹) *</label><input class="input" name="selling_price" type="number" min="0" step="0.01" required /></div>
            <div class="field"><label>Purchase Cost (₹)</label><input class="input" name="purchase_cost" type="number" min="0" step="0.01" /></div>
            <div class="field"><label>GST %</label><input class="input" name="gst_percent" type="number" min="0" max="28" step="0.01" value="5" /></div>
            <div class="field"><label>Opening Stock</label><input class="input" name="current_stock" type="number" min="0" step="0.01" value="0" /></div>
            <div class="field"><label>Low Stock Alert</label><input class="input" name="min_stock_alert_level" type="number" min="0" value="10" /></div>
          </div>
        </form>`,
      confirmText: 'Create Product',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mAddProd'));
        await apiFetch('/api/admin/products', {
          method: 'POST',
          body: {
            name: fd.get('name'),
            brand: fd.get('brand'),
            category: fd.get('category'),
            pack_size: fd.get('pack_size'),
            sku: fd.get('sku') || undefined,
            selling_price: Number(fd.get('selling_price')),
            purchase_cost: fd.get('purchase_cost') ? Number(fd.get('purchase_cost')) : null,
            gst_percent: Number(fd.get('gst_percent') || 0),
            current_stock: Number(fd.get('current_stock') || 0),
            min_stock_alert_level: Number(fd.get('min_stock_alert_level') || 0),
          },
        });
        ctx.toast('Product added to catalog.');
        ctx.reload();
      },
    });
  });
  el.querySelectorAll('[data-adj-prod]').forEach((b) => b.onclick = () => {
    ctx.openModal({
      title: `Adjust Stock — ${b.dataset.name}`,
      body: `
        <form id="mAdjStock">
          <div class="field"><label>Quantity Delta (+ to add, - to deduct) *</label><input class="input" name="quantity_delta" type="number" step="0.01" required /></div>
          <div class="field"><label>Reason *</label><input class="input" name="reason" required placeholder="Stock count adjustment / damage / restock" /></div>
        </form>`,
      confirmText: 'Adjust Stock',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mAdjStock'));
        await apiFetch('/api/inventory/adjust', {
          method: 'POST',
          body: { product_id: b.dataset.adjProd, quantity_delta: Number(fd.get('quantity_delta')), reason: fd.get('reason') },
        });
        ctx.toast('Stock adjusted atomically.');
        ctx.reload();
      },
    });
  });
  el.querySelectorAll('[data-confirm-po]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(async () => {
      await apiFetch(`/api/inventory/purchases/${b.dataset.confirmPo}/confirm`, { method: 'POST', body: {} });
      ctx.toast('Purchase order confirmed & stock updated.');
      ctx.reload();
    });
  });
}

export async function renderVisits(el, ctx) {
  const res = await apiFetch('/api/admin/field-visits');
  const items = res.items || [];
  ctx.setBadge('visits', items.filter((v) => ['requested', 'approved', 'assigned', 'visit_scheduled'].includes(v.status)).length);
  const canUpdate = ['master_admin', 'branch_manager', 'field_officer'].includes(ctx.user.role);

  el.innerHTML = `
    <div class="panel">
      <div class="panel-head"><h3>Field Visit Requests (${items.length})</h3></div>
      <div class="table-wrap">
        ${items.length ? `
          <table>
            <thead><tr><th>Created</th><th>Crop / Issue</th><th>Preferred Date</th><th>Assigned Officer</th><th>Status</th><th>Action</th></tr></thead>
            <tbody>
              ${items.map((v) => `
                <tr>
                  <td>${fmtDate(v.created_at)}</td>
                  <td><strong>${escHtml(v.crop_name || '—')}</strong><div class="text-subtle" style="font-size:12px">${escHtml(v.issue_summary || '')}</div></td>
                  <td>${fmtDate(v.preferred_visit_date)}</td>
                  <td>${escHtml(v.assigned_officer_name || 'Unassigned')}</td>
                  <td>${statusBadge(v.status)}</td>
                  <td>${canUpdate ? `<button class="btn btn-soft btn-sm" data-visit="${escHtml(v.id)}">Manage</button>` : '—'}</td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No field visit requests yet.</div>'}
      </div>
    </div>`;

  const byId = new Map(items.map((v) => [v.id, v]));
  el.querySelectorAll('[data-visit]').forEach((b) => b.onclick = () => {
    const v = byId.get(b.dataset.visit);
    ctx.openModal({
      title: `Field Visit — ${v.crop_name || 'Request'}`,
      body: `
        <form id="mVisit">
          <div class="field"><label>Status</label>
            <select class="select" name="status">
              ${['requested', 'approved', 'assigned', 'visit_scheduled', 'completed', 'cancelled'].map((s) => `<option value="${s}" ${v.status === s ? 'selected' : ''}>${s}</option>`).join('')}
            </select>
          </div>
          <div class="field"><label>Visit Date</label><input class="input" type="date" name="preferred_visit_date" value="${escHtml(String(v.preferred_visit_date || '').slice(0, 10))}" /></div>
          <div class="field"><label>Officer Notes / Recommendation</label><textarea class="textarea" name="officer_notes"></textarea></div>
        </form>`,
      confirmText: 'Update Visit',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mVisit'));
        await apiFetch(`/api/admin/field-visits/${v.id}`, {
          method: 'PATCH',
          body: {
            status: fd.get('status'),
            preferred_visit_date: fd.get('preferred_visit_date') || undefined,
            officer_notes: fd.get('officer_notes') || undefined,
          },
        });
        ctx.toast('Field visit updated & synced.');
        ctx.reload();
      },
    });
  });
}

export async function renderNotifications(el, ctx) {
  const isMaster = ctx.user.role === 'master_admin';
  const [ov, camps, logs] = await Promise.all([
    apiFetch('/api/admin/notifications/overview').catch(() => ({})),
    apiFetch('/api/admin/notifications/campaigns').catch(() => ({ items: [] })),
    apiFetch('/api/admin/notifications/logs').catch(() => ({ items: [] })),
  ]);
  const campaigns = camps.items || [];
  const logItems = logs.items || [];

  el.innerHTML = `
    <div class="toolbar">
      <div class="text-muted">Active Push Subscriptions: <strong>${Number(ov.active_subscriptions ?? ov.push_subscribers ?? 0)}</strong></div>
      <div class="spacer"></div>
      ${isMaster ? '<button id="runNotifRemBtn" class="btn btn-secondary btn-sm">Run Credit Reminders</button>' : ''}
      <button id="sendCampBtn" class="btn btn-primary btn-sm">+ Send Campaign</button>
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Broadcast Campaigns (${campaigns.length})</h3></div>
      <div class="table-wrap">
        ${campaigns.length ? `
          <table>
            <thead><tr><th>Created</th><th>Title</th><th>Message</th><th>Status</th><th class="num">Sent</th></tr></thead>
            <tbody>
              ${campaigns.map((c) => `<tr><td>${fmtDateTime(c.created_at)}</td><td><strong>${escHtml(c.title)}</strong></td><td>${escHtml(c.message || c.body || '')}</td><td>${statusBadge(c.status || 'sent')}</td><td class="num">${Number(c.sent_count || 0)}</td></tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No notification campaigns sent yet.</div>'}
      </div>
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Recent Delivery Logs (${logItems.length})</h3></div>
      <div class="table-wrap">
        ${logItems.length ? `
          <table>
            <thead><tr><th>Time</th><th>Title</th><th>Channel</th><th>Status</th></tr></thead>
            <tbody>
              ${logItems.slice(0, 50).map((l) => `<tr><td>${fmtDateTime(l.created_at)}</td><td>${escHtml(l.title || l.event_type || '—')}</td><td>${escHtml(l.channel || 'push')}</td><td>${statusBadge(l.status || 'sent')}</td></tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No delivery logs recorded yet.</div>'}
      </div>
    </div>`;

  el.querySelector('#runNotifRemBtn')?.addEventListener('click', () =>
    ctx.runAction(async () => {
      await apiFetch('/api/admin/notifications/credit-reminders/run', { method: 'POST', body: {} });
      ctx.toast('Credit reminder push dispatch triggered.');
      ctx.reload();
    })
  );
  el.querySelector('#sendCampBtn').onclick = () => {
    ctx.openModal({
      title: 'Send Notification Campaign',
      body: `
        <form id="mCamp">
          <div class="field"><label>Title *</label><input class="input" name="title" required placeholder="e.g. New Fertilizer Stock Arrived" /></div>
          <div class="field"><label>Message *</label><textarea class="textarea" name="message" required></textarea></div>
          <div class="field"><label>Audience</label>
            <select class="select" name="audience">
              <option value="all_active">All Active Farmers</option>
              <option value="overdue_credit">Farmers with Overdue Credit</option>
            </select>
          </div>
        </form>`,
      confirmText: 'Send Notification',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mCamp'));
        await apiFetch('/api/admin/notifications/campaigns', {
          method: 'POST',
          body: { title: fd.get('title'), message: fd.get('message'), body: fd.get('message'), audience: fd.get('audience') },
        });
        ctx.toast('Notification campaign dispatched.');
        ctx.reload();
      },
    });
  };
}

export async function renderWhatsApp(el, ctx) {
  const [ov, msgs] = await Promise.all([
    apiFetch('/api/admin/whatsapp/overview').catch(() => ({})),
    apiFetch('/api/admin/whatsapp/messages').catch(() => ({ items: [] })),
  ]);
  const msgItems = msgs.items || [];

  el.innerHTML = `
    <div class="toolbar">
      <div>WhatsApp API: ${ov.configured === false ? statusBadge('inactive') : statusBadge('active')}</div>
      <div class="spacer"></div>
      <button id="waManualBtn" class="btn btn-primary btn-sm">+ Send WhatsApp Message</button>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card accent"><div class="kpi-label">Sent Messages</div><div class="kpi-value">${Number(ov.sent_count ?? ov.total_sent ?? 0)}</div></div>
      <div class="kpi-card danger"><div class="kpi-label">Failed Messages</div><div class="kpi-value">${Number(ov.failed_count ?? ov.total_failed ?? 0)}</div></div>
      <div class="kpi-card"><div class="kpi-label">Opted-In Farmers</div><div class="kpi-value">${Number(ov.opted_in_farmers ?? 0)}</div></div>
    </div>

    <div class="panel">
      <div class="panel-head"><h3>WhatsApp Message History (${msgItems.length})</h3></div>
      <div class="table-wrap">
        ${msgItems.length ? `
          <table>
            <thead><tr><th>Time</th><th>To</th><th>Template / Type</th><th>Status</th><th>Action</th></tr></thead>
            <tbody>
              ${msgItems.map((m) => `
                <tr>
                  <td>${fmtDateTime(m.created_at)}</td>
                  <td class="mono">${escHtml(m.phone_number || m.recipient_phone || '—')}</td>
                  <td>${escHtml(m.template_key || m.message_type || 'manual')}</td>
                  <td>${statusBadge(m.status)}</td>
                  <td>${m.status === 'failed' ? `<button class="btn btn-soft btn-sm" data-retry-wa="${escHtml(m.id)}">Retry</button>` : '—'}</td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No WhatsApp messages logged yet.</div>'}
      </div>
    </div>`;

  el.querySelectorAll('[data-retry-wa]').forEach((b) => b.onclick = () =>
    ctx.runAction(async () => {
      await apiFetch(`/api/admin/whatsapp/retry/${b.dataset.retryWa}`, { method: 'POST', body: {} });
      ctx.toast('Retry queued.');
      ctx.reload();
    })
  );
  el.querySelector('#waManualBtn').onclick = async () => {
    const fRes = await apiFetch('/api/admin/farmers');
    const farmers = fRes.items || [];
    ctx.openModal({
      title: 'Send Manual WhatsApp Message',
      body: `
        <form id="mWaMan">
          <div class="field"><label>Farmer *</label>
            <select class="select" name="farmer_id" required>
              ${farmers.map((f) => `<option value="${escHtml(f.id)}">${escHtml(f.full_name)} (${escHtml(f.mobile_number)})</option>`).join('')}
            </select>
          </div>
          <div class="field"><label>Message *</label><textarea class="textarea" name="message" required></textarea></div>
        </form>`,
      confirmText: 'Send Message',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mWaMan'));
        await apiFetch('/api/admin/whatsapp/send-manual', {
          method: 'POST',
          body: { farmer_id: fd.get('farmer_id'), message: fd.get('message') },
        });
        ctx.toast('WhatsApp message sent/queued.');
        ctx.reload();
      },
    });
  };
}

export async function renderReports(el, ctx) {
  const isMaster = ctx.user.role === 'master_admin';
  const [biz, credit, profit, recon] = await Promise.all([
    apiFetch('/api/admin/reports/business').catch(() => ({})),
    apiFetch('/api/admin/reports/credit').catch(() => ({})),
    isMaster ? apiFetch('/api/admin/reports/profit').catch(() => ({})) : Promise.resolve(null),
    isMaster ? apiFetch('/api/admin/reconcile-balances').catch(() => null) : Promise.resolve(null),
  ]);

  const kvCards = (obj) => {
    const entries = Object.entries(obj || {}).filter(([, v]) => typeof v !== 'object' || v === null);
    if (!entries.length) return '<div class="empty-state">No summary metrics available.</div>';
    return `<div class="kv-grid">${entries.map(([k, v]) => `
      <div class="kv-item">
        <div class="k">${escHtml(k.replace(/_/g, ' '))}</div>
        <div class="v">${typeof v === 'number' && /amount|total|sales|revenue|profit|due|outstanding|collection|value/i.test(k) ? fmtInr(v) : escHtml(String(v ?? '—'))}</div>
      </div>`).join('')}</div>`;
  };

  el.innerHTML = `
    <div class="toolbar no-print">
      <div class="text-muted">Live financial &amp; ledger reports from your configured database</div>
      <div class="spacer"></div>
      <button class="btn btn-secondary btn-sm" onclick="window.print()">Print Report</button>
    </div>
    <div class="panel"><div class="panel-head"><h3>Business Report</h3></div><div class="panel-body">${kvCards(biz)}</div></div>
    <div class="panel"><div class="panel-head"><h3>Credit &amp; Collection Report</h3></div><div class="panel-body">${kvCards(credit)}</div></div>
    ${profit ? `<div class="panel"><div class="panel-head"><h3>Profitability Report (Master Admin)</h3></div><div class="panel-body">${kvCards(profit)}</div></div>` : ''}
    ${recon ? `<div class="panel"><div class="panel-head"><h3>Ledger Balance Reconciliation</h3></div><div class="panel-body">${kvCards(recon)}</div></div>` : ''}`;
}

export async function renderStaff(el, ctx) {
  const res = await apiFetch('/api/master/staff');
  const items = res.items || [];
  const isMaster = ctx.user.role === 'master_admin';

  el.innerHTML = `
    <div class="toolbar">
      <div class="text-muted">Individual staff accounts with server-enforced RBAC</div>
      <div class="spacer"></div>
      ${isMaster ? '<button id="addStaffBtn" class="btn btn-primary btn-sm">+ Create Staff Account</button>' : ''}
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Staff &amp; Admin Users (${items.length})</h3></div>
      <div class="table-wrap">
        ${items.length ? `
          <table>
            <thead><tr><th>Name</th><th>Email</th><th>Role</th><th>Last Login</th><th>Status</th><th>Actions</th></tr></thead>
            <tbody>
              ${items.map((s) => `
                <tr>
                  <td><strong>${escHtml(s.full_name)}</strong></td>
                  <td class="mono">${escHtml(s.email)}</td>
                  <td><span class="badge badge-blue">${escHtml(roleLabel(s.role))}</span></td>
                  <td>${fmtDateTime(s.last_login_at)}</td>
                  <td>${statusBadge(s.is_active ? 'active' : 'suspended')}</td>
                  <td>${isMaster ? `<button class="btn btn-secondary btn-sm" data-edit-staff="${escHtml(s.id)}">Manage</button>` : '—'}</td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No staff users found.</div>'}
      </div>
    </div>`;

  const roles = ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff', 'field_officer', 'stock_manager'];
  const byId = new Map(items.map((s) => [s.id, s]));

  el.querySelector('#addStaffBtn')?.addEventListener('click', () => {
    ctx.openModal({
      title: 'Create Staff Account',
      body: `
        <form id="mAddStaff">
          <div class="form-grid">
            <div class="field"><label>Full Name *</label><input class="input" name="full_name" required /></div>
            <div class="field"><label>Email *</label><input class="input" type="email" name="email" required /></div>
            <div class="field"><label>Mobile</label><input class="input" name="mobile_number" /></div>
            <div class="field"><label>Role *</label><select class="select" name="role">${roles.map((r) => `<option value="${r}">${roleLabel(r)}</option>`).join('')}</select></div>
          </div>
          <div class="field"><label>Initial Password (min 8 chars) *</label><input class="input" type="password" name="password" minlength="8" required /></div>
        </form>`,
      confirmText: 'Create Account',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mAddStaff'));
        await apiFetch('/api/master/staff', {
          method: 'POST',
          body: { full_name: fd.get('full_name'), email: fd.get('email'), mobile_number: fd.get('mobile_number'), role: fd.get('role'), password: fd.get('password') },
        });
        ctx.toast('Staff account created.');
        ctx.reload();
      },
    });
  });

  el.querySelectorAll('[data-edit-staff]').forEach((b) => b.onclick = () => {
    const s = byId.get(b.dataset.editStaff);
    ctx.openModal({
      title: `Manage Staff — ${s.full_name}`,
      body: `
        <form id="mEditStaff">
          <div class="form-grid">
            <div class="field"><label>Full Name</label><input class="input" name="full_name" value="${escHtml(s.full_name)}" required /></div>
            <div class="field"><label>Role</label><select class="select" name="role">${roles.map((r) => `<option value="${r}" ${s.role === r ? 'selected' : ''}>${roleLabel(r)}</option>`).join('')}</select></div>
          </div>
          <div class="field"><label>Reset Password (leave blank to keep current)</label><input class="input" type="password" name="new_password" minlength="8" placeholder="Min 8 characters" /></div>
          <label class="form-check"><input type="checkbox" name="is_active" ${s.is_active ? 'checked' : ''} /> Account Active</label>
        </form>`,
      confirmText: 'Save Staff Settings',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mEditStaff'));
        const body = { full_name: fd.get('full_name'), role: fd.get('role'), is_active: fd.get('is_active') === 'on' };
        if (fd.get('new_password')) body.new_password = fd.get('new_password');
        await apiFetch(`/api/master/staff/${s.id}`, { method: 'PATCH', body });
        ctx.toast('Staff permissions updated.');
        ctx.reload();
      },
    });
  });
}

export async function renderSettings(el, ctx) {
  const isMaster = ctx.user.role === 'master_admin';
  const [settings, auditRes, authRes] = await Promise.all([
    apiFetch('/api/master/settings'),
    isMaster ? apiFetch('/api/master/audit-logs').catch(() => ({ items: [] })) : Promise.resolve({ items: [] }),
    apiFetch('/api/admin/auth-logs').catch(() => ({ items: [] })),
  ]);
  const auditLogs = auditRes.items || [];
  const authLogs = authRes.items || [];

  el.innerHTML = `
    <div class="panel">
      <div class="panel-head"><h3>Integration Health (Read-Only Flags — No Secrets Exposed)</h3></div>
      <div class="panel-body kv-grid">
        <div class="kv-item"><div class="k">MiniMoth OTP</div><div class="v">${statusBadge(settings.minimoth_configured ? 'active' : 'inactive')}</div></div>
        <div class="kv-item"><div class="k">WhatsApp Cloud API</div><div class="v">${statusBadge(settings.whatsapp_configured ? 'active' : 'inactive')}</div></div>
        <div class="kv-item"><div class="k">Admin Reset Email (Resend)</div><div class="v">${statusBadge(settings.reset_email_configured ? 'active' : 'inactive')}</div></div>
        <div class="kv-item"><div class="k">SMS Provider</div><div class="v">${escHtml(settings.sms_provider || 'minimoth')}</div></div>
      </div>
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Business &amp; Billing Settings</h3></div>
      <form id="settingsForm" class="panel-body">
        <div class="form-grid-3">
          <div class="field"><label>Business Name</label><input class="input" name="business_name" value="${escHtml(settings.business_name || 'SRI KUMARAN AGRO SERVICE')}" ${!isMaster ? 'disabled' : ''} /></div>
          <div class="field"><label>Phone</label><input class="input" name="phone" value="${escHtml(settings.phone || '')}" ${!isMaster ? 'disabled' : ''} /></div>
          <div class="field"><label>Email</label><input class="input" name="email" value="${escHtml(settings.email || '')}" ${!isMaster ? 'disabled' : ''} /></div>
          <div class="field"><label>GSTIN</label><input class="input" name="gstin" value="${escHtml(settings.gstin || '')}" ${!isMaster ? 'disabled' : ''} /></div>
          <div class="field"><label>Invoice Prefix</label><input class="input" name="invoice_prefix" value="${escHtml(settings.invoice_prefix || 'SKAS-INV-')}" ${!isMaster ? 'disabled' : ''} /></div>
          <div class="field"><label>Receipt Prefix</label><input class="input" name="receipt_prefix" value="${escHtml(settings.receipt_prefix || 'SKAS-RCP-')}" ${!isMaster ? 'disabled' : ''} /></div>
          <div class="field"><label>Default Credit Limit (₹)</label><input class="input" type="number" name="credit_default_limit" value="${Number(settings.credit_default_limit || 0)}" ${!isMaster ? 'disabled' : ''} /></div>
          <div class="field"><label>Default Due Days</label><input class="input" type="number" name="credit_default_due_days" value="${Number(settings.credit_default_due_days || 30)}" ${!isMaster ? 'disabled' : ''} /></div>
          <div class="field"><label>Default Stock Alert</label><input class="input" type="number" name="stock_alert_default" value="${Number(settings.stock_alert_default || 10)}" ${!isMaster ? 'disabled' : ''} /></div>
        </div>
        <div class="field"><label>Address</label><textarea class="textarea" name="address" ${!isMaster ? 'disabled' : ''}>${escHtml(settings.address || '')}</textarea></div>
        ${isMaster ? '<button class="btn btn-primary btn-sm" type="submit">Save Business Settings</button>' : ''}
      </form>
    </div>

    ${isMaster ? `
      <div class="panel">
        <div class="panel-head"><h3>Audit Logs (Latest ${auditLogs.length})</h3></div>
        <div class="table-wrap">
          ${auditLogs.length ? `
            <table>
              <thead><tr><th>Time</th><th>Action</th><th>Role</th><th>Entity</th><th>Reason</th></tr></thead>
              <tbody>
                ${auditLogs.slice(0, 40).map((a) => `<tr><td>${fmtDateTime(a.created_at)}</td><td class="mono">${escHtml(a.action)}</td><td>${escHtml(roleLabel(a.actor_role || ''))}</td><td>${escHtml(a.entity_type || '—')}</td><td>${escHtml(a.reason || '—')}</td></tr>`).join('')}
              </tbody>
            </table>` : '<div class="empty-state">No audit logs recorded.</div>'}
        </div>
      </div>` : ''}

    <div class="panel">
      <div class="panel-head"><h3>Authentication Logs (Latest ${authLogs.length})</h3></div>
      <div class="table-wrap">
        ${authLogs.length ? `
          <table>
            <thead><tr><th>Time</th><th>Event</th><th>Role</th><th>Outcome</th></tr></thead>
            <tbody>
              ${authLogs.slice(0, 40).map((a) => `<tr><td>${fmtDateTime(a.created_at)}</td><td class="mono">${escHtml(a.event_type || a.action || '—')}</td><td>${escHtml(roleLabel(a.role || a.actor_role || ''))}</td><td>${statusBadge(a.status || (a.success === false ? 'failed' : 'active'))}</td></tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No authentication logs recorded.</div>'}
      </div>
    </div>`;

  el.querySelector('#settingsForm')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    await ctx.runAction(async () => {
      await apiFetch('/api/master/settings', {
        method: 'PUT',
        body: {
          ...settings,
          business_name: fd.get('business_name'),
          phone: fd.get('phone'),
          email: fd.get('email'),
          gstin: fd.get('gstin'),
          address: fd.get('address'),
          invoice_prefix: fd.get('invoice_prefix'),
          receipt_prefix: fd.get('receipt_prefix'),
          credit_default_limit: Number(fd.get('credit_default_limit') || 0),
          credit_default_due_days: Number(fd.get('credit_default_due_days') || 30),
          stock_alert_default: Number(fd.get('stock_alert_default') || 10),
        },
      });
      ctx.toast('Business settings saved.');
      ctx.reload();
    });
  });
}
