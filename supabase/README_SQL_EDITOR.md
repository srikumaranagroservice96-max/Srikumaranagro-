# SRI KUMARAN AGRO SERVICE — Supabase SQL Editor Execution Guide

This project uses **Supabase PostgreSQL ONLY** (no Firebase, Firestore, or MongoDB). All existing Phase 1–20 tables are reused with **zero duplicate tables** and **zero demo data**.

## 1. Execution Order in Supabase SQL Editor

1. Open your Supabase project → **SQL Editor** → **New Query**.
2. **New project only:** Paste and run `supabase/schema.sql` first.
   - *(Skip if your database already has `farmers`, `bills`, `payments`, `account_ledger`, and `staff_users`.)*
3. **Existing AND new projects:** Paste and run `supabase/migrations/20261221_core_production_hardening.sql`.
   - This migration is **100% idempotent** (safe to re-run without duplicating tables, triggers, indexes, or policies).
   - Adds:
     - `public.role_permissions` RBAC matrix
     - `set_updated_at()` triggers on `staff_users`, `farmers`, `products`, `field_visit_requests`, `role_permissions`
     - Performance & FK indexes (`bills`, `bill_items`, `payments`, `payment_allocations`, `field_visit_requests`, `audit_logs`)
     - Duplicate-prevention unique partial indexes on `public.account_ledger` (blocks double bill debit, double payment credit, or double reversal)
     - Missing least-privilege farmer RLS policies (`payment_allocations_select_own`, `field_visit_reports_select_own`, `visits_insert_own_requested`)
     - Hardened `SECURITY DEFINER` RPCs (`calculate_farmer_balance`, `get_farmer_account_statement`, `reverse_ledger_entry_atomic`, `reconcile_farmer_balances`)

## 2. Verification Queries (Run After Migration)

```sql
-- Confirm all core tables exist and have RLS enabled
select tablename, rowsecurity
from pg_tables
where schemaname = 'public'
  and tablename in (
    'farmers','bills','bill_items','payments','payment_allocations',
    'account_ledger','field_visit_requests','field_visit_reports',
    'staff_users','role_permissions','audit_logs','otp_challenges'
  )
order by tablename;

-- Verify zero balance drift between cached farmers.outstanding_balance and immutable ledger
select * from public.reconcile_farmer_balances() where drift <> 0;

-- Confirm RBAC matrix populated
select role, count(*) as permissions
from public.role_permissions
group by role
order by role;
```

## 3. Security Checklist

- **Never** put `SUPABASE_SERVICE_ROLE_KEY`, `JWT_SECRET`, or `MINIMOTH_API_KEY` in frontend, PWA, or Android APK code.
- Configure them exclusively in your **backend Node.js hosting service** environment variables (`backend/.env.example`).
- Provision Master Admin securely via:
  ```bash
  MASTER_ADMIN_EMAIL=... MASTER_ADMIN_INITIAL_PASSWORD=... node backend/provision_master_admin.js
  ```
- Farmers cannot mutate balances, bills, payments, or ledger rows directly; all financial operations execute atomically through server-validated RPC functions inside PostgreSQL transactions.
