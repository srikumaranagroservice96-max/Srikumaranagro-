import fs from 'node:fs';
import { createNhostGraphqlClient, resolveNhostEndpoints } from '../functions/_shared/nhostDb.js';

/**
 * Idempotent Data Importer: JSON export -> Nhost PostgreSQL (via Hasura GraphQL)
 *
 * Preserves exact UUIDs, timestamps, and decimal currency strings (NUMERIC(14,2)).
 * Usage:
 *   NHOST_SUBDOMAIN=... NHOST_REGION=... NHOST_ADMIN_SECRET=... \
 *   node nhost/migration/import_nhost.mjs ./backup_export.json
 */
const exportPath = process.argv[2];
if (!exportPath || !fs.existsSync(exportPath)) {
  console.error('Usage: node nhost/migration/import_nhost.mjs <path-to-export.json>');
  process.exit(1);
}
const endpoints = resolveNhostEndpoints({
  subdomain: process.env.NHOST_SUBDOMAIN,
  region: process.env.NHOST_REGION,
  graphqlUrl: process.env.NHOST_GRAPHQL_URL || process.env.HASURA_GRAPHQL_ENDPOINT,
});
const adminSecret = String(process.env.NHOST_ADMIN_SECRET || process.env.HASURA_GRAPHQL_ADMIN_SECRET || '').trim();
if (!endpoints.graphqlUrl || !adminSecret) {
  console.error('Error: Set NHOST_SUBDOMAIN, NHOST_REGION, and NHOST_ADMIN_SECRET.');
  process.exit(1);
}

const IMPORT_ORDER = [
  'branches', 'staff_users', 'suppliers', 'farmers', 'farmer_auth_identities',
  'products', 'product_batches', 'purchase_entries', 'purchase_entry_items',
  'bills', 'bill_items', 'payments', 'payment_allocations', 'account_ledger',
  'credit_notes', 'cash_book_entries', 'daily_shop_closings', 'stock_movements',
  'supplier_ledgers', 'supplier_payments', 'field_visit_requests', 'field_visit_reports',
  'notifications', 'farmer_notification_preferences', 'push_subscriptions',
  'whatsapp_templates', 'whatsapp_message_logs', 'business_settings', 'audit_logs',
];

const data = JSON.parse(fs.readFileSync(exportPath, 'utf8'));
const db = createNhostGraphqlClient({ graphqlUrl: endpoints.graphqlUrl, adminSecret });

const summary = {};
for (const table of IMPORT_ORDER) {
  const rows = Array.isArray(data[table]) ? data[table] : [];
  if (!rows.length) continue;
  let imported = 0;
  let failed = 0;
  const batchSize = 100;
  for (let i = 0; i < rows.length; i += batchSize) {
    const chunk = rows.slice(i, i + batchSize);
    const { error } = await db.from(table).upsert(chunk, { onConflict: 'id' }).select('id');
    if (error) {
      failed += chunk.length;
      console.error(`[${table}] batch ${i}-${i + chunk.length} error:`, error.message);
    } else {
      imported += chunk.length;
    }
  }
  summary[table] = { source: rows.length, imported, failed };
  console.log(`[${table}] imported ${imported}/${rows.length} (failed=${failed})`);
}
console.log('Migration summary:', JSON.stringify(summary, null, 2));
