import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { createNhostGraphqlClient, resolveNhostEndpoints } from '../functions/_shared/nhostDb.js';

/**
 * Read-Only Pre-Cutover Backup Script for Nhost PostgreSQL (via Hasura GraphQL)
 * Exports all tracked SKAS tables to a timestamped JSON file with a SHA-256 checksum.
 *
 * Usage:
 *   NHOST_SUBDOMAIN=... NHOST_REGION=... NHOST_ADMIN_SECRET=... \
 *   node nhost/scripts/backup_nhost.mjs [output-dir]
 */
const TABLES = [
  'branches', 'staff_users', 'staff_sessions', 'farmers', 'farmer_registration_requests',
  'otp_challenges', 'product_categories', 'products', 'stock_movements', 'suppliers',
  'purchase_entries', 'purchase_entry_items', 'supplier_payments', 'bills', 'bill_items',
  'payments', 'payment_allocations', 'account_ledger', 'credit_reminders',
  'reminder_settings', 'reminder_schedules', 'reminder_logs', 'field_visit_requests',
  'field_visit_media', 'field_visit_recommendations', 'notifications', 'push_subscriptions',
  'notification_preferences', 'notification_campaigns', 'notification_delivery_logs',
  'whatsapp_settings', 'whatsapp_templates', 'whatsapp_message_logs', 'whatsapp_retry_queue',
  'business_settings', 'cash_book_entries', 'day_close_records', 'expenses',
  'loyalty_accounts', 'loyalty_transactions', 'reward_catalog', 'reward_redemptions',
  'farmer_offers', 'farmer_feedback', 'farmer_correction_requests', 'payment_intents',
  'offline_bill_sync_log', 'document_downloads', 'staff_password_resets', 'auth_logs',
  'audit_logs', 'farmer_qr_codes', 'seasonal_campaigns', 'crop_advisories',
  'inventory_batches', 'stock_transfers',
];

const outDir = path.resolve(process.argv[2] || './nhost-backups');
const endpoints = resolveNhostEndpoints({
  subdomain: process.env.NHOST_SUBDOMAIN,
  region: process.env.NHOST_REGION,
  graphqlUrl: process.env.NHOST_GRAPHQL_URL || process.env.HASURA_GRAPHQL_ENDPOINT,
});
const adminSecret = String(process.env.NHOST_ADMIN_SECRET || process.env.HASURA_GRAPHQL_ADMIN_SECRET || '').trim();

if (!endpoints.graphqlUrl || !adminSecret) {
  console.error('Error: Set NHOST_SUBDOMAIN, NHOST_REGION, and NHOST_ADMIN_SECRET (server-side only).');
  process.exit(1);
}

fs.mkdirSync(outDir, { recursive: true });
const db = createNhostGraphqlClient({ graphqlUrl: endpoints.graphqlUrl, adminSecret });
const snapshot = { exported_at: new Date().toISOString(), tables: {}, counts: {}, errors: [] };

for (const table of TABLES) {
  const { data, error } = await db.from(table).select('*');
  if (error) {
    snapshot.errors.push({ table, code: error.code, message: error.message });
    continue;
  }
  const rows = Array.isArray(data) ? data : [];
  snapshot.tables[table] = rows;
  snapshot.counts[table] = rows.length;
}

const stamp = new Date().toISOString().replace(/[:.]/g, '-');
const outPath = path.join(outDir, `skas-nhost-backup-${stamp}.json`);
const serialized = JSON.stringify(snapshot, null, 2);
fs.writeFileSync(outPath, serialized, 'utf8');
const sha256 = crypto.createHash('sha256').update(serialized).digest('hex');
fs.writeFileSync(`${outPath}.sha256`, `${sha256}  ${path.basename(outPath)}\n`, 'utf8');

console.log(JSON.stringify({
  ok: snapshot.errors.length === 0,
  backup_file: outPath,
  sha256,
  tables_exported: Object.keys(snapshot.tables).length,
  failed_tables: snapshot.errors.length,
}, null, 2));
process.exit(snapshot.errors.length === 0 ? 0 : 1);
