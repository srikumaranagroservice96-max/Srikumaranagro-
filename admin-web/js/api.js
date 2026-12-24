const SESSION_TOKEN_KEY = 'skas_admin_token';
const SESSION_USER_KEY = 'skas_admin_user';
const SESSION_CONFIG_KEY = 'skas_admin_public_config';

const SAFE_NHOST_TOKEN = /^[a-z0-9][a-z0-9-]{0,62}$/i;

function isBadUrlOrId(v) {
  return !v || /YOUR_BACKEND_|YOUR_API_|YOUR_PROJECT_|YOUR_NHOST_|YOUR_SUBDOMAIN|YOUR_REGION|example\.com|supabase\.co|onrender\.com|appwrite\.io/i.test(String(v));
}

function cleanNhostToken(raw) {
  const s = String(raw || '').trim().toLowerCase();
  if (isBadUrlOrId(s) || !SAFE_NHOST_TOKEN.test(s)) return '';
  return s;
}

export function normalizeApiBase(rawExplicit) {
  let explicit = String(rawExplicit || '').trim().replace(/\/+$/, '').replace(/\/api$/i, '');
  if (!/^https:\/\//i.test(explicit) || isBadUrlOrId(explicit)) return '';
  if (/\.functions\.[^/]+\.nhost\.run$/i.test(explicit)) {
    explicit = `${explicit}/v1`;
  }
  return explicit;
}

export function resolveNhostApiBase({ apiBaseUrl = '', nhostSubdomain = '', nhostRegion = '' } = {}) {
  const explicit = normalizeApiBase(apiBaseUrl);
  if (explicit) return explicit;
  const sub = cleanNhostToken(nhostSubdomain);
  const reg = cleanNhostToken(nhostRegion);
  if (sub && reg) return `https://${sub}.functions.${reg}.nhost.run/v1`;
  return '';
}

export function getPublicConfigOverride() {
  try {
    const raw = sessionStorage.getItem(SESSION_CONFIG_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch { return null; }
}

/**
 * Stores ONLY public Nhost identifiers / Function URL (never private secrets) in sessionStorage.
 */
export function savePublicConfigOverride({ apiBaseUrl = '', nhostSubdomain = '', nhostRegion = '' }) {
  const payload = {
    API_BASE_URL: normalizeApiBase(apiBaseUrl),
    NHOST_SUBDOMAIN: cleanNhostToken(nhostSubdomain),
    NHOST_REGION: cleanNhostToken(nhostRegion),
  };
  try { sessionStorage.setItem(SESSION_CONFIG_KEY, JSON.stringify(payload)); } catch { /* ignore */ }
  return payload;
}

export function clearPublicConfigOverride() {
  try { sessionStorage.removeItem(SESSION_CONFIG_KEY); } catch { /* ignore */ }
}

export function getConfig() {
  const base = window.SKAS_ADMIN_CONFIG || {};
  const ov = getPublicConfigOverride() || {};
  const rawApi = String(ov.API_BASE_URL || base.API_BASE_URL || '').trim();
  const nhostSubdomain = cleanNhostToken(ov.NHOST_SUBDOMAIN || base.NHOST_SUBDOMAIN);
  const nhostRegion = cleanNhostToken(ov.NHOST_REGION || base.NHOST_REGION);
  const apiBaseUrl = resolveNhostApiBase({ apiBaseUrl: rawApi, nhostSubdomain, nhostRegion });
  return {
    apiBaseUrl,
    rawApiBaseUrl: rawApi,
    nhostSubdomain,
    nhostRegion,
    autoRefreshMs: Number(base.AUTO_REFRESH_MS || 20000),
    timeoutMs: Number(base.REQUEST_TIMEOUT_MS || 20000),
    hasOverride: Boolean(getPublicConfigOverride()),
  };
}

export function getMissingSettings() {
  const base = window.SKAS_ADMIN_CONFIG || {};
  const ov = getPublicConfigOverride() || {};
  const rawApi = String(ov.API_BASE_URL || base.API_BASE_URL || '').trim();
  const rawSub = String(ov.NHOST_SUBDOMAIN || base.NHOST_SUBDOMAIN || '').trim();
  const rawReg = String(ov.NHOST_REGION || base.NHOST_REGION || '').trim();
  if (resolveNhostApiBase({ apiBaseUrl: rawApi, nhostSubdomain: rawSub, nhostRegion: rawReg })) {
    return [];
  }
  if (/supabase\.co|onrender\.com|appwrite\.io/i.test(rawApi)) {
    return ['API_BASE_URL (obsolete URL rejected — set NHOST_SUBDOMAIN + NHOST_REGION)'];
  }
  const missing = [];
  if (!cleanNhostToken(rawSub)) missing.push('NHOST_SUBDOMAIN');
  if (!cleanNhostToken(rawReg)) missing.push('NHOST_REGION');
  return missing.length ? missing : ['API_BASE_URL'];
}

export function isConfigPlaceholder() {
  return getMissingSettings().length > 0;
}

async function probeSimpleOk(url, timeoutMs = 5000) {
  try {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), timeoutMs);
    const res = await fetch(url, { cache: 'no-store', signal: ctrl.signal });
    clearTimeout(timer);
    return res.ok;
  } catch {
    return false;
  }
}

function formatAdminServiceMatrix({ authOk, graphqlOk, dbOk, fnOk, mmConfigured, mmAvailable }) {
  const flag = (v, ok = 'OK', bad = 'DOWN') => (v === true ? ok : v === false ? bad : '—');
  return [
    `Auth: ${flag(authOk)}`,
    `GraphQL: ${flag(graphqlOk)}`,
    `DB: ${flag(dbOk)}`,
    `Functions: ${flag(fnOk, 'OK', 'NOT DEPLOYED')}`,
    `MiniMoth: ${flag(mmConfigured, 'SET', 'UNSET')}`,
    `OTP: ${flag(mmAvailable, 'READY', 'UNAVAILABLE')}`,
  ].join(' · ');
}

export async function checkBackendHealth() {
  const missing = getMissingSettings();
  if (missing.length > 0) {
    return {
      connected: false,
      status: 'CONFIGURATION_ERROR',
      detail: `Missing or invalid Nhost settings in config.js: ${missing.join(', ')}.`,
      missing,
    };
  }
  const cfg = getConfig();
  const timeoutMs = Math.min(cfg.timeoutMs || 10000, 10000);
  async function fetchHealth(url) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), timeoutMs);
    try {
      const res = await fetch(url, {
        cache: 'no-store',
        headers: { Accept: 'application/json', 'Cache-Control': 'no-cache' },
        signal: ctrl.signal,
      });
      const text = await res.text().catch(() => '');
      let data = null;
      if (text) { try { data = JSON.parse(text); } catch { data = null; } }
      return { res, text, data };
    } finally {
      clearTimeout(timer);
    }
  }
  try {
    let { res, text, data: d } = await fetchHealth(`${cfg.apiBaseUrl}/api/health`);
    const primaryMissing = res.status === 404 || (res.status >= 500 && !d && /item not found/i.test(text));
    const primaryMinimal = res.ok && d && typeof d === 'object' && !('database_reachable' in d) && !('services' in d);
    if (primaryMissing || primaryMinimal) {
      try {
        const alt = await fetchHealth(`${cfg.apiBaseUrl}/health`);
        const altMissing = alt.res.status === 404 || (alt.res.status >= 500 && !alt.data && /item not found/i.test(alt.text));
        const altHasDetails = alt.data && typeof alt.data === 'object' && ('database_reachable' in alt.data || 'services' in alt.data);
        if (!altMissing && (primaryMissing || altHasDetails)) {
          ({ res, text, data: d } = alt);
        }
      } catch { /* retain primary result */ }
    }
    const obj = d && typeof d === 'object' ? d : {};
    const svcs = obj.services && typeof obj.services === 'object' ? obj.services : {};
    const code = String(obj.database_error_code || obj.error_code || '');
    const errMsg = String(obj.database_error || obj.error || obj.message || '');
    const missingTables = Array.isArray(obj.missing_tables) ? obj.missing_tables : [];
    const fnMissing = res.status === 404 || (res.status >= 500 && !d && /item not found/i.test(text));
    if (fnMissing) {
      let summary = '';
      if (cfg.nhostSubdomain && cfg.nhostRegion) {
        const [authOk, storageOk, hasuraOk] = await Promise.all([
          probeSimpleOk(`https://${cfg.nhostSubdomain}.auth.${cfg.nhostRegion}.nhost.run/v1/healthz`),
          probeSimpleOk(`https://${cfg.nhostSubdomain}.storage.${cfg.nhostRegion}.nhost.run/healthz`),
          probeSimpleOk(`https://${cfg.nhostSubdomain}.hasura.${cfg.nhostRegion}.nhost.run/healthz`),
        ]);
        const matrix = formatAdminServiceMatrix({ authOk, graphqlOk: hasuraOk, dbOk: null, fnOk: false, mmConfigured: null, mmAvailable: null });
        summary = ` [${matrix} · Storage: ${storageOk ? 'OK' : 'DOWN'}]`;
      }
      return {
        connected: false,
        status: 'BACKEND_SERVICE_ERROR',
        detail: `Nhost Functions API (/v1/api/health) is not deployed yet (HTTP ${res.status})${summary}. Deploy nhost/functions/ to connect.`,
        missing: [],
      };
    }
    const mmConfigured = typeof obj.minimoth_configured === 'boolean'
      ? obj.minimoth_configured
      : (typeof svcs.otp_provider?.configured === 'boolean' ? svcs.otp_provider.configured : null);
    const mmAvailable = typeof obj.minimoth_available === 'boolean'
      ? obj.minimoth_available
      : (typeof svcs.otp_provider?.available === 'boolean' ? svcs.otp_provider.available : null);
    const matrix = formatAdminServiceMatrix({
      authOk: typeof svcs.auth?.ok === 'boolean' ? svcs.auth.ok : null,
      graphqlOk: typeof svcs.graphql?.ok === 'boolean' ? svcs.graphql.ok : null,
      dbOk: typeof svcs.database?.ok === 'boolean' ? svcs.database.ok : (typeof obj.database_reachable === 'boolean' ? obj.database_reachable : null),
      fnOk: typeof svcs.functions?.ok === 'boolean' ? svcs.functions.ok : (res.ok && Boolean(d)),
      mmConfigured,
      mmAvailable,
    });
    if (res.status === 401 || res.status === 403 || code === 'DATABASE_CREDENTIALS_MISSING' || code === 'NHOST_AUTH_FAILED') {
      return { connected: false, status: 'AUTHENTICATION_ERROR', detail: `${errMsg || 'Verify NHOST_ADMIN_SECRET and JWT configuration on Nhost.'} [${matrix}]`, missing: [], services: obj.services || null };
    }
    if (code === 'DATABASE_TIMEOUT' || code === 'DATABASE_NETWORK_ERROR' || code === 'DATABASE_REQUEST_FAILED') {
      return { connected: false, status: 'CONNECTION_ERROR', detail: `${errMsg || 'Could not reach Nhost PostgreSQL via Hasura GraphQL.'} [${matrix}]`, missing: [], services: obj.services || null };
    }
    if (res.status >= 500 && !d) {
      return { connected: false, status: 'BACKEND_SERVICE_ERROR', detail: `${text.trim().slice(0, 160) || `Backend service error (HTTP ${res.status}).`} [${matrix}]`, missing: [], services: obj.services || null };
    }
    if (code === 'GRAPHQL_ENDPOINT_MISSING' || code === 'HEALTH_INIT_ERROR') {
      return { connected: false, status: 'BACKEND_SERVICE_ERROR', detail: `${errMsg || 'Nhost backend service initialization error.'} [${matrix}]`, missing: [], services: obj.services || null };
    }
    if (!obj.database_configured || code === 'DATABASE_NOT_CONFIGURED' || code === 'SCHEMA_INCOMPLETE' || obj.schema_ready === false || missingTables.length > 0) {
      const detail = missingTables.length > 0
        ? `Required database tables missing: ${missingTables.slice(0, 5).join(', ')}. Apply nhost/migrations/ and nhost/metadata/.`
        : (errMsg || 'Required database schema or Hasura permissions are incomplete.');
      return { connected: false, status: 'CONFIGURATION_ERROR', detail: `${detail} [${matrix}]`, missing: [], services: obj.services || null };
    }
    if (res.ok && (obj.ok === true || (obj.database_reachable === true && obj.schema_ready === true))) {
      if (mmConfigured === false) {
        return { connected: true, status: 'OTP_NOT_CONFIGURED', detail: `Nhost is online, but MINIMOTH_API_KEY is not set in Nhost Dashboard Secrets. [${matrix}]`, missing: [], services: obj.services || null };
      }
      if (mmAvailable === false) {
        return { connected: true, status: 'OTP_UNAVAILABLE', detail: `Nhost is online, but MiniMoth OTP provider is currently unreachable. [${matrix}]`, missing: [], services: obj.services || null };
      }
      return { connected: true, status: 'CONNECTED', detail: `Connected to live Nhost backend (${obj.provider || 'nhost-postgres'}).`, missing: [], services: obj.services || null };
    }
    return { connected: false, status: 'CONNECTION_ERROR', detail: `${errMsg || `Unexpected health response (HTTP ${res.status}).`} [${matrix}]`, missing: [], services: obj.services || null };
  } catch {
    return { connected: false, status: 'CONNECTION_ERROR', detail: 'Unable to reach Nhost Functions. Check internet connection, CORS, and auto-pause wake-up.', missing: [] };
  }
}

