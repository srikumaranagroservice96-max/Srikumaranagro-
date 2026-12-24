import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveNhostEndpoints, createNhostGraphqlClient } from '../functions/_shared/nhostDb.js';
import { ALLOWED_BUCKETS, sanitizeFileName, createNhostStorageClient } from '../functions/_shared/nhostStorage.js';
import { reconcileDataset } from '../migration/reconcile_migration.mjs';

test('resolveNhostEndpoints builds HTTPS Nhost URLs and rejects placeholders or http://', () => {
  const valid = resolveNhostEndpoints({ subdomain: 'skasprod', region: 'ap-south-1' });
  assert.equal(valid.graphqlUrl, 'https://skasprod.hasura.ap-south-1.nhost.run/v1/graphql');
  assert.equal(valid.storageUrl, 'https://skasprod.storage.ap-south-1.nhost.run/v1');
  assert.equal(valid.authUrl, 'https://skasprod.auth.ap-south-1.nhost.run/v1');

  const placeholder = resolveNhostEndpoints({ subdomain: 'YOUR_NHOST_SUBDOMAIN', region: 'YOUR_NHOST_REGION' });
  assert.equal(placeholder.graphqlUrl, '');
  assert.equal(placeholder.storageUrl, '');
  assert.equal(placeholder.authUrl, '');

  const insecure = resolveNhostEndpoints({ graphqlUrl: 'http://insecure.nhost.run/v1/graphql' });
  assert.equal(insecure.graphqlUrl, '');
});

test('createNhostGraphqlClient parameterizes queries, validates identifiers, and probes schema', async () => {
  const calls = [];
  const mockFetch = async (url, init) => {
    const body = JSON.parse(init.body);
    calls.push({ url, headers: init.headers, body });
    if (body.query.includes('Probe_')) {
      return {
        ok: true,
        status: 200,
        text: async () => JSON.stringify({ data: { farmers: [{ id: '1' }] } }),
      };
    }
    return {
      ok: true,
      status: 200,
      text: async () => JSON.stringify({
        data: { rows: [{ id: 'f1', full_name: 'Murugan' }], farmers_aggregate: { aggregate: { count: 1 } } },
      }),
    };
  };

  const db = createNhostGraphqlClient({
    graphqlUrl: 'https://skasprod.hasura.ap-south-1.nhost.run/v1/graphql',
    adminSecret: 'server-only-secret',
    fetchImpl: mockFetch,
  });

  // Reject SQL/GraphQL injection attempts in table or column identifiers
  assert.throws(() => db.from('farmers; DROP TABLE bills;'), /Invalid SQL\/GraphQL table/);
  assert.throws(() => db.from('farmers').select('id').eq('id) { a }', 'x'), /Invalid SQL\/GraphQL column/);

  const res = await db
    .from('farmers')
    .select('id, full_name', { count: 'exact' })
    .eq('mobile_number', '9876543210')
    .order('full_name', { ascending: true })
    .limit(10);

  assert.equal(res.error, null);
  assert.equal(res.count, 1);
  assert.equal(res.data[0].full_name, 'Murugan');
  assert.equal(calls[0].headers['x-hasura-admin-secret'], 'server-only-secret');
  assert.deepEqual(calls[0].body.variables.where, { mobile_number: { _eq: '9876543210' } });

  const probe = await db.probeConnection(['farmers', 'bills']);
  assert.equal(probe.connected, true);
  assert.equal(probe.schema_ready, true);
  assert.deepEqual(probe.missing_tables, []);
});

