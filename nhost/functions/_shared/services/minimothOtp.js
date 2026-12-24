import { MiniMoth, MiniMothError as SdkMiniMothError } from '@minimoth/sdk-node';
import { readEnv } from '../env.js';

/**
 * Official MiniMoth Node.js SDK Integration (@minimoth/sdk-node v0.5.0)
 * Backend Only — MINIMOTH_API_KEY is read strictly from server environment variables.
 * Never exposed to frontend JS, React/PWA env vars, Android APK, GraphQL, or logs.
 */

export const DEFAULT_MINIMOTH_API_URL = 'https://api.minimoth.dev';
const REQUEST_TIMEOUT_MS = 10000;

let cachedClient = null;
let cachedApiKey = '';
let clientFactoryOverride = null;

export function setMiniMothClientFactory(factory) {
  clientFactoryOverride = typeof factory === 'function' ? factory : null;
  cachedClient = null;
  cachedApiKey = '';
}

export class MiniMothError extends Error {
  constructor(message, { status = 502, code = 'MINIMOTH_ERROR', incrementAttempt = false } = {}) {
    super(message);
    this.name = 'MiniMothError';
    this.status = status;
    this.code = code;
    this.incrementAttempt = incrementAttempt;
  }
}

export function getMiniMothConfig() {
  const apiKey = String(readEnv('MINIMOTH_API_KEY') || '').trim();
  const rawBaseUrl = String(readEnv('MINIMOTH_API_URL') || DEFAULT_MINIMOTH_API_URL).trim();
  const baseUrl = rawBaseUrl.replace(/\/+$/, '');
  return { apiKey, baseUrl };
}

export function isMiniMothUrlValid(baseUrl) {
  const raw = String(baseUrl || '').trim();
  if (!raw) return false;
  try {
    const parsed = new URL(raw);
    if (parsed.protocol === 'https:') return Boolean(parsed.hostname);
    if (parsed.protocol === 'http:') {
      return parsed.hostname === 'localhost' || parsed.hostname === '127.0.0.1';
    }
    return false;
  } catch {
    return false;
  }
}

export function isMiniMothConfigured() {
  const { apiKey } = getMiniMothConfig();
  return apiKey.length > 0;
}

export function normalizeIndianMobile10(input) {
  const digits = String(input || '').replace(/\D/g, '');
  const clean =
    digits.length === 12 && digits.startsWith('91')
      ? digits.slice(2)
      : digits.length === 11 && digits.startsWith('0')
        ? digits.slice(1)
        : digits;
  if (!/^[6-9]\d{9}$/.test(clean)) {
    throw new MiniMothError('Enter a valid 10-digit Indian mobile number.', {
      status: 400,
      code: 'INVALID_PHONE',
    });
  }
  return clean;
}

export function toIndianE164(mobileInput) {
  return `+91${normalizeIndianMobile10(mobileInput)}`;
}

function getMiniMothClient() {
  const { apiKey } = getMiniMothConfig();
  if (!apiKey) {
    throw new MiniMothError(
      'MiniMoth API is not configured on the backend server. Set MINIMOTH_API_KEY in Nhost Dashboard Secrets.',
      { status: 503, code: 'MINIMOTH_NOT_CONFIGURED' },
    );
  }
  if (clientFactoryOverride) {
    return clientFactoryOverride({ apiKey });
  }
  if (!cachedClient || cachedApiKey !== apiKey) {
    cachedClient = new MiniMoth({
      apiKey,
      logLevel: 'silent',
      session: {
        validateMode: 'recheck_1m',
      },
    });
    cachedApiKey = apiKey;
  }
  return cachedClient;
}

function withTimeout(promise, label) {
  let timer;
  const timeoutPromise = new Promise((_, reject) => {
    timer = setTimeout(() => {
      const err = new Error(`${label} timed out`);
      err.name = 'TimeoutError';
      reject(err);
    }, REQUEST_TIMEOUT_MS);
  });
  return Promise.race([promise, timeoutPromise]).finally(() => clearTimeout(timer));
}

