-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — Core Production Hardening Migration (Corrected)
-- Fixes ERROR: 42P01: relation "public.staff_users" does not exist.
--
-- Features:
--   • Dynamically detects existing staff table (staff_users / staff_profiles / staff)
--   • Never creates duplicate staff tables
--   • Never drops or resets existing tables or data
--   • Skips missing tables cleanly with clear NOTICE messages (or tells you to run
--     supabase/schema.sql first if your Supabase database is blank)
--   • Strictly Supabase PostgreSQL ONLY. Zero Firebase/Firestore.
-- ============================================================================

begin;

-- ── 0. PRE-FLIGHT CHECK (Non-destructive) ────────────────────────────────────
do $$
declare
    v_staff_table text;
begin
    if to_regclass('public.staff_users') is not null then
        v_staff_table := 'public.staff_users';
    elsif to_regclass('public.staff_profiles') is not null then
        v_staff_table := 'public.staff_profiles';
    elsif to_regclass('public.staff') is not null then
        v_staff_table := 'public.staff';
    end if;

    if v_staff_table is null and to_regclass('public.farmers') is null then
        raise exception 'Base schema is missing (neither public.staff_users nor public.farmers exists). Run supabase/schema.sql FIRST, then re-run this migration.';
    end if;

    if v_staff_table is not null then
        raise notice 'Detected existing staff table: % (reusing it; no duplicate created).', v_staff_table;
    else
        raise notice 'No staff table found yet; skipping staff trigger/grants without creating a duplicate.';
    end if;
end $$;

-- ── 1. SHARED updated_at TRIGGER FUNCTION (Schema-aware) ─────────────────────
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
declare
    v_tbl text;
    v_has_updated_at boolean;
begin
    foreach v_tbl in array array[
        'staff_users',
        'staff_profiles',
        'staff',
        'farmers',
        'products',
        'field_visit_requests'
    ] loop
        if to_regclass('public.' || v_tbl) is not null then
            select exists (
                select 1
                from information_schema.columns
                where table_schema = 'public'
                  and table_name = v_tbl
                  and column_name = 'updated_at'
            ) into v_has_updated_at;

            if v_has_updated_at then
                execute format('drop trigger if exists trg_%I_updated_at on public.%I', v_tbl, v_tbl);
                execute format(
                    'create trigger trg_%I_updated_at before update on public.%I for each row execute function public.set_updated_at()',
                    v_tbl, v_tbl
                );
                raise notice 'Attached updated_at trigger to public.%', v_tbl;
            else
                raise notice 'Skipping updated_at trigger on public.% (column updated_at not present)', v_tbl;
            end if;
        end if;
    end loop;
end $$;

-- ── 2. NORMALIZED ADMIN ROLES & PERMISSIONS TABLE ────────────────────────────
-- Uses existing public.staff_role enum if present, otherwise text so it never fails.
do $$
begin
    if to_regtype('public.staff_role') is not null then
        create table if not exists public.role_permissions (
            role public.staff_role not null,
            permission_key text not null,
            description text not null default '',
            is_allowed boolean not null default true,
            created_at timestamptz not null default now(),
            updated_at timestamptz not null default now(),
            primary key (role, permission_key)
        );
    else
        create table if not exists public.role_permissions (
            role text not null,
            permission_key text not null,
            description text not null default '',
            is_allowed boolean not null default true,
            created_at timestamptz not null default now(),
            updated_at timestamptz not null default now(),
            primary key (role, permission_key)
        );
    end if;
end $$;

drop trigger if exists trg_role_permissions_updated_at on public.role_permissions;
create trigger trg_role_permissions_updated_at
    before update on public.role_permissions
    for each row execute function public.set_updated_at();

