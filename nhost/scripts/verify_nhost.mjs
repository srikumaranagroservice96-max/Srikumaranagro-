import { createNhostGraphqlClient, resolveNhostEndpoints } from '../functions/_shared/nhostDb.js';

/**
 * Live Nhost Deployment Verification Script
 * Verifies Auth, Storage, Hasura GraphQL, PostgreSQL schema tables, and Nhost Functions health.
 */
const endpoints = resolveNhostEndpoints({
  subdomain: process.env.NHOST_SUBDOMAIN,
  region: process.env.NHOST_REGION,
  graphqlUrl: process.env.NHOST_GRAPHQL_URL || process.env.HASURA_GRAPHQL_ENDPOINT,
  storageUrl: process.env.NHOST_STORAGE_URL,
  authUrl: process.env.NHOST_AUTH_URL,
});
const adminSecret = String(process.env.NHOST_ADMIN_SECRET || process.env.HASURA_GRAPHQL_ADMIN_SECRET || '').trim();

if (!endpoints.graphqlUrl || !adminSecret) {
  console.error('Set NHOST_SUBDOMAIN, NHOST_REGION, and NHOST_ADMIN_SECRET (server-side only) before running.');
  process.exit(1);
}

async function probeUrl(label, url) {
  try {
    const res = await fetch(url, { signal: AbortSignal.timeout(8000) });
    const text = await res.text();
    console.log(`${label} (${url}) -> HTTP ${res.status}: ${text.slice(0, 300)}`);
    return { ok: res.ok, status: res.status, text };
  } catch (err) {
    console.error(`${label} unreachable (${url}):`, err.message);
    return { ok: false, status: 0, text: '' };
  }
}

const requiredTables = [
  'branches', 'staff_users', 'farmers', 'otp_challenges', 'farmer_sessions', 'products', 'bills',
  'bill_items', 'payments', 'payment_allocations', 'account_ledger',
  'field_visit_requests', 'notifications', 'push_subscriptions',
  'whatsapp_templates', 'whatsapp_message_logs', 'audit_logs',
];

const db = createNhostGraphqlClient({ graphqlUrl: endpoints.graphqlUrl, adminSecret });
const probe = await db.probeConnection(requiredTables);
console.log('Hasura/Postgres Schema Probe:', JSON.stringify(probe, null, 2));

let functionsOk = false;
if (endpoints.subdomain && endpoints.region) {
  const { subdomain, region } = endpoints;
  await probeUrl('Auth Health', `https://${subdomain}.auth.${region}.nhost.run/v1/healthz`);
  await probeUrl('Storage Health', `https://${subdomain}.storage.${region}.nhost.run/healthz`);
  await probeUrl('Hasura Health', `https://${subdomain}.hasura.${region}.nhost.run/healthz`);
  const apiHealth = await probeUrl('Functions /v1/api/health', `https://${subdomain}.functions.${region}.nhost.run/v1/api/health`);
  await probeUrl('Functions /v1/health', `https://${subdomain}.functions.${region}.nhost.run/v1/health`);
  functionsOk = apiHealth.ok && !/item not found/i.test(apiHealth.text);
}

process.exit(probe.connected && probe.schema_ready && functionsOk ? 0 : 1);