test('createNhostGraphqlClient classifies 401 auth failure and GraphQL errors honestly', async () => {
  const authDb = createNhostGraphqlClient({
    graphqlUrl: 'https://skasprod.hasura.ap-south-1.nhost.run/v1/graphql',
    adminSecret: 'wrong',
    fetchImpl: async () => ({ ok: false, status: 401, text: async () => JSON.stringify({ error: 'invalid x-hasura-admin-secret' }) }),
  });
  const probe = await authDb.probeConnection(['farmers']);
  assert.equal(probe.connected, false);
  assert.equal(probe.error_code, 'NHOST_AUTH_FAILED');

  const missingDb = createNhostGraphqlClient({
    graphqlUrl: 'https://skasprod.hasura.ap-south-1.nhost.run/v1/graphql',
    adminSecret: 'ok',
    fetchImpl: async () => ({
      ok: true,
      status: 200,
      text: async () => JSON.stringify({ errors: [{ message: "field 'bills' not found in type: 'query_root'" }] }),
    }),
  });
  const missingProbe = await missingDb.probeConnection(['bills']);
  assert.equal(missingProbe.connected, true);
  assert.equal(missingProbe.schema_ready, false);
  assert.deepEqual(missingProbe.missing_tables, ['bills']);
});

test('createNhostStorageClient enforces private bucket allowlist, sanitizes filenames, and verifies HMAC tokens', async () => {
  assert.deepEqual([...ALLOWED_BUCKETS], ['bill-pdfs', 'payment-receipts', 'farmer-documents']);
  assert.equal(sanitizeFileName('../../etc/passwd'), 'passwd');
  assert.equal(sanitizeFileName('bill #101 (final).pdf'), 'bill__101__final_.pdf');

  const storage = createNhostStorageClient({
    storageUrl: 'https://skasprod.storage.ap-south-1.nhost.run/v1',
    adminSecret: 'server-secret',
  });

  await assert.rejects(
    () => storage.upload({ bucketId: 'public-evil', fileName: 'a.pdf', buffer: Buffer.from('%PDF') }),
    /Storage bucket not allowed/,
  );

  const token = storage.createSignedDownloadToken({
    fileId: '11111111-2222-3333-4444-555555555555',
    bucketId: 'bill-pdfs',
    ttlSeconds: 300,
    secret: 'jwt-signing-secret',
  });
  const decoded = storage.verifySignedDownloadToken(token, 'jwt-signing-secret');
  assert.equal(decoded.b, 'bill-pdfs');
  assert.equal(storage.verifySignedDownloadToken(token, 'wrong-secret'), null);
  assert.equal(storage.verifySignedDownloadToken(`${token}z`, 'jwt-signing-secret'), null);
  assert.equal(storage.verifySignedDownloadToken('not-a-token', 'jwt-signing-secret'), null);
});

test('reconcileDataset verifies exact integer-paise totals and detects ledger drift including opening_balance', () => {
  const source = {
    farmers: [{ id: 'f1', opening_balance: 500.25, outstanding_balance: 1700.50 }],
    bills: [{ id: 'b1', total_amount: 1500.75 }],
    payments: [{ id: 'p1', amount_paid: 300.50 }],
    account_ledger: [
      { id: 'l1', farmer_id: 'f1', debit_amount: 1500.75, credit_amount: 0, is_reversed: false },
      { id: 'l2', farmer_id: 'f1', debit_amount: 0, credit_amount: 300.50, is_reversed: false },
      { id: 'l3', farmer_id: 'f1', debit_amount: 999.00, credit_amount: 0, is_reversed: true },
    ],
    products: [],
    field_visit_requests: [],
    staff_users: [],
  };

  const ok = reconcileDataset(source, structuredClone(source));
  assert.equal(ok.ok, true);
  assert.equal(ok.financialPaise.bills_total.source, '1500.75');
  assert.equal(ok.financialPaise.payments_total.target, '300.50');
  assert.equal(ok.ledgerDriftFarmers.length, 0);

  const drifted = structuredClone(source);
  drifted.farmers[0].outstanding_balance = 1699.50;
  const bad = reconcileDataset(source, drifted);
  assert.equal(bad.ok, false);
  assert.equal(bad.ledgerDriftFarmers.length, 1);
  assert.equal(bad.ledgerDriftFarmers[0].ledger_balance, '1700.50');
  assert.equal(bad.ledgerDriftFarmers[0].cached_balance, '1699.50');
});

