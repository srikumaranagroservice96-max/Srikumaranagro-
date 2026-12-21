-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — Create/Repair public.staff_users (Phase 1–20)
-- Fixes: ERROR: 42P01: relation "public.staff_users" does not exist
--
-- How to run:
--   Supabase Dashboard → SQL Editor → New Query → Paste → Run
--
-- Safety guarantees:
--   • Strictly Supabase PostgreSQL ONLY. Zero Firebase/Firestore.
--   • Non-destructive: NEVER drops, truncates, or resets any table or data.
--   • Duplicate-safe: Checks for public.staff_profiles / public.staff before
--     creating public.staff_users so duplicate staff tables are never created.
--   • Idempotent: Safe to run multiple times on blank or partially migrated DBs.
--   • Zero hardcoded secrets, passwords, or service_role keys.
-- ============================================================================

create extension if not exists "pgcrypto";

-- ── 1. ENUM TYPE: public.staff_role (All 6 roles used by backend/server.js) ──
-- Kept outside a transaction block for full compatibility across PostgreSQL versions.
do $$
begin
    create type public.staff_role as enum (
        'master_admin',
        'branch_manager',
        'billing_staff',
        'stock_manager',
        'collection_staff',
        'field_officer'
    );
exception when duplicate_object then
    null;
end $$;

alter type public.staff_role add value if not exists 'master_admin';
alter type public.staff_role add value if not exists 'branch_manager';
alter type public.staff_role add value if not exists 'billing_staff';
alter type public.staff_role add value if not exists 'stock_manager';
alter type public.staff_role add value if not exists 'collection_staff';
alter type public.staff_role add value if not exists 'field_officer';

-- ── 2. CREATE OR UPGRADE public.staff_users (No duplicate table creation) ───
do $$
begin
    if to_regclass('public.staff_users') is null then
        if to_regclass('public.staff_profiles') is not null then
            raise notice 'Found existing public.staff_profiles table. Skipping public.staff_users creation to avoid duplicate staff tables. Align queries to staff_profiles or rename intentionally.';
            return;
        end if;
        if to_regclass('public.staff') is not null then
            raise notice 'Found existing public.staff table. Skipping public.staff_users creation to avoid duplicate staff tables. Align queries to staff or rename intentionally.';
            return;
        end if;

        create table public.staff_users (
            id uuid primary key default gen_random_uuid(),
            full_name text not null,
            email text not null,
            mobile_number text,
            role public.staff_role not null default 'field_officer',
            password_hash text not null,
            is_active boolean not null default true,
            monthly_collection_target numeric(12,2) not null default 0
                check (monthly_collection_target >= 0),
            branch_id uuid,
            permissions jsonb not null default '{}'::jsonb,
            token_version integer not null default 1
                check (token_version >= 1),
            last_login_at timestamptz,
            suspended_reason text not null default '',
            password_reset_at timestamptz,
            must_change_password boolean not null default false,
            failed_login_attempts integer not null default 0
                check (failed_login_attempts >= 0),
            locked_until timestamptz,
            password_changed_at timestamptz,
            mfa_enabled boolean not null default false,
            created_at timestamptz not null default now(),
            updated_at timestamptz not null default now(),
            constraint staff_users_email_key unique (email),
            constraint staff_users_mobile_format_chk check (
                mobile_number is null
                or mobile_number = ''
                or mobile_number ~ '^[6-9][0-9]{9}$'
            )
        );

        raise notice 'Created table public.staff_users successfully.';
    else
        raise notice 'Table public.staff_users already exists; verifying all required columns.';
    end if;

    -- Ensure all Phase 3 / 8 / 20 columns exist if table came from an older schema
    alter table public.staff_users
        add column if not exists monthly_collection_target numeric(12,2) not null default 0,
        add column if not exists branch_id uuid,
        add column if not exists permissions jsonb not null default '{}'::jsonb,
        add column if not exists token_version integer not null default 1,
        add column if not exists last_login_at timestamptz,
        add column if not exists suspended_reason text not null default '',
        add column if not exists password_reset_at timestamptz,
        add column if not exists must_change_password boolean not null default false,
        add column if not exists failed_login_attempts integer not null default 0,
        add column if not exists locked_until timestamptz,
        add column if not exists password_changed_at timestamptz,
        add column if not exists mfa_enabled boolean not null default false,
        add column if not exists created_at timestamptz not null default now(),
        add column if not exists updated_at timestamptz not null default now();

    -- Allow NULL mobile_number so provisioning/staff creation without mobile never fails
    alter table public.staff_users
        alter column mobile_number drop not null;