-- Seed baseline RBAC matrix safely (handles enum values added in later phases)
do $$
begin
    insert into public.role_permissions (role, permission_key, description, is_allowed) values
        ('master_admin', 'farmers:manage', 'Create, update, approve, and disable farmer accounts', true),
        ('master_admin', 'bills:create', 'Create bills and POS invoices', true),
        ('master_admin', 'bills:reverse', 'Issue reversal or adjustment entries', true),
        ('master_admin', 'payments:record', 'Record and allocate farmer payments', true),
        ('master_admin', 'credit:manage', 'Configure credit limits and approve overrides', true),
        ('master_admin', 'staff:manage', 'Manage staff profiles, roles, and passwords', true),
        ('master_admin', 'visits:manage', 'Assign officers and close field visits', true),
        ('master_admin', 'reports:view', 'View financial reports, statements, and audit logs', true),
        ('billing_staff', 'bills:create', 'Create bills and POS invoices', true),
        ('billing_staff', 'payments:record', 'Record and allocate farmer payments', true),
        ('billing_staff', 'farmers:view', 'View farmer accounts and balances', true),
        ('billing_staff', 'reports:daily', 'View own daily billing summary', true),
        ('field_officer', 'visits:manage', 'View assigned field visits and submit reports', true),
        ('field_officer', 'farmers:view', 'View assigned farmer details', true)
    on conflict (role, permission_key) do nothing;

    -- Optional Phase 3/4 enum roles (only insert if supported)
    begin
        insert into public.role_permissions (role, permission_key, description, is_allowed) values
            ('stock_manager', 'inventory:manage', 'Manage stock, batches, suppliers, and purchases', true)
        on conflict (role, permission_key) do nothing;
    exception when invalid_text_representation then
        raise notice 'staff_role enum does not include stock_manager yet; skipping that seed row.';
    end;

    begin
        insert into public.role_permissions (role, permission_key, description, is_allowed) values
            ('collection_staff', 'payments:record', 'Record field payment collections', true),
            ('collection_staff', 'farmers:view', 'View overdue farmer balances', true)
        on conflict (role, permission_key) do nothing;
    exception when invalid_text_representation then
        raise notice 'staff_role enum does not include collection_staff yet; skipping those seed rows.';
    end;
end $$;

alter table public.role_permissions enable row level security;
drop policy if exists "deny_all_role_permissions" on public.role_permissions;
create policy "deny_all_role_permissions"
    on public.role_permissions for all using (false);

-- ── 3. PERFORMANCE & DUPLICATE-PREVENTION INDEXES (Guarded) ──────────────────
do $$
begin
    if to_regclass('public.bills') is not null then
        execute 'create index if not exists idx_bills_farmer_date on public.bills (farmer_id, bill_date desc)';
        if exists (
            select 1 from information_schema.columns
            where table_schema = 'public' and table_name = 'bills' and column_name = 'due_date'
        ) then
            execute 'create index if not exists idx_bills_status_due on public.bills (status, due_date) where balance_due > 0';
        end if;
    end if;

    if to_regclass('public.bill_items') is not null then
        execute 'create index if not exists idx_bill_items_bill_id on public.bill_items (bill_id)';
    end if;

    if to_regclass('public.payments') is not null then
        execute 'create index if not exists idx_payments_farmer_date on public.payments (farmer_id, payment_date desc)';
    end if;

    if to_regclass('public.payment_allocations') is not null then
        execute 'create index if not exists idx_payment_allocations_bill_id on public.payment_allocations (bill_id)';
        execute 'create index if not exists idx_payment_allocations_payment_id on public.payment_allocations (payment_id)';
    end if;

    if to_regclass('public.field_visit_requests') is not null then
        execute 'create index if not exists idx_field_visits_farmer_created on public.field_visit_requests (farmer_id, created_at desc)';
        execute 'create index if not exists idx_field_visits_status_preferred on public.field_visit_requests (status, preferred_visit_date)';
    end if;

    if to_regclass('public.audit_logs') is not null then
        execute 'create index if not exists idx_audit_logs_entity_created on public.audit_logs (entity_type, entity_id, created_at desc)';
    end if;

    if to_regclass('public.farmers') is not null then
        execute 'create index if not exists idx_farmers_mobile_active on public.farmers (mobile_number) where is_active = true and is_approved = true';
    end if;

    if to_regclass('public.account_ledger') is not null then
        execute $idx$
            create unique index if not exists uidx_ledger_bill_debit
                on public.account_ledger (bill_id)
                where entry_type = 'debit' and bill_id is not null
        $idx$;
        execute $idx$
            create unique index if not exists uidx_ledger_payment_credit
                on public.account_ledger (payment_id)
                where entry_type = 'credit' and payment_id is not null
        $idx$;
        execute $idx$
            create unique index if not exists uidx_ledger_single_reversal
                on public.account_ledger (reverses_entry_id)
                where entry_type = 'reversal' and reverses_entry_id is not null
        $idx$;
    end if;
