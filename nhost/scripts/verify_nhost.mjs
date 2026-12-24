import { createNhostGraphqlClient, resolveNhostEndpoints } from '../functions/_shared/nhostDb.js';

/**
 * Live Nhost Deployment Verification Script
 * Verifies Hasura GraphQL connectivity, required schema tables, and Nhost Function health.
 */
const endpoints = resolveNhostEndpoints({
  subdomain: process.env.NHOST_SUBDOMAIN,
  region: process.env.NHOST_REGION,
  graphqlUrl: process.env.NHOST_GRAPHQL_URL || process.env.HASURA_GRAPHQL_ENDPOINT,
});
const adminSecret = String(process.env.NHOST_ADMIN_SECRET || process.env.HASURA_GRAPHQL_ADMIN_SECRET || '').trim();

if (!endpoints.graphqlUrl || !adminSecret) {
  console.error('Set NHOST_SUBDOMAIN, NHOST_REGION, and NHOST_ADMIN_SECRET (server-side only) before running.');
  process.exit(1);
}

const db = createNhostGraphqlClient({ graphqlUrl: endpoints.graphqlUrl, adminSecret });
const requiredTables = [
  'branches', 'staff_users', 'farmers', 'otp_challenges', 'products', 'bills',
  'bill_items', 'payments', 'payment_allocations', 'account_ledger',
  'field_visit_requests', 'notifications', 'push_subscriptions',
  'whatsapp_templates', 'whatsapp_message_logs', 'audit_logs',
];
const probe = await db.probeConnection(requiredTables);
console.log('Hasura/Postgres Schema Probe:', JSON.stringify(probe, null, 2));

if (endpoints.subdomain && endpoints.region) {
  const fnUrl = `https://${endpoints.subdomain}.functions.${endpoints.region}.nhost.run/v1/health`;
  try {
    const res = await fetch(fnUrl);
    const body = await res.json().catch(() => ({}));
    console.log(`Nhost Function Health (${fnUrl}) -> HTTP ${res.status}:`, JSON.stringify(body, null, 2));
  } catch (err) {
    console.error(`Nhost Function unreachable (${fnUrl}):`, err.message);
  }
}
process.exit(probe.connected && probe.schema_ready ? 0 : 1);
