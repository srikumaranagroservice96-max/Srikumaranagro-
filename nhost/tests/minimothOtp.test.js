import { describe, it, beforeEach, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_MINIMOTH_API_URL,
  MiniMothError,
  getMiniMothOtpStatus,
  isMiniMothConfigured,
  normalizeIndianMobile10,
  sendMiniMothOtp,
  toIndianE164,
  verifyMiniMothOtp,
} from '../functions/_shared/services/minimothOtp.js';

const ORIGINAL_FETCH = globalThis.fetch;
const ORIGINAL_KEY = process.env.MINIMOTH_API_KEY;
const ORIGINAL_URL = process.env.MINIMOTH_API_URL;

function mockFetchJson(status, payload) {
  let captured = null;
  globalThis.fetch = async (url, init) => {
    captured = { url, init };
    return {
      ok: status >= 200 && status < 300,
      status,
      json: async () => payload,
    };
  };
  return () => captured;
}

beforeEach(() => {
  process.env.MINIMOTH_API_KEY = 'mm_test_secret_key';
  delete process.env.MINIMOTH_API_URL;
});

afterEach(() => {
  globalThis.fetch = ORIGINAL_FETCH;
  if (ORIGINAL_KEY === undefined) delete process.env.MINIMOTH_API_KEY;
  else process.env.MINIMOTH_API_KEY = ORIGINAL_KEY;
  if (ORIGINAL_URL === undefined) delete process.env.MINIMOTH_API_URL;
  else process.env.MINIMOTH_API_URL = ORIGINAL_URL;
});

describe('MiniMoth official OTP integration', () => {
  it('validates and normalizes 10-digit, +91, and 0-prefixed Indian mobile numbers to E.164', () => {
    assert.equal(normalizeIndianMobile10('+91 98765-43210'), '9876543210');
    assert.equal(toIndianE164('9876543210'), '+919876543210');
    assert.equal(toIndianE164('+919876543210'), '+919876543210');
    assert.equal(toIndianE164('09876543210'), '+919876543210');
    assert.throws(() => toIndianE164('12345'), (err) => err instanceof MiniMothError && err.status === 400);
    assert.throws(() => toIndianE164('+15551234567'), (err) => err instanceof MiniMothError && err.status === 400);
  });

  it('fails honestly when MINIMOTH_API_KEY is missing (no fake OTP fallback)', async () => {
    delete process.env.MINIMOTH_API_KEY;
    assert.equal(isMiniMothConfigured(), false);
    await assert.rejects(
      () => sendMiniMothOtp('9876543210'),
      (err) => err instanceof MiniMothError && err.status === 503 && err.code === 'MINIMOTH_NOT_CONFIGURED',
    );
  });

  it('calls official POST /v1/otp/send with X-Api-Key and E.164 phone', async () => {
    const getCall = mockFetchJson(200, { otp_id: 'otp_123', channel: 'whatsapp' });
    const res = await sendMiniMothOtp('9876543210');
    assert.equal(res.otpId, 'otp_123');
    assert.equal(res.channel, 'whatsapp');
    const call = getCall();
    assert.equal(call.url, `${DEFAULT_MINIMOTH_API_URL}/v1/otp/send`);
    assert.equal(call.init.method, 'POST');
    assert.equal(call.init.headers['X-Api-Key'], 'mm_test_secret_key');
    assert.deepEqual(JSON.parse(call.init.body), { phone: '+919876543210' });
  });

  it('calls official POST /v1/otp/verify with phone and 6-digit code', async () => {
    const getCall = mockFetchJson(200, {
      access_token: 'mm_at_abc',
      refresh_token: 'mm_rt_xyz',
      identity_id: 'id_42',
    });
    const res = await verifyMiniMothOtp('9876543210', '654321');
    assert.equal(res.verified, true);
    assert.equal(res.identityId, 'id_42');
    const call = getCall();
    assert.equal(call.url, `${DEFAULT_MINIMOTH_API_URL}/v1/otp/verify`);
    assert.deepEqual(JSON.parse(call.init.body), { phone: '+919876543210', code: '654321' });
  });

  it('maps INVALID_OTP to 401 and increments attempt counter', async () => {
    mockFetchJson(401, { error: { code: 'INVALID_OTP', message: 'Wrong code' } });
    await assert.rejects(
      () => verifyMiniMothOtp('9876543210', '111111'),
      (err) => err instanceof MiniMothError && err.status === 401 && err.incrementAttempt === true,
    );
  });

  it('maps OTP_EXPIRED and OTP_NOT_FOUND to 400 without consuming attempt', async () => {
    mockFetchJson(400, { error: { code: 'OTP_EXPIRED', message: 'Expired' } });
    await assert.rejects(
      () => verifyMiniMothOtp('9876543210', '111111'),
      (err) => err instanceof MiniMothError && err.status === 400 && err.incrementAttempt === false,
    );
  });

  it('maps 429 rate limit cleanly', async () => {
    mockFetchJson(429, { error: { code: 'RATE_LIMITED', message: 'Too many requests' } });
    await assert.rejects(
      () => sendMiniMothOtp('9876543210'),
      (err) => err instanceof MiniMothError && err.status === 429,
    );
  });

  it('maps MiniMoth API 503 outage cleanly without incrementing retry count', async () => {
    mockFetchJson(503, { error: { code: 'SERVICE_UNAVAILABLE', message: 'Down' } });
    await assert.rejects(
      () => verifyMiniMothOtp('9876543210', '111111'),
      (err) => err instanceof MiniMothError && err.status === 503 && err.incrementAttempt === false,
    );
  });

  it('calls official GET /v1/otp/status/:otp_id and strips unexpected secret fields', async () => {
    const getCall = mockFetchJson(200, {
      otp_id: 'otp_987',
      status: 'delivered',
      channel: 'whatsapp',
      expires_at: '2026-12-21T01:00:00Z',
      verified: false,
      access_token: 'SHOULD_NOT_LEAK',
    });
    const status = await getMiniMothOtpStatus('otp_987');
    const call = getCall();
    assert.equal(call.url, `${DEFAULT_MINIMOTH_API_URL}/v1/otp/status/otp_987`);
    assert.equal(call.init.method, 'GET');
    assert.equal(call.init.headers['X-Api-Key'], 'mm_test_secret_key');
    assert.deepEqual(status, {
      otp_id: 'otp_987',
      status: 'delivered',
      channel: 'whatsapp',
      expires_at: '2026-12-21T01:00:00Z',
      verified: false,
    });
  });

  it('rejects malformed OTP tracking IDs before calling MiniMoth', async () => {
    await assert.rejects(
      () => getMiniMothOtpStatus('../secret'),
      (err) => err instanceof MiniMothError && err.status === 400 && err.code === 'INVALID_OTP_ID',
    );
  });
});
