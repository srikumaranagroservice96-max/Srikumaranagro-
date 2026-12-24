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
