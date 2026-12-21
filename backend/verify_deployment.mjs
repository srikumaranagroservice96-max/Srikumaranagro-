#!/usr/bin/env node
/**
 * SRI KUMARAN AGRO SERVICE — Render + Supabase + MiniMoth Deployment Smoke Test
 *
 * Usage:
 *   node backend/verify_deployment.mjs https://YOUR_RENDER_SERVICE.onrender.com
 *   node backend/verify_deployment.mjs https://YOUR_RENDER_SERVICE.onrender.com --send-test-phone=9876543210
 *
 * Strictly read-only & non-destructive unless --send-test-phone is explicitly provided.
 * Never logs or prints secrets.
 */

const baseArg = process.argv[2] || process.env.APP_BASE_URL || '';
const base = baseArg.trim().replace(/\/+$/, '');
const sendPhoneArg = process.argv.find((a) => a.startsWith('--send-test-phone='));
const testPhone = sendPhoneArg ? sendPhoneArg.split('=')[1].trim() : '';

if (!base || !/^https?:\/\//i.test(base)) {
  console.error('Usage: node backend/verify_deployment.mjs https://YOUR_RENDER_SERVICE.onrender.com');
  process.exit(1);
}

async function check(label, fn) {
  try {
    const detail = await fn();
    console.log(`PASS  ${label}${detail ? ` — ${detail}` : ''}`);
    return true;
  } catch (err) {
    console.error(`FAIL  ${label} — ${err?.message || err}`);
    return false;
  }
}

async function run() {
  const results = [];

  results.push(
    await check('GET /api/health', async () => {
      const r = await fetch(`${base}/api/health`);
      const body = await r.json();
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      if (!body.database_configured) throw new Error('database_configured=false');
      if (!body.database_reachable) throw new Error('database_reachable=false');
      if (!body.staff_users_ready) throw new Error('staff_users_ready=false (run 20261221_full_core_postgresql.sql)');
      if (!body.farmers_ready) throw new Error('farmers_ready=false (run 20261221_full_core_postgresql.sql)');
      if (!body.jwt_configured) throw new Error('jwt_configured=false');
      if (!body.minimoth_configured) throw new Error('minimoth_configured=false (set MINIMOTH_API_KEY)');
      return `schema_ready=${body.schema_ready}, minimoth=${body.minimoth_configured}, cors=${body.cors_origins_configured}`;
    }),
  );

  results.push(
    await check('Unknown API returns JSON 404', async () => {
      const r = await fetch(`${base}/api/__skas_missing_route__`);
      const ct = r.headers.get('content-type') || '';
      if (r.status !== 404 || !ct.includes('application/json')) {
        throw new Error(`Expected 404 JSON, got ${r.status} (${ct})`);
      }
      return '404 application/json';
    }),
  );

  results.push(
    await check('Protected farmer dashboard blocks unauthenticated (401)', async () => {
      const r = await fetch(`${base}/api/farmer/dashboard`);
      if (r.status !== 401) throw new Error(`Expected 401, got ${r.status}`);
      return '401 Unauthorized';
    }),
  );

  results.push(
    await check('Protected admin auth-logs blocks unauthenticated (401)', async () => {
      const r = await fetch(`${base}/api/admin/auth-logs`);
      if (r.status !== 401) throw new Error(`Expected 401, got ${r.status}`);
      return '401 Unauthorized';
    }),
  );

  results.push(
    await check('OTP send rejects invalid mobile (400)', async () => {
      const r = await fetch(`${base}/api/auth/farmer/send-otp`, {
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
        const r = await fetch(`${base}/api/auth/farmer/send-otp`, {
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