function mapSdkCodeToError(code, fallbackMessage = '', httpStatus = 502) {
  const normalized = String(code || '').toUpperCase();
  switch (normalized) {
    case 'MISSING_API_KEY':
      return new MiniMothError(
        'MiniMoth API is not configured on the backend server. Set MINIMOTH_API_KEY in Nhost Dashboard Secrets.',
        { status: 503, code: 'MINIMOTH_NOT_CONFIGURED' },
      );
    case 'INVALID_API_KEY':
      return new MiniMothError(
        'MiniMoth API authentication failed. Verify MINIMOTH_API_KEY in Nhost Dashboard Secrets.',
        { status: 503, code: 'MINIMOTH_UNAUTHORIZED' },
      );
    case 'INVALID_PHONE':
      return new MiniMothError('Enter a valid 10-digit Indian mobile number.', {
        status: 400,
        code: 'INVALID_PHONE',
      });
    case 'INVALID_OTP':
    case 'INVALID_OTP_CODE':
      return new MiniMothError('Invalid OTP. Please check the 6-digit code and try again.', {
        status: 401,
        code: 'INVALID_OTP',
        incrementAttempt: true,
      });
    case 'OTP_NOT_FOUND':
    case 'OTP_REQUEST_NOT_FOUND':
    case 'OTP_EXPIRED':
      return new MiniMothError('OTP expired. Please request a new OTP.', {
        status: 400,
        code: 'OTP_EXPIRED',
        incrementAttempt: false,
      });
    case 'OTP_RATE_LIMITED':
    case 'VERIFY_RATE_LIMITED':
    case 'RATE_LIMITED':
      return new MiniMothError('Too many OTP requests. Please wait a minute before trying again.', {
        status: 429,
        code: normalized,
      });
    case 'INSUFFICIENT_BALANCE':
      return new MiniMothError(
        'OTP provider balance is exhausted. Please contact Sri Kumaran Agro Service administrator.',
        { status: 503, code: 'INSUFFICIENT_BALANCE' },
      );
    case 'SPEND_CAP_REACHED':
      return new MiniMothError(
        'OTP provider spending cap reached. Please contact Sri Kumaran Agro Service administrator.',
        { status: 503, code: 'SPEND_CAP_REACHED' },
      );
    case 'REGION_NOT_ENABLED':
    case 'INTERNATIONAL_WHATSAPP_BLOCKED':
      return new MiniMothError('MiniMoth OTP delivery is not enabled for this region (+91).', {
        status: 503,
        code: normalized,
      });
    case 'WHATSAPP_ACCOUNT_REQUIRED':
      return new MiniMothError('No WhatsApp account found for this number and SMS fallback is unavailable.', {
        status: 503,
        code: normalized,
      });
    case 'INVALID_ACCESS_TOKEN':
    case 'MISSING_ACCESS_TOKEN':
    case 'MISSING_REFRESH_TOKEN':
    case 'SESSION_EXPIRED':
      return new MiniMothError('Your session expired. Please sign in again.', {
        status: 401,
        code: normalized,
      });
    case 'SMS_FAILED':
    case 'INTERNATIONAL_WHATSAPP_FAILED':
      return new MiniMothError('OTP delivery failed temporarily. Please try again shortly.', {
        status: 503,
        code: normalized,
      });
    case 'NETWORK_ERROR':
      return new MiniMothError('Unable to reach MiniMoth OTP service. Please try again shortly.', {
        status: 503,
        code: 'MINIMOTH_UNAVAILABLE',
      });
    default:
      if (httpStatus === 401) {
        return new MiniMothError(
          'MiniMoth API authentication failed. Verify MINIMOTH_API_KEY in Nhost Dashboard Secrets.',
          { status: 503, code: 'MINIMOTH_UNAUTHORIZED' },
        );
      }
      if (httpStatus === 429) {
        return new MiniMothError('Too many OTP requests. Please wait a minute before trying again.', {
          status: 429,
          code: normalized || 'RATE_LIMITED',
        });
      }
      if (httpStatus >= 500) {
        return new MiniMothError('MiniMoth OTP service is temporarily unavailable. Please try again shortly.', {
          status: 503,
          code: normalized || 'MINIMOTH_UNAVAILABLE',
        });
      }
      return new MiniMothError(fallbackMessage || 'MiniMoth OTP request failed. Please try again.', {
        status: 502,
        code: normalized || 'MINIMOTH_ERROR',
      });
  }
}

