import {
  apiFetch, downloadAuthenticatedFile, escHtml, fmtInr, fmtDate, fmtDateTime,
  statusBadge, renderBarChart,
} from './api.js';

function genIdemKey(prefix) {
  const rand = (globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`);
  return `${prefix}-${rand}`;
}

export async function renderOverview(el, ctx) {
  const range = ctx.state.dashRange || 'last_30_days';
  const canMaster = ['master_admin', 'branch_manager'].includes(ctx.user.role);

  if (!canMaster) {
    // Role-appropriate operational overview without hitting master-only endpoints
    const [farmersRes, billsRes] = await Promise.all([
      apiFetch('/api/admin/farmers').catch(() => ({ items: [] })),
      apiFetch('/api/admin/bills').catch(() => ({ items: [] })),
    ]);
    const farmers = farmersRes.items || [];
    const bills = (billsRes.items || []).filter((b) => !b.is_cancelled);
    const totalOut = farmers.reduce((s, f) => s + Math.max(0, Number(f.outstanding_balance || 0)), 0);
    el.innerHTML = `
      <div class="kpi-grid">
        <div class="kpi-card accent"><div class="kpi-label">Registered Farmers</div><div class="kpi-value">${farmers.length}</div><div class="kpi-sub">Active &amp; synced</div></div>
        <div class="kpi-card"><div class="kpi-label">Recent Bills</div><div class="kpi-value">${bills.length}</div><div class="kpi-sub">Latest 200 records</div></div>
        <div class="kpi-card warn"><div class="kpi-label">Total Outstanding</div><div class="kpi-value">${fmtInr(totalOut)}</div><div class="kpi-sub">Live farmer ledger</div></div>
      </div>
      <div class="panel">
        <div class="panel-head"><h3>Quick Actions</h3></div>
        <div class="panel-body actions-row">
          ${ctx.canAccess('bills') ? `<button class="btn btn-primary" data-go="bills">Manage Bills</button>` : ''}
          ${ctx.canAccess('payments') ? `<button class="btn btn-soft" data-go="payments">Record Payment</button>` : ''}
          ${ctx.canAccess('farmers') ? `<button class="btn btn-secondary" data-go="farmers">View Farmers</button>` : ''}
          ${ctx.canAccess('visits') ? `<button class="btn btn-secondary" data-go="visits">Field Visits</button>` : ''}
          ${ctx.canAccess('products') ? `<button class="btn btn-secondary" data-go="products">Inventory</button>` : ''}
        </div>
      </div>`;
    el.querySelectorAll('[data-go]').forEach((b) => b.onclick = () => ctx.navigate(b.dataset.go));
    return;
  }

  const d = await apiFetch(`/api/master/dashboard?range=${encodeURIComponent(range)}`);
  ctx.setBadge('approvals', d.pending_farmer_requests || 0);
  ctx.setBadge('visits', d.pending_visits || 0);

  el.innerHTML = `
    <div class="toolbar">
      <select id="dashRangeSelect" class="select">
        <option value="today" ${range === 'today' ? 'selected' : ''}>Today</option>
        <option value="last_7_days" ${range === 'last_7_days' ? 'selected' : ''}>Last 7 Days</option>
        <option value="last_30_days" ${range === 'last_30_days' ? 'selected' : ''}>Last 30 Days</option>
        <option value="this_month" ${range === 'this_month' ? 'selected' : ''}>This Month</option>
      </select>
      <div class="spacer"></div>
      <div class="actions-row">
        <button class="btn btn-primary btn-sm" data-go="bills">+ New Bill</button>
        <button class="btn btn-soft btn-sm" data-go="payments">+ Record Payment</button>
        <button class="btn btn-secondary btn-sm" data-go="approvals">Approvals (${Number(d.pending_farmer_requests || 0)})</button>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card accent"><div class="kpi-label">Today's Sales</div><div class="kpi-value">${fmtInr(d.today_sales)}</div><div class="kpi-sub">Range: ${fmtInr(d.range_sales)}</div></div>
      <div class="kpi-card"><div class="kpi-label">Monthly Sales</div><div class="kpi-value">${fmtInr(d.monthly_sales)}</div><div class="kpi-sub">Current calendar month</div></div>
      <div class="kpi-card accent"><div class="kpi-label">Today's Collections</div><div class="kpi-value">${fmtInr(d.today_collections)}</div><div class="kpi-sub">Confirmed payments</div></div>
      <div class="kpi-card ${Number(d.total_outstanding) > 0 ? 'warn' : ''}"><div class="kpi-label">Total Outstanding Credit</div><div class="kpi-value">${fmtInr(d.total_outstanding)}</div><div class="kpi-sub">${Number(d.overdue_farmer_accounts || 0)} overdue accounts</div></div>
      <div class="kpi-card"><div class="kpi-label">Farmers</div><div class="kpi-value">${Number(d.active_farmers || 0)} / ${Number(d.total_farmers || 0)}</div><div class="kpi-sub">${Number(d.pending_farmer_requests || 0)} pending approval</div></div>
      <div class="kpi-card ${Number(d.low_stock_products) > 0 ? 'danger' : ''}"><div class="kpi-label">Stock Value</div><div class="kpi-value">${fmtInr(d.total_stock_value)}</div><div class="kpi-sub">${Number(d.low_stock_products || 0)} low-stock items</div></div>
      <div class="kpi-card"><div class="kpi-label">Field Visits</div><div class="kpi-value">${Number(d.pending_visits || 0)}</div><div class="kpi-sub">${Number(d.today_field_visits || 0)} scheduled/new today</div></div>
      <div class="kpi-card"><div class="kpi-label">Staff Activity Today</div><div class="kpi-value">${Number(d.staff_activity_today || 0)}</div><div class="kpi-sub">Audited actions</div></div>
    </div>

    <div class="grid-2">
      <div class="panel">
        <div class="panel-head"><h3>Daily Sales</h3><span class="text-subtle">${escHtml(d.from)} → ${escHtml(d.to)}</span></div>
        <div class="panel-body">${renderBarChart(d.daily_sales_chart, { color: '#0f6b47' })}</div>
      </div>
      <div class="panel">
        <div class="panel-head"><h3>Monthly Revenue (6 Months)</h3></div>
        <div class="panel-body">${renderBarChart(d.monthly_revenue_chart, { color: '#0b4f35' })}</div>
      </div>
      <div class="panel">
        <div class="panel-head"><h3>Collections Trend</h3></div>
        <div class="panel-body">${renderBarChart(d.collection_chart, { color: '#0d7a47' })}</div>
      </div>
      <div class="panel">
        <div class="panel-head"><h3>Outstanding Credit Aging</h3></div>
        <div class="panel-body">${renderBarChart(d.outstanding_chart, { color: '#b45309' })}</div>
      </div>
      <div class="panel">
        <div class="panel-head"><h3>Top Products</h3></div>
        <div class="panel-body">${renderBarChart(d.product_sales_chart, { color: '#1d4ed8' })}</div>
      </div>
      <div class="panel">
        <div class="panel-head"><h3>Farmer Growth</h3></div>
        <div class="panel-body">${renderBarChart(d.farmer_growth_chart, { color: '#0f766e', formatVal: (v) => `${Math.round(v)} farmers` })}</div>
      </div>
    </div>`;

  el.querySelector('#dashRangeSelect')?.addEventListener('change', (e) => {
    ctx.state.dashRange = e.target.value;
    ctx.reload();
  });
  el.querySelectorAll('[data-go]').forEach((b) => b.onclick = () => ctx.navigate(b.dataset.go));
}

export async function renderFarmers(el, ctx) {
  const q = ctx.state.farmerSearch || '';
  const filter = ctx.state.farmerFilter || 'all';
  const res = await apiFetch(`/api/admin/farmers${q ? `?q=${encodeURIComponent(q)}` : ''}`);
  let items = res.items || [];
  if (filter === 'approved') items = items.filter((f) => f.is_approved && f.is_active);
  if (filter === 'pending') items = items.filter((f) => !f.is_approved);
  if (filter === 'suspended') items = items.filter((f) => !f.is_active);
  if (filter === 'due') items = items.filter((f) => Number(f.outstanding_balance || 0) > 0);

  const canCreate = ['master_admin', 'branch_manager', 'billing_staff'].includes(ctx.user.role);
  const canEdit = ['master_admin', 'branch_manager'].includes(ctx.user.role);
  const isMaster = ctx.user.role === 'master_admin';

  el.innerHTML = `
    <div class="toolbar">
      <input id="farmerSearchInput" class="input" placeholder="Search name, code, mobile, village…" value="${escHtml(q)}" />
      <select id="farmerFilterSelect" class="select">
        <option value="all" ${filter === 'all' ? 'selected' : ''}>All Farmers</option>
        <option value="approved" ${filter === 'approved' ? 'selected' : ''}>Active &amp; Approved</option>
        <option value="pending" ${filter === 'pending' ? 'selected' : ''}>Pending Approval</option>
        <option value="due" ${filter === 'due' ? 'selected' : ''}>With Outstanding Due</option>
        <option value="suspended" ${filter === 'suspended' ? 'selected' : ''}>Suspended</option>
      </select>
      <button id="farmerSearchBtn" class="btn btn-secondary btn-sm">Search</button>
      <div class="spacer"></div>
      ${canCreate ? '<button id="addFarmerBtn" class="btn btn-primary btn-sm">+ Add Farmer</button>' : ''}
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Farmers Directory (${items.length})</h3></div>
      <div class="table-wrap">
        ${items.length ? `
          <table>
            <thead>
              <tr>
                <th>Code</th><th>Farmer</th><th>Mobile</th><th>Village</th>
                <th class="num">Credit Limit</th><th class="num">Outstanding</th>
                <th>Status</th><th>Actions</th>
              </tr>
            </thead>
            <tbody>
              ${items.map((f) => `
                <tr>
                  <td class="mono">${escHtml(f.farmer_code)}</td>
                  <td><strong>${escHtml(f.full_name)}</strong>${f.gstin ? `<div class="text-subtle" style="font-size:11px">GST: ${escHtml(f.gstin)}</div>` : ''}</td>
                  <td class="mono">${escHtml(f.mobile_number)}</td>
                  <td>${escHtml(f.village || '—')}${f.district ? `, ${escHtml(f.district)}` : ''}</td>
                  <td class="num">${fmtInr(f.credit_limit)}</td>
                  <td class="num ${Number(f.outstanding_balance) > 0 ? 'text-danger fw-600' : ''}">${fmtInr(f.outstanding_balance)}</td>
                  <td>
                    ${!f.is_approved ? statusBadge(f.approval_status === 'new' ? 'new' : f.approval_status === 'pending_review' ? 'pending_review' : 'pending') : f.is_active ? statusBadge('active') : statusBadge('suspended')}
                    ${f.credit_status && f.credit_status !== 'active' ? ` ${statusBadge(f.credit_status)}` : ''}
                  </td>
                  <td>
                    <div class="actions-row">
                      <button class="btn btn-soft btn-sm" data-pb="${escHtml(f.id)}">Passbook</button>
                      ${canEdit ? `<button class="btn btn-secondary btn-sm" data-edit-farmer="${escHtml(f.id)}">Edit</button>` : ''}
                      ${isMaster ? `<button class="btn btn-secondary btn-sm" data-credit-farmer="${escHtml(f.id)}">Credit</button>` : ''}
                      ${canEdit && !f.is_approved ? `<button class="btn btn-primary btn-sm" data-approve-farmer="${escHtml(f.id)}">Approve</button>` : ''}
                      ${canEdit ? `<button class="btn btn-secondary btn-sm" data-toggle-farmer="${escHtml(f.id)}" data-active="${f.is_active ? '1' : '0'}">${f.is_active ? 'Suspend' : 'Activate'}</button>` : ''}
                    </div>
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No farmers match this filter.</div>'}
      </div>
    </div>`;

  const byId = new Map(items.map((f) => [f.id, f]));
  el.querySelector('#farmerSearchBtn').onclick = () => {
    ctx.state.farmerSearch = el.querySelector('#farmerSearchInput').value.trim();
    ctx.reload();
  };
  el.querySelector('#farmerSearchInput').addEventListener('keydown', (e) => {
    if (e.key === 'Enter') el.querySelector('#farmerSearchBtn').click();
  });
  el.querySelector('#farmerFilterSelect').onchange = (e) => {
    ctx.state.farmerFilter = e.target.value;
    ctx.reload();
  };
  el.querySelectorAll('[data-pb]').forEach((b) => b.onclick = () => {
    ctx.state.passbookFarmerId = b.dataset.pb;
    ctx.navigate('passbook');
  });
  el.querySelector('#addFarmerBtn')?.addEventListener('click', () => {
    ctx.openModal({
      title: 'Add New Farmer',
      body: `
        <form id="mAddFarmer">
          <div class="form-grid">
            <div class="field"><label>Full Name *</label><input class="input" name="full_name" required /></div>
            <div class="field"><label>Mobile Number (10 digits) *</label><input class="input" name="mobile_number" pattern="[0-9+\\s-]{10,15}" required /></div>
            <div class="field"><label>Farmer Code (optional)</label><input class="input" name="farmer_code" placeholder="Auto-generated" /></div>
            <div class="field"><label>Village</label><input class="input" name="village" /></div>
            <div class="field"><label>District</label><input class="input" name="district" /></div>
            <div class="field"><label>Credit Limit (₹)</label><input class="input" name="credit_limit" type="number" min="0" step="0.01" value="10000" /></div>
            <div class="field"><label>Opening Balance (₹)</label><input class="input" name="opening_balance" type="number" min="0" step="0.01" value="0" /></div>
          </div>
        </form>`,
      confirmText: 'Create Farmer',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mAddFarmer'));
        await apiFetch('/api/admin/farmers', {
          method: 'POST',
          body: {
            full_name: fd.get('full_name'),
            mobile_number: fd.get('mobile_number'),
            farmer_code: fd.get('farmer_code') || undefined,
            village: fd.get('village'),
            district: fd.get('district'),
            credit_limit: Number(fd.get('credit_limit') || 0),
            opening_balance: Number(fd.get('opening_balance') || 0),
          },
        });
        ctx.toast('Farmer account created and synced.');
        ctx.reload();
      },
    });
  });

  el.querySelectorAll('[data-edit-farmer]').forEach((b) => b.onclick = () => {
    const f = byId.get(b.dataset.editFarmer);
    ctx.openModal({
      title: `Edit Profile — ${f.full_name}`,
      body: `
        <form id="mEditFarmer">
          <div class="form-grid">
            <div class="field"><label>Full Name</label><input class="input" name="full_name" value="${escHtml(f.full_name)}" required /></div>
            <div class="field"><label>Village</label><input class="input" name="village" value="${escHtml(f.village || '')}" /></div>
            <div class="field"><label>District</label><input class="input" name="district" value="${escHtml(f.district || '')}" /></div>
            <div class="field"><label>GSTIN</label><input class="input" name="gstin" value="${escHtml(f.gstin || '')}" /></div>
            <div class="field"><label>Address</label><input class="input" name="address" value="${escHtml(f.address || '')}" /></div>
            <div class="field"><label>Reason (audit log)</label><input class="input" name="reason" placeholder="Profile correction" /></div>
          </div>
          <label class="form-check"><input type="checkbox" name="is_approved" ${f.is_approved ? 'checked' : ''} /> Verified &amp; Approved (Unlocks Credit &amp; Official Certificates)</label>
        </form>`,
      confirmText: 'Save Profile',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mEditFarmer'));
        await apiFetch(`/api/admin/farmers/${f.id}/profile`, {
          method: 'PATCH',
          body: {
            full_name: fd.get('full_name'),
            village: fd.get('village'),
            district: fd.get('district'),
            gstin: fd.get('gstin'),
            address: fd.get('address'),
            reason: fd.get('reason'),
            is_approved: fd.get('is_approved') === 'on',
          },
        });
        ctx.toast('Farmer profile updated.');
        ctx.reload();
      },
    });
  });

  el.querySelectorAll('[data-credit-farmer]').forEach((b) => b.onclick = () => {
    const f = byId.get(b.dataset.creditFarmer);
    ctx.openModal({
      title: `Credit Control — ${f.full_name}`,
      body: `
        <form id="mCreditFarmer">
          <div class="form-grid">
            <div class="field"><label>Credit Limit (₹)</label><input class="input" name="credit_limit" type="number" min="0" step="0.01" value="${Number(f.credit_limit || 0)}" required /></div>
            <div class="field"><label>Due Period (Days)</label><input class="input" name="credit_due_period_days" type="number" min="0" value="${Number(f.credit_due_period_days ?? 30)}" /></div>
            <div class="field"><label>Credit Status</label>
              <select class="select" name="credit_status">
                <option value="active" ${f.credit_status === 'active' || !f.credit_status ? 'selected' : ''}>Active</option>
                <option value="on_hold" ${f.credit_status === 'on_hold' ? 'selected' : ''}>On Hold</option>
                <option value="disabled" ${f.credit_status === 'disabled' ? 'selected' : ''}>Disabled</option>
              </select>
            </div>
          </div>
          <div class="field"><label>Admin Notes</label><textarea class="textarea" name="credit_admin_notes">${escHtml(f.credit_admin_notes || '')}</textarea></div>
        </form>`,
      confirmText: 'Update Credit Settings',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mCreditFarmer'));
        await apiFetch(`/api/admin/farmers/${f.id}/credit`, {
          method: 'PATCH',
          body: {
            credit_limit: Number(fd.get('credit_limit') || 0),
            credit_due_period_days: Number(fd.get('credit_due_period_days') || 30),
            credit_status: fd.get('credit_status'),
            credit_admin_notes: fd.get('credit_admin_notes'),
          },
        });
        ctx.toast('Credit limit updated.');
        ctx.reload();
      },
    });
  });

  el.querySelectorAll('[data-approve-farmer]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(async () => {
      await apiFetch(`/api/admin/farmers/${b.dataset.approveFarmer}/profile`, {
        method: 'PATCH',
        body: { is_approved: true, is_active: true, reason: 'Approved via Admin Website' },
      });
      ctx.toast('Farmer profile approved. Verified features are now enabled.');
      ctx.reload();
    });
  });

  el.querySelectorAll('[data-toggle-farmer]').forEach((b) => b.onclick = async () => {
    const currentlyActive = b.dataset.active === '1';
    if (currentlyActive && !confirm('Suspend this farmer account? Their active app sessions will be invalidated.')) return;
    await ctx.runAction(async () => {
      await apiFetch(`/api/admin/farmers/${b.dataset.toggleFarmer}/status`, {
        method: 'PATCH',
        body: { is_active: !currentlyActive },
      });
      ctx.toast(currentlyActive ? 'Farmer suspended.' : 'Farmer activated.');
      ctx.reload();
    });
  });
}

export async function renderApprovals(el, ctx) {
  const data = await apiFetch('/api/admin/registration-requests');
  const pending = data.pending_farmers || [];
  const notifs = data.notifications || [];
  ctx.setBadge('approvals', pending.length);

  el.innerHTML = `
    <div class="panel">
      <div class="panel-head">
        <h3>Farmer Profile Reviews (${pending.length})</h3>
        <span class="text-subtle">New farmers can sign in via OTP and view their dashboard; approve here to unlock credit &amp; verified services</span>
      </div>
      <div class="table-wrap">
        ${pending.length ? `
          <table>
            <thead><tr><th>Code</th><th>Name</th><th>Mobile</th><th>Location</th><th>Status</th><th>Joined</th><th>Actions</th></tr></thead>
            <tbody>
              ${pending.map((f) => `
                <tr>
                  <td class="mono">${escHtml(f.farmer_code || '—')}</td>
                  <td><strong>${escHtml(f.full_name || 'Profile Incomplete')}</strong></td>
                  <td class="mono">${escHtml(f.mobile_number)}</td>
                  <td>${escHtml([f.village, f.block_taluk, f.district, f.state].filter(Boolean).join(', ') || '—')}</td>
                  <td>${statusBadge(f.approval_status === 'new' ? 'new' : f.approval_status === 'pending_review' ? 'pending_review' : 'pending')}</td>
                  <td>${fmtDateTime(f.created_at)}</td>
                  <td>
                    <div class="actions-row">
                      <button class="btn btn-primary btn-sm" data-app="${escHtml(f.id)}">Approve</button>
                      <button class="btn btn-danger-soft btn-sm" data-rej="${escHtml(f.id)}">Reject / Disable</button>
                    </div>
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">All farmer registration requests are processed.</div>'}
      </div>
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Registration Request Notifications (${notifs.length})</h3></div>
      <div class="table-wrap">
        ${notifs.length ? `
          <table>
            <thead><tr><th>Title</th><th>Details</th><th>Received</th></tr></thead>
            <tbody>
              ${notifs.map((n) => `
                <tr>
                  <td><strong>${escHtml(n.title || 'Registration Request')}</strong></td>
                  <td>${escHtml(n.message || '')}</td>
                  <td>${fmtDateTime(n.created_at)}</td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No registration notification logs yet.</div>'}
      </div>
    </div>`;

  el.querySelectorAll('[data-app]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(async () => {
      await apiFetch(`/api/admin/farmers/${b.dataset.app}/profile`, {
        method: 'PATCH',
        body: { is_approved: true, is_active: true, reason: 'Approved via Admin Website' },
      });
      ctx.toast('Farmer approved! Credit and verified services are now enabled.');
      ctx.reload();
    });
  });
  el.querySelectorAll('[data-rej]').forEach((b) => b.onclick = async () => {
    if (!confirm('Disable this registration request?')) return;
    await ctx.runAction(async () => {
      await apiFetch(`/api/admin/farmers/${b.dataset.rej}/status`, {
        method: 'PATCH',
        body: { is_active: false },
      });
      ctx.toast('Request disabled.', 'warn');
      ctx.reload();
    });
  });
}

export async function renderBills(el, ctx) {
  const q = ctx.state.billSearch || '';
  const status = ctx.state.billStatus || '';
  const params = new URLSearchParams();
  if (q) params.set('q', q);
  if (status) params.set('status', status);
  const res = await apiFetch(`/api/admin/bills${params.toString() ? `?${params}` : ''}`);
  const items = res.items || [];
  const canCreate = ['master_admin', 'billing_staff'].includes(ctx.user.role);
  const canEdit = ['master_admin', 'branch_manager', 'billing_staff'].includes(ctx.user.role);
  const isMaster = ctx.user.role === 'master_admin';

  el.innerHTML = `
    <div class="toolbar">
      <input id="billSearchInput" class="input" placeholder="Search bill #, farmer, mobile…" value="${escHtml(q)}" />
      <select id="billStatusSelect" class="select">
        <option value="">All Statuses</option>
        <option value="unpaid" ${status === 'unpaid' ? 'selected' : ''}>Unpaid</option>
        <option value="partial" ${status === 'partial' ? 'selected' : ''}>Partial</option>
        <option value="paid" ${status === 'paid' ? 'selected' : ''}>Paid</option>
        <option value="cancelled" ${status === 'cancelled' ? 'selected' : ''}>Cancelled</option>
      </select>
      <button id="billSearchBtn" class="btn btn-secondary btn-sm">Filter</button>
      <div class="spacer"></div>
      ${canCreate ? '<button id="newBillBtn" class="btn btn-primary btn-sm">+ Create Bill</button>' : ''}
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Bills &amp; Product Purchases (${items.length})</h3></div>
      <div class="table-wrap">
        ${items.length ? `
          <table>
            <thead>
              <tr>
                <th>Bill #</th><th>Date</th><th>Farmer</th><th>Items</th>
                <th class="num">Total</th><th class="num">Paid</th><th class="num">Due</th>
                <th>Status</th><th>Actions</th>
              </tr>
            </thead>
            <tbody>
              ${items.map((b) => `
                <tr>
                  <td class="mono fw-600">${escHtml(b.bill_number)}</td>
                  <td>${fmtDate(b.bill_date)}</td>
                  <td><strong>${escHtml(b.farmers?.full_name || '—')}</strong><div class="text-subtle" style="font-size:11px">${escHtml(b.farmers?.mobile_number || '')}</div></td>
                  <td>${(b.bill_items || []).length} item(s)</td>
                  <td class="num">${fmtInr(b.total_amount)}</td>
                  <td class="num text-success">${fmtInr(b.amount_paid)}</td>
                  <td class="num ${Number(b.balance_due) > 0 && !b.is_cancelled ? 'text-danger fw-600' : ''}">${fmtInr(b.balance_due)}</td>
                  <td>${statusBadge(b.is_cancelled ? 'cancelled' : (b.status || (Number(b.balance_due) <= 0 ? 'paid' : Number(b.amount_paid) > 0 ? 'partial' : 'unpaid')))}</td>
                  <td>
                    <div class="actions-row">
                      <button class="btn btn-secondary btn-sm" data-pdf-bill="${escHtml(b.id)}" data-num="${escHtml(b.bill_number)}">PDF</button>
                      <button class="btn btn-soft btn-sm" data-wa-bill="${escHtml(b.id)}">WhatsApp</button>
                      ${canEdit && !b.is_cancelled ? `<button class="btn btn-secondary btn-sm" data-edit-bill="${escHtml(b.id)}">Edit</button>` : ''}
                      ${isMaster && !b.is_cancelled ? `<button class="btn btn-danger-soft btn-sm" data-cancel-bill="${escHtml(b.id)}" data-num="${escHtml(b.bill_number)}">Cancel</button>` : ''}
                    </div>
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No bills found.</div>'}
      </div>
    </div>`;

  const byId = new Map(items.map((b) => [b.id, b]));
  el.querySelector('#billSearchBtn').onclick = () => {
    ctx.state.billSearch = el.querySelector('#billSearchInput').value.trim();
    ctx.reload();
  };
  el.querySelector('#billStatusSelect').onchange = (e) => {
    ctx.state.billStatus = e.target.value;
    ctx.reload();
  };
  el.querySelectorAll('[data-pdf-bill]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(() => downloadAuthenticatedFile(`/api/admin/bills/${b.dataset.pdfBill}/pdf`, `SKAS_Bill_${b.dataset.num}.pdf`));
  });
  el.querySelectorAll('[data-wa-bill]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(async () => {
      await apiFetch('/api/admin/whatsapp/send-bill', { method: 'POST', body: { bill_id: b.dataset.waBill } });
      ctx.toast('WhatsApp bill queued/sent.');
    });
  });
  el.querySelectorAll('[data-edit-bill]').forEach((b) => b.onclick = () => {
    const bill = byId.get(b.dataset.editBill);
    ctx.openModal({
      title: `Edit Bill Metadata — ${bill.bill_number}`,
      body: `
        <div class="alert alert-info">Line items and financial totals are immutable to preserve GST and ledger integrity. To change amounts, cancel the bill and issue a new one.</div>
        <form id="mEditBill">
          <div class="field"><label>Due Date</label><input class="input" type="date" name="due_date" value="${escHtml(String(bill.due_date || '').slice(0, 10))}" /></div>
          <div class="field"><label>Notes</label><textarea class="textarea" name="notes">${escHtml(bill.notes || '')}</textarea></div>
          <div class="field"><label>Reason (audit log)</label><input class="input" name="reason" placeholder="Updated due date or notes" /></div>
        </form>`,
      confirmText: 'Save Changes',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mEditBill'));
        await apiFetch(`/api/admin/bills/${bill.id}`, {
          method: 'PATCH',
          body: {
            due_date: fd.get('due_date') || undefined,
            notes: fd.get('notes'),
            reason: fd.get('reason'),
          },
        });
        ctx.toast('Bill metadata updated.');
        ctx.reload();
      },
    });
  });
  el.querySelectorAll('[data-cancel-bill]').forEach((b) => b.onclick = () => {
    ctx.openModal({
      title: `Cancel Bill — ${b.dataset.num}`,
      body: `
        <div class="alert alert-warning">Cancelling reverses inventory stock and ledger balances atomically and notifies the farmer.</div>
        <form id="mCancelBill">
          <div class="field"><label>Cancellation Reason *</label><textarea class="textarea" name="reason" minlength="3" required placeholder="State why this bill is cancelled"></textarea></div>
        </form>`,
      confirmText: 'Confirm Cancellation',
      confirmClass: 'btn-danger',
      onConfirm: async (root) => {
        const reason = root.querySelector('[name="reason"]').value.trim();
        await apiFetch(`/api/admin/bills/${b.dataset.cancelBill}/cancel`, { method: 'POST', body: { reason } });
        ctx.toast('Bill cancelled and reversed atomically.');
        ctx.reload();
      },
    });
  });

  el.querySelector('#newBillBtn')?.addEventListener('click', async () => {
    const [farmersRes, productsRes] = await Promise.all([
      apiFetch('/api/admin/farmers'),
      apiFetch('/api/admin/products'),
    ]);
    const farmers = (farmersRes.items || []).filter((f) => f.is_active && f.is_approved);
    const products = (productsRes.items || []).filter((p) => p.is_active);
    if (!farmers.length) return ctx.toast('Add and approve at least one farmer first.', 'warn');
    if (!products.length) return ctx.toast('Add at least one product first.', 'warn');

    const prodOpts = products.map((p) => `<option value="${escHtml(p.id)}" data-price="${Number(p.selling_price || 0)}" data-gst="${Number(p.gst_percent || 0)}" data-name="${escHtml(p.name)}">${escHtml(p.name)} (Stock: ${Number(p.current_stock || 0)} · ${fmtInr(p.selling_price)})</option>`).join('');
    const rowHtml = () => `
      <div class="bill-item-row">
        <select class="select" data-f="product">${prodOpts}</select>
        <input class="input" data-f="qty" type="number" min="0.01" step="0.01" value="1" placeholder="Qty" />
        <input class="input" data-f="price" type="number" min="0" step="0.01" value="${Number(products[0].selling_price || 0)}" placeholder="Price" />
        <input class="input" data-f="gst" type="number" min="0" max="28" step="0.01" value="${Number(products[0].gst_percent || 0)}" placeholder="GST%" />
        <input class="input" data-f="disc" type="number" min="0" step="0.01" value="0" placeholder="Disc" />
        <button type="button" class="btn btn-danger-soft btn-sm" data-rm-row>×</button>
      </div>`;

    ctx.openModal({
      title: 'Create Atomic Purchase Bill',
      large: true,
      body: `
        <form id="mNewBill">
          <div class="form-grid">
            <div class="field"><label>Farmer *</label>
              <select class="select" name="farmer_id" required>
                ${farmers.map((f) => `<option value="${escHtml(f.id)}">${escHtml(f.full_name)} (${escHtml(f.farmer_code)}) — Due: ${fmtInr(f.outstanding_balance)} / Limit: ${fmtInr(f.credit_limit)}</option>`).join('')}
              </select>
            </div>
            <div class="field"><label>Payment Mode</label>
              <select class="select" name="payment_mode">
                <option value="cash">Cash</option>
                <option value="upi">UPI</option>
                <option value="bank_transfer">Bank Transfer</option>
                <option value="cheque">Cheque</option>
              </select>
            </div>
          </div>
          <div style="display:flex;justify-content:space-between;align-items:center;margin:6px 0 8px;">
            <strong style="font-size:13px">Line Items (Product / Qty / Price / GST% / Discount)</strong>
            <button type="button" class="btn btn-soft btn-sm" id="addBillRowBtn">+ Add Item</button>
          </div>
          <div id="billRowsWrap">${rowHtml()}</div>
          <div class="form-grid" style="margin-top:12px;">
            <div class="field"><label>Amount Paid Now (₹)</label><input class="input" type="number" name="amount_paid" min="0" step="0.01" value="0" /></div>
            <div class="field"><label>Estimated Total</label><input class="input fw-700" id="billEstTotal" readonly value="₹0.00" /></div>
          </div>
          <div class="field"><label>Bill Notes</label><input class="input" name="notes" placeholder="Optional note for invoice" /></div>
          ${isMaster ? '<label class="form-check"><input type="checkbox" name="allow_negative_stock" /> Allow negative stock (Master Admin override)</label>' : ''}
        </form>`,
      confirmText: 'Issue Bill',
      onMount: (root) => {
        const wrap = root.querySelector('#billRowsWrap');
        const recalc = () => {
          let tot = 0;
          wrap.querySelectorAll('.bill-item-row').forEach((r) => {
            const qty = Number(r.querySelector('[data-f="qty"]').value || 0);
            const price = Number(r.querySelector('[data-f="price"]').value || 0);
            const gst = Number(r.querySelector('[data-f="gst"]').value || 0);
            const disc = Number(r.querySelector('[data-f="disc"]').value || 0);
            const taxable = Math.max(0, qty * price - disc);
            tot += taxable + (taxable * gst) / 100;
          });
          root.querySelector('#billEstTotal').value = fmtInr(tot);
        };
        const bindRow = (row) => {
          row.querySelector('[data-f="product"]').addEventListener('change', (e) => {
            const opt = e.target.selectedOptions[0];
            row.querySelector('[data-f="price"]').value = opt.dataset.price || 0;
            row.querySelector('[data-f="gst"]').value = opt.dataset.gst || 0;
            recalc();
          });
          row.querySelectorAll('input').forEach((i) => i.addEventListener('input', recalc));
          row.querySelector('[data-rm-row]').onclick = () => {
            if (wrap.querySelectorAll('.bill-item-row').length > 1) { row.remove(); recalc(); }
          };
        };
        bindRow(wrap.querySelector('.bill-item-row'));
        root.querySelector('#addBillRowBtn').onclick = () => {
          wrap.insertAdjacentHTML('beforeend', rowHtml());
          bindRow(wrap.lastElementChild);
          recalc();
        };
        recalc();
      },
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mNewBill'));
        const itemsPayload = [];
        root.querySelectorAll('.bill-item-row').forEach((r) => {
          const sel = r.querySelector('[data-f="product"]');
          const opt = sel.selectedOptions[0];
          itemsPayload.push({
            product_id: sel.value,
            product_name: opt.dataset.name,
            quantity: Number(r.querySelector('[data-f="qty"]').value || 0),
            unit_price: Number(r.querySelector('[data-f="price"]').value || 0),
            gst_percent: Number(r.querySelector('[data-f="gst"]').value || 0),
            discount_amount: Number(r.querySelector('[data-f="disc"]').value || 0),
          });
        });
        const created = await apiFetch('/api/admin/bills', {
          method: 'POST',
          body: {
            farmer_id: fd.get('farmer_id'),
            items: itemsPayload,
            amount_paid: Number(fd.get('amount_paid') || 0),
            payment_mode: fd.get('payment_mode'),
            notes: fd.get('notes'),
            allow_negative_stock: fd.get('allow_negative_stock') === 'on',
          },
        });
        ctx.toast(`Bill ${created.bill_number || ''} created & synced with Farmer App.`);
        ctx.reload();
      },
    });
  });
}

export async function renderPayments(el, ctx) {
  const q = ctx.state.paySearch || '';
  const res = await apiFetch(`/api/admin/payments${q ? `?q=${encodeURIComponent(q)}` : ''}`);
  const items = res.items || [];
  const canCreate = ['master_admin', 'billing_staff', 'collection_staff'].includes(ctx.user.role);

  el.innerHTML = `
    <div class="toolbar">
      <input id="paySearchInput" class="input" placeholder="Search receipt #, farmer, ref note…" value="${escHtml(q)}" />
      <button id="paySearchBtn" class="btn btn-secondary btn-sm">Search</button>
      <div class="spacer"></div>
      ${canCreate ? '<button id="newPayBtn" class="btn btn-primary btn-sm">+ Record Payment</button>' : ''}
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Payment Receipts (${items.length})</h3></div>
      <div class="table-wrap">
        ${items.length ? `
          <table>
            <thead><tr><th>Receipt #</th><th>Date</th><th>Farmer</th><th>Mode</th><th>Reference</th><th class="num">Amount</th><th>Status</th><th>Actions</th></tr></thead>
            <tbody>
              ${items.map((p) => `
                <tr>
                  <td class="mono fw-600">${escHtml(p.receipt_number || '—')}</td>
                  <td>${fmtDate(p.payment_date)}</td>
                  <td><strong>${escHtml(p.farmers?.full_name || '—')}</strong><div class="text-subtle" style="font-size:11px">${escHtml(p.farmers?.mobile_number || '')}</div></td>
                  <td style="text-transform:uppercase;font-size:12px">${escHtml(p.payment_mode || '—')}</td>
                  <td>${escHtml(p.reference_note || '—')}</td>
                  <td class="num text-success fw-600">${fmtInr(p.amount_paid)}</td>
                  <td>${statusBadge(p.status || 'confirmed')}</td>
                  <td>
                    <div class="actions-row">
                      <button class="btn btn-secondary btn-sm" data-pdf-pay="${escHtml(p.id)}" data-num="${escHtml(p.receipt_number)}">Receipt PDF</button>
                      <button class="btn btn-soft btn-sm" data-wa-pay="${escHtml(p.id)}">WhatsApp</button>
                    </div>
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No payments recorded yet.</div>'}
      </div>
    </div>`;

  el.querySelector('#paySearchBtn').onclick = () => {
    ctx.state.paySearch = el.querySelector('#paySearchInput').value.trim();
    ctx.reload();
  };
  el.querySelectorAll('[data-pdf-pay]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(() => downloadAuthenticatedFile(`/api/admin/payments/${b.dataset.pdfPay}/receipt.pdf`, `SKAS_Receipt_${b.dataset.num}.pdf`));
  });
  el.querySelectorAll('[data-wa-pay]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(async () => {
      await apiFetch('/api/admin/whatsapp/send-payment', { method: 'POST', body: { payment_id: b.dataset.waPay } });
      ctx.toast('WhatsApp receipt queued/sent.');
    });
  });

  el.querySelector('#newPayBtn')?.addEventListener('click', async () => {
    const farmersRes = await apiFetch('/api/admin/farmers');
    const farmers = (farmersRes.items || []).filter((f) => f.is_active);
    const idemKey = genIdemKey('PAY');
    ctx.openModal({
      title: 'Record Farmer Payment',
      body: `
        <form id="mNewPay">
          <div class="field"><label>Farmer *</label>
            <select class="select" name="farmer_id" required>
              ${farmers.map((f) => `<option value="${escHtml(f.id)}">${escHtml(f.full_name)} (${escHtml(f.farmer_code)}) — Due: ${fmtInr(f.outstanding_balance)}</option>`).join('')}
            </select>
          </div>
          <div class="form-grid">
            <div class="field"><label>Amount Paid (₹) *</label><input class="input" type="number" name="amount_paid" min="0.01" step="0.01" required /></div>
            <div class="field"><label>Payment Mode</label>
              <select class="select" name="payment_mode">
                <option value="cash">Cash</option>
                <option value="upi">UPI</option>
                <option value="bank_transfer">Bank Transfer</option>
                <option value="cheque">Cheque</option>
                <option value="other">Other</option>
              </select>
            </div>
          </div>
          <div class="field"><label>Reference / UTR / Note</label><input class="input" name="reference_note" placeholder="Optional UPI ref, cheque #, or note" /></div>
          <div class="text-subtle" style="font-size:11.5px">Idempotency Key: <span class="mono">${escHtml(idemKey)}</span> (prevents double-charging)</div>
        </form>`,
      confirmText: 'Record Payment',
      onConfirm: async (root) => {
        const fd = new FormData(root.querySelector('#mNewPay'));
        const resPay = await apiFetch('/api/admin/payments', {
          method: 'POST',
          body: {
            farmer_id: fd.get('farmer_id'),
            amount_paid: Number(fd.get('amount_paid')),
            payment_mode: fd.get('payment_mode'),
            reference_note: fd.get('reference_note'),
            idempotency_key: idemKey,
          },
        });
        ctx.toast(`Payment ${resPay.receipt_number || ''} recorded & allocated (FIFO).`);
        ctx.reload();
      },
    });
  });
}

export async function renderCredit(el, ctx) {
  const isMaster = ctx.user.role === 'master_admin';
  const [dash, overdue, overrides] = await Promise.all([
    apiFetch('/api/admin/credit-collection/dashboard').catch(() => null),
    apiFetch('/api/admin/overdue-bills').catch(() => ({ items: [] })),
    ['master_admin', 'billing_staff'].includes(ctx.user.role)
      ? apiFetch('/api/admin/credit-overrides').catch(() => ({ items: [] }))
      : Promise.resolve({ items: [] }),
  ]);
  const overdueItems = overdue.items || [];
  const ovItems = overrides.items || [];

  el.innerHTML = `
    <div class="toolbar">
      <div class="text-muted">Automated credit reminders &amp; overdue aging</div>
      <div class="spacer"></div>
      ${isMaster ? '<button id="runCredSchedBtn" class="btn btn-primary btn-sm">Run Reminder Scheduler Now</button>' : ''}
    </div>

    ${dash ? `
      <div class="kpi-grid">
        <div class="kpi-card warn"><div class="kpi-label">Scheduled Reminders</div><div class="kpi-value">${Number(dash.pending_count ?? dash.summary?.pending ?? 0)}</div></div>
        <div class="kpi-card accent"><div class="kpi-label">Sent Today</div><div class="kpi-value">${Number(dash.sent_today ?? dash.summary?.sent_today ?? 0)}</div></div>
        <div class="kpi-card danger"><div class="kpi-label">Overdue Bills</div><div class="kpi-value">${overdueItems.length}</div></div>
        <div class="kpi-card"><div class="kpi-label">Pending Overrides</div><div class="kpi-value">${ovItems.filter((o) => o.status === 'pending').length}</div></div>
      </div>` : ''}

    <div class="panel">
      <div class="panel-head"><h3>Overdue Bills (${overdueItems.length})</h3></div>
      <div class="table-wrap">
        ${overdueItems.length ? `
          <table>
            <thead><tr><th>Bill #</th><th>Farmer</th><th>Due Date</th><th class="num">Total</th><th class="num">Balance Due</th><th>Actions</th></tr></thead>
            <tbody>
              ${overdueItems.map((b) => `
                <tr>
                  <td class="mono fw-600">${escHtml(b.bill_number || '—')}</td>
                  <td>${escHtml(b.farmers?.full_name || b.farmer_name || '—')}</td>
                  <td class="text-danger">${fmtDate(b.due_date)}</td>
                  <td class="num">${fmtInr(b.total_amount)}</td>
                  <td class="num text-danger fw-600">${fmtInr(b.balance_due)}</td>
                  <td><button class="btn btn-soft btn-sm" data-wa-rem="${escHtml(b.farmer_id)}" data-bill="${escHtml(b.id)}">Send Reminder</button></td>
                </tr>`).join('')}
            </tbody>
          </table>` : '<div class="empty-state">No overdue bills right now.</div>'}
      </div>
    </div>

    ${ovItems.length ? `
      <div class="panel">
        <div class="panel-head"><h3>Credit Override Requests (${ovItems.length})</h3></div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Farmer</th><th class="num">Requested</th><th>Reason</th><th>Status</th><th>Actions</th></tr></thead>
            <tbody>
              ${ovItems.map((o) => `
                <tr>
                  <td>${escHtml(o.farmers?.full_name || o.farmer_id)}</td>
                  <td class="num">${fmtInr(o.requested_amount)}</td>
                  <td>${escHtml(o.reason || '—')}</td>
                  <td>${statusBadge(o.status)}</td>
                  <td>${isMaster && o.status === 'pending' ? `
                    <div class="actions-row">
                      <button class="btn btn-primary btn-sm" data-ov="${escHtml(o.id)}" data-st="approved">Approve</button>
                      <button class="btn btn-danger-soft btn-sm" data-ov="${escHtml(o.id)}" data-st="rejected">Reject</button>
                    </div>` : '—'}
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>
        </div>
      </div>` : ''}`;

  el.querySelector('#runCredSchedBtn')?.addEventListener('click', async () => {
    await ctx.runAction(async () => {
      const r = await apiFetch('/api/admin/credit-collection/run-scheduler', { method: 'POST', body: { force: false } });
      ctx.toast(`Scheduler executed (sent: ${Number(r.sent_count || 0)}).`);
      ctx.reload();
    });
  });
  el.querySelectorAll('[data-wa-rem]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(async () => {
      await apiFetch('/api/admin/whatsapp/send-reminder', { method: 'POST', body: { farmer_id: b.dataset.waRem, bill_id: b.dataset.bill } });
      ctx.toast('WhatsApp credit reminder sent.');
    });
  });
  el.querySelectorAll('[data-ov]').forEach((b) => b.onclick = async () => {
    await ctx.runAction(async () => {
      await apiFetch(`/api/admin/credit-overrides/${b.dataset.ov}`, { method: 'PATCH', body: { status: b.dataset.st } });
      ctx.toast(`Override ${b.dataset.st}.`);
      ctx.reload();
    });
  });
}
