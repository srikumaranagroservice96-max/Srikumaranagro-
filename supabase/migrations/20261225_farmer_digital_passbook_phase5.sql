-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — FARMER DIGITAL PASSBOOK PHASE 5
-- File: supabase/migrations/20261225_farmer_digital_passbook_phase5.sql
--
-- Self-healing, strictly additive & idempotent PostgreSQL migration.
-- Supabase PostgreSQL ONLY — no Firebase / Firestore database.
--
-- Reuses EXISTING financial tables (NO duplicate ledger/bill/payment tables):
--   public.farmers, public.staff_users, public.bills, public.payments,
--   public.payment_allocations, public.account_ledger, public.audit_logs
--
-- Includes:
--   1. Prerequisite table/enum checks (fail fast with clear message)
--   2. Safe public.set_updated_at() & public.set_notif_updated_at() helpers
--      created BEFORE any trigger references them
--   3. Idempotency key & performance indexes on account_ledger / payments
--   4. Farmer account correction / verification requests table + RLS + grants
--      + guarded updated_at trigger (only attached when updated_at exists)
--   5. Transaction-safe SECURITY DEFINER RPC: record_ledger_adjustment_atomic
--   6. Consistent summary RPC: get_farmer_passbook_summary
--   7. Least-privilege grants (service_role only for mutations/RPCs)
--
-- Preserves all existing data. Never drops, truncates, or resets tables.
-- ============================================================================

begin;

-- 0. Verify core prerequisite tables & ledger enum exist
do $$
begin
    if to_regclass('public.farmers') is null then
        raise exception 'Missing public.farmers. Run 20261221_full_core_postgresql.sql first.';
    end if;
    if to_regclass('public.staff_users') is null then
        raise exception 'Missing public.staff_users. Run 20261221_create_staff_users.sql first.';
    end if;
    if to_regclass('public.bills') is null then
        raise exception 'Missing public.bills. Run 20261221_full_core_postgresql.sql first.';
    end if;
    if to_regclass('public.payments') is null then
        raise exception 'Missing public.payments. Run 20261221_full_core_postgresql.sql first.';
    end if;
    if to_regclass('public.payment_allocations') is null then
        raise exception 'Missing public.payment_allocations. Run 20261221_full_core_postgresql.sql first.';
    end if;
    if to_regclass('public.account_ledger') is null then
        raise exception 'Missing public.account_ledger. Run 20261221_full_core_postgresql.sql first.';
    end if;
    if to_regclass('public.audit_logs') is null then
        raise exception 'Missing public.audit_logs. Run 20261221_full_core_postgresql.sql first.';
    end if;
    if to_regtype('public.ledger_entry_type') is null then
        raise exception 'Missing enum public.ledger_entry_type. Run 20261221_full_core_postgresql.sql first.';
    end if;
    if not exists (
        select 1
        from pg_enum e
        join pg_type t on t.oid = e.enumtypid
        join pg_namespace n on n.oid = t.typnamespace
        where n.nspname = 'public'
          and t.typname = 'ledger_entry_type'
          and e.enumlabel = 'adjustment'
    ) then
        raise exception 'Enum public.ledger_entry_type is missing value ''adjustment''.';
    end if;
end $$;

-- 1. Create or replace updated_at trigger functions BEFORE any trigger references them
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

create or replace function public.set_notif_updated_at()
returns trigger
language plpgsql
set search_path = public
as $$
begin
    new.updated_at := now();
    return new;
end;
$$;

-- 2. Idempotency & lookup columns + performance indexes on existing tables
--    (NOTE: account_ledger, payments, payment_allocations, audit_logs have NO updated_at
--     trigger attached here; account_ledger & audit_logs remain strictly append-only.)
alter table public.account_ledger
    add column if not exists idempotency_key text,
    add column if not exists adjustment_reason text;

create unique index if not exists idx_ledger_idempotency_key
    on public.account_ledger (idempotency_key)
    where idempotency_key is not null;