function logSafeMiniMothError(action, err) {
  console.error(JSON.stringify({
    ts: new Date().toISOString(),
    level: 'error',
    service: 'minimoth',
    action,
    code: String(err?.code || 'UNKNOWN_ERROR').slice(0, 64),
    status_code: Number(err?.statusCode || err?.status || 0),
    request_id: err?.requestId ? String(err.requestId).slice(0, 64) : undefined,
  }));
}

function wrapMiniMothError(err, action = 'sdk') {
  if (err instanceof MiniMothError) return err;
  logSafeMiniMothError(action, err);
  if (err?.name === 'TimeoutError' || err?.name === 'AbortError') {
    return new MiniMothError('MiniMoth OTP service timed out. Please retry shortly.', {
      status: 503,
      code: 'MINIMOTH_TIMEOUT',
    });
  }
  if (err instanceof SdkMiniMothError || (err?.code && typeof err?.statusCode === 'number')) {
    return mapSdkCodeToError(err.code, err.message, err.statusCode);
  }
  return new MiniMothError('Unable to reach MiniMoth OTP service. Please try again shortly.', {
    status: 503,
    code: 'MINIMOTH_UNAVAILABLE',
  });
}

function computeExpiresInSeconds(expiresAt) {
  if (!expiresAt) return 300;
  const ms = expiresAt instanceof Date ? expiresAt.getTime() : Date.parse(String(expiresAt));
  if (!Number.isFinite(ms)) return 300;
  const diff = Math.round((ms - Date.now()) / 1000);
  return diff > 0 ? Math.min(Math.max(diff, 30), 3600) : 300;
}

export async function sendMiniMothOtp(mobileInput) {
  const phone = toIndianE164(mobileInput);
  const mm = getMiniMothClient();
  try {
    const result = await withTimeout(mm.otp.send({ phone }), 'MiniMoth otp.send');
    const expiresAtDate = result?.expiresAt instanceof Date
      ? result.expiresAt
      : result?.expiresAt
        ? new Date(result.expiresAt)
        : new Date(Date.now() + 300 * 1000);
    return {
      otpId: result?.otpId ? String(result.otpId) : null,
      expiresAt: expiresAtDate.toISOString(),
      expiresInSeconds: computeExpiresInSeconds(expiresAtDate),
      channel: 'whatsapp_or_sms',
    };
  } catch (err) {
    throw wrapMiniMothError(err, 'otp.send');
  }
}

export async function verifyMiniMothOtp(mobileInput, otpCode) {
  const phone = toIndianE164(mobileInput);
  const otp = String(otpCode || '').trim();
  if (!/^\d{6}$/.test(otp)) {
    throw new MiniMothError('Enter the 6-digit OTP sent to your mobile.', {
      status: 400,
      code: 'INVALID_OTP_FORMAT',
    });
  }
  const mm = getMiniMothClient();
  try {
    const result = await withTimeout(mm.otp.verify({ phone, otp }), 'MiniMoth otp.verify');
    if (!result || result.valid !== true) {
      throw mapSdkCodeToError(result?.code || 'INVALID_OTP');
    }
    const expiresAtDate = result.expiresAt instanceof Date
      ? result.expiresAt
      : result.expiresAt
        ? new Date(result.expiresAt)
        : new Date(Date.now() + 15 * 60 * 1000);
    return {
      verified: true,
      accessToken: String(result.accessToken || ''),
      refreshToken: String(result.refreshToken || ''),
      sessionId: result.sessionId ? String(result.sessionId) : null,
      identityId: result.identityId ? String(result.identityId) : null,
      expiresAt: expiresAtDate.toISOString(),
    };
  } catch (err) {
    throw wrapMiniMothError(err, 'otp.verify');
  }
}

