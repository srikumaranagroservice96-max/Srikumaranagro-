import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { createSkasApp } from '../functions/_shared/app.js';
import { builtinJwt } from '../functions/_shared/nhostBridge.js';
import { setMiniMothClientFactory } from '../functions/_shared/services/minimothOtp.js';
import { MiniMothError as SdkMiniMothError } from '../functions/node_modules/@minimoth/sdk-node/dist/index.js';

function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString('hex');
  const key = crypto.scryptSync(password, salt, 64).toString('hex');
  return `${salt}:${key}`;
}

function makeFakeRs256Token(sub = 'mm_id_1', sid = 'mm_sess_1') {
  const b64u = (obj) => Buffer.from(JSON.stringify(obj)).toString('base64url');
  return `${b64u({ alg: 'RS256', typ: 'JWT' })}.${b64u({ sub, sid, iat: Math.floor(Date.now() / 1000) })}.sig_${crypto.randomBytes(6).toString('hex')}`;
}

function createInMemoryDb(initial = {}) {
  const tables = new Map();
  for (const [k, v] of Object.entries(initial)) {
    tables.set(k, structuredClone(v));
  }
  const getRows = (t) => {
    if (!tables.has(t)) tables.set(t, []);
    return tables.get(t);
  };
  let nextId = 1;

  function makeBuilder(table) {
    const state = { action: 'select', payload: null, filters: [], orders: [], limitVal: null, mode: 'many' };
    const qb = {
      select() { return qb; },
      insert(p) { state.action = 'insert'; state.payload = p; return qb; },
      update(p) { state.action = 'update'; state.payload = p; return qb; },
      upsert(p) { state.action = 'upsert'; state.payload = p; return qb; },
      delete() { state.action = 'delete'; return qb; },
      eq(col, val) { state.filters.push((r) => String(r[col]) === String(val)); return qb; },
      in(col, vals) { state.filters.push((r) => vals.map(String).includes(String(r[col]))); return qb; },
      is(col, val) { state.filters.push((r) => (val === null ? r[col] == null : r[col] === val)); return qb; },
      gte(col, val) { state.filters.push((r) => String(r[col] ?? '') >= String(val)); return qb; },
      order(col, { ascending = true } = {}) { state.orders.push({ col, ascending }); return qb; },
      limit(n) { state.limitVal = n; return qb; },
      single() { state.mode = 'single'; return qb; },
      maybeSingle() { state.mode = 'maybe'; return qb; },
      async execute() {
        const rows = getRows(table);
        const match = (r) => state.filters.every((fn) => fn(r));
        if (state.action === 'select') {
          let out = rows.filter(match).map((r) => structuredClone(r));
          for (const { col, ascending } of state.orders) {
            out.sort((a, b) => (String(a[col] ?? '').localeCompare(String(b[col] ?? '')) * (ascending ? 1 : -1)));
          }
          if (state.limitVal !== null) out = out.slice(0, state.limitVal);
          if (state.mode === 'single') {
            return out.length ? { data: out[0], error: null } : { data: null, error: { code: 'PGRST116', message: 'Not found' } };
          }
          if (state.mode === 'maybe') return { data: out[0] ?? null, error: null };
          return { data: out, error: null };
        }
        if (state.action === 'insert' || state.action === 'upsert') {
          const list = Array.isArray(state.payload) ? state.payload : [state.payload];
          const inserted = [];
          for (const item of list) {
            const row = { id: item.id || `id-${nextId++}`, created_at: new Date().toISOString(), ...structuredClone(item) };
            rows.push(row);
            inserted.push(structuredClone(row));
          }
          return { data: state.mode === 'many' && Array.isArray(state.payload) ? inserted : inserted[0], error: null };
        }
        if (state.action === 'update') {
          const updated = [];
          for (const row of rows) {
            if (match(row)) {
              Object.assign(row, structuredClone(state.payload));
              updated.push(structuredClone(row));
            }
          }
          if (state.mode === 'maybe') return { data: updated[0] ?? null, error: null };
          if (state.mode === 'single') return updated.length ? { data: updated[0], error: null } : { data: null, error: { code: 'PGRST116', message: 'Not found' } };
          return { data: updated, error: null };
        }
        return { data: [], error: null };
      },
      then(resolve, reject) { return qb.execute().then(resolve, reject); },
    };
    return qb;
  }

  return {
    tables,
    from: makeBuilder,
    async probeConnection() {
      return { connected: true, schema_ready: true, missing_tables: [], latency_ms: 5 };
    },
  };
}

