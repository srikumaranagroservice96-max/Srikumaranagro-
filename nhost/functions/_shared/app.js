import crypto from 'node:crypto';
import { Buffer } from 'node:buffer';
import { readEnv, isProductionEnv } from './env.js';
import { createApiRouter } from './router.js';
import { createNhostGraphqlClient, resolveNhostEndpoints } from './nhostDb.js';
import { executeBusinessRpc } from './rpcs.js';
import {
  MiniMothError,
  getMiniMothConfig,
  getMiniMothOtpStatus,
  isMiniMothConfigured,
  isMiniMothUrlValid,
  logoutMiniMothSession,
  normalizeIndianMobile10,
  probeMiniMothProvider,
  refreshMiniMothSession,
  sendMiniMothOtp,
  validateMiniMothSession,
  verifyMiniMothOtp,
} from './services/minimothOtp.js';
import {
  buildEventNotification,
  computeNextRetryIso,
  getPushProviderStatus,
  isFcmConfigured,
  makeCampaignDedupKey,
  normalizePriority,
  resolveFarmerLanguage,
  resolveTargetFarmers,
  sanitizeHttpsUrl,
  sendFcmMessage,
} from './services/pushService.js';
import {
  DEFAULT_REMINDER_STAGES,
  buildCreditReminderCopy,
  computeBillDueDate,
  computeCreditCollectionSummary,
  computeDaysFromDue,
  getIstDateParts,
  isWithinQuietHours,
  planBillSchedules,
} from './services/creditReminderEngine.js';
import {
  WA_DEFAULT_TEMPLATES,
  buildBillPdfBuffer,
  buildPaymentReceiptPdfBuffer,
  buildStatementPdfBuffer,
  buildWhatsAppBillPayload,
  buildWhatsAppPaymentPayload,
  buildWhatsAppReminderPayload,
  buildWhatsAppStatementPayload,
  computeNextWaRetryIso,
  createPdfAccessToken,
  getWhatsAppProviderStatus,
  isWhatsAppConfigured,
  normalizeWaMobile,
  sendWhatsAppCloudMessage,
  uploadWhatsAppMedia,
  verifyMetaWebhookSignature,
  verifyPdfAccessToken,
} from './services/whatsappService.js';
import {
  buildBillDetail,
  buildPassbookCsv,
  buildPassbookPdfBuffer,
  computePassbookLedger,
  resolveStatementRange,
} from './services/passbookService.js';

/**
 * SRI KUMARAN AGRO SERVICE — Complete backend API server Application
 *
 * All 195 API routes running natively on backend API server (Node.js runtime)
 * backed exclusively by configured database and 19 server-side atomic operations.
 * Zero backend and zero Render dependencies.
 *
 * Scheduled jobs (campaign dispatch, credit reminders, WhatsApp retries)
 * run via native backend API server schedules (credit-reminder, push-send,
 * whatsapp-service) rather than setInterval timers.
 */
export function createSkasApp({ jwt, fetchImpl = globalThis.fetch, customDb = null, mountPrefixes = ['/v1/api'] } = {}) {
  const app = createApiRouter({ mountPrefixes });

function resolveJwtSecret() {
  const explicit = String(readEnv('JWT_SECRET') || '').trim();
  if (explicit) return explicit;
  const rawNhostJwt = String(readEnv('NHOST_JWT_SECRET') || '').trim();
  if (!rawNhostJwt) return '';
  try {
    const parsed = JSON.parse(rawNhostJwt);
    return String(parsed?.key || '').trim();
  } catch {
    return rawNhostJwt;
  }
}

const nhostEndpoints = resolveNhostEndpoints({
  subdomain: readEnv('NHOST_SUBDOMAIN'),
  region: readEnv('NHOST_REGION'),
  graphqlUrl: readEnv('NHOST_GRAPHQL_URL') || readEnv('HASURA_GRAPHQL_ENDPOINT'),
  storageUrl: readEnv('NHOST_STORAGE_URL'),
  authUrl: readEnv('NHOST_AUTH_URL'),
});
const nhostAdminSecret = String(readEnv('NHOST_ADMIN_SECRET') || readEnv('HASURA_GRAPHQL_ADMIN_SECRET') || '').trim();
const jwtSecret = resolveJwtSecret();
const databaseTimeoutMs = Math.min(Math.max(Number(readEnv('DB_TIMEOUT_MS') || 12000), 2000), 30000);
const databaseConfigured = Boolean(customDb || (nhostEndpoints.graphqlUrl && nhostAdminSecret));
const databaseName = String(readEnv('DATABASE_NAME') || 'nhost_postgres').trim();
const backendProjectId = nhostEndpoints.subdomain;
const databaseApiKey = nhostAdminSecret;

if (!databaseConfigured || !jwtSecret) {
  console.warn('[SKAS] Missing Nhost runtime env vars: expected system-injected NHOST_GRAPHQL_URL (or NHOST_SUBDOMAIN + NHOST_REGION), NHOST_ADMIN_SECRET, and NHOST_JWT_SECRET (or JWT_SECRET).');
}

const backendDb = customDb || (nhostEndpoints.graphqlUrl && nhostAdminSecret
  ? createNhostGraphqlClient({
      graphqlUrl: nhostEndpoints.graphqlUrl,
      adminSecret: nhostAdminSecret,
      timeoutMs: databaseTimeoutMs,
      fetchImpl,
      rpcHandler: executeBusinessRpc,
    })
  : null);

function hashOtp(otp, salt) {
  return crypto.scryptSync(otp, salt, 32).toString('hex');
}

function safeTimingEqualHex(aHex, bHex) {
  if (typeof aHex !== 'string' || typeof bHex !== 'string') return false;
  if (!/^[0-9a-f]+$/i.test(aHex) || !/^[0-9a-f]+$/i.test(bHex) || aHex.length !== bHex.length) {
    return false;
  }
  return crypto.timingSafeEqual(Buffer.from(aHex, 'hex'), Buffer.from(bHex, 'hex'));
}

function verifyPassword(password, storedHash) {
  if (typeof storedHash !== 'string') return false;
  const [salt, key] = storedHash.split(':');
  if (!salt || !key) return false;
  const derivedHex = crypto.scryptSync(password, salt, 64).toString('hex');
  return safeTimingEqualHex(key, derivedHex);
}

function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString('hex');
  const key = crypto.scryptSync(password, salt, 64).toString('hex');
  return `${salt}:${key}`;
}

async function logAudit(reqOrRole, actionOrActorId, entityTypeOrAction, entityIdOrType = null, detailsOrId = {}, reasonOrDetails = '', branchId = null) {
  if (!backendDb) return;
  try {
    if (typeof reqOrRole === 'string') {
      await backendDb.from('audit_logs').insert({
        actor_role: reqOrRole,
        actor_id: actionOrActorId || null,
        action: entityTypeOrAction,
        entity_type: entityIdOrType,
        entity_id: detailsOrId || null,
        details: typeof reasonOrDetails === 'object' && reasonOrDetails !== null ? reasonOrDetails : {},
      });
      return;
    }
    const req = reqOrRole;
    await backendDb.from('audit_logs').insert({
      actor_role: req?.user?.role || 'system',
      actor_id: req?.user?.staff_id || req?.user?.farmer_id || null,
      action: actionOrActorId,
      entity_type: entityTypeOrAction,
      entity_id: entityIdOrType,
      details: detailsOrId || {},
      reason: String(reasonOrDetails || ''),
      branch_id: branchId || req?.user?.branch_id || null,
      ip_address: String(req?.headers?.['x-forwarded-for'] || req?.socket?.remoteAddress || '').slice(0, 64),
    });
  } catch (err) {
    console.warn('Audit log failed:', err?.message || err);
  }
}

function escapeCsvCell(value) {
  const s = String(value ?? '');
  const safe = /^[=+\-@\t\r]/.test(s) ? `'${s}` : s;
  return `"${safe.replace(/"/g, '""')}"`;
}

function toCsv(rows, columns) {
  const header = columns.map((c) => escapeCsvCell(c)).join(',');
  const body = (rows || []).map((r) => columns.map((c) => escapeCsvCell(r[c])).join(','));
  return [header, ...body].join('\n');
}

const REFRESH_COOKIE_NAME = 'skas_refresh_handle';
const REFRESH_TTL_MS = 30 * 24 * 60 * 60 * 1000;

function getSessionEncryptionKey() {
  const secret = String(readEnv('SESSION_ENCRYPTION_KEY') || readEnv('NHOST_ADMIN_SECRET') || jwtSecret || '').trim();
  if (!secret) return null;
  return crypto.createHash('sha256').update(`skas-session-v1:${secret}`).digest();
}

function encryptServerToken(plain) {
  const value = String(plain || '');
  const key = getSessionEncryptionKey();
  if (!value || !key) return null;
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', key, iv);
  const encrypted = Buffer.concat([cipher.update(value, 'utf8'), cipher.final()]);
  const tag = cipher.getAuthTag();
  return `${iv.toString('base64')}:${tag.toString('base64')}:${encrypted.toString('base64')}`;
}

function decryptServerToken(encoded) {
  const key = getSessionEncryptionKey();
  if (!encoded || !key) return null;
  const parts = String(encoded).split(':');
  if (parts.length !== 3) return null;
  try {
    const iv = Buffer.from(parts[0], 'base64');
    const tag = Buffer.from(parts[1], 'base64');
    const ct = Buffer.from(parts[2], 'base64');
    const decipher = crypto.createDecipheriv('aes-256-gcm', key, iv);
    decipher.setAuthTag(tag);
    return Buffer.concat([decipher.update(ct), decipher.final()]).toString('utf8');
  } catch {
    return null;
  }
}

function createRefreshHandle() {
  return `skas_rt_${crypto.randomBytes(32).toString('base64url')}`;
}

function hashRefreshHandle(handle) {
  return crypto.createHash('sha256').update(String(handle || '')).digest('hex');
}

function parseCookieHeader(cookieHeader) {
  const out = {};
  for (const pair of String(cookieHeader || '').split(';')) {
    const idx = pair.indexOf('=');
    if (idx <= 0) continue;
    const k = pair.slice(0, idx).trim();
    const v = pair.slice(idx + 1).trim();
    try {
      out[k] = decodeURIComponent(v);
    } catch {
      out[k] = v;
    }
  }
  return out;
}

function extractRefreshHandle(req) {
  const cookies = parseCookieHeader(req.headers?.cookie);
  const fromCookie = String(cookies[REFRESH_COOKIE_NAME] || '').trim();
  if (fromCookie) return fromCookie;
  const fromBody = String(req.body?.refresh_handle || '').trim();
  return fromBody || '';
}

function isCookieOriginAllowed(req) {
  const origin = String(req.headers?.origin || '').trim().replace(/\/+$/, '');
  if (!origin) return true;
  const allowed = [readEnv('ALLOWED_ORIGIN'), readEnv('FRONTEND_URL'), readEnv('ADMIN_WEB_URL')]
    .filter(Boolean)
    .flatMap((v) => String(v).split(','))
    .map((s) => s.trim().replace(/\/+$/, ''))
    .filter(Boolean);
  if (allowed.length === 0) return true;
  if (!isProductionEnv() && /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/i.test(origin)) return true;
  return allowed.includes(origin);
}

function setRefreshCookie(res, handle, maxAgeSeconds = Math.floor(REFRESH_TTL_MS / 1000)) {
  res.setHeader(
    'Set-Cookie',
    `${REFRESH_COOKIE_NAME}=${encodeURIComponent(handle)}; Path=/; HttpOnly; Secure; SameSite=None; Partitioned; Max-Age=${maxAgeSeconds}`,
  );
}

function clearRefreshCookie(res) {
  res.setHeader(
    'Set-Cookie',
    `${REFRESH_COOKIE_NAME}=; Path=/; HttpOnly; Secure; SameSite=None; Partitioned; Max-Age=0`,
  );
}

function peekJwtAlgorithm(token) {
  const parts = String(token || '').split('.');
  if (parts.length !== 3) return null;
  try {
    const header = JSON.parse(Buffer.from(parts[0], 'base64url').toString('utf8'));
    return typeof header?.alg === 'string' ? header.alg.toUpperCase() : null;
  } catch {
    return null;
  }
}

function isAndroidNativeClient(req) {
  return String(req.headers?.['x-client-info'] || '').toLowerCase().startsWith('skas-android/');
}

async function loadAndVerifyFarmerActive(farmerId) {
  const { data: fr, error: frErr } = await backendDb
    .from('farmers')
    .select('id, full_name, is_active, is_approved, approval_status, token_version')
    .eq('id', farmerId)
    .maybeSingle();
  if (frErr) {
    const { data: frFallback } = await backendDb
      .from('farmers')
      .select('id, full_name, is_active, is_approved, approval_status')
      .eq('id', farmerId)
      .maybeSingle();
    if (!frFallback) return { error: 'Farmer account not found.' };
    const fbStatus = String(frFallback.approval_status || '').toLowerCase();
    if (fbStatus === 'rejected') return { error: 'Your registration was rejected. Contact the administrator.' };
    if (fbStatus === 'suspended' || (fbStatus === 'approved' && frFallback.is_active === false)) {
      return { error: 'Farmer account is inactive or suspended.' };
    }
    return { farmer: frFallback };
  }
  const statusStr = String(fr?.approval_status || '').toLowerCase();
  const isOpenOnboarding = statusStr === 'new' || statusStr === 'pending' || statusStr === 'pending_review';
  const blocked = !fr ||
    statusStr === 'rejected' ||
    statusStr === 'suspended' ||
    (!isOpenOnboarding && fr.is_active === false);
  if (blocked) {
    const msg = statusStr === 'rejected'
      ? 'Your registration was rejected. Contact the administrator.'
      : 'Farmer account is inactive or suspended.';
    return { error: msg };
  }
  return { farmer: fr };
}

function isFarmerAdminApproved(farmer) {
  if (!farmer) return false;
  const statusStr = String(farmer.approval_status || '').trim().toLowerCase();
  return statusStr === 'approved' || farmer.is_approved === true;
}

function computeNeedsProfileCompletion(farmer) {
  if (!farmer) return true;
  if (farmer.profile_completed === false) return true;
  const statusStr = String(farmer.approval_status || '').trim().toLowerCase();
  if (statusStr === 'new' && String(farmer.full_name || '').trim().length < 2) return true;
  return false;
}

async function requireAuth(req, res, next) {
  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7).trim() : null;
  if (!token) return res.status(401).json({ error: 'Authentication required' });

  const alg = peekJwtAlgorithm(token);
  if (alg === 'RS256') {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    try {
      const mmSession = await validateMiniMothSession(token);
      if (!mmSession.sessionId) {
        return res.status(401).json({ error: 'Invalid or expired session' });
      }
      const { data: bridgeRow, error: bridgeErr } = await backendDb
        .from('farmer_sessions')
        .select('id, farmer_id, provider_session_id, revoked_at, expires_at')
        .eq('provider_session_id', mmSession.sessionId)
        .maybeSingle();
      if (bridgeErr || !bridgeRow || bridgeRow.revoked_at) {
        return res.status(401).json({ error: 'Session revoked. Please sign in again.' });
      }
      if (bridgeRow.expires_at && new Date(bridgeRow.expires_at).getTime() < Date.now()) {
        return res.status(401).json({ error: 'Session expired. Please sign in again.', code: 'SESSION_EXPIRED' });
      }
      const { farmer, error: farmerBlocked } = await loadAndVerifyFarmerActive(bridgeRow.farmer_id);
      if (farmerBlocked) return res.status(401).json({ error: farmerBlocked });
      req.user = {
        sub: farmer.id,
        farmer_id: farmer.id,
        role: 'farmer',
        name: farmer.full_name,
        session_id: bridgeRow.id,
        provider_session_id: mmSession.sessionId,
        auth_provider: 'minimoth',
      };
      return next();
    } catch (err) {
      if (err instanceof MiniMothError && err.status === 503) {
        return res.status(503).json({ error: err.message, code: err.code });
      }
      return res.status(401).json({ error: 'Invalid or expired session', code: 'SESSION_EXPIRED' });
    }
  }

  if (!jwtSecret) return res.status(401).json({ error: 'Authentication required' });
  try {
    const decoded = jwt.verify(token, jwtSecret);
    if (decoded.staff_id && backendDb) {
      const { data: st } = await backendDb
        .from('staff_users')
        .select('id, role, is_active, branch_id, token_version, permissions')
        .eq('id', decoded.staff_id)
        .maybeSingle();
      if (!st || !st.is_active) {
        return res.status(401).json({ error: 'Staff account is inactive or suspended' });
      }
      if (decoded.tv && st.token_version && Number(decoded.tv) !== Number(st.token_version)) {
        return res.status(401).json({ error: 'Session revoked. Please sign in again.' });
      }
      decoded.role = st.role;
      decoded.branch_id = st.branch_id || null;
      decoded.permissions = st.permissions || {};
    } else if (decoded.farmer_id && decoded.role === 'farmer' && backendDb) {
      const { farmer, error: farmerBlocked } = await loadAndVerifyFarmerActive(decoded.farmer_id);
      if (farmerBlocked) return res.status(401).json({ error: farmerBlocked });
      if (decoded.tv && farmer.token_version && Number(decoded.tv) !== Number(farmer.token_version)) {
        return res.status(401).json({ error: 'Session revoked. Please sign in again.' });
      }
    }
    req.user = decoded;
    next();
  } catch {
    return res.status(401).json({ error: 'Invalid or expired session' });
  }
}

app.get('/', (_req, res) => {
  res.status(200).json({
    success: true,
    message: 'Sri Kumaran Agro Service backend API is running',
    status: 'online',
  });
});

async function safeDb(builder, fallback = { data: null, error: null }) {
  try {
    return await builder;
  } catch {
    return fallback;
  }
}

function sanitizeDbError(err) {
  if (!err) return null;
  return String(err.message || err.code || 'Database request failed.')
    .replace(/eyJ[a-zA-Z0-9._-]+/g, '[redacted]')
    .replace(/Bearer\s+[a-zA-Z0-9._-]+/gi, 'Bearer [redacted]')
    .slice(0, 200);
}

async function probeDatabaseConnection() {
  const startedAt = Date.now();
  if (!backendDb && !databaseConfigured) {
    return {
      connected: false,
      status: 'unconfigured',
      provider: 'nhost-postgres',
      error_code: 'GRAPHQL_ENDPOINT_MISSING',
      error: 'Nhost Hasura GraphQL system variables (NHOST_GRAPHQL_URL / NHOST_SUBDOMAIN + NHOST_REGION and NHOST_ADMIN_SECRET) are not available in this runtime.',
      staff_users_ready: false,
      farmers_ready: false,
      schema_ready: false,
      missing_tables: [],
      project_id_configured: Boolean(backendProjectId),
      api_key_configured: Boolean(databaseApiKey),
      database_id: databaseName,
      latency_ms: Date.now() - startedAt,
    };
  }
  if (!backendDb) {
    return {
      connected: false,
      status: 'unconfigured',
      provider: 'nhost-postgres',
      error_code: 'NHOST_AUTH_FAILED',
      error: 'NHOST_ADMIN_SECRET is missing from the Nhost Functions runtime environment.',
      staff_users_ready: false,
      farmers_ready: false,
      schema_ready: false,
      missing_tables: [],
      project_id_configured: Boolean(backendProjectId),
      api_key_configured: Boolean(databaseApiKey),
      database_id: databaseName,
      latency_ms: Date.now() - startedAt,
    };
  }

  try {
    if (typeof backendDb.probeConnection === 'function') {
      const probe = await backendDb.probeConnection(['staff_users', 'farmers', 'bills', 'payments', 'account_ledger']);
      const missing = Array.isArray(probe.missing_tables)
        ? probe.missing_tables
        : (Array.isArray(probe.missing_collections) ? probe.missing_collections : []);
      const resolvedErrorCode = probe.connected
        ? (probe.schema_ready ? null : (probe.error_code || 'SCHEMA_INCOMPLETE'))
        : (probe.error_code || 'DATABASE_REQUEST_FAILED');
      return {
        connected: Boolean(probe.connected),
        status: probe.connected ? (probe.schema_ready ? 'connected' : 'schema_incomplete') : 'disconnected',
        provider: 'nhost-postgres',
        error_code: resolvedErrorCode,
        error: probe.error || null,
        staff_users_ready: probe.connected && !missing.includes('staff_users'),
        farmers_ready: probe.connected && !missing.includes('farmers'),
        schema_ready: Boolean(probe.schema_ready),
        collections_count: probe.collections_count ?? null,
        missing_tables: missing,
        missing_collections: missing,
        project_id_configured: true,
        api_key_configured: true,
        database_id: databaseName,
        latency_ms: probe.latency_ms ?? (Date.now() - startedAt),
      };
    }
    const [staffRes, farmerRes] = await Promise.all([
      backendDb.from('staff_users').select('id').limit(1),
      backendDb.from('farmers').select('id').limit(1),
    ]);
    const schemaReady = !staffRes.error && !farmerRes.error;
    const firstErr = staffRes.error || farmerRes.error || null;
    return {
      connected: schemaReady,
      status: schemaReady ? 'connected' : 'schema_incomplete',
      provider: 'nhost-postgres',
      error_code: schemaReady ? null : String(firstErr?.code || 'SCHEMA_INCOMPLETE'),
      error: schemaReady ? null : sanitizeDbError(firstErr),
      staff_users_ready: !staffRes.error,
      farmers_ready: !farmerRes.error,
      schema_ready: schemaReady,
      project_id_configured: true,
      api_key_configured: true,
      database_id: databaseName,
      latency_ms: Date.now() - startedAt,
    };
  } catch (err) {
    const isTimeout = err?.name === 'TimeoutError' || err?.name === 'AbortError';
    return {
      connected: false,
      status: 'disconnected',
      provider: 'nhost-postgres',
      error_code: isTimeout ? 'DATABASE_TIMEOUT' : 'DATABASE_NETWORK_ERROR',
      error: isTimeout
        ? `backend health query timed out after ${databaseTimeoutMs}ms.`
        : sanitizeDbError(err) || 'Unable to reach backend.',
      staff_users_ready: false,
      farmers_ready: false,
      schema_ready: false,
      project_id_configured: Boolean(backendProjectId),
      api_key_configured: Boolean(databaseApiKey),
      database_id: databaseName,
      latency_ms: Date.now() - startedAt,
    };
  }
}

async function probeHttpService(url, timeoutMs = 4000) {
  if (!url || !/^https:\/\//i.test(url)) {
    return { ok: false, status: 0, error: 'URL not configured' };
  }
  const startedAt = Date.now();
  try {
    const resp = await fetchImpl(url, {
      method: 'GET',
      headers: { Accept: 'application/json, text/plain' },
      signal: AbortSignal.timeout(timeoutMs),
    });
    return { ok: resp.ok, status: resp.status, latency_ms: Date.now() - startedAt };
  } catch (err) {
    return {
      ok: false,
      status: 0,
      error: err?.name === 'TimeoutError' || err?.name === 'AbortError' ? 'timeout' : (err?.message || 'unreachable'),
      latency_ms: Date.now() - startedAt,
    };
  }
}

function classifyHealthStatus(db, jwtOk) {
  if (backendDb && jwtOk && db.connected && db.schema_ready) return 'CONNECTED';
  if (db.error_code === 'NHOST_AUTH_FAILED' || !jwtOk) return 'AUTHENTICATION_ERROR';
  if (db.error_code === 'DATABASE_TIMEOUT' || db.error_code === 'DATABASE_NETWORK_ERROR' || db.error_code === 'DATABASE_REQUEST_FAILED') {
    return 'CONNECTION_ERROR';
  }
  if (db.error_code === 'GRAPHQL_ENDPOINT_MISSING') return 'BACKEND_SERVICE_ERROR';
  if (!backendDb || db.error_code === 'SCHEMA_INCOMPLETE' || !db.schema_ready) return 'CONFIGURATION_ERROR';
  return 'BACKEND_SERVICE_ERROR';
}

async function buildHealthPayload() {
  const storageRoot = nhostEndpoints.storageUrl
    ? nhostEndpoints.storageUrl.replace(/\/v1\/?$/, '')
    : '';
  const hasuraHealthUrl = nhostEndpoints.graphqlUrl
    ? nhostEndpoints.graphqlUrl.replace(/\/v1\/graphql\/?$/, '/healthz')
    : '';
  const authHealthUrl = nhostEndpoints.authUrl
    ? `${nhostEndpoints.authUrl.replace(/\/+$/, '')}/healthz`
    : '';
  const storageHealthUrl = storageRoot ? `${storageRoot}/healthz` : '';

  const [db, authProbe, storageProbe, hasuraProbe, miniMothProbe] = await Promise.all([
    probeDatabaseConnection(),
    authHealthUrl ? probeHttpService(authHealthUrl) : Promise.resolve({ ok: false, status: 0, error: 'not_configured' }),
    storageHealthUrl ? probeHttpService(storageHealthUrl) : Promise.resolve({ ok: false, status: 0, error: 'not_configured' }),
    hasuraHealthUrl ? probeHttpService(hasuraHealthUrl) : Promise.resolve({ ok: false, status: 0, error: 'not_configured' }),
    probeMiniMothProvider({ fetchImpl }),
  ]);

  const jwtOk = Boolean(jwtSecret);
  const ok = Boolean(backendDb && jwtOk && db.connected && db.schema_ready);
  const classification = classifyHealthStatus(db, jwtOk);
  const smsProvider = String(readEnv('SMS_PROVIDER') || 'minimoth').trim().toLowerCase();
  const miniMothConfig = getMiniMothConfig();
  const miniMothKeyConfigured = miniMothConfig.apiKey.length > 0;
  const miniMothUrlExplicit = Boolean(String(readEnv('MINIMOTH_API_URL') || '').trim());
  const miniMothUrlValid = isMiniMothUrlValid(miniMothConfig.baseUrl);
  const minimothReady = miniMothKeyConfigured && miniMothUrlValid;
  const cronSecretConfigured = Boolean(String(readEnv('CRON_SECRET') || '').trim());
  const allowedOriginConfigured = Boolean(String(readEnv('ALLOWED_ORIGIN') || '').trim());
  const adminWebUrlConfigured = /^https:\/\//i.test(String(readEnv('ADMIN_WEB_URL') || '').trim());
  return {
    ok,
    status: ok ? 'online' : 'degraded',
    classification,
    service: 'sri-kumaran-agro-service-nhost-api',
    env: isProductionEnv() ? 'production' : 'development',
    runtime: 'nhost-functions',
    provider: 'nhost-postgres',
    database_configured: Boolean(backendDb),
    database_reachable: db.connected,
    schema_ready: db.schema_ready,
    staff_users_ready: db.staff_users_ready,
    farmers_ready: db.farmers_ready,
    missing_tables: Array.isArray(db.missing_tables) ? db.missing_tables : [],
    project_id_configured: db.project_id_configured,
    database_id: databaseName,
    database_error_code: db.error_code,
    database_error: db.error,
    latency_ms: db.latency_ms,
    jwt_configured: jwtOk,
    sms_provider: smsProvider,
    minimoth_configured: minimothReady,
    minimoth_available: Boolean(miniMothProbe?.available),
    cors_origins_configured: Boolean(readEnv('ALLOWED_ORIGIN') || readEnv('FRONTEND_URL') || readEnv('ADMIN_WEB_URL')),
    config: {
      minimoth_api_key_configured: miniMothKeyConfigured,
      minimoth_api_url_configured: miniMothUrlExplicit,
      minimoth_api_url_valid: miniMothUrlValid,
      cron_secret_configured: cronSecretConfigured,
      allowed_origin_configured: allowedOriginConfigured,
      admin_web_url_configured: adminWebUrlConfigured,
    },
    services: {
      functions: { ok: true, status: 200, runtime: 'nhost-functions' },
      auth: authProbe,
      storage: storageProbe,
      graphql: hasuraProbe,
      database: { ok: db.connected, schema_ready: db.schema_ready, error_code: db.error_code, latency_ms: db.latency_ms },
      schema: { ok: db.schema_ready, missing_tables: Array.isArray(db.missing_tables) ? db.missing_tables : [] },
      auth_config: { ok: jwtOk, jwt_configured: jwtOk },
      otp_provider: {
        ok: minimothReady ? Boolean(miniMothProbe?.available) : (smsProvider === 'msg91' && Boolean(readEnv('MSG91_AUTH_KEY'))),
        provider: smsProvider,
        configured: minimothReady,
        available: Boolean(miniMothProbe?.available),
        url_valid: miniMothUrlValid,
        status: miniMothProbe?.status ?? 0,
        error: miniMothProbe?.error ?? null,
      },
    },
    timestamp: new Date().toISOString(),
  };
}

// Lightweight liveness endpoint
app.get('/health', (_req, res) => {
  res.status(200).json({
    ok: true,
    status: 'online',
    service: 'sri-kumaran-agro-service-nhost-api',
    env: isProductionEnv() ? 'production' : 'development',
    runtime: 'nhost-functions',
    provider: 'nhost-postgres',
    database_configured: Boolean(backendDb),
    project_id_configured: Boolean(backendProjectId),
    database_id: databaseName,
    jwt_configured: Boolean(jwtSecret),
    minimoth_configured: isMiniMothConfigured(),
    timestamp: new Date().toISOString(),
  });
});

// Dedicated live backend connectivity probe
app.get('/health/database', async (_req, res) => {
  const probe = await probeDatabaseConnection();
  const httpStatus = probe.connected && probe.schema_ready ? 200 : 503;
  res.status(httpStatus).json({
    ok: probe.connected && probe.schema_ready,
    ...probe,
    timeout_ms: databaseTimeoutMs,
    timestamp: new Date().toISOString(),
  });
});

app.get('/api/health', async (_req, res) => {
  const payload = await buildHealthPayload();
  res.status(payload.ok ? 200 : 503).json(payload);
});

app.get('/api/auth/me', requireAuth, async (req, res) => {
  if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
  if (req.user.role === 'farmer' && req.user.farmer_id) {
    const { data: farmer } = await backendDb
      .from('farmers')
      .select('id, farmer_code, full_name, mobile_number, village, district, credit_limit, opening_balance, total_purchase, total_paid, outstanding_balance, credit_status, whatsapp_consent, is_approved, is_active')
      .eq('id', req.user.farmer_id)
      .maybeSingle();
    if (!farmer) return res.status(404).json({ error: 'Farmer profile not found.' });
    return res.json({ role: 'farmer', farmer });
  }
  if (req.user.staff_id) {
    const { data: staff } = await backendDb
      .from('staff_users')
      .select('id, full_name, email, mobile_number, role, is_active, branch_id, permissions, must_change_password, last_login_at')
      .eq('id', req.user.staff_id)
      .maybeSingle();
    if (!staff) return res.status(404).json({ error: 'Staff profile not found.' });
    return res.json({ role: staff.role, staff });
  }
  return res.status(401).json({ error: 'Invalid session.' });
});

app.get('/api/farmers/me', requireAuth, requireRoles('farmer'), async (req, res) => {
  if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
  const { data: farmer, error } = await backendDb
    .from('farmers')
    .select('id, farmer_code, full_name, mobile_number, phone_e164, village, district, block_taluk, state, credit_limit, opening_balance, total_purchase, total_paid, outstanding_balance, credit_status, whatsapp_consent, approval_status, is_approved, is_active, profile_completed, phone_verified_at, language')
    .eq('id', req.user.farmer_id)
    .maybeSingle();
  if (error) return res.status(500).json({ error: error.message, code: 'DATABASE_ERROR' });
  if (!farmer) return res.status(404).json({ error: 'Farmer profile not found.', code: 'FARMER_NOT_FOUND' });
  return res.json({
    role: 'farmer',
    farmer,
    requires_profile_completion: computeNeedsProfileCompletion(farmer),
  });
});

app.post('/api/auth/refresh', async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured', code: 'DB_NOT_CONFIGURED' });
    if (!isCookieOriginAllowed(req) && !req.body?.refresh_handle && !isAndroidNativeClient(req)) {
      return res.status(403).json({ error: 'Origin not permitted for session refresh.', code: 'CORS_FORBIDDEN' });
    }
    const handle = extractRefreshHandle(req);
    if (!handle) {
      clearRefreshCookie(res);
      return res.status(401).json({ error: 'No active session to refresh. Please sign in again.', code: 'MISSING_REFRESH_HANDLE' });
    }
    const handleHash = hashRefreshHandle(handle);
    const { data: sessionRow, error: sessErr } = await backendDb
      .from('farmer_sessions')
      .select('*')
      .eq('client_refresh_hash', handleHash)
      .maybeSingle();

    if (sessErr) {
      return res.status(503).json({ error: 'Unable to validate session right now.', code: 'SESSION_STORE_ERROR' });
    }
    if (!sessionRow || sessionRow.revoked_at) {
      clearRefreshCookie(res);
      return res.status(401).json({ error: 'Session expired or revoked. Please sign in again.', code: 'SESSION_REVOKED' });
    }

    const { farmer, error: farmerBlocked } = await loadAndVerifyFarmerActive(sessionRow.farmer_id);
    if (farmerBlocked) {
      await backendDb
        .from('farmer_sessions')
        .update({ revoked_at: new Date().toISOString() })
        .eq('id', sessionRow.id);
      clearRefreshCookie(res);
      return res.status(403).json({ error: farmerBlocked, code: 'FARMER_INACTIVE' });
    }

    const mmRefreshToken = decryptServerToken(sessionRow.mm_refresh_token_enc);
    if (!mmRefreshToken) {
      clearRefreshCookie(res);
      return res.status(401).json({ error: 'Session expired. Please sign in again.', code: 'SESSION_EXPIRED' });
    }

    const fresh = await refreshMiniMothSession(mmRefreshToken);
    if (!fresh.accessToken || !fresh.refreshToken) {
      clearRefreshCookie(res);
      return res.status(401).json({ error: 'Session refresh failed. Please sign in again.', code: 'SESSION_REFRESH_FAILED' });
    }

    const nextHandle = createRefreshHandle();
    const nextHash = hashRefreshHandle(nextHandle);
    const nowIso = new Date().toISOString();
    const { error: updateErr } = await backendDb
      .from('farmer_sessions')
      .update({
        mm_access_token_enc: encryptServerToken(fresh.accessToken),
        mm_refresh_token_enc: encryptServerToken(fresh.refreshToken),
        client_refresh_hash: nextHash,
        expires_at: fresh.expiresAt,
        last_rotated_at: nowIso,
        updated_at: nowIso,
      })
      .eq('id', sessionRow.id);

    if (updateErr) {
      return res.status(503).json({ error: 'Unable to save rotated session.', code: 'SESSION_STORE_ERROR' });
    }

    setRefreshCookie(res, nextHandle);
    await logAudit('farmer', farmer.id, 'farmer_session_refreshed', 'farmer_session', sessionRow.id, {
      provider: 'minimoth',
    });

    const payload = {
      access_token: fresh.accessToken,
      expires_at: fresh.expiresAt,
      provider: 'minimoth',
      session_id: sessionRow.id,
      role: 'farmer',
      farmer,
    };
    if (isAndroidNativeClient(req)) {
      payload.session_refresh_handle = nextHandle;
    }
    return res.json(payload);
  } catch (err) {
    if (err instanceof MiniMothError) {
      if (err.status === 401) clearRefreshCookie(res);
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    return res.status(500).json({ error: 'Session refresh failed.', code: 'SESSION_REFRESH_ERROR' });
  }
});

app.post('/api/auth/logout', async (req, res) => {
  try {
    if (!isCookieOriginAllowed(req) && !req.body?.refresh_handle && !isAndroidNativeClient(req)) {
      return res.status(403).json({ error: 'Origin not permitted for logout.', code: 'CORS_FORBIDDEN' });
    }
    const authHeader = req.headers.authorization || '';
    const bearer = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
    const handle = extractRefreshHandle(req);
    let revoked = false;

    if (backendDb && handle) {
      const handleHash = hashRefreshHandle(handle);
      const { data: sess } = await backendDb
        .from('farmer_sessions')
        .select('*')
        .eq('client_refresh_hash', handleHash)
        .maybeSingle();
      if (sess) {
        const mmAt = decryptServerToken(sess.mm_access_token_enc) || bearer;
        const mmRt = decryptServerToken(sess.mm_refresh_token_enc);
        if (sess.provider === 'minimoth' && mmAt && mmRt) {
          await logoutMiniMothSession({ accessToken: mmAt, refreshToken: mmRt });
        }
        await backendDb
          .from('farmer_sessions')
          .update({ revoked_at: new Date().toISOString(), updated_at: new Date().toISOString() })
          .eq('id', sess.id);
        await logAudit('farmer', sess.farmer_id, 'USER_LOGOUT', 'farmer_session', sess.id, { provider: 'minimoth' });
        revoked = true;
      }
    }

    if (bearer && !revoked) {
      const alg = peekJwtAlgorithm(bearer);
      if (alg === 'RS256' && backendDb) {
        try {
          const mmSession = await validateMiniMothSession(bearer);
          const { data: sess } = await backendDb
            .from('farmer_sessions')
            .select('*')
            .eq('provider_session_id', mmSession.sessionId)
            .maybeSingle();
          if (sess) {
            const mmRt = decryptServerToken(sess.mm_refresh_token_enc);
            if (mmRt) await logoutMiniMothSession({ accessToken: bearer, refreshToken: mmRt });
            await backendDb
              .from('farmer_sessions')
              .update({ revoked_at: new Date().toISOString(), updated_at: new Date().toISOString() })
              .eq('id', sess.id);
            await logAudit('farmer', sess.farmer_id, 'USER_LOGOUT', 'farmer_session', sess.id, { provider: 'minimoth' });
          }
        } catch {
          // Token already invalid/expired; proceed to clear cookie cleanly.
        }
      } else if (jwtSecret && backendDb) {
        try {
          const decoded = jwt.verify(bearer, jwtSecret);
          if (decoded.staff_id) {
            const { data: st } = await backendDb
              .from('staff_users')
              .select('token_version')
              .eq('id', decoded.staff_id)
              .maybeSingle();
            if (st) {
              await backendDb
                .from('staff_users')
                .update({ token_version: Number(st.token_version || 1) + 1 })
                .eq('id', decoded.staff_id);
            }
            await logAudit('staff', decoded.staff_id, 'USER_LOGOUT', 'staff', decoded.staff_id, { role: decoded.role });
          } else if (decoded.farmer_id) {
            const { data: fr } = await backendDb
              .from('farmers')
              .select('token_version')
              .eq('id', decoded.farmer_id)
              .maybeSingle();
            if (fr) {
              await backendDb
                .from('farmers')
                .update({ token_version: Number(fr.token_version || 1) + 1 })
                .eq('id', decoded.farmer_id);
            }
            await logAudit('farmer', decoded.farmer_id, 'USER_LOGOUT', 'farmer', decoded.farmer_id, {});
          }
        } catch {
          // Invalid token; still clear cookie cleanly.
        }
      }
    }

    clearRefreshCookie(res);
    res.json({ success: true, message: 'Signed out successfully.' });
  } catch (err) {
    clearRefreshCookie(res);
    res.status(500).json({ error: err.message || 'Logout failed.' });
  }
});

function requireRoles(...roles) {
  return (req, res, next) => {
    if (!req.user || !roles.includes(req.user.role)) {
      return res.status(403).json({ error: 'Access denied' });
    }
    next();
  };
}

async function sendSmsOtp(mobileNumber, otpCode) {
  if (readEnv('SMS_PROVIDER') === 'msg91' && readEnv('MSG91_AUTH_KEY')) {
    const resp = await fetch('https://control.msg91.com/api/v5/otp', {
      method: 'POST',
      headers: {
        authkey: readEnv('MSG91_AUTH_KEY'),
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        template_id: readEnv('MSG91_TEMPLATE_ID'),
        mobile: `91${mobileNumber}`,
        otp: otpCode,
      }),
    });
    if (!resp.ok) throw new Error('SMS gateway rejected OTP request');
    return;
  }
  throw new Error('SMS provider is not configured on backend server');
}

// ─── Farmer OTP Send (Official MiniMoth API or MSG91; cooldown, hourly limit & expiry) ──
const otpStatusBuckets = new Map();
function checkOtpStatusRateLimit(ip) {
  const now = Date.now();
  if (otpStatusBuckets.size > 1000) {
    for (const [k, v] of otpStatusBuckets) {
      if (!v.some((ts) => now - ts < 60_000)) otpStatusBuckets.delete(k);
    }
  }
  const list = (otpStatusBuckets.get(ip) || []).filter((ts) => now - ts < 60_000);
  if (list.length >= 20) return false;
  list.push(now);
  otpStatusBuckets.set(ip, list);
  return true;
}

async function findFarmerByMobile(mobile10, columns = 'id, is_active, is_approved') {
  const candidates = [mobile10, `+91${mobile10}`, `91${mobile10}`];
  return await backendDb
    .from('farmers')
    .select(columns)
    .in('mobile_number', candidates)
    .limit(1)
    .maybeSingle();
}

const otpInFlightMobiles = new Set();

function classifyFarmerAccess(farmer) {
  // Open OTP login: unregistered, new, pending, and pending_review farmers can verify phone & enter.
  if (!farmer) return null;
  const approvalStatus = String(farmer.approval_status || '').trim().toLowerCase();
  if (approvalStatus === 'rejected') {
    return {
      status: 403,
      code: 'FARMER_REJECTED',
      error: 'Your registration was rejected. Contact the administrator.',
    };
  }
  const isOpenOnboarding = approvalStatus === 'new' || approvalStatus === 'pending' || approvalStatus === 'pending_review';
  if (approvalStatus === 'suspended' || (!isOpenOnboarding && farmer.is_active === false)) {
    return {
      status: 403,
      code: 'FARMER_INACTIVE',
      error: 'This farmer account is suspended or inactive. Please contact Sri Kumaran Agro Service.',
    };
  }
  return null;
}

async function handleFarmerSendOtp(req, res) {
  let lockMobile = null;
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured', code: 'DB_NOT_CONFIGURED' });
    const mobile = normalizeIndianMobile10(req.body?.mobile_number || req.body?.phone);
    if (otpInFlightMobiles.has(mobile)) {
      return res.status(429).json({
        error: 'An OTP request is already in progress for this number. Please wait a few seconds.',
        code: 'OTP_REQUEST_IN_PROGRESS',
      });
    }
    otpInFlightMobiles.add(mobile);
    lockMobile = mobile;

    const { data: farmer, error: farmerErr } = await findFarmerByMobile(mobile, 'id, full_name, approval_status, is_active, is_approved');
    if (farmerErr) {
      return res.status(503).json({
        error: 'Unable to verify farmer account right now. Please try again shortly.',
        code: 'DATABASE_ERROR',
      });
    }

    const blocked = classifyFarmerAccess(farmer);
    if (blocked) {
      return res.status(blocked.status).json({ error: blocked.error, code: blocked.code });
    }
    const isNewFarmer = !farmer;

    const oneHourAgo = new Date(Date.now() - 60 * 60 * 1000).toISOString();
    const { data: recent, error: recentErr } = await backendDb
      .from('otp_challenges')
      .select('created_at')
      .eq('mobile_number', mobile)
      .gte('created_at', oneHourAgo)
      .order('created_at', { ascending: false });

    if (recentErr) {
      return res.status(503).json({
        error: 'Unable to check OTP request limits right now. Please try again shortly.',
        code: 'DATABASE_ERROR',
      });
    }

    if (recent && recent.length >= 5) {
      return res.status(429).json({
        error: 'Too many OTP requests. Please try again after an hour.',
        code: 'OTP_RATE_LIMITED',
      });
    }
    if (recent && recent[0]) {
      const elapsedMs = Date.now() - new Date(recent[0].created_at).getTime();
      if (elapsedMs < 60000) {
        const waitSec = Math.max(1, Math.ceil((60000 - elapsedMs) / 1000));
        return res.status(429).json({
          error: `Please wait ${waitSec} seconds before requesting another OTP.`,
          code: 'OTP_COOLDOWN',
          resend_after_seconds: waitSec,
        });
      }
    }

    const provider = String(readEnv('SMS_PROVIDER') || 'minimoth').trim().toLowerCase();

    if (provider === 'minimoth') {
      if (!isMiniMothConfigured()) {
        return res.status(503).json({
          error: 'MiniMoth OTP service is not configured on the server. Set MINIMOTH_API_KEY in server environment variables.',
          code: 'MINIMOTH_NOT_CONFIGURED',
        });
      }

      // Send via official MiniMoth API BEFORE persisting challenge so failed dispatches do not consume cooldown.
      const sent = await sendMiniMothOtp(mobile);
      const refSeed = sent.otpId || crypto.randomUUID();
      const refHash = crypto.createHash('sha256').update(`minimoth:${refSeed}`).digest('hex');
      const expiresIn = Math.min(Math.max(Number(sent.expiresInSeconds) || 300, 120), 600);
      const expiresAt = new Date(Date.now() + expiresIn * 1000).toISOString();

      const { error: insertErr } = await backendDb.from('otp_challenges').insert({
        mobile_number: mobile,
        otp_hash: refHash,
        salt: 'provider:minimoth',
        provider_otp_id: sent.otpId || null,
        attempts: 0,
        max_attempts: 5,
        expires_at: expiresAt,
      });
      if (insertErr) {
        return res.status(503).json({
          error: 'OTP could not be recorded for verification. Please try again shortly.',
          code: 'DATABASE_ERROR',
        });
      }

      await logAudit('farmer', farmer?.id || null, 'farmer_otp_sent', 'farmer', farmer?.id || null, {
        provider: 'minimoth',
        delivery_channel: sent.channel,
        is_new_farmer: isNewFarmer,
      });

      return res.json({
        success: true,
        provider: 'minimoth',
        otp_id: sent.otpId || null,
        delivery_channel: sent.channel,
        is_new_farmer: isNewFarmer,
        resend_after_seconds: 60,
        expires_in_seconds: expiresIn,
      });
    }

    if (provider === 'msg91' && readEnv('MSG91_AUTH_KEY')) {
      const otpCode = String(crypto.randomInt(100000, 999999));
      const salt = crypto.randomBytes(16).toString('hex');
      const otpHash = hashOtp(otpCode, salt);
      const expiresAt = new Date(Date.now() + 5 * 60 * 1000).toISOString();

      await sendSmsOtp(mobile, otpCode);
      const { error: insertErr } = await backendDb.from('otp_challenges').insert({
        mobile_number: mobile,
        otp_hash: otpHash,
        salt,
        attempts: 0,
        max_attempts: 5,
        expires_at: expiresAt,
      });
      if (insertErr) {
        return res.status(503).json({
          error: 'OTP could not be recorded for verification. Please try again shortly.',
          code: 'DATABASE_ERROR',
        });
      }

      await logAudit('farmer', farmer?.id || null, 'farmer_otp_sent', 'farmer', farmer?.id || null, {
        provider: 'msg91',
        is_new_farmer: isNewFarmer,
      });

      return res.json({
        success: true,
        provider: 'msg91',
        delivery_channel: 'sms',
        is_new_farmer: isNewFarmer,
        resend_after_seconds: 60,
        expires_in_seconds: 300,
      });
    }

    return res.status(503).json({
      error: 'OTP SMS provider is not configured on backend server.',
      code: 'OTP_PROVIDER_NOT_CONFIGURED',
    });
  } catch (err) {
    if (err instanceof MiniMothError) {
      await logAudit('farmer', null, 'farmer_otp_send_error', 'otp', null, {
        provider: 'minimoth',
        code: err.code,
        status: err.status,
      });
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    res.status(500).json({ error: err.message || 'Unable to send OTP.', code: 'OTP_SEND_ERROR' });
  } finally {
    if (lockMobile) otpInFlightMobiles.delete(lockMobile);
  }
}

app.post('/api/auth/farmer/send-otp', handleFarmerSendOtp);
app.post('/api/auth/send-otp', handleFarmerSendOtp);

// ─── MiniMoth OTP Delivery Status (Official GET /v1/otp/status/:otp_id) ───────
app.get('/api/auth/farmer/otp-status/:otp_id', async (req, res) => {
  try {
    const ip = String(req.headers['x-forwarded-for'] || req.socket?.remoteAddress || 'unknown').split(',')[0].trim();
    if (!checkOtpStatusRateLimit(ip)) {
      return res.status(429).json({ error: 'Too many status requests. Please wait a moment.', code: 'RATE_LIMITED' });
    }
    const status = await getMiniMothOtpStatus(req.params.otp_id);
    if (!status) return res.status(404).json({ error: 'OTP delivery status not found.', code: 'OTP_STATUS_NOT_FOUND' });
    return res.json(status);
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    res.status(500).json({ error: 'Unable to check OTP delivery status.', code: 'OTP_STATUS_ERROR' });
  }
});

// ─── Farmer OTP Verify (Official MiniMoth API or scrypt-hashed MSG91 challenge) ──
async function handleFarmerVerifyOtp(req, res) {
  try {
    if (!backendDb || !jwtSecret) return res.status(503).json({ error: 'Server not configured', code: 'SERVER_NOT_CONFIGURED' });
    const mobile = normalizeIndianMobile10(req.body?.mobile_number || req.body?.phone);
    const otp = String(req.body?.otp || req.body?.code || '').trim();
    if (!/^\d{6}$/.test(otp)) {
      return res.status(400).json({ error: 'Enter the 6-digit OTP sent to your mobile.', code: 'INVALID_OTP_FORMAT' });
    }

    // Re-check farmer status BEFORE consuming OTP; allow unregistered, new, pending, and pending_review farmers.
    const { data: existingFarmer, error: farmerErr } = await findFarmerByMobile(mobile, '*');
    if (farmerErr) {
      return res.status(503).json({
        error: 'Unable to verify farmer account right now. Please try again shortly.',
        code: 'DATABASE_ERROR',
      });
    }
    const blocked = classifyFarmerAccess(existingFarmer);
    if (blocked) {
      return res.status(blocked.status).json({ error: blocked.error, code: blocked.code });
    }
    let farmer = existingFarmer;

    const { data: challenge, error: challengeErr } = await backendDb
      .from('otp_challenges')
      .select('*')
      .eq('mobile_number', mobile)
      .is('consumed_at', null)
      .order('created_at', { ascending: false })
      .limit(1)
      .maybeSingle();

    if (challengeErr) {
      return res.status(503).json({
        error: 'Unable to verify OTP challenge right now. Please try again shortly.',
        code: 'DATABASE_ERROR',
      });
    }

    if (!challenge || new Date(challenge.expires_at).getTime() < Date.now()) {
      return res.status(400).json({ error: 'OTP expired. Please request a new OTP.', code: 'OTP_EXPIRED' });
    }
    const currentAttempts = Number(challenge.attempts) || 0;
    const maxAttempts = Number(challenge.max_attempts) > 0 ? Number(challenge.max_attempts) : 5;
    if (currentAttempts >= maxAttempts) {
      return res.status(429).json({ error: 'Too many attempts. Please request a new OTP.', code: 'TOO_MANY_ATTEMPTS' });
    }

    const isMiniMothChallenge = challenge.salt === 'provider:minimoth';
    let verifiedMiniMoth = null;

    if (isMiniMothChallenge) {
      try {
        verifiedMiniMoth = await verifyMiniMothOtp(mobile, otp);
      } catch (err) {
        if (err instanceof MiniMothError) {
          if (err.incrementAttempt) {
            const nextAttempts = currentAttempts + 1;
            await backendDb
              .from('otp_challenges')
              .update({ attempts: nextAttempts })
              .eq('id', challenge.id);
            const remaining = Math.max(0, maxAttempts - nextAttempts);
            await logAudit('farmer', farmer?.id || null, 'farmer_otp_failed', 'otp_challenge', challenge.id, {
              provider: 'minimoth',
              code: err.code,
              attempts_remaining: remaining,
            });
            return res.status(err.status).json({
              error: remaining > 0
                ? `${err.message} (${remaining} attempts left)`
                : 'Too many attempts. Please request a new OTP.',
              code: remaining > 0 ? err.code : 'TOO_MANY_ATTEMPTS',
              attempts_remaining: remaining,
            });
          }
          await logAudit('farmer', farmer?.id || null, 'farmer_otp_failed', 'otp_challenge', challenge.id, {
            provider: 'minimoth',
            code: err.code,
          });
          return res.status(err.status).json({ error: err.message, code: err.code });
        }
        throw err;
      }
    } else {
      const candidateHash = hashOtp(otp, challenge.salt);
      const matches = safeTimingEqualHex(candidateHash, challenge.otp_hash);
      if (!matches) {
        const nextAttempts = currentAttempts + 1;
        await backendDb
          .from('otp_challenges')
          .update({ attempts: nextAttempts })
          .eq('id', challenge.id);
        const remaining = Math.max(0, maxAttempts - nextAttempts);
        await logAudit('farmer', farmer?.id || null, 'farmer_otp_failed', 'otp_challenge', challenge.id, {
          provider: 'msg91',
          code: 'INVALID_OTP',
          attempts_remaining: remaining,
        });
        return res.status(401).json({
          error: remaining > 0
            ? `Invalid OTP. Please check the 6-digit code and try again. (${remaining} attempts left)`
            : 'Too many attempts. Please request a new OTP.',
          code: remaining > 0 ? 'INVALID_OTP' : 'TOO_MANY_ATTEMPTS',
          attempts_remaining: remaining,
        });
      }
    }

    const { data: consumed } = await backendDb
      .from('otp_challenges')
      .update({ consumed_at: new Date().toISOString() })
      .eq('id', challenge.id)
      .is('consumed_at', null)
      .select('id')
      .maybeSingle();

    if (!consumed) {
      return res.status(400).json({ error: 'OTP has already been used. Please request a new OTP.', code: 'OTP_ALREADY_USED' });
    }

    // Auto-create farmer account on first verified OTP with normalized E.164 mobile number.
    const phoneE164 = `+91${mobile}`;
    const nowIso = new Date().toISOString();
    let createdNewFarmer = false;
    if (!farmer) {
      const randSuffix = crypto.randomInt(1000, 9999);
      const newCode = `SKAS-N-${mobile.slice(-4)}-${randSuffix}`;
      const { data: inserted, error: insertFarmerErr } = await backendDb
        .from('farmers')
        .insert({
          farmer_code: newCode,
          full_name: '',
          mobile_number: phoneE164,
          phone_e164: phoneE164,
          village: '',
          district: '',
          block_taluk: '',
          state: 'Tamil Nadu',
          approval_status: 'new',
          is_approved: false,
          is_active: true,
          profile_completed: false,
          credit_limit: 0,
          opening_balance: 0,
          total_purchases: 0,
          total_purchase: 0,
          total_paid: 0,
          outstanding_balance: 0,
          whatsapp_opt_in: true,
          whatsapp_consent: true,
          phone_verified_at: nowIso,
        })
        .select('*')
        .maybeSingle();

      if (insertFarmerErr || !inserted) {
        // Race-safe duplicate protection: if another request just created this phone, reuse it.
        const { data: raced } = await findFarmerByMobile(mobile, '*');
        if (raced) {
          const racedBlocked = classifyFarmerAccess(raced);
          if (racedBlocked) {
            return res.status(racedBlocked.status).json({ error: racedBlocked.error, code: racedBlocked.code });
          }
          farmer = raced;
        } else {
          return res.status(503).json({
            error: 'Unable to create farmer account right now. Please try again shortly.',
            code: 'DATABASE_ERROR',
          });
        }
      } else {
        farmer = inserted;
        createdNewFarmer = true;
        await safeDb(backendDb.from('notifications').insert({
          farmer_id: farmer.id,
          title: 'Welcome to Sri Kumaran Agro Service',
          body: 'Your mobile number is verified. Complete your profile to start using all farmer services.',
          message: 'Your mobile number is verified. Complete your profile to start using all farmer services.',
          category: 'registration',
          is_read: false,
        }));
        await logAudit('farmer', farmer.id, 'farmer_auto_registered', 'farmer', farmer.id, {
          mobile_last4: mobile.slice(-4),
          approval_status: 'new',
        });
      }
    } else {
      await safeDb(backendDb.from('farmers').update({
        phone_verified_at: nowIso,
        phone_e164: farmer.phone_e164 || phoneE164,
        updated_at: nowIso,
      }).eq('id', farmer.id));
    }

    const requiresProfileCompletion = createdNewFarmer || computeNeedsProfileCompletion(farmer);

    try {
      await backendDb.from('farmer_auth_identities').upsert({
        farmer_id: farmer.id,
        phone_e164: phoneE164,
        provider: isMiniMothChallenge ? 'minimoth' : 'msg91',
        provider_identity_id: verifiedMiniMoth?.identityId || null,
        last_verified_at: nowIso,
      }, { onConflict: 'phone_e164' });
    } catch {
      // Optional identity table may not exist yet before SQL migration is run
    }

    if (isMiniMothChallenge && verifiedMiniMoth?.accessToken && verifiedMiniMoth?.refreshToken) {
      const refreshHandle = createRefreshHandle();
      const refreshHash = hashRefreshHandle(refreshHandle);
      const { data: sessionRow, error: sessInsertErr } = await backendDb
        .from('farmer_sessions')
        .insert({
          farmer_id: farmer.id,
          phone_e164: phoneE164,
          provider: 'minimoth',
          provider_session_id: verifiedMiniMoth.sessionId || null,
          provider_identity_id: verifiedMiniMoth.identityId || null,
          mm_access_token_enc: encryptServerToken(verifiedMiniMoth.accessToken),
          mm_refresh_token_enc: encryptServerToken(verifiedMiniMoth.refreshToken),
          client_refresh_hash: refreshHash,
          expires_at: verifiedMiniMoth.expiresAt,
        })
        .select('id')
        .maybeSingle();

      if (sessInsertErr || !sessionRow) {
        return res.status(503).json({
          error: 'Unable to establish secure session store. Apply farmer_sessions migration and retry.',
          code: 'SESSION_STORE_UNAVAILABLE',
        });
      }

      setRefreshCookie(res, refreshHandle);
      await logAudit('farmer', farmer.id, 'farmer_otp_verified', 'farmer', farmer.id, {
        provider: 'minimoth',
        session_id: sessionRow.id,
        is_new_farmer: createdNewFarmer,
      });

      const responsePayload = {
        access_token: verifiedMiniMoth.accessToken,
        expires_at: verifiedMiniMoth.expiresAt,
        provider: 'minimoth',
        session_id: sessionRow.id,
        role: 'farmer',
        farmer,
        is_new_farmer: createdNewFarmer,
        requires_profile_completion: requiresProfileCompletion,
      };
      if (isAndroidNativeClient(req)) {
        responsePayload.session_refresh_handle = refreshHandle;
      }
      return res.json(responsePayload);
    }

    const tv = Number(farmer.token_version || 1);
    const token = jwt.sign(
      {
        sub: farmer.id,
        farmer_id: farmer.id,
        role: 'farmer',
        name: farmer.full_name,
        tv,
        auth_provider: isMiniMothChallenge ? 'minimoth' : 'msg91',
      },
      jwtSecret,
      { expiresIn: '24h' },
    );

    await logAudit('farmer', farmer.id, 'farmer_otp_verified', 'farmer', farmer.id, {
      provider: isMiniMothChallenge ? 'minimoth' : 'msg91',
      is_new_farmer: createdNewFarmer,
    });

    res.json({
      access_token: token,
      role: 'farmer',
      farmer,
      is_new_farmer: createdNewFarmer,
      requires_profile_completion: requiresProfileCompletion,
    });
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    res.status(500).json({ error: err.message || 'Verification failed.', code: 'OTP_VERIFY_ERROR' });
  }
}

app.post('/api/auth/farmer/verify-otp', handleFarmerVerifyOtp);
app.post('/api/auth/verify-otp', handleFarmerVerifyOtp);

// ─── Farmer Registration Request (Persisted as pending approval; never grants login without OTP) ──
app.post('/api/auth/farmer/register-request', async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured', code: 'DB_NOT_CONFIGURED' });
    const fullName = String(req.body?.full_name || '').trim().slice(0, 80);
    const village = String(req.body?.village || '').trim().slice(0, 80);
    const district = String(req.body?.district || '').trim().slice(0, 80);
    const mobile = normalizeIndianMobile10(req.body?.mobile_number || req.body?.phone);
    if (!fullName) {
      return res.status(400).json({ error: 'Full name is required.', code: 'NAME_REQUIRED' });
    }

    const { data: existing, error: existingErr } = await findFarmerByMobile(mobile, 'id, approval_status, is_active, is_approved');
    if (existingErr) {
      return res.status(503).json({
        error: 'Unable to check existing registration right now. Please try again shortly.',
        code: 'DATABASE_ERROR',
      });
    }

    if (existing) {
      const approvalStatus = String(existing.approval_status || '').toLowerCase();
      if (approvalStatus === 'rejected') {
        return res.status(403).json({
          success: false,
          already_registered: true,
          approval_status: 'rejected',
          code: 'FARMER_REJECTED',
          error: 'Your registration was rejected. Contact the administrator.',
        });
      }
      if (approvalStatus === 'pending' || (approvalStatus !== 'approved' && existing.is_approved === false)) {
        return res.json({
          success: true,
          already_registered: true,
          approval_status: existing.approval_status || 'pending_review',
          message: 'Your registration is awaiting admin approval.',
        });
      }
      if (approvalStatus === 'suspended' || existing.is_active === false) {
        return res.status(403).json({
          success: false,
          already_registered: true,
          approval_status: 'suspended',
          error: 'This account is currently inactive. Please contact Sri Kumaran Agro Service.',
        });
      }
      return res.json({
        success: true,
        already_registered: true,
        approval_status: 'approved',
        message: 'This mobile number is already registered and approved. Use Send OTP to sign in.',
      });
    }

    const phoneE164 = `+91${mobile}`;
    const pendingCode = `PEND-${mobile.slice(-4)}-${Date.now().toString().slice(-5)}`;
    const { data: created, error: createErr } = await backendDb
      .from('farmers')
      .insert({
        farmer_code: pendingCode,
        full_name: fullName,
        mobile_number: phoneE164,
        phone_e164: phoneE164,
        village,
        district,
        approval_status: 'pending_review',
        is_approved: false,
        is_active: true,
        profile_completed: Boolean(fullName && village && district),
        credit_limit: 0,
      })
      .select('id, farmer_code, approval_status')
      .maybeSingle();

    if (createErr) {
      if (createErr.code === '23505') {
        return res.json({
          success: true,
          already_registered: true,
          approval_status: 'pending_review',
          message: 'Your registration is awaiting admin approval.',
        });
      }
      return res.status(503).json({
        error: 'Unable to save registration request right now. Please try again shortly.',
        code: 'DATABASE_ERROR',
      });
    }

    await logAudit('public', null, 'farmer_registration_requested', 'farmer', created?.id || null, {
      mobile_last4: mobile.slice(-4),
      village,
      district,
    });
    const noteText = `${fullName} (${village || district || 'Location pending'}) requested account access.`;
    await safeDb(backendDb.from('notifications').insert({
      title: 'New Farmer Registration Request',
      body: noteText,
      message: noteText,
      category: 'registration',
      is_read: false,
    }));

    res.status(201).json({
      success: true,
      approval_status: created?.approval_status || 'pending_review',
      farmer_id: created?.id || null,
      message: 'Your registration is awaiting admin approval.',
    });
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    res.status(500).json({ error: err.message || 'Unable to submit registration request.', code: 'REGISTER_REQUEST_ERROR' });
  }
});

// ─── Staff / Master Admin Login (Rate-limited, Account Lockout & First-Login Rotation) ──
const adminIpBuckets = new Map();
const ADMIN_MAX_ATTEMPTS = Math.max(3, Number(readEnv('ADMIN_LOGIN_MAX_ATTEMPTS') || 5));
const ADMIN_LOCKOUT_MS = Math.max(5, Number(readEnv('ADMIN_LOCKOUT_MINUTES') || 15)) * 60 * 1000;

function checkAdminIpRateLimit(ip) {
  const now = Date.now();
  if (adminIpBuckets.size > 1000) {
    for (const [k, v] of adminIpBuckets) {
      if (!v.some((ts) => now - ts < ADMIN_LOCKOUT_MS)) adminIpBuckets.delete(k);
    }
  }
  const bucket = adminIpBuckets.get(ip) || [];
  const fresh = bucket.filter((ts) => now - ts < ADMIN_LOCKOUT_MS);
  if (fresh.length === 0) adminIpBuckets.delete(ip);
  else adminIpBuckets.set(ip, fresh);
  return fresh.length < ADMIN_MAX_ATTEMPTS * 2;
}

function recordAdminIpAttempt(ip) {
  const bucket = adminIpBuckets.get(ip) || [];
  bucket.push(Date.now());
  adminIpBuckets.set(ip, bucket);
}

app.post('/api/auth/staff/login', async (req, res) => {
  if (!backendDb || !jwtSecret) return res.status(503).json({ error: 'Server not configured' });
  const ip = String(req.headers['x-forwarded-for'] || req.socket?.remoteAddress || 'unknown').split(',')[0].trim();
  if (!checkAdminIpRateLimit(ip)) {
    return res.status(429).json({ error: 'Too many login attempts. Please wait before trying again.' });
  }

  const email = String(req.body?.email || '').trim().toLowerCase();
  const password = String(req.body?.password || '');
  if (!email || !password) {
    return res.status(400).json({ error: 'Email and password are required' });
  }

  const { data: staff } = await backendDb
    .from('staff_users')
    .select('*')
    .eq('email', email)
    .eq('is_active', true)
    .maybeSingle();

  if (staff?.locked_until && new Date(staff.locked_until).getTime() > Date.now()) {
    return res.status(429).json({ error: 'Account temporarily locked due to failed attempts. Try again later.' });
  }

  if (!staff || !verifyPassword(password, staff.password_hash)) {
    recordAdminIpAttempt(ip);
    if (staff) {
      const nextAttempts = Number(staff.failed_login_attempts || 0) + 1;
      const updates = { failed_login_attempts: nextAttempts };
      if (nextAttempts >= ADMIN_MAX_ATTEMPTS) {
        updates.locked_until = new Date(Date.now() + ADMIN_LOCKOUT_MS).toISOString();
      }
      await backendDb.from('staff_users').update(updates).eq('id', staff.id);
    }
    await logAudit(req, 'STAFF_LOGIN_FAILED', 'staff', staff?.id || null, { email });
    return res.status(401).json({ error: 'Invalid credentials' });
  }

  const nowIso = new Date().toISOString();
  await backendDb
    .from('staff_users')
    .update({ last_login_at: nowIso, failed_login_attempts: 0, locked_until: null })
    .eq('id', staff.id);

  const tv = Number(staff.token_version || 1);
  const token = jwt.sign(
    {
      sub: staff.id,
      staff_id: staff.id,
      role: staff.role,
      name: staff.full_name,
      branch_id: staff.branch_id || null,
      tv,
      must_change_password: Boolean(staff.must_change_password),
    },
    jwtSecret,
    { expiresIn: '12h' },
  );
  req.user = { staff_id: staff.id, role: staff.role, branch_id: staff.branch_id || null };
  await logAudit(req, 'STAFF_LOGIN_SUCCESS', 'staff', staff.id, { email: staff.email, role: staff.role });
  res.json({
    access_token: token,
    role: staff.role,
    must_change_password: Boolean(staff.must_change_password),
    staff: {
      id: staff.id,
      full_name: staff.full_name,
      email: staff.email,
      mobile_number: staff.mobile_number,
      role: staff.role,
      is_active: staff.is_active,
      branch_id: staff.branch_id || null,
      permissions: staff.permissions || {},
      must_change_password: Boolean(staff.must_change_password),
      mfa_enabled: Boolean(staff.mfa_enabled),
      last_login_at: nowIso,
    },
  });
});

// ─── Mandatory First-Login / Self-Service Admin Password Change ──────────────
app.post('/api/auth/staff/change-password', requireAuth, async (req, res) => {
  if (!backendDb || !jwtSecret) return res.status(503).json({ error: 'Server not configured' });
  if (!req.user?.staff_id) return res.status(403).json({ error: 'Admin/staff session required' });

  const currentPassword = String(req.body?.current_password || '');
  const newPassword = String(req.body?.new_password || '');
  if (newPassword.length < 10) {
    return res.status(400).json({ error: 'New password must be at least 10 characters long.' });
  }
  if (currentPassword === newPassword) {
    return res.status(400).json({ error: 'New password must be different from the current password.' });
  }

  const { data: staff } = await backendDb
    .from('staff_users')
    .select('*')
    .eq('id', req.user.staff_id)
    .eq('is_active', true)
    .maybeSingle();

  if (!staff || !verifyPassword(currentPassword, staff.password_hash)) {
    return res.status(401).json({ error: 'Current password is incorrect.' });
  }

  const nextTv = Number(staff.token_version || 1) + 1;
  const nowIso = new Date().toISOString();
  await backendDb
    .from('staff_users')
    .update({
      password_hash: hashPassword(newPassword),
      must_change_password: false,
      password_changed_at: nowIso,
      token_version: nextTv,
      failed_login_attempts: 0,
      locked_until: null,
    })
    .eq('id', staff.id);

  const token = jwt.sign(
    {
      sub: staff.id,
      staff_id: staff.id,
      role: staff.role,
      name: staff.full_name,
      branch_id: staff.branch_id || null,
      tv: nextTv,
      must_change_password: false,
    },
    jwtSecret,
    { expiresIn: '12h' },
  );

  await logAudit(req, 'STAFF_PASSWORD_CHANGED', 'staff', staff.id, { role: staff.role });
  res.json({
    access_token: token,
    role: staff.role,
    must_change_password: false,
    staff: {
      id: staff.id,
      full_name: staff.full_name,
      email: staff.email,
      mobile_number: staff.mobile_number,
      role: staff.role,
      is_active: staff.is_active,
      branch_id: staff.branch_id || null,
      permissions: staff.permissions || {},
      must_change_password: false,
      mfa_enabled: Boolean(staff.mfa_enabled),
      last_login_at: staff.last_login_at || nowIso,
    },
  });
});

// ─── Secure Admin Password Reset (Non-Enumerating, Rate-Limited) ─────────────
app.post('/api/auth/staff/request-password-reset', async (req, res) => {
  if (!backendDb) return res.status(503).json({ error: 'Server not configured' });
  const ip = String(req.headers['x-forwarded-for'] || req.socket?.remoteAddress || 'unknown').split(',')[0].trim();
  if (!checkAdminIpRateLimit(ip)) {
    return res.status(429).json({ error: 'Too many requests. Please wait before trying again.' });
  }
  recordAdminIpAttempt(ip);

  const email = String(req.body?.email || '').trim().toLowerCase();
  const resendKey = String(readEnv('RESEND_API_KEY') || '').trim();
  const resendFrom = String(readEnv('RESEND_FROM_EMAIL') || 'no-reply@example.com').trim();
  const adminWebUrl = String(readEnv('ADMIN_WEB_URL') || '').trim().replace(/\/+$/, '');
  const emailConfigured = Boolean(resendKey && /^https:\/\//i.test(adminWebUrl));

  // Always return a generic message to avoid revealing whether an account exists
  const genericResponse = {
    success: true,
    email_delivery_configured: emailConfigured,
    message: emailConfigured
      ? 'If this email matches an active Admin account, a secure password reset link has been sent (valid for 15 minutes).'
      : 'If this email matches an active Admin account, a reset request has been registered. Set RESEND_API_KEY and ADMIN_WEB_URL in server environment variables to send reset emails automatically.',
  };
  if (!email) return res.json(genericResponse);

  const { data: staff } = await backendDb
    .from('staff_users')
    .select('id, email, full_name')
    .eq('email', email)
    .eq('is_active', true)
    .maybeSingle();

  if (staff) {
    const rawToken = crypto.randomBytes(24).toString('hex');
    const salt = crypto.randomBytes(16).toString('hex');
    const tokenHash = hashOtp(rawToken, salt);
    const expiresAt = new Date(Date.now() + 15 * 60 * 1000).toISOString();
    await backendDb.from('admin_password_resets').insert({
      staff_id: staff.id,
      token_hash: tokenHash,
      salt,
      expires_at: expiresAt,
    });
    if (emailConfigured) {
      const resetLink = `${adminWebUrl}/?reset_token=${encodeURIComponent(rawToken)}&email=${encodeURIComponent(staff.email)}`;
      try {
        await fetch('https://api.resend.com/emails', {
          method: 'POST',
          headers: {
            Authorization: `Bearer ${resendKey}`,
            'Content-Type': 'application/json',
          },
          body: JSON.stringify({
            from: resendFrom,
            to: [staff.email],
            subject: 'Sri Kumaran Agro Service — Admin Password Reset',
            text: `Hello ${staff.full_name || 'Admin'},\n\nUse this secure link to reset your Admin Website password (expires in 15 minutes):\n${resetLink}\n\nIf you did not request this, ignore this email.`,
          }),
          signal: AbortSignal.timeout(8000),
        });
      } catch (err) {
        console.warn('[SKAS] Password reset email send failed:', err?.message || err);
      }
    }
    await logAudit(req, 'ADMIN_PASSWORD_RESET_REQUESTED', 'staff', staff.id, {
      email: staff.email,
      email_sent: emailConfigured,
    });
    // Note: intentionally NOT logging or returning rawToken in HTTP response.
  }

  res.json(genericResponse);
});

app.post('/api/auth/staff/confirm-password-reset', async (req, res) => {
  if (!backendDb) return res.status(503).json({ error: 'Server not configured' });
  const ip = String(req.headers['x-forwarded-for'] || req.socket?.remoteAddress || 'unknown').split(',')[0].trim();
  if (!checkAdminIpRateLimit(ip)) {
    return res.status(429).json({ error: 'Too many requests. Please wait before trying again.' });
  }
  recordAdminIpAttempt(ip);
  const email = String(req.body?.email || '').trim().toLowerCase();
  const resetToken = String(req.body?.reset_token || '').trim();
  const newPassword = String(req.body?.new_password || '');
  if (!email || !resetToken || newPassword.length < 10) {
    return res.status(400).json({ error: 'Valid email, reset token, and new password (min 10 chars) are required.' });
  }

  const { data: staff } = await backendDb
    .from('staff_users')
    .select('id, token_version, role')
    .eq('email', email)
    .eq('is_active', true)
    .maybeSingle();

  if (!staff) return res.status(400).json({ error: 'Invalid or expired reset token.' });

  const { data: resetRow } = await backendDb
    .from('admin_password_resets')
    .select('*')
    .eq('staff_id', staff.id)
    .is('consumed_at', null)
    .order('created_at', { ascending: false })
    .limit(1)
    .maybeSingle();

  if (!resetRow || new Date(resetRow.expires_at).getTime() < Date.now()) {
    return res.status(400).json({ error: 'Invalid or expired reset token.' });
  }

  const candidateHash = hashOtp(resetToken, resetRow.salt);
  const matches = safeTimingEqualHex(candidateHash, resetRow.token_hash);
  if (!matches) return res.status(400).json({ error: 'Invalid or expired reset token.' });

  const nowIso = new Date().toISOString();
  await backendDb.from('admin_password_resets').update({ consumed_at: nowIso }).eq('id', resetRow.id);
  await backendDb
    .from('staff_users')
    .update({
      password_hash: hashPassword(newPassword),
      must_change_password: false,
      password_changed_at: nowIso,
      token_version: Number(staff.token_version || 1) + 1,
      failed_login_attempts: 0,
      locked_until: null,
    })
    .eq('id', staff.id);

  await logAudit(req, 'ADMIN_PASSWORD_RESET_COMPLETED', 'staff', staff.id, { role: staff.role });
  res.json({ success: true, message: 'Password updated successfully. You may now sign in.' });
});

// ─── Farmer Dashboard, Bills, Ledger, Payments, Visits ───────────────────────
app.get('/api/farmer/dashboard', requireAuth, requireRoles('farmer'), async (req, res) => {
  const farmerId = req.user.farmer_id;
  const [{ data: farmer, error: farmerErr }, { data: latestBill }, { data: allBills }, { data: allPayments }, { data: remCfg }] = await Promise.all([
    backendDb.from('farmers').select('*').eq('id', farmerId).maybeSingle(),
    backendDb.from('bills').select('*').eq('farmer_id', farmerId).order('bill_date', { ascending: false }).limit(1).maybeSingle(),
    backendDb.from('bills').select('id, bill_number, bill_date, due_date, total_amount, amount_paid, balance_due, is_cancelled').eq('farmer_id', farmerId).order('due_date', { ascending: true }),
    backendDb.from('payments').select('amount_paid, payment_date, created_at, status').eq('farmer_id', farmerId).order('payment_date', { ascending: false }),
    safeDb(backendDb.from('payment_reminder_settings').select('default_due_days, timezone').limit(1).maybeSingle(), { data: null, error: null }),
  ]);
  if (farmerErr) return res.status(500).json({ error: farmerErr.message, code: 'DATABASE_ERROR' });
  if (!farmer) return res.status(404).json({ error: 'Farmer profile not found.', code: 'FARMER_NOT_FOUND' });

  const fallbackDueDays = Number(remCfg?.default_due_days || farmer?.credit_due_period_days || 30);
  const todayIst = getIstDateParts(new Date(), remCfg?.timezone || 'Asia/Kolkata').dateIso;
  const validBills = (allBills || []).filter((b) => !b.is_cancelled);
  const validPayments = (allPayments || []).filter((p) => !['cancelled', 'failed'].includes(String(p.status || '').toLowerCase()));

  const totalPurchases = Math.round(validBills.reduce((s, b) => s + Number(b.total_amount || 0), 0) * 100) / 100;
  const totalPayments = Math.round(validPayments.reduce((s, p) => s + Number(p.amount_paid || 0), 0) * 100) / 100;

  let overdueAmount = 0;
  let billBalanceSum = 0;
  const billDueDates = [];
  for (const b of validBills) {
    const dueAmt = Math.round(Number(b.balance_due || 0) * 100) / 100;
    if (dueAmt <= 0.01) continue;
    billBalanceSum += dueAmt;
    const dueDate = computeBillDueDate({ ...b, credit_due_period_days: farmer?.credit_due_period_days }, fallbackDueDays);
    const daysFromDue = computeDaysFromDue(dueDate, todayIst);
    if (daysFromDue > 0) overdueAmount += dueAmt;
    billDueDates.push({
      bill_id: b.id,
      bill_number: b.bill_number || '',
      bill_date: String(b.bill_date || '').slice(0, 10),
      due_date: dueDate,
      total_amount: Number(b.total_amount || 0),
      amount_paid: Number(b.amount_paid || 0),
      balance_due: dueAmt,
      days_from_due: daysFromDue,
      is_overdue: daysFromDue > 0,
    });
  }
  billDueDates.sort((a, b) => a.due_date.localeCompare(b.due_date));

  const lastPaymentDate = validPayments.length
    ? String(validPayments[0].payment_date || validPayments[0].created_at || '').slice(0, 10)
    : null;

  res.json({
    farmer,
    latest_bill: latestBill,
    account_summary: {
      total_purchases: totalPurchases,
      total_payments: totalPayments,
      outstanding_credit: Math.round(Number(farmer?.outstanding_balance ?? billBalanceSum) * 100) / 100,
      overdue_amount: Math.round(overdueAmount * 100) / 100,
      last_payment_date: lastPaymentDate,
      next_due_date: billDueDates[0]?.due_date || farmer?.payment_due_date || null,
      unpaid_bills_count: billDueDates.length,
      bill_due_dates: billDueDates.slice(0, 20),
    },
  });
});

app.get('/api/farmer/bills', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await backendDb
    .from('bills')
    .select('*, bill_items(*)')
    .eq('farmer_id', req.user.farmer_id)
    .order('bill_date', { ascending: false });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.get('/api/farmer/ledger', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await backendDb
    .from('account_ledger')
    .select('*')
    .eq('farmer_id', req.user.farmer_id)
    .order('txn_date', { ascending: true })
    .order('created_at', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.get('/api/farmer/payments', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await backendDb
    .from('payments')
    .select('*')
    .eq('farmer_id', req.user.farmer_id)
    .order('payment_date', { ascending: false });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/farmer/field-visits', requireAuth, requireRoles('farmer'), async (req, res) => {
  const farmerId = req.user.farmer_id;
  const { data: farmer } = await backendDb.from('farmers').select('full_name, mobile_number').eq('id', farmerId).single();
  const code = `SKAS-FV-${Date.now().toString().slice(-6)}`;
  const { data, error } = await backendDb.from('field_visit_requests').insert({
    request_code: code,
    farmer_id: farmerId,
    farmer_name: farmer.full_name,
    mobile_number: farmer.mobile_number,
    village: req.body.village,
    district: req.body.district,
    crop_name: req.body.crop_name,
    field_location: req.body.field_location,
    request_type: req.body.request_type,
    problem_description: req.body.problem_description,
    preferred_visit_date: req.body.preferred_visit_date,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.get('/api/farmer/field-visits', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await backendDb
    .from('field_visit_requests')
    .select('*, field_visit_reports(*)')
    .eq('farmer_id', req.user.farmer_id)
    .order('created_at', { ascending: false });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.get('/api/farmer/notifications', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await backendDb
    .from('notifications')
    .select('*')
    .eq('farmer_id', req.user.farmer_id)
    .order('created_at', { ascending: false })
    .limit(100);
  if (error) return res.status(500).json({ error: error.message });
  const visible = (data || []).filter((n) => n.deleted_by_farmer !== true);
  res.json({ items: visible });
});

// ─── Core Admin / Staff Routes (Farmers, Products, Field Visits, Staff) ─────
app.get('/api/admin/farmers', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff', 'field_officer'), async (req, res) => {
  let query = backendDb
    .from('farmers')
    .select('*')
    .order('full_name', { ascending: true });
  const q = String(req.query.q || '').trim();
  if (q) {
    const safe = q.replace(/[%_,()]/g, ' ').trim();
    if (safe) {
      query = query.or(`full_name.ilike.%${safe}%,farmer_code.ilike.%${safe}%,mobile_number.ilike.%${safe}%,village.ilike.%${safe}%`);
    }
  }
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/admin/farmers', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  try {
    const b = req.body || {};
    const fullName = String(b.full_name || '').trim();
    if (!fullName) return res.status(400).json({ error: 'Farmer full name is required.' });
    const mobile = normalizeIndianMobile10(b.mobile_number);
    const farmerCode = String(b.farmer_code || '').trim().toUpperCase() || `SKAS-F-${Date.now().toString().slice(-6)}`;
    const openingBalance = Math.max(0, Number(b.opening_balance || 0));
    const creditLimit = Math.max(0, Number(b.credit_limit || 0));

    const { data, error } = await backendDb
      .from('farmers')
      .insert({
        farmer_code: farmerCode,
        full_name: fullName,
        mobile_number: mobile,
        village: String(b.village || '').trim(),
        district: String(b.district || '').trim(),
        credit_limit: creditLimit,
        opening_balance: openingBalance,
        outstanding_balance: openingBalance,
        total_purchases: 0,
        total_purchase: 0,
        whatsapp_opt_in: true,
        whatsapp_consent: true,
        approval_status: 'approved',
        is_approved: true,
        is_active: true,
        approved_at: new Date().toISOString(),
        approved_by: req.user.staff_id || null,
        created_by: req.user.staff_id || null,
      })
      .select()
      .single();

    if (error) {
      if (error.code === '23505') {
        return res.status(409).json({ error: 'A farmer with this mobile number or farmer code already exists.' });
      }
      return res.status(400).json({ error: error.message });
    }

    if (openingBalance > 0) {
      const todayIso = new Date().toISOString().slice(0, 10);
      await backendDb.from('account_ledger').insert({
        farmer_id: data.id,
        entry_date: todayIso,
        txn_date: todayIso,
        entry_type: 'debit',
        reference_number: `OPEN-${data.farmer_code}`,
        description: 'Opening Balance',
        debit_amount: openingBalance,
        credit_amount: 0,
        running_balance: openingBalance,
        created_by: req.user.staff_id || null,
      });
    }

    await logAudit(req, 'FARMER_CREATED', 'farmer', data.id, { farmer_code: data.farmer_code, opening_balance: openingBalance });
    res.status(201).json(data);
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status).json({ error: err.message });
    }
    res.status(500).json({ error: err.message || 'Unable to create farmer.' });
  }
});

app.patch('/api/admin/farmers/:id/status', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const rawApproval = String(req.body?.approval_status || '').trim().toLowerCase();
  const hasExplicitApproval = ['approved', 'rejected', 'pending', 'pending_review', 'new', 'suspended'].includes(rawApproval);
  const { data: existing } = await backendDb
    .from('farmers')
    .select('id, token_version, approval_status, is_active, is_approved')
    .eq('id', req.params.id)
    .maybeSingle();
  if (!existing) return res.status(404).json({ error: 'Farmer not found.' });

  const nowIso = new Date().toISOString();
  const updates = { updated_at: nowIso };
  let isActive;
  let auditAction = 'FARMER_STATUS_UPDATED';
  let notifyTitle = null;
  let notifyBody = null;

  if (hasExplicitApproval) {
    updates.approval_status = rawApproval;
    if (rawApproval === 'approved') {
      isActive = req.body?.is_active !== false;
      updates.is_approved = true;
      updates.is_active = isActive;
      updates.approved_at = nowIso;
      updates.approved_by = req.user.staff_id || null;
      updates.rejected_reason = null;
      auditAction = 'FARMER_APPROVED';
      notifyTitle = 'Account Approved';
      notifyBody = 'Your Sri Kumaran Agro Service profile has been approved. Credit and verified services are now enabled.';
    } else if (rawApproval === 'rejected') {
      isActive = false;
      updates.is_approved = false;
      updates.is_active = false;
      updates.rejected_reason = String(req.body?.reason || '').trim().slice(0, 200) || null;
      updates.token_version = Number(existing.token_version || 1) + 1;
      auditAction = 'FARMER_REJECTED';
      notifyTitle = 'Registration Rejected';
      notifyBody = 'Your registration was rejected. Contact the administrator.';
    } else if (rawApproval === 'suspended') {
      isActive = false;
      updates.is_active = false;
      updates.token_version = Number(existing.token_version || 1) + 1;
      auditAction = 'FARMER_SUSPENDED';
    } else {
      // 'new', 'pending', 'pending_review' keep basic OTP login enabled while unapproved
      isActive = true;
      updates.is_approved = false;
      updates.is_active = true;
      auditAction = rawApproval === 'pending_review' ? 'FARMER_MARKED_PENDING_REVIEW' : 'FARMER_MARKED_NEW';
    }
  } else {
    isActive = Boolean(req.body?.is_active);
    updates.is_active = isActive;
    if (isActive && ['pending', 'pending_review', 'new'].includes(String(existing.approval_status || '').toLowerCase())) {
      updates.approval_status = 'approved';
      updates.is_approved = true;
      updates.approved_at = nowIso;
      updates.approved_by = req.user.staff_id || null;
      notifyTitle = 'Account Approved';
      notifyBody = 'Your Sri Kumaran Agro Service account is approved. You can now sign in with mobile OTP.';
    } else if (!isActive) {
      updates.token_version = Number(existing.token_version || 1) + 1;
    }
    auditAction = isActive ? 'FARMER_ACTIVATED' : 'FARMER_SUSPENDED';
  }

  const { data, error } = await backendDb
    .from('farmers')
    .update(updates)
    .eq('id', req.params.id)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });

  if (notifyTitle && notifyBody) {
    await safeDb(backendDb.from('notifications').insert({
      farmer_id: data.id,
      title: notifyTitle,
      body: notifyBody,
      message: notifyBody,
      category: 'registration',
      is_read: false,
    }));
  }

  await logAudit(req, auditAction, 'farmer', data.id, {
    approval_status: data.approval_status,
    is_approved: data.is_approved,
    is_active: data.is_active,
  });
  res.json(data);
});

app.get('/api/admin/farmers/:id/ledger', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  const { data, error } = await backendDb
    .from('account_ledger')
    .select('*')
    .eq('farmer_id', req.params.id)
    .order('txn_date', { ascending: true })
    .order('created_at', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.get('/api/admin/products', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'stock_manager'), async (_req, res) => {
  const { data, error } = await backendDb
    .from('products')
    .select('*, suppliers:preferred_supplier_id(supplier_name)')
    .order('name', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });
  const items = (data || []).map((p) => ({
    ...p,
    preferred_supplier_name: p.suppliers?.supplier_name || '',
    stock_status: productStockStatus(p),
  }));
  res.json({ items });
});

app.post('/api/admin/products', requireAuth, requireRoles('master_admin', 'branch_manager', 'stock_manager'), async (req, res) => {
  const b = req.body || {};
  const name = String(b.name || '').trim();
  if (!name) return res.status(400).json({ error: 'Product name is required.' });
  const sellingPrice = Number(b.selling_price);
  const gstPercent = Number(b.gst_percent || 0);
  if (!Number.isFinite(sellingPrice) || sellingPrice < 0) {
    return res.status(400).json({ error: 'Selling price must be a non-negative number.' });
  }
  if (!Number.isFinite(gstPercent) || gstPercent < 0 || gstPercent > 28) {
    return res.status(400).json({ error: 'GST percent must be between 0 and 28.' });
  }
  const openingStock = Math.max(0, Number(b.opening_stock ?? b.current_stock ?? 0));
  const currentStock = Math.max(0, Number(b.current_stock ?? openingStock));

  const payload = {
    name,
    brand: String(b.brand || '').trim(),
    category: String(b.category || 'General').trim() || 'General',
    pack_size: String(b.pack_size || '').trim(),
    sku: b.sku ? String(b.sku).trim() : null,
    barcode: b.barcode ? String(b.barcode).trim() : null,
    hsn_code: b.hsn_code ? String(b.hsn_code).trim() : null,
    selling_price: sellingPrice,
    purchase_cost: b.purchase_cost !== undefined && b.purchase_cost !== null && b.purchase_cost !== '' ? Math.max(0, Number(b.purchase_cost)) : null,
    gst_percent: gstPercent,
    tax_inclusive: Boolean(b.tax_inclusive),
    is_gst_exempt: Boolean(b.is_gst_exempt),
    opening_stock: openingStock,
    current_stock: currentStock,
    min_stock_alert_level: Math.max(0, Number(b.min_stock_alert_level || 0)),
    storage_location: String(b.storage_location || 'Main Store').trim() || 'Main Store',
    image_url: b.image_url ? String(b.image_url).trim() : null,
    is_active: true,
  };

  const { data, error } = await backendDb.from('products').insert(payload).select().single();
  if (error) {
    if (error.code === '23505') {
      return res.status(409).json({ error: 'A product with this SKU or barcode already exists.' });
    }
    return res.status(400).json({ error: error.message });
  }

  if (currentStock > 0) {
    await backendDb.from('stock_movements').insert({
      product_id: data.id,
      movement_type: 'opening',
      reference_type: 'product_creation',
      reference_number: data.sku || data.id.slice(0, 8),
      quantity_delta: currentStock,
      unit_cost: data.purchase_cost,
      balance_after: currentStock,
      to_location: data.storage_location,
      reason: 'Initial opening stock',
      authorized_by: req.user.staff_id || null,
    });
  }

  await logAudit(req, 'PRODUCT_CREATED', 'product', data.id, { name: data.name, selling_price: data.selling_price, current_stock: currentStock });
  res.status(201).json({ ...data, stock_status: productStockStatus(data) });
});

app.get('/api/admin/field-visits', requireAuth, requireRoles('master_admin', 'branch_manager', 'field_officer', 'billing_staff'), async (req, res) => {
  let query = backendDb
    .from('field_visit_requests')
    .select('*, field_visit_reports(*), staff_users:assigned_officer_id(full_name)')
    .order('created_at', { ascending: false });
  if (req.user.role === 'field_officer' && req.user.staff_id) {
    query = query.or(`assigned_officer_id.eq.${req.user.staff_id},assigned_officer_id.is.null`);
  }
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  const items = (data || []).map((v) => ({
    ...v,
    assigned_officer_name: v.staff_users?.full_name || null,
  }));
  res.json({ items });
});

app.patch('/api/admin/field-visits/:id', requireAuth, requireRoles('master_admin', 'branch_manager', 'field_officer'), async (req, res) => {
  const b = req.body || {};
  const allowedStatuses = ['requested', 'approved', 'assigned', 'visit_scheduled', 'completed', 'cancelled'];
  const { data: existing } = await backendDb
    .from('field_visit_requests')
    .select('*')
    .eq('id', req.params.id)
    .maybeSingle();
  if (!existing) return res.status(404).json({ error: 'Field visit request not found.' });

  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.status === 'string' && allowedStatuses.includes(b.status)) {
    updates.status = b.status;
  }
  if (b.assigned_officer_id !== undefined) {
    updates.assigned_officer_id = b.assigned_officer_id || null;
  }
  if (b.scheduled_visit_date !== undefined) {
    updates.scheduled_visit_date = b.scheduled_visit_date || null;
  }

  const { data: updated, error } = await backendDb
    .from('field_visit_requests')
    .update(updates)
    .eq('id', req.params.id)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });

  if (typeof b.visit_notes === 'string' && b.visit_notes.trim()) {
    await backendDb.from('field_visit_reports').insert({
      visit_request_id: updated.id,
      officer_id: req.user.staff_id || updated.assigned_officer_id || null,
      visit_notes: b.visit_notes.trim(),
      recommended_products: String(b.recommended_products || '').trim(),
      follow_up_instructions: String(b.follow_up_instructions || '').trim(),
    });
  }

  const { data: refreshed } = await backendDb
    .from('field_visit_requests')
    .select('*, field_visit_reports(*), staff_users:assigned_officer_id(full_name)')
    .eq('id', updated.id)
    .single();

  if (updates.status && updates.status !== existing.status && updated.farmer_id) {
    const statusMap = {
      approved: 'field_visit_approved',
      assigned: 'field_visit_approved',
      scheduled: 'field_visit_scheduled',
      completed: 'field_visit_completed',
      report_submitted: 'field_visit_completed',
    };
    const evType = statusMap[updates.status] || null;
    if (evType) {
      const { data: fRow } = await backendDb.from('farmers').select('full_name').eq('id', updated.farmer_id).maybeSingle();
      void dispatchEventNotification({
        farmerId: updated.farmer_id,
        farmerName: fRow?.full_name || 'Farmer',
        eventType: evType,
        details: {
          visitId: updated.id,
          requestCode: updated.request_code || '',
          scheduledDate: updated.scheduled_visit_date || '',
          officerName: refreshed?.staff_users?.full_name || '',
        },
        dedupKey: `visit_${updated.id}_${updates.status}_${updated.scheduled_visit_date || 'na'}`,
      });
    } else {
      await backendDb.from('notifications').insert({
        farmer_id: updated.farmer_id,
        title: `Field Visit ${updates.status.replace(/_/g, ' ')}`,
        message: `Your field visit request (${updated.request_code}) status is now ${updates.status.replace(/_/g, ' ')}.`,
        category: 'field_visit',
        event_type: 'field_visit_update',
        target_type: 'field_visit',
        target_id: String(updated.id),
        action_label: 'View Visit',
      });
    }
  }

  await logAudit(req, 'FIELD_VISIT_UPDATED', 'field_visit_request', updated.id, { status: updated.status, assigned_officer_id: updated.assigned_officer_id });
  res.json({
    ...(refreshed || updated),
    assigned_officer_name: refreshed?.staff_users?.full_name || null,
  });
});

app.get('/api/admin/staff', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  let q = backendDb
    .from('staff_users')
    .select('id, full_name, email, mobile_number, role, is_active, monthly_collection_target, branch_id, permissions, last_login_at, suspended_reason, password_reset_at, must_change_password, created_at')
    .order('created_at', { ascending: false });
  if (req.user.role !== 'master_admin' && req.user.branch_id) {
    q = q.eq('branch_id', req.user.branch_id);
  }
  const { data, error } = await q;
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/admin/staff', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const email = String(b.email || '').trim().toLowerCase();
  const password = String(b.password || '');
  const role = String(b.role || 'field_officer').toLowerCase();
  if (!String(b.full_name || '').trim() || !email || !email.includes('@')) {
    return res.status(400).json({ error: 'Valid name and email are required.' });
  }
  if (!ALL_STAFF_ROLES.includes(role)) {
    return res.status(400).json({ error: 'Invalid staff role.' });
  }
  if (password.length < 8) {
    return res.status(400).json({ error: 'Staff password must be at least 8 characters.' });
  }

  const { data, error } = await backendDb
    .from('staff_users')
    .insert({
      full_name: String(b.full_name).trim(),
      email,
      mobile_number: String(b.mobile_number || '').replace(/\D/g, '').slice(0, 10) || null,
      role,
      password_hash: hashPassword(password),
      branch_id: b.branch_id || null,
      is_active: true,
      must_change_password: true,
      token_version: 1,
    })
    .select('id, full_name, email, mobile_number, role, is_active, monthly_collection_target, branch_id, last_login_at, suspended_reason, must_change_password, created_at')
    .single();
  if (error) {
    if (error.code === '23505') {
      return res.status(409).json({ error: 'A staff account with this email already exists.' });
    }
    return res.status(400).json({ error: error.message });
  }
  await logAudit(req, 'STAFF_CREATED', 'staff', data.id, { role: data.role });
  res.status(201).json(data);
});

// ─── Admin / Staff Atomic Billing Endpoint ───────────────────────────────────
app.post('/api/admin/bills', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
  const farmerId = String(req.body?.farmer_id || '').trim();
  if (!farmerId) return res.status(400).json({ error: 'Farmer ID is required.' });
  const items = Array.isArray(req.body?.items) ? req.body.items : [];
  if (items.length === 0) return res.status(400).json({ error: 'At least one bill item is required.' });
  for (const it of items) {
    const qty = Number(it?.quantity);
    const price = Number(it?.unit_price);
    const discount = Number(it?.discount_amount || 0);
    const gst = Number(it?.gst_percent || 0);
    if (!Number.isFinite(qty) || qty <= 0) return res.status(400).json({ error: 'Each item must have a positive quantity.' });
    if (!Number.isFinite(price) || price < 0) return res.status(400).json({ error: 'Each item must have a non-negative unit price.' });
    if (!Number.isFinite(discount) || discount < 0) return res.status(400).json({ error: 'Discount amount cannot be negative.' });
    if (!Number.isFinite(gst) || gst < 0 || gst > 100) return res.status(400).json({ error: 'GST percent must be between 0 and 100.' });
  }
  const amountPaid = Number(req.body?.amount_paid || 0);
  if (!Number.isFinite(amountPaid) || amountPaid < 0) {
    return res.status(400).json({ error: 'Amount paid must be a valid non-negative number.' });
  }

  const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', farmerId).single();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found' });

  const billTotal = Math.round(items.reduce((sum, it) => {
    const base = Number(it.quantity || 0) * Number(it.unit_price || 0);
    const taxable = Math.max(0, base - Number(it.discount_amount || 0));
    return sum + taxable + (taxable * Number(it.gst_percent || 0)) / 100;
  }, 0) * 100) / 100;
  const projectedDue = Math.round((Number(farmer.outstanding_balance || 0) + Math.max(0, billTotal - amountPaid)) * 100) / 100;

  const creditBlocked =
    farmer.credit_status === 'disabled' ||
    farmer.credit_status === 'on_hold' ||
    projectedDue > Number(farmer.credit_limit || 0);

  if (creditBlocked && req.user.role !== 'master_admin') {
    const overrideId = req.body.credit_override_id;
    let approved = false;
    if (overrideId) {
      const { data: ov } = await backendDb
        .from('credit_override_requests')
        .select('id, status, farmer_id')
        .eq('id', overrideId)
        .eq('farmer_id', farmer.id)
        .eq('status', 'approved')
        .maybeSingle();
      approved = Boolean(ov);
    }
    if (!approved) {
      return res.status(409).json({
        error: 'Farmer Credit Limit Exceeded. Collect more payment or request Admin approval.',
        code: 'CREDIT_LIMIT_EXCEEDED',
        projected_outstanding: projectedDue,
        credit_limit: Number(farmer.credit_limit || 0),
      });
    }
  }

  const allowNegative = req.user.role === 'master_admin' && Boolean(req.body.allow_negative_stock);
  const { data, error } = await backendDb.rpc('create_bill_with_stock_atomic', {
    p_farmer_id: farmerId,
    p_staff_id: req.user.staff_id,
    p_items: items,
    p_amount_paid: amountPaid,
    p_payment_mode: req.body.payment_mode || 'cash',
    p_notes: req.body.notes || '',
    p_allow_negative: allowNegative,
  });
  if (error) return res.status(400).json({ error: error.message });

  // Trigger real purchase & bill generated push notifications strictly AFTER DB RPC succeeds
  if (data?.bill_id && !data?.duplicate) {
    const prevBal = Number(farmer.outstanding_balance || 0);
    const addedDue = Math.max(0, Number(data.total_amount ?? billTotal) - Number(data.amount_paid ?? amountPaid));
    void dispatchBillCreatedNotifications({
      farmerId: farmer.id,
      farmerName: farmer.full_name,
      billId: data.bill_id,
      billNumber: data.bill_number || '',
      billTotal: Number(data.total_amount ?? billTotal),
      paidAmount: Number(data.amount_paid ?? amountPaid),
      balanceDue: Number(data.balance_due ?? addedDue),
      previousBalance: prevBal,
      newOutstanding: prevBal + addedDue,
      items,
      billDate: data.bill_date || new Date().toISOString(),
    });
    void syncBillReminderSchedules(data.bill_id);
    void autoSendWhatsAppBill(data.bill_id, req.user.staff_id || null);
  }

  res.status(201).json(data);
});

// ─── Admin Website Management Routes (Bills, Payments, Approvals, PDFs) ──────
app.get('/api/admin/registration-requests', requireAuth, requireRoles('master_admin', 'branch_manager'), async (_req, res) => {
  const [{ data: pendingFarmers, error: fErr }, { data: regNotifs, error: nErr }] = await Promise.all([
    backendDb
      .from('farmers')
      .select('id, farmer_code, full_name, mobile_number, village, district, block_taluk, state, approval_status, profile_completed, is_approved, is_active, created_at')
      .eq('is_approved', false)
      .order('created_at', { ascending: false }),
    backendDb
      .from('notifications')
      .select('id, title, message, category, is_read, created_at')
      .eq('category', 'registration')
      .order('created_at', { ascending: false })
      .limit(100),
  ]);
  if (fErr || nErr) {
    return res.status(500).json({ error: (fErr || nErr).message });
  }
  res.json({
    pending_farmers: pendingFarmers || [],
    notifications: regNotifs || [],
  });
});

app.get('/api/admin/bills', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  let query = backendDb
    .from('bills')
    .select('*, farmers(full_name, farmer_code, mobile_number, village), bill_items(*)')
    .order('bill_date', { ascending: false })
    .limit(200);
  if (req.query.farmer_id) query = query.eq('farmer_id', String(req.query.farmer_id).trim());
  if (req.query.status) query = query.eq('status', String(req.query.status).trim());
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  let items = data || [];
  const q = String(req.query.q || '').trim().toLowerCase();
  if (q) {
    items = items.filter((b) =>
      String(b.bill_number || '').toLowerCase().includes(q) ||
      String(b.farmers?.full_name || '').toLowerCase().includes(q) ||
      String(b.farmers?.mobile_number || '').toLowerCase().includes(q)
    );
  }
  res.json({ items });
});

app.patch('/api/admin/bills/:id', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  const b = req.body || {};
  const { data: existing, error: exErr } = await backendDb
    .from('bills')
    .select('id, bill_number, notes, due_date, is_cancelled')
    .eq('id', req.params.id)
    .maybeSingle();
  if (exErr) return res.status(500).json({ error: exErr.message });
  if (!existing) return res.status(404).json({ error: 'Bill not found.' });
  if (existing.is_cancelled) return res.status(409).json({ error: 'Cancelled bills cannot be edited.' });

  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.notes === 'string') updates.notes = b.notes.trim().slice(0, 500);
  if (typeof b.due_date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(b.due_date.trim())) {
    updates.due_date = b.due_date.trim();
  }
  const { data, error } = await backendDb
    .from('bills')
    .update(updates)
    .eq('id', req.params.id)
    .select('*, farmers(full_name, farmer_code, mobile_number, village), bill_items(*)')
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'BILL_UPDATED', 'bill', data.id, {
    bill_number: existing.bill_number,
    fields: Object.keys(updates).filter((k) => k !== 'updated_at'),
  }, String(b.reason || 'Metadata updated via Admin Website').slice(0, 200));
  res.json(data);
});

app.get('/api/admin/bills/:id/pdf', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  const { data: bill, error } = await backendDb.from('bills').select('*, bill_items(*)').eq('id', req.params.id).maybeSingle();
  if (error) return res.status(500).json({ error: error.message });
  if (!bill) return res.status(404).json({ error: 'Bill not found.' });
  const [{ data: farmer }, { data: shop }] = await Promise.all([
    backendDb.from('farmers').select('*').eq('id', bill.farmer_id).maybeSingle(),
    backendDb.from('business_settings').select('business_name, address, phone, gstin').eq('id', 1).maybeSingle(),
  ]);
  const buf = buildBillPdfBuffer(farmer || {}, bill, bill.bill_items || [], shop || {});
  res.setHeader('Content-Type', 'application/pdf');
  res.setHeader('Cache-Control', 'private, no-store');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Content-Disposition', `attachment; filename="SKAS_Bill_${String(bill.bill_number || 'invoice').replace(/[^a-zA-Z0-9_-]/g, '_')}.pdf"`);
  return res.send(buf);
});

app.get('/api/admin/payments', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  let query = backendDb
    .from('payments')
    .select('*, farmers(full_name, farmer_code, mobile_number, village)')
    .order('payment_date', { ascending: false })
    .limit(200);
  if (req.query.farmer_id) query = query.eq('farmer_id', String(req.query.farmer_id).trim());
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  let items = data || [];
  const q = String(req.query.q || '').trim().toLowerCase();
  if (q) {
    items = items.filter((p) =>
      String(p.receipt_number || '').toLowerCase().includes(q) ||
      String(p.reference_note || '').toLowerCase().includes(q) ||
      String(p.farmers?.full_name || '').toLowerCase().includes(q) ||
      String(p.farmers?.mobile_number || '').toLowerCase().includes(q)
    );
  }
  res.json({ items });
});

app.get('/api/admin/payments/:id/receipt.pdf', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  const { data: payment, error } = await backendDb.from('payments').select('*').eq('id', req.params.id).maybeSingle();
  if (error) return res.status(500).json({ error: error.message });
  if (!payment) return res.status(404).json({ error: 'Payment receipt not found.' });
  const [{ data: farmer }, { data: shop }] = await Promise.all([
    backendDb.from('farmers').select('*').eq('id', payment.farmer_id).maybeSingle(),
    backendDb.from('business_settings').select('business_name, address, phone, gstin').eq('id', 1).maybeSingle(),
  ]);
  const buf = buildPaymentReceiptPdfBuffer(
    farmer || {},
    payment,
    String(payment.reference_note || 'Account Ledger (FIFO)'),
    Number(farmer?.outstanding_balance ?? payment.balance_after ?? 0),
    shop || {},
  );
  res.setHeader('Content-Type', 'application/pdf');
  res.setHeader('Cache-Control', 'private, no-store');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Content-Disposition', `attachment; filename="SKAS_Receipt_${String(payment.receipt_number || 'receipt').replace(/[^a-zA-Z0-9_-]/g, '_')}.pdf"`);
  return res.send(buf);
});

app.post('/api/admin/bills/:id/cancel', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const reason = String(req.body?.reason || '').trim();
  if (reason.length < 3) return res.status(400).json({ error: 'A cancellation reason is required.' });
  const { data, error } = await backendDb.rpc('cancel_bill_reverse_stock_atomic', {
    p_bill_id: req.params.id,
    p_staff_id: req.user.staff_id,
    p_reason: reason,
  });
  if (error) return res.status(400).json({ error: error.message });
  // Phase 6: Reverse any loyalty points awarded on this bill
  try {
    await backendDb.rpc('reverse_bill_loyalty_points_atomic', {
      p_bill_id: req.params.id,
      p_staff_id: req.user.staff_id,
      p_reason: reason,
    });
  } catch { /* non-fatal if loyalty migration not active */ }

  // Notify farmer of authorized bill cancellation/correction
  const { data: cancelledBill } = await backendDb.from('bills').select('id, bill_number, farmer_id, total_amount, farmers(full_name)').eq('id', req.params.id).maybeSingle();
  if (cancelledBill?.farmer_id) {
    void dispatchEventNotification({
      farmerId: cancelledBill.farmer_id,
      farmerName: cancelledBill.farmers?.full_name || 'Farmer',
      eventType: 'bill_corrected',
      details: {
        billId: cancelledBill.id,
        billNumber: cancelledBill.bill_number || '',
        adjustmentAmount: Number(cancelledBill.total_amount || 0),
        reason: `This bill was cancelled. Reason: ${reason}`,
      },
      dedupKey: `bill_cancel_${cancelledBill.id}`,
    });
    void syncBillReminderSchedules(cancelledBill.id);
  }

  res.json(data);
});

// ─── PHASE 2: Official WhatsApp Business Cloud API Helper ────────────────────
const waApiVersion = readEnv('WHATSAPP_API_VERSION') || 'v21.0';
const waAccessToken = readEnv('WHATSAPP_ACCESS_TOKEN');
const waPhoneNumberId = readEnv('WHATSAPP_PHONE_NUMBER_ID');
const shopWhatsAppNumber = readEnv('SHOP_WHATSAPP_NUMBER') || '';

async function dispatchWhatsAppMessage({ mobile, templateName, bodyText, parameters = [] }) {
  if (!waAccessToken || !waPhoneNumberId) {
    throw new Error('WhatsApp Business API credentials are not configured on the backend.');
  }
  const to = `91${String(mobile).replace(/\D/g, '').slice(-10)}`;
  const endpoint = `https://graph.facebook.com/${waApiVersion}/${waPhoneNumberId}/messages`;

  const payload = templateName
    ? {
        messaging_product: 'whatsapp',
        to,
        type: 'template',
        template: {
          name: templateName,
          language: { code: 'en' },
          components: parameters.length
            ? [{ type: 'body', parameters: parameters.map((text) => ({ type: 'text', text: String(text) })) }]
            : undefined,
        },
      }
    : {
        messaging_product: 'whatsapp',
        to,
        type: 'text',
        text: { body: bodyText },
      };

  const resp = await fetch(endpoint, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${waAccessToken}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(payload),
  });
  const data = await resp.json().catch(() => ({}));
  if (!resp.ok) {
    throw new Error(data?.error?.message || `WhatsApp API rejected request (${resp.status})`);
  }
  return data?.messages?.[0]?.id || null;
}

function formatBillMessage(farmer, bill) {
  return [
    'SRI KUMARAN AGRO SERVICE',
    `Dear ${farmer.full_name},`,
    'Your purchase bill has been generated successfully.',
    `Bill Number: ${bill.bill_number}`,
    `Bill Date: ${String(bill.bill_date || '').slice(0, 10)}`,
    `Total Amount: ₹${Number(bill.total_amount).toFixed(2)}`,
    `Amount Paid: ₹${Number(bill.amount_paid).toFixed(2)}`,
    `Outstanding Amount: ₹${Number(farmer.outstanding_balance).toFixed(2)}`,
    'Thank you for choosing Sri Kumaran Agro Service.',
    'Your trusted farming partner.',
  ].join('\n');
}

function formatReminderMessage(farmer, template) {
  const base = template ||
    'SRI KUMARAN AGRO SERVICE\nDear {Farmer Name},\nYour account currently has an outstanding balance of ₹{Outstanding Balance}.\nPlease contact our shop for payment or account clarification.\nThank you.';
  return base
    .replaceAll('{Farmer Name}', farmer.full_name)
    .replaceAll('{Outstanding Balance}', Number(farmer.outstanding_balance).toFixed(2));
}

// ─── Farmer Account Statement & Consent Endpoints ────────────────────────────
app.get('/api/farmer/statement', requireAuth, requireRoles('farmer'), async (req, res) => {
  const farmerId = req.user.farmer_id;
  const from = req.query.from ? String(req.query.from) : null;
  const to = req.query.to ? String(req.query.to) : null;
  const [{ data: farmer }, { data: bills }, { data: payments }, { data: ledger }, rpcRes] = await Promise.all([
    backendDb.from('farmers').select('*').eq('id', farmerId).single(),
    backendDb.from('bills').select('*, bill_items(*)').eq('farmer_id', farmerId).order('bill_date', { ascending: false }),
    backendDb.from('payments').select('*').eq('farmer_id', farmerId).order('payment_date', { ascending: false }),
    backendDb.from('account_ledger').select('*').eq('farmer_id', farmerId).order('txn_date', { ascending: true }),
    backendDb.rpc('get_farmer_account_statement', { p_farmer_id: farmerId, p_from: from, p_to: to }),
  ]);
  res.json({
    farmer,
    bills: bills || [],
    payments: payments || [],
    ledger: ledger || [],
    statement_rows: (!rpcRes.error && rpcRes.data) ? rpcRes.data : (ledger || []),
    payment_due_date: farmer?.payment_due_date || null,
    shop_whatsapp_number: shopWhatsAppNumber,
  });
});

app.patch('/api/farmer/profile', requireAuth, requireRoles('farmer'), async (req, res) => {
  if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
  const { data: current, error: currentErr } = await backendDb
    .from('farmers')
    .select('id, full_name, village, district, block_taluk, state, approval_status, profile_completed')
    .eq('id', req.user.farmer_id)
    .maybeSingle();
  if (currentErr || !current) return res.status(404).json({ error: 'Farmer profile not found.', code: 'FARMER_NOT_FOUND' });

  const b = req.body || {};
  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.full_name === 'string' && b.full_name.trim().length >= 2) {
    updates.full_name = b.full_name.trim().slice(0, 80);
  }
  if (typeof b.village === 'string') {
    updates.village = b.village.trim().slice(0, 80);
  }
  if (typeof b.district === 'string') {
    updates.district = b.district.trim().slice(0, 80);
  }
  if (typeof b.block_taluk === 'string') {
    updates.block_taluk = b.block_taluk.trim().slice(0, 80);
  }
  if (typeof b.state === 'string') {
    updates.state = b.state.trim().slice(0, 60);
  }
  if (typeof b.whatsapp_consent === 'boolean') {
    updates.whatsapp_consent = b.whatsapp_consent;
  }
  if (b.language === 'en' || b.language === 'ta') {
    updates.language = b.language;
  }

  const nextName = updates.full_name ?? current.full_name ?? '';
  const nextVillage = updates.village ?? current.village ?? '';
  const nextDistrict = updates.district ?? current.district ?? '';
  const nextBlock = updates.block_taluk ?? current.block_taluk ?? '';
  const nextState = updates.state ?? current.state ?? '';
  const completing = b.complete_profile === true;
  if (completing) {
    if (String(nextName).trim().length < 2) {
      return res.status(400).json({ error: 'Full name is required (at least 2 characters).', code: 'NAME_REQUIRED' });
    }
    if (!String(nextVillage).trim() || !String(nextDistrict).trim() || !String(nextBlock).trim() || !String(nextState).trim()) {
      return res.status(400).json({ error: 'Village, district, block/taluk, and state are required.', code: 'LOCATION_REQUIRED' });
    }
    updates.profile_completed = true;
    const statusLower = String(current.approval_status || '').toLowerCase();
    if (!statusLower || statusLower === 'new') {
      updates.approval_status = 'pending_review';
    }
  } else if (
    current.profile_completed === false &&
    String(nextName).trim().length >= 2 &&
    String(nextVillage).trim() &&
    String(nextDistrict).trim() &&
    String(nextBlock).trim() &&
    String(nextState).trim()
  ) {
    updates.profile_completed = true;
    if (String(current.approval_status || '').toLowerCase() === 'new') {
      updates.approval_status = 'pending_review';
    }
  }

  const { data, error } = await backendDb
    .from('farmers')
    .update(updates)
    .eq('id', req.user.farmer_id)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });

  if (completing && !current.profile_completed) {
    await safeDb(backendDb.from('notifications').insert({
      title: 'New Farmer Profile Ready for Review',
      body: `${data.full_name} (${data.village}, ${data.block_taluk}, ${data.district}) completed OTP onboarding.`,
      message: `${data.full_name} (${data.village}, ${data.block_taluk}, ${data.district}) completed OTP onboarding.`,
      category: 'registration',
      is_read: false,
    }));
  }

  await logAudit('farmer', req.user.farmer_id, completing ? 'FARMER_PROFILE_COMPLETED' : 'FARMER_PROFILE_UPDATED', 'farmer', req.user.farmer_id, {
    fields: Object.keys(updates).filter((k) => k !== 'updated_at'),
  });
  res.json(data);
});

app.patch('/api/farmer/whatsapp-consent', requireAuth, requireRoles('farmer'), async (req, res) => {
  const consent = Boolean(req.body?.whatsapp_consent);
  const { data, error } = await backendDb
    .from('farmers')
    .update({
      whatsapp_consent: consent,
      whatsapp_opt_out_at: consent ? null : new Date().toISOString(),
      updated_at: new Date().toISOString(),
    })
    .eq('id', req.user.farmer_id)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit('farmer', req.user.farmer_id, 'UPDATE_WHATSAPP_CONSENT', 'farmer', req.user.farmer_id, { consent });
  res.json(data);
});

// ─── Admin WhatsApp Communication Center ─────────────────────────────────────
app.patch('/api/admin/farmers/:id/whatsapp-consent', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const consent = Boolean(req.body?.whatsapp_consent);
  const updates = {
    whatsapp_consent: consent,
    whatsapp_opt_out_at: consent ? null : new Date().toISOString(),
    updated_at: new Date().toISOString(),
  };
  if (req.body?.payment_due_date !== undefined) {
    updates.payment_due_date = req.body.payment_due_date || null;
  }
  const { data, error } = await backendDb.from('farmers').update(updates).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'ADMIN_UPDATE_WHATSAPP_CONSENT', 'farmer', req.params.id, updates);
  res.json(data);
});

app.get('/api/admin/whatsapp/messages', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  const msgType = String(req.query.type || '').trim();
  const status = String(req.query.status || '').trim();
  const farmerId = String(req.query.farmer_id || '').trim();
  const q = String(req.query.q || '').trim().toLowerCase();
  const limit = Math.min(200, Math.max(10, Number(req.query.limit || 120)));

  let query = backendDb
    .from('whatsapp_message_logs')
    .select('*, farmers(full_name, farmer_code, mobile_number, village)')
    .order('sent_at', { ascending: false })
    .limit(limit);
  if (msgType && msgType !== 'all') query = query.eq('message_type', msgType);
  if (status && status !== 'all') query = query.eq('status', status);
  if (farmerId) query = query.eq('farmer_id', farmerId);

  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  let items = (data || []).map((row) => ({
    ...row,
    farmer_name: row.farmers?.full_name || '',
    farmer_code: row.farmers?.farmer_code || '',
  }));
  if (q) {
    items = items.filter((r) =>
      [r.farmer_name, r.farmer_code, r.recipient_mobile, r.message_body, r.template_name, r.provider_message_id]
        .some((v) => String(v || '').toLowerCase().includes(q)),
    );
  }
  res.json({ items });
});

app.get('/api/admin/whatsapp/overview', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (_req, res) => {
  try {
    const [{ data: logs }, { data: templates, error: tplErr }] = await Promise.all([
      backendDb.from('whatsapp_message_logs').select('message_type, status, sent_at').order('sent_at', { ascending: false }).limit(1000),
      backendDb.from('whatsapp_templates').select('template_key, approval_status, is_enabled'),
    ]);
    const rows = logs || [];
    const byType = { bill: 0, payment: 0, statement: 0, reminder: 0, custom: 0, bulk: 0 };
    const byStatus = { sent: 0, delivered: 0, read: 0, failed: 0, skipped: 0, queued: 0 };
    for (const r of rows) {
      if (byType[r.message_type] !== undefined) byType[r.message_type] += 1;
      const st = String(r.status || '');
      if (st.startsWith('skipped_')) byStatus.skipped += 1;
      else if (byStatus[st] !== undefined) byStatus[st] += 1;
    }
    const tplRows = (!tplErr && Array.isArray(templates)) ? templates : WA_DEFAULT_TEMPLATES;
    res.json({
      provider: getWhatsAppProviderStatus(),
      total_messages: rows.length,
      by_type: byType,
      by_status: byStatus,
      templates_total: tplRows.length,
      templates_approved: tplRows.filter((t) => t.approval_status === 'approved' && t.is_enabled).length,
    });
  } catch (err) {
    res.status(500).json({ error: err?.message || 'Failed to load WhatsApp overview.' });
  }
});

app.get('/api/admin/whatsapp/templates', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (_req, res) => {
  const { data, error } = await backendDb.from('whatsapp_templates').select('*').order('template_key', { ascending: true });
  if (error) {
    return res.json({ items: WA_DEFAULT_TEMPLATES, migration_pending: true });
  }
  res.json({ items: data?.length ? data : WA_DEFAULT_TEMPLATES, migration_pending: false });
});

app.put('/api/admin/whatsapp/templates/:templateKey', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const key = String(req.params.templateKey || '').trim();
  const allowedKeys = WA_DEFAULT_TEMPLATES.map((t) => t.template_key);
  if (!allowedKeys.includes(key)) return res.status(400).json({ error: 'Invalid template key.' });
  const b = req.body || {};
  const metaName = String(b.meta_template_name || '').trim().replace(/[^a-z0-9_]/gi, '_').slice(0, 80);
  if (!metaName) return res.status(400).json({ error: 'Meta template name is required.' });
  const lang = b.language_code === 'ta' ? 'ta' : 'en';
  const status = ['draft', 'pending', 'approved', 'rejected'].includes(b.approval_status) ? b.approval_status : 'pending';
  const headerType = b.header_type === 'document' ? 'document' : 'none';
  const category = ['utility', 'marketing', 'authentication'].includes(b.category) ? b.category : 'utility';

  const update = {
    meta_template_name: metaName,
    language_code: lang,
    approval_status: status,
    header_type: headerType,
    category,
    is_enabled: b.is_enabled !== false,
    updated_by: req.user.staff_id || null,
    updated_at: new Date().toISOString(),
  };
  if (b.body_preview) update.body_preview = String(b.body_preview).trim().slice(0, 1000);

  const { data, error } = await backendDb.from('whatsapp_templates').update(update).eq('template_key', key).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'WA_TEMPLATE_UPDATED', 'whatsapp_templates', key, update);
  res.json({ template: data });
});

app.get('/api/admin/whatsapp/farmers/:id/history', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  const { data, error } = await backendDb
    .from('whatsapp_message_logs')
    .select('*, farmers(full_name, farmer_code)')
    .eq('farmer_id', req.params.id)
    .order('sent_at', { ascending: false })
    .limit(100);
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: (data || []).map((r) => ({ ...r, farmer_name: r.farmers?.full_name || '', farmer_code: r.farmers?.farmer_code || '' })) });
});

app.get('/api/admin/whatsapp/reminder-settings', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data, error } = await backendDb.from('payment_reminder_settings').select('*').eq('id', 1).single();
  if (error) return res.status(500).json({ error: error.message });
  res.json(data);
});

app.put('/api/admin/whatsapp/reminder-settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const payload = {
    enabled: Boolean(req.body?.enabled),
    frequency_days: Math.min(Math.max(Number(req.body?.frequency_days || 7), 1), 90),
    due_date: req.body?.due_date || null,
    min_outstanding_amount: Math.max(Number(req.body?.min_outstanding_amount || 0), 0),
    message_template: String(req.body?.message_template || '').trim(),
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await backendDb.from('payment_reminder_settings').update(payload).eq('id', 1).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_REMINDER_SETTINGS', 'payment_reminder_settings', null, payload);
  res.json(data);
});

app.post('/api/admin/whatsapp/send-bill', requireAuth, requireRoles('master_admin', 'billing_staff', 'branch_manager'), async (req, res) => {
  const billId = String(req.body?.bill_id || '').trim();
  if (!billId) return res.status(400).json({ error: 'bill_id is required.' });
  const result = await sendWhatsAppBillById({
    billId,
    staffId: req.user.staff_id || null,
    attachPdf: req.body?.attach_pdf !== false,
    allowDuplicate: Boolean(req.body?.force),
  });
  if (result.notFound) return res.status(404).json({ error: result.error });
  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_BILL', 'bill', billId, { status: result.log?.status, providerId: result.log?.provider_message_id });
  const httpCode = result.log?.status === 'sent' ? 200 : (result.log?.status === 'skipped_opt_out' || result.log?.status === 'skipped_duplicate' ? 409 : 502);
  res.status(httpCode).json(result.log || { error: result.error });
});

app.post('/api/admin/whatsapp/send-payment', requireAuth, requireRoles('master_admin', 'billing_staff', 'collection_staff', 'branch_manager'), async (req, res) => {
  const paymentId = String(req.body?.payment_id || '').trim();
  if (!paymentId) return res.status(400).json({ error: 'payment_id is required.' });
  const result = await sendWhatsAppPaymentReceiptById({
    paymentId,
    allocationText: String(req.body?.allocation_text || 'Account Ledger (FIFO)'),
    staffId: req.user.staff_id || null,
    allowDuplicate: Boolean(req.body?.force),
  });
  if (result.notFound) return res.status(404).json({ error: result.error });
  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_PAYMENT', 'payment', paymentId, { status: result.log?.status });
  const httpCode = result.log?.status === 'sent' ? 200 : (result.log?.status === 'skipped_opt_out' ? 409 : 502);
  res.status(httpCode).json(result.log || { error: result.error });
});

app.post('/api/admin/whatsapp/send-statement', requireAuth, requireRoles('master_admin', 'billing_staff', 'branch_manager'), async (req, res) => {
  const farmerId = String(req.body?.farmer_id || '').trim();
  const statementType = ['daily', 'monthly', 'date_range', 'bill_wise', 'payment_history'].includes(req.body?.statement_type)
    ? req.body.statement_type
    : 'monthly';
  const fromDate = req.body?.from_date ? String(req.body.from_date).slice(0, 10) : null;
  const toDate = req.body?.to_date ? String(req.body.to_date).slice(0, 10) : null;
  const periodLabel = String(req.body?.period_label || (fromDate && toDate ? `${fromDate} to ${toDate}` : statementType.replace('_', ' '))).trim();

  const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', farmerId).maybeSingle();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });

  const built = await buildFarmerStatementData({ farmer, statementType, fromDate, toDate, periodLabel });
  const payload = buildWhatsAppStatementPayload({
    farmer,
    statementType,
    periodLabel: built.periodLabel,
    openingBalance: built.summary.opening_balance,
    totalPurchases: built.summary.total_purchases,
    totalPaid: built.summary.total_paid,
    closingBalance: built.summary.closing_balance,
    shopName: built.shop?.business_name || 'Sri Kumaran Agro Service',
  });
  const pdfBuffer = buildStatementPdfBuffer({
    farmer,
    statementType,
    periodLabel: built.periodLabel,
    fromDate: built.fromDate,
    toDate: built.toDate,
    rows: built.rows,
    summary: built.summary,
    shop: built.shop,
  });

  const signedToken = jwtSecret ? createPdfAccessToken(jwtSecret, { type: 'statement', farmer_id: farmer.id, st: statementType, from: built.fromDate, to: built.toDate }, 86_400) : null;
  const log = await sendTrackedWhatsAppMessage({
    farmer,
    messageType: 'statement',
    templateKey: payload.templateKey,
    fallbackTemplateName: readEnv('WHATSAPP_STATEMENT_TEMPLATE') || 'skas_account_statement',
    bodyText: payload.bodyText,
    bodyParameters: payload.parameters,
    pdfBuffer,
    pdfFilename: payload.filename,
    signedPdfToken: signedToken,
    statementType,
    statementFrom: built.fromDate || null,
    statementTo: built.toDate || null,
    sentBy: req.user.staff_id || null,
    metadata: { period_label: built.periodLabel, statement_type: statementType, row_count: built.rows.length },
  });

  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_STATEMENT', 'farmer', farmer.id, { status: log?.status, statementType, periodLabel: built.periodLabel });
  res.status(log?.status === 'sent' ? 200 : (log?.status === 'skipped_opt_out' ? 409 : 502)).json(log);
});

app.post('/api/admin/whatsapp/send-reminder', requireAuth, requireRoles('master_admin', 'billing_staff', 'branch_manager'), async (req, res) => {
  const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', req.body?.farmer_id).maybeSingle();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });
  if (Number(farmer.outstanding_balance) <= 0.01) {
    return res.status(400).json({ error: 'Account is settled. Payment reminder is not sent for ₹0 balance.' });
  }
  const stageKey = String(req.body?.stage_key || 'upcoming');
  const periodKey = `${new Date().toISOString().slice(0, 10)}_${stageKey}`;
  const payload = buildWhatsAppReminderPayload({
    farmer,
    billNumber: String(req.body?.bill_number || ''),
    dueAmount: Number(farmer.outstanding_balance || 0),
    dueDate: String(farmer.payment_due_date || new Date().toISOString().slice(0, 10)),
    stageKey,
  });
  const log = await sendTrackedWhatsAppMessage({
    farmer,
    messageType: 'reminder',
    templateKey: payload.templateKey,
    fallbackTemplateName: readEnv('WHATSAPP_REMINDER_TEMPLATE') || 'skas_payment_reminder',
    bodyText: payload.bodyText,
    bodyParameters: payload.parameters,
    dedupKey: `wa_manual_rem_${farmer.id}_${periodKey}`,
    reminderPeriodKey: periodKey,
    deliveryStage: stageKey,
    enforceQuietHours: false,
    sentBy: req.user.staff_id || null,
  });
  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_REMINDER', 'farmer', farmer.id, { status: log?.status, stageKey });
  res.status(log?.status === 'sent' ? 200 : (log?.status?.startsWith('skipped_') ? 409 : 502)).json(log);
});

app.post('/api/admin/whatsapp/send-manual', requireAuth, requireRoles('master_admin', 'billing_staff', 'branch_manager'), async (req, res) => {
  const farmerId = String(req.body?.farmer_id || '').trim();
  const message = String(req.body?.message || '').trim();
  const templateKey = String(req.body?.template_key || 'manual_custom').trim();
  if (!farmerId || message.length < 3) {
    return res.status(400).json({ error: 'Select a farmer and enter a message (at least 3 characters).' });
  }
  const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', farmerId).maybeSingle();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });

  const bodyText = `Dear ${farmer.full_name}, ${message} — Sri Kumaran Agro Service.`;
  const log = await sendTrackedWhatsAppMessage({
    farmer,
    messageType: 'custom',
    templateKey,
    fallbackTemplateName: 'skas_farmer_update',
    bodyText,
    bodyParameters: [farmer.full_name, message.slice(0, 900)],
    sentBy: req.user.staff_id || null,
  });
  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_MANUAL', 'farmer', farmer.id, { status: log?.status, templateKey });
  res.status(log?.status === 'sent' ? 200 : (log?.status?.startsWith('skipped_') ? 409 : 502)).json(log);
});

app.post('/api/admin/whatsapp/send-bulk', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const group = String(req.body?.group || 'all_opted_in').trim();
  const groupValue = String(req.body?.group_value || '').trim().toLowerCase();
  const message = String(req.body?.message || '').trim();
  const templateKey = String(req.body?.template_key || 'bulk_notice').trim();
  const farmerIds = Array.isArray(req.body?.farmer_ids) ? req.body.farmer_ids.map(String) : [];

  if (message.length < 5) return res.status(400).json({ error: 'Enter a message (at least 5 characters) for bulk delivery.' });

  const { data: allFarmers } = await backendDb.from('farmers').select('*').eq('is_active', true).order('full_name', { ascending: true });
  const targets = (allFarmers || []).filter((f) => {
    if (group === 'selected') return farmerIds.includes(f.id);
    if (group === 'pending_credit') return Number(f.outstanding_balance || 0) > 0.01;
    if (group === 'overdue') {
      if (Number(f.outstanding_balance || 0) <= 0.01) return false;
      if (!f.payment_due_date) return false;
      return computeDaysFromDue(String(f.payment_due_date).slice(0, 10), getIstDateParts().dateIso) > 0;
    }
    if (group === 'village') return groupValue && String(f.village || '').toLowerCase().includes(groupValue);
    if (group === 'district') return groupValue && String(f.district || '').toLowerCase().includes(groupValue);
    return f.whatsapp_consent === true; // all_opted_in
  });

  if (!targets.length) return res.status(400).json({ error: 'No matching farmers found for the selected group.' });
  const capped = targets.slice(0, 100);
  const campaignTag = `bulk_${Date.now()}`;
  let sentCount = 0;
  let failedCount = 0;
  let skippedCount = 0;

  for (const farmer of capped) {
    const bodyText = `Dear ${farmer.full_name}, ${message} — Sri Kumaran Agro Service.`;
    const log = await sendTrackedWhatsAppMessage({
      farmer,
      messageType: 'bulk',
      templateKey,
      fallbackTemplateName: 'skas_bulk_announcement',
      bodyText,
      bodyParameters: [farmer.full_name, message.slice(0, 900)],
      dedupKey: `${campaignTag}_${farmer.id}`,
      campaignGroup: group,
      sentBy: req.user.staff_id || null,
    });
    if (log?.status === 'sent') sentCount += 1;
    else if (log?.status === 'failed') failedCount += 1;
    else skippedCount += 1;
  }

  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_BULK', 'whatsapp_message_logs', null, { group, total: capped.length, sentCount, failedCount, skippedCount });
  res.json({ group, target_count: capped.length, sent_count: sentCount, failed_count: failedCount, skipped_count: skippedCount });
});

app.post('/api/admin/whatsapp/retry/:id', requireAuth, requireRoles('master_admin', 'billing_staff', 'branch_manager'), async (req, res) => {
  const { data: existing } = await backendDb.from('whatsapp_message_logs').select('*').eq('id', req.params.id).maybeSingle();
  if (!existing) return res.status(404).json({ error: 'Message log not found.' });

  const updated = await retryWhatsAppLogRow(existing, req.user.staff_id || null);
  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_RETRY', 'whatsapp_message_logs', existing.id, { status: updated?.status });
  res.status(updated?.status === 'sent' ? 200 : 502).json(updated);
});

// Public short-lived signed PDF retrieval for Meta Cloud API document headers
app.get('/api/whatsapp/documents/:token', async (req, res) => {
  try {
    const claims = verifyPdfAccessToken(jwtSecret, req.params.token);
    if (!claims) return res.status(403).send('Invalid or expired document link.');
    const { data: shop } = await backendDb.from('business_settings').select('business_name, address, phone').eq('id', 1).maybeSingle();

    if (claims.type === 'bill' && claims.id) {
      const { data: bill } = await backendDb.from('bills').select('*, bill_items(*)').eq('id', claims.id).maybeSingle();
      if (!bill) return res.status(404).send('Bill not found.');
      const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', bill.farmer_id).maybeSingle();
      const buf = buildBillPdfBuffer(farmer || {}, bill, bill.bill_items || [], shop || {});
      res.setHeader('Content-Type', 'application/pdf');
      res.setHeader('Cache-Control', 'private, max-age=300');
      res.setHeader('X-Content-Type-Options', 'nosniff');
      res.setHeader('Content-Disposition', `inline; filename="SKAS_Bill_${String(bill.bill_number || 'invoice').replace(/[^a-zA-Z0-9_-]/g, '_')}.pdf"`);
      return res.send(buf);
    }

    if (claims.type === 'payment' && claims.id) {
      const { data: payment } = await backendDb.from('payments').select('*').eq('id', claims.id).maybeSingle();
      if (!payment) return res.status(404).send('Receipt not found.');
      const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', payment.farmer_id).maybeSingle();
      const buf = buildPaymentReceiptPdfBuffer(farmer || {}, payment, String(claims.alloc || 'Account Ledger (FIFO)'), Number(farmer?.outstanding_balance ?? payment.balance_after ?? 0), shop || {});
      res.setHeader('Content-Type', 'application/pdf');
      res.setHeader('Cache-Control', 'private, max-age=300');
      res.setHeader('X-Content-Type-Options', 'nosniff');
      res.setHeader('Content-Disposition', `inline; filename="SKAS_Receipt_${String(payment.receipt_number || 'receipt').replace(/[^a-zA-Z0-9_-]/g, '_')}.pdf"`);
      return res.send(buf);
    }

    if (claims.type === 'statement' && claims.farmer_id) {
      const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', claims.farmer_id).maybeSingle();
      if (!farmer) return res.status(404).send('Farmer not found.');
      const built = await buildFarmerStatementData({
        farmer,
        statementType: claims.st || 'monthly',
        fromDate: claims.from || null,
        toDate: claims.to || null,
        periodLabel: '',
      });
      const buf = buildStatementPdfBuffer({
        farmer,
        statementType: claims.st || 'monthly',
        periodLabel: built.periodLabel,
        fromDate: built.fromDate,
        toDate: built.toDate,
        rows: built.rows,
        summary: built.summary,
        shop: built.shop,
      });
      res.setHeader('Content-Type', 'application/pdf');
      res.setHeader('Cache-Control', 'private, max-age=300');
      res.setHeader('X-Content-Type-Options', 'nosniff');
      res.setHeader('Content-Disposition', `inline; filename="SKAS_Statement_${String(farmer.farmer_code || 'farmer').replace(/[^a-zA-Z0-9_-]/g, '_')}.pdf"`);
      return res.send(buf);
    }

    return res.status(400).send('Unsupported document type.');
  } catch (err) {
    console.error('[SKAS WA PDF Error]', err?.message || err);
    return res.status(500).send('Could not generate document.');
  }
});

// Official Meta WhatsApp Delivery Status Webhook (GET verify + POST HMAC-SHA256 verified)
app.get('/api/webhooks/whatsapp', (req, res) => {
  if (req.query['hub.mode'] === 'subscribe' && readEnv('WHATSAPP_VERIFY_TOKEN') && req.query['hub.verify_token'] === readEnv('WHATSAPP_VERIFY_TOKEN')) {
    return res.status(200).send(req.query['hub.challenge']);
  }
  return res.sendStatus(403);
});

app.post('/api/webhooks/whatsapp', async (req, res) => {
  if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
  const appSecret = String(readEnv('WHATSAPP_APP_SECRET') || '').trim();
  if (!appSecret && isProductionEnv()) {
    return res.status(503).json({ error: 'WhatsApp webhook secret is not configured.' });
  }
  const sigCheck = verifyMetaWebhookSignature(
    req.rawBody || Buffer.from(JSON.stringify(req.body || {}), 'utf8'),
    req.get('x-hub-signature-256') || '',
    appSecret,
  );
  if (sigCheck.checked && !sigCheck.valid) {
    return res.status(401).json({ error: 'Invalid webhook signature.' });
  }

  try {
    const entries = Array.isArray(req.body?.entry) ? req.body.entry : [];
    for (const entry of entries) {
      for (const change of entry?.changes || []) {
        const statuses = change?.value?.statuses || [];
        for (const s of statuses) {
          if (!s?.id || !s?.status) continue;
          const eventTs = s.timestamp ? new Date(Number(s.timestamp) * 1000).toISOString() : new Date().toISOString();
          const errObj = Array.isArray(s.errors) ? s.errors[0] : null;
          const eventHash = crypto.createHash('sha256').update(`${s.id}:${s.status}:${s.timestamp || ''}:${errObj?.code || ''}`).digest('hex');

          try {
            await backendDb.from('whatsapp_webhook_events').upsert({
              event_hash: eventHash,
              provider_message_id: String(s.id),
              recipient_wa_id: String(s.recipient_id || ''),
              event_status: String(s.status),
              error_code: errObj?.code ? String(errObj.code) : null,
              error_title: errObj?.title || errObj?.message || null,
              event_timestamp: eventTs,
              raw_payload: s,
            }, { onConflict: 'event_hash', ignoreDuplicates: true });
          } catch { /* non-fatal duplicate/schema guard */ }

          const allowedStatus = ['sent', 'delivered', 'read', 'failed'].includes(s.status) ? s.status : null;
          if (allowedStatus) {
            const update = {
              status: allowedStatus,
              provider_status_at: eventTs,
              updated_at: new Date().toISOString(),
            };
            if (allowedStatus === 'delivered') update.delivered_at = eventTs;
            if (allowedStatus === 'read') { update.read_at = eventTs; update.delivered_at = eventTs; }
            if (allowedStatus === 'failed') {
              update.error_code = errObj?.code ? String(errObj.code) : 'WEBHOOK_FAILED';
              update.error_message = errObj?.title || errObj?.message || 'Delivery failed per Meta webhook.';
            }
            try {
              await backendDb.from('whatsapp_message_logs').update(update).eq('provider_message_id', String(s.id));
            } catch { /* non-fatal status sync guard */ }
          }
        }
      }
    }
    return res.sendStatus(200);
  } catch (err) {
    console.error('[SKAS WA Webhook Error]', err?.message || err);
    return res.sendStatus(200);
  }
});

// ─── PHASE 3: Credit Management, Overdue, Collections, BI & Profit Reports ───
function computeCreditStatus(farmer) {
  if (farmer.credit_status === 'on_hold' || farmer.credit_status === 'disabled') return farmer.credit_status;
  const limit = Number(farmer.credit_limit || 0);
  const due = Number(farmer.outstanding_balance || 0);
  if (due > limit) return 'over_limit';
  if (limit > 0 && due === limit) return 'limit_reached';
  return 'approved';
}

function daysBetween(dateStr) {
  if (!dateStr) return 0;
  const due = new Date(`${String(dateStr).slice(0, 10)}T00:00:00Z`).getTime();
  const today = new Date();
  const todayUtc = Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate());
  return Math.max(0, Math.floor((todayUtc - due) / 86400000));
}

function overdueCategory(days) {
  if (days <= 0) return 'not_due';
  if (days <= 15) return 'days_1_15';
  if (days <= 30) return 'days_16_30';
  if (days <= 60) return 'days_31_60';
  if (days <= 90) return 'days_61_90';
  return 'above_90';
}

app.patch('/api/admin/farmers/:id/credit', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const { data: existing } = await backendDb.from('farmers').select('*').eq('id', req.params.id).single();
  if (!existing) return res.status(404).json({ error: 'Farmer not found' });

  const updates = {
    credit_limit: Math.max(0, Number(req.body?.credit_limit ?? existing.credit_limit)),
    credit_start_date: req.body?.credit_start_date || existing.credit_start_date || null,
    credit_due_period_days: Math.max(0, Number(req.body?.credit_due_period_days ?? existing.credit_due_period_days ?? 30)),
    credit_status: req.body?.credit_status || existing.credit_status,
    credit_admin_notes: String(req.body?.credit_admin_notes ?? existing.credit_admin_notes ?? ''),
    assigned_collector_id: req.body?.assigned_collector_id ?? existing.assigned_collector_id ?? null,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await backendDb.from('farmers').update(updates).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });

  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_CREDIT_LIMIT', 'farmer', req.params.id, {
    previous_limit: existing.credit_limit,
    new_limit: updates.credit_limit,
    previous_status: existing.credit_status,
    new_status: updates.credit_status,
    notes: updates.credit_admin_notes,
  });

  if (Number(existing.credit_limit) !== Number(updates.credit_limit) || existing.credit_status !== updates.credit_status) {
    void dispatchEventNotification({
      farmerId: data.id,
      farmerName: data.full_name || existing.full_name || 'Farmer',
      eventType: 'credit_limit_changed',
      details: {
        farmerId: data.id,
        newLimit: updates.credit_limit,
        creditStatus: updates.credit_status,
      },
      dedupKey: `credit_${data.id}_${updates.credit_limit}_${updates.credit_status}_${new Date().toISOString().slice(0, 16)}`,
    });
  }

  res.json(data);
});

app.get('/api/admin/credit-overrides', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data, error } = await backendDb
    .from('credit_override_requests')
    .select('*, farmers(full_name, farmer_code)')
    .order('created_at', { ascending: false });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: (data || []).map((r) => ({ ...r, farmer_name: r.farmers?.full_name || '', farmer_code: r.farmers?.farmer_code || '' })) });
});

app.post('/api/admin/credit-overrides', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', req.body?.farmer_id).single();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found' });
  const billAmt = Number(req.body?.requested_bill_amount || 0);
  const paid = Number(req.body?.amount_paid || 0);
  const projected = Number(farmer.outstanding_balance) + Math.max(0, billAmt - paid);
  const { data, error } = await backendDb.from('credit_override_requests').insert({
    farmer_id: farmer.id,
    requested_by: req.user.staff_id,
    requested_bill_amount: billAmt,
    amount_paid: paid,
    projected_outstanding: projected,
    credit_limit_snapshot: farmer.credit_limit,
    reason: String(req.body?.reason || ''),
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'REQUEST_CREDIT_OVERRIDE', 'credit_override_requests', data.id, data);
  res.status(201).json({ ...data, farmer_name: farmer.full_name, farmer_code: farmer.farmer_code });
});

app.patch('/api/admin/credit-overrides/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const status = req.body?.status === 'approved' ? 'approved' : 'rejected';
  const { data, error } = await backendDb.from('credit_override_requests').update({
    status, reviewed_by: req.user.staff_id, reviewed_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, `CREDIT_OVERRIDE_${status.toUpperCase()}`, 'credit_override_requests', req.params.id, { status });
  res.json(data);
});

app.get('/api/admin/overdue-bills', requireAuth, requireRoles('master_admin', 'billing_staff', 'collection_staff'), async (req, res) => {
  let query = backendDb
    .from('bills')
    .select('*, farmers(full_name, farmer_code, mobile_number, village, assigned_collector_id, credit_due_period_days)')
    .gt('balance_due', 0)
    .order('bill_date', { ascending: true });
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });

  const items = (data || [])
    .filter((b) => req.user.role !== 'collection_staff' || b.farmers?.assigned_collector_id === req.user.staff_id)
    .map((b) => {
      const dueDate = b.due_date || new Date(new Date(b.bill_date).getTime() + Number(b.farmers?.credit_due_period_days || 30) * 86400000).toISOString().slice(0, 10);
      const days = daysBetween(dueDate);
      return {
        bill_id: b.id,
        bill_number: b.bill_number,
        bill_date: b.bill_date,
        due_date: dueDate,
        days_overdue: days,
        category: overdueCategory(days),
        farmer_id: b.farmer_id,
        farmer_name: b.farmers?.full_name || '',
        farmer_code: b.farmers?.farmer_code || '',
        mobile_number: b.farmers?.mobile_number || '',
        village: b.farmers?.village || '',
        bill_amount: Number(b.total_amount),
        amount_paid: Number(b.amount_paid),
        outstanding_amount: Number(b.balance_due),
      };
    });
  res.json({ items });
});

app.post('/api/admin/payments', requireAuth, requireRoles('master_admin', 'billing_staff', 'collection_staff'), async (req, res) => {
  if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
  const farmerId = String(req.body?.farmer_id || '').trim();
  const amountPaid = Number(req.body?.amount_paid);
  if (!farmerId) return res.status(400).json({ error: 'Farmer ID is required.' });
  if (!Number.isFinite(amountPaid) || amountPaid <= 0) {
    return res.status(400).json({ error: 'Payment amount must be greater than zero.' });
  }
  if (req.user.role === 'collection_staff') {
    const { data: farmer } = await backendDb.from('farmers').select('assigned_collector_id').eq('id', farmerId).single();
    if (!farmer || farmer.assigned_collector_id !== req.user.staff_id) {
      return res.status(403).json({ error: 'Collection staff can only collect payments from assigned farmers.' });
    }
  }
  const allowedPaymentModes = new Set(['cash', 'upi', 'bank_transfer', 'cheque', 'other']);
  const paymentMode = allowedPaymentModes.has(String(req.body?.payment_mode || 'cash').trim().toLowerCase())
    ? String(req.body.payment_mode).trim().toLowerCase()
    : 'cash';
  const billIds = Array.isArray(req.body?.bill_ids)
    ? req.body.bill_ids.map((id) => String(id || '').trim()).filter(Boolean)
    : [];
  const normalizedAmount = Math.round(amountPaid * 100) / 100;
  const { data, error } = await backendDb.rpc('record_payment_atomic', {
    p_farmer_id: farmerId,
    p_staff_id: req.user.staff_id,
    p_bill_ids: billIds.length ? billIds : null,
    p_amount_paid: normalizedAmount,
    p_payment_mode: paymentMode,
    p_reference_note: String(req.body?.reference_note || '').trim().slice(0, 200),
    p_idempotency_key: String(req.body?.idempotency_key || '').trim().slice(0, 128),
  });
  if (error) return res.status(400).json({ error: error.message });

  // Trigger payment received & partial/balance alerts strictly AFTER validated payment RPC succeeds
  if (!data?.duplicate && farmerId) {
    const { data: fRow } = await backendDb.from('farmers').select('full_name, outstanding_balance, preferred_language').eq('id', farmerId).maybeSingle();
    const allocatedIds = billIds;
    const paidAmt = normalizedAmount;
    const newOutstanding = Number(data?.new_outstanding_balance ?? fRow?.outstanding_balance ?? 0);
    const prevBalance = Math.round((newOutstanding + paidAmt) * 100) / 100;
    const paymentKey = String(data?.payment_id || data?.receipt_number || req.body?.idempotency_key || crypto.randomBytes(4).toString('hex'));
    const commonPayDetails = {
      farmerId,
      paymentId: String(data?.payment_id || ''),
      paymentAmount: paidAmt,
      paymentMode,
      receiptNumber: String(data?.receipt_number || req.body?.reference_note || ''),
      referenceNote: String(req.body?.reference_note || ''),
      billAllocation: allocatedIds.length ? `${allocatedIds.length} bill(s)` : 'Account ledger (FIFO)',
      outstandingAmount: newOutstanding,
      previousBalance: prevBalance,
      date: data?.payment_date || new Date().toISOString(),
    };
    void (async () => {
      await dispatchEventNotification({
        farmerId: req.body.farmer_id,
        farmerName: fRow?.full_name || 'Farmer',
        eventType: 'payment_received',
        details: commonPayDetails,
        dedupKey: `payment_ok_${paymentKey}`,
        language: fRow?.preferred_language || 'en',
      });
      if (newOutstanding > 0.01 && paidAmt > 0) {
        await dispatchEventNotification({
          farmerId: req.body.farmer_id,
          farmerName: fRow?.full_name || 'Farmer',
          eventType: 'partial_payment',
          details: commonPayDetails,
          dedupKey: `payment_partial_${paymentKey}`,
          language: fRow?.preferred_language || 'en',
        });
      }
      if (Math.abs(prevBalance - newOutstanding) > 0.01) {
        await dispatchEventNotification({
          farmerId: req.body.farmer_id,
          farmerName: fRow?.full_name || 'Farmer',
          eventType: 'outstanding_balance_changed',
          details: commonPayDetails,
          dedupKey: `bal_pay_${paymentKey}`,
          language: fRow?.preferred_language || 'en',
        });
      }
      await syncFarmerBillReminderSchedules(req.body.farmer_id);
      if (data?.payment_id) {
        await sendWhatsAppPaymentReceiptById({
          paymentId: data.payment_id,
          allocationText: commonPayDetails.billAllocation,
          staffId: req.user.staff_id || null,
        });
      }
    })();
  }

  res.status(201).json(data);
});

app.get('/api/collector/dashboard', requireAuth, requireRoles('collection_staff', 'master_admin'), async (req, res) => {
  const collectorId = req.user.staff_id;
  const { data: staff } = await backendDb.from('staff_users').select('monthly_collection_target').eq('id', collectorId).maybeSingle();
  const { data: farmers } = await backendDb.from('farmers').select('*').eq('assigned_collector_id', collectorId);
  const { data: payments } = await backendDb.from('payments').select('*').eq('confirmed_by', collectorId).order('payment_date', { ascending: false }).limit(50);

  const todayPrefix = new Date().toISOString().slice(0, 10);
  const monthPrefix = todayPrefix.slice(0, 7);
  const todaysCollections = (payments || []).filter((p) => String(p.payment_date).startsWith(todayPrefix)).reduce((s, p) => s + Number(p.amount_paid), 0);
  const monthlyCollections = (payments || []).filter((p) => String(p.payment_date).startsWith(monthPrefix)).reduce((s, p) => s + Number(p.amount_paid), 0);

  res.json({
    assigned_farmers_count: (farmers || []).length,
    outstanding_accounts_count: (farmers || []).filter((f) => Number(f.outstanding_balance) > 0).length,
    collection_target: Number(staff?.monthly_collection_target || 0),
    todays_collections: todaysCollections,
    monthly_collections: monthlyCollections,
    assigned_farmers: farmers || [],
    recent_collections: payments || [],
  });
});

app.get('/api/admin/reports/business', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const from = req.query.from ? `${req.query.from}T00:00:00Z` : null;
  const to = req.query.to ? `${req.query.to}T23:59:59Z` : null;
  const [{ data: farmers }, { data: bills }, { data: payments }, { data: billItems }] = await Promise.all([
    backendDb.from('farmers').select('*'),
    backendDb.from('bills').select('*').order('bill_date', { ascending: true }),
    backendDb.from('payments').select('*').order('payment_date', { ascending: true }),
    backendDb.from('bill_items').select('*'),
  ]);
  const inRange = (d) => (!from || d >= from) && (!to || d <= to);
  const filteredBills = (bills || []).filter((b) => inRange(b.bill_date));
  const filteredPayments = (payments || []).filter((p) => inRange(p.payment_date));
  const todayStr = new Date().toISOString().slice(0, 10);
  const monthStr = todayStr.slice(0, 7);

  const todaysSales = (bills || []).filter((b) => String(b.bill_date).startsWith(todayStr)).reduce((s, b) => s + Number(b.total_amount), 0);
  const monthlySales = (bills || []).filter((b) => String(b.bill_date).startsWith(monthStr)).reduce((s, b) => s + Number(b.total_amount), 0);
  const totalSales = filteredBills.reduce((s, b) => s + Number(b.total_amount), 0);
  const totalCollections = filteredPayments.reduce((s, p) => s + Number(p.amount_paid), 0);
  const totalOutstanding = (farmers || []).reduce((s, f) => s + Number(f.outstanding_balance), 0);
  const overdueOutstanding = (bills || []).filter((b) => Number(b.balance_due) > 0 && daysBetween(b.due_date || b.bill_date) > 0).reduce((s, b) => s + Number(b.balance_due), 0);

  const salesByDay = {};
  for (const b of filteredBills) {
    const key = String(b.bill_date).slice(0, 10);
    salesByDay[key] = (salesByDay[key] || 0) + Number(b.total_amount);
  }
  const collectionsByDay = {};
  for (const p of filteredPayments) {
    const key = String(p.payment_date).slice(0, 10);
    collectionsByDay[key] = (collectionsByDay[key] || 0) + Number(p.amount_paid);
  }
  const productTotals = {};
  for (const it of (billItems || [])) {
    productTotals[it.product_name] = (productTotals[it.product_name] || 0) + Number(it.line_total);
  }
  const topProducts = Object.entries(productTotals).sort((a, b) => b[1] - a[1]).slice(0, 6).map(([name, revenue]) => ({ name, value: revenue }));
  const topOutstanding = [...(farmers || [])].sort((a, b) => Number(b.outstanding_balance) - Number(a.outstanding_balance)).slice(0, 6).map((f) => ({ name: f.full_name, value: Number(f.outstanding_balance) }));

  res.json({
    todays_sales: todaysSales,
    monthly_sales: monthlySales,
    total_purchases: totalSales,
    total_payments_received: totalCollections,
    total_outstanding: totalOutstanding,
    overdue_outstanding: overdueOutstanding,
    total_farmer_accounts: (farmers || []).length,
    active_credit_accounts: (farmers || []).filter((f) => Number(f.credit_limit) > 0 && f.credit_status !== 'disabled').length,
    sales_trend: Object.entries(salesByDay).slice(-14).map(([label, value]) => ({ label: label.slice(5), value })),
    collection_trend: Object.entries(collectionsByDay).slice(-14).map(([label, value]) => ({ label: label.slice(5), value })),
    top_products: topProducts,
    highest_outstanding_farmers: topOutstanding,
  });
});

app.get('/api/admin/reports/profit', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const [{ data: products }, { data: billItems }, { data: bills }, { data: payments }] = await Promise.all([
    backendDb.from('products').select('*'),
    backendDb.from('bill_items').select('*'),
    backendDb.from('bills').select('total_amount, balance_due'),
    backendDb.from('payments').select('amount_paid'),
  ]);
  const costMap = new Map((products || []).map((p) => [p.id, p.purchase_cost]));
  const salesRevenue = (bills || []).reduce((s, b) => s + Number(b.total_amount), 0);
  const outstandingReceivables = (bills || []).reduce((s, b) => s + Number(b.balance_due), 0);
  const paymentsReceived = (payments || []).reduce((s, p) => s + Number(p.amount_paid), 0);

  let totalCogs = 0;
  let revenueWithCost = 0;
  let missingCostCount = 0;
  const byProduct = {};

  for (const it of (billItems || [])) {
    const unitCost = it.product_id ? costMap.get(it.product_id) : null;
    const rev = Number(it.line_total);
    const qty = Number(it.quantity);
    if (unitCost === null || unitCost === undefined) {
      missingCostCount += 1;
      byProduct[it.product_name] = byProduct[it.product_name] || { product_name: it.product_name, quantity: 0, revenue: 0, cogs: null, gross_profit: null, has_cost: false };
      byProduct[it.product_name].quantity += qty;
      byProduct[it.product_name].revenue += rev;
    } else {
      const cogs = Number(unitCost) * qty;
      totalCogs += cogs;
      revenueWithCost += rev;
      byProduct[it.product_name] = byProduct[it.product_name] || { product_name: it.product_name, quantity: 0, revenue: 0, cogs: 0, gross_profit: 0, has_cost: true };
      byProduct[it.product_name].quantity += qty;
      byProduct[it.product_name].revenue += rev;
      byProduct[it.product_name].cogs += cogs;
      byProduct[it.product_name].gross_profit = byProduct[it.product_name].revenue - byProduct[it.product_name].cogs;
    }
  }

  const profitComplete = missingCostCount === 0 && (billItems || []).length > 0;
  const grossProfit = revenueWithCost - totalCogs;
  const margin = revenueWithCost > 0 ? (grossProfit / revenueWithCost) * 100 : 0;

  res.json({
    sales_revenue: salesRevenue,
    cost_of_goods_sold: missingCostCount > 0 && revenueWithCost === 0 ? null : totalCogs,
    gross_profit: missingCostCount > 0 && revenueWithCost === 0 ? null : grossProfit,
    gross_profit_margin: missingCostCount > 0 && revenueWithCost === 0 ? null : margin,
    outstanding_receivables: outstandingReceivables,
    payments_received: paymentsReceived,
    missing_cost_items_count: missingCostCount,
    is_profit_complete: profitComplete,
    product_breakdown: Object.values(byProduct),
  });
});

app.get('/api/admin/reports/credit', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const [{ data: farmers }, { data: bills }, { data: payments }] = await Promise.all([
    backendDb.from('farmers').select('*').order('outstanding_balance', { ascending: false }),
    backendDb.from('bills').select('farmer_id, bill_date, balance_due, due_date'),
    backendDb.from('payments').select('farmer_id, payment_date'),
  ]);

  const items = (farmers || []).map((f) => {
    const fBills = (bills || []).filter((b) => b.farmer_id === f.id);
    const fPays = (payments || []).filter((p) => p.farmer_id === f.id);
    const overdueAmt = fBills.filter((b) => Number(b.balance_due) > 0 && daysBetween(b.due_date || b.bill_date) > 0).reduce((s, b) => s + Number(b.balance_due), 0);
    const lastPay = fPays.map((p) => p.payment_date).sort().pop() || null;
    const lastBuy = fBills.map((b) => b.bill_date).sort().pop() || null;
    return {
      farmer_id: f.id,
      farmer_name: f.full_name,
      farmer_code: f.farmer_code,
      village: f.village,
      credit_limit: Number(f.credit_limit),
      outstanding_balance: Number(f.outstanding_balance),
      available_credit: Math.max(0, Number(f.credit_limit) - Number(f.outstanding_balance)),
      overdue_amount: overdueAmt,
      last_payment_date: lastPay,
      last_purchase_date: lastBuy,
      credit_status: computeCreditStatus(f),
    };
  });
  res.json({ items });
});

// ─── PHASE 4: Inventory, Batches, Expiry, Purchases & Supplier Accounts ──────
function daysUntil(dateStr) {
  if (!dateStr) return null;
  const target = new Date(`${String(dateStr).slice(0, 10)}T00:00:00Z`).getTime();
  const today = new Date();
  const todayUtc = Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate());
  return Math.floor((target - todayUtc) / 86400000);
}

function batchExpiryStatus(batch) {
  if (batch.is_recalled) return 'recalled';
  const days = daysUntil(batch.expiry_date);
  if (days === null) return 'no_expiry';
  if (days < 0) return 'expired';
  if (days <= 30) return 'expiring_30';
  if (days <= 60) return 'expiring_60';
  if (days <= 90) return 'expiring_90';
  return 'valid';
}

function productStockStatus(p) {
  const cur = Number(p.current_stock || 0);
  const min = Number(p.min_stock_alert_level || 0);
  if (cur <= 0) return 'out_of_stock';
  if (min > 0 && cur <= min * 0.5) return 'critical';
  if (min > 0 && cur <= min) return 'low_stock';
  return 'in_stock';
}

app.get('/api/inventory/dashboard', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  const todayStr = new Date().toISOString().slice(0, 10);
  const [{ data: products }, { data: batches }, { data: purchases }, { data: settings }] = await Promise.all([
    backendDb.from('products').select('*').eq('is_active', true),
    backendDb.from('product_batches').select('*'),
    backendDb.from('purchase_entries').select('total_amount, purchase_date, status'),
    backendDb.from('shop_inventory_settings').select('allow_negative_stock').eq('id', 1).maybeSingle(),
  ]);

  const prodList = products || [];
  const batchList = batches || [];
  const totalStockQty = prodList.reduce((s, p) => s + Number(p.current_stock || 0), 0);
  const totalPurchaseValue = prodList.reduce((s, p) => s + Math.max(0, Number(p.current_stock || 0)) * Number(p.purchase_cost || 0), 0);
  const todaysPurchases = (purchases || [])
    .filter((pe) => pe.status === 'confirmed' && String(pe.purchase_date).slice(0, 10) === todayStr)
    .reduce((s, pe) => s + Number(pe.total_amount || 0), 0);
  const lowStockCount = prodList.filter((p) => ['low_stock', 'critical'].includes(productStockStatus(p))).length;
  const outOfStockCount = prodList.filter((p) => productStockStatus(p) === 'out_of_stock').length;
  const nearExpiryCount = batchList.filter((b) => Number(b.available_quantity) > 0 && ['expiring_30', 'expiring_60', 'expiring_90'].includes(batchExpiryStatus(b))).length;
  const expiredCount = batchList.filter((b) => Number(b.available_quantity) > 0 && batchExpiryStatus(b) === 'expired').length;

  res.json({
    total_products: prodList.length,
    total_stock_quantity: totalStockQty,
    total_stock_purchase_value: totalPurchaseValue,
    todays_stock_purchases: todaysPurchases,
    low_stock_products: lowStockCount,
    out_of_stock_products: outOfStockCount,
    near_expiry_products: nearExpiryCount,
    expired_products: expiredCount,
    allow_negative_stock: Boolean(settings?.allow_negative_stock),
  });
});

app.patch('/api/inventory/settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const allowNeg = Boolean(req.body?.allow_negative_stock);
  const { data, error } = await backendDb.from('shop_inventory_settings')
    .update({ allow_negative_stock: allowNeg, updated_by: req.user.staff_id, updated_at: new Date().toISOString() })
    .eq('id', 1).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_INVENTORY_SETTINGS', 'shop_inventory_settings', null, { allow_negative_stock: allowNeg });
  res.json(data);
});

app.get('/api/inventory/products', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  const { data, error } = await backendDb
    .from('products')
    .select('*, suppliers:preferred_supplier_id(supplier_name)')
    .order('name', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });
  const q = String(req.query.q || '').trim().toLowerCase();
  const statusFilter = String(req.query.status || '').trim();
  const categoryFilter = String(req.query.category || '').trim().toLowerCase();
  const supplierFilter = String(req.query.supplier_id || '').trim();

  const items = (data || []).map((p) => ({
    ...p,
    preferred_supplier_name: p.suppliers?.supplier_name || '',
    stock_status: productStockStatus(p),
  })).filter((p) => {
    const matchQ = !q || [p.name, p.brand, p.sku, p.barcode, p.category].some((v) => String(v || '').toLowerCase().includes(q));
    const matchStatus = !statusFilter || p.stock_status === statusFilter;
    const matchCat = !categoryFilter || String(p.category || '').toLowerCase() === categoryFilter;
    const matchSup = !supplierFilter || p.preferred_supplier_id === supplierFilter;
    return matchQ && matchStatus && matchCat && matchSup;
  });
  res.json({ items });
});

app.patch('/api/inventory/products/:id', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const allowed = ['name', 'brand', 'category', 'pack_size', 'sku', 'barcode', 'hsn_code', 'selling_price', 'purchase_cost', 'gst_percent', 'tax_inclusive', 'is_gst_exempt', 'min_stock_alert_level', 'preferred_supplier_id', 'storage_location', 'is_active'];
  const updates = { updated_at: new Date().toISOString() };
  for (const k of allowed) {
    if (req.body?.[k] !== undefined) {
      updates[k] = req.body[k] === '' && ['sku', 'barcode', 'hsn_code', 'preferred_supplier_id'].includes(k) ? null : req.body[k];
    }
  }
  const { data, error } = await backendDb.from('products').update(updates).eq('id', req.params.id).select().single();
  if (error) {
    if (String(error.message || '').toLowerCase().includes('barcode')) {
      return res.status(409).json({ error: 'This barcode is already assigned to another product.' });
    }
    return res.status(400).json({ error: error.message });
  }
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_PRODUCT', 'product', req.params.id, updates);
  res.json({ ...data, stock_status: productStockStatus(data) });
});

app.get('/api/inventory/batches', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  let query = backendDb
    .from('product_batches')
    .select('*, products(name, brand, pack_size, category), suppliers(supplier_name)')
    .order('expiry_date', { ascending: true, nullsFirst: false });
  if (req.query.product_id) query = query.eq('product_id', req.query.product_id);
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  const expiryFilter = String(req.query.expiry_status || '');
  const items = (data || []).map((b) => ({
    ...b,
    product_name: b.products?.name || '',
    brand: b.products?.brand || '',
    supplier_name: b.suppliers?.supplier_name || '',
    days_to_expiry: daysUntil(b.expiry_date),
    expiry_status: batchExpiryStatus(b),
  })).filter((b) => !expiryFilter || b.expiry_status === expiryFilter);
  res.json({ items });
});

app.patch('/api/inventory/batches/:id/recall', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const recalled = Boolean(req.body?.is_recalled);
  const reason = String(req.body?.reason || '').trim();
  const { data, error } = await backendDb.from('product_batches').update({
    is_recalled: recalled, recall_reason: reason, updated_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await backendDb.from('stock_audit_logs').insert({
    product_id: data.product_id, batch_id: data.id, action: recalled ? 'BATCH_RECALLED' : 'BATCH_UNRECALLED',
    reason: reason || 'Recall status updated', actor_id: req.user.staff_id, actor_role: req.user.role,
  });
  res.json({ ...data, expiry_status: batchExpiryStatus(data) });
});

app.get('/api/inventory/movements', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  let query = backendDb
    .from('stock_movements')
    .select('*, products(name), staff_users:authorized_by(full_name)')
    .order('created_at', { ascending: false })
    .limit(200);
  if (req.query.product_id) query = query.eq('product_id', req.query.product_id);
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  res.json({
    items: (data || []).map((m) => ({
      ...m,
      product_name: m.products?.name || '',
      authorized_by_name: m.staff_users?.full_name || '',
    })),
  });
});

app.post('/api/inventory/adjust', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const allowNeg = req.user.role === 'master_admin' && Boolean(req.body?.allow_negative);
  const { data, error } = await backendDb.rpc('adjust_stock_atomic', {
    p_product_id: req.body?.product_id,
    p_batch_id: req.body?.batch_id || null,
    p_quantity_delta: Number(req.body?.quantity_delta || 0),
    p_reason: String(req.body?.reason || '').trim(),
    p_staff_id: req.user.staff_id,
    p_actor_role: req.user.role,
    p_allow_negative: allowNeg,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.post('/api/inventory/transfer', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await backendDb.rpc('transfer_stock_atomic', {
    p_product_id: req.body?.product_id,
    p_batch_id: req.body?.batch_id || null,
    p_quantity: Number(req.body?.quantity || 0),
    p_from_location: req.body?.from_location || null,
    p_to_location: String(req.body?.to_location || '').trim(),
    p_reason: String(req.body?.reason || '').trim(),
    p_staff_id: req.user.staff_id,
    p_actor_role: req.user.role,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.get('/api/inventory/low-stock', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  const [{ data: products }, { data: movements }, { data: purchases }] = await Promise.all([
    backendDb.from('products').select('*, suppliers:preferred_supplier_id(supplier_name)').eq('is_active', true),
    backendDb.from('stock_movements').select('product_id, quantity_delta, created_at').eq('movement_type', 'sale_out'),
    backendDb.from('purchase_entry_items').select('product_id, purchase_entries(purchase_date, status)'),
  ]);

  const items = (products || [])
    .map((p) => {
      const status = productStockStatus(p);
      const salesQty = (movements || []).filter((m) => m.product_id === p.id).reduce((s, m) => s + Math.abs(Number(m.quantity_delta)), 0);
      const avgMonthly = Number((salesQty / 3).toFixed(2));
      const lastPurchase = (purchases || [])
        .filter((pi) => pi.product_id === p.id && pi.purchase_entries?.status === 'confirmed')
        .map((pi) => pi.purchase_entries.purchase_date)
        .sort()
        .pop() || null;
      const target = Math.max(Number(p.min_stock_alert_level) * 2, avgMonthly);
      const suggested = Math.max(0, Math.ceil(target - Number(p.current_stock)));
      return {
        product_id: p.id,
        product_name: p.name,
        brand: p.brand,
        pack_size: p.pack_size,
        current_stock: Number(p.current_stock),
        min_stock_alert_level: Number(p.min_stock_alert_level),
        stock_status: status,
        avg_sales_quantity: avgMonthly,
        suggested_reorder_qty: suggested,
        last_purchase_date: lastPurchase,
        preferred_supplier_id: p.preferred_supplier_id,
        preferred_supplier_name: p.suppliers?.supplier_name || '',
      };
    })
    .filter((it) => ['out_of_stock', 'critical', 'low_stock'].includes(it.stock_status));
  res.json({ items });
});

// Suppliers & Supplier Accounts
app.get('/api/inventory/suppliers', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await backendDb.from('suppliers').select('*').order('supplier_name', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/inventory/suppliers', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const opening = Number(req.body?.opening_balance || 0);
  const { data, error } = await backendDb.from('suppliers').insert({
    supplier_name: String(req.body?.supplier_name || '').trim(),
    company_name: String(req.body?.company_name || '').trim(),
    mobile_number: String(req.body?.mobile_number || '').trim(),
    email: String(req.body?.email || '').trim(),
    address: String(req.body?.address || '').trim(),
    gstin: String(req.body?.gstin || '').trim(),
    contact_person: String(req.body?.contact_person || '').trim(),
    opening_balance: opening,
    outstanding_payable: opening,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  if (opening !== 0) {
    await backendDb.from('supplier_ledger').insert({
      supplier_id: data.id, entry_type: 'debit', reference_number: 'OPENING',
      description: 'Opening Payable Balance', debit_amount: Math.max(opening, 0),
      credit_amount: Math.max(-opening, 0), running_balance: opening, created_by: req.user.staff_id,
    });
  }
  res.status(201).json(data);
});

app.get('/api/inventory/suppliers/:id/ledger', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const [{ data: supplier }, { data: ledger }, { data: purchases }, { data: payments }] = await Promise.all([
    backendDb.from('suppliers').select('*').eq('id', req.params.id).single(),
    backendDb.from('supplier_ledger').select('*').eq('supplier_id', req.params.id).order('txn_date', { ascending: true }).order('created_at', { ascending: true }),
    backendDb.from('purchase_entries').select('*, purchase_entry_items(*)').eq('supplier_id', req.params.id).order('purchase_date', { ascending: false }),
    backendDb.from('supplier_payments').select('*').eq('supplier_id', req.params.id).order('payment_date', { ascending: false }),
  ]);
  if (!supplier) return res.status(404).json({ error: 'Supplier not found' });
  res.json({ supplier, ledger: ledger || [], purchases: purchases || [], payments: payments || [] });
});

app.post('/api/inventory/supplier-payments', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await backendDb.rpc('record_supplier_payment_atomic', {
    p_supplier_id: req.body?.supplier_id,
    p_purchase_entry_id: req.body?.purchase_entry_id || null,
    p_amount_paid: Number(req.body?.amount_paid || 0),
    p_payment_mode: req.body?.payment_mode || 'bank_transfer',
    p_reference_note: req.body?.reference_note || '',
    p_idempotency_key: req.body?.idempotency_key || '',
    p_staff_id: req.user.staff_id,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

// Supplier Purchase Entries (draft & confirmed)
app.get('/api/inventory/purchases', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await backendDb
    .from('purchase_entries')
    .select('*, suppliers(supplier_name, company_name), purchase_entry_items(*)')
    .order('created_at', { ascending: false })
    .limit(100);
  if (error) return res.status(500).json({ error: error.message });
  res.json({
    items: (data || []).map((pe) => ({
      ...pe,
      supplier_name: pe.suppliers?.supplier_name || '',
      items: pe.purchase_entry_items || [],
    })),
  });
});

app.post('/api/inventory/purchases', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const items = Array.isArray(req.body?.items) ? req.body.items : [];
  if (!req.body?.supplier_id || !req.body?.supplier_invoice_number || !items.length) {
    return res.status(400).json({ error: 'Supplier, invoice number, and at least one product line are required.' });
  }
  let subtotal = 0; let totalDiscount = 0; let totalGst = 0;
  const computedLines = items.map((it) => {
    const qty = Number(it.quantity || 0);
    const price = Number(it.purchase_price || 0);
    const disc = Number(it.discount_amount || 0);
    const gstPct = Number(it.gst_percent || 0);
    const base = qty * price;
    const taxable = Math.max(0, base - disc);
    const gstAmt = Number(((taxable * gstPct) / 100).toFixed(2));
    subtotal += base; totalDiscount += disc; totalGst += gstAmt;
    return {
      product_id: it.product_id,
      product_name: it.product_name,
      batch_number: String(it.batch_number || '').trim(),
      pack_size: String(it.pack_size || ''),
      quantity: qty,
      free_quantity: Number(it.free_quantity || 0),
      purchase_price: price,
      discount_amount: disc,
      gst_percent: gstPct,
      gst_amount: gstAmt,
      line_total: Number((taxable + gstAmt).toFixed(2)),
      manufacturing_date: it.manufacturing_date || null,
      expiry_date: it.expiry_date || null,
      storage_location: it.storage_location || 'Main Store',
    };
  });
  const totalAmount = Number((Math.max(0, subtotal - totalDiscount) + totalGst).toFixed(2));
  const amountPaid = Math.min(Number(req.body?.amount_paid || 0), totalAmount);
  const purchaseCode = `SKAS-PO-${Date.now().toString().slice(-6)}`;

  const { data: entry, error } = await backendDb.from('purchase_entries').insert({
    purchase_code: purchaseCode,
    supplier_id: req.body.supplier_id,
    supplier_invoice_number: String(req.body.supplier_invoice_number).trim(),
    purchase_date: req.body.purchase_date || new Date().toISOString().slice(0, 10),
    status: 'draft',
    payment_status: req.body.payment_status || (amountPaid >= totalAmount ? 'paid' : amountPaid > 0 ? 'partially_paid' : 'credit'),
    subtotal, total_discount: totalDiscount, total_gst: totalGst, total_amount: totalAmount, amount_paid: amountPaid,
    notes: String(req.body.notes || ''),
    idempotency_key: req.body.idempotency_key || null,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });

  await backendDb.from('purchase_entry_items').insert(computedLines.map((l) => ({ ...l, purchase_entry_id: entry.id })));

  if (req.body.confirm_now) {
    const { data: confirmed, error: cErr } = await backendDb.rpc('confirm_purchase_entry_atomic', {
      p_purchase_id: entry.id,
      p_staff_id: req.user.staff_id,
    });
    if (cErr) return res.status(400).json({ error: cErr.message });
    return res.status(201).json({ ...confirmed, items: computedLines });
  }
  res.status(201).json({ ...entry, items: computedLines });
});

app.post('/api/inventory/purchases/:id/confirm', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await backendDb.rpc('confirm_purchase_entry_atomic', {
    p_purchase_id: req.params.id,
    p_staff_id: req.user.staff_id,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

// Stock Reports (8 types with date, product & supplier filters)
app.get('/api/inventory/reports/:type', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const reportType = req.params.type;
  const from = req.query.from ? String(req.query.from) : null;
  const to = req.query.to ? String(req.query.to) : null;
  const productId = req.query.product_id ? String(req.query.product_id) : null;
  const supplierId = req.query.supplier_id ? String(req.query.supplier_id) : null;

  const inRange = (d) => {
    const day = String(d || '').slice(0, 10);
    return (!from || day >= from) && (!to || day <= to);
  };

  if (reportType === 'current_stock' || reportType === 'valuation') {
    const { data } = await backendDb.from('products').select('*, suppliers:preferred_supplier_id(supplier_name)').order('name');
    const rows = (data || [])
      .filter((p) => (!productId || p.id === productId) && (!supplierId || p.preferred_supplier_id === supplierId))
      .map((p) => ({
        title: p.name,
        subtitle: `${p.brand} • ${p.pack_size} • ${p.storage_location}`,
        metric1: `Qty: ${Number(p.current_stock)}`,
        metric2: `Cost: ₹${Number(p.purchase_cost || 0).toFixed(2)}`,
        value: Number(p.current_stock) * Number(reportType === 'valuation' ? (p.purchase_cost || 0) : p.selling_price),
        status: productStockStatus(p),
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'batch_wise' || reportType === 'expiry') {
    const { data } = await backendDb.from('product_batches').select('*, products(name, brand), suppliers(supplier_name)').order('expiry_date', { ascending: true });
    const rows = (data || [])
      .filter((b) => (!productId || b.product_id === productId) && (!supplierId || b.supplier_id === supplierId))
      .filter((b) => reportType !== 'expiry' || ['expired', 'expiring_30', 'expiring_60', 'expiring_90', 'recalled'].includes(batchExpiryStatus(b)))
      .map((b) => ({
        title: `${b.products?.name || ''} — Batch ${b.batch_number}`,
        subtitle: `Exp: ${b.expiry_date || 'N/A'} • ${b.suppliers?.supplier_name || ''} • ${b.storage_location}`,
        metric1: `Qty: ${Number(b.available_quantity)}`,
        metric2: `Days: ${daysUntil(b.expiry_date) ?? '—'}`,
        value: Number(b.available_quantity) * Number(b.purchase_price || 0),
        status: batchExpiryStatus(b),
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'low_stock') {
    const { data } = await backendDb.from('products').select('*, suppliers:preferred_supplier_id(supplier_name)');
    const rows = (data || [])
      .filter((p) => ['low_stock', 'critical', 'out_of_stock'].includes(productStockStatus(p)))
      .filter((p) => (!productId || p.id === productId) && (!supplierId || p.preferred_supplier_id === supplierId))
      .map((p) => ({
        title: p.name,
        subtitle: `${p.brand} • Pref: ${p.suppliers?.supplier_name || 'Unassigned'}`,
        metric1: `Cur: ${Number(p.current_stock)}`,
        metric2: `Min: ${Number(p.min_stock_alert_level)}`,
        value: Math.max(0, Number(p.min_stock_alert_level) * 2 - Number(p.current_stock)),
        status: productStockStatus(p),
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'purchases') {
    const { data } = await backendDb.from('purchase_entries').select('*, suppliers(supplier_name)').order('purchase_date', { ascending: false });
    const rows = (data || [])
      .filter((pe) => inRange(pe.purchase_date) && (!supplierId || pe.supplier_id === supplierId))
      .map((pe) => ({
        title: `${pe.purchase_code} • ${pe.suppliers?.supplier_name || ''}`,
        subtitle: `Inv: ${pe.supplier_invoice_number} • ${pe.purchase_date}`,
        metric1: pe.status,
        metric2: pe.payment_status,
        value: Number(pe.total_amount),
        status: pe.status,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'movements') {
    const { data } = await backendDb.from('stock_movements').select('*, products(name)').order('created_at', { ascending: false }).limit(200);
    const rows = (data || [])
      .filter((m) => inRange(m.created_at) && (!productId || m.product_id === productId))
      .map((m) => ({
        title: `${m.products?.name || ''} (${m.movement_type})`,
        subtitle: `${m.reference_number} • ${m.batch_number || '—'} • ${m.reason}`,
        metric1: `Delta: ${Number(m.quantity_delta) > 0 ? '+' : ''}${Number(m.quantity_delta)}`,
        metric2: `Bal: ${Number(m.balance_after)}`,
        value: Number(m.quantity_delta),
        status: m.movement_type,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + Math.abs(r.value), 0) });
  }

  if (reportType === 'product_sales') {
    const { data } = await backendDb.from('bill_items').select('*, bills(bill_date, is_cancelled)');
    const map = {};
    for (const bi of (data || [])) {
      if (bi.bills?.is_cancelled) continue;
      if (!inRange(bi.bills?.bill_date)) continue;
      if (productId && bi.product_id !== productId) continue;
      map[bi.product_name] = map[bi.product_name] || { qty: 0, revenue: 0 };
      map[bi.product_name].qty += Number(bi.quantity);
      map[bi.product_name].revenue += Number(bi.line_total);
    }
    const rows = Object.entries(map).sort((a, b) => b[1].revenue - a[1].revenue).map(([name, st]) => ({
      title: name,
      subtitle: 'Confirmed Farmer Sales',
      metric1: `Qty: ${st.qty}`,
      metric2: '',
      value: st.revenue,
      status: 'sold',
    }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  res.status(400).json({ error: `Unknown report type: ${reportType}` });
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 5: POS BILLING, GST SETTINGS, BARCODE, CASH BOOK & SHOP CLOSING
// ═══════════════════════════════════════════════════════════════════════════

app.get('/api/pos/settings', requireAuth, requireRoles('master_admin', 'billing_staff', 'stock_manager'), async (_req, res) => {
  const { data, error } = await backendDb.from('business_settings').select('*').eq('id', 1).maybeSingle();
  if (error) return res.status(500).json({ error: error.message });
  res.json(data || {
    business_name: 'SRI KUMARAN AGRO SERVICE',
    address: '', phone: '', email: '', gstin: null, state_code: '',
    gst_enabled: false, invoice_terms: '', custom_payment_modes: [],
  });
});

app.put('/api/pos/settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const payload = {
    id: 1,
    business_name: String(req.body?.business_name || 'SRI KUMARAN AGRO SERVICE').trim() || 'SRI KUMARAN AGRO SERVICE',
    address: String(req.body?.address || '').trim(),
    phone: String(req.body?.phone || '').trim(),
    email: String(req.body?.email || '').trim(),
    gstin: req.body?.gstin ? String(req.body.gstin).trim().toUpperCase() : null,
    state_code: String(req.body?.state_code || '').trim(),
    gst_enabled: Boolean(req.body?.gst_enabled),
    invoice_terms: String(req.body?.invoice_terms || '').trim(),
    custom_payment_modes: Array.isArray(req.body?.custom_payment_modes)
      ? req.body.custom_payment_modes.map((m) => String(m).trim()).filter(Boolean)
      : [],
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await backendDb.from('business_settings').upsert(payload).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_BUSINESS_GST_SETTINGS', 'business_settings', null, payload);
  res.json(data);
});

app.get('/api/pos/barcode/:code', requireAuth, requireRoles('master_admin', 'billing_staff', 'stock_manager'), async (req, res) => {
  const code = String(req.params.code || '').trim();
  if (!code) return res.status(400).json({ error: 'Barcode is required.' });
  const { data: product, error } = await backendDb
    .from('products')
    .select('*')
    .eq('barcode', code)
    .maybeSingle();
  if (error) return res.status(500).json({ error: error.message });
  if (!product) return res.status(404).json({ error: `No product found for barcode ${code}` });

  const { data: batches } = await backendDb
    .from('product_batches')
    .select('*')
    .eq('product_id', product.id)
    .order('expiry_date', { ascending: true, nullsFirst: false });

  const enrichedBatches = (batches || []).map((b) => ({
    ...b,
    days_to_expiry: daysUntil(b.expiry_date),
    expiry_status: batchExpiryStatus(b),
  }));
  const sellableBatches = enrichedBatches.filter(
    (b) => Number(b.available_quantity) > 0 && !b.is_recalled && b.expiry_status !== 'expired',
  );
  const warnings = [];
  if (!product.is_active) warnings.push('Product is inactive');
  if (Number(product.current_stock) <= 0) warnings.push('Out of stock');
  if (enrichedBatches.length > 0 && sellableBatches.length === 0) {
    warnings.push('No non-expired, non-recalled batches available');
  }
  res.json({
    product: { ...product, stock_status: productStockStatus(product) },
    sellable_batches: sellableBatches,
    warnings,
  });
});

app.post('/api/pos/bills', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', req.body?.farmer_id).maybeSingle();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });

  const { data: biz } = await backendDb.from('business_settings').select('*').eq('id', 1).maybeSingle();
  const gstEnabled = Boolean(biz?.gst_enabled);
  const items = Array.isArray(req.body?.items) ? req.body.items : [];
  if (!items.length) return res.status(400).json({ error: 'Add at least one product to the bill.' });

  const billTotal = items.reduce((sum, it) => {
    const qty = Number(it.quantity || 0);
    const rate = Number(it.unit_price || 0);
    const disc = Number(it.discount_amount || 0);
    const net = Math.max(0, qty * rate - disc);
    const gstPct = !gstEnabled || it.is_exempt ? 0 : Number(it.gst_percent || 0);
    if (it.is_tax_inclusive && gstPct > 0) return sum + net;
    return sum + net + (net * gstPct) / 100;
  }, 0);

  const amountPaid = Math.max(0, Number(req.body?.amount_paid || 0));
  const projectedDue = Number(farmer.outstanding_balance) + Math.max(0, billTotal - amountPaid);

  const creditBlocked =
    farmer.credit_status === 'disabled' ||
    farmer.credit_status === 'on_hold' ||
    projectedDue > Number(farmer.credit_limit || 0);

  if (creditBlocked && req.user.role !== 'master_admin') {
    const overrideId = req.body?.credit_override_id;
    let approved = false;
    if (overrideId) {
      const { data: ov } = await backendDb
        .from('credit_override_requests')
        .select('id, status, farmer_id')
        .eq('id', overrideId)
        .eq('farmer_id', farmer.id)
        .eq('status', 'approved')
        .maybeSingle();
      approved = Boolean(ov);
    }
    if (!approved) {
      return res.status(409).json({
        error: 'Farmer Credit Limit Exceeded. Collect more payment or request Admin approval.',
        code: 'CREDIT_LIMIT_EXCEEDED',
        projected_outstanding: projectedDue,
        credit_limit: Number(farmer.credit_limit || 0),
      });
    }
  }

  const allowNegative = req.user.role === 'master_admin' && Boolean(req.body?.allow_negative_stock);
  const { data, error } = await backendDb.rpc('create_pos_bill_atomic', {
    p_farmer_id: req.body.farmer_id,
    p_staff_id: req.user.staff_id,
    p_items: items,
    p_amount_paid: amountPaid,
    p_payment_mode: String(req.body?.payment_mode || 'cash').toLowerCase(),
    p_notes: String(req.body?.notes || ''),
    p_is_inter_state: Boolean(req.body?.is_inter_state),
    p_idempotency_key: req.body?.idempotency_key || null,
    p_allow_negative: allowNegative,
  });
  if (error) return res.status(400).json({ error: error.message });

  // Phase 6: Award eligible loyalty points atomically (non-blocking if disabled)
  let loyaltyAward = null;
  if (data?.bill_id && !data?.duplicate) {
    try {
      const { data: lData } = await backendDb.rpc('award_bill_loyalty_points_atomic', {
        p_bill_id: data.bill_id,
        p_staff_id: req.user.staff_id,
      });
      loyaltyAward = lData || null;
    } catch (_e) { /* keep billing resilient */ }
  }

  // Fetch full bill with items for PDF/print/receipt display
  const { data: fullBill } = await backendDb
    .from('bills')
    .select('*, bill_items(*)')
    .eq('id', data.bill_id)
    .maybeSingle();

  // Phase 9: Auto-issue opaque bill verification QR token (non-blocking)
  let billVerifyCode = null;
  if (data?.bill_id) {
    try {
      const code = `SKB-${crypto.randomBytes(6).toString('hex').toUpperCase()}`;
      const hash = crypto.createHash('sha256').update(code).digest('hex');
      const { data: existingTk } = await backendDb.from('bill_verification_tokens').select('verification_code').eq('bill_id', data.bill_id).maybeSingle();
      if (existingTk?.verification_code) {
        billVerifyCode = existingTk.verification_code;
      } else {
        await backendDb.from('bill_verification_tokens').insert({ bill_id: data.bill_id, verification_code: code, token_hash: hash });
        billVerifyCode = code;
      }
    } catch (_e) { /* keep billing resilient */ }
  }

  if (data?.bill_id && !data?.duplicate) {
    const prevBal = Number(farmer.outstanding_balance || 0);
    const dueNow = Number(fullBill?.balance_due ?? Math.max(0, Number(fullBill?.total_amount ?? billTotal) - amountPaid));
    void dispatchBillCreatedNotifications({
      farmerId: farmer.id,
      farmerName: farmer.full_name,
      billId: data.bill_id,
      billNumber: fullBill?.bill_number || data.bill_number || '',
      billTotal: Number(fullBill?.total_amount ?? data.total_amount ?? billTotal),
      paidAmount: Number(fullBill?.amount_paid ?? amountPaid),
      balanceDue: dueNow,
      previousBalance: prevBal,
      newOutstanding: prevBal + dueNow,
      items: fullBill?.bill_items?.length ? fullBill.bill_items : items,
      billDate: fullBill?.bill_date || new Date().toISOString(),
    });
    void syncBillReminderSchedules(data.bill_id);
    void autoSendWhatsAppBill(data.bill_id, req.user.staff_id || null);
  }

  res.status(201).json({ ...data, loyalty_award: loyaltyAward, verification_code: billVerifyCode, bill: fullBill || null });
});

app.post('/api/pos/credit-notes', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const billId = req.body?.bill_id;
  const amount = Number(req.body?.amount || 0);
  const reason = String(req.body?.reason || '').trim();
  if (!billId || amount <= 0 || reason.length < 3) {
    return res.status(400).json({ error: 'Valid bill ID, positive amount, and reason are required.' });
  }
  const { data: bill } = await backendDb.from('bills').select('*').eq('id', billId).maybeSingle();
  if (!bill) return res.status(404).json({ error: 'Bill not found.' });
  if (amount > Number(bill.total_amount)) {
    return res.status(400).json({ error: 'Credit note amount cannot exceed the invoice total.' });
  }
  const cnNo = `CN-${Date.now().toString().slice(-6)}`;
  const { data, error } = await backendDb.from('credit_notes').insert({
    credit_note_number: cnNo,
    bill_id: bill.id,
    farmer_id: bill.farmer_id,
    amount,
    reason,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'CREATE_CREDIT_NOTE', 'credit_note', data.id, { cnNo, billId, amount, reason });

  const { data: fRow } = await backendDb.from('farmers').select('full_name').eq('id', bill.farmer_id).maybeSingle();
  void dispatchEventNotification({
    farmerId: bill.farmer_id,
    farmerName: fRow?.full_name || 'Farmer',
    eventType: 'bill_corrected',
    details: {
      billId: bill.id,
      billNumber: bill.bill_number || '',
      adjustmentAmount: amount,
      reason: `Credit note ${cnNo} issued for ₹${amount.toFixed(2)}. Reason: ${reason}`,
    },
    dedupKey: `credit_note_${data.id}`,
  });

  res.status(201).json(data);
});

async function computeDailyAccountingSummary(dateStr) {
  const target = /^\d{4}-\d{2}-\d{2}$/.test(String(dateStr || ''))
    ? String(dateStr)
    : new Date().toISOString().slice(0, 10);

  const [{ data: entries }, { data: bills }, { data: payments }, { data: closing }] = await Promise.all([
    backendDb.from('cash_book_entries').select('*, staff_users:created_by(full_name)').eq('entry_date', target).order('created_at', { ascending: true }),
    backendDb.from('bills').select('*').gte('bill_date', `${target}T00:00:00Z`).lte('bill_date', `${target}T23:59:59Z`),
    backendDb.from('payments').select('*').gte('payment_date', `${target}T00:00:00Z`).lte('payment_date', `${target}T23:59:59Z`).eq('status', 'confirmed'),
    backendDb.from('daily_shop_closings').select('*, closed_staff:closed_by(full_name)').eq('closing_date', target).maybeSingle(),
  ]);

  const cbList = (entries || []).map((e) => ({ ...e, created_by_name: e.staff_users?.full_name || '' }));
  const activeBills = (bills || []).filter((b) => !b.is_cancelled);
  const payList = payments || [];

  const openingCash = cbList.filter((e) => e.direction === 'in' && e.category === 'opening').reduce((s, e) => s + Number(e.amount), 0);
  const cashIn = cbList.filter((e) => e.direction === 'in' && e.category !== 'opening').reduce((s, e) => s + Number(e.amount), 0);
  const cashOut = cbList.filter((e) => e.direction === 'out').reduce((s, e) => s + Number(e.amount), 0);
  const supplierPayments = cbList.filter((e) => e.direction === 'out' && e.category === 'supplier_payment').reduce((s, e) => s + Number(e.amount), 0);
  const totalExpenses = cbList.filter((e) => e.direction === 'out' && e.category !== 'supplier_payment').reduce((s, e) => s + Number(e.amount), 0);
  const expectedClosing = Number((openingCash + cashIn - cashOut).toFixed(2));

  const totalSales = activeBills.reduce((s, b) => s + Number(b.total_amount), 0);
  const cashSales = activeBills.filter((b) => String(b.payment_mode || '').toLowerCase() === 'cash').reduce((s, b) => s + Number(b.amount_paid), 0);
  const creditSales = activeBills.reduce((s, b) => s + Number(b.balance_due), 0);
  const totalCollections = payList.reduce((s, p) => s + Number(p.amount_paid), 0);
  const upiCollections = payList.filter((p) => String(p.payment_mode || '').toLowerCase() === 'upi').reduce((s, p) => s + Number(p.amount_paid), 0);
  const bankCollections = payList.filter((p) => ['bank_transfer', 'bank', 'neft', 'rtgs'].includes(String(p.payment_mode || '').toLowerCase())).reduce((s, p) => s + Number(p.amount_paid), 0);

  return {
    date: target,
    opening_cash: openingCash,
    cash_in: cashIn,
    cash_out: cashOut,
    expected_closing_cash: expectedClosing,
    supplier_payments: supplierPayments,
    total_expenses: totalExpenses,
    cash_sales: cashSales,
    upi_collections: upiCollections,
    bank_collections: bankCollections,
    credit_sales: creditSales,
    total_sales: totalSales,
    total_collections: totalCollections,
    entries: cbList,
    closing: closing ? { ...closing, closed_by_name: closing.closed_staff?.full_name || '' } : null,
  };
}

app.get('/api/accounting/cash-book', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  try {
    const summary = await computeDailyAccountingSummary(req.query.date);
    res.json(summary);
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

app.post('/api/accounting/cash-book', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data, error } = await backendDb.rpc('record_cash_book_entry_atomic', {
    p_entry_date: req.body?.entry_date || new Date().toISOString().slice(0, 10),
    p_direction: req.body?.direction || 'in',
    p_category: req.body?.category || 'other_receipt',
    p_amount: Number(req.body?.amount || 0),
    p_description: String(req.body?.description || '').trim(),
    p_staff_id: req.user.staff_id,
    p_idempotency_key: req.body?.idempotency_key || null,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.get('/api/accounting/closing', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  try {
    const summary = await computeDailyAccountingSummary(req.query.date);
    res.json(summary);
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

app.post('/api/accounting/closing', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const dateStr = req.body?.closing_date || new Date().toISOString().slice(0, 10);
  const { data, error } = await backendDb.rpc('close_day_atomic', {
    p_closing_date: dateStr,
    p_actual_physical_cash: Number(req.body?.actual_physical_cash || 0),
    p_difference_reason: String(req.body?.difference_reason || '').trim(),
    p_staff_id: req.user.staff_id,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.post('/api/accounting/closing/:date/reopen', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const reason = String(req.body?.reason || '').trim();
  if (reason.length < 3) return res.status(400).json({ error: 'A reopen reason is required.' });
  const { data, error } = await backendDb
    .from('daily_shop_closings')
    .update({
      is_closed: false,
      reopen_reason: reason,
      reopened_by: req.user.staff_id,
      reopened_at: new Date().toISOString(),
      updated_at: new Date().toISOString(),
    })
    .eq('closing_date', req.params.date)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'REOPEN_DAY', 'daily_shop_closing', data.id, { date: req.params.date, reason });
  res.json(data);
});

app.get('/api/accounting/reports/:type', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const reportType = String(req.params.type || '');
  const from = String(req.query.from || '');
  const to = String(req.query.to || '');
  const q = String(req.query.q || '').trim().toLowerCase();
  const inRange = (d) => {
    const s = String(d || '').slice(0, 10);
    if (from && s < from) return false;
    if (to && s > to) return false;
    return true;
  };
  const matchQ = (...vals) => !q || vals.some((v) => String(v || '').toLowerCase().includes(q));

  if (reportType === 'daily_sales') {
    const { data } = await backendDb.from('bills').select('*, farmers(full_name, farmer_code)').order('bill_date', { ascending: false });
    const rows = (data || []).filter((b) => !b.is_cancelled && inRange(b.bill_date) && matchQ(b.bill_number, b.farmers?.full_name, b.payment_mode))
      .map((b) => ({
        title: `${b.bill_number} — ${b.farmers?.full_name || ''}`,
        subtitle: `${String(b.bill_date).slice(0, 10)} • Mode: ${String(b.payment_mode || '').toUpperCase()}`,
        metric1: `Paid: ₹${Number(b.amount_paid).toFixed(2)}`,
        metric2: `Due: ₹${Number(b.balance_due).toFixed(2)}`,
        value: Number(b.total_amount),
        status: b.status,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'gst_sales') {
    const { data } = await backendDb.from('bills').select('*, farmers(full_name, gstin)').order('bill_date', { ascending: false });
    const rows = (data || []).filter((b) => !b.is_cancelled && inRange(b.bill_date) && matchQ(b.bill_number, b.farmers?.full_name, b.customer_gstin_snapshot))
      .map((b) => ({
        title: `${b.bill_number} — ${b.farmers?.full_name || ''}`,
        subtitle: `${String(b.bill_date).slice(0, 10)} • GSTIN: ${b.customer_gstin_snapshot || 'Unregistered'} • ${b.is_inter_state ? 'Inter-State' : 'Intra-State'}`,
        metric1: `Taxable: ₹${Number(b.taxable_value || 0).toFixed(2)}`,
        metric2: `GST: ₹${Number(b.total_gst || 0).toFixed(2)} (C:${Number(b.cgst_amount || 0).toFixed(2)} S:${Number(b.sgst_amount || 0).toFixed(2)} I:${Number(b.igst_amount || 0).toFixed(2)})`,
        value: Number(b.total_amount),
        status: Number(b.total_gst || 0) > 0 ? 'gst' : 'exempt',
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'credit_sales') {
    const { data } = await backendDb.from('bills').select('*, farmers(full_name, farmer_code)').gt('balance_due', 0).order('bill_date', { ascending: false });
    const rows = (data || []).filter((b) => !b.is_cancelled && inRange(b.bill_date) && matchQ(b.bill_number, b.farmers?.full_name))
      .map((b) => ({
        title: `${b.bill_number} — ${b.farmers?.full_name || ''}`,
        subtitle: `${String(b.bill_date).slice(0, 10)} • ${b.farmers?.farmer_code || ''}`,
        metric1: `Bill: ₹${Number(b.total_amount).toFixed(2)}`,
        metric2: `Paid: ₹${Number(b.amount_paid).toFixed(2)}`,
        value: Number(b.balance_due),
        status: b.status,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'cash_collection' || reportType === 'upi_collection') {
    const modeTarget = reportType === 'cash_collection' ? 'cash' : 'upi';
    const { data } = await backendDb.from('payments').select('*, farmers(full_name)').eq('status', 'confirmed').order('payment_date', { ascending: false });
    const rows = (data || []).filter((p) => String(p.payment_mode || '').toLowerCase() === modeTarget && inRange(p.payment_date) && matchQ(p.receipt_number, p.farmers?.full_name))
      .map((p) => ({
        title: `${p.receipt_number} — ${p.farmers?.full_name || ''}`,
        subtitle: `${String(p.payment_date).slice(0, 10)} • ${p.reference_note || ''}`,
        metric1: modeTarget.toUpperCase(),
        metric2: `Bal After: ₹${Number(p.balance_after).toFixed(2)}`,
        value: Number(p.amount_paid),
        status: 'confirmed',
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'payment_modes') {
    const { data } = await backendDb.from('payments').select('*').eq('status', 'confirmed');
    const grouped = {};
    for (const p of (data || [])) {
      if (!inRange(p.payment_date)) continue;
      const mode = String(p.payment_mode || 'other').toUpperCase();
      grouped[mode] = grouped[mode] || { count: 0, total: 0 };
      grouped[mode].count += 1;
      grouped[mode].total += Number(p.amount_paid);
    }
    const rows = Object.entries(grouped).map(([mode, st]) => ({
      title: mode,
      subtitle: `${st.count} confirmed receipt(s)`,
      metric1: `Txns: ${st.count}`,
      metric2: '',
      value: st.total,
      status: 'confirmed',
    }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'cash_book') {
    const { data } = await backendDb.from('cash_book_entries').select('*, staff_users:created_by(full_name)').order('entry_date', { ascending: false }).order('created_at', { ascending: false });
    const rows = (data || []).filter((e) => inRange(e.entry_date) && matchQ(e.txn_number, e.description, e.category))
      .map((e) => ({
        title: `${e.txn_number} — ${e.description}`,
        subtitle: `${e.entry_date} • ${e.category} • ${e.staff_users?.full_name || ''}`,
        metric1: e.direction === 'in' ? 'CASH IN' : 'CASH OUT',
        metric2: '',
        value: e.direction === 'in' ? Number(e.amount) : -Number(e.amount),
        status: e.direction,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'shop_closing') {
    const { data } = await backendDb.from('daily_shop_closings').select('*, staff_users:closed_by(full_name)').order('closing_date', { ascending: false });
    const rows = (data || []).filter((c) => inRange(c.closing_date))
      .map((c) => ({
        title: `Closing ${c.closing_date} (${c.is_closed ? 'Closed' : 'Reopened'})`,
        subtitle: `By: ${c.staff_users?.full_name || ''} • Diff Reason: ${c.difference_reason || 'None'}`,
        metric1: `Exp: ₹${Number(c.expected_closing_cash).toFixed(2)} / Act: ₹${Number(c.actual_physical_cash).toFixed(2)}`,
        metric2: `Diff: ₹${Number(c.cash_difference).toFixed(2)}`,
        value: Number(c.total_sales),
        status: c.is_closed ? 'closed' : 'open',
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'product_sales') {
    const { data } = await backendDb.from('bill_items').select('*, bills(bill_date, is_cancelled)');
    const map = {};
    for (const bi of (data || [])) {
      if (bi.bills?.is_cancelled || !inRange(bi.bills?.bill_date)) continue;
      if (!matchQ(bi.product_name, bi.brand, bi.hsn_code)) continue;
      map[bi.product_name] = map[bi.product_name] || { qty: 0, rev: 0, gst: 0 };
      map[bi.product_name].qty += Number(bi.quantity);
      map[bi.product_name].rev += Number(bi.line_total);
      map[bi.product_name].gst += Number(bi.gst_amount || 0);
    }
    const rows = Object.entries(map).sort((a, b) => b[1].rev - a[1].rev).map(([name, st]) => ({
      title: name,
      subtitle: `GST: ₹${st.gst.toFixed(2)}`,
      metric1: `Qty: ${st.qty}`,
      metric2: '',
      value: st.rev,
      status: 'sold',
    }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'staff_billing') {
    const { data } = await backendDb.from('bills').select('*, staff_users:created_by(full_name)');
    const map = {};
    for (const b of (data || [])) {
      if (b.is_cancelled || !inRange(b.bill_date)) continue;
      const staffName = b.created_by_name_snapshot || b.staff_users?.full_name || 'Staff';
      if (!matchQ(staffName)) continue;
      map[staffName] = map[staffName] || { count: 0, sales: 0, collected: 0 };
      map[staffName].count += 1;
      map[staffName].sales += Number(b.total_amount);
      map[staffName].collected += Number(b.amount_paid);
    }
    const rows = Object.entries(map).sort((a, b) => b[1].sales - a[1].sales).map(([name, st]) => ({
      title: name,
      subtitle: `${st.count} invoice(s) generated`,
      metric1: `Collected: ₹${st.collected.toFixed(2)}`,
      metric2: '',
      value: st.sales,
      status: 'active',
    }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  res.status(400).json({ error: `Unknown accounting report type: ${reportType}` });
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 6: SRI KUMARAN FARMER REWARDS (LOYALTY, REFERRALS, OFFERS & CRM)
// ═══════════════════════════════════════════════════════════════════════════

app.get('/api/farmer/rewards', requireAuth, requireRoles('farmer'), async (req, res) => {
  const farmerId = req.user.farmer_id;
  const today = new Date().toISOString().slice(0, 10);
  const [
    { data: farmer },
    { data: settings },
    { data: ledger },
    { data: catalog },
    { data: redemptions },
    { data: referrals },
    { data: offers },
  ] = await Promise.all([
    backendDb.from('farmers').select('*').eq('id', farmerId).single(),
    backendDb.from('loyalty_settings').select('*').eq('id', 1).maybeSingle(),
    backendDb.from('loyalty_ledger').select('*').eq('farmer_id', farmerId).order('created_at', { ascending: false }).limit(100),
    backendDb.from('reward_catalog').select('*').eq('is_active', true).order('points_required', { ascending: true }),
    backendDb.from('reward_redemptions').select('*').eq('farmer_id', farmerId).order('created_at', { ascending: false }),
    backendDb.from('farmer_referrals').select('*').eq('referrer_farmer_id', farmerId).order('created_at', { ascending: false }),
    backendDb.from('farmer_offers').select('*').eq('is_active', true).lte('valid_from', today).order('created_at', { ascending: false }),
  ]);

  const activeOffers = (offers || []).filter((o) => {
    if (o.valid_to && o.valid_to < today) return false;
    if (Number(o.usage_limit) > 0 && Number(o.used_count) >= Number(o.usage_limit)) return false;
    if (Array.isArray(o.eligible_tiers) && o.eligible_tiers.length > 0 && !o.eligible_tiers.includes(farmer?.membership_level || 'silver')) {
      return false;
    }
    return true;
  });

  res.json({
    enabled: Boolean(settings?.enabled),
    program_name: settings?.program_name || 'Sri Kumaran Farmer Rewards',
    referral_code: farmer?.referral_code || '',
    membership_level: farmer?.membership_level || 'silver',
    loyalty_status: farmer?.loyalty_status || 'active',
    points_balance: Number(farmer?.points_balance || 0),
    total_points_earned: Number(farmer?.total_points_earned || 0),
    total_points_redeemed: Number(farmer?.total_points_redeemed || 0),
    min_redeem_points: Number(settings?.min_redeem_points || 100),
    earn_spend_unit: Number(settings?.earn_spend_unit || 1000),
    earn_points_per_unit: Number(settings?.earn_points_per_unit || 10),
    referral_enabled: Boolean(settings?.referral_enabled),
    referral_reward_points: Number(settings?.referral_reward_points || 0),
    history: ledger || [],
    available_rewards: catalog || [],
    redemptions: redemptions || [],
    referrals: referrals || [],
    offers: activeOffers,
  });
});

app.post('/api/farmer/rewards/redeem', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data: farmerRow } = await backendDb
    .from('farmers')
    .select('id, approval_status, is_approved')
    .eq('id', req.user.farmer_id)
    .maybeSingle();
  if (!isFarmerAdminApproved(farmerRow)) {
    return res.status(403).json({
      error: 'Admin verification is required before redeeming rewards.',
      code: 'ADMIN_APPROVAL_REQUIRED',
    });
  }
  const { data, error } = await backendDb.rpc('redeem_reward_points_atomic', {
    p_farmer_id: req.user.farmer_id,
    p_reward_id: req.body?.reward_id,
    p_staff_id: null,
    p_idempotency_key: req.body?.idempotency_key || null,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.post('/api/farmer/referrals', requireAuth, requireRoles('farmer'), async (req, res) => {
  const referrerId = req.user.farmer_id;
  const mobile = String(req.body?.referred_mobile || '').replace(/\D/g, '').slice(-10);
  const name = String(req.body?.referred_name || '').trim();
  if (mobile.length !== 10 || name.length < 2) {
    return res.status(400).json({ error: 'Enter a valid 10-digit mobile number and farmer name.' });
  }

  const [{ data: cfg }, { data: referrer }, { data: existingFarmer }, { count: refCount }] = await Promise.all([
    backendDb.from('loyalty_settings').select('*').eq('id', 1).maybeSingle(),
    backendDb.from('farmers').select('*').eq('id', referrerId).single(),
    backendDb.from('farmers').select('id').eq('mobile_number', mobile).maybeSingle(),
    backendDb.from('farmer_referrals').select('id', { count: 'exact', head: true }).eq('referrer_farmer_id', referrerId),
  ]);

  if (!cfg?.referral_enabled) {
    return res.status(400).json({ error: 'Referral program is currently disabled by Admin.' });
  }
  const today = new Date().toISOString().slice(0, 10);
  if (cfg.referral_start_date && today < cfg.referral_start_date) {
    return res.status(400).json({ error: 'Referral campaign has not started yet.' });
  }
  if (cfg.referral_end_date && today > cfg.referral_end_date) {
    return res.status(400).json({ error: 'Referral campaign has ended.' });
  }
  if (referrer.mobile_number.replace(/\D/g, '').slice(-10) === mobile) {
    return res.status(400).json({ error: 'Self-referrals are not allowed.' });
  }
  if (existingFarmer) {
    return res.status(409).json({ error: 'This mobile number is already registered as a farmer.' });
  }
  if (Number(cfg.referral_max_per_farmer) > 0 && Number(refCount || 0) >= Number(cfg.referral_max_per_farmer)) {
    return res.status(400).json({ error: `Referral limit reached (${cfg.referral_max_per_farmer} max).` });
  }

  const { data, error } = await backendDb.from('farmer_referrals').insert({
    referrer_farmer_id: referrerId,
    referral_code: referrer.referral_code || '',
    referred_name: name,
    referred_mobile: mobile,
    status: 'invited',
    reward_points: Number(cfg.referral_reward_points || 0),
  }).select().single();

  if (error) {
    if (String(error.message || '').toLowerCase().includes('referred_mobile')) {
      return res.status(409).json({ error: 'This mobile number has already been referred.' });
    }
    return res.status(400).json({ error: error.message });
  }
  res.status(201).json(data);
});

app.post('/api/farmer/notifications/:id/read', requireAuth, requireRoles('farmer'), async (req, res) => {
  await backendDb.from('notifications')
    .update({ is_read: true, read_at: new Date().toISOString() })
    .eq('id', req.params.id)
    .eq('farmer_id', req.user.farmer_id);
  res.json({ success: true });
});

app.get('/api/loyalty/dashboard', requireAuth, requireRoles('master_admin', 'billing_staff'), async (_req, res) => {
  const [
    { data: settings },
    { data: farmers },
    { data: catalog },
    { data: referrals },
    { data: offers },
    { data: offerRedemptions },
    { data: ledger },
  ] = await Promise.all([
    backendDb.from('loyalty_settings').select('*').eq('id', 1).maybeSingle(),
    backendDb.from('farmers').select('id, farmer_code, full_name, mobile_number, village, membership_level, loyalty_status, points_balance, total_points_earned, total_points_redeemed, total_purchase, whatsapp_consent').order('points_balance', { ascending: false }),
    backendDb.from('reward_catalog').select('*').order('points_required', { ascending: true }),
    backendDb.from('farmer_referrals').select('*, referrer:referrer_farmer_id(full_name, farmer_code)').order('created_at', { ascending: false }),
    backendDb.from('farmer_offers').select('*').order('created_at', { ascending: false }),
    backendDb.from('offer_redemptions').select('*').order('created_at', { ascending: false }).limit(100),
    backendDb.from('loyalty_ledger').select('*, farmers(full_name, farmer_code)').order('created_at', { ascending: false }).limit(150),
  ]);

  const fList = farmers || [];
  const totalIssued = fList.reduce((s, f) => s + Number(f.total_points_earned || 0), 0);
  const totalRedeemed = fList.reduce((s, f) => s + Number(f.total_points_redeemed || 0), 0);
  const totalOutstanding = fList.reduce((s, f) => s + Number(f.points_balance || 0), 0);
  const unitPts = Math.max(1, Number(settings?.redemption_points_unit || 500));
  const unitVal = Number(settings?.redemption_value_inr || 50);
  const liabilityInr = Number(((totalOutstanding / unitPts) * unitVal).toFixed(2));

  res.json({
    settings: settings || {},
    total_loyalty_farmers: fList.filter((f) => f.loyalty_status === 'active').length,
    total_points_issued: totalIssued,
    total_points_redeemed: totalRedeemed,
    outstanding_points: totalOutstanding,
    points_liability_inr: liabilityInr,
    top_farmers: fList.slice(0, 20),
    catalog: catalog || [],
    referrals: (referrals || []).map((r) => ({ ...r, referrer_name: r.referrer?.full_name || '', referrer_code: r.referrer?.farmer_code || '' })),
    offers: offers || [],
    offer_redemptions_count: (offerRedemptions || []).length,
    recent_ledger: (ledger || []).map((l) => ({ ...l, farmer_name: l.farmers?.full_name || '', farmer_code: l.farmers?.farmer_code || '' })),
  });
});

app.put('/api/loyalty/settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const payload = {
    id: 1,
    enabled: Boolean(b.enabled),
    program_name: String(b.program_name || 'Sri Kumaran Farmer Rewards').trim(),
    earn_spend_unit: Math.max(1, Number(b.earn_spend_unit || 1000)),
    earn_points_per_unit: Math.max(0, Math.round(Number(b.earn_points_per_unit || 0))),
    max_points_per_bill: Math.max(0, Math.round(Number(b.max_points_per_bill || 0))),
    award_on_unpaid_credit: Boolean(b.award_on_unpaid_credit),
    redemption_points_unit: Math.max(1, Math.round(Number(b.redemption_points_unit || 500))),
    redemption_value_inr: Math.max(0, Number(b.redemption_value_inr || 0)),
    min_redeem_points: Math.max(0, Math.round(Number(b.min_redeem_points || 0))),
    max_discount_per_bill: Math.max(0, Number(b.max_discount_per_bill || 0)),
    gold_threshold: Math.max(0, Number(b.gold_threshold || 25000)),
    platinum_threshold: Math.max(0, Number(b.platinum_threshold || 75000)),
    gold_bonus_percent: Math.max(0, Number(b.gold_bonus_percent || 0)),
    platinum_bonus_percent: Math.max(0, Number(b.platinum_bonus_percent || 0)),
    referral_enabled: Boolean(b.referral_enabled),
    referral_reward_points: Math.max(0, Math.round(Number(b.referral_reward_points || 0))),
    referral_min_purchase: Math.max(0, Number(b.referral_min_purchase || 0)),
    referral_max_per_farmer: Math.max(0, Math.round(Number(b.referral_max_per_farmer || 0))),
    referral_start_date: b.referral_start_date || null,
    referral_end_date: b.referral_end_date || null,
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await backendDb.from('loyalty_settings').upsert(payload).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_LOYALTY_SETTINGS', 'loyalty_settings', null, payload);
  res.json(data);
});

app.post('/api/loyalty/rewards', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  if (!String(b.title || '').trim() || Number(b.points_required || 0) <= 0) {
    return res.status(400).json({ error: 'Title and positive points required are mandatory.' });
  }
  const { data, error } = await backendDb.from('reward_catalog').insert({
    title: String(b.title).trim(),
    reward_type: b.reward_type || 'purchase_discount',
    description: String(b.description || '').trim(),
    points_required: Math.round(Number(b.points_required)),
    benefit_value_inr: Math.max(0, Number(b.benefit_value_inr || 0)),
    is_active: true,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.post('/api/loyalty/adjust', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const { data, error } = await backendDb.rpc('adjust_loyalty_points_atomic', {
    p_farmer_id: req.body?.farmer_id,
    p_points_delta: Math.round(Number(req.body?.points_delta || 0)),
    p_reason: String(req.body?.reason || '').trim(),
    p_staff_id: req.user.staff_id,
    p_idempotency_key: req.body?.idempotency_key || null,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.patch('/api/loyalty/farmers/:id/membership', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const level = String(req.body?.membership_level || '').toLowerCase();
  const reason = String(req.body?.reason || '').trim();
  if (!['silver', 'gold', 'platinum'].includes(level) || reason.length < 3) {
    return res.status(400).json({ error: 'Valid membership level and reason (min 3 chars) are required.' });
  }
  const { data, error } = await backendDb.from('farmers').update({
    membership_level: level,
    membership_manual_override: true,
    membership_override_reason: reason,
    updated_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'MANUAL_MEMBERSHIP_CHANGE', 'farmer', req.params.id, { level, reason });
  await backendDb.from('notifications').insert({
    farmer_id: req.params.id,
    title: 'Loyalty Level Updated',
    message: `Your membership tier has been updated to ${level.toUpperCase()}.`,
    category: 'loyalty',
  });
  res.json(data);
});

app.patch('/api/loyalty/referrals/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const action = String(req.body?.status || '').toLowerCase();
  const notes = String(req.body?.admin_notes || '').trim();
  if (!['approved', 'credited', 'flagged', 'rejected'].includes(action)) {
    return res.status(400).json({ error: 'Invalid referral review status.' });
  }
  const { data: ref } = await backendDb.from('farmer_referrals').select('*').eq('id', req.params.id).maybeSingle();
  if (!ref) return res.status(404).json({ error: 'Referral not found.' });
  if (ref.status === 'credited') return res.status(409).json({ error: 'Referral reward has already been credited.' });

  const { data: updated, error } = await backendDb.from('farmer_referrals').update({
    status: action,
    suspicious_flag: action === 'flagged',
    flag_reason: action === 'flagged' ? notes : ref.flag_reason,
    admin_notes: notes,
    reviewed_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });

  if (action === 'credited' && Number(ref.reward_points) > 0) {
    await backendDb.rpc('adjust_loyalty_points_atomic', {
      p_farmer_id: ref.referrer_farmer_id,
      p_points_delta: Number(ref.reward_points),
      p_reason: `Approved Referral Reward (${ref.referred_mobile})`,
      p_staff_id: req.user.staff_id,
      p_idempotency_key: `referral-credit-${ref.id}`,
    });
  }
  await logAudit(req.user.role, req.user.staff_id, 'REVIEW_REFERRAL', 'farmer_referral', ref.id, { action, notes });
  res.json(updated);
});

app.post('/api/loyalty/offers', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  if (!String(b.offer_name || '').trim()) return res.status(400).json({ error: 'Offer name is required.' });
  const { data, error } = await backendDb.from('farmer_offers').insert({
    offer_name: String(b.offer_name).trim(),
    offer_type: b.offer_type || 'seasonal',
    description: String(b.description || '').trim(),
    eligible_tiers: Array.isArray(b.eligible_tiers) ? b.eligible_tiers : [],
    min_purchase_amount: Math.max(0, Number(b.min_purchase_amount || 0)),
    discount_type: b.discount_type === 'percent' ? 'percent' : 'flat',
    discount_value: Math.max(0, Number(b.discount_value || 0)),
    valid_from: b.valid_from || new Date().toISOString().slice(0, 10),
    valid_to: b.valid_to || null,
    usage_limit: Math.max(0, Math.round(Number(b.usage_limit || 0))),
    image_url: b.image_url || null,
    is_active: true,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });

  const targetScope = ['all', 'selected_farmers', 'villages', 'districts', 'groups'].includes(b.target_scope) ? b.target_scope : 'all';
  const targetValues = Array.isArray(b.target_values) ? b.target_values : [];

  // Dispatch targeted real push notifications (respects farmer preferences & category switches)
  const { data: activeFarmers } = await backendDb.from('farmers').select('id, full_name, farmer_code, village, district, membership_level, credit_status, is_active').eq('is_active', true).limit(1000);
  const targets = resolveTargetFarmers(activeFarmers || [], targetScope, targetValues);
  const discountLabel = data.discount_type === 'percent' ? `${data.discount_value}% OFF` : (Number(data.discount_value) > 0 ? `₹${data.discount_value} OFF` : '');
  const evType = data.offer_type === 'seasonal' ? 'seasonal_offer' : 'new_offer';

  void runNotificationCampaign({
    campaignType: data.offer_type === 'seasonal' ? 'seasonal_offer' : 'offer',
    title: 'New Offer from Sri Kumaran Agro Service',
    message: data.offer_name,
    category: 'offer',
    eventType: evType,
    offerId: data.id,
    productCategory: String(b.product_category || '').trim(),
    discountLabel,
    validUntil: data.valid_to || null,
    imageUrl: data.image_url || null,
    targetScope,
    targetValues,
    targetFarmers: targets,
    createdBy: req.user.staff_id,
    detailsExtra: { offerTitle: data.offer_name, description: data.description || '' },
  });

  res.status(201).json(data);
});

app.patch('/api/loyalty/offers/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const { data, error } = await backendDb.from('farmer_offers').update({
    is_active: Boolean(req.body?.is_active),
    updated_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 8: MASTER ADMIN CONTROL, STAFF, BRANCHES, REPORTS, AUDIT & BACKUPS
// ═══════════════════════════════════════════════════════════════════════════

const ALL_STAFF_ROLES = ['master_admin', 'branch_manager', 'billing_staff', 'stock_manager', 'collection_staff', 'field_officer'];

function resolveDateRange(rangeKey, customFrom, customTo) {
  const now = new Date();
  const fmt = (d) => d.toISOString().slice(0, 10);
  const startOfMonth = (y, m) => new Date(Date.UTC(y, m, 1));
  const endOfMonth = (y, m) => new Date(Date.UTC(y, m + 1, 0));
  switch (String(rangeKey || 'last_30_days').toLowerCase()) {
    case 'today': return { from: fmt(now), to: fmt(now) };
    case 'yesterday': {
      const y = new Date(now.getTime() - 86400000);
      return { from: fmt(y), to: fmt(y) };
    }
    case 'last_7_days': {
      const s = new Date(now.getTime() - 6 * 86400000);
      return { from: fmt(s), to: fmt(now) };
    }
    case 'current_month': {
      return { from: fmt(startOfMonth(now.getUTCFullYear(), now.getUTCMonth())), to: fmt(now) };
    }
    case 'previous_month': {
      const y = now.getUTCMonth() === 0 ? now.getUTCFullYear() - 1 : now.getUTCFullYear();
      const m = now.getUTCMonth() === 0 ? 11 : now.getUTCMonth() - 1;
      return { from: fmt(startOfMonth(y, m)), to: fmt(endOfMonth(y, m)) };
    }
    case 'custom': {
      if (/^\d{4}-\d{2}-\d{2}$/.test(customFrom || '') && /^\d{4}-\d{2}-\d{2}$/.test(customTo || '')) {
        return { from: customFrom, to: customTo };
      }
      const s = new Date(now.getTime() - 29 * 86400000);
      return { from: fmt(s), to: fmt(now) };
    }
    case 'last_30_days':
    default: {
      const s = new Date(now.getTime() - 29 * 86400000);
      return { from: fmt(s), to: fmt(now) };
    }
  }
}

function enforceBranchScope(req, requestedBranchId) {
  if (req.user.role === 'master_admin') return requestedBranchId || null;
  return req.user.branch_id || null;
}

// 1. Master Admin Executive Dashboard (KPIs + 6 Real-DB Chart Series)
app.get('/api/master/dashboard', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  try {
    const rangeKey = String(req.query.range || 'last_30_days');
    const { from, to } = resolveDateRange(rangeKey, req.query.from, req.query.to);
    const branchId = enforceBranchScope(req, req.query.branch_id ? String(req.query.branch_id) : null);
    const todayStr = new Date().toISOString().slice(0, 10);
    const monthStart = `${todayStr.slice(0, 7)}-01`;
    const sixMonthsAgo = new Date();
    sixMonthsAgo.setUTCMonth(sixMonthsAgo.getUTCMonth() - 5);
    const sixMonthStart = `${sixMonthsAgo.toISOString().slice(0, 7)}-01`;

    let billsQ = backendDb.from('bills').select('id, bill_date, total_amount, amount_paid, balance_due, is_cancelled, branch_id, farmer_id, due_date, created_by');
    let payQ = backendDb.from('payments').select('id, payment_date, amount_paid, payment_mode, status, branch_id, confirmed_by');
    let visitsQ = backendDb.from('field_visit_requests').select('id, status, preferred_visit_date, created_at, assigned_officer_id, branch_id');
    let batchQ = backendDb.from('product_batches').select('id, product_id, available_quantity, purchase_price, branch_id');
    if (branchId) {
      billsQ = billsQ.eq('branch_id', branchId);
      payQ = payQ.eq('branch_id', branchId);
      visitsQ = visitsQ.eq('branch_id', branchId);
      batchQ = batchQ.eq('branch_id', branchId);
    }

    const [
      { data: farmers },
      { data: bills },
      { data: billItems },
      { data: payments },
      { data: products },
      { data: batches },
      { data: visits },
      { data: auditRows },
    ] = await Promise.all([
      backendDb.from('farmers').select('id, is_active, is_approved, outstanding_balance, created_at'),
      billsQ.gte('bill_date', sixMonthStart).order('bill_date', { ascending: true }),
      backendDb.from('bill_items').select('product_name, quantity, line_total, bills!inner(bill_date, is_cancelled, branch_id)').gte('bills.bill_date', from).lte('bills.bill_date', to),
      payQ.gte('payment_date', sixMonthStart).eq('status', 'confirmed'),
      backendDb.from('products').select('id, name, current_stock, purchase_cost, min_stock_alert_level, is_active'),
      batchQ,
      visitsQ,
      backendDb.from('audit_logs').select('id, action, actor_role, entity_type, created_at').order('created_at', { ascending: false }).limit(25),
    ]);

    const activeBills = (bills || []).filter((b) => !b.is_cancelled);
    const filteredBills = activeBills.filter((b) => String(b.bill_date).slice(0, 10) >= from && String(b.bill_date).slice(0, 10) <= to);
    const filteredPays = (payments || []).filter((p) => String(p.payment_date).slice(0, 10) >= from && String(p.payment_date).slice(0, 10) <= to);

    const todaySales = activeBills.filter((b) => String(b.bill_date).slice(0, 10) === todayStr).reduce((s, b) => s + Number(b.total_amount || 0), 0);
    const monthlySales = activeBills.filter((b) => String(b.bill_date).slice(0, 10) >= monthStart).reduce((s, b) => s + Number(b.total_amount || 0), 0);
    const rangeSales = filteredBills.reduce((s, b) => s + Number(b.total_amount || 0), 0);
    const todayCollections = (payments || []).filter((p) => String(p.payment_date).slice(0, 10) === todayStr).reduce((s, p) => s + Number(p.amount_paid || 0), 0);
    const totalFarmers = (farmers || []).length;
    const activeFarmers = (farmers || []).filter((f) => f.is_active && f.is_approved).length;
    const pendingFarmerRequests = (farmers || []).filter((f) => !f.is_approved).length;
    const totalOutstanding = (farmers || []).reduce((s, f) => s + Math.max(0, Number(f.outstanding_balance || 0)), 0);

    const overdueFarmerIds = new Set(
      activeBills
        .filter((b) => Number(b.balance_due || 0) > 0 && b.due_date && String(b.due_date).slice(0, 10) < todayStr)
        .map((b) => b.farmer_id),
    );
    const totalStockValue = (batches && batches.length > 0)
      ? batches.reduce((s, b) => s + (Number(b.available_quantity || 0) * Number(b.purchase_price || 0)), 0)
      : (products || []).reduce((s, p) => s + (Number(p.current_stock || 0) * Number(p.purchase_cost || 0)), 0);
    const lowStockProducts = (products || []).filter((p) => p.is_active && Number(p.current_stock || 0) <= Number(p.min_stock_alert_level || 0)).length;
    const todayFieldVisits = (visits || []).filter((v) => String(v.preferred_visit_date || '').slice(0, 10) === todayStr || String(v.created_at || '').slice(0, 10) === todayStr).length;
    const pendingVisits = (visits || []).filter((v) => ['requested', 'approved', 'assigned', 'visit_scheduled'].includes(v.status)).length;
    const staffActivityCount = (auditRows || []).filter((a) => String(a.created_at || '').slice(0, 10) === todayStr).length;

    // Chart 1: Daily Sales
    const dailySalesMap = new Map();
    filteredBills.forEach((b) => {
      const k = String(b.bill_date).slice(0, 10);
      dailySalesMap.set(k, (dailySalesMap.get(k) || 0) + Number(b.total_amount || 0));
    });
    const dailySalesChart = Array.from(dailySalesMap.entries()).sort().slice(-14).map(([label, value]) => ({ label: label.slice(5), value }));

    // Chart 2: Monthly Revenue (6 months)
    const monthlyMap = new Map();
    activeBills.forEach((b) => {
      const k = String(b.bill_date).slice(0, 7);
      monthlyMap.set(k, (monthlyMap.get(k) || 0) + Number(b.total_amount || 0));
    });
    const monthlyRevenueChart = Array.from(monthlyMap.entries()).sort().slice(-6).map(([label, value]) => ({ label: label.slice(2), value }));

    // Chart 3: Payment Collections (by day in range)
    const payMap = new Map();
    filteredPays.forEach((p) => {
      const k = String(p.payment_date).slice(0, 10);
      payMap.set(k, (payMap.get(k) || 0) + Number(p.amount_paid || 0));
    });
    const collectionChart = Array.from(payMap.entries()).sort().slice(-14).map(([label, value]) => ({ label: label.slice(5), value }));

    // Chart 4: Outstanding Balance by Aging Bucket
    const ageBuckets = { 'Current': 0, '1-30d': 0, '31-60d': 0, '61-90d': 0, '>90d': 0 };
    const nowMs = Date.now();
    activeBills.filter((b) => Number(b.balance_due || 0) > 0).forEach((b) => {
      const dueMs = b.due_date ? new Date(b.due_date).getTime() : nowMs;
      const days = Math.floor((nowMs - dueMs) / 86400000);
      const amt = Number(b.balance_due || 0);
      if (days <= 0) ageBuckets['Current'] += amt;
      else if (days <= 30) ageBuckets['1-30d'] += amt;
      else if (days <= 60) ageBuckets['31-60d'] += amt;
      else if (days <= 90) ageBuckets['61-90d'] += amt;
      else ageBuckets['>90d'] += amt;
    });
    const outstandingChart = Object.entries(ageBuckets).map(([label, value]) => ({ label, value }));

    // Chart 5: Top Product Sales
    const prodMap = new Map();
    (billItems || []).filter((bi) => !bi.bills?.is_cancelled && (!branchId || bi.bills?.branch_id === branchId)).forEach((bi) => {
      const name = String(bi.product_name || 'Item').slice(0, 14);
      prodMap.set(name, (prodMap.get(name) || 0) + Number(bi.line_total || 0));
    });
    const productSalesChart = Array.from(prodMap.entries()).sort((a, b) => b[1] - a[1]).slice(0, 6).map(([label, value]) => ({ label, value }));

    // Chart 6: Farmer Growth (cumulative by month, last 6 months)
    const growthMap = new Map();
    (farmers || []).forEach((f) => {
      const k = String(f.created_at || '').slice(0, 7);
      if (k) growthMap.set(k, (growthMap.get(k) || 0) + 1);
    });
    const growthKeys = Array.from(growthMap.keys()).sort().slice(-6);
    let cumulative = (farmers || []).filter((f) => growthKeys.length > 0 && String(f.created_at || '').slice(0, 7) < growthKeys[0]).length;
    const farmerGrowthChart = growthKeys.map((k) => {
      cumulative += growthMap.get(k) || 0;
      return { label: k.slice(2), value: cumulative };
    });

    res.json({
      range: rangeKey,
      from,
      to,
      branch_id: branchId,
      today_sales: todaySales,
      monthly_sales: monthlySales,
      range_sales: rangeSales,
      total_farmers: totalFarmers,
      active_farmers: activeFarmers,
      total_outstanding: totalOutstanding,
      overdue_farmer_accounts: overdueFarmerIds.size,
      total_stock_value: totalStockValue,
      low_stock_products: lowStockProducts,
      today_collections: todayCollections,
      today_field_visits: todayFieldVisits,
      pending_visits: pendingVisits,
      pending_farmer_requests: pendingFarmerRequests,
      staff_activity_today: staffActivityCount,
      daily_sales_chart: dailySalesChart,
      monthly_revenue_chart: monthlyRevenueChart,
      collection_chart: collectionChart,
      outstanding_chart: outstandingChart,
      product_sales_chart: productSalesChart,
      farmer_growth_chart: farmerGrowthChart,
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 2. Farmer Profile Edit (Admin Control) + Audit
app.patch('/api/admin/farmers/:id/profile', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const b = req.body || {};
  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.full_name === 'string' && b.full_name.trim()) updates.full_name = b.full_name.trim();
  if (typeof b.village === 'string') updates.village = b.village.trim();
  if (typeof b.district === 'string') updates.district = b.district.trim();
  if (typeof b.block_taluk === 'string') updates.block_taluk = b.block_taluk.trim();
  if (typeof b.state === 'string') updates.state = b.state.trim();
  if (typeof b.address === 'string') updates.address = b.address.trim();
  if (typeof b.gstin === 'string') updates.gstin = b.gstin.trim() || null;
  if (typeof b.state_code === 'string') updates.state_code = b.state_code.trim();
  if (typeof b.is_approved === 'boolean') {
    updates.is_approved = b.is_approved;
    if (b.is_approved) {
      updates.approval_status = 'approved';
      updates.approved_at = updates.updated_at;
      updates.approved_by = req.user.staff_id || null;
    } else if (!b.approval_status) {
      updates.approval_status = 'pending_review';
    }
  }
  if (typeof b.is_active === 'boolean') updates.is_active = b.is_active;

  const { data, error } = await backendDb.from('farmers').update(updates).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'FARMER_PROFILE_UPDATED', 'farmer', data.id, { fields: Object.keys(updates) }, b.reason || '');
  res.json(data);
});

// 3. Complete Staff Management & RBAC
app.get('/api/master/staff', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  let q = backendDb.from('staff_users')
    .select('id, full_name, email, mobile_number, role, is_active, monthly_collection_target, branch_id, permissions, last_login_at, suspended_reason, password_reset_at, created_at')
    .order('created_at', { ascending: false });
  if (req.user.role !== 'master_admin' && req.user.branch_id) q = q.eq('branch_id', req.user.branch_id);
  const { data, error } = await q;
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/master/staff', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const email = String(b.email || '').trim().toLowerCase();
  const password = String(b.password || '');
  const role = String(b.role || 'field_officer').toLowerCase();
  if (!String(b.full_name || '').trim() || !email || !email.includes('@')) {
    return res.status(400).json({ error: 'Valid name and email are required.' });
  }
  if (!ALL_STAFF_ROLES.includes(role)) return res.status(400).json({ error: 'Invalid staff role.' });
  if (password.length < 8) return res.status(400).json({ error: 'Individual password must be at least 8 characters.' });

  const { data, error } = await backendDb.from('staff_users').insert({
    full_name: String(b.full_name).trim(),
    email,
    mobile_number: String(b.mobile_number || '').replace(/\D/g, '').slice(0, 10) || null,
    role,
    password_hash: hashPassword(password),
    branch_id: b.branch_id || null,
    permissions: (b.permissions && typeof b.permissions === 'object') ? b.permissions : {},
    monthly_collection_target: Math.max(0, Number(b.monthly_collection_target || 0)),
    is_active: true,
    token_version: 1,
  }).select('id, full_name, email, mobile_number, role, is_active, monthly_collection_target, branch_id, permissions, last_login_at, suspended_reason, created_at').single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'STAFF_CREATED', 'staff', data.id, { role: data.role, branch_id: data.branch_id }, 'Individual staff account created');
  res.status(201).json(data);
});

app.patch('/api/master/staff/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const { data: existing } = await backendDb.from('staff_users').select('id, role, is_active, branch_id, token_version').eq('id', req.params.id).maybeSingle();
  if (!existing) return res.status(404).json({ error: 'Staff member not found.' });

  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.full_name === 'string' && b.full_name.trim()) updates.full_name = b.full_name.trim();
  if (typeof b.role === 'string' && ALL_STAFF_ROLES.includes(b.role)) {
    updates.role = b.role;
    updates.token_version = Number(existing.token_version || 1) + 1;
  }
  if (b.branch_id !== undefined) updates.branch_id = b.branch_id || null;
  if (b.permissions && typeof b.permissions === 'object') updates.permissions = b.permissions;
  if (typeof b.is_active === 'boolean') {
    updates.is_active = b.is_active;
    if (!b.is_active) {
      updates.suspended_reason = String(b.reason || 'Suspended by Master Admin').trim();
      updates.token_version = Number(existing.token_version || 1) + 1;
    } else {
      updates.suspended_reason = '';
    }
  }
  if (typeof b.new_password === 'string' && b.new_password.length > 0) {
    if (b.new_password.length < 8) return res.status(400).json({ error: 'New password must be at least 8 characters.' });
    updates.password_hash = hashPassword(b.new_password);
    updates.password_reset_at = new Date().toISOString();
    updates.token_version = Number(existing.token_version || 1) + 1;
  }

  const { data, error } = await backendDb.from('staff_users')
    .update(updates)
    .eq('id', req.params.id)
    .select('id, full_name, email, mobile_number, role, is_active, monthly_collection_target, branch_id, permissions, last_login_at, suspended_reason, password_reset_at')
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, b.new_password ? 'STAFF_PASSWORD_RESET' : 'STAFF_PERMISSIONS_UPDATED', 'staff', data.id, { role: data.role, is_active: data.is_active, branch_id: data.branch_id }, b.reason || '');
  res.json(data);
});

// 4. Staff Performance Dashboard (100% real recorded activities)
app.get('/api/master/staff/performance', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const { from, to } = resolveDateRange(req.query.range || 'last_30_days', req.query.from, req.query.to);
  const branchId = enforceBranchScope(req, req.query.branch_id ? String(req.query.branch_id) : null);

  let staffQ = backendDb.from('staff_users').select('id, full_name, role, branch_id, is_active, last_login_at');
  if (branchId) staffQ = staffQ.eq('branch_id', branchId);

  const [
    { data: staffList },
    { data: bills },
    { data: payments },
    { data: purchases },
    { data: movements },
    { data: visits },
    { data: products },
  ] = await Promise.all([
    staffQ,
    backendDb.from('bills').select('id, created_by, total_amount, is_cancelled, bill_date').gte('bill_date', from).lte('bill_date', to),
    backendDb.from('payments').select('id, confirmed_by, farmer_id, amount_paid, status, payment_date').gte('payment_date', from).lte('payment_date', to).eq('status', 'confirmed'),
    backendDb.from('purchase_entries').select('id, created_by, purchase_date').gte('purchase_date', from).lte('purchase_date', to),
    backendDb.from('stock_movements').select('id, authorized_by, movement_type, created_at').gte('created_at', `${from}T00:00:00Z`).lte('created_at', `${to}T23:59:59Z`),
    backendDb.from('field_visit_requests').select('id, assigned_officer_id, status, created_at'),
    backendDb.from('products').select('id, current_stock, min_stock_alert_level, is_active'),
  ]);

  const lowStockCount = (products || []).filter((p) => p.is_active && Number(p.current_stock || 0) <= Number(p.min_stock_alert_level || 0)).length;

  const metrics = (staffList || []).map((st) => {
    const myBills = (bills || []).filter((b) => b.created_by === st.id);
    const activeMyBills = myBills.filter((b) => !b.is_cancelled);
    const cancelledMyBills = myBills.filter((b) => b.is_cancelled);
    const totalSales = activeMyBills.reduce((s, b) => s + Number(b.total_amount || 0), 0);
    const myPays = (payments || []).filter((p) => p.confirmed_by === st.id);
    const totalCollections = myPays.reduce((s, p) => s + Number(p.amount_paid || 0), 0);
    const farmersServed = new Set(myPays.map((p) => p.farmer_id)).size;
    const myPurchases = (purchases || []).filter((p) => p.created_by === st.id).length;
    const myAdjustments = (movements || []).filter((m) => m.authorized_by === st.id && String(m.movement_type || '').includes('adjust')).length;
    const myVisits = (visits || []).filter((v) => v.assigned_officer_id === st.id);
    return {
      staff_id: st.id,
      full_name: st.full_name,
      role: st.role,
      branch_id: st.branch_id || null,
      is_active: st.is_active,
      last_login_at: st.last_login_at,
      bills_created: activeMyBills.length,
      cancelled_bills: cancelledMyBills.length,
      total_sales: totalSales,
      avg_bill_value: activeMyBills.length > 0 ? totalSales / activeMyBills.length : 0,
      total_collections: totalCollections,
      farmers_served: farmersServed,
      purchase_entries: myPurchases,
      stock_adjustments: myAdjustments,
      low_stock_products: st.role === 'stock_manager' ? lowStockCount : 0,
      assigned_visits: myVisits.length,
      completed_visits: myVisits.filter((v) => v.status === 'completed').length,
      pending_visits: myVisits.filter((v) => ['requested', 'approved', 'assigned', 'visit_scheduled'].includes(v.status)).length,
    };
  });

  res.json({ from, to, items: metrics });
});

// 5. Optional Multi-Branch Shop Management & Performance Comparison
app.get('/api/master/branches', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'stock_manager'), async (req, res) => {
  const { data: branches, error } = await backendDb.from('branches').select('*').order('created_at', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });

  const [{ data: bills }, { data: payments }, { data: batches }, { data: staff }] = await Promise.all([
    backendDb.from('bills').select('branch_id, total_amount, balance_due, is_cancelled'),
    backendDb.from('payments').select('branch_id, amount_paid, status').eq('status', 'confirmed'),
    backendDb.from('product_batches').select('branch_id, available_quantity, purchase_price'),
    backendDb.from('staff_users').select('id, branch_id, full_name, is_active'),
  ]);

  const enriched = (branches || []).map((br) => {
    const bBills = (bills || []).filter((b) => b.branch_id === br.id && !b.is_cancelled);
    const bPays = (payments || []).filter((p) => p.branch_id === br.id);
    const bBatches = (batches || []).filter((b) => b.branch_id === br.id);
    const bStaff = (staff || []).filter((s) => s.branch_id === br.id);
    const mgr = (staff || []).find((s) => s.id === br.manager_id);
    return {
      ...br,
      manager_name: mgr?.full_name || '',
      staff_count: bStaff.length,
      total_sales: bBills.reduce((s, b) => s + Number(b.total_amount || 0), 0),
      total_collections: bPays.reduce((s, p) => s + Number(p.amount_paid || 0), 0),
      total_outstanding: bBills.reduce((s, b) => s + Number(b.balance_due || 0), 0),
      stock_value: bBatches.reduce((s, b) => s + (Number(b.available_quantity || 0) * Number(b.purchase_price || 0)), 0),
    };
  });
  res.json({ items: enriched });
});

app.post('/api/master/branches', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const code = String(b.branch_code || '').trim().toUpperCase();
  const name = String(b.branch_name || '').trim();
  if (!code || !name) return res.status(400).json({ error: 'Branch code and branch name are required.' });
  const { data, error } = await backendDb.from('branches').insert({
    branch_code: code,
    branch_name: name,
    address: String(b.address || '').trim(),
    mobile_number: String(b.mobile_number || '').trim(),
    district: String(b.district || '').trim(),
    gstin: b.gstin ? String(b.gstin).trim().toUpperCase() : null,
    state_code: String(b.state_code || '').trim(),
    manager_id: b.manager_id || null,
    is_active: true,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'BRANCH_CREATED', 'branch', data.id, { branch_code: code, branch_name: name });
  res.status(201).json(data);
});

app.patch('/api/master/branches/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.branch_name === 'string' && b.branch_name.trim()) updates.branch_name = b.branch_name.trim();
  if (typeof b.address === 'string') updates.address = b.address.trim();
  if (typeof b.mobile_number === 'string') updates.mobile_number = b.mobile_number.trim();
  if (typeof b.district === 'string') updates.district = b.district.trim();
  if (b.gstin !== undefined) updates.gstin = b.gstin ? String(b.gstin).trim().toUpperCase() : null;
  if (typeof b.state_code === 'string') updates.state_code = b.state_code.trim();
  if (b.manager_id !== undefined) updates.manager_id = b.manager_id || null;
  if (typeof b.is_active === 'boolean') updates.is_active = b.is_active;

  const { data, error } = await backendDb.from('branches').update(updates).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'BRANCH_UPDATED', 'branch', data.id, updates, b.reason || '');
  res.json(data);
});

// 6. Consolidated Business Reports (11 reports, indexed date range + optional branch filter)
app.get('/api/master/reports/:type', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const type = String(req.params.type || 'sales');
  const { from, to } = resolveDateRange(req.query.range || 'last_30_days', req.query.from, req.query.to);
  const branchId = enforceBranchScope(req, req.query.branch_id ? String(req.query.branch_id) : null);

  try {
    let title = 'Consolidated Report';
    let columns = [];
    let rows = [];
    let totalAmount = 0;

    if (type === 'sales' || type === 'branch_sales') {
      let q = backendDb.from('bills').select('bill_number, bill_date, total_amount, amount_paid, balance_due, branch_id, is_cancelled, farmers(full_name)').gte('bill_date', from).lte('bill_date', to).order('bill_date', { ascending: false }).limit(500);
      if (branchId) q = q.eq('branch_id', branchId);
      const { data } = await q;
      const active = (data || []).filter((r) => !r.is_cancelled);
      if (type === 'sales') {
        title = 'Total Sales Report';
        columns = ['Bill #', 'Date', 'Farmer', 'Total', 'Paid', 'Due'];
        rows = active.map((b) => [b.bill_number, String(b.bill_date).slice(0, 10), b.farmers?.full_name || '—', Number(b.total_amount).toFixed(2), Number(b.amount_paid).toFixed(2), Number(b.balance_due).toFixed(2)]);
        totalAmount = active.reduce((s, b) => s + Number(b.total_amount || 0), 0);
      } else {
        title = 'Branch-Wise Sales Report';
        const { data: brs } = await backendDb.from('branches').select('id, branch_name');
        const brMap = new Map((brs || []).map((b) => [b.id, b.branch_name]));
        const agg = new Map();
        active.forEach((b) => {
          const label = brMap.get(b.branch_id) || 'Main Shop (Single Branch)';
          const cur = agg.get(label) || { bills: 0, total: 0, paid: 0, due: 0 };
          cur.bills += 1; cur.total += Number(b.total_amount || 0); cur.paid += Number(b.amount_paid || 0); cur.due += Number(b.balance_due || 0);
          agg.set(label, cur);
        });
        columns = ['Branch', 'Bills', 'Sales', 'Collected', 'Due'];
        rows = Array.from(agg.entries()).map(([k, v]) => [k, String(v.bills), v.total.toFixed(2), v.paid.toFixed(2), v.due.toFixed(2)]);
        totalAmount = active.reduce((s, b) => s + Number(b.total_amount || 0), 0);
      }
    } else if (type === 'collections') {
      title = 'Total Collections Report';
      let q = backendDb.from('payments').select('receipt_number, payment_date, amount_paid, payment_mode, farmers(full_name)').gte('payment_date', from).lte('payment_date', to).eq('status', 'confirmed').order('payment_date', { ascending: false }).limit(500);
      if (branchId) q = q.eq('branch_id', branchId);
      const { data } = await q;
      columns = ['Receipt', 'Date', 'Farmer', 'Mode', 'Amount'];
      rows = (data || []).map((p) => [p.receipt_number || '—', String(p.payment_date).slice(0, 10), p.farmers?.full_name || '—', p.payment_mode, Number(p.amount_paid).toFixed(2)]);
      totalAmount = (data || []).reduce((s, p) => s + Number(p.amount_paid || 0), 0);
    } else if (type === 'credit_outstanding') {
      title = 'Outstanding Farmer Credit';
      const { data } = await backendDb.from('farmers').select('farmer_code, full_name, mobile_number, credit_limit, outstanding_balance, credit_status').gt('outstanding_balance', 0).order('outstanding_balance', { ascending: false }).limit(500);
      columns = ['Code', 'Farmer', 'Mobile', 'Limit', 'Outstanding', 'Status'];
      rows = (data || []).map((f) => [f.farmer_code, f.full_name, f.mobile_number, Number(f.credit_limit).toFixed(2), Number(f.outstanding_balance).toFixed(2), f.credit_status]);
      totalAmount = (data || []).reduce((s, f) => s + Number(f.outstanding_balance || 0), 0);
    } else if (type === 'supplier_outstanding') {
      title = 'Supplier Outstanding Payables';
      const { data } = await backendDb.from('suppliers').select('supplier_name, mobile_number, total_purchases, total_payments, outstanding_payable').order('outstanding_payable', { ascending: false }).limit(500);
      columns = ['Supplier', 'Mobile', 'Purchased', 'Paid', 'Payable'];
      rows = (data || []).map((s) => [s.supplier_name, s.mobile_number || '—', Number(s.total_purchases || 0).toFixed(2), Number(s.total_payments || 0).toFixed(2), Number(s.outstanding_payable || 0).toFixed(2)]);
      totalAmount = (data || []).reduce((s, x) => s + Number(x.outstanding_payable || 0), 0);
    } else if (type === 'inventory_valuation') {
      title = 'Inventory Valuation Report';
      const { data } = await backendDb.from('products').select('name, brand, current_stock, purchase_cost, selling_price').eq('is_active', true).order('name').limit(500);
      columns = ['Product', 'Brand', 'Qty', 'Cost Value', 'Retail Value'];
      rows = (data || []).map((p) => {
        const cv = Number(p.current_stock || 0) * Number(p.purchase_cost || 0);
        const rv = Number(p.current_stock || 0) * Number(p.selling_price || 0);
        totalAmount += cv;
        return [p.name, p.brand, String(p.current_stock || 0), cv.toFixed(2), rv.toFixed(2)];
      });
    } else if (type === 'gross_profit') {
      title = 'Gross Profit Summary';
      const { data: items } = await backendDb.from('bill_items').select('product_name, quantity, line_total, products(purchase_cost), bills!inner(bill_date, is_cancelled)').gte('bills.bill_date', from).lte('bills.bill_date', to).limit(1000);
      const agg = new Map();
      (items || []).filter((i) => !i.bills?.is_cancelled).forEach((i) => {
        const cur = agg.get(i.product_name) || { qty: 0, sales: 0, cost: 0 };
        const q = Number(i.quantity || 0);
        cur.qty += q;
        cur.sales += Number(i.line_total || 0);
        cur.cost += q * Number(i.products?.purchase_cost || 0);
        agg.set(i.product_name, cur);
      });
      columns = ['Product', 'Qty', 'Sales', 'Est Cost', 'Gross Profit'];
      rows = Array.from(agg.entries()).map(([k, v]) => {
        const gp = v.sales - v.cost;
        totalAmount += gp;
        return [k, v.qty.toFixed(2), v.sales.toFixed(2), v.cost.toFixed(2), gp.toFixed(2)];
      });
    } else if (type === 'product_sales') {
      title = 'Product-Wise Sales Report';
      const { data: items } = await backendDb.from('bill_items').select('product_name, quantity, line_total, bills!inner(bill_date, is_cancelled)').gte('bills.bill_date', from).lte('bills.bill_date', to).limit(1000);
      const agg = new Map();
      (items || []).filter((i) => !i.bills?.is_cancelled).forEach((i) => {
        const cur = agg.get(i.product_name) || { qty: 0, sales: 0 };
        cur.qty += Number(i.quantity || 0);
        cur.sales += Number(i.line_total || 0);
        agg.set(i.product_name, cur);
      });
      columns = ['Product', 'Qty Sold', 'Revenue'];
      rows = Array.from(agg.entries()).sort((a, b) => b[1].sales - a[1].sales).map(([k, v]) => {
        totalAmount += v.sales;
        return [k, v.qty.toFixed(2), v.sales.toFixed(2)];
      });
    } else if (type === 'farmer_purchases') {
      title = 'Farmer Purchase Report';
      const { data } = await backendDb.from('bills').select('total_amount, amount_paid, balance_due, is_cancelled, farmers(farmer_code, full_name)').gte('bill_date', from).lte('bill_date', to).limit(1000);
      const agg = new Map();
      (data || []).filter((b) => !b.is_cancelled).forEach((b) => {
        const key = `${b.farmers?.farmer_code || '—'}|${b.farmers?.full_name || '—'}`;
        const cur = agg.get(key) || { bills: 0, total: 0, paid: 0 };
        cur.bills += 1; cur.total += Number(b.total_amount || 0); cur.paid += Number(b.amount_paid || 0);
        agg.set(key, cur);
      });
      columns = ['Code', 'Farmer', 'Bills', 'Purchases', 'Paid'];
      rows = Array.from(agg.entries()).map(([k, v]) => {
        const [c, n] = k.split('|');
        totalAmount += v.total;
        return [c, n, String(v.bills), v.total.toFixed(2), v.paid.toFixed(2)];
      });
    } else if (type === 'field_visits') {
      title = 'Field Visit Performance';
      const { data } = await backendDb.from('field_visit_requests').select('request_code, crop_name, status, preferred_visit_date, farmers(full_name)').gte('created_at', `${from}T00:00:00Z`).lte('created_at', `${to}T23:59:59Z`).limit(500);
      columns = ['Code', 'Farmer', 'Crop', 'Status', 'Pref Date'];
      rows = (data || []).map((v) => [v.request_code, v.farmers?.full_name || '—', v.crop_name || '—', v.status, v.preferred_visit_date || '—']);
      totalAmount = rows.length;
    }

    res.json({ report_type: type, title, from, to, columns, rows, total_amount: totalAmount, generated_at: new Date().toISOString() });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 7. Secure Append-Only Audit Logs (Paginated & Filterable)
app.get('/api/master/audit-logs', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const page = Math.max(1, Number(req.query.page || 1));
  const limit = Math.min(100, Math.max(10, Number(req.query.limit || 40)));
  const actionFilter = String(req.query.action || '').trim();
  const offset = (page - 1) * limit;

  let q = backendDb.from('audit_logs').select('*', { count: 'exact' }).order('created_at', { ascending: false }).range(offset, offset + limit - 1);
  if (actionFilter) q = q.ilike('action', `%${actionFilter}%`);
  const { data, error, count } = await q;
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [], page, limit, total: count || 0 });
});

// 8. Secure Data Backup & Export (Master Admin ONLY, checksum + history logged)
app.get('/api/master/backups/history', requireAuth, requireRoles('master_admin'), async (_req, res) => {
  const { data, error } = await backendDb.from('backup_logs').select('*').order('created_at', { ascending: false }).limit(50);
  if (error) return res.status(500).json({ error: error.message });
  res.json({
    items: data || [],
    automated_backups_configured: false,
    restore_procedure: 'Restore only into a verified staging configured database instance first using pg_restore / SQL review. Confirm row counts and checksums before any production migration.',
  });
});

app.post('/api/master/backups/export', requireAuth, requireRoles('master_admin'), async (req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  const exportType = String(req.body?.export_type || 'full_backup');
  const format = req.body?.format === 'csv' && exportType !== 'full_backup' ? 'csv' : 'json';
  const notes = String(req.body?.notes || '').trim();
  const valid = ['full_backup', 'farmers', 'bills', 'payments', 'ledger', 'inventory', 'suppliers', 'field_visits', 'audit_logs'];
  if (!valid.includes(exportType)) return res.status(400).json({ error: 'Invalid export type.' });

  try {
    let payload = {};
    let recordCount = 0;
    let content = '';

    if (exportType === 'full_backup') {
      const [farmers, bills, billItems, payments, ledger, products, batches, suppliers, visits, audits] = await Promise.all([
        backendDb.from('farmers').select('*').limit(5000),
        backendDb.from('bills').select('*').limit(5000),
        backendDb.from('bill_items').select('*').limit(10000),
        backendDb.from('payments').select('*').limit(5000),
        backendDb.from('account_ledger').select('*').limit(10000),
        backendDb.from('products').select('*').limit(2000),
        backendDb.from('product_batches').select('*').limit(5000),
        backendDb.from('suppliers').select('*').limit(1000),
        backendDb.from('field_visit_requests').select('*').limit(5000),
        backendDb.from('audit_logs').select('*').order('created_at', { ascending: false }).limit(2000),
      ]);
      payload = {
        exported_at: new Date().toISOString(),
        schema_version: 'phase_8',
        farmers: farmers.data || [],
        bills: bills.data || [],
        bill_items: billItems.data || [],
        payments: payments.data || [],
        account_ledger: ledger.data || [],
        products: products.data || [],
        product_batches: batches.data || [],
        suppliers: suppliers.data || [],
        field_visit_requests: visits.data || [],
        audit_logs: audits.data || [],
      };
      recordCount = Object.values(payload).reduce((s, v) => s + (Array.isArray(v) ? v.length : 0), 0);
      content = JSON.stringify(payload);
    } else {
      const tableMap = {
        farmers: 'farmers',
        bills: 'bills',
        payments: 'payments',
        ledger: 'account_ledger',
        inventory: 'products',
        suppliers: 'suppliers',
        field_visits: 'field_visit_requests',
        audit_logs: 'audit_logs',
      };
      const { data, error } = await backendDb.from(tableMap[exportType]).select('*').limit(5000);
      if (error) return res.status(500).json({ error: error.message });
      const rows = data || [];
      recordCount = rows.length;
      if (format === 'csv') {
        const cols = rows.length > 0 ? Object.keys(rows[0]) : ['id'];
        content = toCsv(rows, cols);
      } else {
        content = JSON.stringify({ exported_at: new Date().toISOString(), export_type: exportType, rows });
      }
    }

    const byteSize = Buffer.byteLength(content, 'utf8');
    const sha256 = crypto.createHash('sha256').update(content).digest('hex');

    await backendDb.from('backup_logs').insert({
      export_type: exportType,
      format,
      record_count: recordCount,
      byte_size: byteSize,
      sha256_checksum: sha256,
      requested_by: req.user.staff_id,
      notes,
    });
    await logAudit(req, 'DATA_BACKUP_EXPORTED', 'backup', null, { export_type: exportType, format, record_count: recordCount, sha256 }, notes);

    res.json({
      export_type: exportType,
      format,
      filename: `skas_${exportType}_${new Date().toISOString().slice(0, 10)}.${format}`,
      record_count: recordCount,
      byte_size: byteSize,
      sha256_checksum: sha256,
      content,
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 9. Centralized Admin Settings (sensitive credentials stay strictly on backend)
app.get('/api/master/settings', requireAuth, requireRoles('master_admin', 'branch_manager'), async (_req, res) => {
  const { data, error } = await backendDb.from('business_settings').select('*').eq('id', 1).maybeSingle();
  if (error) return res.status(500).json({ error: error.message });
  res.json({
    ...(data || {}),
    whatsapp_configured: Boolean(readEnv('WHATSAPP_ACCESS_TOKEN') && readEnv('WHATSAPP_PHONE_NUMBER_ID')),
    sms_provider: String(readEnv('SMS_PROVIDER') || 'minimoth').trim().toLowerCase(),
    minimoth_configured: isMiniMothConfigured(),
    reset_email_configured: Boolean(String(readEnv('RESEND_API_KEY') || '').trim() && /^https:\/\//i.test(String(readEnv('ADMIN_WEB_URL') || '').trim())),
    sms_otp_configured:
      String(readEnv('SMS_PROVIDER') || 'minimoth').trim().toLowerCase() === 'minimoth'
        ? isMiniMothConfigured()
        : Boolean(readEnv('SMS_PROVIDER') === 'msg91' && readEnv('MSG91_AUTH_KEY')),
    automated_backups_configured: false,
  });
});

app.put('/api/master/settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const updates = {
    id: 1,
    business_name: String(b.business_name || 'SRI KUMARAN AGRO SERVICE').trim(),
    address: String(b.address || '').trim(),
    phone: String(b.phone || '').trim(),
    email: String(b.email || '').trim(),
    gstin: b.gstin ? String(b.gstin).trim().toUpperCase() : null,
    state_code: String(b.state_code || '').trim(),
    gst_enabled: Boolean(b.gst_enabled),
    invoice_terms: String(b.invoice_terms || '').trim(),
    logo_url: b.logo_url ? String(b.logo_url).trim() : null,
    default_language: b.default_language === 'ta' ? 'ta' : 'en',
    invoice_prefix: String(b.invoice_prefix || 'SKAS-INV-').trim(),
    receipt_prefix: String(b.receipt_prefix || 'SKAS-RCP-').trim(),
    farmer_id_prefix: String(b.farmer_id_prefix || 'SKAS-F').trim(),
    credit_default_limit: Math.max(0, Number(b.credit_default_limit || 0)),
    credit_default_due_days: Math.max(0, Math.round(Number(b.credit_default_due_days || 30))),
    notifications_enabled: b.notifications_enabled !== false,
    stock_alert_default: Math.max(0, Math.round(Number(b.stock_alert_default || 10))),
    multi_branch_enabled: Boolean(b.multi_branch_enabled),
    backup_retention_days: Math.max(1, Math.round(Number(b.backup_retention_days || 30))),
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };

  const { data, error } = await backendDb.from('business_settings').upsert(updates).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'ADMIN_SETTINGS_UPDATED', 'settings', null, { multi_branch_enabled: updates.multi_branch_enabled, gst_enabled: updates.gst_enabled, default_language: updates.default_language }, b.reason || '');
  res.json({
    ...data,
    whatsapp_configured: Boolean(readEnv('WHATSAPP_ACCESS_TOKEN') && readEnv('WHATSAPP_PHONE_NUMBER_ID')),
    sms_provider: String(readEnv('SMS_PROVIDER') || 'minimoth').trim().toLowerCase(),
    minimoth_configured: isMiniMothConfigured(),
    sms_otp_configured:
      String(readEnv('SMS_PROVIDER') || 'minimoth').trim().toLowerCase() === 'minimoth'
        ? isMiniMothConfigured()
        : Boolean(readEnv('SMS_PROVIDER') === 'msg91' && readEnv('MSG91_AUTH_KEY')),
    automated_backups_configured: false,
  });
});

// ─── Master Admin API Configuration & Live Diagnostics (Zero Secret Leaks) ────
const adminTestOtpCooldowns = new Map();

function buildApiConfigStatusPayload(dbProbe) {
  const smsProvider = String(readEnv('SMS_PROVIDER') || 'minimoth').trim().toLowerCase();
  const miniMothUrl = String(readEnv('MINIMOTH_API_URL') || 'https://api.minimoth.dev').trim().replace(/\/+$/, '');
  return {
    provider: 'nhost-postgres',
    backend_endpoint_configured: databaseConfigured,
    database_url_configured: Boolean(databaseUrl),
    database_configured: databaseConfigured,
    database_id: databaseName,
    database_credentials_configured: Boolean(databaseUrl),
    jwt_configured: Boolean(jwtSecret),
    jwt_length_ok: jwtSecret.length >= 24,
    sms_provider: smsProvider,
    minimoth_configured: isMiniMothConfigured(),
    minimoth_api_url: miniMothUrl,
    whatsapp_configured: Boolean(readEnv('WHATSAPP_ACCESS_TOKEN') && readEnv('WHATSAPP_PHONE_NUMBER_ID')),
    reset_email_configured: Boolean(String(readEnv('RESEND_API_KEY') || '').trim() && /^https:\/\//i.test(String(readEnv('ADMIN_WEB_URL') || '').trim())),
    cors_origins_configured: Boolean(readEnv('ALLOWED_ORIGIN') || readEnv('FRONTEND_URL') || readEnv('ADMIN_WEB_URL')),
    runtime: 'nhost-functions',
    secrets_storage_mode: 'server_environment_variables',
    auth_policy: 'backend API server validates SKAS HS256 JWT internally',
    db: dbProbe || null,
    timestamp: new Date().toISOString(),
  };
}

app.get('/api/master/api-config/status', requireAuth, requireRoles('master_admin'), async (_req, res) => {
  const db = await probeDatabaseConnection();
  return res.json(buildApiConfigStatusPayload(db));
});

app.put('/api/master/api-config', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const warnings = [];
  const variableUpdates = [];
  const validated = {};

  if (typeof b.database_endpoint === 'string' && b.database_endpoint.trim()) {
    const raw = b.database_endpoint.trim().replace(/\/+$/, '');
    if (!/^https:\/\//i.test(raw) || /supabase\.co|onrender\.com|appwrite\.io|example\.com/i.test(raw)) {
      return res.status(400).json({ error: 'Database/Backend Endpoint must be a valid HTTPS URL.' });
    }
    validated.database_endpoint = raw;
    variableUpdates.push(`DATABASE_URL=${raw}`);
  }
  if (typeof b.database_id === 'string' && b.database_id.trim()) {
    const did = b.database_id.trim();
    if (!/^[a-zA-Z0-9._-]{1,64}$/.test(did)) {
      return res.status(400).json({ error: 'Invalid Database ID format.' });
    }
    validated.database_id = did;
    variableUpdates.push(`DATABASE_NAME=${did}`);
  }
  if (typeof b.minimoth_api_url === 'string' && b.minimoth_api_url.trim()) {
    const mmUrl = b.minimoth_api_url.trim().replace(/\/+$/, '');
    if (!/^https:\/\//i.test(mmUrl)) {
      return res.status(400).json({ error: 'MiniMoth API Base URL must use HTTPS.' });
    }
    validated.minimoth_api_url = mmUrl;
    variableUpdates.push(`MINIMOTH_API_URL=${mmUrl}`);
  }

  // Strictly NEVER persist private secrets in database collections or echo them back
  if (typeof b.backend_api_key === 'string' && b.backend_api_key.trim()) {
    warnings.push('Private DATABASE_API_KEY was NOT stored in the database or browser. Set it in backend Console → Function → Variables (secret).');
  }
  if (typeof b.minimoth_api_key === 'string' && b.minimoth_api_key.trim()) {
    warnings.push('Private MINIMOTH_API_KEY was NOT stored in the database or browser. Set it in backend Console → Function → Variables (secret).');
  }
  if (typeof b.jwt_secret === 'string' && b.jwt_secret.trim()) {
    warnings.push('JWT_SECRET is strictly rejected from web/database storage. Set it in backend Console → Function → Variables (secret).');
  }

  await logAudit(req, 'API_CONFIG_VALIDATED', 'api_config', null, {
    fields_checked: Object.keys(validated),
    secret_update_requested: warnings.length > 0,
  });

  const db = await probeDatabaseConnection();
  return res.json({
    success: true,
    validated,
    secrets_persisted_in_db: false,
    secrets_storage_mode: 'server_environment_variables',
    warnings,
    recommended_variables: variableUpdates,
    message: warnings.length
      ? 'Configuration validated. Private secrets must be set in server environment variables.'
      : 'Public backend API configuration validated successfully.',
    status: buildApiConfigStatusPayload(db),
  });
});

app.post('/api/master/api-config/test-database', requireAuth, requireRoles('master_admin'), async (_req, res) => {
  const db = await probeDatabaseConnection();
  return res.status(db.connected ? 200 : 503).json({
    ok: db.connected && db.schema_ready,
    ...db,
    timestamp: new Date().toISOString(),
  });
});

app.post('/api/master/api-config/test-function', requireAuth, requireRoles('master_admin'), async (_req, res) => {
  let jwtSelfTestOk = false;
  let jwtError = null;
  if (jwtSecret) {
    try {
      const probeToken = jwt.sign({ purpose: 'skas_backend_self_test' }, jwtSecret, { expiresIn: '60s' });
      const verified = jwt.verify(probeToken, jwtSecret);
      jwtSelfTestOk = verified?.purpose === 'skas_backend_self_test';
    } catch (err) {
      jwtError = String(err?.message || 'JWT verification failed');
    }
  } else {
    jwtError = 'JWT_SECRET is not configured in server environment variables.';
  }
  const ok = Boolean(databaseConfigured && backendProjectId && databaseApiKey && jwtSelfTestOk);
  return res.status(ok ? 200 : 503).json({
    ok,
    runtime: 'nhost-functions',
    route_count: app.listRoutes().length,
    backend_endpoint_valid: databaseConfigured,
    database_configured: Boolean(backendProjectId),
    database_credentials_configured: Boolean(databaseApiKey),
    jwt_configured: Boolean(jwtSecret),
    jwt_self_test_ok: jwtSelfTestOk,
    jwt_error: jwtError,
    minimoth_configured: isMiniMothConfigured(),
    cors_origins_configured: Boolean(readEnv('ALLOWED_ORIGIN') || readEnv('FRONTEND_URL') || readEnv('ADMIN_WEB_URL')),
    timestamp: new Date().toISOString(),
  });
});

app.post('/api/master/api-config/test-minimoth', requireAuth, requireRoles('master_admin'), async (_req, res) => {
  const miniMothUrl = String(readEnv('MINIMOTH_API_URL') || 'https://api.minimoth.dev').trim().replace(/\/+$/, '');
  if (!isMiniMothConfigured()) {
    return res.status(503).json({
      ok: false,
      code: 'MINIMOTH_NOT_CONFIGURED',
      minimoth_api_url: miniMothUrl,
      error: 'MINIMOTH_API_KEY is not set in server environment variables.',
    });
  }
  try {
    // Non-destructive read-only probe: sends ZERO SMS/OTP and verifies reachability + API key auth.
    await getMiniMothOtpStatus('skas_health_probe');
    return res.json({
      ok: true,
      code: 'MINIMOTH_REACHABLE',
      minimoth_api_url: miniMothUrl,
      message: 'MiniMoth API is reachable and authenticated.',
    });
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status === 404 ? 200 : err.status).json({
        ok: false,
        code: err.code,
        minimoth_api_url: miniMothUrl,
        error: err.message,
      });
    }
    return res.status(503).json({
      ok: false,
      code: 'MINIMOTH_UNAVAILABLE',
      minimoth_api_url: miniMothUrl,
      error: 'Unable to reach MiniMoth API.',
    });
  }
});

app.post('/api/master/api-config/send-test-otp', requireAuth, requireRoles('master_admin'), async (req, res) => {
  try {
    const staffId = req.user.staff_id || 'master';
    const lastTs = adminTestOtpCooldowns.get(staffId) || 0;
    const elapsed = Date.now() - lastTs;
    if (elapsed < 60000) {
      const waitSec = Math.max(1, Math.ceil((60000 - elapsed) / 1000));
      return res.status(429).json({
        error: `Please wait ${waitSec} seconds before sending another test OTP.`,
        code: 'TEST_OTP_COOLDOWN',
        resend_after_seconds: waitSec,
      });
    }
    const mobile = normalizeIndianMobile10(req.body?.mobile_number);
    if (!isMiniMothConfigured()) {
      return res.status(503).json({
        error: 'MINIMOTH_API_KEY is not configured in server environment variables.',
        code: 'MINIMOTH_NOT_CONFIGURED',
      });
    }
    const sent = await sendMiniMothOtp(mobile);
    adminTestOtpCooldowns.set(staffId, Date.now());
    await logAudit(req, 'ADMIN_TEST_OTP_SENT', 'api_config', null, {
      provider: 'minimoth',
      delivery_channel: sent.channel,
      mobile_last4: mobile.slice(-4),
    });
    return res.json({
      success: true,
      provider: 'minimoth',
      otp_id: sent.otpId || null,
      delivery_channel: sent.channel,
      expires_in_seconds: sent.expiresInSeconds,
      message: `Test OTP dispatched via ${sent.channel} to ******${mobile.slice(-4)}.`,
    });
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    return res.status(500).json({ error: err.message || 'Unable to send test OTP.' });
  }
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 9: FARMER SELF-SERVICE (PASSBOOK, QR ID, BILL VERIFY, CERTS, WA)
// ═══════════════════════════════════════════════════════════════════════════

function sha256Hex(val) {
  return crypto.createHash('sha256').update(String(val)).digest('hex');
}

function maskMobile(mobile) {
  const digits = String(mobile || '').replace(/\D/g, '');
  if (digits.length < 4) return '••••';
  return `${'•'.repeat(Math.max(0, digits.length - 4))}${digits.slice(-4)}`;
}

async function logQrAudit(qrType, targetId, req, result, details = {}) {
  try {
    await backendDb.from('qr_access_audit_logs').insert({
      qr_type: qrType,
      target_id: targetId || null,
      actor_role: req?.user?.role || 'public',
      actor_id: req?.user?.staff_id || req?.user?.farmer_id || null,
      result,
      details,
    });
  } catch (_e) { /* non-blocking */ }
}

async function getOrIssueFarmerQrToken(farmerId, staffId = null) {
  const { data: existing } = await backendDb
    .from('farmer_qr_tokens')
    .select('*')
    .eq('farmer_id', farmerId)
    .eq('status', 'active')
    .order('created_at', { ascending: false })
    .limit(1)
    .maybeSingle();
  if (existing) return existing;

  const tokenValue = `SKF_${crypto.randomBytes(12).toString('base64url')}`;
  const { data, error } = await backendDb.from('farmer_qr_tokens').insert({
    farmer_id: farmerId,
    token_value: tokenValue,
    token_hash: sha256Hex(tokenValue),
    status: 'active',
    issued_by: staffId,
  }).select().single();
  if (error) throw error;
  return data;
}

async function getOrIssueBillVerifyToken(billId) {
  const { data: existing } = await backendDb
    .from('bill_verification_tokens')
    .select('*')
    .eq('bill_id', billId)
    .maybeSingle();
  if (existing) return existing;

  const code = `SKB-${crypto.randomBytes(6).toString('hex').toUpperCase()}`;
  const { data, error } = await backendDb.from('bill_verification_tokens').insert({
    bill_id: billId,
    verification_code: code,
    token_hash: sha256Hex(code),
    is_active: true,
  }).select().single();
  if (error) throw error;
  return data;
}

// 1. Farmer Digital Passbook (real backend ledger, date filter, statement modes, running balance)
app.get('/api/farmer/passbook', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    const farmerId = req.user.farmer_id;
    const range = resolveStatementRange({
      mode: req.query.mode || 'all',
      from: req.query.from,
      to: req.query.to,
    });
    const sortOrder = String(req.query.sort || 'asc').toLowerCase() === 'desc' ? 'desc' : 'asc';

    const payload = await loadRealPassbookPayload({
      farmerId,
      mode: range.mode,
      from: range.from,
      to: range.to,
      sortOrder,
      includeCorrections: true,
    });
    if (!payload) return res.status(404).json({ error: 'Farmer account not found.' });

    await logQrAudit('passbook', farmerId, req, 'success', {
      mode: range.mode,
      from: range.from,
      to: range.to,
      count: payload.transactions.length,
    });

    res.json(payload);
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 2. Farmer QR Digital ID (opaque token only, masked mobile)
app.get('/api/farmer/qr-id', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    const { data: farmer } = await backendDb.from('farmers').select('id, farmer_code, full_name, mobile_number, village, district, is_active').eq('id', req.user.farmer_id).single();
    if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });
    const tk = await getOrIssueFarmerQrToken(farmer.id);
    res.json({
      farmer_id: farmer.id,
      farmer_code: farmer.farmer_code,
      full_name: farmer.full_name,
      masked_mobile: maskMobile(farmer.mobile_number),
      village: farmer.village || '',
      district: farmer.district || '',
      is_active: farmer.is_active,
      qr_token: tk.token_value,
      qr_status: tk.status,
      issued_at: tk.created_at,
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

app.post('/api/farmer/qr-id/regenerate', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    const farmerId = req.user.farmer_id;
    await backendDb.from('farmer_qr_tokens').update({ status: 'revoked', revoked_at: new Date().toISOString(), revoke_reason: 'Regenerated by farmer' }).eq('farmer_id', farmerId).eq('status', 'active');
    const tk = await getOrIssueFarmerQrToken(farmerId);
    await logQrAudit('farmer_id', farmerId, req, 'regenerated');
    await logAudit(req, 'FARMER_QR_REGENERATED', 'farmer', farmerId, { token_id: tk.id });
    res.json({ qr_token: tk.token_value, qr_status: tk.status, issued_at: tk.created_at });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 3. Authenticated Staff QR Scanner (strict role-based payload filtering!)
app.post('/api/staff/qr/scan-farmer', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff', 'field_officer'), async (req, res) => {
  try {
    const raw = String(req.body?.qr_token_or_code || '').trim();
    if (!raw) return res.status(400).json({ error: 'Scan a QR code or enter a Farmer ID.' });

    let farmer = null;
    if (raw.startsWith('SKF_')) {
      const { data: tk } = await backendDb.from('farmer_qr_tokens').select('*').eq('token_hash', sha256Hex(raw)).maybeSingle();
      if (!tk) {
        await logQrAudit('farmer_id', null, req, 'not_found', { mode: 'qr' });
        return res.status(404).json({ error: 'Invalid Farmer QR code.' });
      }
      if (tk.status !== 'active') {
        await logQrAudit('farmer_id', tk.farmer_id, req, 'revoked', { mode: 'qr' });
        return res.status(403).json({ error: 'This Farmer QR ID has been revoked. Please ask the farmer to regenerate their ID.' });
      }
      const { data: f } = await backendDb.from('farmers').select('*').eq('id', tk.farmer_id).maybeSingle();
      farmer = f;
    } else {
      const { data: f } = await backendDb.from('farmers').select('*').ilike('farmer_code', raw).maybeSingle();
      farmer = f;
    }

    if (!farmer) {
      await logQrAudit('farmer_id', null, req, 'not_found', { mode: 'manual' });
      return res.status(404).json({ error: 'No farmer account matched.' });
    }

    await logQrAudit('farmer_id', farmer.id, req, 'success', { role: req.user.role });
    const role = req.user.role;
    const canViewCredit = ['master_admin', 'branch_manager', 'billing_staff'].includes(role);
    const canViewBalance = ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'].includes(role);

    res.json({
      farmer_id: farmer.id,
      farmer_code: farmer.farmer_code,
      full_name: farmer.full_name,
      masked_mobile: maskMobile(farmer.mobile_number),
      village: farmer.village || '',
      district: farmer.district || '',
      is_active: farmer.is_active,
      outstanding_balance: canViewBalance ? Number(farmer.outstanding_balance || 0) : null,
      credit_limit: canViewCredit ? Number(farmer.credit_limit || 0) : null,
      available_credit: canViewCredit ? Math.max(0, Number(farmer.credit_limit || 0) - Number(farmer.outstanding_balance || 0)) : null,
      credit_status: canViewCredit ? farmer.credit_status : null,
      can_create_bill: ['master_admin', 'branch_manager', 'billing_staff'].includes(role),
      can_record_payment: ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'].includes(role),
      can_view_visits: ['master_admin', 'branch_manager', 'field_officer'].includes(role),
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 4. Bill QR Verification (strictly limited public validity check — ZERO PII exposed!)
app.get('/api/farmer/bills/:id/verify-token', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data: bill } = await backendDb.from('bills').select('id, farmer_id').eq('id', req.params.id).maybeSingle();
  if (!bill || bill.farmer_id !== req.user.farmer_id) return res.status(404).json({ error: 'Bill not found.' });
  const tk = await getOrIssueBillVerifyToken(bill.id);
  res.json({ verification_code: tk.verification_code, is_active: tk.is_active });
});

app.get('/api/admin/bills/:id/verify-token', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  const { data: bill } = await backendDb.from('bills').select('id').eq('id', req.params.id).maybeSingle();
  if (!bill) return res.status(404).json({ error: 'Bill not found.' });
  const tk = await getOrIssueBillVerifyToken(bill.id);
  res.json({ verification_code: tk.verification_code, is_active: tk.is_active });
});

app.get('/api/public/verify-bill/:code', async (req, res) => {
  try {
    const code = String(req.params.code || '').trim().toUpperCase();
    if (!code) return res.status(400).json({ verification_status: 'INVOICE_NOT_FOUND', message: 'Missing verification code' });

    const { data: tk, error } = await backendDb.from('bill_verification_tokens').select('*').eq('verification_code', code).maybeSingle();
    if (error) return res.status(503).json({ verification_status: 'VERIFICATION_UNAVAILABLE', message: 'Unable to verify invoice right now' });
    if (!tk || !tk.is_active) {
      await logQrAudit('bill_verify', null, req, 'not_found', { code });
      return res.json({ verification_status: 'INVOICE_NOT_FOUND', business_name: 'SRI KUMARAN AGRO SERVICE', bill_number: '—', bill_date: '', bill_total: null, payment_status: '' });
    }

    const { data: bill } = await backendDb.from('bills').select('id, bill_number, bill_date, total_amount, status, is_cancelled').eq('id', tk.bill_id).maybeSingle();
    if (!bill) {
      await logQrAudit('bill_verify', tk.bill_id, req, 'not_found', { code });
      return res.json({ verification_status: 'INVOICE_NOT_FOUND', business_name: 'SRI KUMARAN AGRO SERVICE', bill_number: '—', bill_date: '', bill_total: null, payment_status: '' });
    }

    await backendDb.from('bill_verification_tokens').update({ scan_count: Number(tk.scan_count || 0) + 1, last_scanned_at: new Date().toISOString() }).eq('id', tk.id);
    await logQrAudit('bill_verify', bill.id, req, 'success', { bill_number: bill.bill_number });

    const { data: biz } = await backendDb.from('business_settings').select('business_name').eq('id', 1).maybeSingle();
    res.json({
      verification_status: bill.is_cancelled ? 'CANCELLED_INVOICE' : 'VALID_INVOICE',
      business_name: biz?.business_name || 'SRI KUMARAN AGRO SERVICE',
      bill_number: bill.bill_number,
      bill_date: String(bill.bill_date || '').slice(0, 10),
      bill_total: Number(bill.total_amount || 0),
      payment_status: bill.is_cancelled ? 'cancelled' : (bill.status || 'recorded'),
    });
  } catch (_err) {
    res.status(503).json({ verification_status: 'VERIFICATION_UNAVAILABLE', message: 'Verification service temporarily unavailable.' });
  }
});

// 5. Account Balance Certificates (actual backend records, optional approval workflow)
app.get('/api/farmer/certificates', requireAuth, requireRoles('farmer'), async (req, res) => {
  const [{ data: items }, { data: biz }] = await Promise.all([
    backendDb.from('account_certificates').select('*').eq('farmer_id', req.user.farmer_id).order('created_at', { ascending: false }),
    backendDb.from('business_settings').select('business_name, address, phone, certificate_signatory_name, certificate_signatory_title').eq('id', 1).maybeSingle(),
  ]);
  res.json({
    items: items || [],
    business_name: biz?.business_name || 'SRI KUMARAN AGRO SERVICE',
    business_address: biz?.address || '',
    business_phone: biz?.phone || '',
    signatory_name: biz?.certificate_signatory_name || 'Authorized Signatory',
    signatory_title: biz?.certificate_signatory_title || 'Sri Kumaran Agro Service',
  });
});

app.post('/api/farmer/certificates', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    const farmerId = req.user.farmer_id;
    const asOfDate = /^\d{4}-\d{2}-\d{2}$/.test(req.body?.as_of_date || '') ? req.body.as_of_date : new Date().toISOString().slice(0, 10);
    const periodFrom = /^\d{4}-\d{2}-\d{2}$/.test(req.body?.period_from || '') ? req.body.period_from : null;

    const { data: farmer } = await backendDb
      .from('farmers')
      .select('id, farmer_code, full_name, opening_balance, outstanding_balance, approval_status, is_approved')
      .eq('id', farmerId)
      .single();
    if (!farmer) return res.status(404).json({ error: 'Farmer account not found.' });
    if (!isFarmerAdminApproved(farmer)) {
      return res.status(403).json({
        error: 'Admin verification is required before requesting official account certificates.',
        code: 'ADMIN_APPROVAL_REQUIRED',
      });
    }

    const [{ data: ledger }, { data: biz }] = await Promise.all([
      backendDb.from('account_ledger').select('txn_date, debit_amount, credit_amount, entry_type').eq('farmer_id', farmerId).lte('txn_date', asOfDate).order('txn_date', { ascending: true }),
      backendDb.from('business_settings').select('certificate_require_approval').eq('id', 1).maybeSingle(),
    ]);

    let opening = Number(farmer.opening_balance || 0);
    let purchases = 0;
    let payments = 0;
    let closing = opening;
    (ledger || []).forEach((r) => {
      const d = String(r.txn_date || '').slice(0, 10);
      const deb = Number(r.debit_amount || 0);
      const cr = Number(r.credit_amount || 0);
      if (periodFrom && d < periodFrom) {
        opening += deb - cr;
      } else {
        purchases += deb;
        payments += cr;
      }
      closing += deb - cr;
    });

    const ref = `SKAS-CERT-${Date.now().toString().slice(-6)}`;
    const status = biz?.certificate_require_approval === false ? 'approved' : 'pending';
    const { data: cert, error } = await backendDb.from('account_certificates').insert({
      certificate_ref: ref,
      farmer_id: farmerId,
      period_from: periodFrom,
      period_to: asOfDate,
      as_of_date: asOfDate,
      opening_balance: Number(opening.toFixed(2)),
      total_purchases: Number(purchases.toFixed(2)),
      total_payments: Number(payments.toFixed(2)),
      closing_balance: Number(closing.toFixed(2)),
      status,
      requested_by_role: 'farmer',
      approved_at: status === 'approved' ? new Date().toISOString() : null,
    }).select().single();
    if (error) return res.status(400).json({ error: error.message });

    await backendDb.from('certificate_approval_history').insert({
      certificate_id: cert.id,
      action: status === 'approved' ? 'approved' : 'requested',
      actor_role: 'farmer',
      actor_id: farmerId,
      notes: `Balance as of ${asOfDate}`,
    });
    await logQrAudit('certificate', cert.id, req, 'success', { ref, status });
    res.status(201).json(cert);
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 6. One-Tap WhatsApp Support Config (safe subset only — NO API tokens!)
app.get('/api/farmer/support-config', requireAuth, requireRoles('farmer'), async (_req, res) => {
  const { data: biz } = await backendDb.from('business_settings')
    .select('business_name, whatsapp_support_number, phone, whatsapp_support_message, whatsapp_support_hours, whatsapp_include_farmer_id')
    .eq('id', 1)
    .maybeSingle();
  res.json({
    business_name: biz?.business_name || 'SRI KUMARAN AGRO SERVICE',
    whatsapp_support_number: biz?.whatsapp_support_number || biz?.phone || '',
    whatsapp_support_message: biz?.whatsapp_support_message || 'Hello Sri Kumaran Agro Service, I need assistance with my farmer account. My Farmer ID is {FARMER_ID}.',
    whatsapp_support_hours: biz?.whatsapp_support_hours || 'Mon–Sat, 8:00 AM – 8:00 PM',
    whatsapp_include_farmer_id: biz?.whatsapp_include_farmer_id !== false,
  });
});

// 7. Admin Phase 9 Controls (QR management, Bill Verify Logs, Cert Approvals, Support Config, Audit)
app.get('/api/admin/phase9/overview', requireAuth, requireRoles('master_admin', 'branch_manager'), async (_req, res) => {
  const [
    { data: qrTokens },
    { data: billTokens },
    { data: certs },
    { data: qrLogs },
    { data: biz },
  ] = await Promise.all([
    backendDb.from('farmer_qr_tokens').select('id, farmer_id, status, revoke_reason, created_at, revoked_at, farmers(farmer_code, full_name)').order('created_at', { ascending: false }).limit(100),
    backendDb.from('bill_verification_tokens').select('id, bill_id, verification_code, scan_count, last_scanned_at, bills(bill_number, bill_date, is_cancelled)').order('created_at', { ascending: false }).limit(100),
    backendDb.from('account_certificates').select('*, farmers(farmer_code, full_name)').order('created_at', { ascending: false }).limit(100),
    backendDb.from('qr_access_audit_logs').select('*').order('created_at', { ascending: false }).limit(100),
    backendDb.from('business_settings').select('whatsapp_support_number, whatsapp_support_message, whatsapp_support_hours, whatsapp_include_farmer_id, certificate_signatory_name, certificate_signatory_title, certificate_require_approval').eq('id', 1).maybeSingle(),
  ]);

  res.json({
    qr_tokens: (qrTokens || []).map((t) => ({
      id: t.id, farmer_id: t.farmer_id, farmer_code: t.farmers?.farmer_code || '', farmer_name: t.farmers?.full_name || '',
      status: t.status, revoke_reason: t.revoke_reason || '', created_at: t.created_at,
    })),
    bill_verifications: (billTokens || []).map((b) => ({
      id: b.id, bill_id: b.bill_id, verification_code: b.verification_code,
      bill_number: b.bills?.bill_number || '', bill_date: b.bills?.bill_date || '',
      is_cancelled: Boolean(b.bills?.is_cancelled), scan_count: Number(b.scan_count || 0), last_scanned_at: b.last_scanned_at,
    })),
    certificates: (certs || []).map((c) => ({ ...c, farmer_code: c.farmers?.farmer_code || '', farmer_name: c.farmers?.full_name || '' })),
    audit_logs: qrLogs || [],
    support_config: biz || {},
  });
});

app.post('/api/admin/farmers/:id/qr/revoke', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const reason = String(req.body?.reason || 'Revoked by Admin').trim();
  await backendDb.from('farmer_qr_tokens').update({ status: 'revoked', revoked_by: req.user.staff_id, revoke_reason: reason, revoked_at: new Date().toISOString() }).eq('farmer_id', req.params.id).eq('status', 'active');
  await logQrAudit('farmer_id', req.params.id, req, 'revoked', { reason });
  await logAudit(req, 'FARMER_QR_REVOKED', 'farmer', req.params.id, {}, reason);
  res.json({ success: true });
});

app.post('/api/admin/farmers/:id/qr/regenerate', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  await backendDb.from('farmer_qr_tokens').update({ status: 'revoked', revoked_by: req.user.staff_id, revoke_reason: 'Regenerated by Admin', revoked_at: new Date().toISOString() }).eq('farmer_id', req.params.id).eq('status', 'active');
  const tk = await getOrIssueFarmerQrToken(req.params.id, req.user.staff_id);
  await logQrAudit('farmer_id', req.params.id, req, 'regenerated');
  await logAudit(req, 'FARMER_QR_REGENERATED', 'farmer', req.params.id, { token_id: tk.id });
  res.json({ success: true, status: tk.status });
});

app.patch('/api/admin/certificates/:id', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const status = req.body?.status === 'approved' ? 'approved' : 'rejected';
  const notes = String(req.body?.notes || '').trim();
  const { data, error } = await backendDb.from('account_certificates').update({
    status, approved_by: req.user.staff_id, approval_notes: notes, approved_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });

  await backendDb.from('certificate_approval_history').insert({
    certificate_id: data.id, action: status, actor_role: req.user.role, actor_id: req.user.staff_id, notes,
  });
  await logAudit(req, `CERTIFICATE_${status.toUpperCase()}`, 'certificate', data.id, { ref: data.certificate_ref }, notes);
  await backendDb.from('notifications').insert({
    farmer_id: data.farmer_id,
    title: `Balance Certificate ${status === 'approved' ? 'Approved' : 'Rejected'}`,
    message: `Certificate ${data.certificate_ref} is now ${status}. ${notes}`,
    category: 'certificate',
  });
  res.json(data);
});

app.put('/api/admin/support-settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const updates = {
    id: 1,
    whatsapp_support_number: String(b.whatsapp_support_number || '').trim(),
    whatsapp_support_message: String(b.whatsapp_support_message || '').trim(),
    whatsapp_support_hours: String(b.whatsapp_support_hours || '').trim(),
    whatsapp_include_farmer_id: b.whatsapp_include_farmer_id !== false,
    certificate_signatory_name: String(b.certificate_signatory_name || 'Authorized Signatory').trim(),
    certificate_signatory_title: String(b.certificate_signatory_title || 'Sri Kumaran Agro Service').trim(),
    certificate_require_approval: b.certificate_require_approval !== false,
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await backendDb.from('business_settings').upsert(updates).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'SUPPORT_SETTINGS_UPDATED', 'settings', null, { whatsapp_include_farmer_id: updates.whatsapp_include_farmer_id, certificate_require_approval: updates.certificate_require_approval });
  res.json(data);
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 11: PUSH NOTIFICATIONS, OFFLINE BILL SYNC, PAYMENT INTENTS & PWA META
// ═══════════════════════════════════════════════════════════════════════════

async function isCategoryEnabled(eventType) {
  try {
    const { data } = await backendDb
      .from('notification_category_settings')
      .select('is_enabled, push_enabled, is_transactional')
      .eq('category_key', eventType)
      .maybeSingle();
    if (!data) return { inApp: true, push: true };
    return { inApp: data.is_enabled !== false, push: data.is_enabled !== false && data.push_enabled !== false };
  } catch {
    return { inApp: true, push: true };
  }
}

async function isFarmerPrefAllowed(farmerId, eventType) {
  try {
    const { data: prefs } = await backendDb.from('farmer_notification_preferences').select('*').eq('farmer_id', farmerId).maybeSingle();
    if (!prefs) return { allowed: true, pushAllowed: true };
    const pushAllowed = prefs.push_enabled !== false;
    if ((eventType === 'new_offer' || eventType === 'seasonal_offer') && (prefs.offers_enabled === false || prefs.promotional_enabled === false)) {
      return { allowed: false, pushAllowed: false };
    }
    if (eventType === 'shop_announcement' && prefs.announcement_alerts_enabled === false) {
      return { allowed: false, pushAllowed: false };
    }
    if (eventType === 'statement_available' && prefs.statement_alerts_enabled === false) {
      return { allowed: false, pushAllowed: false };
    }
    if (eventType.startsWith('field_visit_') && prefs.field_visit_alerts_enabled === false) {
      return { allowed: false, pushAllowed: false };
    }
    if ((eventType === 'credit_due' || eventType === 'payment_reminder') && prefs.credit_reminders_enabled === false) {
      return { allowed: false, pushAllowed: false };
    }
    return { allowed: true, pushAllowed };
  } catch {
    return { allowed: true, pushAllowed: true };
  }
}

async function dispatchPushToFarmerDevices({ notification, farmerId, campaignId = null }) {
  const result = { sent: 0, failed: 0, skipped: 0, invalidTokens: 0 };
  if (!notification || !farmerId) return result;

  const { data: subs } = await backendDb
    .from('push_subscriptions')
    .select('*')
    .eq('farmer_id', farmerId)
    .eq('is_active', true)
    .eq('channel', 'fcm_android');

  const devices = subs || [];
  if (!devices.length) {
    result.skipped = 1;
    await safeDb(backendDb.from('notification_delivery_logs').insert({
      notification_id: notification.id,
      farmer_id: farmerId,
      campaign_id: campaignId,
      event_type: notification.event_type || 'general',
      provider: 'in_app',
      status: 'skipped',
      attempt_count: 1,
      error_code: 'NO_ACTIVE_DEVICE',
      error_message: 'Saved in Notification Center; no active Android push token registered.',
      last_attempt_at: new Date().toISOString(),
    }));
    return result;
  }

  for (const dev of devices) {
    const token = dev.device_token || dev.endpoint;
    const fcmRes = await sendFcmMessage({
      deviceToken: token,
      title: notification.title,
      body: notification.message,
      eventType: notification.event_type || 'general',
      priority: notification.priority || 'normal',
      imageUrl: notification.image_url || null,
      data: {
        notification_id: notification.id,
        category: notification.category || 'general',
        target_type: notification.target_type || '',
        target_id: notification.target_id || '',
        action_label: notification.action_label || '',
        image_url: notification.image_url || '',
      },
    });

    const nowIso = new Date().toISOString();
    if (fcmRes.ok) {
      result.sent += 1;
      await safeDb(backendDb.from('push_subscriptions').update({
        last_success_at: nowIso,
        failure_count: 0,
        invalidated_reason: null,
        updated_at: nowIso,
      }).eq('id', dev.id));
      await safeDb(backendDb.from('notification_delivery_logs').insert({
        notification_id: notification.id,
        farmer_id: farmerId,
        subscription_id: dev.id,
        campaign_id: campaignId,
        event_type: notification.event_type || 'general',
        provider: 'fcm_android',
        status: 'sent',
        attempt_count: 1,
        provider_message_id: fcmRes.messageId || null,
        last_attempt_at: nowIso,
        delivered_at: nowIso,
      }));
    } else if (fcmRes.invalidToken) {
      result.invalidTokens += 1;
      result.failed += 1;
      await safeDb(backendDb.from('push_subscriptions').update({
        is_active: false,
        last_failure_at: nowIso,
        failure_count: Number(dev.failure_count || 0) + 1,
        invalidated_reason: fcmRes.errorCode || 'INVALID_TOKEN',
        updated_at: nowIso,
      }).eq('id', dev.id));
      await safeDb(backendDb.from('notification_delivery_logs').insert({
        notification_id: notification.id,
        farmer_id: farmerId,
        subscription_id: dev.id,
        campaign_id: campaignId,
        event_type: notification.event_type || 'general',
        provider: 'fcm_android',
        status: 'invalid_token',
        attempt_count: 1,
        error_code: fcmRes.errorCode || 'INVALID_TOKEN',
        error_message: fcmRes.errorMessage || 'Device token deactivated.',
        last_attempt_at: nowIso,
      }));
    } else {
      result.failed += 1;
      await safeDb(backendDb.from('push_subscriptions').update({
        last_failure_at: nowIso,
        failure_count: Number(dev.failure_count || 0) + 1,
        updated_at: nowIso,
      }).eq('id', dev.id));
      await safeDb(backendDb.from('notification_delivery_logs').insert({
        notification_id: notification.id,
        farmer_id: farmerId,
        subscription_id: dev.id,
        campaign_id: campaignId,
        event_type: notification.event_type || 'general',
        provider: 'fcm_android',
        status: fcmRes.notConfigured ? 'skipped' : 'failed',
        attempt_count: 1,
        error_code: fcmRes.errorCode || 'SEND_ERROR',
        error_message: fcmRes.errorMessage || 'Push dispatch failed.',
        next_retry_at: fcmRes.notConfigured ? null : computeNextRetryIso(1),
        last_attempt_at: nowIso,
      }));
    }
  }
  return result;
}

async function createNotificationDeduped({
  farmerId,
  title,
  message,
  category = 'general',
  eventType = 'general',
  dedupKey = null,
  targetType = null,
  targetId = null,
  actionLabel = null,
  imageUrl = null,
  attachmentUrl = null,
  metadata = {},
  priority = 'normal',
  language = 'en',
  sentBy = null,
  senderName = 'Sri Kumaran Agro Service',
  campaignId = null,
  sendPush = true,
}) {
  try {
    if (!farmerId || !title) return null;
    if (dedupKey) {
      const { data: existing } = await backendDb.from('notifications').select('id').eq('dedup_key', dedupKey).maybeSingle();
      if (existing) return null;
    }
    const catCfg = await isCategoryEnabled(eventType);
    if (!catCfg.inApp) return null;
    const prefCfg = await isFarmerPrefAllowed(farmerId, eventType);
    if (!prefCfg.allowed) return null;

    const safeLang = language === 'ta' ? 'ta' : 'en';
    const { data, error } = await backendDb.from('notifications').insert({
      farmer_id: farmerId,
      title: String(title).slice(0, 140),
      message: String(message || '').slice(0, 1000),
      category,
      event_type: eventType,
      dedup_key: dedupKey || null,
      target_type: targetType || null,
      target_id: targetId || null,
      action_label: actionLabel || null,
      image_url: sanitizeHttpsUrl(imageUrl),
      attachment_url: sanitizeHttpsUrl(attachmentUrl),
      metadata: metadata || {},
      priority: normalizePriority(priority),
      language: safeLang,
      sent_by: sentBy || null,
      sender_name: String(senderName || 'Sri Kumaran Agro Service').slice(0, 80),
      campaign_id: campaignId || null,
    }).select().single();
    if (error || !data) return null;

    if (sendPush && catCfg.push && prefCfg.pushAllowed) {
      await dispatchPushToFarmerDevices({ notification: data, farmerId, campaignId });
    }
    return data;
  } catch (_err) {
    return null;
  }
}

async function emitFarmerNotification(params) {
  return createNotificationDeduped(params);
}

async function resolveLanguageForFarmer(farmerId, languageOverride = null) {
  if (languageOverride === 'en' || languageOverride === 'ta') return languageOverride;
  const { data } = await backendDb.from('farmers').select('preferred_language').eq('id', farmerId).maybeSingle();
  return resolveFarmerLanguage('preferred', data?.preferred_language || 'en');
}

async function dispatchEventNotification({
  farmerId,
  farmerName = 'Farmer',
  eventType,
  details = {},
  dedupKey = null,
  campaignId = null,
  language = null,
  sentBy = null,
  senderName = 'Sri Kumaran Agro Service',
}) {
  const resolvedLang = await resolveLanguageForFarmer(farmerId, language);
  const rendered = buildEventNotification({ eventType, farmerName, details, language: resolvedLang });
  return createNotificationDeduped({
    farmerId,
    title: rendered.title,
    message: rendered.message,
    category: rendered.category,
    eventType: rendered.eventType,
    dedupKey,
    targetType: rendered.targetType,
    targetId: rendered.targetId,
    actionLabel: rendered.actionLabel,
    imageUrl: rendered.imageUrl || null,
    attachmentUrl: rendered.attachmentUrl || null,
    metadata: rendered.metadata || {},
    priority: rendered.priority || 'normal',
    language: rendered.language || resolvedLang,
    sentBy,
    senderName,
    campaignId,
  });
}

async function dispatchBillCreatedNotifications({
  farmerId,
  farmerName,
  billId,
  billNumber,
  billTotal,
  paidAmount,
  balanceDue,
  previousBalance = 0,
  newOutstanding = null,
  items = [],
  billDate,
}) {
  const productSummary = (Array.isArray(items) ? items : [])
    .slice(0, 4)
    .map((it) => `${it.product_name || 'Item'} x ${Number(it.quantity || 1)}`)
    .join(', ');
  const resolvedOutstanding = newOutstanding !== null ? Number(newOutstanding) : Number(balanceDue);
  const common = {
    farmerId,
    billId,
    billNumber,
    billAmount: billTotal,
    paidAmount,
    outstandingAmount: resolvedOutstanding,
    previousBalance,
    date: billDate,
    productSummary,
    items,
  };
  await dispatchEventNotification({ farmerId, farmerName, eventType: 'new_purchase', details: common, dedupKey: `bill_purchase_${billId}` });
  await dispatchEventNotification({ farmerId, farmerName, eventType: 'bill_generated', details: common, dedupKey: `bill_gen_${billId}` });
  if (Number(balanceDue) > 0.01) {
    await dispatchEventNotification({ farmerId, farmerName, eventType: 'credit_balance_increased', details: common, dedupKey: `bill_credit_inc_${billId}` });
  }
}

async function runNotificationCampaign({
  campaignIdExisting = null,
  campaignType,
  title,
  message,
  category = 'announcement',
  eventType = 'shop_announcement',
  offerId = null,
  productCategory = '',
  discountLabel = '',
  validUntil = null,
  imageUrl = null,
  attachmentUrl = null,
  targetType = null,
  targetId = null,
  targetScope = 'all',
  targetValues = [],
  targetFarmers = [],
  languageMode = 'preferred',
  priority = 'normal',
  createdBy = null,
  senderName = 'Sri Kumaran Agro Service',
  detailsExtra = {},
}) {
  const safeImage = sanitizeHttpsUrl(imageUrl);
  const safeAttachment = sanitizeHttpsUrl(attachmentUrl);
  const safePriority = normalizePriority(priority);
  const campaignKey = makeCampaignDedupKey(campaignType);
  let camp = null;
  if (campaignIdExisting) {
    const { data } = await safeDb(backendDb
      .from('notification_campaigns')
      .update({ status: 'processing', target_count: targetFarmers.length })
      .eq('id', campaignIdExisting)
      .select()
      .single(), { data: null, error: null });
    camp = data;
  } else {
    const { data } = await safeDb(backendDb.from('notification_campaigns').insert({
      campaign_type: campaignType,
      title: String(title).slice(0, 140),
      message: String(message).slice(0, 1000),
      category,
      offer_id: offerId || null,
      product_category: productCategory,
      discount_label: discountLabel,
      valid_until: validUntil || null,
      image_url: safeImage,
      attachment_url: safeAttachment,
      target_type: targetType || null,
      target_id: targetId || null,
      action_label: eventType.includes('offer') ? 'View Offer' : 'Open App',
      target_scope: targetScope,
      target_values: targetValues,
      target_count: targetFarmers.length,
      language_mode: ['en', 'ta', 'preferred'].includes(languageMode) ? languageMode : 'preferred',
      priority: safePriority,
      sender_name: String(senderName || 'Sri Kumaran Agro Service').slice(0, 80),
      status: 'processing',
      idempotency_key: campaignKey,
      created_by: createdBy || null,
    }).select().single(), { data: null, error: null });
    camp = data;
  }

  let sentCount = 0;
  let failedCount = 0;
  let skippedCount = 0;

  for (const farmer of targetFarmers) {
    const lang = resolveFarmerLanguage(languageMode, farmer.preferred_language || 'en');
    const rendered = buildEventNotification({
      eventType,
      farmerName: farmer.full_name || 'Farmer',
      language: lang,
      details: {
        farmerId: farmer.id,
        offerId,
        offerTitle: detailsExtra.offerTitle || title,
        description: detailsExtra.description || message,
        productCategory,
        discountLabel,
        validUntil,
        imageUrl: safeImage,
        attachmentUrl: safeAttachment,
        targetType: targetType || undefined,
        targetId: targetId || undefined,
        priority: safePriority,
        category,
        title,
        message,
      },
    });
    const inserted = await createNotificationDeduped({
      farmerId: farmer.id,
      title: rendered.title,
      message: rendered.message,
      category: rendered.category,
      eventType: rendered.eventType,
      dedupKey: `${campaignKey}_${farmer.id}`,
      targetType: rendered.targetType,
      targetId: rendered.targetId,
      actionLabel: rendered.actionLabel,
      imageUrl: rendered.imageUrl || safeImage,
      attachmentUrl: rendered.attachmentUrl || safeAttachment,
      metadata: rendered.metadata || {},
      priority: rendered.priority || safePriority,
      language: lang,
      sentBy: createdBy,
      senderName,
      campaignId: camp?.id || null,
      sendPush: true,
    });
    if (inserted) sentCount += 1;
    else skippedCount += 1;
  }

  if (camp?.id) {
    await safeDb(backendDb.from('notification_campaigns').update({
      sent_count: sentCount,
      failed_count: failedCount,
      skipped_count: skippedCount,
      status: failedCount > 0 ? (sentCount > 0 ? 'partial' : 'failed') : 'completed',
      completed_at: new Date().toISOString(),
    }).eq('id', camp.id));
  }
  return { campaign: camp, target_count: targetFarmers.length, sent_count: sentCount, failed_count: failedCount, skipped_count: skippedCount };
}

// 1. PWA / App Update metadata (no secrets exposed)
app.get('/api/pwa/version', (_req, res) => {
  const pushStatus = getPushProviderStatus();
  res.json({
    app_name: 'Sri Kumaran Agro Service',
    short_name: 'Sri Kumaran Agro',
    version: readEnv('PWA_APP_VERSION') || '1.1.0',
    web_push_public_key: readEnv('VAPID_PUBLIC_KEY') || '',
    push_provider: pushStatus.fcm_configured ? 'fcm_http_v1' : (pushStatus.web_push_configured ? 'web_push_vapid' : 'in_app_polling'),
    fcm_configured: pushStatus.fcm_configured,
  });
});

// 2. Paginated Notification History, Category Filter & Preferences
app.get('/api/farmer/notifications/paged', requireAuth, requireRoles('farmer'), async (req, res) => {
  const page = Math.max(1, Number(req.query.page || 1));
  const limit = Math.min(50, Math.max(1, Number(req.query.limit || 20)));
  const category = String(req.query.category || '').trim().toLowerCase();
  const from = (page - 1) * limit;
  const to = from + limit - 1;

  let query = backendDb
    .from('notifications')
    .select('*', { count: 'exact' })
    .eq('farmer_id', req.user.farmer_id)
    .order('created_at', { ascending: false })
    .range(from, to);

  if (category && category !== 'all') {
    query = query.eq('category', category);
  }
  const { data, error, count } = await query;
  if (error) return res.status(400).json({ error: error.message });

  const items = (data || []).filter((n) => n.deleted_by_farmer !== true);
  const { data: unreadRows } = await backendDb
    .from('notifications')
    .select('id, deleted_by_farmer')
    .eq('farmer_id', req.user.farmer_id)
    .eq('is_read', false);
  const unreadCount = (unreadRows || []).filter((r) => r.deleted_by_farmer !== true).length;

  res.json({
    items,
    page,
    limit,
    total: count || items.length,
    unread_count: unreadCount,
    has_more: (to + 1) < (count || 0),
  });
});

app.post('/api/farmer/notifications/read-all', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { error } = await backendDb
    .from('notifications')
    .update({ is_read: true, read_at: new Date().toISOString() })
    .eq('farmer_id', req.user.farmer_id)
    .eq('is_read', false);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ success: true });
});

app.delete('/api/farmer/notifications/:id', requireAuth, requireRoles('farmer'), async (req, res) => {
  const nowIso = new Date().toISOString();
  const { error } = await backendDb
    .from('notifications')
    .update({ deleted_by_farmer: true, deleted_at: nowIso })
    .eq('id', req.params.id)
    .eq('farmer_id', req.user.farmer_id);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ success: true });
});

app.delete('/api/farmer/notifications', requireAuth, requireRoles('farmer'), async (req, res) => {
  const nowIso = new Date().toISOString();
  const { error } = await backendDb
    .from('notifications')
    .update({ deleted_by_farmer: true, deleted_at: nowIso })
    .eq('farmer_id', req.user.farmer_id);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ success: true });
});

app.get('/api/farmer/notification-prefs', requireAuth, requireRoles('farmer'), async (req, res) => {
  const [{ data }, { data: farmerRow }] = await Promise.all([
    backendDb.from('farmer_notification_preferences').select('*').eq('farmer_id', req.user.farmer_id).maybeSingle(),
    backendDb.from('farmers').select('preferred_language').eq('id', req.user.farmer_id).maybeSingle(),
  ]);
  res.json({
    ...(data || {
      farmer_id: req.user.farmer_id,
      promotional_enabled: true,
      advisory_enabled: true,
      offers_enabled: true,
      statement_alerts_enabled: true,
      push_enabled: true,
      field_visit_alerts_enabled: true,
      credit_reminders_enabled: true,
      announcement_alerts_enabled: true,
    }),
    preferred_language: farmerRow?.preferred_language === 'ta' ? 'ta' : 'en',
  });
});

app.put('/api/farmer/notification-prefs', requireAuth, requireRoles('farmer'), async (req, res) => {
  const b = req.body || {};
  const payload = {
    farmer_id: req.user.farmer_id,
    promotional_enabled: b.promotional_enabled !== false,
    advisory_enabled: b.advisory_enabled !== false,
    offers_enabled: b.offers_enabled !== false,
    statement_alerts_enabled: b.statement_alerts_enabled !== false,
    push_enabled: b.push_enabled !== false,
    field_visit_alerts_enabled: b.field_visit_alerts_enabled !== false,
    credit_reminders_enabled: b.credit_reminders_enabled !== false,
    announcement_alerts_enabled: b.announcement_alerts_enabled !== false,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await backendDb.from('farmer_notification_preferences').upsert(payload).select().single();
  if (error) return res.status(400).json({ error: error.message });
  let preferredLang = 'en';
  if (b.preferred_language === 'ta' || b.preferred_language === 'en') {
    preferredLang = b.preferred_language;
    await safeDb(backendDb.from('farmers').update({ preferred_language: preferredLang }).eq('id', req.user.farmer_id));
  }
  res.json({ ...data, preferred_language: preferredLang });
});

// 3. Push Device Token Registration (real Android FCM token or optional Web Push VAPID)
app.post('/api/push/subscribe', requireAuth, async (req, res) => {
  const b = req.body || {};
  const rawToken = String(b.device_token || b.endpoint || '').trim();
  if (!rawToken || rawToken.length < 8) {
    return res.status(400).json({ error: 'Valid device token or subscription endpoint is required.' });
  }
  const channel = ['fcm_android', 'android_local_sync', 'web_push'].includes(b.channel)
    ? b.channel
    : 'fcm_android';
  const nowIso = new Date().toISOString();
  const row = {
    farmer_id: req.user.role === 'farmer' ? req.user.farmer_id : null,
    staff_id: req.user.role !== 'farmer' ? req.user.staff_id : null,
    channel,
    endpoint: rawToken,
    device_token: channel === 'fcm_android' ? rawToken : null,
    platform: String(b.platform || (channel === 'web_push' ? 'web' : 'android')).slice(0, 24),
    app_version: String(b.app_version || '').slice(0, 32),
    p256dh: String(b.p256dh || ''),
    auth_key: String(b.auth_key || ''),
    device_label: String(b.device_label || 'Android Device').slice(0, 100),
    is_active: true,
    failure_count: 0,
    invalidated_reason: null,
    last_seen_at: nowIso,
    updated_at: nowIso,
  };
  const { data, error } = await backendDb
    .from('push_subscriptions')
    .upsert(row, { onConflict: 'endpoint' })
    .select('id, channel, platform, device_label, is_active, last_seen_at')
    .single();
  if (error) return res.status(400).json({ error: error.message });
  res.json({ ...data, fcm_configured: isFcmConfigured() });
});

app.post('/api/push/unsubscribe', requireAuth, async (req, res) => {
  const endpoint = String(req.body?.device_token || req.body?.endpoint || '').trim();
  if (!endpoint) return res.status(400).json({ error: 'device_token or endpoint is required.' });
  let q = backendDb.from('push_subscriptions').update({ is_active: false, updated_at: new Date().toISOString() }).eq('endpoint', endpoint);
  if (req.user.role === 'farmer') q = q.eq('farmer_id', req.user.farmer_id);
  else q = q.eq('staff_id', req.user.staff_id);
  await q;
  res.json({ success: true });
});

app.get('/api/farmer/push/devices', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await backendDb
    .from('push_subscriptions')
    .select('id, channel, platform, device_label, app_version, is_active, last_seen_at, last_success_at')
    .eq('farmer_id', req.user.farmer_id)
    .eq('is_active', true)
    .order('last_seen_at', { ascending: false });
  if (error) return res.status(400).json({ error: error.message });
  res.json({
    items: data || [],
    fcm_configured: isFcmConfigured(),
    provider_status: getPushProviderStatus(),
  });
});

// 4. Honest Farmer Payment Intents (NO fake payment verification!)
app.get('/api/farmer/payment-intents', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await backendDb
    .from('payment_intents')
    .select('id, intent_ref, amount, payment_mode, utr_reference, status, notes, created_at, verified_at')
    .eq('farmer_id', req.user.farmer_id)
    .order('created_at', { ascending: false })
    .limit(50);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/farmer/payment-intents', requireAuth, requireRoles('farmer'), async (req, res) => {
  const amount = Number(req.body?.amount || 0);
  const mode = String(req.body?.payment_mode || 'upi').toLowerCase();
  const utr = String(req.body?.utr_reference || '').trim().slice(0, 64);
  const notes = String(req.body?.notes || '').trim().slice(0, 240);
  if (!(amount > 0)) return res.status(400).json({ error: 'Enter a valid payment amount greater than ₹0.' });
  if (!['upi', 'bank_transfer', 'shop_cash', 'gateway'].includes(mode)) {
    return res.status(400).json({ error: 'Unsupported payment mode.' });
  }
  const refSuffix = `${Date.now().toString(36).toUpperCase()}-${crypto.randomBytes(3).toString('hex').toUpperCase()}`;
  const intentRef = `SKAS-PAY-${refSuffix}`;
  const { data, error } = await backendDb.from('payment_intents').insert({
    intent_ref: intentRef,
    farmer_id: req.user.farmer_id,
    amount: Math.round(amount * 100) / 100,
    payment_mode: mode,
    utr_reference: utr,
    status: 'pending_verification',
    notes,
  }).select('id, intent_ref, amount, payment_mode, utr_reference, status, notes, created_at, verified_at').single();
  if (error) return res.status(400).json({ error: error.message });

  await createNotificationDeduped({
    farmerId: req.user.farmer_id,
    title: 'Payment Request Submitted',
    message: `Reference ${intentRef} for ₹${data.amount.toFixed(2)} is pending shop/bank verification. Balance updates only after verification.`,
    category: 'payment',
    eventType: 'payment_intent_submitted',
    dedupKey: `pay_intent_${intentRef}`,
  });
  await logAudit(req, 'PAYMENT_INTENT_SUBMITTED', 'payment_intent', data.id, { intent_ref: intentRef, amount: data.amount, mode });
  res.status(201).json(data);
});

// 5. Offline Catalog Snapshot for Authorized Staff
app.get('/api/staff/offline-catalog', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (_req, res) => {
  const { data: products, error } = await backendDb
    .from('products')
    .select('id, name, brand, pack_size, selling_price, gst_percent, current_stock, hsn_code, tax_inclusive, is_gst_exempt, is_active')
    .eq('is_active', true)
    .order('name', { ascending: true })
    .limit(500);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ items: products || [], snapshot_at: new Date().toISOString() });
});

// 6. Controlled Offline Bill Draft Synchronization (strict idempotency & server-side authority)
app.post('/api/staff/offline-bills/sync', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  const drafts = Array.isArray(req.body?.drafts) ? req.body.drafts : [];
  if (drafts.length === 0) return res.json({ results: [] });
  if (drafts.length > 25) return res.status(400).json({ error: 'Sync at most 25 drafts per batch.' });

  const results = [];
  const todayIso = new Date().toISOString().slice(0, 10);

  for (const draft of drafts) {
    const idemKey = String(draft?.idempotency_key || '').trim();
    if (!idemKey) {
      results.push({ idempotency_key: '', status: 'rejected', error: 'Missing idempotency key.' });
      continue;
    }

    // 6a. Idempotency check (never create duplicate invoices)
    const { data: existingSync } = await backendDb.from('offline_bill_sync_queue').select('*').eq('idempotency_key', idemKey).maybeSingle();
    if (existingSync && existingSync.sync_status === 'synced') {
      results.push({
        idempotency_key: idemKey,
        status: 'duplicate',
        bill_id: existingSync.bill_id || '',
        bill_number: existingSync.bill_number || '',
        error: '',
      });
      continue;
    }

    try {
      const farmerIdRaw = String(draft.farmer_id || '').trim();
      const lines = Array.isArray(draft.items) ? draft.items : [];
      if (!farmerIdRaw || lines.length === 0) {
        throw new Error('Farmer and at least one product line are required.');
      }

      // Resolve farmer by UUID or code
      let farmer = null;
      const isUuid = /^[0-9a-f-]{36}$/i.test(farmerIdRaw);
      if (isUuid) {
        const { data } = await backendDb.from('farmers').select('*').eq('id', farmerIdRaw).maybeSingle();
        farmer = data;
      } else {
        const { data } = await backendDb.from('farmers').select('*').ilike('farmer_code', farmerIdRaw).maybeSingle();
        farmer = data;
      }
      if (!farmer || !farmer.is_active) throw new Error('Farmer account not found or inactive.');

      // Authoritative product, price, stock, and expiry validation from backend
      const validatedLines = [];
      let subtotal = 0;
      let totalGst = 0;
      let totalDiscount = 0;

      for (const line of lines) {
        const qty = Number(line.quantity || 0);
        if (!(qty > 0)) throw new Error(`Invalid quantity for ${line.product_name || 'item'}.`);
        if (!line.product_id) throw new Error('Offline sync requires catalog product selection.');

        const { data: prod } = await backendDb.from('products').select('*').eq('id', line.product_id).maybeSingle();
        if (!prod || !prod.is_active) throw new Error(`Product "${line.product_name || line.product_id}" is inactive or missing.`);
        if (Number(prod.current_stock || 0) < qty) {
          throw new Error(`Insufficient stock for "${prod.name}" (available: ${prod.current_stock}, requested: ${qty}).`);
        }

        // Block selling expired or recalled batches
        const { data: batches } = await backendDb
          .from('product_batches')
          .select('id, available_quantity, expiry_date, is_recalled')
          .eq('product_id', prod.id)
          .gt('available_quantity', 0);
        if (batches && batches.length > 0) {
          const validBatches = batches.filter((bt) => !bt.is_recalled && (!bt.expiry_date || String(bt.expiry_date).slice(0, 10) >= todayIso));
          const sellableQty = validBatches.reduce((sum, bt) => sum + Number(bt.available_quantity || 0), 0);
          if (sellableQty < qty) {
            throw new Error(`Sellable non-expired stock insufficient for "${prod.name}" (available: ${sellableQty}).`);
          }
        }

        const authPrice = Number(prod.selling_price || 0);
        const gstRate = prod.is_gst_exempt ? 0 : Number(prod.gst_percent || 0);
        const disc = Math.max(0, Number(line.discount_amount || 0));
        const base = qty * authPrice;
        const taxable = Math.max(0, base - disc);
        const gstAmt = Math.round(taxable * (gstRate / 100) * 100) / 100;
        const lineTotal = Math.round((taxable + gstAmt) * 100) / 100;

        subtotal += base;
        totalDiscount += disc;
        totalGst += gstAmt;
        validatedLines.push({
          product_id: prod.id,
          product_name: prod.name,
          brand: prod.brand || '',
          pack_size: prod.pack_size || '',
          quantity: qty,
          unit_price: authPrice,
          discount_amount: disc,
          gst_percent: gstRate,
          gst_amount: gstAmt,
          taxable_value: taxable,
          line_total: lineTotal,
        });
      }

      const grandTotal = Math.round((subtotal - totalDiscount + totalGst) * 100) / 100;
      const amountPaid = Math.max(0, Math.min(grandTotal, Number(draft.amount_paid || 0)));
      const balanceDue = Math.round((grandTotal - amountPaid) * 100) / 100;

      // Credit control enforcement (no unauthorized credit from offline drafts!)
      if (balanceDue > 0) {
        if (['on_hold', 'disabled'].includes(farmer.credit_status)) {
          throw new Error(`Farmer credit is ${farmer.credit_status}. Full payment required.`);
        }
        const projected = Number(farmer.outstanding_balance || 0) + balanceDue;
        if (projected > Number(farmer.credit_limit || 0)) {
          throw new Error(`Credit limit exceeded (limit: ₹${farmer.credit_limit}, projected due: ₹${projected.toFixed(2)}).`);
        }
      }

      const billNumber = `SKAS-OFF-${Date.now().toString(36).toUpperCase()}-${crypto.randomBytes(2).toString('hex').toUpperCase()}`;
      const status = balanceDue <= 0 ? 'paid' : (amountPaid > 0 ? 'partially_paid' : 'credit_outstanding');
      const { data: bill, error: billErr } = await backendDb.from('bills').insert({
        bill_number: billNumber,
        farmer_id: farmer.id,
        bill_date: new Date().toISOString(),
        subtotal,
        total_discount: totalDiscount,
        taxable_value: Math.max(0, subtotal - totalDiscount),
        total_gst: totalGst,
        total_amount: grandTotal,
        amount_paid: amountPaid,
        balance_due: balanceDue,
        status,
        payment_mode: String(draft.payment_mode || (balanceDue > 0 ? 'credit' : 'cash')),
        notes: `${draft.notes ? `${draft.notes} ` : ''}[Synced Offline Draft ${idemKey.slice(0, 8)}]`,
        created_by: req.user.staff_id,
      }).select().single();
      if (billErr) throw new Error(billErr.message);

      // Insert bill items & deduct stock strictly after bill confirmation
      await backendDb.from('bill_items').insert(validatedLines.map((vl) => ({ ...vl, bill_id: bill.id })));
      for (const vl of validatedLines) {
        const { data: curP } = await backendDb.from('products').select('current_stock').eq('id', vl.product_id).single();
        const nextStock = Math.max(0, Number(curP?.current_stock || 0) - vl.quantity);
        await backendDb.from('products').update({ current_stock: nextStock }).eq('id', vl.product_id);
        await safeDb(backendDb.from('stock_movements').insert({
          product_id: vl.product_id,
          movement_type: 'sale_out',
          reference_type: 'bill',
          reference_number: billNumber,
          bill_id: bill.id,
          quantity_delta: -vl.quantity,
          balance_after: nextStock,
          reason: `Offline sync sale ${billNumber}`,
          authorized_by: req.user.staff_id,
        }));
      }

      // Post ledger entry & update farmer totals
      const newPurchase = Math.round((Number(farmer.total_purchase || 0) + grandTotal) * 100) / 100;
      const newPaid = Math.round((Number(farmer.total_paid || 0) + amountPaid) * 100) / 100;
      const newOutstanding = Math.round((Number(farmer.outstanding_balance || 0) + balanceDue) * 100) / 100;
      await backendDb.from('account_ledger').insert({
        farmer_id: farmer.id,
        txn_date: new Date().toISOString(),
        entry_type: 'debit',
        reference_number: billNumber,
        bill_id: bill.id,
        description: `Offline synced invoice ${billNumber}`,
        debit_amount: grandTotal,
        credit_amount: 0,
        running_balance: Math.round((Number(farmer.outstanding_balance || 0) + grandTotal) * 100) / 100,
        created_by: req.user.staff_id,
      });
      if (amountPaid > 0) {
        await backendDb.from('account_ledger').insert({
          farmer_id: farmer.id,
          txn_date: new Date().toISOString(),
          entry_type: 'credit',
          reference_number: billNumber,
          bill_id: bill.id,
          description: `Upfront payment on offline invoice ${billNumber}`,
          debit_amount: 0,
          credit_amount: amountPaid,
          running_balance: newOutstanding,
          created_by: req.user.staff_id,
        });
      }
      await backendDb.from('farmers').update({
        total_purchase: newPurchase,
        total_paid: newPaid,
        outstanding_balance: newOutstanding,
      }).eq('id', farmer.id);

      // Issue Bill Verification QR token
      await getOrIssueBillVerifyToken(bill.id).catch(() => {});

      // Record sync completion (idempotency guard)
      await backendDb.from('offline_bill_sync_queue').upsert({
        idempotency_key: idemKey,
        staff_id: req.user.staff_id,
        farmer_id: farmer.id,
        sync_status: 'synced',
        bill_id: bill.id,
        bill_number: billNumber,
        payload: draft,
        error_message: '',
        created_offline_at: draft.created_offline_at || null,
        synced_at: new Date().toISOString(),
      }, { onConflict: 'idempotency_key' });

      await createNotificationDeduped({
        farmerId: farmer.id,
        title: `New Bill ${billNumber}`,
        message: `Bill for ₹${grandTotal.toFixed(2)} created (Paid ₹${amountPaid.toFixed(2)}, Due ₹${balanceDue.toFixed(2)}).`,
        category: 'bill',
        eventType: 'bill_created',
        dedupKey: `bill_created_${bill.id}`,
      });
      await logAudit(req, 'OFFLINE_BILL_SYNCED', 'bill', bill.id, { bill_number: billNumber, idempotency_key: idemKey, total: grandTotal });

      results.push({ idempotency_key: idemKey, status: 'synced', bill_id: bill.id, bill_number: billNumber, error: '' });
    } catch (err) {
      const msg = err?.message || 'Validation failed during offline sync.';
      results.push({ idempotency_key: idemKey, status: 'rejected', bill_id: '', bill_number: '', error: msg });
    }
  }

  res.json({ results });
});

// ─── Authoritative Ledger Balance, Historical Statement, Reconciliation & Reversal ──
app.get('/api/farmer/balance', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const { data, error } = await backendDb.rpc('calculate_farmer_balance', {
      p_farmer_id: req.user.farmer_id,
    });
    if (error) return res.status(500).json({ error: error.message });
    res.json({ balance: (data && data[0]) || null });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Unable to compute balance' });
  }
});

app.get('/api/admin/auth-logs', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const limit = Math.min(Math.max(Number(req.query.limit) || 50, 1), 200);
    const { data, error } = await backendDb
      .from('audit_logs')
      .select('id, actor_role, actor_id, action, entity_type, entity_id, details, created_at')
      .in('action', [
        'farmer_otp_sent',
        'farmer_otp_send_error',
        'farmer_otp_failed',
        'farmer_otp_verified',
        'farmer_registered_via_otp',
        'farmer_registration_requested',
        'STAFF_LOGIN_FAILED',
        'STAFF_LOGIN_SUCCESS',
        'USER_LOGOUT',
      ])
      .order('created_at', { ascending: false })
      .limit(limit);
    if (error) return res.status(500).json({ error: error.message });

    // Strip any unexpected sensitive keys before returning to Admin dashboard
    const sanitized = (data || []).map((row) => {
      const d = row.details && typeof row.details === 'object' ? { ...row.details } : {};
      delete d.otp;
      delete d.otp_hash;
      delete d.salt;
      delete d.password;
      delete d.access_token;
      delete d.refresh_token;
      return { ...row, details: d };
    });
    res.json({ items: sanitized });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Unable to load auth logs' });
  }
});

app.get('/api/admin/reconcile-balances', requireAuth, requireRoles('master_admin'), async (_req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const { data, error } = await backendDb.rpc('reconcile_farmer_balances');
    if (error) return res.status(500).json({ error: error.message });
    const items = data || [];
    const drifted = items.filter((r) => Number(r.drift || 0) !== 0);
    res.json({ total_farmers: items.length, drift_count: drifted.length, items });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Reconciliation failed' });
  }
});

app.post('/api/admin/ledger/reverse', requireAuth, requireRoles('master_admin'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const entryId = String(req.body?.entry_id || '').trim();
    const reason = String(req.body?.reason || '').trim();
    if (!entryId || reason.length < 5) {
      return res.status(400).json({ error: 'entry_id and a reversal reason (min 5 chars) are required.' });
    }
    const { data, error } = await backendDb.rpc('reverse_ledger_entry_atomic', {
      p_entry_id: entryId,
      p_staff_id: req.user.staff_id,
      p_reason: reason,
    });
    if (error) return res.status(400).json({ error: error.message });
    // After successful reversal commit, notify farmer via push notification
    void (async () => {
      try {
        const { data: orig } = await backendDb
          .from('account_ledger')
          .select('farmer_id, reference_number')
          .eq('id', entryId)
          .maybeSingle();
        if (!orig?.farmer_id) return;
        const { data: farmer } = await backendDb
          .from('farmers')
          .select('id, full_name, preferred_language')
          .eq('id', orig.farmer_id)
          .maybeSingle();
        if (!farmer) return;
        await emitFarmerNotification({
          farmerId: farmer.id,
          title: 'Account Reversal Recorded',
          message: `Dear ${farmer.full_name}, an audited reversal (${data?.reference_number || 'REV'}) for ${orig.reference_number} was posted. Updated balance: ₹${Number(data?.balance_after || 0).toFixed(2)}.`,
          category: 'account',
          eventType: 'balance_updated',
          dedupKey: `rev:${data?.reversal_entry_id || entryId}`,
          targetType: 'ledger',
          targetId: data?.reversal_entry_id || entryId,
          actionLabel: 'View Passbook',
          language: farmer.preferred_language || 'en',
          sentBy: req.user.staff_id,
        });
      } catch (_e) { /* keep committed reversal resilient */ }
    })();
    res.json({ success: true, reversal: data });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Ledger reversal failed' });
  }
});

// ═══════════════════════════════════════════════════════════════════════════
// ADMIN NOTIFICATION CONTROL PANEL (STRICT ROLE-BASED PERMISSIONS)
// ═══════════════════════════════════════════════════════════════════════════

app.get('/api/admin/notifications/overview', requireAuth, requireRoles('master_admin', 'branch_manager'), async (_req, res) => {
  const [
    { data: categories },
    { data: campaigns },
    { data: logs },
    { count: activeDevices },
    { data: reminderCfg },
    { data: biz },
  ] = await Promise.all([
    backendDb.from('notification_category_settings').select('*').order('display_name', { ascending: true }),
    backendDb.from('notification_campaigns').select('*').order('created_at', { ascending: false }).limit(25),
    backendDb.from('notification_delivery_logs').select('id, status').order('created_at', { ascending: false }).limit(500),
    backendDb.from('push_subscriptions').select('*', { count: 'exact', head: true }).eq('is_active', true).eq('channel', 'fcm_android'),
    backendDb.from('payment_reminder_settings').select('*').eq('id', 1).maybeSingle(),
    backendDb.from('business_settings').select('notification_sender_name, notification_contact_phone, business_name, phone').eq('id', 1).maybeSingle(),
  ]);

  const logList = logs || [];
  res.json({
    provider_status: getPushProviderStatus(),
    active_android_devices: activeDevices || 0,
    total_sent: logList.filter((l) => l.status === 'sent').length,
    total_failed: logList.filter((l) => l.status === 'failed' || l.status === 'invalid_token').length,
    total_skipped: logList.filter((l) => l.status === 'skipped').length,
    categories: categories || [],
    campaigns: campaigns || [],
    reminder_settings: reminderCfg || { id: 1, enabled: false, frequency_days: 7, min_outstanding_amount: 500, reminder_hour_ist: 9, max_reminders_per_cycle: 3, overdue_escalation_days: 7, shop_contact_phone: '' },
    branding: {
      sender_name: biz?.notification_sender_name || biz?.business_name || 'Sri Kumaran Agro Service',
      contact_phone: biz?.notification_contact_phone || biz?.phone || '',
    },
  });
});

app.put('/api/admin/notifications/categories/:key', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const { data, error } = await backendDb
    .from('notification_category_settings')
    .update({
      is_enabled: b.is_enabled !== false,
      push_enabled: b.push_enabled !== false,
      updated_by: req.user.staff_id,
      updated_at: new Date().toISOString(),
    })
    .eq('category_key', req.params.key)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'NOTIF_CATEGORY_UPDATED', 'notification_category_settings', null, { key: req.params.key, is_enabled: data.is_enabled, push_enabled: data.push_enabled });
  res.json(data);
});

app.put('/api/admin/notifications/reminder-schedule', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const payload = {
    id: 1,
    enabled: Boolean(b.enabled),
    frequency_days: Math.min(90, Math.max(1, Number(b.frequency_days || 7))),
    min_outstanding_amount: Math.max(0, Number(b.min_outstanding_amount || 0)),
    reminder_hour_ist: Math.min(23, Math.max(0, Number(b.reminder_hour_ist ?? 9))),
    max_reminders_per_cycle: Math.min(10, Math.max(1, Number(b.max_reminders_per_cycle || 3))),
    overdue_escalation_days: Math.min(90, Math.max(1, Number(b.overdue_escalation_days || 7))),
    shop_contact_phone: String(b.shop_contact_phone || '').trim().slice(0, 30),
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await backendDb.from('payment_reminder_settings').upsert(payload).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'REMINDER_SCHEDULE_UPDATED', 'payment_reminder_settings', null, payload);
  res.json(data);
});

app.put('/api/admin/notifications/branding', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const senderName = String(b.sender_name || 'Sri Kumaran Agro Service').trim().slice(0, 80);
  const contactPhone = String(b.contact_phone || '').trim().slice(0, 30);
  const { data, error } = await backendDb
    .from('business_settings')
    .upsert({
      id: 1,
      notification_sender_name: senderName,
      notification_contact_phone: contactPhone,
      updated_at: new Date().toISOString(),
    })
    .select('notification_sender_name, notification_contact_phone')
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'NOTIF_BRANDING_UPDATED', 'business_settings', null, { senderName, contactPhone });
  res.json({ sender_name: data.notification_sender_name, contact_phone: data.notification_contact_phone });
});

app.get('/api/admin/notifications/campaigns', requireAuth, requireRoles('master_admin', 'branch_manager'), async (_req, res) => {
  const { data, error } = await backendDb
    .from('notification_campaigns')
    .select('*')
    .order('created_at', { ascending: false })
    .limit(50);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ items: data || [] });
});

// Search farmers by name, mobile number, or farmer code for targeted Admin notifications
app.get('/api/admin/notifications/farmers/search', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const q = String(req.query.q || '').trim().replace(/[%_,()]/g, '');
  let query = backendDb
    .from('farmers')
    .select('id, farmer_code, full_name, mobile_number, village, district, preferred_language, outstanding_balance')
    .eq('is_active', true)
    .order('full_name', { ascending: true })
    .limit(30);
  if (q.length > 0) {
    query = query.or(`full_name.ilike.%${q}%,mobile_number.ilike.%${q}%,farmer_code.ilike.%${q}%,village.ilike.%${q}%`);
  }
  const { data, error } = await query;
  if (error) return res.status(400).json({ error: error.message });
  res.json({ items: data || [] });
});

// Live preview using the real English/Tamil notification template renderer (sends nothing)
app.post('/api/admin/notifications/preview', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const b = req.body || {};
  const campaignType = String(b.campaign_type || 'manual');
  const eventType = campaignType === 'offer' ? 'new_offer'
    : campaignType === 'seasonal_offer' ? 'seasonal_offer'
      : campaignType === 'payment_alert' ? 'payment_alert'
        : campaignType === 'manual' ? 'manual_admin'
          : 'shop_announcement';
  const lang = b.language_mode === 'ta' ? 'ta' : 'en';
  const rendered = buildEventNotification({
    eventType,
    farmerName: String(b.sample_farmer_name || (lang === 'ta' ? 'விவசாயி' : 'Farmer')),
    language: lang,
    details: {
      offerTitle: b.title,
      description: b.message,
      title: b.title,
      message: b.message,
      productCategory: b.product_category || '',
      discountLabel: b.discount_label || '',
      validUntil: b.valid_until || null,
      imageUrl: b.image_url || null,
      attachmentUrl: b.attachment_url || null,
      priority: b.priority || 'normal',
      category: b.category || (campaignType === 'payment_alert' ? 'payment' : campaignType.includes('offer') ? 'offer' : 'announcement'),
    },
  });
  res.json({
    title: rendered.title,
    message: rendered.message,
    category: rendered.category,
    priority: rendered.priority,
    language: rendered.language,
    image_url: rendered.imageUrl || null,
    attachment_url: rendered.attachmentUrl || null,
    action_label: rendered.actionLabel,
  });
});

async function resolveSenderLabel(req) {
  const { data: staff } = await backendDb.from('staff_users').select('full_name, email').eq('id', req.user.staff_id).maybeSingle();
  return staff?.full_name || staff?.email || 'Admin';
}

async function processDueScheduledCampaigns() {
  const nowIso = new Date().toISOString();
  const { data: due } = await backendDb
    .from('notification_campaigns')
    .select('*')
    .eq('status', 'scheduled')
    .lte('scheduled_at', nowIso)
    .order('scheduled_at', { ascending: true })
    .limit(10);
  if (!due?.length) return { processed: 0, sent_total: 0 };

  let sentTotal = 0;
  for (const camp of due) {
    const { data: activeFarmers } = await backendDb
      .from('farmers')
      .select('id, full_name, farmer_code, village, district, membership_level, credit_status, preferred_language, is_active')
      .eq('is_active', true)
      .limit(1000);
    const targets = resolveTargetFarmers(activeFarmers || [], camp.target_scope || 'all', Array.isArray(camp.target_values) ? camp.target_values : []);
    const eventType = camp.campaign_type === 'offer' ? 'new_offer'
      : camp.campaign_type === 'seasonal_offer' ? 'seasonal_offer'
        : camp.campaign_type === 'payment_alert' ? 'payment_alert'
          : camp.campaign_type === 'manual' ? 'manual_admin'
            : 'shop_announcement';
    const summary = await runNotificationCampaign({
      campaignIdExisting: camp.id,
      campaignType: camp.campaign_type,
      title: camp.title,
      message: camp.message,
      category: camp.category || 'announcement',
      eventType,
      offerId: camp.offer_id || null,
      productCategory: camp.product_category || '',
      discountLabel: camp.discount_label || '',
      validUntil: camp.valid_until || null,
      imageUrl: camp.image_url || null,
      attachmentUrl: camp.attachment_url || null,
      targetType: camp.target_type || null,
      targetId: camp.target_id || null,
      targetScope: camp.target_scope || 'all',
      targetValues: Array.isArray(camp.target_values) ? camp.target_values : [],
      targetFarmers: targets,
      languageMode: camp.language_mode || 'preferred',
      priority: camp.priority || 'normal',
      createdBy: camp.created_by || null,
      senderName: camp.sender_name || 'Admin',
      detailsExtra: { offerTitle: camp.title, description: camp.message },
    });
    sentTotal += summary.sent_count;
  }
  return { processed: due.length, sent_total: sentTotal };
}

app.post('/api/admin/notifications/campaigns/process-scheduled', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const result = await processDueScheduledCampaigns();
  await logAudit(req, 'NOTIF_SCHEDULED_PROCESSED', 'notification_campaigns', null, result);
  res.json(result);
});

app.post('/api/admin/notifications/campaigns', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const allowedTypes = ['manual', 'offer', 'seasonal_offer', 'announcement', 'payment_alert', 'credit_reminder'];
  const campaignType = allowedTypes.includes(b.campaign_type) ? b.campaign_type : 'manual';
  const title = String(b.title || '').trim();
  const message = String(b.message || '').trim();
  if (!title || !message) return res.status(400).json({ error: 'Title and message are required.' });

  const targetScope = ['all', 'selected_farmers', 'villages', 'districts', 'groups'].includes(b.target_scope) ? b.target_scope : 'all';
  const targetValues = Array.isArray(b.target_values) ? b.target_values.map((v) => String(v).trim()).filter(Boolean) : [];
  const languageMode = ['en', 'ta', 'preferred'].includes(b.language_mode) ? b.language_mode : 'preferred';
  const priority = normalizePriority(b.priority || (campaignType === 'payment_alert' ? 'high' : 'normal'));
  const imageUrl = sanitizeHttpsUrl(b.image_url);
  const attachmentUrl = sanitizeHttpsUrl(b.attachment_url);
  const targetType = ['bill', 'payment', 'account', 'field_visit', 'offer'].includes(b.target_type) ? b.target_type : null;
  const targetId = b.target_id ? String(b.target_id).trim().slice(0, 80) : null;
  const senderName = await resolveSenderLabel(req);

  const { data: activeFarmers, error: fErr } = await backendDb
    .from('farmers')
    .select('id, full_name, farmer_code, village, district, membership_level, credit_status, preferred_language, is_active')
    .eq('is_active', true)
    .limit(1000);
  if (fErr) return res.status(500).json({ error: fErr.message });

  const targets = resolveTargetFarmers(activeFarmers || [], targetScope, targetValues);
  if (!targets.length) return res.status(400).json({ error: 'No active farmers matched the selected target audience.' });

  const category = campaignType === 'payment_alert' ? 'payment'
    : (campaignType === 'offer' || campaignType === 'seasonal_offer') ? 'offer'
      : campaignType === 'credit_reminder' ? 'credit'
        : String(b.category || 'announcement');

  // Optional scheduling (ISO timestamp strictly in the future)
  const scheduledRaw = String(b.scheduled_at || '').trim();
  if (scheduledRaw) {
    const parsedDate = new Date(scheduledRaw);
    if (Number.isNaN(parsedDate.getTime())) {
      return res.status(400).json({ error: 'Invalid schedule date/time format. Use ISO format e.g. 2026-12-25T09:00:00+05:30.' });
    }
    if (parsedDate.getTime() > Date.now() + 30_000) {
      const { data: schedCamp, error: sErr } = await backendDb.from('notification_campaigns').insert({
        campaign_type: campaignType,
        title: title.slice(0, 140),
        message: message.slice(0, 1000),
        category,
        product_category: String(b.product_category || '').trim(),
        discount_label: String(b.discount_label || '').trim(),
        valid_until: b.valid_until || null,
        image_url: imageUrl,
        attachment_url: attachmentUrl,
        target_type: targetType,
        target_id: targetId,
        action_label: campaignType.includes('offer') ? 'View Offer' : 'Open App',
        target_scope: targetScope,
        target_values: targetValues,
        target_count: targets.length,
        language_mode: languageMode,
        priority,
        sender_name: senderName,
        scheduled_at: parsedDate.toISOString(),
        status: 'scheduled',
        idempotency_key: makeCampaignDedupKey('sched'),
        created_by: req.user.staff_id,
      }).select().single();
      if (sErr) return res.status(400).json({ error: sErr.message });
      await logAudit(req, 'NOTIF_CAMPAIGN_SCHEDULED', 'notification_campaigns', schedCamp.id, {
        campaignType,
        targetScope,
        target_count: targets.length,
        scheduled_at: parsedDate.toISOString(),
        languageMode,
        priority,
      });
      return res.status(201).json({
        campaign: schedCamp,
        target_count: targets.length,
        sent_count: 0,
        failed_count: 0,
        skipped_count: 0,
        scheduled: true,
      });
    }
  }

  let createdOfferId = null;
  if (campaignType === 'offer' || campaignType === 'seasonal_offer') {
    const discountValue = Math.max(0, Number(b.discount_value || 0));
    const discountType = b.discount_type === 'percent' ? 'percent' : 'flat';
    const { data: offerRow } = await safeDb(backendDb.from('farmer_offers').insert({
      offer_name: title,
      offer_type: campaignType === 'seasonal_offer' ? 'seasonal' : 'promo',
      description: message,
      product_category: String(b.product_category || '').trim(),
      discount_type: discountType,
      discount_value: discountValue,
      valid_from: new Date().toISOString().slice(0, 10),
      valid_to: b.valid_until || null,
      image_url: imageUrl,
      target_scope: targetScope,
      target_values: targetValues,
      is_active: true,
      created_by: req.user.staff_id,
    }).select('id').single(), { data: null, error: null });
    createdOfferId = offerRow?.id || null;
  }

  const eventType = campaignType === 'offer' ? 'new_offer'
    : campaignType === 'seasonal_offer' ? 'seasonal_offer'
      : campaignType === 'payment_alert' ? 'payment_alert'
        : campaignType === 'manual' ? 'manual_admin'
          : campaignType === 'credit_reminder' ? 'credit_due'
            : 'shop_announcement';

  const summary = await runNotificationCampaign({
    campaignType,
    title,
    message,
    category,
    eventType,
    offerId: createdOfferId,
    productCategory: String(b.product_category || '').trim(),
    discountLabel: String(b.discount_label || '').trim(),
    validUntil: b.valid_until || null,
    imageUrl,
    attachmentUrl,
    targetType,
    targetId,
    targetScope,
    targetValues,
    targetFarmers: targets,
    languageMode,
    priority,
    createdBy: req.user.staff_id,
    senderName,
    detailsExtra: { offerTitle: title, description: message },
  });

  await logAudit(req, 'NOTIF_CAMPAIGN_SENT', 'notification_campaigns', summary.campaign?.id || null, {
    campaignType,
    targetScope,
    target_count: summary.target_count,
    sent_count: summary.sent_count,
    languageMode,
    priority,
    senderName,
  });
  res.status(201).json(summary);
});

app.post('/api/admin/notifications/credit-reminders/run', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const { data: cfg } = await backendDb.from('payment_reminder_settings').select('*').eq('id', 1).maybeSingle();
  const minDue = Math.max(0, Number(cfg?.min_outstanding_amount ?? 500));
  const freqDays = Math.max(1, Number(cfg?.frequency_days ?? 7));
  const shopPhone = cfg?.shop_contact_phone || shopWhatsAppNumber || '';
  const today = new Date().toISOString().slice(0, 10);
  const soonIso = new Date(Date.now() + 3 * 86_400_000).toISOString().slice(0, 10);
  const bucket = Math.floor(Date.now() / (freqDays * 86_400_000));
  const senderName = await resolveSenderLabel(req);

  const { data: farmers, error } = await backendDb
    .from('farmers')
    .select('id, full_name, outstanding_balance, payment_due_date, preferred_language, is_active')
    .eq('is_active', true)
    .gt('outstanding_balance', minDue);
  if (error) return res.status(500).json({ error: error.message });

  let sentCount = 0;
  let skippedCount = 0;
  for (const f of farmers || []) {
    const dueDate = f.payment_due_date || null;
    const isOverdue = Boolean(dueDate && dueDate < today);
    const isApproaching = Boolean(dueDate && dueDate >= today && dueDate <= soonIso);
    const created = await dispatchEventNotification({
      farmerId: f.id,
      farmerName: f.full_name || 'Farmer',
      eventType: 'credit_due',
      language: f.preferred_language || 'en',
      sentBy: req.user.staff_id,
      senderName,
      details: {
        farmerId: f.id,
        outstandingAmount: Number(f.outstanding_balance || 0),
        dueDate,
        overdueAmount: isOverdue ? Number(f.outstanding_balance || 0) : 0,
        approaching: isApproaching,
        shopContact: shopPhone,
      },
      dedupKey: `credit_due_${f.id}_b${bucket}`,
    });
    if (created) sentCount += 1;
    else skippedCount += 1;
  }

  await safeDb(backendDb.from('payment_reminder_settings').upsert({ id: 1, last_run_at: new Date().toISOString() }));
  await logAudit(req, 'CREDIT_REMINDERS_RUN', 'payment_reminder_settings', null, { eligible: (farmers || []).length, sentCount, skippedCount });
  res.json({ eligible: (farmers || []).length, sent_count: sentCount, skipped_count: skippedCount });
});

app.post('/api/admin/notifications/statement-available', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  const b = req.body || {};
  const farmerId = String(b.farmer_id || '').trim();
  if (!farmerId) return res.status(400).json({ error: 'farmer_id is required.' });
  const { data: farmer } = await backendDb.from('farmers').select('id, full_name, outstanding_balance, preferred_language').eq('id', farmerId).maybeSingle();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });
  const senderName = await resolveSenderLabel(req);
  const periodLabel = String(b.period_label || new Date().toISOString().slice(0, 7)).trim();
  const created = await dispatchEventNotification({
    farmerId: farmer.id,
    farmerName: farmer.full_name,
    eventType: 'statement_available',
    language: farmer.preferred_language || 'en',
    sentBy: req.user.staff_id,
    senderName,
    details: {
      farmerId: farmer.id,
      periodLabel,
      outstandingAmount: Number(farmer.outstanding_balance || 0),
      attachmentUrl: b.attachment_url || null,
    },
    dedupKey: `stmt_ready_${farmer.id}_${periodLabel}`,
  });
  res.json({ success: Boolean(created), notification: created });
});

app.post('/api/admin/notifications/order-ready', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  const b = req.body || {};
  const farmerId = String(b.farmer_id || '').trim();
  const billId = String(b.bill_id || '').trim();
  if (!farmerId) return res.status(400).json({ error: 'farmer_id is required.' });
  const { data: farmer } = await backendDb.from('farmers').select('id, full_name, preferred_language').eq('id', farmerId).maybeSingle();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });
  const { data: biz } = await backendDb.from('business_settings').select('notification_contact_phone, phone').eq('id', 1).maybeSingle();
  const senderName = await resolveSenderLabel(req);

  const created = await dispatchEventNotification({
    farmerId: farmer.id,
    farmerName: farmer.full_name,
    eventType: 'order_ready',
    language: farmer.preferred_language || 'en',
    sentBy: req.user.staff_id,
    senderName,
    details: {
      billId,
      billNumber: String(b.bill_number || '').trim(),
      shopContact: biz?.notification_contact_phone || biz?.phone || shopWhatsAppNumber || '',
    },
    dedupKey: billId ? `order_ready_${billId}` : `order_ready_${farmer.id}_${new Date().toISOString().slice(0, 13)}`,
  });
  res.json({ success: Boolean(created), notification: created });
});

app.get('/api/admin/notifications/logs', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const status = String(req.query.status || '').trim();
  const limit = Math.min(200, Math.max(10, Number(req.query.limit || 80)));
  let q = backendDb
    .from('notification_delivery_logs')
    .select('*, notifications(title, category, event_type, language, sender_name), farmers(full_name, farmer_code)')
    .order('created_at', { ascending: false })
    .limit(limit);
  if (status && status !== 'all') q = q.eq('status', status);
  const { data, error } = await q;
  if (error) return res.status(400).json({ error: error.message });
  res.json({
    items: (data || []).map((row) => ({
      ...row,
      title: row.notifications?.title || '',
      category: row.notifications?.category || '',
      language: row.language || row.notifications?.language || 'en',
      sender_name: row.sender_name || row.notifications?.sender_name || 'System',
      farmer_name: row.farmers?.full_name || '',
      farmer_code: row.farmers?.farmer_code || '',
    })),
  });
});

app.post('/api/admin/notifications/logs/:id/retry', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const { data: logRow } = await backendDb
    .from('notification_delivery_logs')
    .select('*, notifications(*), push_subscriptions(*)')
    .eq('id', req.params.id)
    .maybeSingle();
  if (!logRow) return res.status(404).json({ error: 'Delivery log not found.' });
  const notif = logRow.notifications;
  const sub = logRow.push_subscriptions;
  if (!notif || !sub || !sub.is_active) {
    return res.status(400).json({ error: 'Original notification or active device token is unavailable.' });
  }
  const fcmRes = await sendFcmMessage({
    deviceToken: sub.device_token || sub.endpoint,
    title: notif.title,
    body: notif.message,
    eventType: notif.event_type || 'general',
    priority: notif.priority || 'normal',
    imageUrl: notif.image_url || null,
    data: {
      notification_id: notif.id,
      category: notif.category || 'general',
      target_type: notif.target_type || '',
      target_id: notif.target_id || '',
      action_label: notif.action_label || '',
    },
  });
  const nowIso = new Date().toISOString();
  const nextAttempt = Number(logRow.attempt_count || 0) + 1;
  const newStatus = fcmRes.ok ? 'sent' : (fcmRes.invalidToken ? 'invalid_token' : 'failed');
  const { data: updated } = await backendDb
    .from('notification_delivery_logs')
    .update({
      status: newStatus,
      attempt_count: nextAttempt,
      provider_message_id: fcmRes.messageId || logRow.provider_message_id,
      error_code: fcmRes.ok ? null : (fcmRes.errorCode || 'RETRY_FAILED'),
      error_message: fcmRes.ok ? null : (fcmRes.errorMessage || 'Retry failed.'),
      last_attempt_at: nowIso,
      delivered_at: fcmRes.ok ? nowIso : logRow.delivered_at,
      next_retry_at: fcmRes.ok || fcmRes.invalidToken || nextAttempt >= 3 ? null : computeNextRetryIso(nextAttempt),
    })
    .eq('id', logRow.id)
    .select()
    .single();
  if (fcmRes.invalidToken) {
    await safeDb(backendDb.from('push_subscriptions').update({ is_active: false, invalidated_reason: fcmRes.errorCode || 'INVALID_TOKEN', updated_at: nowIso }).eq('id', sub.id));
  }
  res.json({ success: fcmRes.ok, log: updated });
});

// ─── PHASE 3: Automated Credit Reminder Scheduler & Collection Hub ──────────
let creditSchedulerRunning = false;

async function loadCreditReminderConfig() {
  const [{ data: settings }, { data: stages, error: stageErr }, { data: biz }] = await Promise.all([
    backendDb.from('payment_reminder_settings').select('*').eq('id', 1).maybeSingle(),
    backendDb.from('credit_reminder_stage_configs').select('*').order('sort_order', { ascending: true }),
    backendDb.from('business_settings').select('notification_contact_phone, phone').eq('id', 1).maybeSingle(),
  ]);
  const safeSettings = {
    is_enabled: settings?.is_enabled ?? true,
    auto_scheduler_enabled: settings?.auto_scheduler_enabled ?? true,
    quiet_hours_start: Number(settings?.quiet_hours_start ?? 21),
    quiet_hours_end: Number(settings?.quiet_hours_end ?? 8),
    timezone: String(settings?.timezone || 'Asia/Kolkata'),
    default_due_days: Number(settings?.default_due_days ?? 30),
    max_reminders_per_week: Number(settings?.max_reminders_per_week ?? 3),
    min_hours_between_reminders: Number(settings?.min_hours_between_reminders ?? 24),
    last_run_at: settings?.last_run_at || null,
  };
  const safeStages = (!stageErr && Array.isArray(stages) && stages.length)
    ? stages
    : DEFAULT_REMINDER_STAGES;
  const shopContact = String(biz?.notification_contact_phone || biz?.phone || shopWhatsAppNumber || '');
  return { settings: safeSettings, stages: safeStages, shopContact };
}

async function syncBillReminderSchedules(billId) {
  if (!backendDb || !billId) return;
  try {
    const [{ data: bill }, { settings, stages }] = await Promise.all([
      backendDb.from('bills').select('id, farmer_id, bill_number, bill_date, due_date, total_amount, amount_paid, balance_due, is_cancelled, farmers(credit_due_period_days)').eq('id', billId).maybeSingle(),
      loadCreditReminderConfig(),
    ]);
    const nowIso = new Date().toISOString();
    const balanceDue = Math.round(Number(bill?.balance_due || 0) * 100) / 100;
    if (!bill || bill.is_cancelled || balanceDue <= 0.01) {
      await safeDb(backendDb
        .from('credit_reminder_schedules')
        .update({ status: 'cancelled_paid', expected_due_amount: 0, last_error: bill?.is_cancelled ? 'Bill cancelled' : 'Bill paid in full', updated_at: nowIso })
        .eq('bill_id', billId)
        .in('status', ['pending', 'failed', 'paused']));
      return;
    }

    const planned = planBillSchedules({ bill, stages, fallbackDueDays: settings.default_due_days });
    if (planned.length) {
      await safeDb(backendDb
        .from('credit_reminder_schedules')
        .upsert(planned, { onConflict: 'dedup_key', ignoreDuplicates: true }));
      // Update pending/failed/paused rows with current balance after partial payments
      await safeDb(backendDb
        .from('credit_reminder_schedules')
        .update({ expected_due_amount: balanceDue, due_date: planned[0].due_date, updated_at: nowIso })
        .eq('bill_id', billId)
        .in('status', ['pending', 'failed', 'paused']));
    }
  } catch (_err) {
    // Keep billing/payment mutations resilient even if Phase 3 migration is not applied yet
  }
}

async function syncFarmerBillReminderSchedules(farmerId) {
  if (!backendDb || !farmerId) return;
  try {
    const { data: bills } = await backendDb
      .from('bills')
      .select('id')
      .eq('farmer_id', farmerId)
      .order('bill_date', { ascending: false })
      .limit(50);
    for (const b of bills || []) {
      await syncBillReminderSchedules(b.id);
    }
  } catch (_err) { /* ignore */ }
}

async function runAutomatedCreditReminderScheduler({ triggerSource = 'auto_cron', force = false, triggeredBy = null } = {}) {
  if (!backendDb) return { skipped: true, reason: 'Database not configured' };
  if (creditSchedulerRunning) return { skipped: true, reason: 'Scheduler run already in progress' };
  creditSchedulerRunning = true;

  let evaluatedCount = 0;
  let sentCount = 0;
  let skippedCount = 0;
  let cancelledPaidCount = 0;
  let failedCount = 0;
  let errorMessage = null;
  let quietSkipped = false;

  const { settings, stages, shopContact } = await loadCreditReminderConfig();
  const ist = getIstDateParts(new Date(), settings.timezone);

  try {
    if ((triggerSource === 'auto_cron' || triggerSource === 'pg_cron') && (!settings.is_enabled || !settings.auto_scheduler_enabled)) {
      return { skipped: true, reason: 'Auto scheduler disabled by admin', ist };
    }
    if (!force && isWithinQuietHours(ist.hour, settings.quiet_hours_start, settings.quiet_hours_end)) {
      quietSkipped = true;
      await safeDb(backendDb.from('credit_reminder_execution_logs').insert({
        trigger_source: triggerSource,
        timezone: ist.timeZone,
        run_date_ist: ist.dateIso,
        run_hour_ist: ist.hour,
        quiet_hours_skipped: true,
        triggered_by: triggeredBy || null,
      }));
      return { quiet_hours_skipped: true, ist, sent_count: 0, skipped_count: 0, failed_count: 0, cancelled_paid_count: 0 };
    }

    // 1. Seed missing schedule rows for all active unpaid bills
    const { data: unpaidBills } = await backendDb
      .from('bills')
      .select('id, farmer_id, bill_number, bill_date, due_date, total_amount, amount_paid, balance_due, is_cancelled, farmers(full_name, mobile_number, preferred_language, credit_due_period_days, reminders_paused, reminders_paused_reason, outstanding_balance)')
      .eq('is_cancelled', false)
      .gt('balance_due', 0.01)
      .limit(500);

    const billById = new Map();
    const plannedBatch = [];
    for (const b of unpaidBills || []) {
      billById.set(b.id, b);
      plannedBatch.push(...planBillSchedules({ bill: b, stages, fallbackDueDays: settings.default_due_days }));
    }
    if (plannedBatch.length) {
      await safeDb(backendDb
        .from('credit_reminder_schedules')
        .upsert(plannedBatch, { onConflict: 'dedup_key', ignoreDuplicates: true }));
    }

    const stageMap = new Map(stages.map((s) => [s.stage_key, s]));

    // 2. Fetch due pending/failed schedules
    const { data: dueSchedules, error: schedErr } = await backendDb
      .from('credit_reminder_schedules')
      .select('*')
      .in('status', ['pending', 'failed'])
      .lt('attempt_count', 3)
      .lte('scheduled_for_date', ist.dateIso)
      .order('scheduled_for_date', { ascending: true })
      .limit(200);

    if (schedErr) {
      errorMessage = schedErr.message;
    } else {
      const weekAgoIso = new Date(Date.now() - 7 * 86_400_000).toISOString();
      const { data: recentSent } = await backendDb
        .from('credit_reminder_schedules')
        .select('farmer_id, executed_at')
        .eq('status', 'sent')
        .gte('executed_at', weekAgoIso);

      const sentByFarmerWeek = new Map();
      const latestSentMsByFarmer = new Map();
      for (const r of recentSent || []) {
        sentByFarmerWeek.set(r.farmer_id, (sentByFarmerWeek.get(r.farmer_id) || 0) + 1);
        const ms = new Date(r.executed_at || 0).getTime();
        if (ms > (latestSentMsByFarmer.get(r.farmer_id) || 0)) latestSentMsByFarmer.set(r.farmer_id, ms);
      }

      const nowIso = new Date().toISOString();
      const minGapMs = Math.max(0, settings.min_hours_between_reminders) * 3_600_000;

      for (const sched of dueSchedules || []) {
        evaluatedCount += 1;
        let bill = billById.get(sched.bill_id);
        if (!bill) {
          const { data: fetched } = await backendDb
            .from('bills')
            .select('id, farmer_id, bill_number, bill_date, due_date, total_amount, amount_paid, balance_due, is_cancelled, farmers(full_name, mobile_number, preferred_language, credit_due_period_days, reminders_paused, reminders_paused_reason, outstanding_balance)')
            .eq('id', sched.bill_id)
            .maybeSingle();
          bill = fetched;
        }
        const dueAmt = Math.round(Number(bill?.balance_due || 0) * 100) / 100;
        if (!bill || bill.is_cancelled || dueAmt <= 0.01) {
          cancelledPaidCount += 1;
          await safeDb(backendDb.from('credit_reminder_schedules').update({
            status: 'cancelled_paid',
            expected_due_amount: 0,
            last_error: bill?.is_cancelled ? 'Bill cancelled' : 'Bill paid in full',
            executed_at: nowIso,
          }).eq('id', sched.id));
          continue;
        }

        const stageCfg = stageMap.get(sched.stage_key);
        if (!stageCfg || !stageCfg.is_enabled) {
          skippedCount += 1;
          await safeDb(backendDb.from('credit_reminder_schedules').update({
            status: 'skipped',
            last_error: 'Reminder stage disabled by admin',
            executed_at: nowIso,
          }).eq('id', sched.id));
          continue;
        }

        const farmer = bill.farmers || {};
        if (farmer.reminders_paused) {
          skippedCount += 1;
          await safeDb(backendDb.from('credit_reminder_schedules').update({
            status: 'paused',
            last_error: farmer.reminders_paused_reason || 'Reminders paused for farmer',
            executed_at: nowIso,
          }).eq('id', sched.id));
          continue;
        }

        // Enforce weekly cap and minimum spacing between reminders unless manually forced
        const sentCountWeek = sentByFarmerWeek.get(sched.farmer_id) || 0;
        const lastMs = latestSentMsByFarmer.get(sched.farmer_id) || 0;
        if (!force && (sentCountWeek >= settings.max_reminders_per_week || (minGapMs > 0 && lastMs > 0 && Date.now() - lastMs < minGapMs))) {
          skippedCount += 1;
          continue;
        }

        const dueDate = computeBillDueDate(bill, settings.default_due_days);
        const daysFromDue = computeDaysFromDue(dueDate, ist.dateIso);
        const eventType = daysFromDue > 0 ? 'credit_overdue' : 'credit_due';
        const prefCheck = await isFarmerPrefAllowed(sched.farmer_id, eventType);
        if (!prefCheck.allowed) {
          skippedCount += 1;
          await safeDb(backendDb.from('credit_reminder_schedules').update({
            status: 'skipped',
            last_error: 'Farmer turned off credit reminder notifications',
            executed_at: nowIso,
          }).eq('id', sched.id));
          continue;
        }

        const lang = resolveFarmerLanguage('preferred', farmer.preferred_language || 'en');
        const copy = buildCreditReminderCopy({
          stageConfig: stageCfg,
          farmerName: farmer.full_name || 'Farmer',
          billNumber: bill.bill_number || sched.bill_number || '',
          dueAmount: dueAmt,
          overdueAmount: daysFromDue > 0 ? dueAmt : 0,
          dueDate,
          daysFromDue,
          shopContact,
          language: lang,
        });

        try {
          const notif = await createNotificationDeduped({
            farmerId: sched.farmer_id,
            title: copy.title,
            message: copy.message,
            category: 'credit',
            eventType,
            dedupKey: sched.dedup_key,
            targetType: 'bill',
            targetId: bill.id,
            actionLabel: copy.actionLabel,
            priority: copy.priority,
            language: copy.language,
            sentBy: triggeredBy || null,
            senderName: 'Sri Kumaran Agro Service',
            sendPush: Boolean(stageCfg.push_enabled),
            metadata: {
              bill_id: bill.id,
              bill_number: bill.bill_number || '',
              due_date: dueDate,
              due_amount: dueAmt,
              days_from_due: daysFromDue,
              stage_key: sched.stage_key,
            },
          });

          if (notif) {
            sentCount += 1;
            sentByFarmerWeek.set(sched.farmer_id, sentCountWeek + 1);
            latestSentMsByFarmer.set(sched.farmer_id, Date.now());
            await safeDb(backendDb.from('credit_reminder_schedules').update({
              status: 'sent',
              expected_due_amount: dueAmt,
              due_date: dueDate,
              notification_id: notif.id,
              language: copy.language,
              attempt_count: Number(sched.attempt_count || 0) + 1,
              last_error: null,
              executed_at: nowIso,
            }).eq('id', sched.id));
            // Phase 4: Also dispatch approved WhatsApp credit reminder template (deduped, consent-gated)
            void sendWhatsAppCreditReminder({
              farmer: { id: sched.farmer_id, ...farmer },
              bill,
              dueAmount: dueAmt,
              dueDate,
              stageKey: sched.stage_key,
              staffId: triggeredBy || null,
              forceQuietHours: force,
            }).catch(() => {});
          } else {
            // Check if already deduped in notifications table
            const { data: dupNotif } = await backendDb.from('notifications').select('id').eq('dedup_key', sched.dedup_key).maybeSingle();
            if (dupNotif?.id) {
              skippedCount += 1;
              await safeDb(backendDb.from('credit_reminder_schedules').update({
                status: 'sent',
                notification_id: dupNotif.id,
                last_error: null,
                executed_at: nowIso,
              }).eq('id', sched.id));
            } else {
              skippedCount += 1;
              await safeDb(backendDb.from('credit_reminder_schedules').update({
                status: 'skipped',
                last_error: 'Category or farmer preference disabled',
                executed_at: nowIso,
              }).eq('id', sched.id));
            }
          }
        } catch (err) {
          failedCount += 1;
          await safeDb(backendDb.from('credit_reminder_schedules').update({
            status: 'failed',
            attempt_count: Number(sched.attempt_count || 0) + 1,
            last_error: String(err?.message || 'Send failed').slice(0, 240),
            executed_at: nowIso,
          }).eq('id', sched.id));
        }
      }
    }

    await safeDb(backendDb.from('payment_reminder_settings').upsert({ id: 1, last_run_at: new Date().toISOString() }));
    await safeDb(backendDb.from('credit_reminder_execution_logs').insert({
      trigger_source: triggerSource,
      timezone: ist.timeZone,
      run_date_ist: ist.dateIso,
      run_hour_ist: ist.hour,
      quiet_hours_skipped: false,
      evaluated_count: evaluatedCount,
      sent_count: sentCount,
      skipped_count: skippedCount,
      cancelled_paid_count: cancelledPaidCount,
      failed_count: failedCount,
      error_message: errorMessage,
      triggered_by: triggeredBy || null,
    }));

    return {
      ist,
      quiet_hours_skipped: quietSkipped,
      evaluated_count: evaluatedCount,
      sent_count: sentCount,
      skipped_count: skippedCount,
      cancelled_paid_count: cancelledPaidCount,
      failed_count: failedCount,
      error: errorMessage,
    };
  } finally {
    creditSchedulerRunning = false;
  }
}

app.get('/api/admin/credit-collection/dashboard', requireAuth, requireRoles('master_admin', 'branch_manager', 'collection_staff'), async (req, res) => {
  try {
    const q = String(req.query.q || '').trim().toLowerCase();
    const { settings, stages } = await loadCreditReminderConfig();
    const ist = getIstDateParts(new Date(), settings.timezone);

    const [{ data: farmers }, { data: bills }, { data: payments }, { data: schedules }, { data: execLogs }, { data: failedLogs }] = await Promise.all([
      backendDb.from('farmers').select('id, full_name, farmer_code, mobile_number, village, district, preferred_language, reminders_paused, reminders_paused_reason, outstanding_balance'),
      backendDb.from('bills').select('id, farmer_id, bill_number, bill_date, due_date, total_amount, amount_paid, balance_due, is_cancelled').eq('is_cancelled', false).gt('balance_due', 0.01),
      backendDb.from('payments').select('amount_paid, payment_date, created_at, status'),
      backendDb.from('credit_reminder_schedules').select('*, farmers(full_name, farmer_code, mobile_number, village, district)').order('updated_at', { ascending: false }).limit(120),
      backendDb.from('credit_reminder_execution_logs').select('*').order('executed_at', { ascending: false }).limit(25),
      backendDb.from('credit_reminder_schedules').select('*, farmers(full_name, farmer_code, mobile_number, village, district)').eq('status', 'failed').order('updated_at', { ascending: false }).limit(50),
    ]);

    const validPayments = (payments || []).filter((p) => !['cancelled', 'failed'].includes(String(p.status || '').toLowerCase()));
    const summary = computeCreditCollectionSummary({
      farmers: farmers || [],
      bills: bills || [],
      payments: validPayments,
      todayIst: ist.dateIso,
      fallbackDueDays: settings.default_due_days,
    });

    const filteredBills = q
      ? summary.pending_bills.filter((b) =>
          [b.farmer_name, b.farmer_code, b.mobile_number, b.village, b.district, b.bill_number]
            .some((v) => String(v || '').toLowerCase().includes(q)),
        )
      : summary.pending_bills;

    const mapSched = (s) => ({
      ...s,
      farmer_name: s.farmers?.full_name || 'Farmer',
      farmer_code: s.farmers?.farmer_code || '',
      mobile_number: s.farmers?.mobile_number || '',
      village: s.farmers?.village || '',
      district: s.farmers?.district || '',
    });

    res.json({
      ...summary,
      pending_bills: filteredBills,
      quiet_hours_active: isWithinQuietHours(ist.hour, settings.quiet_hours_start, settings.quiet_hours_end),
      settings,
      stages,
      recent_schedules: (schedules || []).map(mapSched),
      failed_schedules: (failedLogs || []).map(mapSched),
      execution_logs: execLogs || [],
    });
  } catch (err) {
    res.status(500).json({ error: err?.message || 'Failed to load credit collection dashboard.' });
  }
});

app.put('/api/admin/credit-collection/stages/:stageKey', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const stageKey = String(req.params.stageKey || '').trim();
  const allowedKeys = DEFAULT_REMINDER_STAGES.map((s) => s.stage_key);
  if (!allowedKeys.includes(stageKey)) {
    return res.status(400).json({ error: 'Invalid reminder stage key.' });
  }
  const b = req.body || {};
  const dayOffset = Number(b.day_offset);
  if (!Number.isFinite(dayOffset) || dayOffset < -30 || dayOffset > 365) {
    return res.status(400).json({ error: 'day_offset must be between -30 and 365.' });
  }
  const update = {
    day_offset: Math.round(dayOffset),
    is_enabled: Boolean(b.is_enabled),
    push_enabled: Boolean(b.push_enabled),
    priority: normalizePriority(b.priority || 'normal'),
    updated_by: req.user.staff_id || null,
    updated_at: new Date().toISOString(),
  };
  if (b.title_en) update.title_en = String(b.title_en).trim().slice(0, 100);
  if (b.title_ta) update.title_ta = String(b.title_ta).trim().slice(0, 100);

  const { data, error } = await backendDb
    .from('credit_reminder_stage_configs')
    .update(update)
    .eq('stage_key', stageKey)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'CREDIT_STAGE_UPDATED', 'credit_reminder_stage_configs', stageKey, update);
  res.json({ stage: data });
});

app.put('/api/admin/credit-collection/quiet-hours', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const start = Number(b.quiet_hours_start ?? 21);
  const end = Number(b.quiet_hours_end ?? 8);
  const defaultDueDays = Number(b.default_due_days ?? 30);
  const maxPerWeek = Number(b.max_reminders_per_week ?? 3);
  const minHours = Number(b.min_hours_between_reminders ?? 24);
  if (!Number.isInteger(start) || start < 0 || start > 23 || !Number.isInteger(end) || end < 0 || end > 23) {
    return res.status(400).json({ error: 'Quiet hours start and end must be integers between 0 and 23.' });
  }
  if (!Number.isFinite(defaultDueDays) || defaultDueDays < 1 || defaultDueDays > 365) {
    return res.status(400).json({ error: 'default_due_days must be between 1 and 365.' });
  }
  if (!Number.isFinite(maxPerWeek) || maxPerWeek < 1 || maxPerWeek > 14) {
    return res.status(400).json({ error: 'max_reminders_per_week must be between 1 and 14.' });
  }

  const payload = {
    id: 1,
    is_enabled: b.is_enabled !== undefined ? Boolean(b.is_enabled) : true,
    auto_scheduler_enabled: b.auto_scheduler_enabled !== undefined ? Boolean(b.auto_scheduler_enabled) : true,
    quiet_hours_start: start,
    quiet_hours_end: end,
    timezone: 'Asia/Kolkata',
    default_due_days: Math.round(defaultDueDays),
    max_reminders_per_week: Math.round(maxPerWeek),
    min_hours_between_reminders: Math.max(0, Math.min(168, Math.round(minHours))),
  };
  const { data, error } = await backendDb
    .from('payment_reminder_settings')
    .upsert(payload)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'CREDIT_QUIET_HOURS_UPDATED', 'payment_reminder_settings', null, payload);
  res.json({ settings: data });
});

app.patch('/api/admin/credit-collection/farmers/:id/pause', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const farmerId = String(req.params.id || '').trim();
  const paused = Boolean(req.body?.paused);
  const reason = String(req.body?.reason || '').trim().slice(0, 200);
  const nowIso = new Date().toISOString();

  const { data, error } = await backendDb
    .from('farmers')
    .update({
      reminders_paused: paused,
      reminders_paused_reason: paused ? (reason || 'Paused by admin') : null,
      reminders_paused_at: paused ? nowIso : null,
      reminders_paused_by: paused ? (req.user.staff_id || null) : null,
    })
    .eq('id', farmerId)
    .select('id, full_name, reminders_paused, reminders_paused_reason')
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, paused ? 'FARMER_REMINDERS_PAUSED' : 'FARMER_REMINDERS_RESUMED', 'farmers', farmerId, { reason });
  res.json({ farmer: data });
});

app.post('/api/admin/credit-collection/run-scheduler', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const force = Boolean(req.body?.force);
  const result = await runAutomatedCreditReminderScheduler({
    triggerSource: force ? 'manual_force' : 'manual',
    force,
    triggeredBy: req.user.staff_id || null,
  });
  await logAudit(req, 'CREDIT_SCHEDULER_EXECUTED', 'credit_reminder_execution_logs', null, result);
  res.json(result);
});

app.post('/api/admin/credit-collection/schedules/:id/retry', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const schedId = String(req.params.id || '').trim();
  const { data: sched } = await backendDb
    .from('credit_reminder_schedules')
    .select('*')
    .eq('id', schedId)
    .maybeSingle();
  if (!sched) return res.status(404).json({ error: 'Reminder schedule record not found.' });

  const { data: bill } = await backendDb
    .from('bills')
    .select('id, farmer_id, bill_number, bill_date, due_date, total_amount, amount_paid, balance_due, is_cancelled, farmers(full_name, preferred_language, credit_due_period_days, reminders_paused)')
    .eq('id', sched.bill_id)
    .maybeSingle();
  const nowIso = new Date().toISOString();
  const dueAmt = Math.round(Number(bill?.balance_due || 0) * 100) / 100;
  if (!bill || bill.is_cancelled || dueAmt <= 0.01) {
    await backendDb.from('credit_reminder_schedules').update({ status: 'cancelled_paid', expected_due_amount: 0, last_error: 'Bill already settled', executed_at: nowIso }).eq('id', sched.id);
    return res.json({ success: false, status: 'cancelled_paid', message: 'Bill is already paid or cancelled.' });
  }

  const { settings, stages, shopContact } = await loadCreditReminderConfig();
  const stageCfg = stages.find((s) => s.stage_key === sched.stage_key) || DEFAULT_REMINDER_STAGES[0];
  const ist = getIstDateParts(new Date(), settings.timezone);
  const dueDate = computeBillDueDate(bill, settings.default_due_days);
  const daysFromDue = computeDaysFromDue(dueDate, ist.dateIso);
  const lang = resolveFarmerLanguage('preferred', bill.farmers?.preferred_language || 'en');
  const copy = buildCreditReminderCopy({
    stageConfig: stageCfg,
    farmerName: bill.farmers?.full_name || 'Farmer',
    billNumber: bill.bill_number || sched.bill_number || '',
    dueAmount: dueAmt,
    overdueAmount: daysFromDue > 0 ? dueAmt : 0,
    dueDate,
    daysFromDue,
    shopContact,
    language: lang,
  });

  try {
    const notif = await createNotificationDeduped({
      farmerId: sched.farmer_id,
      title: copy.title,
      message: copy.message,
      category: 'credit',
      eventType: daysFromDue > 0 ? 'credit_overdue' : 'credit_due',
      dedupKey: `${sched.dedup_key}_retry_${Date.now()}`,
      targetType: 'bill',
      targetId: bill.id,
      actionLabel: copy.actionLabel,
      priority: copy.priority,
      language: copy.language,
      sentBy: req.user.staff_id || null,
      senderName: 'Sri Kumaran Agro Service',
      sendPush: Boolean(stageCfg.push_enabled),
    });
    const nextStatus = notif ? 'sent' : 'skipped';
    const { data: updated } = await backendDb
      .from('credit_reminder_schedules')
      .update({
        status: nextStatus,
        expected_due_amount: dueAmt,
        notification_id: notif?.id || sched.notification_id,
        attempt_count: Number(sched.attempt_count || 0) + 1,
        last_error: notif ? null : 'Blocked by category or farmer notification preference',
        executed_at: nowIso,
      })
      .eq('id', sched.id)
      .select()
      .single();
    res.json({ success: Boolean(notif), schedule: updated });
  } catch (err) {
    await backendDb.from('credit_reminder_schedules').update({
      status: 'failed',
      attempt_count: Number(sched.attempt_count || 0) + 1,
      last_error: String(err?.message || 'Retry failed').slice(0, 240),
      executed_at: nowIso,
    }).eq('id', sched.id);
    res.status(500).json({ error: err?.message || 'Retry failed.' });
  }
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 5 — FARMER DIGITAL PASSBOOK, BILL-WISE DETAILS, VERIFICATION & ADMIN
// ═══════════════════════════════════════════════════════════════════════════

async function loadRealPassbookPayload({
  farmerId,
  mode = 'all',
  from = null,
  to = null,
  sortOrder = 'asc',
  includeCorrections = false,
}) {
  const [
    { data: farmer },
    { data: allLedger },
    { data: bills },
    { data: payments },
    { data: biz },
    corrRes,
  ] = await Promise.all([
    backendDb
      .from('farmers')
      .select('id, farmer_code, full_name, mobile_number, village, district, opening_balance, total_purchase, total_paid, outstanding_balance, credit_limit, payment_due_date, is_active')
      .eq('id', farmerId)
      .maybeSingle(),
    backendDb
      .from('account_ledger')
      .select('*')
      .eq('farmer_id', farmerId)
      .order('txn_date', { ascending: true })
      .order('created_at', { ascending: true }),
    backendDb
      .from('bills')
      .select('id, bill_number, bill_date, due_date, total_amount, amount_paid, balance_due, status, is_cancelled')
      .eq('farmer_id', farmerId)
      .order('bill_date', { ascending: true }),
    backendDb
      .from('payments')
      .select('id, receipt_number, payment_date, amount_paid, payment_mode, status, reference_note')
      .eq('farmer_id', farmerId)
      .order('payment_date', { ascending: true }),
    backendDb
      .from('business_settings')
      .select('business_name, address, phone')
      .eq('id', 1)
      .maybeSingle(),
    includeCorrections
      ? backendDb
          .from('account_correction_requests')
          .select('id, request_code, bill_id, payment_id, ledger_entry_id, reference_number, request_type, description, status, admin_notes, created_at, reviewed_at')
          .eq('farmer_id', farmerId)
          .order('created_at', { ascending: false })
          .limit(30)
      : Promise.resolve({ data: [], error: null }),
  ]);
  if (!farmer) return null;

  const computed = computePassbookLedger({
    farmer,
    ledgerRows: allLedger || [],
    bills: bills || [],
    payments: payments || [],
    from,
    to,
    statementMode: mode,
    sortOrder,
  });

  const correctionRequests = (!corrRes?.error && Array.isArray(corrRes?.data)) ? corrRes.data : [];

  return {
    ...computed,
    business_name: biz?.business_name || 'SRI KUMARAN AGRO SERVICE',
    business_phone: biz?.phone || '',
    business_address: biz?.address || '',
    correction_requests: correctionRequests,
  };
}

// Farmer PDF statement download (real backend data, zero mock)
app.get('/api/farmer/passbook/statement.pdf', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const range = resolveStatementRange({
      mode: req.query.mode || 'all',
      from: req.query.from,
      to: req.query.to,
    });
    const payload = await loadRealPassbookPayload({
      farmerId: req.user.farmer_id,
      mode: range.mode,
      from: range.from,
      to: range.to,
      sortOrder: 'asc',
    });
    if (!payload) return res.status(404).json({ error: 'Farmer account not found.' });

    const pdf = buildPassbookPdfBuffer({
      passbook: payload,
      business: {
        business_name: payload.business_name,
        phone: payload.business_phone,
        address: payload.business_address,
      },
      statementLabel: range.label,
    });
    const filename = `SKAS_Passbook_${String(payload.farmer_code || 'Account').replace(/[^A-Za-z0-9_-]/g, '_')}_${range.mode}.pdf`;
    res.setHeader('Content-Type', 'application/pdf');
    res.setHeader('Content-Disposition', `attachment; filename="${filename}"`);
    res.send(pdf);
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to generate PDF statement.' });
  }
});

// Farmer bill-wise detail (strictly enforces farmer ownership)
app.get('/api/farmer/bills/:id/detail', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const billId = String(req.params.id || '').trim();
    const { data: bill, error: billErr } = await backendDb
      .from('bills')
      .select('*, bill_items(*)')
      .eq('id', billId)
      .maybeSingle();
    if (billErr || !bill) return res.status(404).json({ error: 'Bill not found.' });
    if (bill.farmer_id !== req.user.farmer_id) {
      return res.status(403).json({ error: 'Access denied to this bill.' });
    }

    const { data: allocations } = await backendDb
      .from('payment_allocations')
      .select('payment_id, allocated_amount')
      .eq('bill_id', bill.id);
    const paymentIds = [...new Set((allocations || []).map((a) => a.payment_id).filter(Boolean))];
    let paymentsById = new Map();
    if (paymentIds.length > 0) {
      const { data: payRows } = await backendDb
        .from('payments')
        .select('id, receipt_number, payment_date, payment_mode, amount_paid, status, reference_note')
        .in('id', paymentIds);
      paymentsById = new Map((payRows || []).map((p) => [p.id, p]));
    }

    const detail = buildBillDetail({
      bill,
      items: bill.bill_items || [],
      allocations: allocations || [],
      paymentsById,
    });
    res.json(detail);
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to load bill details.' });
  }
});

// Farmer account correction / verification requests (read-only dispute filing)
app.get('/api/farmer/correction-requests', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const { data, error } = await backendDb
      .from('account_correction_requests')
      .select('id, request_code, bill_id, payment_id, ledger_entry_id, reference_number, request_type, description, status, admin_notes, created_at, reviewed_at')
      .eq('farmer_id', req.user.farmer_id)
      .order('created_at', { ascending: false })
      .limit(50);
    if (error) {
      if (String(error.message || '').includes('does not exist')) {
        return res.json({ items: [], migration_pending: true });
      }
      return res.status(500).json({ error: error.message });
    }
    res.json({ items: data || [], migration_pending: false });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to load correction requests.' });
  }
});

app.post('/api/farmer/correction-requests', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const farmerId = req.user.farmer_id;
    const allowedTypes = new Set(['bill_mismatch', 'payment_missing', 'balance_check', 'wrong_entry', 'other']);
    const requestType = allowedTypes.has(String(req.body?.request_type || '').trim())
      ? String(req.body.request_type).trim()
      : 'balance_check';
    const description = String(req.body?.description || '').trim();
    const referenceNumber = String(req.body?.reference_number || '').trim().slice(0, 64) || null;
    const billId = req.body?.bill_id || null;
    const paymentId = req.body?.payment_id || null;
    const ledgerEntryId = req.body?.ledger_entry_id || null;

    if (description.length < 5) {
      return res.status(400).json({ error: 'Please describe the issue or verification request (min 5 characters).' });
    }
    // Verify farmer owns any referenced records
    if (billId) {
      const { data: b } = await backendDb.from('bills').select('farmer_id').eq('id', billId).maybeSingle();
      if (!b || b.farmer_id !== farmerId) return res.status(403).json({ error: 'Referenced bill does not belong to your account.' });
    }
    if (paymentId) {
      const { data: p } = await backendDb.from('payments').select('farmer_id').eq('id', paymentId).maybeSingle();
      if (!p || p.farmer_id !== farmerId) return res.status(403).json({ error: 'Referenced payment does not belong to your account.' });
    }

    const requestCode = `CRQ-${Date.now().toString(36).toUpperCase()}-${crypto.randomBytes(2).toString('hex').toUpperCase()}`;
    const { data, error } = await backendDb
      .from('account_correction_requests')
      .insert({
        request_code: requestCode,
        farmer_id: farmerId,
        bill_id: billId,
        payment_id: paymentId,
        ledger_entry_id: ledgerEntryId,
        reference_number: referenceNumber,
        request_type: requestType,
        description: description.slice(0, 800),
        status: 'open',
      })
      .select()
      .single();
    if (error) return res.status(500).json({ error: error.message });

    await backendDb.from('audit_logs').insert({
      actor_role: 'farmer',
      actor_id: farmerId,
      action: 'FARMER_CORRECTION_REQUEST',
      entity_type: 'account_correction_requests',
      entity_id: data.id,
      details: { request_code: requestCode, request_type: requestType, reference_number: referenceNumber },
    });

    res.status(201).json({ request: data });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to submit correction request.' });
  }
});

// Admin Digital Passbook Control (role-gated)
app.get('/api/admin/passbook/:farmerId', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const range = resolveStatementRange({
      mode: req.query.mode || 'all',
      from: req.query.from,
      to: req.query.to,
    });
    const sortOrder = String(req.query.sort || 'asc').toLowerCase() === 'desc' ? 'desc' : 'asc';
    const payload = await loadRealPassbookPayload({
      farmerId: String(req.params.farmerId || '').trim(),
      mode: range.mode,
      from: range.from,
      to: range.to,
      sortOrder,
      includeCorrections: true,
    });
    if (!payload) return res.status(404).json({ error: 'Farmer account not found.' });
    res.json(payload);
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to load farmer passbook.' });
  }
});

app.get('/api/admin/passbook/:farmerId/statement.pdf', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const range = resolveStatementRange({
      mode: req.query.mode || 'all',
      from: req.query.from,
      to: req.query.to,
    });
    const payload = await loadRealPassbookPayload({
      farmerId: String(req.params.farmerId || '').trim(),
      mode: range.mode,
      from: range.from,
      to: range.to,
      sortOrder: 'asc',
    });
    if (!payload) return res.status(404).json({ error: 'Farmer account not found.' });
    const pdf = buildPassbookPdfBuffer({
      passbook: payload,
      business: {
        business_name: payload.business_name,
        phone: payload.business_phone,
        address: payload.business_address,
      },
      statementLabel: range.label,
    });
    const filename = `SKAS_Passbook_${String(payload.farmer_code || 'Account').replace(/[^A-Za-z0-9_-]/g, '_')}_${range.mode}.pdf`;
    res.setHeader('Content-Type', 'application/pdf');
    res.setHeader('Content-Disposition', `attachment; filename="${filename}"`);
    res.send(pdf);
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to generate PDF statement.' });
  }
});

app.get('/api/admin/passbook/:farmerId/export.csv', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const range = resolveStatementRange({
      mode: req.query.mode || 'all',
      from: req.query.from,
      to: req.query.to,
    });
    const payload = await loadRealPassbookPayload({
      farmerId: String(req.params.farmerId || '').trim(),
      mode: range.mode,
      from: range.from,
      to: range.to,
      sortOrder: 'asc',
    });
    if (!payload) return res.status(404).json({ error: 'Farmer account not found.' });
    const csv = buildPassbookCsv({
      passbook: payload,
      business: {
        business_name: payload.business_name,
        phone: payload.business_phone,
      },
    });
    const filename = `SKAS_Passbook_${String(payload.farmer_code || 'Account').replace(/[^A-Za-z0-9_-]/g, '_')}.csv`;
    res.setHeader('Content-Type', 'text/csv; charset=utf-8');
    res.setHeader('Content-Disposition', `attachment; filename="${filename}"`);
    res.send(csv);
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to export CSV statement.' });
  }
});

// Admin authorized credit/debit adjustment (atomic, idempotent, audited + after-commit alerts)
app.post('/api/admin/passbook/:farmerId/adjust', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const farmerId = String(req.params.farmerId || '').trim();
    const direction = String(req.body?.direction || '').trim().toLowerCase();
    const amount = Number(req.body?.amount || 0);
    const reason = String(req.body?.reason || '').trim();
    const entryLabel = String(req.body?.entry_label || '').trim() || (direction === 'debit' ? 'Debit Adjustment' : 'Credit Adjustment');
    const billId = req.body?.bill_id || null;
    const idempotencyKey = String(req.body?.idempotency_key || '').trim() || null;

    if (!['credit', 'debit'].includes(direction)) {
      return res.status(400).json({ error: 'direction must be either credit or debit.' });
    }
    if (!Number.isFinite(amount) || amount <= 0) {
      return res.status(400).json({ error: 'Adjustment amount must be greater than zero.' });
    }
    if (reason.length < 5) {
      return res.status(400).json({ error: 'An authorized adjustment reason (min 5 characters) is required.' });
    }

    const { data, error } = await backendDb.rpc('record_ledger_adjustment_atomic', {
      p_farmer_id: farmerId,
      p_staff_id: req.user.staff_id,
      p_staff_role: req.user.role,
      p_direction: direction,
      p_amount: amount,
      p_reason: reason,
      p_reference_no: req.body?.reference_number || null,
      p_bill_id: billId,
      p_idempotency_key: idempotencyKey,
      p_entry_label: entryLabel,
    });
    if (error) return res.status(400).json({ error: error.message });

    // Trigger push & WhatsApp strictly AFTER database transaction succeeds (and never for duplicate replay)
    if (!data?.duplicate) {
      void (async () => {
        try {
          const { data: farmer } = await backendDb
            .from('farmers')
            .select('id, full_name, mobile_number, whatsapp_consent, preferred_language')
            .eq('id', farmerId)
            .maybeSingle();
          if (!farmer) return;
          const balAfter = Number(data?.balance_after || 0).toFixed(2);
          const amtText = Number(amount).toFixed(2);
          const dirLabel = direction === 'debit' ? 'Debit Adjustment' : 'Credit Adjustment';
          await emitFarmerNotification({
            farmerId: farmer.id,
            title: `${dirLabel} Recorded`,
            message: `Dear ${farmer.full_name}, a ${dirLabel.toLowerCase()} of ₹${amtText} (${data?.reference_number}) was posted. Reason: ${reason}. Updated balance: ₹${balAfter}.`,
            category: 'account',
            eventType: 'balance_updated',
            dedupKey: `adj:${data?.entry_id}`,
            targetType: 'ledger',
            targetId: data?.entry_id,
            actionLabel: 'View Passbook',
            language: farmer.preferred_language || 'en',
            sentBy: req.user.staff_id,
          });
          if (farmer.whatsapp_consent && isWhatsAppConfigured()) {
            const toMobile = normalizeWaMobile(farmer.mobile_number);
            if (toMobile) {
              const bodyText = `Dear ${farmer.full_name}, a ${dirLabel} of Rs.${amtText} (Ref: ${data?.reference_number}) has been recorded on your Sri Kumaran Agro Service account. Updated balance: Rs.${balAfter}. Reason: ${reason}`;
              const sendRes = await sendWhatsAppCloudMessage({
                to: toMobile,
                templateName: readEnv('WHATSAPP_CUSTOM_TEMPLATE') || (WA_DEFAULT_TEMPLATES.find((t) => t.template_key === 'manual_custom')?.meta_template_name || 'skas_farmer_update'),
                languageCode: farmer.preferred_language === 'ta' ? 'ta' : 'en',
                bodyParameters: [farmer.full_name, bodyText],
              });
              await backendDb.from('whatsapp_message_logs').insert({
                farmer_id: farmer.id,
                message_type: 'custom',
                template_name: (WA_DEFAULT_TEMPLATES.find((t) => t.template_key === 'manual_custom')?.meta_template_name || 'skas_farmer_update'),
                recipient_mobile: toMobile,
                message_body: bodyText,
                status: sendRes.ok ? 'sent' : 'failed',
                provider_message_id: sendRes.providerMessageId || null,
                error_code: sendRes.errorCode || null,
                error_message: sendRes.errorMessage || null,
                dedup_key: `wa_adj:${data?.entry_id}`,
                sent_by: req.user.staff_id,
              });
            }
          }
        } catch (_e) { /* keep committed adjustment resilient */ }
      })();
    }

    res.status(201).json({ success: true, adjustment: data });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to record adjustment.' });
  }
});

app.get('/api/admin/correction-requests', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const statusFilter = String(req.query.status || 'all').trim();
    let q = backendDb
      .from('account_correction_requests')
      .select('*, farmers(full_name, farmer_code, mobile_number)')
      .order('created_at', { ascending: false })
      .limit(100);
    if (['open', 'under_review', 'resolved', 'rejected'].includes(statusFilter)) {
      q = q.eq('status', statusFilter);
    }
    const { data, error } = await q;
    if (error) {
      if (String(error.message || '').includes('does not exist')) {
        return res.json({ items: [], migration_pending: true });
      }
      return res.status(500).json({ error: error.message });
    }
    res.json({
      items: (data || []).map((r) => ({
        ...r,
        farmer_name: r.farmers?.full_name || '',
        farmer_code: r.farmers?.farmer_code || '',
        farmer_mobile: r.farmers?.mobile_number || '',
      })),
      migration_pending: false,
    });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to load correction requests.' });
  }
});

app.patch('/api/admin/correction-requests/:id', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  try {
    if (!backendDb) return res.status(503).json({ error: 'Database not configured' });
    const id = String(req.params.id || '').trim();
    const status = String(req.body?.status || '').trim();
    const adminNotes = String(req.body?.admin_notes || '').trim().slice(0, 800);
    if (!['under_review', 'resolved', 'rejected'].includes(status)) {
      return res.status(400).json({ error: 'status must be under_review, resolved, or rejected.' });
    }
    const { data, error } = await backendDb
      .from('account_correction_requests')
      .update({
        status,
        admin_notes: adminNotes || null,
        reviewed_by: req.user.staff_id,
        reviewed_at: new Date().toISOString(),
        updated_at: new Date().toISOString(),
      })
      .eq('id', id)
      .select()
      .single();
    if (error) return res.status(400).json({ error: error.message });

    await backendDb.from('audit_logs').insert({
      actor_role: req.user.role,
      actor_id: req.user.staff_id,
      action: 'REVIEW_CORRECTION_REQUEST',
      entity_type: 'account_correction_requests',
      entity_id: data.id,
      details: { status, admin_notes: adminNotes },
    });

    void emitFarmerNotification({
      farmerId: data.farmer_id,
      title: `Account Request ${status.replace('_', ' ').toUpperCase()}`,
      message: `Your account verification request ${data.request_code} is now ${status.replace('_', ' ')}.${adminNotes ? ` Note: ${adminNotes}` : ''}`,
      category: 'account',
      eventType: 'balance_updated',
      dedupKey: `crq:${data.id}:${status}`,
      targetType: 'ledger',
      targetId: data.id,
      actionLabel: 'View Passbook',
    });

    res.json({ request: data });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Failed to update correction request.' });
  }
});


// ─── PHASE 4: WhatsApp Business Automation Helpers & Retry Queue ────────────
let waRetryRunning = false;

async function resolveWaTemplate(templateKey, fallbackName = '') {
  try {
    const { data } = await backendDb
      .from('whatsapp_templates')
      .select('*')
      .eq('template_key', templateKey)
      .maybeSingle();
    if (data) return data;
  } catch { /* fallback if migration pending */ }
  const def = WA_DEFAULT_TEMPLATES.find((t) => t.template_key === templateKey);
  return def
    ? { ...def, meta_template_name: fallbackName || def.meta_template_name }
    : { template_key: templateKey, meta_template_name: fallbackName || 'skas_farmer_update', language_code: 'en', header_type: 'none', category: 'utility', is_enabled: true };
}

function getPublicBaseUrl() {
  return String(readEnv('PUBLIC_BASE_URL') || readEnv('APP_BASE_URL') || '')
    .trim()
    .replace(/\/+$/, '');
}

async function sendTrackedWhatsAppMessage({
  farmer,
  billId = null,
  paymentId = null,
  messageType = 'custom',
  templateKey = 'manual_custom',
  fallbackTemplateName = '',
  bodyText = '',
  bodyParameters = [],
  pdfBuffer = null,
  pdfFilename = null,
  signedPdfToken = null,
  dedupKey = null,
  reminderPeriodKey = null,
  deliveryStage = null,
  statementType = null,
  statementFrom = null,
  statementTo = null,
  campaignGroup = null,
  enforceQuietHours = false,
  sentBy = null,
  metadata = {},
}) {
  const nowIso = new Date().toISOString();
  const tpl = await resolveWaTemplate(templateKey, fallbackTemplateName);
  const publicBase = getPublicBaseUrl();
  const pdfUrl = signedPdfToken && publicBase ? `${publicBase}/api/whatsapp/documents/${signedPdfToken}` : null;

  const baseInsert = {
    farmer_id: farmer.id,
    bill_id: billId || null,
    payment_id: paymentId || null,
    message_type: messageType,
    template_name: tpl.meta_template_name,
    template_category: tpl.category || 'utility',
    language: tpl.language_code || 'en',
    recipient_mobile: String(farmer.mobile_number || ''),
    message_body: String(bodyText || '').slice(0, 4000),
    pdf_attached: Boolean(pdfBuffer || pdfUrl),
    pdf_filename: pdfFilename || null,
    pdf_url: pdfUrl,
    dedup_key: dedupKey || null,
    reminder_period_key: reminderPeriodKey || null,
    delivery_stage: deliveryStage || null,
    statement_type: statementType || null,
    statement_from: statementFrom || null,
    statement_to: statementTo || null,
    campaign_group: campaignGroup || null,
    sent_by: sentBy || null,
    metadata: metadata || {},
    sent_at: nowIso,
    updated_at: nowIso,
  };

  if (dedupKey) {
    const { data: dup } = await backendDb.from('whatsapp_message_logs').select('id, status').eq('dedup_key', dedupKey).maybeSingle();
    if (dup && dup.status !== 'failed') {
      return { ...dup, status: 'skipped_duplicate', error_message: 'Duplicate message prevented.' };
    }
  }

  if (!farmer.whatsapp_consent) {
    const { data: skipped } = await backendDb.from('whatsapp_message_logs').insert({
      ...baseInsert,
      status: 'skipped_opt_out',
      error_message: 'Farmer has opted out of WhatsApp messages.',
    }).select().single();
    return { ...(skipped || baseInsert), farmer_name: farmer.full_name || '', farmer_code: farmer.farmer_code || '' };
  }

  if (enforceQuietHours) {
    const { settings } = await loadCreditReminderConfig();
    const ist = getIstDateParts(new Date(), settings.timezone);
    if (isWithinQuietHours(ist.hour, settings.quiet_hours_start, settings.quiet_hours_end)) {
      const { data: quietLog } = await backendDb.from('whatsapp_message_logs').insert({
        ...baseInsert,
        status: 'skipped_quiet_hours',
        error_message: `Inside quiet hours (${settings.quiet_hours_start}:00-${settings.quiet_hours_end}:00 IST).`,
      }).select().single();
      return { ...(quietLog || baseInsert), farmer_name: farmer.full_name || '', farmer_code: farmer.farmer_code || '' };
    }
  }

  if (!isWhatsAppConfigured()) {
    const { data: uncfg } = await backendDb.from('whatsapp_message_logs').insert({
      ...baseInsert,
      status: 'skipped_not_configured',
      error_code: 'NOT_CONFIGURED',
      error_message: 'WHATSAPP_ACCESS_TOKEN or WHATSAPP_PHONE_NUMBER_ID not set in server environment variables.',
    }).select().single();
    return { ...(uncfg || baseInsert), farmer_name: farmer.full_name || '', farmer_code: farmer.farmer_code || '' };
  }

  // Validate mobile strictly before calling Meta
  try {
    normalizeWaMobile(farmer.mobile_number);
  } catch (err) {
    const { data: bad } = await backendDb.from('whatsapp_message_logs').insert({
      ...baseInsert,
      status: 'failed',
      error_code: 'INVALID_MOBILE',
      error_message: err.message,
    }).select().single();
    return { ...(bad || baseInsert), farmer_name: farmer.full_name || '', farmer_code: farmer.farmer_code || '' };
  }

  // Upload PDF to Meta Media API (falls back to short-lived signed HTTPS link if configured)
  let mediaId = null;
  let docLink = null;
  if (pdfBuffer) {
    const upload = await uploadWhatsAppMedia({ pdfBuffer, filename: pdfFilename || 'document.pdf' });
    if (upload.ok) mediaId = upload.mediaId;
    else if (pdfUrl) docLink = pdfUrl;
  } else if (pdfUrl) {
    docLink = pdfUrl;
  }

  const sendRes = await sendWhatsAppCloudMessage({
    mobile: farmer.mobile_number,
    templateName: tpl.meta_template_name,
    languageCode: tpl.language_code || 'en',
    bodyParameters,
    documentMediaId: tpl.header_type === 'document' ? mediaId : null,
    documentLink: tpl.header_type === 'document' && !mediaId ? docLink : null,
    documentFilename: tpl.header_type === 'document' ? pdfFilename : null,
    bodyText,
  });

  const finalStatus = sendRes.ok ? 'sent' : 'failed';
  const nextRetry = (!sendRes.ok && sendRes.retryable) ? computeNextWaRetryIso(1) : null;
  const { data: saved } = await backendDb.from('whatsapp_message_logs').insert({
    ...baseInsert,
    pdf_media_id: mediaId,
    provider_message_id: sendRes.providerMessageId || null,
    status: finalStatus,
    error_code: sendRes.ok ? null : (sendRes.errorCode || 'SEND_ERROR'),
    error_message: sendRes.ok ? null : (sendRes.errorMessage || 'WhatsApp dispatch failed.'),
    next_retry_at: nextRetry,
  }).select().single();
  return { ...(saved || baseInsert), farmer_name: farmer.full_name || '', farmer_code: farmer.farmer_code || '' };
}

async function sendWhatsAppBillById({ billId, staffId = null, attachPdf = true, allowDuplicate = false }) {
  const [{ data: bill }, { data: shop }] = await Promise.all([
    backendDb.from('bills').select('*, bill_items(*)').eq('id', billId).maybeSingle(),
    backendDb.from('business_settings').select('business_name, address, phone').eq('id', 1).maybeSingle(),
  ]);
  if (!bill) return { notFound: true, error: 'Bill not found.' };
  const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', bill.farmer_id).maybeSingle();
  if (!farmer) return { notFound: true, error: 'Farmer not found.' };

  const payload = buildWhatsAppBillPayload({
    farmer,
    bill,
    items: bill.bill_items || [],
    shopName: shop?.business_name || 'Sri Kumaran Agro Service',
  });
  const pdfBuffer = attachPdf ? buildBillPdfBuffer(farmer, bill, bill.bill_items || [], shop || {}) : null;
  const signedToken = jwtSecret ? createPdfAccessToken(jwtSecret, { type: 'bill', id: bill.id }, 86_400) : null;
  const log = await sendTrackedWhatsAppMessage({
    farmer,
    billId: bill.id,
    messageType: 'bill',
    templateKey: payload.templateKey,
    fallbackTemplateName: readEnv('WHATSAPP_BILL_TEMPLATE') || 'skas_bill_notification',
    bodyText: payload.bodyText,
    bodyParameters: payload.parameters,
    pdfBuffer,
    pdfFilename: payload.filename,
    signedPdfToken: signedToken,
    dedupKey: allowDuplicate ? null : `wa_bill_${bill.id}`,
    sentBy: staffId,
    metadata: { bill_number: bill.bill_number || '', total_amount: Number(bill.total_amount || 0) },
  });
  return { log };
}

async function autoSendWhatsAppBill(billId, staffId = null) {
  try {
    await sendWhatsAppBillById({ billId, staffId, attachPdf: true, allowDuplicate: false });
  } catch (err) {
    console.error('[SKAS WA Auto Bill]', err?.message || err);
  }
}

async function sendWhatsAppPaymentReceiptById({ paymentId, allocationText = 'Account Ledger (FIFO)', staffId = null, allowDuplicate = false }) {
  const [{ data: payment }, { data: shop }] = await Promise.all([
    backendDb.from('payments').select('*').eq('id', paymentId).maybeSingle(),
    backendDb.from('business_settings').select('business_name, address, phone').eq('id', 1).maybeSingle(),
  ]);
  if (!payment) return { notFound: true, error: 'Payment not found.' };
  const { data: farmer } = await backendDb.from('farmers').select('*').eq('id', payment.farmer_id).maybeSingle();
  if (!farmer) return { notFound: true, error: 'Farmer not found.' };

  const remaining = Number(farmer.outstanding_balance ?? payment.balance_after ?? 0);
  const payload = buildWhatsAppPaymentPayload({
    farmer,
    payment,
    allocationText,
    remainingBalance: remaining,
    shopName: shop?.business_name || 'Sri Kumaran Agro Service',
  });
  const pdfBuffer = buildPaymentReceiptPdfBuffer(farmer, payment, allocationText, remaining, shop || {});
  const signedToken = jwtSecret ? createPdfAccessToken(jwtSecret, { type: 'payment', id: payment.id, alloc: allocationText }, 86_400) : null;
  const log = await sendTrackedWhatsAppMessage({
    farmer,
    paymentId: payment.id,
    messageType: 'payment',
    templateKey: payload.templateKey,
    fallbackTemplateName: readEnv('WHATSAPP_PAYMENT_TEMPLATE') || 'skas_payment_receipt',
    bodyText: payload.bodyText,
    bodyParameters: payload.parameters,
    pdfBuffer,
    pdfFilename: payload.filename,
    signedPdfToken: signedToken,
    dedupKey: allowDuplicate ? null : `wa_payment_${payment.id}`,
    sentBy: staffId,
    metadata: { receipt_number: payment.receipt_number || '', amount_paid: Number(payment.amount_paid || 0), allocation: allocationText },
  });
  return { log };
}

async function sendWhatsAppCreditReminder({ farmer, bill, dueAmount, dueDate, stageKey, staffId = null, forceQuietHours = false }) {
  const dueNow = Number(dueAmount ?? bill?.balance_due ?? 0);
  if (dueNow <= 0.01) return null;
  const { data: fFull } = await backendDb.from('farmers').select('id, full_name, farmer_code, mobile_number, whatsapp_consent, reminders_paused, outstanding_balance').eq('id', farmer.id).maybeSingle();
  if (!fFull || fFull.reminders_paused) return null;
  const payload = buildWhatsAppReminderPayload({
    farmer: fFull,
    billNumber: bill?.bill_number || '',
    dueAmount: dueNow,
    dueDate,
    stageKey,
  });
  if (!payload) return null;
  return sendTrackedWhatsAppMessage({
    farmer: fFull,
    billId: bill?.id || null,
    messageType: 'reminder',
    templateKey: payload.templateKey,
    fallbackTemplateName: readEnv('WHATSAPP_REMINDER_TEMPLATE') || 'skas_payment_reminder',
    bodyText: payload.bodyText,
    bodyParameters: payload.parameters,
    dedupKey: `wa_cr_${bill?.id || fFull.id}_${stageKey}`,
    reminderPeriodKey: `${getIstDateParts().dateIso}_${bill?.id || 'acct'}_${stageKey}`,
    deliveryStage: stageKey,
    enforceQuietHours: !forceQuietHours,
    sentBy: staffId,
    metadata: { bill_number: bill?.bill_number || '', due_amount: dueNow, due_date: dueDate, stage_key: stageKey },
  });
}

async function buildFarmerStatementData({ farmer, statementType, fromDate, toDate, periodLabel }) {
  const ist = getIstDateParts();
  let from = fromDate || null;
  let to = toDate || null;
  if (statementType === 'daily') {
    from = from || ist.dateIso;
    to = to || ist.dateIso;
  } else if (statementType === 'monthly') {
    from = from || `${ist.monthIso}-01`;
    to = to || ist.dateIso;
  }
  const [{ data: shop }, { data: ledger }, { data: bills }, { data: payments }] = await Promise.all([
    backendDb.from('business_settings').select('business_name, address, phone').eq('id', 1).maybeSingle(),
    backendDb.from('account_ledger').select('*').eq('farmer_id', farmer.id).order('txn_date', { ascending: true }),
    backendDb.from('bills').select('*').eq('farmer_id', farmer.id).eq('is_cancelled', false).order('bill_date', { ascending: false }),
    backendDb.from('payments').select('*').eq('farmer_id', farmer.id).order('payment_date', { ascending: false }),
  ]);

  const inRange = (dtStr) => {
    const d = String(dtStr || '').slice(0, 10);
    if (from && d < from) return false;
    if (to && d > to) return false;
    return true;
  };

  let rows = [];
  if (statementType === 'bill_wise') {
    rows = (bills || []).filter((b) => Number(b.balance_due || 0) > 0.01 && inRange(b.bill_date)).map((b) => ({
      date: String(b.bill_date || '').slice(0, 10),
      ref: b.bill_number || '',
      amount: Number(b.balance_due || 0),
      description: `Due: ${String(b.due_date || '-').slice(0, 10)} | Total: ${Number(b.total_amount || 0).toFixed(2)}`,
    }));
  } else if (statementType === 'payment_history') {
    rows = (payments || []).filter((p) => inRange(p.payment_date || p.created_at)).map((p) => ({
      date: String(p.payment_date || p.created_at || '').slice(0, 10),
      ref: p.receipt_number || '',
      amount: Number(p.amount_paid || 0),
      description: `${String(p.payment_mode || 'cash').toUpperCase()} ${p.reference_note || ''}`.trim(),
    }));
  } else {
    rows = (ledger || []).filter((l) => inRange(l.txn_date)).map((l) => ({
      date: String(l.txn_date || '').slice(0, 10),
      ref: l.reference_number || '',
      debit: Number(l.debit_amount || 0),
      credit: Number(l.credit_amount || 0),
      balance: Number(l.running_balance || 0),
      description: l.description || '',
    }));
  }

  const totalPurchases = (bills || []).filter((b) => inRange(b.bill_date)).reduce((s, b) => s + Number(b.total_amount || 0), 0);
  const totalPaid = (payments || []).filter((p) => inRange(p.payment_date || p.created_at)).reduce((s, p) => s + Number(p.amount_paid || 0), 0);
  const summary = {
    opening_balance: Number(farmer.opening_balance || 0),
    total_purchases: Math.round(totalPurchases * 100) / 100,
    total_paid: Math.round(totalPaid * 100) / 100,
    closing_balance: Number(farmer.outstanding_balance || 0),
  };
  return {
    shop: shop || {},
    fromDate: from,
    toDate: to,
    periodLabel: periodLabel || (from && to ? `${from} to ${to}` : ist.monthIso),
    rows,
    summary,
  };
}

async function retryWhatsAppLogRow(existing, staffId = null) {
  let mediaId = existing.pdf_media_id || null;
  let docLink = existing.pdf_url || null;
  let filename = existing.pdf_filename || null;
  const tpl = await resolveWaTemplate(
    existing.message_type === 'bill' ? 'bill_generated'
      : existing.message_type === 'payment' ? 'payment_receipt'
      : existing.message_type === 'statement' ? 'account_statement'
      : existing.message_type === 'bulk' ? 'bulk_notice'
      : 'manual_custom',
    existing.template_name || '',
  );

  if (existing.bill_id && !mediaId && isWhatsAppConfigured()) {
    const { data: bill } = await backendDb.from('bills').select('*, bill_items(*)').eq('id', existing.bill_id).maybeSingle();
    const { data: farmer } = bill ? await backendDb.from('farmers').select('*').eq('id', bill.farmer_id).maybeSingle() : { data: null };
    if (bill && farmer) {
      const pdfBuf = buildBillPdfBuffer(farmer, bill, bill.bill_items || []);
      filename = filename || `SKAS_Bill_${bill.bill_number || 'invoice'}.pdf`;
      const up = await uploadWhatsAppMedia({ pdfBuffer: pdfBuf, filename });
      if (up.ok) mediaId = up.mediaId;
    }
  }

  const sendRes = await sendWhatsAppCloudMessage({
    mobile: existing.recipient_mobile,
    templateName: existing.template_name || undefined,
    languageCode: existing.language || tpl.language_code || 'en',
    documentMediaId: mediaId,
    documentLink: !mediaId ? docLink : null,
    documentFilename: filename,
    bodyText: existing.message_body,
  });

  const attempts = Number(existing.retry_count || 0) + 1;
  const status = sendRes.ok ? 'sent' : 'failed';
  const nextRetry = (!sendRes.ok && sendRes.retryable && attempts < 3) ? computeNextWaRetryIso(attempts) : null;
  const { data: updated } = await backendDb
    .from('whatsapp_message_logs')
    .update({
      status,
      provider_message_id: sendRes.providerMessageId || existing.provider_message_id,
      pdf_media_id: mediaId,
      error_code: sendRes.ok ? null : (sendRes.errorCode || 'RETRY_FAILED'),
      error_message: sendRes.ok ? null : (sendRes.errorMessage || 'Retry failed.'),
      retry_count: attempts,
      next_retry_at: nextRetry,
      sent_by: staffId || existing.sent_by,
      updated_at: new Date().toISOString(),
    })
    .eq('id', existing.id)
    .select()
    .single();
  return updated;
}

async function processDueWhatsAppRetries() {
  if (!backendDb || !isWhatsAppConfigured() || waRetryRunning) return;
  waRetryRunning = true;
  try {
    const { data: due } = await backendDb
      .from('whatsapp_message_logs')
      .select('*')
      .eq('status', 'failed')
      .lt('retry_count', 3)
      .not('next_retry_at', 'is', null)
      .lte('next_retry_at', new Date().toISOString())
      .order('next_retry_at', { ascending: true })
      .limit(10);
    for (const row of due || []) {
      await retryWhatsAppLogRow(row, null);
    }
  } catch (_e) { /* keep timer resilient */ }
  finally {
    waRetryRunning = false;
  }
}

  return {
    app,
    handle: (req) => app.handle(req),
    listRoutes: () => app.listRoutes(),
    backendConfigured: Boolean(backendDb),
    probeDatabaseConnection,
    buildHealthPayload,
    processDueScheduledCampaigns,
    runAutomatedCreditReminderScheduler,
    processDueWhatsAppRetries,
    resolveWaTemplate,
    getWhatsAppProviderStatus,
    getPushProviderStatus,
    isMiniMothConfigured,
    isWhatsAppConfigured,
    isFcmConfigured,
  };
}
