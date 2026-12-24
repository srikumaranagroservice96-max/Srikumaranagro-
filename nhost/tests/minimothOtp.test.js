import { describe, it, beforeEach, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import { MiniMothError as SdkMiniMothError } from '../functions/node_modules/@minimoth/sdk-node/dist/index.js';
import {
  MiniMothError,
  getMiniMothOtpStatus,
  isMiniMothConfigured,
  logoutMiniMothSession,
  normalizeIndianMobile10,
  probeMiniMothProvider,
  refreshMiniMothSession,
  sendMiniMothOtp,
  setMiniMothClientFactory,
  toIndianE164,
  validateMiniMothSession,
  verifyMiniMothOtp,
} from '../functions/_shared/services/minimothOtp.js';

const ORIGINAL_KEY = process.env.MINIMOTH_API_KEY;
const ORIGINAL_URL = process.env.MINIMOTH_API_URL;

function createSdkStub(overrides = {}) {
  const calls = [];
  const client = {
    otp: {
      send: async (args) => {
        calls.push({ method: 'otp.send', args });
        if (overrides.send) return overrides.send(args);
        return { otpId: 'otp_123', expiresAt: new Date(Date.now() + 300_000) };
      },
      verify: async (args) => {
        calls.push({ method: 'otp.verify', args });
        if (overrides.verify) return overrides.verify(args);
        return {
          valid: true,
          accessToken: 'mm_at_abc',
          refreshToken: 'mm_rt_xyz',
          sessionId: 'mm_sess_1',
          identityId: 'mm_id_42',
          expiresAt: new Date(Date.now() + 900_000),
        };
      },
      status: async (otpId) => {
        calls.push({ method: 'otp.status', args: otpId });
        if (overrides.status) return overrides.status(otpId);
        return {
          otpId,
          channel: 'whatsapp',
          status: 'delivered',
          deliveredAt: '2026-12-21T01:00:00Z',
        };
      },
    },
    session: {
      validate: async (accessToken) => {
        calls.push({ method: 'session.validate', args: accessToken });
        if (overrides.validate) return overrides.validate(accessToken);
        return {
          projectId: 'proj_1',
          sessionId: 'mm_sess_1',
          identityId: 'mm_id_42',
          expiresAt: new Date(Date.now() + 900_000),
        };
      },
      refresh: async (refreshToken) => {
        calls.push({ method: 'session.refresh', args: refreshToken });
        if (overrides.refresh) return overrides.refresh(refreshToken);
        return {
          accessToken: 'mm_at_rotated',
          refreshToken: 'mm_rt_rotated',
          expiresAt: new Date(Date.now() + 900_000),
        };
      },
      logout: async (args) => {
        calls.push({ method: 'session.logout', args });
        if (overrides.logout) return overrides.logout(args);
      },
    },
  };
  setMiniMothClientFactory(() => client);
  return calls;
}

beforeEach(() => {
  process.env.MINIMOTH_API_KEY = 'mm_test_secret_key';
  delete process.env.MINIMOTH_API_URL;
  setMiniMothClientFactory(null);
});

afterEach(() => {
  setMiniMothClientFactory(null);
  if (ORIGINAL_KEY === undefined) delete process.env.MINIMOTH_API_KEY;
  else process.env.MINIMOTH_API_KEY = ORIGINAL_KEY;
  if (ORIGINAL_URL === undefined) delete process.env.MINIMOTH_API_URL;
  else process.env.MINIMOTH_API_URL = ORIGINAL_URL;
});

describe('MiniMoth official @minimoth/sdk-node adapter', () => {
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

  it('calls mm.otp.send({ phone }) with E.164 phone and computes expiresInSeconds', async () => {
    const futureDate = new Date(Date.now() + 180_000);
    const calls = createSdkStub({
      send: async () => ({ otpId: 'otp_sdk_1', expiresAt: futureDate }),
    });
    const res = await sendMiniMothOtp('9876543210');
    assert.equal(res.otpId, 'otp_sdk_1');
    assert.equal(res.channel, 'whatsapp_or_sms');
    assert.ok(res.expiresInSeconds >= 170 && res.expiresInSeconds <= 185);
    assert.deepEqual(calls[0], { method: 'otp.send', args: { phone: '+919876543210' } });
  });

  it('calls mm.otp.verify({ phone, otp }) and returns real SDK session tokens', async () => {
    const calls = createSdkStub();
    const res = await verifyMiniMothOtp('9876543210', '654321');
    assert.equal(res.verified, true);
    assert.equal(res.accessToken, 'mm_at_abc');
    assert.equal(res.refreshToken, 'mm_rt_xyz');
    assert.equal(res.sessionId, 'mm_sess_1');
    assert.equal(res.identityId, 'mm_id_42');
    assert.deepEqual(calls[0], { method: 'otp.verify', args: { phone: '+919876543210', otp: '654321' } });
  });

  it('rejects malformed OTP codes before invoking the SDK', async () => {
    const calls = createSdkStub();
    await assert.rejects(
      () => verifyMiniMothOtp('9876543210', '12ab'),
      (err) => err instanceof MiniMothError && err.status === 400 && err.code === 'INVALID_OTP_FORMAT',
    );
    assert.equal(calls.length, 0);
  });

  it('maps valid: false and INVALID_OTP to 401 with incrementAttempt=true', async () => {
    createSdkStub({ verify: async () => ({ valid: false, code: 'INVALID_OTP' }) });
    await assert.rejects(
      () => verifyMiniMothOtp('9876543210', '111111'),
      (err) => err instanceof MiniMothError && err.status === 401 && err.incrementAttempt === true,
    );
  });

  it('maps SDK billing, rate limit, auth, and expiry errors cleanly', async () => {
    const cases = [
      { sdkCode: 'INSUFFICIENT_BALANCE', sdkStatus: 402, expectedStatus: 503, expectedCode: 'INSUFFICIENT_BALANCE', inc: false },
      { sdkCode: 'SPEND_CAP_REACHED', sdkStatus: 402, expectedStatus: 503, expectedCode: 'SPEND_CAP_REACHED', inc: false },
      { sdkCode: 'OTP_RATE_LIMITED', sdkStatus: 429, expectedStatus: 429, expectedCode: 'OTP_RATE_LIMITED', inc: false },
      { sdkCode: 'INVALID_API_KEY', sdkStatus: 401, expectedStatus: 503, expectedCode: 'MINIMOTH_UNAUTHORIZED', inc: false },
      { sdkCode: 'OTP_EXPIRED', sdkStatus: 400, expectedStatus: 400, expectedCode: 'OTP_EXPIRED', inc: false },
    ];
    for (const c of cases) {
      createSdkStub({
        send: async () => { throw new SdkMiniMothError(c.sdkCode, 'msg', c.sdkStatus); },
      });
      await assert.rejects(
        () => sendMiniMothOtp('9876543210'),
        (err) => err instanceof MiniMothError &&
          err.status === c.expectedStatus &&
          err.code === c.expectedCode &&
          err.incrementAttempt === c.inc,
      );
    }
  });

  it('calls mm.otp.status(otpId) with string id and rejects malformed IDs', async () => {
    const calls = createSdkStub();
    const status = await getMiniMothOtpStatus('otp_987');
    assert.deepEqual(calls[0], { method: 'otp.status', args: 'otp_987' });
    assert.deepEqual(status, {
      otp_id: 'otp_987',
      status: 'delivered',
      channel: 'whatsapp',
      delivered_at: '2026-12-21T01:00:00Z',
      verified: true,
    });

    await assert.rejects(
      () => getMiniMothOtpStatus('../secret'),
      (err) => err instanceof MiniMothError && err.status === 400 && err.code === 'INVALID_OTP_ID',
    );
  });

  it('validates, refreshes, and logs out using exact @minimoth/sdk-node signatures', async () => {
    const calls = createSdkStub();
    const validated = await validateMiniMothSession('mm_at_abc');
    assert.equal(validated.sessionId, 'mm_sess_1');
    assert.equal(validated.identityId, 'mm_id_42');
    assert.deepEqual(calls[0], { method: 'session.validate', args: 'mm_at_abc' });

    const refreshed = await refreshMiniMothSession('mm_rt_xyz');
    assert.equal(refreshed.accessToken, 'mm_at_rotated');
    assert.equal(refreshed.refreshToken, 'mm_rt_rotated');
    assert.deepEqual(calls[1], { method: 'session.refresh', args: 'mm_rt_xyz' });

    await logoutMiniMothSession({ accessToken: 'mm_at_rotated', refreshToken: 'mm_rt_rotated' });
    assert.deepEqual(calls[2], {
      method: 'session.logout',
      args: { accessToken: 'mm_at_rotated', refreshToken: 'mm_rt_rotated' },
    });
  });

  it('probes MiniMoth availability accurately via JWKS without leaking secrets', async () => {
    const okProbe = await probeMiniMothProvider({
      fetchImpl: async (url) => {
        assert.ok(String(url).endsWith('/.well-known/jwks.json'));
        return new Response('{"keys":[]}', { status: 200 });
      },
    });
    assert.equal(okProbe.ok, true);
    assert.equal(okProbe.configured, true);
    assert.equal(okProbe.available, true);

    const downProbe = await probeMiniMothProvider({
      fetchImpl: async () => new Response('down', { status: 503 }),
    });
    assert.equal(downProbe.ok, false);
    assert.equal(downProbe.configured, true);
    assert.equal(downProbe.available, false);

    delete process.env.MINIMOTH_API_KEY;
    const unsetProbe = await probeMiniMothProvider();
    assert.equal(unsetProbe.configured, false);
    assert.equal(unsetProbe.available, false);

    process.env.MINIMOTH_API_KEY = 'mm_test_secret_key';
    process.env.MINIMOTH_API_URL = 'http://insecure.example.com';
    const badUrlProbe = await probeMiniMothProvider();
    assert.equal(badUrlProbe.configured, false);
    assert.equal(badUrlProbe.error, 'invalid_url');
  });
});