test('createSkasApp /api/health parses JSON NHOST_JWT_SECRET and propagates missing_tables and NHOST_AUTH_FAILED', async () => {
  const { createSkasApp } = await import('../functions/_shared/app.js');
  const prevEnv = {
    NHOST_JWT_SECRET: process.env.NHOST_JWT_SECRET,
    JWT_SECRET: process.env.JWT_SECRET,
    NHOST_SUBDOMAIN: process.env.NHOST_SUBDOMAIN,
    NHOST_REGION: process.env.NHOST_REGION,
    NHOST_GRAPHQL_URL: process.env.NHOST_GRAPHQL_URL,
    NHOST_ADMIN_SECRET: process.env.NHOST_ADMIN_SECRET,
  };
  const restore = () => {
    for (const [k, v] of Object.entries(prevEnv)) {
      if (v === undefined) delete process.env[k];
      else process.env[k] = v;
    }
  };
  const invoke = async (appInstance, urlPath) => {
    const response = await appInstance.handle(new Request(`https://example.nhost.run${urlPath}`, { method: 'GET' }));
    return { status: response.status, body: await response.json() };
  };

  try {
    delete process.env.JWT_SECRET;
    process.env.NHOST_JWT_SECRET = JSON.stringify({ type: 'HS256', key: 'hs256-runtime-key' });
    process.env.NHOST_SUBDOMAIN = 'skasprod';
    process.env.NHOST_REGION = 'ap-south-1';
    process.env.NHOST_ADMIN_SECRET = 'server-secret';

    const missingTablesApp = createSkasApp({
      jwt: { verify: () => ({}), sign: () => 'tok' },
      customDb: {
        probeConnection: async () => ({
          connected: true,
          schema_ready: false,
          error_code: 'SCHEMA_INCOMPLETE',
          error: 'Missing tables: bills',
          missing_tables: ['bills'],
          latency_ms: 12,
        }),
      },
      mountPrefixes: [],
    });
    const r1 = await invoke(missingTablesApp, '/api/health');
    assert.equal(r1.status, 503);
    assert.equal(r1.body.jwt_configured, true);
    assert.equal(r1.body.database_reachable, true);
    assert.equal(r1.body.schema_ready, false);
    assert.equal(r1.body.database_error_code, 'SCHEMA_INCOMPLETE');
    assert.deepEqual(r1.body.missing_tables, ['bills']);

    const authFailApp = createSkasApp({
      jwt: { verify: () => ({}), sign: () => 'tok' },
      customDb: {
        probeConnection: async () => ({
          connected: false,
          schema_ready: false,
          error_code: 'NHOST_AUTH_FAILED',
          error: 'Invalid NHOST_ADMIN_SECRET',
          missing_tables: [],
          latency_ms: 8,
        }),
      },
      mountPrefixes: [],
    });
    const r2 = await invoke(authFailApp, '/api/health');
    assert.equal(r2.status, 503);
    assert.equal(r2.body.database_error_code, 'NHOST_AUTH_FAILED');
    assert.equal(r2.body.database_error.includes('DATABASE_URL'), false);

    delete process.env.NHOST_GRAPHQL_URL;
    delete process.env.NHOST_SUBDOMAIN;
    delete process.env.NHOST_REGION;
    delete process.env.NHOST_ADMIN_SECRET;
    const unconfiguredApp = createSkasApp({
      jwt: { verify: () => ({}), sign: () => 'tok' },
      mountPrefixes: [],
    });
    const r3 = await invoke(unconfiguredApp, '/api/health');
    assert.equal(r3.status, 503);
    assert.equal(r3.body.database_error_code, 'GRAPHQL_ENDPOINT_MISSING');
    assert.equal(r3.body.database_error.includes('DATABASE_URL'), false);
  } finally {
    restore();
  }
});