export function getToken() {
  try { return sessionStorage.getItem(SESSION_TOKEN_KEY) || ''; } catch { return ''; }
}

export function setSession(token, user) {
  try {
    sessionStorage.setItem(SESSION_TOKEN_KEY, token);
    sessionStorage.setItem(SESSION_USER_KEY, JSON.stringify(user || {}));
  } catch { /* ignore storage restrictions */ }
}

export function getStoredUser() {
  try {
    const raw = sessionStorage.getItem(SESSION_USER_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch { return null; }
}

export function clearSession() {
  try {
    sessionStorage.removeItem(SESSION_TOKEN_KEY);
    sessionStorage.removeItem(SESSION_USER_KEY);
  } catch { /* ignore */ }
}

let onUnauthorized = null;
export function setUnauthorizedHandler(fn) { onUnauthorized = fn; }

export class ApiError extends Error {
  constructor(message, { status = 0, code = '', payload = null } = {}) {
    super(message);
    this.status = status;
    this.code = code;
    this.payload = payload;
  }
}

function extractErrorMessage(data, status) {
  if (data && typeof data === 'object') {
    const msg = data.error?.message || (typeof data.error === 'string' ? data.error : '') || data.message || data.msg || '';
    if (msg) return String(msg);
  }
  if (status === 401) return 'Session expired or invalid credentials. Please sign in again.';
  if (status === 403) return 'You do not have permission to perform this action.';
  if (status === 404) return 'Requested record or endpoint was not found.';
  if (status === 503) return 'Backend server or database is not configured or temporarily unavailable.';
  return `Request failed (HTTP ${status || 'error'}).`;
}

export async function apiFetch(path, { method = 'GET', body = undefined, headers = {}, auth = true } = {}) {
  if (!navigator.onLine) {
    throw new ApiError('No internet connection. Check your network and try again.', { status: 0, code: 'OFFLINE' });
  }
  const cfg = getConfig();
  if (!cfg.apiBaseUrl) {
    throw new ApiError('Admin Website API_BASE_URL is missing in config.js.', { status: 503, code: 'UNCONFIGURED' });
  }

  const reqHeaders = { Accept: 'application/json', 'x-client-info': 'skas-admin-web/1.0', ...headers };
  if (auth) {
    const tok = getToken();
    if (tok) reqHeaders.Authorization = `Bearer ${tok}`;
  }
  const init = { method, headers: reqHeaders };
  if (body !== undefined) {
    reqHeaders['Content-Type'] = 'application/json';
    init.body = JSON.stringify(body);
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), cfg.timeoutMs);
  init.signal = controller.signal;

  let res;
  try {
    res = await fetch(`${cfg.apiBaseUrl}${path}`, init);
  } catch (err) {
    if (err?.name === 'AbortError') {
      throw new ApiError('Request timed out contacting backend server.', { status: 504, code: 'TIMEOUT' });
    }
    throw new ApiError('Unable to reach backend API server. Check CORS, ALLOWED_ORIGIN, and config.js.', { status: 0, code: 'NETWORK' });
  } finally {
    clearTimeout(timer);
  }

  const text = await res.text();
  let data = null;
  if (text) {
    try { data = JSON.parse(text); } catch { data = { message: text.slice(0, 240) }; }
  }

  if (!res.ok) {
    const msg = extractErrorMessage(data, res.status);
    if (res.status === 401 && /invalid jwt|missing authorization/i.test(msg)) {
      throw new ApiError(
        `Backend gateway rejected request (${msg}). Verify API_BASE_URL and server deployment.`,
        { status: res.status, code: 'GATEWAY_AUTH_ERROR', payload: data },
      );
    }
    if (res.status === 401 && auth && typeof onUnauthorized === 'function') {
      if (!path.includes('/auth/staff/login') && !path.includes('/auth/staff/change-password')) {
        onUnauthorized(msg);
      }
    }
    throw new ApiError(msg, { status: res.status, code: data?.code || '', payload: data });
  }
  return data;
}

export async function downloadAuthenticatedFile(path, fallbackFilename) {
  const cfg = getConfig();
  const headers = { 'x-client-info': 'skas-admin-web/1.0' };
  const tok = getToken();
  if (tok) headers.Authorization = `Bearer ${tok}`;

  const res = await fetch(`${cfg.apiBaseUrl}${path}`, { headers });
  if (!res.ok) {
    let msg = `Download failed (HTTP ${res.status})`;
    try {
      const errData = await res.json();
      msg = extractErrorMessage(errData, res.status);
    } catch { /* ignore */ }
    throw new ApiError(msg, { status: res.status });
  }
  const blob = await res.blob();
  const cd = res.headers.get('content-disposition') || '';
  const match = /filename="?([^";]+)"?/i.exec(cd);
  const filename = match ? match[1] : fallbackFilename;

  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// ── Security & Formatting Helpers ────────────────────────────────────────────
