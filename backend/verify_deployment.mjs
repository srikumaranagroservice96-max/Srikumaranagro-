#!/usr/bin/env node
/**
 * SRI KUMARAN AGRO SERVICE — Render + Supabase + MiniMoth Deployment Smoke Test
 *
 * Usage:
 *   node backend/verify_deployment.mjs https://agro.onrender.com
 *   node backend/verify_deployment.mjs https://agro.onrender.com --send-test-phone=9876543210
 *
 * Strictly read-only & non-destructive unless --send-test-phone is explicitly provided.
 * Never logs or prints secrets.
 */

const baseArg = process.argv[2] || process.env.APP_BASE_URL || '';
const base = baseArg.trim().replace(/\/+$/, '');
const sendPhoneArg = process.argv.find((a) => a.startsWith('--send-test-phone='));
const testPhone = sendPhoneArg ? sendPhoneArg.split('=')[1].trim() : '';
const TIMEOUT_MS = 15_000;

if (!base || !/^https?:\/\//i.test(base)) {
  console.error('Usage: node backend/verify_deployment.mjs https://agro.onrender.com');
  process.exit(1);
}

async function timedFetch(url, options = {}) {
  return fetch(url, { ...options, signal: AbortSignal.timeout(TIMEOUT_MS) });
}

async function check(label, fn) {
  const start = Date.now();
  try {
    const detail = await fn();
    console.log(`PASS  ${label} (${Date.now() - start}ms)${detail ? ` — ${detail}` : ''}`);
    return true;
  } catch (err) {
    console.error(`FAIL  ${label} (${Date.now() - start}ms) — ${err?.message || err}`);
    return false;
  }
}

async function run() {
  const results = [];

  results.push(
    await check('GET /', async () => {
      const r = await timedFetch(`${base}/`);
      const body = await r.json().catch(() => ({}));
      if (!r.ok || body.success !== true) {
        throw new Error(`HTTP ${r.status}${r.headers.get('x-render-routing') ? ` (x-render-routing=${r.headers.get('x-render-routing')})` : ''}`);
      }
      return `status=${body.status}`;
    }),
  );

  results.push(
    await check('GET /health (server liveness)', async () => {
      const r = await timedFetch(`${base}/health`);
      const body = await r.json().catch(() => ({}));
      if (!r.ok || body.ok !== true) throw new Error(`HTTP ${r.status}`);
      return `node=${body.node_version || 'n/a'}, uptime=${body.uptime_seconds ?? 'n/a'}s, supabase_cfg=${body.supabase_configured}, anon_cfg=${body.anon_key_configured}`;
    }),
  );

  results.push(
    await check('GET /health/supabase (live DB connectivity)', async () => {
      const r = await timedFetch(`${base}/health/supabase`);
      const body = await r.json().catch(() => ({}));
      if (!r.ok || !body.connected || !body.schema_ready) {
        throw new Error(`HTTP ${r.status} status=${body.status || 'unknown'} code=${body.error_code || 'n/a'} err=${body.error || 'unverified'}`);
      }
      return `status=${body.status}, latency=${body.latency_ms}ms, staff_ready=${body.staff_users_ready}, farmers_ready=${body.farmers_ready}`;
    }),
  );

  results.push(
    await check('GET /api/health (full readiness)', async () => {
      const r = await timedFetch(`${base}/api/health`);
      const body = await r.json().catch(() => ({}));
      if (!r.ok || !body.ok) {
        throw new Error(`HTTP ${r.status} status=${body.status || 'unknown'} db=${body.database_reachable} schema=${body.schema_ready} jwt=${body.jwt_configured} minimoth=${body.minimoth_configured} err=${body.supabase_error || 'n/a'}`);
      }
      if (!body.minimoth_configured) throw new Error('minimoth_configured=false (set MINIMOTH_API_KEY)');
      return `schema_ready=${body.schema_ready}, minimoth=${body.minimoth_configured}, cors=${body.cors_origins_configured}, latency=${body.latency_ms}ms`;
    }),
  );

  results.push(
    await check('Unknown API returns JSON 404', async () => {
      const r = await timedFetch(`${base}/api/__skas_missing_route__`);
      const ct = r.headers.get('content-type') || '';
      if (r.status !== 404 || !ct.includes('application/json')) {
        throw new Error(`Expected 404 JSON, got ${r.status} (${ct})`);
      }
      return '404 application/json';
    }),
  );

  results.push(
    await check('Protected farmer dashboard blocks unauthenticated (401)', async () => {
      const r = await timedFetch(`${base}/api/farmer/dashboard`);
      if (r.status !== 401) throw new Error(`Expected 401, got ${r.status}`);
      return '401 Unauthorized';
    }),
  );

  results.push(
    await check('Protected admin auth-logs blocks unauthenticated (401)', async () => {
      const r = await timedFetch(`${base}/api/admin/auth-logs`);
      if (r.status !== 401) throw new Error(`Expected 401, got ${r.status}`);
      return '401 Unauthorized';
    }),
  );

  results.push(
    await check('Protected admin bills blocks unauthenticated (401)', async () => {
      const r = await timedFetch(`${base}/api/admin/bills`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
      if (r.status !== 401) throw new Error(`Expected 401, got ${r.status}`);
      return '401 Unauthorized';
    }),
  );

  results.push(
    await check('Protected admin payments blocks unauthenticated (401)', async () => {
      const r = await timedFetch(`${base}/api/admin/payments`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
      if (r.status !== 401) throw new Error(`Expected 401, got ${r.status}`);
      return '401 Unauthorized';
    }),
  );

  results.push(
    await check('OTP send rejects invalid mobile (400)', async () => {
      const r = await timedFetch(`${base}/api/auth/farmer/send-otp`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ mobile_number: '12345' }),
      });
      if (r.status !== 400) throw new Error(`Expected 400, got ${r.status}`);
      return '400 Bad Request';
    }),
  );

  if (testPhone) {
    results.push(
      await check('Live MiniMoth OTP send (--send-test-phone)', async () => {
        const r = await timedFetch(`${base}/api/auth/farmer/send-otp`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ mobile_number: testPhone }),
        });
        const body = await r.json().catch(() => ({}));
        if (!r.ok) throw new Error(`HTTP ${r.status}: ${body.error || 'failed'}`);
        return `provider=${body.provider}, channel=${body.delivery_channel}, otp_id=${body.otp_id || 'n/a'}`;
      }),
    );
  }

  const passed = results.filter(Boolean).length;
  console.log(`\nSummary: ${passed}/${results.length} checks passed.`);
  process.exitCode = passed === results.length ? 0 : 1;
}

run().catch((err) => {
  console.error('Smoke test crashed:', err?.message || err);
  process.exit(1);
});