end $$;

-- ── 4. LEAST-PRIVILEGE RLS POLICIES & GRANTS (Guarded) ───────────────────────
do $$
declare
    v_tbl text;
begin
    if to_regclass('public.payment_allocations') is not null and to_regclass('public.payments') is not null then
        execute 'drop policy if exists "payment_allocations_select_own" on public.payment_allocations';
        execute $pol$
            create policy "payment_allocations_select_own"
                on public.payment_allocations for select
                using (
                    exists (
                        select 1 from public.payments p
                        where p.id = payment_allocations.payment_id
                          and p.farmer_id::text = auth.jwt() ->> 'farmer_id'
                    )
                )
        $pol$;
    end if;

    if to_regclass('public.field_visit_reports') is not null and to_regclass('public.field_visit_requests') is not null then
        execute 'drop policy if exists "field_visit_reports_select_own" on public.field_visit_reports';
        execute $pol$
            create policy "field_visit_reports_select_own"
                on public.field_visit_reports for select
                using (
                    exists (
                        select 1 from public.field_visit_requests vr
                        where vr.id = field_visit_reports.visit_request_id
                          and vr.farmer_id::text = auth.jwt() ->> 'farmer_id'
                    )
                )
        $pol$;
    end if;

    if to_regclass('public.field_visit_requests') is not null and to_regtype('public.visit_status') is not null then
        execute 'drop policy if exists "visits_insert_own_requested" on public.field_visit_requests';
        execute $pol$
            create policy "visits_insert_own_requested"
                on public.field_visit_requests for insert
                with check (
                    farmer_id::text = auth.jwt() ->> 'farmer_id'
                    and status = 'requested'::public.visit_status
                    and assigned_officer_id is null
                )
        $pol$;
    end if;

    -- Block direct client writes on financial tables
    foreach v_tbl in array array['farmers', 'bills', 'bill_items', 'payments', 'payment_allocations', 'account_ledger'] loop
        if to_regclass('public.' || v_tbl) is not null then
            execute format('revoke insert, update, delete on public.%I from anon, authenticated', v_tbl);
        end if;
    end loop;

    -- Block all client access to server-only sensitive tables (supports staff_users / staff_profiles / staff)
    foreach v_tbl in array array['otp_challenges', 'staff_users', 'staff_profiles', 'staff', 'audit_logs', 'role_permissions'] loop
        if to_regclass('public.' || v_tbl) is not null then
            execute format('revoke all on public.%I from anon, authenticated', v_tbl);
        end if;
    end loop;
end $$;

