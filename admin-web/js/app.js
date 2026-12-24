import {
  apiFetch, checkBackendHealth, clearSession, getConfig, getStoredUser, getToken,
  isConfigPlaceholder, roleLabel, setSession, setUnauthorizedHandler, escHtml,
} from './api.js';
import {
  renderOverview, renderFarmers, renderApprovals, renderBills, renderPayments, renderCredit,
} from './views-core.js';
import {
  renderPassbook, renderCorrections, renderProducts, renderVisits,
  renderNotifications, renderWhatsApp, renderReports, renderStaff, renderSettings,
} from './views-ops.js';
import { renderApiConfig } from './views-apiconfig.js';

const ALL = ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff', 'field_officer', 'stock_manager'];
const NAV_ITEMS = [
  { id: 'overview', label: 'Dashboard', section: 'Workspace', roles: ALL, render: renderOverview },
  { id: 'approvals', label: 'Farmer Approvals', section: 'Farmers', roles: ['master_admin', 'branch_manager'], render: renderApprovals },
  { id: 'farmers', label: 'Farmers Directory', section: 'Farmers', roles: ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff', 'field_officer'], render: renderFarmers },
  { id: 'passbook', label: 'Digital Passbook', section: 'Farmers', roles: ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'], render: renderPassbook },
  { id: 'corrections', label: 'Correction Requests', section: 'Farmers', roles: ['master_admin', 'branch_manager'], render: renderCorrections },
  { id: 'bills', label: 'Bills & Purchases', section: 'Accounting', roles: ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'], render: renderBills },
  { id: 'payments', label: 'Payments & Receipts', section: 'Accounting', roles: ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'], render: renderPayments },
  { id: 'credit', label: 'Credit Collection', section: 'Accounting', roles: ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'], render: renderCredit },
  { id: 'products', label: 'Products & Inventory', section: 'Operations', roles: ['master_admin', 'branch_manager', 'billing_staff', 'stock_manager'], render: renderProducts },
  { id: 'visits', label: 'Field Visits', section: 'Operations', roles: ['master_admin', 'branch_manager', 'field_officer', 'billing_staff'], render: renderVisits },
  { id: 'notifications', label: 'Push Notifications', section: 'Communication', roles: ['master_admin', 'branch_manager'], render: renderNotifications },
  { id: 'whatsapp', label: 'WhatsApp Center', section: 'Communication', roles: ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'], render: renderWhatsApp },
  { id: 'reports', label: 'Reports & Analytics', section: 'Administration', roles: ['master_admin', 'billing_staff'], render: renderReports },
  { id: 'staff', label: 'Staff & RBAC', section: 'Administration', roles: ['master_admin', 'branch_manager'], render: renderStaff },
  { id: 'api-config', label: 'API Configuration', section: 'Administration', roles: ['master_admin'], render: renderApiConfig },
  { id: 'settings', label: 'Settings & Logs', section: 'Administration', roles: ['master_admin', 'branch_manager'], render: renderSettings },
];

const state = {
  user: null,
  activeView: 'overview',
  badges: {},
  dashRange: 'last_30_days',
  isBusy: false,
  pollTimer: null,
  resetToken: '',
  resetEmail: '',
};

const $ = (id) => document.getElementById(id);

function showToast(msg, type = 'ok') {
  const root = $('toastRoot');
  const el = document.createElement('div');
  el.className = `toast ${type === 'error' ? 'error' : type === 'warn' ? 'warn' : ''}`;
  el.textContent = msg;
  root.appendChild(el);
  setTimeout(() => el.remove(), 4200);
}

function setAuthAlert(msg, type = 'error') {
  const box = $('authAlert');
  if (!msg) { box.classList.add('hidden'); box.textContent = ''; return; }
  box.className = `alert alert-${type}`;
  box.textContent = msg;
}

function showAuthForm(formId) {
  ['loginForm', 'forgotForm', 'resetConfirmForm', 'changePwdForm'].forEach((id) => {
    $(id).classList.toggle('hidden', id !== formId);
  });
}

function openModal({ title, body, confirmText = 'Save', confirmClass = 'btn-primary', large = false, onMount, onConfirm }) {
  const root = $('modalRoot');
  root.innerHTML = `
    <div class="modal ${large ? 'modal-lg' : ''}" role="dialog" aria-modal="true">
      <div class="modal-head">
        <h3>${escHtml(title)}</h3>
        <button class="btn-icon" type="button" data-close-modal="1">×</button>
      </div>
      <div class="modal-body">${body}</div>
      <div class="modal-foot">
        <button class="btn btn-secondary" type="button" data-close-modal="1">Cancel</button>
        <button class="btn ${confirmClass}" type="button" id="modalConfirmBtn">${escHtml(confirmText)}</button>
      </div>
    </div>`;
  root.classList.remove('hidden');
  const close = () => { root.classList.add('hidden'); root.innerHTML = ''; };
  root.querySelectorAll('[data-close-modal]').forEach((b) => b.onclick = close);
  root.onclick = (e) => { if (e.target === root) close(); };
  if (typeof onMount === 'function') onMount(root);

  const cBtn = root.querySelector('#modalConfirmBtn');
  cBtn.onclick = async () => {
    const form = root.querySelector('form');
    if (form && !form.reportValidity()) return;
    cBtn.disabled = true;
    try {
      await onConfirm(root);
      close();
    } catch (err) {
      showToast(err?.message || 'Action failed.', 'error');
    } finally {
      cBtn.disabled = false;
    }
  };
}

function canAccess(viewId) {
  const role = state.user?.role;
  const item = NAV_ITEMS.find((n) => n.id === viewId);
  return Boolean(item && role && item.roles.includes(role));
}

function renderSidebar() {
  const nav = $('sidebarNav');
  let html = '';
  let lastSec = '';
  NAV_ITEMS.filter((n) => canAccess(n.id)).forEach((item) => {
    if (item.section !== lastSec) {
      html += `<div class="nav-section">${escHtml(item.section)}</div>`;
      lastSec = item.section;
    }
    const badge = Number(state.badges[item.id] || 0);
    html += `<button type="button" class="nav-item ${state.activeView === item.id ? 'active' : ''}" data-nav="${escHtml(item.id)}">
      <span>${escHtml(item.label)}</span>
      ${badge > 0 ? `<span class="nav-badge">${badge}</span>` : ''}
    </button>`;
  });
  nav.innerHTML = html;
  nav.querySelectorAll('[data-nav]').forEach((b) => b.onclick = () => {
    navigate(b.dataset.nav);
    closeMobileSidebar();
  });
}

function closeMobileSidebar() {
  $('sidebar').classList.remove('open');
  $('sidebarBackdrop').classList.add('hidden');
}

function setSyncState(busy, errText = '') {
  const dot = $('syncDot');
  const txt = $('syncText');
  dot.classList.toggle('busy', busy);
  if (busy) {
    txt.textContent = 'Syncing…';
  } else if (errText) {
    txt.textContent = 'Retry';
  } else {
    txt.textContent = 'Live';
    $('lastSyncLabel').textContent = `Synced ${new Date().toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })}`;
  }
}

async function runAction(fn) {
  try {
    return await fn();
  } catch (err) {
    showToast(err?.message || 'Operation failed.', 'error');
    return undefined;
  }
}

function buildCtx() {
  return {
    user: state.user,
    state,
    navigate,
    reload: () => loadView(state.activeView, { silent: false }),
    toast: showToast,
    openModal,
    canAccess,
    runAction,
    setBadge: (id, count) => {
      if (state.badges[id] !== count) {
        state.badges[id] = count;
        renderSidebar();
      }
    },
  };
}

async function loadView(viewId, { silent = false } = {}) {
  if (!state.user) return;
  if (state.isBusy && silent) return;
  if (!canAccess(viewId)) viewId = 'overview';
  state.activeView = viewId;
  const item = NAV_ITEMS.find((n) => n.id === viewId);
  $('pageTitle').textContent = item?.label || 'Dashboard';
  renderSidebar();

  const content = $('contentArea');
  if (!silent) content.innerHTML = '<div class="loading-box">Loading live data…</div>';
  state.isBusy = true;
  setSyncState(true);
  try {
    await item.render(content, buildCtx());
    setSyncState(false);
  } catch (err) {
    setSyncState(false, err?.message || 'error');
    if (!silent) {
      content.innerHTML = `<div class="alert alert-error">${escHtml(err?.message || 'Failed to load view.')}</div>`;
    }
  } finally {
    state.isBusy = false;
  }
}

function navigate(viewId) {
  window.location.hash = `#${viewId}`;
  loadView(viewId);
}

function startPolling() {
  stopPolling();
  const ms = Math.max(10000, getConfig().autoRefreshMs);
  state.pollTimer = setInterval(() => {
    if (!document.hidden && state.user && $('modalRoot').classList.contains('hidden')) {
      // Avoid overwriting active search/typing inputs
      const activeTag = document.activeElement?.tagName;
      if (activeTag === 'INPUT' || activeTag === 'TEXTAREA' || activeTag === 'SELECT') return;
      loadView(state.activeView, { silent: true });
    }
  }, ms);
}

function stopPolling() {
  if (state.pollTimer) { clearInterval(state.pollTimer); state.pollTimer = null; }
}

function enterApp(user) {
  state.user = user;
  $('authScreen').classList.add('hidden');
  $('appShell').classList.remove('hidden');
  $('userName').textContent = user.full_name || user.email || 'Admin';
  $('userRole').textContent = roleLabel(user.role || '');

  const hashView = window.location.hash.replace('#', '').trim();
  const initial = hashView && canAccess(hashView) ? hashView : 'overview';
  loadView(initial);
  startPolling();
}

function signOut(msg = '') {
  stopPolling();
  clearSession();
  state.user = null;
  $('appShell').classList.add('hidden');
  $('authScreen').classList.remove('hidden');
  showAuthForm('loginForm');
  setAuthAlert(msg, msg ? 'warning' : 'error');
}

function bindEvents() {
  setUnauthorizedHandler((msg) => signOut(msg));

  document.querySelectorAll('[data-toggle-pwd]').forEach((btn) => {
    btn.onclick = () => {
      const inp = $(btn.dataset.togglePwd);
      const show = inp.type === 'password';
      inp.type = show ? 'text' : 'password';
      btn.textContent = show ? 'Hide' : 'Show';
    };
  });

  $('openForgotBtn').onclick = () => { setAuthAlert(''); showAuthForm('forgotForm'); };
  document.querySelectorAll('[data-back-login]').forEach((b) => b.onclick = () => {
    setAuthAlert('');
    window.history.replaceState({}, '', window.location.pathname);
    showAuthForm('loginForm');
  });

  $('menuBtn').onclick = () => {
    $('sidebar').classList.add('open');
    $('sidebarBackdrop').classList.remove('hidden');
  };
  $('sidebarBackdrop').onclick = closeMobileSidebar;
  $('refreshBtn').onclick = () => loadView(state.activeView, { silent: false });
  $('logoutBtn').onclick = async () => {
    try { await apiFetch('/api/auth/logout', { method: 'POST', body: {} }); } catch { /* ignore */ }
    signOut('');
  };

  $('loginForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    setAuthAlert('');
    const btn = $('loginSubmitBtn');
    btn.disabled = true;
    try {
      const res = await apiFetch('/api/auth/staff/login', {
        method: 'POST',
        auth: false,
        body: {
          email: $('loginEmail').value.trim().toLowerCase(),
          password: $('loginPassword').value,
        },
      });
      if (!res?.access_token) throw new Error('Login response missing access token.');
      const userObj = res.staff || res.user || { role: res.role, email: $('loginEmail').value.trim() };
      userObj.role = userObj.role || res.role;
      setSession(res.access_token, userObj);
      $('loginPassword').value = '';
      if (res.must_change_password) {
        state.user = userObj;
        showAuthForm('changePwdForm');
        setAuthAlert('Please set a new permanent password before continuing.', 'info');
      } else {
        enterApp(userObj);
      }
    } catch (err) {
      setAuthAlert(err?.message || 'Unable to sign in.', 'error');
    } finally {
      btn.disabled = false;
    }
  });

  $('forgotForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    setAuthAlert('');
    const btn = $('forgotSubmitBtn');
    btn.disabled = true;
    try {
      const res = await apiFetch('/api/auth/staff/request-password-reset', {
        method: 'POST',
        auth: false,
        body: { email: $('forgotEmail').value.trim().toLowerCase() },
      });
      setAuthAlert(res?.message || 'If this email matches an active Admin account, a reset request has been processed.', res?.email_delivery_configured === false ? 'warning' : 'success');
    } catch (err) {
      setAuthAlert(err?.message || 'Unable to request password reset.', 'error');
    } finally {
      btn.disabled = false;
    }
  });

  $('resetConfirmForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    setAuthAlert('');
    const p1 = $('resetNewPwd').value;
    const p2 = $('resetConfirmPwd').value;
    if (p1 !== p2) return setAuthAlert('Passwords do not match.', 'error');
    const btn = $('resetConfirmBtn');
    btn.disabled = true;
    try {
      await apiFetch('/api/auth/staff/confirm-password-reset', {
        method: 'POST',
        auth: false,
        body: { email: state.resetEmail, reset_token: state.resetToken, new_password: p1 },
      });
      window.history.replaceState({}, '', window.location.pathname);
      showAuthForm('loginForm');
      setAuthAlert('Password updated successfully. Please sign in with your new password.', 'success');
    } catch (err) {
      setAuthAlert(err?.message || 'Invalid or expired reset link.', 'error');
    } finally {
      btn.disabled = false;
    }
  });

  $('changePwdForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    setAuthAlert('');
    const p1 = $('cpNew').value;
    const p2 = $('cpConfirm').value;
    if (p1 !== p2) return setAuthAlert('New passwords do not match.', 'error');
    const btn = $('cpSubmitBtn');
    btn.disabled = true;
    try {
      const res = await apiFetch('/api/auth/staff/change-password', {
        method: 'POST',
        body: { current_password: $('cpCurrent').value, new_password: p1 },
      });
      const userObj = state.user || getStoredUser() || {};
      if (res?.access_token) setSession(res.access_token, userObj);
      enterApp(userObj);
      showToast('Password updated. Welcome to SKAS Admin Portal.');
    } catch (err) {
      setAuthAlert(err?.message || 'Unable to change password.', 'error');
    } finally {
      btn.disabled = false;
    }
  });

  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && state.user) loadView(state.activeView, { silent: true });
  });
}