async function callRoute(app, method, path, { body, token, cookie, clientInfo } = {}) {
  const headers = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  if (cookie) headers.Cookie = cookie;
  if (clientInfo) headers['x-client-info'] = clientInfo;
  const resp = await app.handle(new Request(`https://example.nhost.run${path}`, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  }));
  return {
    status: resp.status,
    headers: resp.headers,
    body: await resp.json(),
  };
}

test('End-to-end Nhost health, MiniMoth SDK OTP session bridge, refresh rotation, logout revocation, and admin role isolation', async () => {
  const prevEnv = { ...process.env };
  const prevFetch = globalThis.fetch;
  try {
    process.env.NHOST_SUBDOMAIN = 'skasprod';
    process.env.NHOST_REGION = 'ap-south-1';
    process.env.NHOST_ADMIN_SECRET = 'server-admin-secret';
    process.env.NHOST_JWT_SECRET = JSON.stringify({ type: 'HS256', key: 'test-hs256-jwt-secret-key-123456' });
    process.env.SMS_PROVIDER = 'minimoth';
    process.env.MINIMOTH_API_KEY = 'mm_test_secret_key';
    process.env.CRON_SECRET = 'test-cron-secret-value';
    process.env.ALLOWED_ORIGIN = 'https://admin.example.com';
    process.env.ADMIN_WEB_URL = 'https://admin.example.com';
    delete process.env.MINIMOTH_API_URL;
    delete process.env.JWT_SECRET;

    const sdkCalls = [];
    const revokedTokens = new Set();
    let activeMmAccessToken = makeFakeRs256Token('mm_id_1', 'mm_sess_1');
    const initialMmRefresh = 'mm_raw_refresh_secret_1';
    const rotatedMmAccessToken = makeFakeRs256Token('mm_id_1', 'mm_sess_1');
    const rotatedMmRefresh = 'mm_raw_refresh_secret_2';
    let mockVerifyBehavior = 'ok';

    setMiniMothClientFactory(() => ({
      otp: {
        send: async (args) => {
          sdkCalls.push({ method: 'otp.send', args });
          return { otpId: 'otp_track_12345', expiresAt: new Date(Date.now() + 300_000) };
        },
        verify: async (args) => {
          sdkCalls.push({ method: 'otp.verify', args });
          if (mockVerifyBehavior === 'wrong') {
            return { valid: false, code: 'INVALID_OTP' };
          }
          return {
            valid: true,
            accessToken: activeMmAccessToken,
            refreshToken: initialMmRefresh,
            sessionId: 'mm_sess_1',
            identityId: 'mm_id_1',
            expiresAt: new Date(Date.now() + 900_000),
          };
        },
        status: async (otpId) => ({
          otpId,
          channel: 'whatsapp',
          status: 'delivered',
          deliveredAt: '2026-12-24T08:00:00Z',
        }),
      },
      session: {
        validate: async (accessToken) => {
          sdkCalls.push({ method: 'session.validate', args: accessToken });
          if (revokedTokens.has(accessToken)) {
            throw new SdkMiniMothError('INVALID_ACCESS_TOKEN', 'Revoked', 401);
          }
          return {
            projectId: 'proj_1',
            sessionId: 'mm_sess_1',
            identityId: 'mm_id_1',
            expiresAt: new Date(Date.now() + 900_000),
          };
        },
        refresh: async (refreshToken) => {
          sdkCalls.push({ method: 'session.refresh', args: refreshToken });
          if (refreshToken !== initialMmRefresh) {
            throw new SdkMiniMothError('SESSION_EXPIRED', 'Invalid refresh', 401);
          }
          activeMmAccessToken = rotatedMmAccessToken;
          return {
            accessToken: rotatedMmAccessToken,
            refreshToken: rotatedMmRefresh,
            expiresAt: new Date(Date.now() + 900_000),
          };
        },
        logout: async ({ accessToken }) => {
          sdkCalls.push({ method: 'session.logout', args: { accessToken } });
          revokedTokens.add(accessToken);
        },
      },
    }));

    const mockFetch = async (url) => {
      const u = String(url);
      if (u.endsWith('/healthz')) return new Response('OK', { status: 200 });
      if (u.endsWith('/.well-known/jwks.json')) return new Response('{"keys":[]}', { status: 200 });
      return new Response('Not Found', { status: 404 });
    };
    globalThis.fetch = mockFetch;

    const db = createInMemoryDb({
      farmers: [
        {
          id: 'farmer-approved-1',
          farmer_code: 'F-001',
          full_name: 'Murugan',
          mobile_number: '9876543210',
          approval_status: 'approved',
          is_approved: true,
          is_active: true,
          outstanding_balance: 1200.5,
          token_version: 1,
        },
        {
          id: 'farmer-other-2',
          farmer_code: 'F-002',
          full_name: 'Velu',
          mobile_number: '9876543299',
          approval_status: 'approved',
          is_approved: true,
          is_active: true,
          outstanding_balance: 9999.0,
          token_version: 1,
        },
        {
          id: 'farmer-pending-1',
          farmer_code: 'PEND-1',
          full_name: 'Karthik',
          mobile_number: '9876543211',
          approval_status: 'pending',
          is_approved: false,
          is_active: false,
          token_version: 1,
        },
        {
          id: 'farmer-rejected-1',
          farmer_code: 'REJ-1',
          full_name: 'Suresh',
          mobile_number: '9876543212',
          approval_status: 'rejected',
          is_approved: false,
          is_active: false,
          token_version: 1,
        },
      ],
      bills: [
        { id: 'bill-1', farmer_id: 'farmer-approved-1', bill_number: 'SKAS-1', bill_date: '2026-12-01', due_date: '2026-12-31', total_amount: 1200.5, amount_paid: 0, balance_due: 1200.5, is_cancelled: false },
        { id: 'bill-2', farmer_id: 'farmer-other-2', bill_number: 'SKAS-2', bill_date: '2026-12-02', due_date: '2026-12-31', total_amount: 9999.0, amount_paid: 0, balance_due: 9999.0, is_cancelled: false },
      ],
      payments: [],
      staff_users: [
        {
          id: 'admin-1',
          full_name: 'Master Admin',
          email: 'admin@example.com',
          role: 'master_admin',
          password_hash: hashPassword('StrongAdminPass!2026'),
          is_active: true,
          token_version: 1,
        },
      ],
    });

    const { app } = createSkasApp({ jwt: builtinJwt, fetchImpl: mockFetch, customDb: db, mountPrefixes: [] });

    // 1. Multi-service health check exposes all 6 statuses and zero secrets
    const health = await callRoute(app, 'GET', '/api/health');
    assert.equal(health.status, 200);
    assert.equal(health.body.classification, 'CONNECTED');
    assert.equal(health.body.services.functions.ok, true);
    assert.equal(health.body.services.auth.ok, true);
    assert.equal(health.body.services.storage.ok, true);
    assert.equal(health.body.services.graphql.ok, true);
    assert.equal(health.body.services.database.ok, true);
    assert.equal(health.body.services.otp_provider.configured, true);
    assert.equal(health.body.services.otp_provider.available, true);
    assert.equal(health.body.minimoth_available, true);
    assert.deepEqual(health.body.config, {
      minimoth_api_key_configured: true,
      minimoth_api_url_configured: false,
      minimoth_api_url_valid: true,
      cron_secret_configured: true,
      allowed_origin_configured: true,
      admin_web_url_configured: true,
    });
    const healthJson = JSON.stringify(health.body);
    assert.equal(healthJson.includes('mm_test_secret_key'), false);
    assert.equal(healthJson.includes('test-cron-secret-value'), false);
    assert.equal(healthJson.includes('server-admin-secret'), false);
    assert.equal(healthJson.includes('test-hs256-jwt-secret-key-123456'), false);

    // 2. Open OTP login allows unregistered & pending farmers; only rejected/suspended are blocked
    const rejected = await callRoute(app, 'POST', '/api/auth/farmer/send-otp', { body: { mobile_number: '9876543212' } });
    assert.equal(rejected.status, 403);
    assert.equal(rejected.body.code, 'FARMER_REJECTED');

    const pendingSent = await callRoute(app, 'POST', '/api/auth/farmer/send-otp', { body: { mobile_number: '9876543211' } });
    assert.equal(pendingSent.status, 200);
    assert.equal(pendingSent.body.success, true);
    assert.equal(pendingSent.body.is_new_farmer, false);

    // 2b. Brand-new unregistered farmer sends OTP, verifies, gets auto-registered with E.164 phone & no duplicate
    const newMobile = '9876598765';
    const newSent = await callRoute(app, 'POST', '/api/auth/send-otp', { body: { mobile_number: newMobile } });
    assert.equal(newSent.status, 200);
    assert.equal(newSent.body.success, true);
    assert.equal(newSent.body.is_new_farmer, true);

    mockVerifyBehavior = 'ok';
    const newVerified = await callRoute(app, 'POST', '/api/auth/verify-otp', {
      body: { mobile_number: newMobile, phone: `+91${newMobile}`, otp: '123456' },
      clientInfo: 'skas-android/1.0',
    });
    assert.equal(newVerified.status, 200);
    assert.equal(newVerified.body.is_new_farmer, true);
    assert.equal(newVerified.body.requires_profile_completion, true);
    assert.equal(newVerified.body.role, 'farmer');
    assert.equal(newVerified.body.farmer.mobile_number, `+91${newMobile}`);
    assert.equal(newVerified.body.farmer.phone_e164, `+91${newMobile}`);
    assert.equal(newVerified.body.farmer.approval_status, 'new');
    assert.equal(newVerified.body.farmer.is_approved, false);
    assert.equal(newVerified.body.farmer.profile_completed, false);
    assert.equal(newVerified.body.farmer.credit_limit, 0);
    const createdFarmerId = newVerified.body.farmer.id;
    const newFarmerToken = newVerified.body.access_token;

    // Duplicate prevention: re-verifying same phone reuses the exact same farmer row
    db.tables.get('otp_challenges').push({
      id: 'dup-check-otp',
      mobile_number: newMobile,
      otp_hash: 'abc',
      salt: 'provider:minimoth',
      attempts: 0,
      max_attempts: 5,
      expires_at: new Date(Date.now() + 60_000).toISOString(),
      consumed_at: null,
      created_at: new Date().toISOString(),
    });
    const repeatVerified = await callRoute(app, 'POST', '/api/auth/verify-otp', {
      body: { mobile_number: newMobile, otp: '123456' },
      clientInfo: 'skas-android/1.0',
    });
    assert.equal(repeatVerified.status, 200);
    assert.equal(repeatVerified.body.is_new_farmer, false);
    assert.equal(repeatVerified.body.farmer.id, createdFarmerId);
    const matchingNewFarmers = db.tables.get('farmers').filter((f) => f.phone_e164 === `+91${newMobile}`);
    assert.equal(matchingNewFarmers.length, 1);

    // Incomplete profile validation rejects missing required fields
    const incompleteProfile = await callRoute(app, 'PATCH', '/api/farmer/profile', {
      token: newFarmerToken,
      body: { full_name: 'Arun', complete_profile: true },
    });
    assert.equal(incompleteProfile.status, 400);

    // Complete profile moves 'new' -> 'pending_review' and keeps farmer role isolated
    const completedProfile = await callRoute(app, 'PATCH', '/api/farmer/profile', {
      token: newFarmerToken,
      body: {
        full_name: 'Arun Kumar',
        village: 'Gobichettipalayam',
        block_taluk: 'Gobi',
        district: 'Erode',
        state: 'Tamil Nadu',
        complete_profile: true,
        approval_status: 'approved', // must be ignored by server allowlist
        credit_limit: 999999, // must be ignored by server allowlist
      },
    });
    assert.equal(completedProfile.status, 200);
    assert.equal(completedProfile.body.profile_completed, true);
    assert.equal(completedProfile.body.approval_status, 'pending_review');
    assert.equal(completedProfile.body.is_approved, false);
    assert.equal(completedProfile.body.credit_limit, 0);

    // New farmer dashboard works with zero balance and empty billing records
    const newDash = await callRoute(app, 'GET', '/api/farmer/dashboard?farmer_id=farmer-other-2', { token: newFarmerToken });
    assert.equal(newDash.status, 200);
    assert.equal(newDash.body.farmer.id, createdFarmerId);
    assert.equal(newDash.body.account_summary.outstanding_credit, 0);
    assert.equal(newDash.body.account_summary.total_purchases, 0);
    assert.equal(newDash.body.account_summary.unpaid_bills_count, 0);

    // New farmer can request a field visit
    const fvRes = await callRoute(app, 'POST', '/api/farmer/field-visits', {
      token: newFarmerToken,
      body: { village: 'Gobi', district: 'Erode', crop_name: 'Turmeric', problem_description: 'Leaf spot' },
    });
    assert.equal(fvRes.status, 201);
    assert.equal(fvRes.body.farmer_id, createdFarmerId);

    // Unapproved farmer is blocked from business-verified actions (certificates, reward redemption)
    const certBlocked = await callRoute(app, 'POST', '/api/farmer/certificates', { token: newFarmerToken, body: {} });
    assert.equal(certBlocked.status, 403);
    assert.equal(certBlocked.body.code, 'ADMIN_APPROVAL_REQUIRED');

    const redeemBlocked = await callRoute(app, 'POST', '/api/farmer/rewards/redeem', { token: newFarmerToken, body: { reward_id: 'r1' } });
    assert.equal(redeemBlocked.status, 403);
    assert.equal(redeemBlocked.body.code, 'ADMIN_APPROVAL_REQUIRED');

    // Clear new farmer sessions/challenges from mock tables before existing-farmer assertions
    db.tables.set('otp_challenges', []);
    db.tables.set('farmer_sessions', []);
    sdkCalls.length = 0;

    // 3. Approved farmer OTP send hits @minimoth/sdk-node with E.164 phone
    const sent = await callRoute(app, 'POST', '/api/auth/send-otp', { body: { mobile_number: '+91 98765 43210' } });
    assert.equal(sent.status, 200);
    assert.equal(sent.body.success, true);
    assert.equal(sent.body.provider, 'minimoth');
    assert.deepEqual(sdkCalls[0], { method: 'otp.send', args: { phone: '+919876543210' } });
    const savedChallenge = db.tables.get('otp_challenges')[0];
    assert.equal(savedChallenge.salt, 'provider:minimoth');
    assert.equal(savedChallenge.otp_hash.length, 64);

    // 4. Cooldown blocks immediate resend
    const cooldown = await callRoute(app, 'POST', '/api/auth/farmer/send-otp', { body: { mobile_number: '9876543210' } });
    assert.equal(cooldown.status, 429);
    assert.equal(cooldown.body.code, 'OTP_COOLDOWN');

    // 5. Wrong OTP rejected & increments attempts
    mockVerifyBehavior = 'wrong';
    const wrongOtp = await callRoute(app, 'POST', '/api/auth/verify-otp', { body: { mobile_number: '9876543210', otp: '111111' } });
    assert.equal(wrongOtp.status, 401);
    assert.equal(wrongOtp.body.attempts_remaining, 4);

    // 6. Correct OTP returns real RS256 MiniMoth access token, sets HttpOnly cookie, encrypts tokens in farmer_sessions
    mockVerifyBehavior = 'ok';
    const verified = await callRoute(app, 'POST', '/api/auth/verify-otp', {
      body: { mobile_number: '9876543210', phone: '+919876543210', otp: '123456' },
      clientInfo: 'skas-android/1.0',
    });
    assert.equal(verified.status, 200);
    const farmerToken = verified.body.access_token;
    const firstRefreshHandle = verified.body.session_refresh_handle;
    assert.equal(farmerToken, activeMmAccessToken);
    assert.ok(firstRefreshHandle && firstRefreshHandle.startsWith('skas_rt_'));
    assert.equal(JSON.stringify(verified.body).includes(initialMmRefresh), false);

    const setCookie = verified.headers.get('set-cookie') || '';
    assert.ok(setCookie.includes('skas_refresh_handle='));
    assert.ok(setCookie.includes('HttpOnly'));
    assert.ok(setCookie.includes('Secure'));
    assert.ok(setCookie.includes('SameSite=None'));

    const savedSession = db.tables.get('farmer_sessions')[0];
    assert.ok(savedSession);
    assert.equal(JSON.stringify(savedSession).includes(initialMmRefresh), false);
    assert.equal(JSON.stringify(savedSession).includes(activeMmAccessToken), false);

    // 7. Web clients do NOT receive session_refresh_handle in JSON (only HttpOnly cookie)
    db.tables.get('otp_challenges').push({
      id: 'web-otp-1',
      mobile_number: '9876543210',
      otp_hash: 'abc',
      salt: 'provider:minimoth',
      attempts: 0,
      max_attempts: 5,
      expires_at: new Date(Date.now() + 60_000).toISOString(),
      consumed_at: null,
      created_at: new Date().toISOString(),
    });
    const webVerified = await callRoute(app, 'POST', '/api/auth/verify-otp', {
      body: { mobile_number: '9876543210', otp: '123456' },
      clientInfo: 'skas-pwa/1.0',
    });
    assert.equal(webVerified.status, 200);
    assert.equal(webVerified.body.session_refresh_handle, undefined);

    // 8. RS256 access token loads ONLY authenticated farmer's data & blocks admin APIs
    const me = await callRoute(app, 'GET', '/api/farmers/me', { token: farmerToken });
    assert.equal(me.status, 200);
    assert.equal(me.body.farmer.id, 'farmer-approved-1');

    const dash = await callRoute(app, 'GET', '/api/farmer/dashboard?farmer_id=farmer-other-2', { token: farmerToken });
    assert.equal(dash.status, 200);
    assert.equal(dash.body.farmer.id, 'farmer-approved-1');
    assert.equal(dash.body.account_summary.total_purchases, 1200.5);

    const forbidden = await callRoute(app, 'GET', '/api/admin/farmers', { token: farmerToken });
    assert.equal(forbidden.status, 403);

    // 9. Refresh rotates both MiniMoth tokens and opaque handle; reusing old handle is rejected
    const refreshed = await callRoute(app, 'POST', '/api/auth/refresh', {
      body: { refresh_handle: firstRefreshHandle },
      clientInfo: 'skas-android/1.0',
    });
    assert.equal(refreshed.status, 200);
    assert.equal(refreshed.body.access_token, rotatedMmAccessToken);
    const secondRefreshHandle = refreshed.body.session_refresh_handle;
    assert.ok(secondRefreshHandle && secondRefreshHandle !== firstRefreshHandle);
    assert.equal(JSON.stringify(refreshed.body).includes(rotatedMmRefresh), false);

    const reusedOldHandle = await callRoute(app, 'POST', '/api/auth/refresh', {
      body: { refresh_handle: firstRefreshHandle },
      clientInfo: 'skas-android/1.0',
    });
    assert.equal(reusedOldHandle.status, 401);

    // 10. Logout revokes MiniMoth session, marks row revoked, and blocks subsequent API calls
    const logoutRes = await callRoute(app, 'POST', '/api/auth/logout', {
      token: rotatedMmAccessToken,
      body: { refresh_handle: secondRefreshHandle },
      clientInfo: 'skas-android/1.0',
    });
    assert.equal(logoutRes.status, 200);
    assert.ok(db.tables.get('farmer_sessions')[0].revoked_at);

    const afterLogoutMe = await callRoute(app, 'GET', '/api/farmers/me', { token: rotatedMmAccessToken });
    assert.equal(afterLogoutMe.status, 401);

    // 11. Expired OTP rejected
    db.tables.get('otp_challenges').push({
      id: 'expired-1',
      mobile_number: '9876543210',
      otp_hash: 'abc',
      salt: 'provider:minimoth',
      attempts: 0,
      max_attempts: 5,
      expires_at: new Date(Date.now() - 60_000).toISOString(),
      consumed_at: null,
      created_at: new Date().toISOString(),
    });
    const expiredRes = await callRoute(app, 'POST', '/api/auth/verify-otp', { body: { mobile_number: '9876543210', otp: '123456' } });
    assert.equal(expiredRes.status, 400);
    assert.equal(expiredRes.body.code, 'OTP_EXPIRED');

    // 12. New farmer registration persists as pending_review, admin login rejects wrong pass, approves farmer, sends notification
    const regReq = await callRoute(app, 'POST', '/api/auth/farmer/register-request', {
      body: { full_name: 'New Farmer', mobile_number: '9876500001', village: 'Erode', district: 'Erode' },
    });
    assert.equal(regReq.status, 201);
    assert.equal(regReq.body.approval_status, 'pending_review');
    const newFarmerId = regReq.body.farmer_id;
    assert.ok(newFarmerId);

    const badAdmin = await callRoute(app, 'POST', '/api/auth/staff/login', {
      body: { email: 'admin@example.com', password: 'WrongPassword!' },
    });
    assert.equal(badAdmin.status, 401);

    const goodAdmin = await callRoute(app, 'POST', '/api/auth/staff/login', {
      body: { email: 'admin@example.com', password: 'StrongAdminPass!2026' },
    });
    assert.equal(goodAdmin.status, 200);
    const adminToken = goodAdmin.body.access_token;

    const approve = await callRoute(app, 'PATCH', `/api/admin/farmers/${newFarmerId}/status`, {
      token: adminToken,
      body: { approval_status: 'approved' },
    });
    assert.equal(approve.status, 200);
    assert.equal(approve.body.approval_status, 'approved');
    assert.equal(approve.body.is_approved, true);
    assert.equal(approve.body.is_active, true);
    assert.ok(db.tables.get('notifications').some((n) => n.farmer_id === newFarmerId && n.title === 'Account Approved'));
  } finally {
    setMiniMothClientFactory(null);
    globalThis.fetch = prevFetch;
    for (const k of Object.keys(process.env)) {
      if (!(k in prevEnv)) delete process.env[k];
    }
    Object.assign(process.env, prevEnv);
  }
});
