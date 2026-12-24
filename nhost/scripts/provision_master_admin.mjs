import crypto from 'node:crypto';
import { createNhostGraphqlClient, resolveNhostEndpoints } from '../functions/_shared/nhostDb.js';

/**
 * Secure, idempotent Master Admin provisioning script for Nhost PostgreSQL.
 *
 * Usage:
 *   NHOST_SUBDOMAIN=... NHOST_REGION=... NHOST_ADMIN_SECRET=... \
 *   MASTER_ADMIN_EMAIL=... MASTER_ADMIN_PASSWORD=... MASTER_ADMIN_NAME="Master Admin" \
 *   node nhost/scripts/provision_master_admin.mjs
 *
 * NEVER creates a default/hardcoded password. Password must be >= 12 characters.
 */
const email = String(process.env.MASTER_ADMIN_EMAIL || '').trim().toLowerCase();
const password = String(process.env.MASTER_ADMIN_PASSWORD || '');
const fullName = String(process.env.MASTER_ADMIN_NAME || 'Master Admin').trim();
const adminSecret = String(process.env.NHOST_ADMIN_SECRET || process.env.HASURA_GRAPHQL_ADMIN_SECRET || '').trim();

if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
  console.error('Error: Provide a valid MASTER_ADMIN_EMAIL environment variable.');
  process.exit(1);
}
if (password.length < 12) {
  console.error('Error: MASTER_ADMIN_PASSWORD must be at least 12 characters.');
  process.exit(1);
}
const endpoints = resolveNhostEndpoints({
  subdomain: process.env.NHOST_SUBDOMAIN,
  region: process.env.NHOST_REGION,
  graphqlUrl: process.env.NHOST_GRAPHQL_URL || process.env.HASURA_GRAPHQL_ENDPOINT,
});
if (!endpoints.graphqlUrl || !adminSecret) {
  console.error('Error: Set NHOST_SUBDOMAIN, NHOST_REGION, and NHOST_ADMIN_SECRET (or HASURA_GRAPHQL_ADMIN_SECRET).');
  process.exit(1);
}

const salt = crypto.randomBytes(16).toString('hex');
const derived = crypto.scryptSync(password, salt, 64).toString('hex');
const passwordHash = `${salt}:${derived}`;

const db = createNhostGraphqlClient({ graphqlUrl: endpoints.graphqlUrl, adminSecret });

const { data: existing, error: selErr } = await db
  .from('staff_users')
  .select('id, email, role, is_active')
  .eq('email', email)
  .maybeSingle();

if (selErr) {
  console.error('Database query failed:', selErr.message);
  process.exit(1);
}

if (existing) {
  console.log(`Master Admin already exists (${existing.email}, id=${existing.id}, role=${existing.role}). No changes made.`);
  process.exit(0);
}

const { data: created, error: insErr } = await db
  .from('staff_users')
  .insert({
    email,
    full_name: fullName,
    role: 'master_admin',
    password_hash: passwordHash,
    is_active: true,
    must_change_password: true,
  })
  .select('id, email, role')
  .single();

if (insErr) {
  console.error('Failed to provision Master Admin:', insErr.message);
  process.exit(1);
}

console.log(`Provisioned Master Admin: ${created.email} (id=${created.id}, must_change_password=true).`);