export function escHtml(val) {
  return String(val ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

const inrFmt = new Intl.NumberFormat('en-IN', {
  style: 'currency',
  currency: 'INR',
  maximumFractionDigits: 2,
});

export function fmtInr(val) {
  const n = Number(val || 0);
  return inrFmt.format(Number.isFinite(n) ? n : 0);
}

export function fmtDate(val) {
  if (!val) return '—';
  const d = new Date(val);
  if (Number.isNaN(d.getTime())) return escHtml(String(val).slice(0, 10));
  return d.toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric' });
}

export function fmtDateTime(val) {
  if (!val) return '—';
  const d = new Date(val);
  if (Number.isNaN(d.getTime())) return escHtml(String(val));
  return d.toLocaleString('en-IN', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' });
}

export function statusBadge(status) {
  const s = String(status || '').toLowerCase();
  if (['active', 'approved', 'paid', 'confirmed', 'completed', 'resolved', 'sent', 'delivered'].includes(s)) {
    return `<span class="badge badge-green">${escHtml(status)}</span>`;
  }
  if (['partial', 'new', 'pending', 'pending_review', 'requested', 'under_review', 'assigned', 'visit_scheduled', 'queued', 'low'].includes(s)) {
    return `<span class="badge badge-amber">${escHtml(String(status).replace(/_/g, ' '))}</span>`;
  }
  if (['cancelled', 'rejected', 'overdue', 'unpaid', 'failed', 'suspended', 'inactive', 'out', 'on_hold', 'disabled'].includes(s)) {
    return `<span class="badge badge-red">${escHtml(status)}</span>`;
  }
  return `<span class="badge badge-gray">${escHtml(status || '—')}</span>`;
}

export function roleLabel(role) {
  return String(role || '').replace(/_/g, ' ');
}

export function renderBarChart(series, { color = '#0f6b47', formatVal = (v) => fmtInr(v) } = {}) {
  const items = Array.isArray(series) ? series : [];
  if (!items.length) return '<div class="empty-state">No chart data for this period.</div>';
  const maxVal = Math.max(1, ...items.map((d) => Number(d.value || 0)));
  const w = Math.max(360, items.length * 56);
  const h = 210;
  const padB = 34;
  const padT = 24;
  const plotH = h - padB - padT;
  const barW = Math.min(34, (w - 32) / items.length - 10);

  const bars = items.map((d, idx) => {
    const val = Number(d.value || 0);
    const barH = Math.max(val > 0 ? 4 : 0, Math.round((val / maxVal) * plotH));
    const slotW = (w - 32) / items.length;
    const x = 16 + idx * slotW + (slotW - barW) / 2;
    const y = padT + (plotH - barH);
    const lbl = escHtml(String(d.label || '').slice(0, 10));
    const vTxt = val >= 1000 ? `${(val / 1000).toFixed(1)}k` : String(Math.round(val));
    return `
      <g>
        <rect x="${x.toFixed(1)}" y="${y}" width="${barW.toFixed(1)}" height="${barH}" rx="4" fill="${color}" opacity="0.9">
          <title>${lbl}: ${escHtml(formatVal(val))}</title>
        </rect>
        ${val > 0 ? `<text class="chart-val-label" x="${(x + barW / 2).toFixed(1)}" y="${y - 5}" text-anchor="middle">${escHtml(vTxt)}</text>` : ''}
        <text class="chart-bar-label" x="${(x + barW / 2).toFixed(1)}" y="${h - 14}" text-anchor="middle">${lbl}</text>
      </g>`;
  }).join('');

  return `<svg class="chart-svg" viewBox="0 0 ${w} ${h}" preserveAspectRatio="xMidYMid meet">
    <line x1="12" y1="${h - padB}" x2="${w - 12}" y2="${h - padB}" stroke="#dce5df" stroke-width="1" />
    ${bars}
  </svg>`;
}
