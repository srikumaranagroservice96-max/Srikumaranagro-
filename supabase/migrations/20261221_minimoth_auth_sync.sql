-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — MiniMoth Auth Identity Mapping & Session Revocation
--
-- How to run:
--   Supabase Dashboard → SQL Editor → New Query → Paste ALL → Run
--   (Run AFTER 20261221_full_core_postgresql.sql or existing base schema.)
--
-- Safety guarantees:
--   • Strictly Supabase PostgreSQL ONLY. Zero Firebase/Firestore.
--   • Non-destructive & idempotent: never drops tables or deletes data.
--   • Does NOT create duplicate farmers or staff tables.
--   • Zero hardcoded secrets or API keys.
-- ============================================================================

create extension if not exists "pgcrypto";

-- ── 1. ADD token_version TO public.farmers FOR INSTANT LOGOUT / REVOCATION ───
do $$
begin
    if to_regclass('public.farmers') is not null then
        alter table public.farmers
            add column if not exists token_version integer not null default 1;
        raise notice 'Verified public.farmers.token_version column.';
    else
        raise exception 'public.farmers table does not exist yet. Run 20261221_full_core_postgresql.sql first.';
    end if;
end $$;

-- ── 2. STABLE PHONE <-> FARMER <-> MINIMOTH IDENTITY MAPPING ─────────────────
-- Stores only necessary identity metadata. NEVER stores MiniMoth access/refresh
-- tokens, raw OTP codes, or API keys.
create table if not exists public.farmer_auth_identities (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid not null references public.farmers(id) on delete cascade,
    phone_e164 text not null unique check (phone_e164 ~ '^\+91[6-9][0-9]{9}$'),
    provider text not null default 'minimoth',
    provider_identity_id text,
    last_verified_at timestamptz not null default now(),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists idx_farmer_auth_identities_farmer_id
    on public.farmer_auth_identities (farmer_id);

create unique index if not exists uidx_farmer_auth_provider_identity
    on public.farmer_auth_identities (provider, provider_identity_id)
    where provider_identity_id is not null and provider_identity_id <> '';

-- ── 3. AUTO-UPDATE updated_at TRIGGER ────────────────────────────────────────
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

drop trigger if exists trg_farmer_auth_identities_updated_at on public.farmer_auth_identities;
create trigger trg_farmer_auth_identities_updated_at
    before update on public.farmer_auth_identities
    for each row execute function public.set_updated_at();

-- ── 4. STRICT RLS & LEAST-PRIVILEGE GRANTS (service_role ONLY) ───────────────
alter table public.farmer_auth_identities enable row level security;

drop policy if exists "deny_all_farmer_auth_identities" on public.farmer_auth_identities;
create policy "deny_all_farmer_auth_identities"
    on public.farmer_auth_identities
    for all
    to anon, authenticated
    using (false)
    with check (false);

revoke all on table public.farmer_auth_identities from anon, authenticated;
grant select, insert, update, delete on table public.farmer_auth_identities to service_role;
