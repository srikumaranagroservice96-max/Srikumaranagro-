import { readEnv } from "../env.js";
/**
 * Official MiniMoth OTP Integration (Backend Only — NEVER expose API keys to APK/frontend)
 *
 * Verified against official MiniMoth docs (https://minimoth.dev):
 *   - Base URL: https://api.minimoth.dev
 *   - Auth header: X-Api-Key: mm_live_... (or mm_test_...)
 *   - Send OTP:   POST /v1/otp/send   { "phone": "+919876543210" }
 *   - Verify OTP: POST /v1/otp/verify { "phone": "+919876543210", "code": "123456" }
 *   - Status:     GET  /v1/otp/status/{otp_id} (optional)
 *
 * Note: MiniMoth delivers WhatsApp-first with automatic TRAI DLT-compliant SMS fallback
 * using MiniMoth's managed sender infrastructure, so MINIMOTH_SENDER_ID and
 * MINIMOTH_TEMPLATE_ID are NOT required or accepted by the official API.
 */

export const DEFAULT_MINIMOTH_API_URL = 'https://api.minimoth.dev';
const REQUEST_TIMEOUT_MS = 10000;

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
  const apiKey = String(readEnv("MINIMOTH_API_KEY") || '').trim();
  const rawBaseUrl = String(readEnv("MINIMOTH_API_URL") || DEFAULT_MINIMOTH_API_URL).trim();
  const baseUrl = rawBaseUrl.replace(/\/+$/, '');
  return { apiKey, baseUrl };
}