-- ── 5. AUTHORITATIVE BALANCE, STATEMENT, REVERSAL & RECONCILIATION RPCS ──────
do $$
begin
    if to_regclass('public.farmers') is not null and to_regclass('public.account_ledger') is not null then
        execute $fn$
            create or replace function public.calculate_farmer_balance(p_farmer_id uuid)
            returns table (
                farmer_id uuid,
                opening_balance numeric(12,2),
                total_debits numeric(12,2),
                total_credits numeric(12,2),
                ledger_balance numeric(12,2),
                cached_balance numeric(12,2),
                balance_drift numeric(12,2)
            )
            language sql
            stable
            security definer
            set search_path = public
            as $body$
                select
                    f.id as farmer_id,
                    f.opening_balance,
                    coalesce(sum(l.debit_amount), 0)::numeric(12,2) as total_debits,
                    coalesce(sum(l.credit_amount), 0)::numeric(12,2) as total_credits,
                    (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0))::numeric(12,2) as ledger_balance,
                    f.outstanding_balance as cached_balance,
                    (f.outstanding_balance - (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0)))::numeric(12,2) as balance_drift
                from public.farmers f
                left join public.account_ledger l on l.farmer_id = f.id
                where f.id = p_farmer_id
                group by f.id, f.opening_balance, f.outstanding_balance;
            $body$;
        $fn$;

        execute $fn$
            create or replace function public.get_farmer_account_statement(
                p_farmer_id uuid,
                p_from timestamptz default null,
                p_to timestamptz default null
            )
            returns table (
                entry_id uuid,
                txn_date timestamptz,
                entry_type public.ledger_entry_type,
                reference_number text,
                bill_id uuid,
                payment_id uuid,
                description text,
                debit_amount numeric(12,2),
                credit_amount numeric(12,2),
                running_balance numeric(12,2),
                period_opening_balance numeric(12,2),
                period_closing_balance numeric(12,2)
            )
            language plpgsql
            stable
            security definer
            set search_path = public
            as $body$
            declare
                v_opening numeric(12,2) := 0;
                v_closing numeric(12,2) := 0;
            begin
                select f.opening_balance into v_opening
                from public.farmers f
                where f.id = p_farmer_id;

                if not found then
                    raise exception 'Farmer not found';
                end if;

                if p_from is not null then
                    select v_opening + coalesce(sum(l.debit_amount - l.credit_amount), 0)
                    into v_opening
                    from public.account_ledger l
                    where l.farmer_id = p_farmer_id
                      and l.txn_date < p_from;
                end if;

                select v_opening + coalesce(sum(l.debit_amount - l.credit_amount), 0)
                into v_closing
                from public.account_ledger l
                where l.farmer_id = p_farmer_id
                  and (p_from is null or l.txn_date >= p_from)
                  and (p_to is null or l.txn_date <= p_to);

                return query
                select
                    l.id,
                    l.txn_date,
                    l.entry_type,
                    l.reference_number,
                    l.bill_id,
                    l.payment_id,
                    l.description,
                    l.debit_amount,
                    l.credit_amount,
                    (v_opening + sum(l.debit_amount - l.credit_amount) over (order by l.txn_date asc, l.created_at asc, l.id asc))::numeric(12,2),
                    v_opening::numeric(12,2),
                    v_closing::numeric(12,2)
                from public.account_ledger l
                where l.farmer_id = p_farmer_id
                  and (p_from is null or l.txn_date >= p_from)
                  and (p_to is null or l.txn_date <= p_to)
                order by l.txn_date asc, l.created_at asc, l.id asc;
            end;
            $body$;
        $fn$;

        execute $fn$
            create or replace function public.reverse_ledger_entry_atomic(
                p_entry_id uuid,
                p_staff_id uuid,
                p_reason text
            )
            returns jsonb
            language plpgsql
            security definer
            set search_path = public
            as $body$
            declare
                v_orig public.account_ledger%rowtype;
                v_farmer public.farmers%rowtype;
                v_existing uuid;
                v_rev_id uuid;
                v_rev_no text;
                v_new_debit numeric(12,2);
                v_new_credit numeric(12,2);
                v_new_balance numeric(12,2);
            begin
                if p_reason is null or length(trim(p_reason)) < 5 then
                    raise exception 'A reversal reason (minimum 5 characters) is required';
                end if;

                select * into v_orig from public.account_ledger where id = p_entry_id;
                if not found then
                    raise exception 'Ledger entry not found';
                end if;
                if v_orig.entry_type = 'reversal' then
                    raise exception 'Cannot reverse a reversal entry';
                end if;

                select id into v_existing
                from public.account_ledger
                where reverses_entry_id = p_entry_id and entry_type = 'reversal';
                if found then
                    raise exception 'Ledger entry has already been reversed';
                end if;

                select * into v_farmer from public.farmers where id = v_orig.farmer_id for update;

                v_new_debit := v_orig.credit_amount;
                v_new_credit := v_orig.debit_amount;
                v_new_balance := v_farmer.outstanding_balance + v_new_debit - v_new_credit;
                v_rev_no := 'REV-' || v_orig.reference_number;

                insert into public.account_ledger (
                    farmer_id, entry_type, reference_number, bill_id, payment_id,
                    reverses_entry_id, description, debit_amount, credit_amount,
                    running_balance, created_by
                ) values (
                    v_orig.farmer_id, 'reversal', v_rev_no, v_orig.bill_id, v_orig.payment_id,
                    v_orig.id, 'REVERSAL of ' || v_orig.reference_number || ' — ' || trim(p_reason),
                    v_new_debit, v_new_credit, v_new_balance, p_staff_id
                ) returning id into v_rev_id;

                update public.farmers set
                    outstanding_balance = v_new_balance,
                    updated_at = now()
                where id = v_orig.farmer_id;

                if to_regclass('public.audit_logs') is not null then
                    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
                    values (
                        'master_admin', p_staff_id, 'REVERSE_LEDGER_ENTRY', 'account_ledger', v_rev_id,
                        jsonb_build_object(
                            'reverses_entry_id', v_orig.id,
                            'reference_number', v_rev_no,
                            'reason', trim(p_reason),
                            'balance_after', v_new_balance
                        )
                    );
                end if;

                return jsonb_build_object(
                    'reversal_entry_id', v_rev_id,
                    'reference_number', v_rev_no,
                    'balance_after', v_new_balance
                );
            end;
            $body$;
        $fn$;

        execute $fn$
            create or replace function public.reconcile_farmer_balances()
            returns table (
                farmer_id uuid,
                farmer_code text,
                full_name text,
                cached_balance numeric(12,2),
                ledger_balance numeric(12,2),
                drift numeric(12,2)
            )
            language sql
            stable
            security definer
            set search_path = public
            as $body$
                select
                    f.id as farmer_id,
                    f.farmer_code,
                    f.full_name,
                    f.outstanding_balance as cached_balance,
                    (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0))::numeric(12,2) as ledger_balance,
                    (f.outstanding_balance - (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0)))::numeric(12,2) as drift
                from public.farmers f
                left join public.account_ledger l on l.farmer_id = f.id
                group by f.id, f.farmer_code, f.full_name, f.opening_balance, f.outstanding_balance
                order by abs(f.outstanding_balance - (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0))) desc;
            $body$;
        $fn$;

        revoke execute on function public.calculate_farmer_balance(uuid) from public, anon, authenticated;
        revoke execute on function public.get_farmer_account_statement(uuid, timestamptz, timestamptz) from public, anon, authenticated;
        revoke execute on function public.reverse_ledger_entry_atomic(uuid, uuid, text) from public, anon, authenticated;
        revoke execute on function public.reconcile_farmer_balances() from public, anon, authenticated;
        grant execute on function public.calculate_farmer_balance(uuid) to service_role;
        grant execute on function public.get_farmer_account_statement(uuid, timestamptz, timestamptz) to service_role;
        grant execute on function public.reverse_ledger_entry_atomic(uuid, uuid, text) to service_role;
        grant execute on function public.reconcile_farmer_balances() to service_role;
    end if;

    begin
        alter function public.create_bill_atomic(uuid, uuid, jsonb, numeric, text, text) set search_path = public;
        revoke execute on function public.create_bill_atomic(uuid, uuid, jsonb, numeric, text, text) from public, anon, authenticated;
        grant execute on function public.create_bill_atomic(uuid, uuid, jsonb, numeric, text, text) to service_role;
    exception when undefined_function then null;
    end;

    begin
        alter function public.record_payment_atomic(uuid, uuid, uuid[], numeric, text, text, text) set search_path = public;
        revoke execute on function public.record_payment_atomic(uuid, uuid, uuid[], numeric, text, text, text) from public, anon, authenticated;
        grant execute on function public.record_payment_atomic(uuid, uuid, uuid[], numeric, text, text, text) to service_role;
    exception when undefined_function then null;
    end;
end $$;

commit;