async function runBackendHealthCheck() {
  const box = $('configWarning');
  if (!box) return;
  box.className = 'alert alert-warning';
  box.textContent = 'Checking live backend connection…';
  try {
    const res = await checkBackendHealth();
    if (res.status === 'CONNECTED') {
      box.className = 'alert alert-warning hidden';
      box.textContent = '';
      return;
    }
    const isWarn = res.status === 'CONFIGURATION_ERROR' || res.status === 'OTP_NOT_CONFIGURED' || res.status === 'OTP_UNAVAILABLE';
    box.className = isWarn ? 'alert alert-warning' : 'alert alert-error';
    box.textContent = '';
    const msg = document.createElement('span');
    msg.textContent = `${res.status}: ${res.detail} `;
    const retryBtn = document.createElement('button');
    retryBtn.type = 'button';
    retryBtn.textContent = 'Retry Check';
    retryBtn.style.cssText = 'background:none;border:none;color:inherit;text-decoration:underline;font-weight:700;cursor:pointer;padding:0 4px;';
    retryBtn.addEventListener('click', () => { runBackendHealthCheck().catch(() => {}); });
    box.appendChild(msg);
    box.appendChild(retryBtn);
  } catch {
    box.className = 'alert alert-error';
    box.textContent = 'CONNECTION_ERROR: Unable to check backend status. Refresh or retry.';
  }
}

async function init() {
  bindEvents();
  runBackendHealthCheck().catch(() => {});

  // Handle secure password reset link query parameters
  const params = new URLSearchParams(window.location.search);
  const resetToken = params.get('reset_token') || '';
  const resetEmail = params.get('email') || '';
  if (resetToken && resetEmail) {
    state.resetToken = resetToken;
    state.resetEmail = resetEmail;
    $('resetEmail').value = resetEmail;
    showAuthForm('resetConfirmForm');
    return;
  }

  // Restore active staff session safely via /api/auth/me
  const tok = getToken();
  if (tok && !isConfigPlaceholder()) {
    try {
      const me = await apiFetch('/api/auth/me');
      const role = me?.role || me?.user?.role || getStoredUser()?.role;
      if (role && role !== 'farmer') {
        const userObj = { ...(getStoredUser() || {}), ...(me.staff || me.user || me), role };
        setSession(tok, userObj);
        enterApp(userObj);
        return;
      }
      clearSession();
    } catch {
      clearSession();
    }
  }
  showAuthForm('loginForm');
}

init();