create index if not exists idx_ledger_farmer_type_date
    on public.account_ledger (farmer_id, entry_type, txn_date asc, created_at asc);

create index if not exists idx_payment_allocations_bill_id
    on public.payment_allocations (bill_id);

create index if not exists idx_payments_farmer_date
    on public.payments (farmer_id, payment_date desc);

-- 3. Farmer account correction / verification requests
-- Farmers may ONLY submit a request to review a bill/payment/balance.
-- Farmers can NEVER edit financial balances, bills, payments, or ledger entries.
create table if not exists public.account_correction_requests (
    id uuid primary key default gen_random_uuid(),
    request_code text not null unique,
    farmer_id uuid not null references public.farmers(id) on delete cascade,
    bill_id uuid references public.bills(id) on delete set null,
    payment_id uuid references public.payments(id) on delete set null,
    ledger_entry_id uuid references public.account_ledger(id) on delete set null,
    reference_number text,
    request_type text not null default 'balance_check'
        check (request_type in ('bill_mismatch', 'payment_missing', 'balance_check', 'wrong_entry', 'other')),
    description text not null check (length(trim(description)) >= 5),
    status text not null default 'open'
        check (status in ('open', 'under_review', 'resolved', 'rejected')),
    admin_notes text,
    reviewed_by uuid references public.staff_users(id) on delete set null,
    reviewed_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

alter table public.account_correction_requests
    add column if not exists updated_at timestamptz not null default now();

create index if not exists idx_correction_requests_farmer_created
    on public.account_correction_requests (farmer_id, created_at desc);

create index if not exists idx_correction_requests_status
    on public.account_correction_requests (status, created_at desc);

-- Attach updated_at trigger using public.set_updated_at() only if updated_at column exists
do $$
begin
    if exists (
        select 1
        from information_schema.columns
        where table_schema = 'public'
          and table_name = 'account_correction_requests'
          and column_name = 'updated_at'
    ) then
        drop trigger if exists trg_account_correction_requests_updated_at on public.account_correction_requests;
        create trigger trg_account_correction_requests_updated_at
            before update on public.account_correction_requests
            for each row execute function public.set_updated_at();
    end if;
end $$;

-- Strict RLS & least-privilege grants (all access goes through JWT-verified backend)
alter table public.account_correction_requests enable row level security;

drop policy if exists "deny_all_account_correction_requests" on public.account_correction_requests;
create policy "deny_all_account_correction_requests"
    on public.account_correction_requests
    for all
    to anon, authenticated
    using (false)
    with check (false);

revoke all on public.account_correction_requests from anon, authenticated;
grant select, insert, update, delete on public.account_correction_requests to service_role;

-- 4. Authorized, transaction-safe, idempotent Credit / Debit Adjustment RPC
-- Accounting convention:
--   debit  -> INCREASES amount owed by farmer (e.g. bill correction increase / debit note)
--   credit -> DECREASES amount owed by farmer (e.g. credit note / rebate / authorized discount)
create or replace function public.record_ledger_adjustment_atomic(
    p_farmer_id uuid,
    p_staff_id uuid,
    p_staff_role text,
    p_direction text,
    p_amount numeric,
    p_reason text,
    p_reference_no text default null,
    p_bill_id uuid default null,
    p_idempotency_key text default null,
    p_entry_label text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_farmer public.farmers%rowtype;
    v_existing public.account_ledger%rowtype;
    v_direction text := lower(trim(coalesce(p_direction, '')));
    v_reason text := trim(coalesce(p_reason, ''));
    v_amount numeric(12,2) := round(coalesce(p_amount, 0)::numeric, 2);
    v_debit numeric(12,2) := 0;
    v_credit numeric(12,2) := 0;
    v_new_balance numeric(12,2);
    v_ref text;
    v_desc text;
    v_entry_id uuid;
    v_idem text := nullif(trim(coalesce(p_idempotency_key, '')), '');
begin
    if p_farmer_id is null then
        raise exception 'farmer_id is required';
    end if;
    if v_direction not in ('credit', 'debit') then
        raise exception 'direction must be either credit or debit';
    end if;
    if v_amount <= 0 then
        raise exception 'adjustment amount must be greater than zero';
    end if;
    if length(v_reason) < 5 then
        raise exception 'an authorized adjustment reason (minimum 5 characters) is required';
    end if;

    -- Duplicate prevention via idempotency key
    if v_idem is not null then
        select * into v_existing
        from public.account_ledger
        where idempotency_key = v_idem
        limit 1;
        if found then
            return jsonb_build_object(
                'entry_id', v_existing.id,
                'reference_number', v_existing.reference_number,
                'direction', case when v_existing.debit_amount > 0 then 'debit' else 'credit' end,
                'amount', case when v_existing.debit_amount > 0 then v_existing.debit_amount else v_existing.credit_amount end,
                'balance_after', v_existing.running_balance,
                'duplicate', true
            );
        end if;
    end if;

    -- Lock farmer row for serialized running balance update
    select * into v_farmer
    from public.farmers
    where id = p_farmer_id
    for update;
    if not found then
        raise exception 'Farmer account not found';
    end if;

    if p_bill_id is not null then
        if not exists (select 1 from public.bills where id = p_bill_id and farmer_id = p_farmer_id) then
            raise exception 'Referenced bill does not belong to this farmer';
        end if;
    end if;

    if v_direction = 'debit' then
        v_debit := v_amount;
        v_new_balance := round((v_farmer.outstanding_balance + v_amount)::numeric, 2);
        v_ref := coalesce(nullif(trim(coalesce(p_reference_no, '')), ''), 'DADJ-' || to_char(now(), 'YYYYMMDDHH24MISS') || '-' || upper(substr(md5(random()::text), 1, 4)));
        v_desc := coalesce(nullif(trim(coalesce(p_entry_label, '')), ''), 'Debit Adjustment') || ': ' || v_reason;
    else
        v_credit := v_amount;
        v_new_balance := round((v_farmer.outstanding_balance - v_amount)::numeric, 2);
        v_ref := coalesce(nullif(trim(coalesce(p_reference_no, '')), ''), 'CADJ-' || to_char(now(), 'YYYYMMDDHH24MISS') || '-' || upper(substr(md5(random()::text), 1, 4)));
        v_desc := coalesce(nullif(trim(coalesce(p_entry_label, '')), ''), 'Credit Adjustment') || ': ' || v_reason;
    end if;

    insert into public.account_ledger (
        farmer_id, entry_type, reference_number, bill_id,
        description, debit_amount, credit_amount, running_balance,
        created_by, idempotency_key, adjustment_reason
    ) values (
        p_farmer_id, 'adjustment'::public.ledger_entry_type, v_ref, p_bill_id,
        v_desc, v_debit, v_credit, v_new_balance,
        p_staff_id, v_idem, v_reason
    ) returning id into v_entry_id;

    update public.farmers set
        outstanding_balance = v_new_balance,
        updated_at = now()
    where id = p_farmer_id;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values (
        coalesce(nullif(trim(coalesce(p_staff_role, '')), ''), 'master_admin'),
        p_staff_id,
        case when v_direction = 'debit' then 'LEDGER_DEBIT_ADJUSTMENT' else 'LEDGER_CREDIT_ADJUSTMENT' end,
        'account_ledger',
        v_entry_id,
        jsonb_build_object(
            'farmer_id', p_farmer_id,
            'reference_number', v_ref,
            'direction', v_direction,
            'amount', v_amount,
            'bill_id', p_bill_id,
            'reason', v_reason,
            'balance_before', v_farmer.outstanding_balance,
            'balance_after', v_new_balance,
            'idempotency_key', v_idem
        )
    );

    return jsonb_build_object(
        'entry_id', v_entry_id,
        'reference_number', v_ref,
        'direction', v_direction,
        'amount', v_amount,
        'balance_before', v_farmer.outstanding_balance,
        'balance_after', v_new_balance,
        'duplicate', false
    );
end;
$$;

-- 5. Consistent passbook summary RPC derived strictly from real database rows
create or replace function public.get_farmer_passbook_summary(
    p_farmer_id uuid,
    p_from date default null,
    p_to date default null
)
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    with farmer_row as (
        select
            id, farmer_code, full_name, mobile_number, village, district,
            opening_balance, total_purchase, total_paid, outstanding_balance, credit_limit
        from public.farmers
        where id = p_farmer_id
    ),
    prior_entries as (
        select
            coalesce(sum(debit_amount), 0) as prior_debit,
            coalesce(sum(credit_amount), 0) as prior_credit
        from public.account_ledger
        where farmer_id = p_farmer_id
          and p_from is not null
          and (txn_date at time zone 'Asia/Kolkata')::date < p_from
    ),
    period_entries as (
        select
            coalesce(sum(case when entry_type = 'debit' then debit_amount else 0 end), 0) as period_purchases,
            coalesce(sum(case when entry_type = 'credit' then credit_amount else 0 end), 0) as period_payments,
            coalesce(sum(case when entry_type = 'adjustment' then credit_amount else 0 end), 0) as period_credit_adj,
            coalesce(sum(case when entry_type = 'adjustment' then debit_amount else 0 end), 0) as period_debit_adj,
            coalesce(sum(case when entry_type = 'reversal' then debit_amount - credit_amount else 0 end), 0) as period_reversal_net,
            coalesce(sum(debit_amount), 0) as period_total_debit,
            coalesce(sum(credit_amount), 0) as period_total_credit,
            max(txn_date) as last_txn_date,
            count(*)::int as txn_count
        from public.account_ledger
        where farmer_id = p_farmer_id
          and (p_from is null or (txn_date at time zone 'Asia/Kolkata')::date >= p_from)
          and (p_to is null or (txn_date at time zone 'Asia/Kolkata')::date <= p_to)
    )
    select jsonb_build_object(
        'farmer_id', f.id,
        'farmer_code', f.farmer_code,
        'full_name', f.full_name,
        'mobile_number', f.mobile_number,
        'village', f.village,
        'district', f.district,
        'opening_balance', round((f.opening_balance + pe.prior_debit - pe.prior_credit)::numeric, 2),
        'total_purchases', round(p.period_purchases::numeric, 2),
        'total_payments', round(p.period_payments::numeric, 2),
        'credit_adjustments', round(p.period_credit_adj::numeric, 2),
        'debit_adjustments', round(p.period_debit_adj::numeric, 2),
        'reversal_net', round(p.period_reversal_net::numeric, 2),
        'closing_balance', round((f.opening_balance + pe.prior_debit - pe.prior_credit + p.period_total_debit - p.period_total_credit)::numeric, 2),
        'outstanding_balance', round(f.outstanding_balance::numeric, 2),
        'credit_limit', round(f.credit_limit::numeric, 2),
        'available_credit', greatest(0, round((f.credit_limit - f.outstanding_balance)::numeric, 2)),
        'last_transaction_date', p.last_txn_date,
        'transaction_count', p.txn_count
    )
    from farmer_row f
    cross join prior_entries pe
    cross join period_entries p;
$$;

-- Least-privilege execution grants
revoke execute on function public.record_ledger_adjustment_atomic(uuid, uuid, text, text, numeric, text, text, uuid, text, text) from public, anon, authenticated;
revoke execute on function public.get_farmer_passbook_summary(uuid, date, date) from public, anon, authenticated;

grant execute on function public.record_ledger_adjustment_atomic(uuid, uuid, text, text, numeric, text, text, uuid, text, text) to service_role;
grant execute on function public.get_farmer_passbook_summary(uuid, date, date) to service_role;

commit;