export function isMiniMothConfigured() {
  return getMiniMothConfig().apiKey.length > 0;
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

function extractApiError(payload) {
  if (!payload || typeof payload !== 'object') return { code: '', message: '' };
  if (payload.error && typeof payload.error === 'object') {
    return {
      code: String(payload.error.code || ''),
      message: String(payload.error.message || ''),
    };
  }
  return {
    code: String(payload.code || ''),
    message: String(payload.error || payload.message || ''),
  };
}

async function callMiniMoth(path, { method = 'POST', body = undefined } = {}) {
  const { apiKey, baseUrl } = getMiniMothConfig();
  if (!apiKey) {
    throw new MiniMothError(
      'MiniMoth API is not configured on the backend server. Set MINIMOTH_API_KEY in server environment variables.',
      { status: 503, code: 'MINIMOTH_NOT_CONFIGURED' },
    );
  }
  if (!/^https:\/\//i.test(baseUrl) && !/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/i.test(baseUrl)) {
    throw new MiniMothError(
      'MINIMOTH_API_URL must use HTTPS.',
      { status: 503, code: 'MINIMOTH_INVALID_URL' },
    );
  }

  let resp;
  try {
    resp = await fetch(`${baseUrl}${path}`, {
      method,
      headers: {
        'X-Api-Key': apiKey,
        'Content-Type': 'application/json',
        Accept: 'application/json',
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
  } catch (err) {
    const isTimeout = err?.name === 'TimeoutError' || err?.name === 'AbortError';
    throw new MiniMothError(
      isTimeout
        ? 'MiniMoth OTP service timed out. Please retry shortly.'
        : 'Unable to reach MiniMoth OTP service. Please try again shortly.',
      { status: 503, code: isTimeout ? 'MINIMOTH_TIMEOUT' : 'MINIMOTH_UNAVAILABLE' },
    );
  }

  const data = await resp.json().catch(() => ({}));
  return { resp, data };
}

/**
 * Triggers real OTP delivery via MiniMoth (WhatsApp first, automatic SMS fallback).
 */
export async function sendMiniMothOtp(mobile10) {
  const phone = toIndianE164(mobile10);
  const { resp, data } = await callMiniMoth('/v1/otp/send', {
    method: 'POST',
    body: { phone },
  });

  if (resp.ok) {
    return {
      otpId: data?.otp_id ? String(data.otp_id) : null,
      channel: data?.channel ? String(data.channel) : 'whatsapp_or_sms',
      expiresInSeconds: Number(data?.expires_in_seconds) > 0 ? Number(data.expires_in_seconds) : 300,
    };
  }

  const { code, message } = extractApiError(data);
  if (resp.status === 401) {
    throw new MiniMothError('MiniMoth API authentication failed. Verify MINIMOTH_API_KEY on the backend.', {
      status: 503,
      code: 'MINIMOTH_UNAUTHORIZED',
    });
  }
  if (resp.status === 403 || code === 'REGION_NOT_ENABLED') {
    throw new MiniMothError('MiniMoth OTP delivery is not enabled for this region (+91).', {
      status: 503,
      code: code || 'REGION_NOT_ENABLED',
    });
  }
  if (resp.status === 422 || code === 'INVALID_PHONE') {
    throw new MiniMothError('Enter a valid 10-digit Indian mobile number.', {
      status: 400,
      code: 'INVALID_PHONE',
    });
  }
  if (resp.status === 429) {
    throw new MiniMothError('Too many OTP requests. Please wait a minute before trying again.', {
      status: 429,
      code: code || 'RATE_LIMITED',
    });
  }
  if (resp.status >= 500) {
    throw new MiniMothError('MiniMoth API is temporarily unavailable. Please try again shortly.', {
      status: 503,
      code: code || 'MINIMOTH_UNAVAILABLE',
    });
  }
  throw new MiniMothError(message || 'OTP SMS delivery failed. Please try again.', {
    status: 502,
    code: code || 'OTP_SEND_FAILED',
  });
}

/**
 * Verifies a 6-digit OTP using MiniMoth's official POST /v1/otp/verify endpoint.
 * Never returns MiniMoth's raw session tokens to the client; caller issues SKAS JWT.
 */
export async function verifyMiniMothOtp(mobile10, otpCode) {
  const phone = toIndianE164(mobile10);
  const code = String(otpCode || '').trim();
  if (!/^\d{6}$/.test(code)) {
    throw new MiniMothError('Enter the 6-digit OTP sent to your mobile.', {
      status: 400,
      code: 'INVALID_OTP_FORMAT',
    });
  }

  const { resp, data } = await callMiniMoth('/v1/otp/verify', {
    method: 'POST',
    body: { phone, code },
  });

  if (resp.ok && (data?.access_token || data?.identity_id || data?.verified === true)) {
    return {
      verified: true,
      identityId: data?.identity_id ? String(data.identity_id) : null,
    };
  }

  const { code: errCode, message } = extractApiError(data);
  if (resp.status === 401 && errCode !== 'INVALID_OTP' && !/otp|code/i.test(message)) {
    throw new MiniMothError('MiniMoth API authentication failed. Verify MINIMOTH_API_KEY on the backend.', {
      status: 503,
      code: 'MINIMOTH_UNAUTHORIZED',
    });
  }
  if (errCode === 'OTP_EXPIRED' || errCode === 'OTP_NOT_FOUND' || /expired|not found/i.test(message)) {
    throw new MiniMothError('OTP expired. Please request a new OTP.', {
      status: 400,
      code: errCode || 'OTP_EXPIRED',
      incrementAttempt: false,
    });
  }
  if (errCode === 'INVALID_OTP' || resp.status === 400 || resp.status === 401 || resp.status === 422) {
    throw new MiniMothError('Invalid OTP. Please check the 6-digit code and try again.', {
      status: 401,
      code: errCode || 'INVALID_OTP',
      incrementAttempt: true,
    });
  }
  if (resp.status === 429) {
    throw new MiniMothError('Too many attempts. Please wait and request a new OTP.', {
      status: 429,
      code: errCode || 'TOO_MANY_ATTEMPTS',
    });
  }
  throw new MiniMothError('MiniMoth API is temporarily unavailable. Please try again shortly.', {
    status: 503,
    code: errCode || 'MINIMOTH_UNAVAILABLE',
  });
}

/**
 * Check OTP delivery routing status (whatsapp vs sms) via official GET /v1/otp/status/:otp_id.
 * Returns only safe delivery metadata — never OTP codes or raw provider tokens.
 */
export async function getMiniMothOtpStatus(otpId) {
  const safeId = String(otpId || '').trim();
  if (!safeId || !/^[a-zA-Z0-9_-]{4,128}$/.test(safeId)) {
    throw new MiniMothError('Invalid OTP tracking ID.', {
      status: 400,
      code: 'INVALID_OTP_ID',
    });
  }
  const { resp, data } = await callMiniMoth(`/v1/otp/status/${encodeURIComponent(safeId)}`, {
    method: 'GET',
  });
  if (resp.status === 404) {
    return null;
  }
  if (!resp.ok) {
    const { code, message } = extractApiError(data);
    if (resp.status === 401) {
      throw new MiniMothError('MiniMoth API authentication failed. Verify MINIMOTH_API_KEY on the backend.', {
        status: 503,
        code: 'MINIMOTH_UNAUTHORIZED',
      });
    }
    throw new MiniMothError(message || 'Unable to fetch OTP delivery status.', {
      status: resp.status === 429 ? 429 : 503,
      code: code || 'OTP_STATUS_FAILED',
    });
  }
  return {
    otp_id: data?.otp_id ? String(data.otp_id) : safeId,
    status: data?.status ? String(data.status) : 'unknown',
    channel: data?.channel ? String(data.channel) : 'whatsapp_or_sms',
    expires_at: data?.expires_at ? String(data.expires_at) : null,
    verified: Boolean(data?.verified),
  };
}