export async function getMiniMothOtpStatus(otpId) {
  const safeId = String(otpId || '').trim();
  if (!safeId || !/^[a-zA-Z0-9_-]{4,128}$/.test(safeId)) {
    throw new MiniMothError('Invalid OTP tracking ID.', {
      status: 400,
      code: 'INVALID_OTP_ID',
    });
  }
  const mm = getMiniMothClient();
  try {
    const status = await withTimeout(mm.otp.status(safeId), 'MiniMoth otp.status');
    return {
      otp_id: status?.otpId ? String(status.otpId) : safeId,
      status: status?.status ? String(status.status) : 'unknown',
      channel: status?.channel ? String(status.channel) : 'whatsapp_or_sms',
      delivered_at: status?.deliveredAt ? String(status.deliveredAt) : null,
      verified: status?.status === 'delivered',
    };
  } catch (err) {
    const wrapped = wrapMiniMothError(err, 'otp.status');
    if (wrapped.code === 'OTP_EXPIRED') return null;
    throw wrapped;
  }
}

export async function validateMiniMothSession(accessToken) {
  const token = String(accessToken || '').trim();
  if (!token) {
    throw new MiniMothError('Authentication required.', { status: 401, code: 'MISSING_ACCESS_TOKEN' });
  }
  const mm = getMiniMothClient();
  try {
    const session = await withTimeout(mm.session.validate(token), 'MiniMoth session.validate');
    return {
      projectId: String(session.projectId || ''),
      sessionId: String(session.sessionId || ''),
      identityId: session.identityId ? String(session.identityId) : null,
      expiresAt: session.expiresAt instanceof Date ? session.expiresAt.toISOString() : String(session.expiresAt || ''),
      newTokens: session.newTokens || null,
    };
  } catch (err) {
    throw wrapMiniMothError(err, 'session.validate');
  }
}

export async function refreshMiniMothSession(refreshToken) {
  const token = String(refreshToken || '').trim();
  if (!token) {
    throw new MiniMothError('Refresh token missing.', { status: 401, code: 'MISSING_REFRESH_TOKEN' });
  }
  const mm = getMiniMothClient();
  try {
    const fresh = await withTimeout(mm.session.refresh(token), 'MiniMoth session.refresh');
    const expiresAtDate = fresh?.expiresAt instanceof Date
      ? fresh.expiresAt
      : fresh?.expiresAt
        ? new Date(fresh.expiresAt)
        : new Date(Date.now() + 15 * 60 * 1000);
    return {
      accessToken: String(fresh.accessToken || ''),
      refreshToken: String(fresh.refreshToken || ''),
      expiresAt: expiresAtDate.toISOString(),
    };
  } catch (err) {
    throw wrapMiniMothError(err, 'session.refresh');
  }
}

export async function logoutMiniMothSession({ accessToken, refreshToken }) {
  const at = String(accessToken || '').trim();
  const rt = String(refreshToken || '').trim();
  if (!at || !rt) return;
  const mm = getMiniMothClient();
  try {
    await withTimeout(mm.session.logout({ accessToken: at, refreshToken: rt }), 'MiniMoth session.logout');
  } catch {
    // Best-effort provider revocation; local session row is always marked revoked.
  }
}

export async function probeMiniMothProvider({ fetchImpl = globalThis.fetch } = {}) {
  const configured = isMiniMothConfigured();
  if (!configured) {
    return { ok: false, configured: false, available: false, provider: 'minimoth', status: 0, error: 'minimoth_api_key_missing' };
  }
  const { baseUrl } = getMiniMothConfig();
  if (!isMiniMothUrlValid(baseUrl)) {
    return { ok: false, configured: false, available: false, provider: 'minimoth', status: 0, error: 'invalid_url' };
  }
  try {
    const resp = await fetchImpl(`${baseUrl}/.well-known/jwks.json`, {
      method: 'GET',
      headers: { Accept: 'application/json' },
      signal: AbortSignal.timeout(5000),
    });
    const reachable = resp.status > 0 && resp.status < 500;
    return {
      ok: reachable,
      configured: true,
      available: reachable,
      provider: 'minimoth',
      status: resp.status,
      error: reachable ? null : `http_${resp.status}`,
    };
  } catch {
    return {
      ok: false,
      configured: true,
      available: false,
      provider: 'minimoth',
      status: 0,
      error: 'unreachable',
    };
  }
}
