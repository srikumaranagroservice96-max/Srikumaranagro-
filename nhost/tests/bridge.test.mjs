import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { builtinJwt, expressReqToWebRequest } from '../functions/_shared/nhostBridge.js';
import healthFn from '../functions/health.js';
import apiFn from '../functions/api.js';

function createMockRes() {
  return {
    code: 200,
    headers: {},
    body: null,
    status(c) { this.code = c; return this; },
    setHeader(k, v) { this.headers[k.toLowerCase()] = v; },
    send(b) { this.body = b; return this; },
    json(b) { this.body = JSON.stringify(b); return this; },
    end(b) { if (b) this.body = b; return this; },
  };
}

test('builtinJwt signs/verifies HS256 and blocks alg-confusion, tampering, and expiry', () => {
  const secret = 'test-hs256-secret-value-at-least-32-chars';
  const token = builtinJwt.sign({ sub: 'user-1', role: 'farmer' }, secret, { expiresIn: '1h' });
  const decoded = builtinJwt.verify(token, secret);
  assert.equal(decoded.sub, 'user-1');
  assert.equal(decoded.role, 'farmer');

  // Reject wrong secret
  assert.throws(() => builtinJwt.verify(token, 'wrong-secret'), /Invalid JWT signature/);

  // Reject alg: none
  const noneH = Buffer.from(JSON.stringify({ alg: 'none', typ: 'JWT' })).toString('base64url');
  const payload = Buffer.from(JSON.stringify({ sub: 'admin', role: 'master_admin' })).toString('base64url');
  assert.throws(() => builtinJwt.verify(`${noneH}.${payload}.`, secret), /Unsupported JWT algorithm/);

  // Reject alg: RS256 even with valid HMAC sig
  const rsH = Buffer.from(JSON.stringify({ alg: 'RS256', typ: 'JWT' })).toString('base64url');
  const rsSig = crypto.createHmac('sha256', secret).update(`${rsH}.${payload}`).digest('base64url');
  assert.throws(() => builtinJwt.verify(`${rsH}.${payload}.${rsSig}`, secret), /Unsupported JWT algorithm/);

  // Reject expired token
  const expired = builtinJwt.sign({ sub: 'u2' }, secret, { expiresIn: '-10' });
  assert.throws(() => builtinJwt.verify(expired, secret), /JWT expired/);

  // Reject malformed header JSON
  assert.throws(() => builtinJwt.verify(`!!!.${payload}.sig`, secret), /Invalid JWT header/);
});

test('expressReqToWebRequest normalizes /v1/api, /api, and Express-stripped relative paths', () => {
  const req1 = expressReqToWebRequest(
    { method: 'GET', url: '/v1/api/health?verbose=1', headers: { host: 'sub.functions.ap-south-1.nhost.run' } },
    ['/v1/api', '/api'],
    { defaultApiPrefix: true },
  );
  assert.equal(new URL(req1.url).pathname, '/api/health');
  assert.equal(new URL(req1.url).search, '?verbose=1');

  const req2 = expressReqToWebRequest(
    { method: 'POST', url: '/auth/farmer/send-otp', headers: { host: 'sub.functions.ap-south-1.nhost.run' }, body: { mobile_number: '9876543210' } },
    ['/v1/api', '/api'],
    { defaultApiPrefix: true },
  );
  assert.equal(new URL(req2.url).pathname, '/api/auth/farmer/send-otp');
  assert.equal(req2.method, 'POST');
});

test('health.js and api.js fail honestly with 503 when Nhost env vars are absent and handle OPTIONS', async () => {
  const hRes = createMockRes();
  await healthFn({ method: 'GET', url: '/v1/health', headers: { host: 'local.nhost.run', origin: 'https://admin.example.org' } }, hRes);
  assert.equal(hRes.code, 503);
  const hJson = JSON.parse(hRes.body.toString('utf8'));
  assert.equal(hJson.ok, false);
  assert.equal(hJson.provider, 'nhost-postgres');

  const optRes = createMockRes();
  await healthFn({ method: 'OPTIONS', url: '/v1/health', headers: { host: 'local.nhost.run', origin: 'https://admin.example.org' } }, optRes);
  assert.ok(optRes.code === 200 || optRes.code === 204);

  const aRes = createMockRes();
  await apiFn({ method: 'GET', url: '/v1/api/health', headers: { host: 'local.nhost.run' } }, aRes);
  assert.equal(aRes.code, 503);

  // Dedicated GET /v1/api/health handler must return HTTP 200 when operational
  // and report separate statuses for functions, graphql, database, and otp_provider.
  const { default: apiHealthFn } = await import('../functions/api/health.js');
  const ahRes = createMockRes();
  await apiHealthFn({ method: 'GET', url: '/v1/api/health', headers: { host: 'local.nhost.run' } }, ahRes);
  assert.equal(ahRes.code, 200);
  const ahJson = JSON.parse(ahRes.body.toString('utf8'));
  assert.equal(ahJson.ok, false);
  assert.equal(ahJson.services.functions.ok, true);
  assert.equal(ahJson.services.graphql.ok, false);
  assert.equal(ahJson.services.database.ok, false);
  assert.equal(ahJson.services.otp_provider.configured, false);
  assert.equal(ahJson.services.otp_provider.available, false);
  assert.equal(ahJson.minimoth_configured, false);
});