end $$;

-- ── 3. OPTIONAL FOREIGN KEY TO public.branches (Only if branches exists) ────
do $$
begin
    if to_regclass('public.staff_users') is not null
       and to_regclass('public.branches') is not null
       and not exists (
           select 1
           from pg_constraint
           where conname = 'fk_staff_users_branch_id'
             and conrelid = 'public.staff_users'::regclass
       )
    then
        alter table public.staff_users
            add constraint fk_staff_users_branch_id
            foreign key (branch_id) references public.branches(id)
            on delete set null;
        raise notice 'Added foreign key fk_staff_users_branch_id -> public.branches(id).';
    end if;
end $$;

-- ── 4. INDEXES (Guarded) ────────────────────────────────────────────────────
do $$
begin
    if to_regclass('public.staff_users') is not null then
        -- Case-insensitive unique email (matches backend .toLowerCase() lookups)
        create unique index if not exists uidx_staff_users_email_lower
            on public.staff_users (lower(email));

        -- Unique mobile_number only when provided (allows multiple NULL / empty)
        create unique index if not exists uidx_staff_users_mobile_nonempty
            on public.staff_users (mobile_number)
            where mobile_number is not null and mobile_number <> '';

        create index if not exists idx_staff_users_role_active
            on public.staff_users (role, is_active);

        create index if not exists idx_staff_users_branch
            on public.staff_users (branch_id)
            where branch_id is not null;

        create index if not exists idx_staff_users_created_at
            on public.staff_users (created_at desc);
    end if;
end $$;

-- ── 5. AUTO-UPDATE updated_at TRIGGER ───────────────────────────────────────
create or replace function public.set_updated_at()
returns trigger
language plpgsql
set search_path = public
as $$
begin
    new.updated_at := now();
    return new;
end;
$$;

do $$
begin
    if to_regclass('public.staff_users') is not null then
        drop trigger if exists trg_staff_users_updated_at on public.staff_users;
        create trigger trg_staff_users_updated_at
            before update on public.staff_users
            for each row execute function public.set_updated_at();
    end if;
end $$;

-- ── 6. COMPATIBILITY TABLE: public.admin_password_resets (Phase 20) ─────────
do $$
begin
    if to_regclass('public.staff_users') is not null then
        create table if not exists public.admin_password_resets (
            id uuid primary key default gen_random_uuid(),
            staff_id uuid not null references public.staff_users(id) on delete cascade,
            token_hash text not null,
            salt text not null,
            expires_at timestamptz not null,
            consumed_at timestamptz,
            created_at timestamptz not null default now()
        );

        create index if not exists idx_admin_password_resets_staff_created
            on public.admin_password_resets (staff_id, created_at desc);
    end if;
end $$;

-- ── 7. ROW LEVEL SECURITY (RLS) & LEAST-PRIVILEGE GRANTS ────────────────────
-- Staff credentials & password hashes MUST NEVER be readable/writable by
-- anon or authenticated clients. Only the backend service_role accesses them.
do $$
begin
    if to_regclass('public.staff_users') is not null then
        alter table public.staff_users enable row level security;

        drop policy if exists "deny_all_staff" on public.staff_users;
        drop policy if exists "staff_users_deny_client_access" on public.staff_users;
        create policy "deny_all_staff"
            on public.staff_users
            for all
            to anon, authenticated
            using (false)
            with check (false);

        revoke all on table public.staff_users from anon, authenticated;
        grant select, insert, update, delete on table public.staff_users to service_role;
    end if;

    if to_regclass('public.admin_password_resets') is not null then
        alter table public.admin_password_resets enable row level security;

        drop policy if exists "deny_all_admin_password_resets" on public.admin_password_resets;
        create policy "deny_all_admin_password_resets"
            on public.admin_password_resets
            for all
            to anon, authenticated
            using (false)
            with check (false);

        revoke all on table public.admin_password_resets from anon, authenticated;
        grant select, insert, update, delete on table public.admin_password_resets to service_role;
    end if;
end $$;
