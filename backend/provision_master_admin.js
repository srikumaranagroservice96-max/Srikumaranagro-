#!/usr/bin/env node
/**
 * SRI KUMARAN AGRO SERVICE — Secure Master Admin Provisioning Script (Phase 20)
 *
 * Usage (run server-side only — NEVER embed credentials in frontend/APK):
 *   SUPABASE_URL=... SUPABASE_SERVICE_ROLE_KEY=... \
 *   MASTER_ADMIN_EMAIL=... MASTER_ADMIN_INITIAL_PASSWORD=... \
 *   node backend/provision_master_admin.js
 *
 * Security guarantees:
 *   - No hardcoded password anywhere in source code.
 *   - Password is hashed immediately with scrypt + 16-byte random salt.
 *   - Sets must_change_password = true so Admin must rotate on first login.
 *   - Prevents creating duplicate Master Admin accounts.
 */
import crypto from 'node:crypto';
import { createClient } from '@supabase/supabase-js';

const supabaseUrl = process.env.SUPABASE_URL;
const supabaseServiceKey = process.env.SUPABASE_SERVICE_ROLE_KEY;
const adminEmail = String(process.env.MASTER_ADMIN_EMAIL || '').trim().toLowerCase();
const initialPassword = String(process.env.MASTER_ADMIN_INITIAL_PASSWORD || '');
const fullName = String(process.env.MASTER_ADMIN_NAME || 'Sri Kumaran Master Admin').trim();
const mobileNumber = String(process.env.MASTER_ADMIN_MOBILE || '').trim();

if (!supabaseUrl || !supabaseServiceKey) {
  console.error('Error: SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are required.');
  process.exit(1);
}
if (!adminEmail || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(adminEmail)) {
  console.error('Error: Provide a valid MASTER_ADMIN_EMAIL via environment variable.');
  process.exit(1);
}
if (!initialPassword || initialPassword.length < 10) {
  console.error('Error: MASTER_ADMIN_INITIAL_PASSWORD must be provided via environment variable (min 10 characters).');
  process.exit(1);
}

function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString('hex');
  const key = crypto.scryptSync(password, salt, 64).toString('hex');
  return `${salt}:${key}`;
}

const supabase = createClient(supabaseUrl, supabaseServiceKey);

async function run() {
  // Block duplicate Master Admin accounts
  const { data: existingAdmins, error: listErr } = await supabase
    .from('staff_users')
    .select('id, email, is_active')
    .eq('role', 'master_admin');

  if (listErr) throw listErr;

  const matchingEmail = (existingAdmins || []).find((a) => a.email.toLowerCase() === adminEmail);
  if (matchingEmail) {
    console.log(`Master Admin already exists for ${adminEmail} (id=${matchingEmail.id}). No duplicate created.`);
    return;
  }
  if (existingAdmins && existingAdmins.length > 0) {
    console.error(
      `Refusing to create extra Master Admin account. Existing Master Admin count: ${existingAdmins.length}.`
    );
    process.exit(1);
  }

  const passwordHash = hashPassword(initialPassword);
  const { data: created, error: insertErr } = await supabase
    .from('staff_users')
    .insert({
      full_name: fullName,
      email: adminEmail,
      mobile_number: mobileNumber || null,
      role: 'master_admin',
      password_hash: passwordHash,
      is_active: true,
      must_change_password: true,
      failed_login_attempts: 0,
      token_version: 1,
    })
    .select('id, email, role, must_change_password')
    .single();

  if (insertErr) throw insertErr;

  console.log('Master Admin provisioned successfully:');
  console.log(`  id: ${created.id}`);
  console.log(`  email: ${created.email}`);
  console.log(`  role: ${created.role}`);
  console.log(`  must_change_password: ${created.must_change_password}`);
  console.log('Next step: Remove MASTER_ADMIN_INITIAL_PASSWORD from your environment and sign in to change the password immediately.');
}

run().catch((err) => {
  console.error('Provisioning failed:', err?.message || err);
  process.exit(1);
});
