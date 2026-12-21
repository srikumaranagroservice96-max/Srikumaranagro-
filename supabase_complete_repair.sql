-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — COMPLETE SUPABASE REPAIR & MIGRATION SCRIPT
-- File: supabase_complete_repair.sql
--
-- Covers ALL 47 backend tables + role_permissions + payment_allocations +
-- field_visit_reports + ALL 18 PostgreSQL RPC functions + RLS + Triggers.
--
-- Execution Order:
--   1. Required extensions (pgcrypto) & complete enum types (outside txn)
--   2. Parent tables (staff_users, farmers, products, branches, suppliers...)
--   3. Child tables (bills, bill_items, payments, account_ledger, visits...)
--   4. Safe ALTER TABLE column repairs & foreign key constraints
--   5. Performance & duplicate-prevention indexes
--   6. Atomic PostgreSQL RPC functions (billing, payments, balance, statement)
--   7. updated_at & ledger immutability triggers
--   8. Row Level Security (RLS) enablement on all tables
--   9. Least-privilege role-based RLS policies & service_role grants
--  10. Non-destructive validation queries (verify all 47 tables, 18 RPCs, RLS)
--
-- Safety Guarantees:
--   • Strictly Supabase PostgreSQL ONLY. Zero Firebase/Firestore/MongoDB.
--   • NEVER drops tables, NEVER truncates, NEVER deletes farmer/financial data.
--   • Idempotent: safe on BOTH blank databases and partially migrated databases.
--   • Note on transactions: ALTER TYPE ... ADD VALUE runs outside BEGIN/COMMIT
--     for full compatibility across PostgreSQL versions (avoids SQLSTATE 25001/55P04).
--   • Zero hardcoded secrets, passwords, or service_role keys.
-- ============================================================================

create extension if not exists "pgcrypto";

-- Pre-ensure complete public.staff_role enum with all 6 roles used by backend/server.js
do $$ begin
    create type public.staff_role as enum (
        'master_admin',
        'branch_manager',
        'billing_staff',
        'stock_manager',
        'collection_staff',
        'field_officer'
    );
exception when duplicate_object then null;
end $$;

alter type public.staff_role add value if not exists 'master_admin';
alter type public.staff_role add value if not exists 'branch_manager';
alter type public.staff_role add value if not exists 'billing_staff';
alter type public.staff_role add value if not exists 'stock_manager';
alter type public.staff_role add value if not exists 'collection_staff';
alter type public.staff_role add value if not exists 'field_officer';

-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — Supabase PostgreSQL Schema & Row Level Security
-- Run in Supabase SQL Editor. Strictly no Firebase/Firestore required.
-- ============================================================================

-- 1. ENUM TYPES (idempotent — safe on existing or partially initialized databases)
--    (public.staff_role already initialized with all 6 roles above)

do $$ begin
    create type public.bill_status as enum ('paid', 'partially_paid', 'credit_outstanding');
exception when duplicate_object then null;
end $$;

do $$ begin
    create type public.ledger_entry_type as enum ('debit', 'credit', 'adjustment', 'reversal');
exception when duplicate_object then null;
end $$;

do $$ begin
    create type public.payment_status as enum ('pending_confirmation', 'confirmed', 'rejected');
exception when duplicate_object then null;
end $$;

do $$ begin
    create type public.visit_status as enum (
        'requested',
        'approved',
        'assigned',
        'visit_scheduled',
        'completed',
        'cancelled'
    );
exception when duplicate_object then null;
end $$;

do $$ begin
    create type public.visit_request_type as enum (
        'crop_disease',
        'pest_problem',
        'plant_growth_problem',
        'product_application_guidance',
        'fertilizer_guidance',
        'field_inspection',
        'general_agriculture_advice'
    );
exception when duplicate_object then null;
end $$;

-- 2. STAFF USERS
create table if not exists public.staff_users (
    id uuid primary key default gen_random_uuid(),
    full_name text not null,
    email text not null unique,
    mobile_number text,
    role public.staff_role not null,
    password_hash text not null,
    is_active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- 3. FARMERS
create table if not exists public.farmers (
    id uuid primary key default gen_random_uuid(),
    farmer_code text not null unique, -- e.g. SKAS-F0001
    full_name text not null,
    mobile_number text not null unique check (mobile_number ~ '^[6-9][0-9]{9}$'),
    village text not null default '',
    district text not null default '',
    credit_limit numeric(12,2) not null default 0 check (credit_limit >= 0),
    opening_balance numeric(12,2) not null default 0,
    total_purchase numeric(12,2) not null default 0,
    total_paid numeric(12,2) not null default 0,
    outstanding_balance numeric(12,2) not null default 0,
    is_approved boolean not null default true,
    is_active boolean not null default true,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- 4. OTP CHALLENGES (server-only access; never expose to anon/authenticated)
create table if not exists public.otp_challenges (
    id uuid primary key default gen_random_uuid(),
    mobile_number text not null,
    otp_hash text not null,
    salt text not null,
    attempts integer not null default 0,
    max_attempts integer not null default 5,
    expires_at timestamptz not null,
    consumed_at timestamptz,
    created_at timestamptz not null default now()
);
create index if not exists idx_otp_mobile_created on public.otp_challenges (mobile_number, created_at desc);

-- 5. PRODUCTS
create table if not exists public.products (
    id uuid primary key default gen_random_uuid(),
    name text not null,
    brand text not null default '',
    pack_size text not null default '',
    selling_price numeric(12,2) not null check (selling_price >= 0),
    gst_percent numeric(5,2) not null default 0 check (gst_percent >= 0 and gst_percent <= 28),
    image_url text,
    is_active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- 6. BILLS & BILL ITEMS
create sequence if not exists public.bill_number_seq start 1001;
create sequence if not exists public.receipt_number_seq start 1;
create sequence if not exists public.visit_request_seq start 1;

create table if not exists public.bills (
    id uuid primary key default gen_random_uuid(),
    bill_number text not null unique,
    farmer_id uuid not null references public.farmers(id),
    bill_date timestamptz not null default now(),
    subtotal numeric(12,2) not null check (subtotal >= 0),
    total_discount numeric(12,2) not null default 0 check (total_discount >= 0),
    total_gst numeric(12,2) not null default 0 check (total_gst >= 0),
    total_amount numeric(12,2) not null check (total_amount >= 0),
    amount_paid numeric(12,2) not null default 0 check (amount_paid >= 0),
    balance_due numeric(12,2) not null check (balance_due >= 0),
    status public.bill_status not null default 'credit_outstanding',
    notes text,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);

create table if not exists public.bill_items (
    id uuid primary key default gen_random_uuid(),
    bill_id uuid not null references public.bills(id) on delete restrict,
    product_id uuid references public.products(id),
    product_name text not null,
    brand text not null default '',
    pack_size text not null default '',
    quantity numeric(10,3) not null check (quantity > 0),
    unit_price numeric(12,2) not null check (unit_price >= 0),
    discount_amount numeric(12,2) not null default 0 check (discount_amount >= 0),
    gst_percent numeric(5,2) not null default 0 check (gst_percent >= 0),
    gst_amount numeric(12,2) not null default 0 check (gst_amount >= 0),
    line_total numeric(12,2) not null check (line_total >= 0)
);

-- 7. PAYMENTS & ALLOCATIONS
create table if not exists public.payments (
    id uuid primary key default gen_random_uuid(),
    receipt_number text not null unique,
    farmer_id uuid not null references public.farmers(id),
    payment_date timestamptz not null default now(),
    amount_paid numeric(12,2) not null check (amount_paid > 0),
    payment_mode text not null, -- cash, upi, bank_transfer, cheque, other
    reference_note text,
    balance_after numeric(12,2) not null,
    status public.payment_status not null default 'confirmed',
    confirmed_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);

create table if not exists public.payment_allocations (
    id uuid primary key default gen_random_uuid(),
    payment_id uuid not null references public.payments(id) on delete restrict,
    bill_id uuid not null references public.bills(id) on delete restrict,
    allocated_amount numeric(12,2) not null check (allocated_amount > 0),
    created_at timestamptz not null default now()
);

-- 8. IMMUTABLE ACCOUNT LEDGER
create table if not exists public.account_ledger (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid not null references public.farmers(id),
    txn_date timestamptz not null default now(),
    entry_type public.ledger_entry_type not null,
    reference_number text not null, -- Bill No. or Receipt No. or Reversal No.
    bill_id uuid references public.bills(id),
    payment_id uuid references public.payments(id),
    reverses_entry_id uuid references public.account_ledger(id),
    description text not null,
    debit_amount numeric(12,2) not null default 0 check (debit_amount >= 0),
    credit_amount numeric(12,2) not null default 0 check (credit_amount >= 0),
    running_balance numeric(12,2) not null,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);
create index if not exists idx_ledger_farmer_date on public.account_ledger (farmer_id, txn_date asc, created_at asc);

-- Prevent silent modification or deletion of financial ledger entries
create or replace function public.prevent_ledger_mutation()
returns trigger language plpgsql set search_path = public as $$
begin
    raise exception 'account_ledger is immutable; record a reversal or adjustment entry instead';
end;
$$;

drop trigger if exists trg_immutable_ledger on public.account_ledger;
create trigger trg_immutable_ledger
before update or delete on public.account_ledger
for each row execute function public.prevent_ledger_mutation();

-- 9. FIELD VISIT REQUESTS & REPORTS
create table if not exists public.field_visit_requests (
    id uuid primary key default gen_random_uuid(),
    request_code text not null unique,
    farmer_id uuid not null references public.farmers(id),
    farmer_name text not null,
    mobile_number text not null,
    village text not null,
    district text not null,
    crop_name text not null,
    field_location text not null,
    request_type public.visit_request_type not null,
    problem_description text not null,
    preferred_visit_date date not null,
    scheduled_visit_date date,
    photo_urls text[] not null default '{}',
    voice_note_url text,
    status public.visit_status not null default 'requested',
    assigned_officer_id uuid references public.staff_users(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists public.field_visit_reports (
    id uuid primary key default gen_random_uuid(),
    visit_request_id uuid not null references public.field_visit_requests(id) on delete cascade,
    officer_id uuid not null references public.staff_users(id),
    visit_notes text not null,
    recommended_products text not null default '',
    follow_up_instructions text not null default '',
    report_photo_urls text[] not null default '{}',
    created_at timestamptz not null default now()
);

-- 10. NOTIFICATIONS & AUDIT LOGS
create table if not exists public.notifications (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid references public.farmers(id),
    staff_id uuid references public.staff_users(id),
    title text not null,
    message text not null,
    category text not null default 'general',
    is_read boolean not null default false,
    created_at timestamptz not null default now()
);

create table if not exists public.audit_logs (
    id uuid primary key default gen_random_uuid(),
    actor_role text not null,
    actor_id uuid,
    action text not null,
    entity_type text not null,
    entity_id uuid,
    details jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now()
);

-- 11. ATOMIC BILLING RPC (Executed by service-role backend only)
create or replace function public.create_bill_atomic(
    p_farmer_id uuid,
    p_staff_id uuid,
    p_items jsonb,
    p_amount_paid numeric,
    p_payment_mode text,
    p_notes text
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_farmer public.farmers%rowtype;
    v_bill_id uuid;
    v_bill_no text;
    v_item jsonb;
    v_subtotal numeric(12,2) := 0;
    v_discount numeric(12,2) := 0;
    v_gst numeric(12,2) := 0;
    v_total numeric(12,2) := 0;
    v_paid numeric(12,2) := greatest(coalesce(p_amount_paid, 0), 0);
    v_applied_paid numeric(12,2) := 0;
    v_balance_due numeric(12,2);
    v_running numeric(12,2);
    v_status public.bill_status;
    v_receipt_no text;
    v_payment_id uuid;
begin
    if jsonb_array_length(coalesce(p_items, '[]'::jsonb)) = 0 then
        raise exception 'Bill must contain at least one line item';
    end if;

    select * into v_farmer from public.farmers where id = p_farmer_id for update;
    if not found then
        raise exception 'Farmer not found';
    end if;

    v_bill_no := 'SKAS-' || nextval('public.bill_number_seq');

    -- Calculate authoritative totals from submitted line items
    for v_item in select * from jsonb_array_elements(p_items) loop
        declare
            v_qty numeric(10,3) := (v_item->>'quantity')::numeric;
            v_price numeric(12,2) := (v_item->>'unit_price')::numeric;
            v_disc numeric(12,2) := coalesce((v_item->>'discount_amount')::numeric, 0);
            v_gst_pct numeric(5,2) := coalesce((v_item->>'gst_percent')::numeric, 0);
            v_base numeric(12,2);
            v_taxable numeric(12,2);
            v_line_gst numeric(12,2);
        begin
            if v_qty is null or v_qty <= 0 then
                raise exception 'Line item quantity must be greater than zero';
            end if;
            if v_price is null or v_price < 0 then
                raise exception 'Line item unit price cannot be negative';
            end if;
            if v_disc < 0 then
                raise exception 'Line item discount cannot be negative';
            end if;
            if v_gst_pct < 0 or v_gst_pct > 28 then
                raise exception 'Line item GST percent must be between 0 and 28';
            end if;
            v_base := round(v_qty * v_price, 2);
            v_taxable := greatest(v_base - v_disc, 0);
            v_line_gst := round(v_taxable * v_gst_pct / 100.0, 2);
            v_subtotal := v_subtotal + v_base;
            v_discount := v_discount + v_disc;
            v_gst := v_gst + v_line_gst;
        end;
    end loop;

    v_total := greatest(v_subtotal - v_discount, 0) + v_gst;
    v_applied_paid := least(v_paid, v_total);
    v_balance_due := greatest(v_total - v_applied_paid, 0);

    if v_balance_due = 0 then
        v_status := 'paid';
    elsif v_applied_paid > 0 then
        v_status := 'partially_paid';
    else
        v_status := 'credit_outstanding';
    end if;

    insert into public.bills (
        bill_number, farmer_id, due_date, subtotal, total_discount, total_gst,
        total_amount, amount_paid, balance_due, status, notes, created_by
    ) values (
        v_bill_no, p_farmer_id,
        current_date + coalesce(v_farmer.credit_due_period_days, 30),
        v_subtotal, v_discount, v_gst,
        v_total, v_applied_paid, v_balance_due, v_status, p_notes, p_staff_id
    ) returning id into v_bill_id;

    for v_item in select * from jsonb_array_elements(p_items) loop
        declare
            v_qty numeric(10,3) := (v_item->>'quantity')::numeric;
            v_price numeric(12,2) := (v_item->>'unit_price')::numeric;
            v_disc numeric(12,2) := coalesce((v_item->>'discount_amount')::numeric, 0);
            v_gst_pct numeric(5,2) := coalesce((v_item->>'gst_percent')::numeric, 0);
            v_base numeric(12,2) := round(v_qty * v_price, 2);
            v_taxable numeric(12,2) := greatest(v_base - v_disc, 0);
            v_line_gst numeric(12,2) := round(v_taxable * v_gst_pct / 100.0, 2);
        begin
            insert into public.bill_items (
                bill_id, product_id, product_name, brand, pack_size,
                quantity, unit_price, discount_amount, gst_percent, gst_amount, line_total
            ) values (
                v_bill_id,
                nullif(v_item->>'product_id', '')::uuid,
                coalesce(v_item->>'product_name', ''),
                coalesce(v_item->>'brand', ''),
                coalesce(v_item->>'pack_size', ''),
                v_qty, v_price, v_disc, v_gst_pct, v_line_gst, v_taxable + v_line_gst
            );
        end;
    end loop;

    -- Debit entry increases farmer outstanding balance
    v_running := v_farmer.outstanding_balance + v_total;
    insert into public.account_ledger (
        farmer_id, entry_type, reference_number, bill_id, description,
        debit_amount, credit_amount, running_balance, created_by
    ) values (
        p_farmer_id, 'debit', v_bill_no, v_bill_id,
        'Bill Purchase - ' || v_bill_no, v_total, 0, v_running, p_staff_id
    );

    -- Optional upfront payment reduces balance immediately
    if v_applied_paid > 0 then
        v_receipt_no := 'SKAS-R' || lpad(nextval('public.receipt_number_seq')::text, 4, '0');
        v_running := greatest(v_running - v_applied_paid, 0);

        insert into public.payments (
            receipt_number, farmer_id, amount_paid, payment_mode, balance_after,
            status, confirmed_by, reference_note
        ) values (
            v_receipt_no, p_farmer_id, v_applied_paid, coalesce(nullif(trim(p_payment_mode), ''), 'cash'),
            v_running, 'confirmed', p_staff_id, 'Payment against ' || v_bill_no
        ) returning id into v_payment_id;

        insert into public.payment_allocations (payment_id, bill_id, allocated_amount)
        values (v_payment_id, v_bill_id, v_applied_paid);

        insert into public.account_ledger (
            farmer_id, entry_type, reference_number, bill_id, payment_id, description,
            debit_amount, credit_amount, running_balance, created_by
        ) values (
            p_farmer_id, 'credit', v_receipt_no, v_bill_id, v_payment_id,
            'Payment Received (' || coalesce(nullif(trim(p_payment_mode), ''), 'cash') || ') - ' || v_receipt_no,
            0, v_applied_paid, v_running, p_staff_id
        );
    end if;

    update public.farmers set
        total_purchase = total_purchase + v_total,
        total_paid = total_paid + v_applied_paid,
        outstanding_balance = v_running,
        credit_status = case
            when credit_status in ('on_hold', 'disabled') then credit_status
            when credit_limit > 0 and v_running > credit_limit then 'over_limit'::public.credit_status
            when credit_limit > 0 and v_running = credit_limit then 'limit_reached'::public.credit_status
            else 'approved'::public.credit_status
        end,
        updated_at = now()
    where id = p_farmer_id;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values ('staff', p_staff_id, 'CREATE_BILL', 'bill', v_bill_id,
            jsonb_build_object('bill_number', v_bill_no, 'total', v_total, 'paid', v_applied_paid));

    return jsonb_build_object('bill_id', v_bill_id, 'bill_number', v_bill_no, 'total_amount', v_total, 'amount_paid', v_applied_paid, 'balance_due', v_balance_due);
end;
$$;

-- 12. ROW LEVEL SECURITY (RLS)
alter table public.staff_users enable row level security;
alter table public.farmers enable row level security;
alter table public.otp_challenges enable row level security;
alter table public.products enable row level security;
alter table public.bills enable row level security;
alter table public.bill_items enable row level security;
alter table public.payments enable row level security;
alter table public.payment_allocations enable row level security;
alter table public.account_ledger enable row level security;
alter table public.field_visit_requests enable row level security;
alter table public.field_visit_reports enable row level security;
alter table public.notifications enable row level security;
alter table public.audit_logs enable row level security;

-- Lock down otp_challenges, staff_users, and audit_logs exclusively to service_role backend
drop policy if exists "deny_all_otp" on public.otp_challenges;
create policy "deny_all_otp" on public.otp_challenges for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_staff" on public.staff_users;
create policy "deny_all_staff" on public.staff_users for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_audit" on public.audit_logs;
create policy "deny_all_audit" on public.audit_logs for all to anon, authenticated using (false) with check (false);

-- Farmers can only read their own record when authenticated with matching JWT `farmer_id` claim
drop policy if exists "farmer_select_own" on public.farmers;
create policy "farmer_select_own" on public.farmers
for select to authenticated using (id::text = (auth.jwt() ->> 'farmer_id'));

drop policy if exists "bills_select_own" on public.bills;
create policy "bills_select_own" on public.bills
for select to authenticated using (farmer_id::text = (auth.jwt() ->> 'farmer_id'));

drop policy if exists "bill_items_select_own" on public.bill_items;
create policy "bill_items_select_own" on public.bill_items
for select to authenticated using (
    exists (
        select 1 from public.bills b
        where b.id = bill_items.bill_id
          and b.farmer_id::text = (auth.jwt() ->> 'farmer_id')
    )
);

drop policy if exists "payments_select_own" on public.payments;
create policy "payments_select_own" on public.payments
for select to authenticated using (farmer_id::text = (auth.jwt() ->> 'farmer_id'));

drop policy if exists "payment_allocations_select_own" on public.payment_allocations;
create policy "payment_allocations_select_own" on public.payment_allocations
for select to authenticated using (
    exists (
        select 1 from public.payments p
        where p.id = payment_allocations.payment_id
          and p.farmer_id::text = (auth.jwt() ->> 'farmer_id')
    )
);

drop policy if exists "ledger_select_own" on public.account_ledger;
create policy "ledger_select_own" on public.account_ledger
for select to authenticated using (farmer_id::text = (auth.jwt() ->> 'farmer_id'));

drop policy if exists "visits_select_own" on public.field_visit_requests;
create policy "visits_select_own" on public.field_visit_requests
for select to authenticated using (farmer_id::text = (auth.jwt() ->> 'farmer_id'));

drop policy if exists "field_visit_reports_select_own" on public.field_visit_reports;
create policy "field_visit_reports_select_own" on public.field_visit_reports
for select to authenticated using (
    exists (
        select 1 from public.field_visit_requests vr
        where vr.id = field_visit_reports.visit_request_id
          and vr.farmer_id::text = (auth.jwt() ->> 'farmer_id')
    )
);

drop policy if exists "products_read_active" on public.products;
create policy "products_read_active" on public.products
for select to anon, authenticated using (is_active = true);

drop policy if exists "notifications_select_own" on public.notifications;
create policy "notifications_select_own" on public.notifications
for select to authenticated using (farmer_id::text = (auth.jwt() ->> 'farmer_id'));

-- ============================================================================
-- PHASE 2: WHATSAPP BUSINESS INTEGRATION, CONSENT & PAYMENT REMINDERS
-- ============================================================================

alter table public.farmers
    add column if not exists whatsapp_consent boolean not null default true,
    add column if not exists whatsapp_opt_out_at timestamptz,
    add column if not exists payment_due_date date;

create table if not exists public.payment_reminder_settings (
    id integer primary key default 1 check (id = 1),
    enabled boolean not null default false,
    frequency_days integer not null default 7 check (frequency_days >= 1 and frequency_days <= 90),
    due_date date,
    min_outstanding_amount numeric(12,2) not null default 500 check (min_outstanding_amount >= 0),
    template_name text not null default 'skas_payment_reminder',
    message_template text not null default E'SRI KUMARAN AGRO SERVICE\nDear {Farmer Name},\nYour account currently has an outstanding balance of ₹{Outstanding Balance}.\nPlease contact our shop for payment or account clarification.\nThank you.',
    updated_by uuid references public.staff_users(id),
    updated_at timestamptz not null default now()
);

insert into public.payment_reminder_settings (id)
values (1)
on conflict (id) do nothing;

create table if not exists public.whatsapp_message_logs (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid not null references public.farmers(id),
    bill_id uuid references public.bills(id),
    message_type text not null check (message_type in ('bill', 'statement', 'reminder', 'custom')),
    template_name text not null default '',
    recipient_mobile text not null,
    message_body text not null,
    pdf_attached boolean not null default false,
    provider_message_id text,
    status text not null default 'queued' check (status in ('queued', 'sent', 'delivered', 'read', 'failed', 'skipped_opt_out')),
    error_message text,
    retry_count integer not null default 0,
    reminder_period_key text,
    sent_by uuid references public.staff_users(id),
    sent_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists idx_wa_logs_farmer_date on public.whatsapp_message_logs (farmer_id, sent_at desc);
create unique index if not exists idx_wa_unique_reminder_period
    on public.whatsapp_message_logs (farmer_id, reminder_period_key)
    where message_type = 'reminder' and reminder_period_key is not null and status <> 'failed';

alter table public.payment_reminder_settings enable row level security;
alter table public.whatsapp_message_logs enable row level security;

drop policy if exists "deny_all_reminder_settings" on public.payment_reminder_settings;
create policy "deny_all_reminder_settings" on public.payment_reminder_settings for all to anon, authenticated using (false) with check (false);
drop policy if exists "wa_logs_select_own" on public.whatsapp_message_logs;
create policy "wa_logs_select_own" on public.whatsapp_message_logs
for select to authenticated using (farmer_id::text = (auth.jwt() ->> 'farmer_id'));

-- ============================================================================
-- PHASE 3: CREDIT LIMITS, OVERDUE TRACKING, COLLECTIONS, BI & PROFIT REPORTS
-- ============================================================================

do $$ begin
    alter type public.staff_role add value if not exists 'collection_staff';
exception when duplicate_object then null;
end $$;

do $$ begin
    create type public.credit_status as enum (
        'approved',
        'limit_reached',
        'over_limit',
        'on_hold',
        'disabled'
    );
exception when duplicate_object then null;
end $$;

alter table public.staff_users
    add column if not exists monthly_collection_target numeric(12,2) not null default 0 check (monthly_collection_target >= 0);

alter table public.farmers
    add column if not exists credit_start_date date,
    add column if not exists credit_due_period_days integer not null default 30 check (credit_due_period_days >= 0),
    add column if not exists credit_status public.credit_status not null default 'approved',
    add column if not exists credit_admin_notes text not null default '',
    add column if not exists assigned_collector_id uuid references public.staff_users(id);

alter table public.products
    add column if not exists purchase_cost numeric(12,2) check (purchase_cost is null or purchase_cost >= 0),
    add column if not exists gst_treatment text not null default 'exclusive';

alter table public.bills
    add column if not exists due_date date,
    add column if not exists credit_override_approved_by uuid references public.staff_users(id),
    add column if not exists credit_override_reason text;

alter table public.payments
    add column if not exists idempotency_key text unique;

create table if not exists public.credit_override_requests (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid not null references public.farmers(id),
    requested_by uuid not null references public.staff_users(id),
    requested_bill_amount numeric(12,2) not null check (requested_bill_amount > 0),
    amount_paid numeric(12,2) not null default 0 check (amount_paid >= 0),
    projected_outstanding numeric(12,2) not null,
    credit_limit_snapshot numeric(12,2) not null,
    reason text not null default '',
    status text not null default 'pending' check (status in ('pending', 'approved', 'rejected')),
    reviewed_by uuid references public.staff_users(id),
    reviewed_at timestamptz,
    created_at timestamptz not null default now()
);

alter table public.credit_override_requests enable row level security;
drop policy if exists "deny_all_credit_overrides" on public.credit_override_requests;
create policy "deny_all_credit_overrides" on public.credit_override_requests for all to anon, authenticated using (false) with check (false);

-- Atomic Payment Recording RPC (prevents duplicate entries via idempotency_key)
create or replace function public.record_payment_atomic(
    p_farmer_id uuid,
    p_staff_id uuid,
    p_bill_ids uuid[],
    p_amount_paid numeric,
    p_payment_mode text,
    p_reference_note text,
    p_idempotency_key text
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_farmer public.farmers%rowtype;
    v_existing public.payments%rowtype;
    v_receipt_no text;
    v_payment_id uuid;
    v_pay_amount numeric(12,2) := coalesce(p_amount_paid, 0);
    v_running numeric(12,2);
    v_remaining numeric(12,2) := coalesce(p_amount_paid, 0);
    v_bill public.bills%rowtype;
    v_alloc numeric(12,2);
begin
    if v_pay_amount <= 0 then
        raise exception 'Payment amount must be greater than zero';
    end if;

    if p_idempotency_key is not null and trim(p_idempotency_key) <> '' then
        select * into v_existing from public.payments where idempotency_key = trim(p_idempotency_key);
        if found then
            return to_jsonb(v_existing);
        end if;
    end if;

    select * into v_farmer from public.farmers where id = p_farmer_id for update;
    if not found then
        raise exception 'Farmer not found';
    end if;

    v_receipt_no := 'SKAS-R' || lpad(nextval('public.receipt_number_seq')::text, 4, '0');
    v_running := greatest(v_farmer.outstanding_balance - v_pay_amount, 0);

    insert into public.payments (
        receipt_number, farmer_id, amount_paid, payment_mode, reference_note,
        balance_after, status, confirmed_by, idempotency_key
    ) values (
        v_receipt_no, p_farmer_id, v_pay_amount, coalesce(nullif(trim(p_payment_mode), ''), 'cash'),
        coalesce(p_reference_note, ''), v_running, 'confirmed', p_staff_id, nullif(trim(coalesce(p_idempotency_key, '')), '')
    ) returning id into v_payment_id;

    -- Allocate payment across selected non-cancelled bills (or oldest unpaid bills)
    for v_bill in
        select * from public.bills
        where farmer_id = p_farmer_id
          and balance_due > 0
          and not coalesce(is_cancelled, false)
          and (p_bill_ids is null or array_length(p_bill_ids, 1) is null or id = any(p_bill_ids))
        order by bill_date asc, created_at asc
        for update
    loop
        exit when v_remaining <= 0;
        v_alloc := least(v_remaining, v_bill.balance_due);
        insert into public.payment_allocations (payment_id, bill_id, allocated_amount)
        values (v_payment_id, v_bill.id, v_alloc);

        update public.bills set
            amount_paid = amount_paid + v_alloc,
            balance_due = greatest(balance_due - v_alloc, 0),
            status = case when (balance_due - v_alloc) <= 0 then 'paid'::public.bill_status else 'partially_paid'::public.bill_status end
        where id = v_bill.id;

        v_remaining := v_remaining - v_alloc;
    end loop;

    -- Immutable credit ledger entry reduces farmer receivable balance
    insert into public.account_ledger (
        farmer_id, entry_type, reference_number, payment_id, description,
        debit_amount, credit_amount, running_balance, created_by
    ) values (
        p_farmer_id, 'credit', v_receipt_no, v_payment_id,
        'Payment Collection (' || coalesce(nullif(trim(p_payment_mode), ''), 'cash') || ') - ' || v_receipt_no,
        0, v_pay_amount, v_running, p_staff_id
    );

    update public.farmers set
        total_paid = total_paid + v_pay_amount,
        outstanding_balance = v_running,
        credit_status = case
            when credit_status in ('on_hold', 'disabled') then credit_status
            when credit_limit > 0 and v_running > credit_limit then 'over_limit'::public.credit_status
            when credit_limit > 0 and v_running = credit_limit then 'limit_reached'::public.credit_status
            else 'approved'::public.credit_status
        end,
        updated_at = now()
    where id = p_farmer_id;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values ('staff', p_staff_id, 'RECORD_PAYMENT', 'payment', v_payment_id,
            jsonb_build_object('receipt_number', v_receipt_no, 'amount_paid', v_pay_amount, 'mode', p_payment_mode));

    select * into v_existing from public.payments where id = v_payment_id;
    return to_jsonb(v_existing);
end;
$$;

-- ============================================================================
-- PHASE 4: COMPLETE INVENTORY, BATCHES, EXPIRY, PURCHASES & SUPPLIER ACCOUNTS
-- ============================================================================

do $$ begin
    alter type public.staff_role add value if not exists 'stock_manager';
exception when duplicate_object then null;
end $$;

do $$ begin
    create type public.purchase_status as enum ('draft', 'confirmed', 'cancelled');
exception when duplicate_object then null;
end $$;

do $$ begin
    create type public.purchase_payment_status as enum ('paid', 'partially_paid', 'credit');
exception when duplicate_object then null;
end $$;

do $$ begin
    create type public.stock_movement_type as enum (
        'opening',
        'purchase_in',
        'sale_out',
        'sale_reversal',
        'adjustment_in',
        'adjustment_out',
        'transfer_out',
        'transfer_in',
        'expired_quarantine'
    );
exception when duplicate_object then null;
end $$;

create sequence if not exists public.purchase_entry_seq start 1001;
create sequence if not exists public.supplier_receipt_seq start 1;

-- Singleton shop inventory settings (negative stock disabled by default)
create table if not exists public.shop_inventory_settings (
    id integer primary key default 1 check (id = 1),
    allow_negative_stock boolean not null default false,
    updated_by uuid references public.staff_users(id),
    updated_at timestamptz not null default now()
);
insert into public.shop_inventory_settings (id, allow_negative_stock)
values (1, false)
on conflict (id) do nothing;

-- Suppliers
create table if not exists public.suppliers (
    id uuid primary key default gen_random_uuid(),
    supplier_name text not null,
    company_name text not null default '',
    mobile_number text not null unique check (mobile_number ~ '^[6-9][0-9]{9}$'),
    email text not null default '',
    address text not null default '',
    gstin text not null default '',
    contact_person text not null default '',
    opening_balance numeric(12,2) not null default 0,
    total_purchases numeric(12,2) not null default 0,
    total_payments numeric(12,2) not null default 0,
    outstanding_payable numeric(12,2) not null default 0,
    is_active boolean not null default true,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- Extend existing public.products (NO duplicate product table)
alter table public.products
    add column if not exists category text not null default 'General',
    add column if not exists sku text unique,
    add column if not exists barcode text unique,
    add column if not exists opening_stock numeric(12,3) not null default 0,
    add column if not exists current_stock numeric(12,3) not null default 0,
    add column if not exists min_stock_alert_level numeric(12,3) not null default 0 check (min_stock_alert_level >= 0),
    add column if not exists preferred_supplier_id uuid references public.suppliers(id),
    add column if not exists storage_location text not null default 'Main Store';

create index if not exists idx_products_category on public.products (category);
create index if not exists idx_products_supplier on public.products (preferred_supplier_id);

-- Batch-wise stock tracking (FEFO ready)
create table if not exists public.product_batches (
    id uuid primary key default gen_random_uuid(),
    product_id uuid not null references public.products(id) on delete restrict,
    batch_number text not null,
    manufacturing_date date,
    expiry_date date,
    purchase_price numeric(12,2) not null default 0 check (purchase_price >= 0),
    selling_price numeric(12,2) check (selling_price is null or selling_price >= 0),
    initial_quantity numeric(12,3) not null default 0 check (initial_quantity >= 0),
    free_quantity numeric(12,3) not null default 0 check (free_quantity >= 0),
    available_quantity numeric(12,3) not null default 0,
    supplier_id uuid references public.suppliers(id),
    storage_location text not null default 'Main Store',
    is_recalled boolean not null default false,
    recall_reason text not null default '',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (product_id, batch_number)
);
create index if not exists idx_batches_product_expiry on public.product_batches (product_id, expiry_date asc nulls last);
create index if not exists idx_batches_expiry on public.product_batches (expiry_date asc);

-- Extend bill_items to track exact batch sold
alter table public.bill_items
    add column if not exists batch_id uuid references public.product_batches(id),
    add column if not exists batch_number text;

-- Extend bills to track cancellation audit
alter table public.bills
    add column if not exists is_cancelled boolean not null default false,
    add column if not exists cancelled_at timestamptz,
    add column if not exists cancelled_by uuid references public.staff_users(id),
    add column if not exists cancel_reason text;

-- Supplier Purchase Entries & Items
create table if not exists public.purchase_entries (
    id uuid primary key default gen_random_uuid(),
    purchase_code text not null unique,
    supplier_id uuid not null references public.suppliers(id),
    supplier_invoice_number text not null,
    purchase_date date not null default current_date,
    status public.purchase_status not null default 'draft',
    payment_status public.purchase_payment_status not null default 'credit',
    subtotal numeric(12,2) not null default 0 check (subtotal >= 0),
    total_discount numeric(12,2) not null default 0 check (total_discount >= 0),
    total_gst numeric(12,2) not null default 0 check (total_gst >= 0),
    total_amount numeric(12,2) not null default 0 check (total_amount >= 0),
    amount_paid numeric(12,2) not null default 0 check (amount_paid >= 0),
    notes text not null default '',
    idempotency_key text unique,
    created_by uuid references public.staff_users(id),
    confirmed_by uuid references public.staff_users(id),
    confirmed_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (supplier_id, supplier_invoice_number)
);
create index if not exists idx_purchases_supplier_date on public.purchase_entries (supplier_id, purchase_date desc);

create table if not exists public.purchase_entry_items (
    id uuid primary key default gen_random_uuid(),
    purchase_entry_id uuid not null references public.purchase_entries(id) on delete cascade,
    product_id uuid not null references public.products(id),
    product_name text not null,
    batch_number text not null,
    pack_size text not null default '',
    quantity numeric(12,3) not null check (quantity > 0),
    free_quantity numeric(12,3) not null default 0 check (free_quantity >= 0),
    purchase_price numeric(12,2) not null check (purchase_price >= 0),
    discount_amount numeric(12,2) not null default 0 check (discount_amount >= 0),
    gst_percent numeric(5,2) not null default 0 check (gst_percent >= 0 and gst_percent <= 28),
    gst_amount numeric(12,2) not null default 0 check (gst_amount >= 0),
    line_total numeric(12,2) not null check (line_total >= 0),
    manufacturing_date date,
    expiry_date date,
    storage_location text not null default 'Main Store'
);

-- Supplier Payments & Immutable Supplier Ledger
create table if not exists public.supplier_payments (
    id uuid primary key default gen_random_uuid(),
    receipt_number text not null unique,
    supplier_id uuid not null references public.suppliers(id),
    purchase_entry_id uuid references public.purchase_entries(id),
    payment_date timestamptz not null default now(),
    amount_paid numeric(12,2) not null check (amount_paid > 0),
    payment_mode text not null default 'bank_transfer',
    reference_note text not null default '',
    balance_after numeric(12,2) not null,
    idempotency_key text unique,
    recorded_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);

create table if not exists public.supplier_ledger (
    id uuid primary key default gen_random_uuid(),
    supplier_id uuid not null references public.suppliers(id),
    txn_date timestamptz not null default now(),
    entry_type public.ledger_entry_type not null,
    reference_number text not null,
    purchase_entry_id uuid references public.purchase_entries(id),
    supplier_payment_id uuid references public.supplier_payments(id),
    description text not null,
    debit_amount numeric(12,2) not null default 0 check (debit_amount >= 0),
    credit_amount numeric(12,2) not null default 0 check (credit_amount >= 0),
    running_balance numeric(12,2) not null,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);
create index if not exists idx_supplier_ledger_date on public.supplier_ledger (supplier_id, txn_date asc, created_at asc);

drop trigger if exists trg_immutable_supplier_ledger on public.supplier_ledger;
create trigger trg_immutable_supplier_ledger
before update or delete on public.supplier_ledger
for each row execute function public.prevent_ledger_mutation();

-- Immutable Stock Movement History
create table if not exists public.stock_movements (
    id uuid primary key default gen_random_uuid(),
    product_id uuid not null references public.products(id),
    batch_id uuid references public.product_batches(id),
    batch_number text not null default '',
    movement_type public.stock_movement_type not null,
    reference_type text not null default '', -- bill, purchase, adjustment, transfer, opening, recall
    reference_number text not null default '',
    bill_id uuid references public.bills(id),
    purchase_entry_id uuid references public.purchase_entries(id),
    quantity_delta numeric(12,3) not null,
    unit_cost numeric(12,2),
    balance_after numeric(12,3) not null,
    from_location text,
    to_location text,
    reason text not null default '',
    authorized_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);
create index if not exists idx_stock_movements_prod_date on public.stock_movements (product_id, created_at desc);
create index if not exists idx_stock_movements_batch on public.stock_movements (batch_id, created_at desc);
create index if not exists idx_stock_movements_bill on public.stock_movements (bill_id);

create or replace function public.prevent_stock_movement_mutation()
returns trigger language plpgsql set search_path = public as $$
begin
    raise exception 'stock_movements is immutable; record a reversal or adjustment movement instead';
end;
$$;

drop trigger if exists trg_immutable_stock_movements on public.stock_movements;
create trigger trg_immutable_stock_movements
before update or delete on public.stock_movements
for each row execute function public.prevent_stock_movement_mutation();

-- Dedicated Stock Audit Logs
create table if not exists public.stock_audit_logs (
    id uuid primary key default gen_random_uuid(),
    product_id uuid references public.products(id),
    batch_id uuid references public.product_batches(id),
    action text not null,
    quantity_delta numeric(12,3),
    reason text not null,
    actor_id uuid references public.staff_users(id),
    actor_role text not null,
    details jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now()
);

-- Atomic RPC: Confirm Supplier Purchase Entry (draft -> confirmed)
create or replace function public.confirm_purchase_entry_atomic(
    p_purchase_id uuid,
    p_staff_id uuid
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_purchase public.purchase_entries%rowtype;
    v_supplier public.suppliers%rowtype;
    v_item public.purchase_entry_items%rowtype;
    v_batch_id uuid;
    v_total_qty numeric(12,3);
    v_new_prod_stock numeric(12,3);
    v_running numeric(12,2);
    v_receipt_no text;
    v_pay_id uuid;
begin
    select * into v_purchase from public.purchase_entries where id = p_purchase_id for update;
    if not found then
        raise exception 'Purchase entry not found';
    end if;
    if v_purchase.status <> 'draft' then
        raise exception 'Only draft purchase entries can be confirmed';
    end if;

    select * into v_supplier from public.suppliers where id = v_purchase.supplier_id for update;
    if not found then
        raise exception 'Supplier not found';
    end if;

    for v_item in select * from public.purchase_entry_items where purchase_entry_id = p_purchase_id loop
        v_total_qty := v_item.quantity + v_item.free_quantity;

        insert into public.product_batches (
            product_id, batch_number, manufacturing_date, expiry_date,
            purchase_price, initial_quantity, free_quantity, available_quantity,
            supplier_id, storage_location
        ) values (
            v_item.product_id, v_item.batch_number, v_item.manufacturing_date, v_item.expiry_date,
            v_item.purchase_price, v_item.quantity, v_item.free_quantity, v_total_qty,
            v_purchase.supplier_id, v_item.storage_location
        )
        on conflict (product_id, batch_number) do update set
            purchase_price = excluded.purchase_price,
            initial_quantity = public.product_batches.initial_quantity + excluded.initial_quantity,
            free_quantity = public.product_batches.free_quantity + excluded.free_quantity,
            available_quantity = public.product_batches.available_quantity + excluded.available_quantity,
            expiry_date = coalesce(excluded.expiry_date, public.product_batches.expiry_date),
            manufacturing_date = coalesce(excluded.manufacturing_date, public.product_batches.manufacturing_date),
            supplier_id = excluded.supplier_id,
            updated_at = now()
        returning id into v_batch_id;

        update public.products set
            current_stock = current_stock + v_total_qty,
            purchase_cost = v_item.purchase_price,
            preferred_supplier_id = coalesce(preferred_supplier_id, v_purchase.supplier_id),
            updated_at = now()
        where id = v_item.product_id
        returning current_stock into v_new_prod_stock;

        insert into public.stock_movements (
            product_id, batch_id, batch_number, movement_type, reference_type,
            reference_number, purchase_entry_id, quantity_delta, unit_cost,
            balance_after, to_location, reason, authorized_by
        ) values (
            v_item.product_id, v_batch_id, v_item.batch_number, 'purchase_in', 'purchase',
            v_purchase.purchase_code, p_purchase_id, v_total_qty, v_item.purchase_price,
            v_new_prod_stock, v_item.storage_location,
            'Confirmed Purchase Invoice ' || v_purchase.supplier_invoice_number, p_staff_id
        );
    end loop;

    -- Supplier ledger: credit purchase increases payable balance (debit/credit tracked clearly)
    v_running := v_supplier.outstanding_payable + v_purchase.total_amount;
    insert into public.supplier_ledger (
        supplier_id, entry_type, reference_number, purchase_entry_id,
        description, debit_amount, credit_amount, running_balance, created_by
    ) values (
        v_supplier.id, 'debit', v_purchase.supplier_invoice_number, p_purchase_id,
        'Purchase Entry ' || v_purchase.purchase_code, v_purchase.total_amount, 0, v_running, p_staff_id
    );

    if v_purchase.amount_paid > 0 then
        v_receipt_no := 'SKAS-SP' || lpad(nextval('public.supplier_receipt_seq')::text, 4, '0');
        v_running := greatest(v_running - v_purchase.amount_paid, 0);

        insert into public.supplier_payments (
            receipt_number, supplier_id, purchase_entry_id, amount_paid,
            payment_mode, reference_note, balance_after, recorded_by
        ) values (
            v_receipt_no, v_supplier.id, p_purchase_id, least(v_purchase.amount_paid, v_purchase.total_amount),
            'bank_transfer', 'Payment on Invoice ' || v_purchase.supplier_invoice_number, v_running, p_staff_id
        ) returning id into v_pay_id;

        insert into public.supplier_ledger (
            supplier_id, entry_type, reference_number, purchase_entry_id, supplier_payment_id,
            description, debit_amount, credit_amount, running_balance, created_by
        ) values (
            v_supplier.id, 'credit', v_receipt_no, p_purchase_id, v_pay_id,
            'Supplier Payment - ' || v_receipt_no, 0, least(v_purchase.amount_paid, v_purchase.total_amount), v_running, p_staff_id
        );
    end if;

    update public.suppliers set
        total_purchases = total_purchases + v_purchase.total_amount,
        total_payments = total_payments + least(v_purchase.amount_paid, v_purchase.total_amount),
        outstanding_payable = v_running,
        updated_at = now()
    where id = v_supplier.id;

    update public.purchase_entries set
        status = 'confirmed',
        confirmed_by = p_staff_id,
        confirmed_at = now(),
        updated_at = now()
    where id = p_purchase_id;

    insert into public.stock_audit_logs (action, reason, actor_id, actor_role, details)
    values ('CONFIRM_PURCHASE', 'Purchase ' || v_purchase.purchase_code || ' confirmed', p_staff_id, 'staff',
            jsonb_build_object('purchase_id', p_purchase_id, 'invoice', v_purchase.supplier_invoice_number, 'total', v_purchase.total_amount));

    select * into v_purchase from public.purchase_entries where id = p_purchase_id;
    return to_jsonb(v_purchase);
end;
$$;

-- Atomic RPC: Record Supplier Payment (idempotent)
create or replace function public.record_supplier_payment_atomic(
    p_supplier_id uuid,
    p_purchase_entry_id uuid,
    p_amount_paid numeric,
    p_payment_mode text,
    p_reference_note text,
    p_idempotency_key text,
    p_staff_id uuid
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing public.supplier_payments%rowtype;
    v_supplier public.suppliers%rowtype;
    v_receipt_no text;
    v_pay_id uuid;
    v_running numeric(12,2);
begin
    if coalesce(p_amount_paid, 0) <= 0 then
        raise exception 'Payment amount must be greater than zero';
    end if;

    if p_idempotency_key is not null and trim(p_idempotency_key) <> '' then
        select * into v_existing from public.supplier_payments where idempotency_key = trim(p_idempotency_key);
        if found then
            return to_jsonb(v_existing);
        end if;
    end if;

    select * into v_supplier from public.suppliers where id = p_supplier_id for update;
    if not found then
        raise exception 'Supplier not found';
    end if;

    v_receipt_no := 'SKAS-SP' || lpad(nextval('public.supplier_receipt_seq')::text, 4, '0');
    v_running := greatest(v_supplier.outstanding_payable - p_amount_paid, 0);

    insert into public.supplier_payments (
        receipt_number, supplier_id, purchase_entry_id, amount_paid, payment_mode,
        reference_note, balance_after, idempotency_key, recorded_by
    ) values (
        v_receipt_no, p_supplier_id, p_purchase_entry_id, p_amount_paid, coalesce(p_payment_mode, 'bank_transfer'),
        coalesce(p_reference_note, ''), v_running, nullif(p_idempotency_key, ''), p_staff_id
    ) returning id into v_pay_id;

    insert into public.supplier_ledger (
        supplier_id, entry_type, reference_number, purchase_entry_id, supplier_payment_id,
        description, debit_amount, credit_amount, running_balance, created_by
    ) values (
        p_supplier_id, 'credit', v_receipt_no, p_purchase_entry_id, v_pay_id,
        'Supplier Payment (' || coalesce(p_payment_mode, 'bank_transfer') || ') - ' || v_receipt_no,
        0, p_amount_paid, v_running, p_staff_id
    );

    update public.suppliers set
        total_payments = total_payments + p_amount_paid,
        outstanding_payable = v_running,
        updated_at = now()
    where id = p_supplier_id;

    select * into v_existing from public.supplier_payments where id = v_pay_id;
    return to_jsonb(v_existing);
end;
$$;

-- Atomic RPC: Stock Adjustment (reason + authorized user strictly required)
create or replace function public.adjust_stock_atomic(
    p_product_id uuid,
    p_batch_id uuid,
    p_quantity_delta numeric,
    p_reason text,
    p_staff_id uuid,
    p_actor_role text,
    p_allow_negative boolean default false
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_product public.products%rowtype;
    v_batch public.product_batches%rowtype;
    v_new_prod numeric(12,3);
    v_new_batch numeric(12,3);
    v_type public.stock_movement_type;
begin
    if p_reason is null or length(trim(p_reason)) < 3 then
        raise exception 'A clear reason is mandatory for every stock adjustment';
    end if;
    if coalesce(p_quantity_delta, 0) = 0 then
        raise exception 'Quantity adjustment cannot be zero';
    end if;

    select * into v_product from public.products where id = p_product_id for update;
    if not found then
        raise exception 'Product not found';
    end if;

    v_new_prod := v_product.current_stock + p_quantity_delta;
    if v_new_prod < 0 and not p_allow_negative then
        raise exception 'Insufficient stock. Negative stock is not permitted.';
    end if;

    if p_batch_id is not null then
        select * into v_batch from public.product_batches where id = p_batch_id and product_id = p_product_id for update;
        if not found then
            raise exception 'Batch not found for product';
        end if;
        v_new_batch := v_batch.available_quantity + p_quantity_delta;
        if v_new_batch < 0 and not p_allow_negative then
            raise exception 'Insufficient batch quantity for adjustment';
        end if;
        update public.product_batches set available_quantity = v_new_batch, updated_at = now() where id = p_batch_id;
    end if;

    update public.products set current_stock = v_new_prod, updated_at = now() where id = p_product_id;
    v_type := case when p_quantity_delta > 0 then 'adjustment_in'::public.stock_movement_type else 'adjustment_out'::public.stock_movement_type end;

    insert into public.stock_movements (
        product_id, batch_id, batch_number, movement_type, reference_type,
        reference_number, quantity_delta, balance_after, reason, authorized_by
    ) values (
        p_product_id, p_batch_id, coalesce(v_batch.batch_number, ''), v_type, 'adjustment',
        'ADJ-' || to_char(now(), 'YYYYMMDDHH24MISS'), p_quantity_delta, v_new_prod, trim(p_reason), p_staff_id
    );

    insert into public.stock_audit_logs (
        product_id, batch_id, action, quantity_delta, reason, actor_id, actor_role, details
    ) values (
        p_product_id, p_batch_id, 'STOCK_ADJUSTMENT', p_quantity_delta, trim(p_reason), p_staff_id, p_actor_role,
        jsonb_build_object('previous_stock', v_product.current_stock, 'new_stock', v_new_prod)
    );

    return jsonb_build_object('product_id', p_product_id, 'current_stock', v_new_prod, 'batch_id', p_batch_id);
end;
$$;

-- Atomic RPC: Stock Transfer between storage locations
create or replace function public.transfer_stock_atomic(
    p_product_id uuid,
    p_batch_id uuid,
    p_quantity numeric,
    p_from_location text,
    p_to_location text,
    p_reason text,
    p_staff_id uuid,
    p_actor_role text
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_product public.products%rowtype;
    v_batch public.product_batches%rowtype;
begin
    if coalesce(p_quantity, 0) <= 0 then
        raise exception 'Transfer quantity must be positive';
    end if;
    if trim(coalesce(p_to_location, '')) = '' then
        raise exception 'Destination storage location is required';
    end if;

    select * into v_product from public.products where id = p_product_id for update;
    if not found then
        raise exception 'Product not found';
    end if;

    if p_batch_id is not null then
        select * into v_batch from public.product_batches where id = p_batch_id and product_id = p_product_id for update;
        if not found then
            raise exception 'Batch not found';
        end if;
        update public.product_batches set storage_location = trim(p_to_location), updated_at = now() where id = p_batch_id;
    else
        update public.products set storage_location = trim(p_to_location), updated_at = now() where id = p_product_id;
    end if;

    insert into public.stock_movements (
        product_id, batch_id, batch_number, movement_type, reference_type,
        reference_number, quantity_delta, balance_after, from_location, to_location, reason, authorized_by
    ) values (
        p_product_id, p_batch_id, coalesce(v_batch.batch_number, ''), 'transfer_out', 'transfer',
        'TRF-' || to_char(now(), 'YYYYMMDDHH24MISS'), -p_quantity, v_product.current_stock - p_quantity,
        coalesce(p_from_location, v_product.storage_location), trim(p_to_location), coalesce(p_reason, 'Location transfer'), p_staff_id
    );

    insert into public.stock_movements (
        product_id, batch_id, batch_number, movement_type, reference_type,
        reference_number, quantity_delta, balance_after, from_location, to_location, reason, authorized_by
    ) values (
        p_product_id, p_batch_id, coalesce(v_batch.batch_number, ''), 'transfer_in', 'transfer',
        'TRF-' || to_char(now(), 'YYYYMMDDHH24MISS'), p_quantity, v_product.current_stock,
        coalesce(p_from_location, v_product.storage_location), trim(p_to_location), coalesce(p_reason, 'Location transfer'), p_staff_id
    );

    insert into public.stock_audit_logs (
        product_id, batch_id, action, quantity_delta, reason, actor_id, actor_role, details
    ) values (
        p_product_id, p_batch_id, 'STOCK_TRANSFER', p_quantity, coalesce(p_reason, 'Location transfer'), p_staff_id, p_actor_role,
        jsonb_build_object('from', coalesce(p_from_location, v_product.storage_location), 'to', trim(p_to_location))
    );

    return jsonb_build_object('success', true, 'product_id', p_product_id, 'to_location', trim(p_to_location));
end;
$$;

-- Atomic RPC: Create Bill AND Deduct FEFO Stock in a Single Transaction
create or replace function public.create_bill_with_stock_atomic(
    p_farmer_id uuid,
    p_staff_id uuid,
    p_items jsonb,
    p_amount_paid numeric,
    p_payment_mode text,
    p_notes text,
    p_allow_negative boolean default false
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_bill_result jsonb;
    v_bill_id uuid;
    v_bill_no text;
    v_bi public.bill_items%rowtype;
    v_product public.products%rowtype;
    v_batch public.product_batches%rowtype;
    v_remaining numeric(12,3);
    v_take numeric(12,3);
    v_new_prod_stock numeric(12,3);
    v_global_neg boolean;
begin
    select allow_negative_stock into v_global_neg from public.shop_inventory_settings where id = 1;
    v_global_neg := coalesce(p_allow_negative, false) or coalesce(v_global_neg, false);

    -- Create bill, items, payment & immutable farmer ledger entry
    v_bill_result := public.create_bill_atomic(p_farmer_id, p_staff_id, p_items, p_amount_paid, p_payment_mode, p_notes);
    v_bill_id := (v_bill_result->>'bill_id')::uuid;
    v_bill_no := v_bill_result->>'bill_number';

    -- Deduct stock for every billed item referencing a catalog product
    for v_bi in select * from public.bill_items where bill_id = v_bill_id and product_id is not null loop
        select * into v_product from public.products where id = v_bi.product_id for update;
        if not found then
            continue;
        end if;

        if (v_product.current_stock - v_bi.quantity) < 0 and not v_global_neg then
            raise exception 'Insufficient stock for %. Available: %, Requested: %', v_product.name, v_product.current_stock, v_bi.quantity;
        end if;

        -- Explicit batch selection requested by billing staff
        v_remaining := v_bi.quantity;
        if exists (
            select 1 from jsonb_array_elements(p_items) elem
            where nullif(elem->>'product_id', '')::uuid = v_bi.product_id
              and nullif(elem->>'batch_id', '') is not null
        ) then
            declare
                v_req_batch_id uuid;
            begin
                select nullif(elem->>'batch_id', '')::uuid into v_req_batch_id
                from jsonb_array_elements(p_items) elem
                where nullif(elem->>'product_id', '')::uuid = v_bi.product_id
                  and nullif(elem->>'batch_id', '') is not null
                limit 1;

                select * into v_batch from public.product_batches where id = v_req_batch_id for update;
                if not found then
                    raise exception 'Selected batch not found for %', v_product.name;
                end if;
                if v_batch.is_recalled then
                    raise exception 'Cannot sell recalled batch % of %', v_batch.batch_number, v_product.name;
                end if;
                if v_batch.expiry_date is not null and v_batch.expiry_date < current_date then
                    raise exception 'Cannot sell expired batch % of % (Expired %)', v_batch.batch_number, v_product.name, v_batch.expiry_date;
                end if;
                if v_batch.available_quantity < v_remaining and not v_global_neg then
                    raise exception 'Insufficient quantity in batch % for %', v_batch.batch_number, v_product.name;
                end if;

                update public.product_batches set available_quantity = available_quantity - v_remaining, updated_at = now() where id = v_batch.id;
                update public.bill_items set batch_id = v_batch.id, batch_number = v_batch.batch_number where id = v_bi.id;
                v_remaining := 0;
            end;
        else
            -- FEFO (First Expiry, First Out) automatic batch deduction, skipping expired & recalled batches
            for v_batch in
                select * from public.product_batches
                where product_id = v_bi.product_id
                  and available_quantity > 0
                  and not is_recalled
                  and (expiry_date is null or expiry_date >= current_date)
                order by expiry_date asc nulls last, created_at asc
                for update
            loop
                exit when v_remaining <= 0;
                v_take := least(v_remaining, v_batch.available_quantity);
                update public.product_batches set available_quantity = available_quantity - v_take, updated_at = now() where id = v_batch.id;
                if v_bi.batch_id is null then
                    update public.bill_items set batch_id = v_batch.id, batch_number = v_batch.batch_number where id = v_bi.id;
                    v_bi.batch_id := v_batch.id;
                    v_bi.batch_number := v_batch.batch_number;
                end if;
                v_remaining := v_remaining - v_take;
            end loop;

            if v_remaining > 0 and not v_global_neg and exists (select 1 from public.product_batches where product_id = v_bi.product_id) then
                raise exception 'Insufficient non-expired, non-recalled batch stock for %', v_product.name;
            end if;
        end if;

        update public.products set current_stock = current_stock - v_bi.quantity, updated_at = now()
        where id = v_bi.product_id
        returning current_stock into v_new_prod_stock;

        insert into public.stock_movements (
            product_id, batch_id, batch_number, movement_type, reference_type,
            reference_number, bill_id, quantity_delta, unit_cost, balance_after,
            from_location, reason, authorized_by
        ) values (
            v_bi.product_id, v_bi.batch_id, coalesce(v_bi.batch_number, ''), 'sale_out', 'bill',
            v_bill_no, v_bill_id, -v_bi.quantity, v_product.purchase_cost, v_new_prod_stock,
            v_product.storage_location, 'Sold on Farmer Bill ' || v_bill_no, p_staff_id
        );
    end loop;

    return v_bill_result;
end;
$$;

-- Atomic RPC: Audited Bill Cancellation & Stock Reversal (never deletes history)
create or replace function public.cancel_bill_reverse_stock_atomic(
    p_bill_id uuid,
    p_staff_id uuid,
    p_reason text
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_bill public.bills%rowtype;
    v_bi public.bill_items%rowtype;
    v_farmer public.farmers%rowtype;
    v_new_stock numeric(12,3);
    v_running numeric(12,2);
begin
    select * into v_bill from public.bills where id = p_bill_id for update;
    if not found then
        raise exception 'Bill not found';
    end if;
    if v_bill.is_cancelled then
        raise exception 'Bill is already cancelled';
    end if;

    for v_bi in select * from public.bill_items where bill_id = p_bill_id and product_id is not null loop
        if v_bi.batch_id is not null then
            update public.product_batches set available_quantity = available_quantity + v_bi.quantity, updated_at = now() where id = v_bi.batch_id;
        end if;
        update public.products set current_stock = current_stock + v_bi.quantity, updated_at = now()
        where id = v_bi.product_id
        returning current_stock into v_new_stock;

        insert into public.stock_movements (
            product_id, batch_id, batch_number, movement_type, reference_type,
            reference_number, bill_id, quantity_delta, balance_after, reason, authorized_by
        ) values (
            v_bi.product_id, v_bi.batch_id, coalesce(v_bi.batch_number, ''), 'sale_reversal', 'bill_cancel',
            v_bill.bill_number, p_bill_id, v_bi.quantity, v_new_stock,
            coalesce(p_reason, 'Bill cancelled'), p_staff_id
        );
    end loop;

    -- Immutable reversal on farmer ledger for unpaid bill portion
    select * into v_farmer from public.farmers where id = v_bill.farmer_id for update;
    v_running := greatest(v_farmer.outstanding_balance - v_bill.balance_due, 0);
    insert into public.account_ledger (
        farmer_id, entry_type, reference_number, bill_id, description,
        debit_amount, credit_amount, running_balance, created_by
    ) values (
        v_bill.farmer_id, 'reversal', 'REV-' || v_bill.bill_number, p_bill_id,
        'Bill Cancellation Reversal - ' || v_bill.bill_number || ' (' || coalesce(p_reason, '') || ')',
        0, v_bill.balance_due, v_running, p_staff_id
    );

    update public.farmers set
        total_purchase = greatest(total_purchase - v_bill.total_amount, 0),
        outstanding_balance = v_running,
        updated_at = now()
    where id = v_bill.farmer_id;

    update public.bills set
        is_cancelled = true,
        cancelled_at = now(),
        cancelled_by = p_staff_id,
        cancel_reason = coalesce(p_reason, ''),
        balance_due = 0
    where id = p_bill_id;

    insert into public.stock_audit_logs (action, reason, actor_id, actor_role, details)
    values ('CANCEL_BILL_REVERSAL', coalesce(p_reason, 'Bill cancelled'), p_staff_id, 'master_admin',
            jsonb_build_object('bill_id', p_bill_id, 'bill_number', v_bill.bill_number));

    return jsonb_build_object('success', true, 'bill_id', p_bill_id, 'bill_number', v_bill.bill_number);
end;
$$;

-- Row Level Security for all Phase 4 tables (service-role backend only)
alter table public.shop_inventory_settings enable row level security;
alter table public.suppliers enable row level security;
alter table public.product_batches enable row level security;
alter table public.purchase_entries enable row level security;
alter table public.purchase_entry_items enable row level security;
alter table public.supplier_payments enable row level security;
alter table public.supplier_ledger enable row level security;
alter table public.stock_movements enable row level security;
alter table public.stock_audit_logs enable row level security;

drop policy if exists "deny_all_inv_settings" on public.shop_inventory_settings;
create policy "deny_all_inv_settings" on public.shop_inventory_settings for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_suppliers" on public.suppliers;
create policy "deny_all_suppliers" on public.suppliers for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_batches" on public.product_batches;
create policy "deny_all_batches" on public.product_batches for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_purchases" on public.purchase_entries;
create policy "deny_all_purchases" on public.purchase_entries for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_purchase_items" on public.purchase_entry_items;
create policy "deny_all_purchase_items" on public.purchase_entry_items for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_supplier_payments" on public.supplier_payments;
create policy "deny_all_supplier_payments" on public.supplier_payments for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_supplier_ledger" on public.supplier_ledger;
create policy "deny_all_supplier_ledger" on public.supplier_ledger for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_stock_movements" on public.stock_movements;
create policy "deny_all_stock_movements" on public.stock_movements for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_stock_audit" on public.stock_audit_logs;
create policy "deny_all_stock_audit" on public.stock_audit_logs for all to anon, authenticated using (false) with check (false);

-- ═══════════════════════════════════════════════════════════════════════════
-- PHASE 5: PROFESSIONAL POS, GST BILLING, DAILY CASH BOOK & SHOP CLOSING
-- ═══════════════════════════════════════════════════════════════════════════

create sequence if not exists public.cash_txn_seq start 1001;
create sequence if not exists public.credit_note_seq start 1001;

-- Extend existing tables without duplicating data
alter table public.products
    add column if not exists hsn_code text,
    add column if not exists tax_inclusive boolean not null default false,
    add column if not exists is_gst_exempt boolean not null default false;

alter table public.farmers
    add column if not exists address text not null default '',
    add column if not exists gstin text,
    add column if not exists state_code text not null default '';

alter table public.bills
    add column if not exists idempotency_key text unique,
    add column if not exists is_inter_state boolean not null default false,
    add column if not exists taxable_value numeric(12,2) not null default 0,
    add column if not exists cgst_amount numeric(12,2) not null default 0,
    add column if not exists sgst_amount numeric(12,2) not null default 0,
    add column if not exists igst_amount numeric(12,2) not null default 0,
    add column if not exists payment_mode text not null default 'credit',
    add column if not exists business_name_snapshot text not null default 'SRI KUMARAN AGRO SERVICE',
    add column if not exists business_address_snapshot text not null default '',
    add column if not exists business_phone_snapshot text not null default '',
    add column if not exists business_gstin_snapshot text,
    add column if not exists customer_gstin_snapshot text,
    add column if not exists customer_address_snapshot text,
    add column if not exists invoice_terms_snapshot text not null default '',
    add column if not exists created_by_name_snapshot text not null default '';

alter table public.bill_items
    add column if not exists hsn_code text,
    add column if not exists taxable_value numeric(12,2) not null default 0,
    add column if not exists cgst_rate numeric(5,2) not null default 0,
    add column if not exists cgst_amount numeric(12,2) not null default 0,
    add column if not exists sgst_rate numeric(5,2) not null default 0,
    add column if not exists sgst_amount numeric(12,2) not null default 0,
    add column if not exists igst_rate numeric(5,2) not null default 0,
    add column if not exists igst_amount numeric(12,2) not null default 0,
    add column if not exists is_tax_inclusive boolean not null default false,
    add column if not exists is_exempt boolean not null default false;

-- Singleton configurable business & GST profile (Admin must supply real GSTIN/state/address)
create table if not exists public.business_settings (
    id integer primary key default 1 check (id = 1),
    business_name text not null default 'SRI KUMARAN AGRO SERVICE',
    address text not null default '',
    phone text not null default '',
    email text not null default '',
    gstin text,
    state_code text not null default '',
    gst_enabled boolean not null default false,
    invoice_terms text not null default 'Goods once sold will be adjusted only via authorized credit note.',
    custom_payment_modes text[] not null default '{}',
    updated_by uuid references public.staff_users(id),
    updated_at timestamptz not null default now()
);
insert into public.business_settings (id) values (1) on conflict (id) do nothing;

-- Immutable Daily Cash Book ledger
create table if not exists public.cash_book_entries (
    id uuid primary key default gen_random_uuid(),
    txn_number text not null unique,
    entry_date date not null default current_date,
    direction text not null check (direction in ('in', 'out')),
    category text not null check (category in (
        'opening', 'farmer_payment', 'cash_sale', 'other_receipt',
        'supplier_payment', 'shop_expense', 'transport_expense',
        'staff_expense', 'other_payment'
    )),
    amount numeric(12,2) not null check (amount > 0),
    description text not null,
    payment_mode text not null default 'cash',
    bill_id uuid references public.bills(id),
    payment_id uuid references public.payments(id),
    supplier_payment_id uuid references public.supplier_payments(id),
    idempotency_key text unique,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);
create index if not exists idx_cash_book_date on public.cash_book_entries (entry_date asc, created_at asc);

create or replace function public.prevent_cash_book_mutation()
returns trigger language plpgsql set search_path = public as $$
begin
    raise exception 'cash_book_entries is immutable; record a compensating entry instead';
end;
$$;

drop trigger if exists trg_immutable_cash_book on public.cash_book_entries;
create trigger trg_immutable_cash_book
before update or delete on public.cash_book_entries
for each row execute function public.prevent_cash_book_mutation();

-- Daily Shop Closing register
create table if not exists public.daily_shop_closings (
    id uuid primary key default gen_random_uuid(),
    closing_date date not null unique,
    opening_cash numeric(12,2) not null default 0,
    expected_closing_cash numeric(12,2) not null default 0,
    actual_physical_cash numeric(12,2) not null default 0,
    cash_difference numeric(12,2) not null default 0,
    difference_reason text not null default '',
    cash_sales numeric(12,2) not null default 0,
    upi_collections numeric(12,2) not null default 0,
    bank_collections numeric(12,2) not null default 0,
    credit_sales numeric(12,2) not null default 0,
    total_sales numeric(12,2) not null default 0,
    total_collections numeric(12,2) not null default 0,
    supplier_payments numeric(12,2) not null default 0,
    total_expenses numeric(12,2) not null default 0,
    is_closed boolean not null default false,
    closed_by uuid references public.staff_users(id),
    closed_at timestamptz,
    reopen_reason text not null default '',
    reopened_by uuid references public.staff_users(id),
    reopened_at timestamptz,
    updated_at timestamptz not null default now()
);

-- Immutable Credit Notes (corrections to issued invoices)
create table if not exists public.credit_notes (
    id uuid primary key default gen_random_uuid(),
    credit_note_number text not null unique,
    bill_id uuid not null references public.bills(id),
    farmer_id uuid not null references public.farmers(id),
    amount numeric(12,2) not null check (amount > 0),
    reason text not null,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);

create or replace function public.prevent_credit_note_mutation()
returns trigger language plpgsql set search_path = public as $$
begin
    raise exception 'credit_notes is immutable';
end;
$$;

drop trigger if exists trg_immutable_credit_notes on public.credit_notes;
create trigger trg_immutable_credit_notes
before update or delete on public.credit_notes
for each row execute function public.prevent_credit_note_mutation();

-- Atomic RPC: Professional POS Billing with GST (CGST/SGST/IGST), Tax-Inclusive/Exclusive,
-- FEFO Stock Deduction, Idempotency & Auto Cash Book Posting
create or replace function public.create_pos_bill_atomic(
    p_farmer_id uuid,
    p_staff_id uuid,
    p_items jsonb,
    p_amount_paid numeric,
    p_payment_mode text,
    p_notes text,
    p_is_inter_state boolean default false,
    p_idempotency_key text default null,
    p_allow_negative boolean default false
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing public.bills%rowtype;
    v_farmer public.farmers%rowtype;
    v_biz public.business_settings%rowtype;
    v_staff_name text := '';
    v_bill_id uuid;
    v_bill_no text;
    v_item jsonb;
    v_prod public.products%rowtype;
    v_batch public.product_batches%rowtype;
    v_subtotal numeric(12,2) := 0;
    v_discount numeric(12,2) := 0;
    v_total_taxable numeric(12,2) := 0;
    v_total_cgst numeric(12,2) := 0;
    v_total_sgst numeric(12,2) := 0;
    v_total_igst numeric(12,2) := 0;
    v_total_gst numeric(12,2) := 0;
    v_grand_total numeric(12,2) := 0;
    v_paid numeric(12,2) := greatest(coalesce(p_amount_paid, 0), 0);
    v_applied_paid numeric(12,2);
    v_balance_due numeric(12,2);
    v_running numeric(12,2);
    v_status public.bill_status;
    v_mode text := lower(coalesce(nullif(trim(p_payment_mode), ''), 'credit'));
    v_receipt_no text;
    v_payment_id uuid;
    v_global_neg boolean := false;
    v_remaining numeric(12,3);
    v_take numeric(12,3);
    v_new_stock numeric(12,3);
    v_chosen_batch_id uuid;
    v_chosen_batch_no text;
    v_req_batch_id uuid;
    v_txn_no text;
begin
    -- Idempotency check
    if p_idempotency_key is not null and trim(p_idempotency_key) <> '' then
        select * into v_existing from public.bills where idempotency_key = trim(p_idempotency_key);
        if found then
            return jsonb_build_object(
                'bill_id', v_existing.id,
                'bill_number', v_existing.bill_number,
                'bill_date', v_existing.bill_date,
                'total_amount', v_existing.total_amount,
                'amount_paid', v_existing.amount_paid,
                'balance_due', v_existing.balance_due,
                'taxable_value', v_existing.taxable_value,
                'cgst_amount', v_existing.cgst_amount,
                'sgst_amount', v_existing.sgst_amount,
                'igst_amount', v_existing.igst_amount,
                'total_gst', v_existing.total_gst,
                'status', v_existing.status,
                'duplicate', true
            );
        end if;
    end if;

    if jsonb_array_length(coalesce(p_items, '[]'::jsonb)) = 0 then
        raise exception 'Bill must contain at least one item';
    end if;

    select * into v_farmer from public.farmers where id = p_farmer_id for update;
    if not found then
        raise exception 'Farmer not found';
    end if;

    select * into v_biz from public.business_settings where id = 1;
    select full_name into v_staff_name from public.staff_users where id = p_staff_id;
    select allow_negative_stock into v_global_neg from public.shop_inventory_settings where id = 1;
    v_global_neg := coalesce(p_allow_negative, false) or coalesce(v_global_neg, false);

    v_bill_no := 'SKAS-' || nextval('public.bill_number_seq');

    -- First pass: compute authoritative GST totals
    for v_item in select * from jsonb_array_elements(p_items) loop
        declare
            v_pid uuid := nullif(v_item->>'product_id', '')::uuid;
            v_qty numeric(12,3) := greatest(coalesce((v_item->>'quantity')::numeric, 0), 0);
            v_rate numeric(12,2) := greatest(coalesce((v_item->>'unit_price')::numeric, 0), 0);
            v_disc numeric(12,2) := greatest(coalesce((v_item->>'discount_amount')::numeric, 0), 0);
            v_gst_pct numeric(5,2) := greatest(coalesce((v_item->>'gst_percent')::numeric, 0), 0);
            v_inclusive boolean := coalesce((v_item->>'is_tax_inclusive')::boolean, false);
            v_exempt boolean := coalesce((v_item->>'is_exempt')::boolean, false);
            v_gross numeric(12,2);
            v_net numeric(12,2);
            v_taxable numeric(12,2);
            v_line_gst numeric(12,2);
            v_cgst numeric(12,2) := 0;
            v_sgst numeric(12,2) := 0;
            v_igst numeric(12,2) := 0;
        begin
            if v_qty <= 0 then
                raise exception 'Item quantity must be greater than zero';
            end if;
            if v_pid is not null then
                select * into v_prod from public.products where id = v_pid;
                if found then
                    v_inclusive := coalesce((v_item->>'is_tax_inclusive')::boolean, v_prod.tax_inclusive);
                    v_exempt := coalesce((v_item->>'is_exempt')::boolean, v_prod.is_gst_exempt);
                end if;
            end if;
            if not coalesce(v_biz.gst_enabled, false) or v_exempt then
                v_gst_pct := 0;
            end if;
            v_gross := round(v_qty * v_rate, 2);
            v_net := greatest(v_gross - v_disc, 0);
            if v_inclusive and v_gst_pct > 0 then
                v_taxable := round(v_net / (1.0 + (v_gst_pct / 100.0)), 2);
                v_line_gst := round(v_net - v_taxable, 2);
            else
                v_taxable := v_net;
                v_line_gst := round(v_taxable * v_gst_pct / 100.0, 2);
            end if;
            if coalesce(p_is_inter_state, false) then
                v_igst := v_line_gst;
            else
                v_cgst := round(v_line_gst / 2.0, 2);
                v_sgst := round(v_line_gst - v_cgst, 2);
            end if;

            v_subtotal := v_subtotal + v_gross;
            v_discount := v_discount + v_disc;
            v_total_taxable := v_total_taxable + v_taxable;
            v_total_cgst := v_total_cgst + v_cgst;
            v_total_sgst := v_total_sgst + v_sgst;
            v_total_igst := v_total_igst + v_igst;
            v_total_gst := v_total_gst + v_line_gst;
        end;
    end loop;

    v_grand_total := round(v_total_taxable + v_total_gst, 2);
    v_applied_paid := least(v_paid, v_grand_total);
    v_balance_due := greatest(v_grand_total - v_applied_paid, 0);

    if v_balance_due = 0 then
        v_status := 'paid';
    elsif v_applied_paid > 0 then
        v_status := 'partially_paid';
    else
        v_status := 'credit_outstanding';
    end if;

    insert into public.bills (
        bill_number, farmer_id, subtotal, total_discount, taxable_value,
        cgst_amount, sgst_amount, igst_amount, total_gst,
        total_amount, amount_paid, balance_due, status, payment_mode,
        is_inter_state, idempotency_key, notes, created_by,
        business_name_snapshot, business_address_snapshot, business_phone_snapshot,
        business_gstin_snapshot, customer_gstin_snapshot, customer_address_snapshot,
        invoice_terms_snapshot, created_by_name_snapshot
    ) values (
        v_bill_no, p_farmer_id, v_subtotal, v_discount, v_total_taxable,
        v_total_cgst, v_total_sgst, v_total_igst, v_total_gst,
        v_grand_total, v_applied_paid, v_balance_due, v_status, v_mode,
        coalesce(p_is_inter_state, false), nullif(trim(coalesce(p_idempotency_key, '')), ''),
        coalesce(p_notes, ''), p_staff_id,
        coalesce(v_biz.business_name, 'SRI KUMARAN AGRO SERVICE'),
        coalesce(v_biz.address, ''), coalesce(v_biz.phone, ''),
        v_biz.gstin, v_farmer.gstin,
        coalesce(nullif(v_farmer.address, ''), concat_ws(', ', nullif(v_farmer.village, ''), nullif(v_farmer.district, ''))),
        coalesce(v_biz.invoice_terms, ''), coalesce(v_staff_name, '')
    ) returning id into v_bill_id;

    -- Second pass: insert bill_items + FEFO stock deduction
    for v_item in select * from jsonb_array_elements(p_items) loop
        declare
            v_pid uuid := nullif(v_item->>'product_id', '')::uuid;
            v_qty numeric(12,3) := (v_item->>'quantity')::numeric;
            v_rate numeric(12,2) := (v_item->>'unit_price')::numeric;
            v_disc numeric(12,2) := greatest(coalesce((v_item->>'discount_amount')::numeric, 0), 0);
            v_gst_pct numeric(5,2) := greatest(coalesce((v_item->>'gst_percent')::numeric, 0), 0);
            v_inclusive boolean := coalesce((v_item->>'is_tax_inclusive')::boolean, false);
            v_exempt boolean := coalesce((v_item->>'is_exempt')::boolean, false);
            v_hsn text := nullif(trim(coalesce(v_item->>'hsn_code', '')), '');
            v_gross numeric(12,2);
            v_net numeric(12,2);
            v_taxable numeric(12,2);
            v_line_gst numeric(12,2);
            v_cgst_r numeric(5,2) := 0;
            v_sgst_r numeric(5,2) := 0;
            v_igst_r numeric(5,2) := 0;
            v_cgst numeric(12,2) := 0;
            v_sgst numeric(12,2) := 0;
            v_igst numeric(12,2) := 0;
            v_bi_id uuid;
        begin
            v_chosen_batch_id := null;
            v_chosen_batch_no := null;

            if v_pid is not null then
                select * into v_prod from public.products where id = v_pid for update;
                if found then
                    v_hsn := coalesce(v_hsn, v_prod.hsn_code);
                    v_inclusive := coalesce((v_item->>'is_tax_inclusive')::boolean, v_prod.tax_inclusive);
                    v_exempt := coalesce((v_item->>'is_exempt')::boolean, v_prod.is_gst_exempt);
                end if;
            end if;
            if not coalesce(v_biz.gst_enabled, false) or v_exempt then
                v_gst_pct := 0;
            end if;

            v_gross := round(v_qty * v_rate, 2);
            v_net := greatest(v_gross - v_disc, 0);
            if v_inclusive and v_gst_pct > 0 then
                v_taxable := round(v_net / (1.0 + (v_gst_pct / 100.0)), 2);
                v_line_gst := round(v_net - v_taxable, 2);
            else
                v_taxable := v_net;
                v_line_gst := round(v_taxable * v_gst_pct / 100.0, 2);
            end if;

            if coalesce(p_is_inter_state, false) then
                v_igst_r := v_gst_pct;
                v_igst := v_line_gst;
            else
                v_cgst_r := round(v_gst_pct / 2.0, 2);
                v_sgst_r := v_gst_pct - v_cgst_r;
                v_cgst := round(v_line_gst / 2.0, 2);
                v_sgst := round(v_line_gst - v_cgst, 2);
            end if;

            insert into public.bill_items (
                bill_id, product_id, product_name, brand, pack_size, hsn_code,
                quantity, unit_price, discount_amount, taxable_value,
                gst_percent, cgst_rate, cgst_amount, sgst_rate, sgst_amount,
                igst_rate, igst_amount, gst_amount, is_tax_inclusive, is_exempt, line_total
            ) values (
                v_bill_id, v_pid, coalesce(v_item->>'product_name', v_prod.name, ''),
                coalesce(v_item->>'brand', v_prod.brand, ''),
                coalesce(v_item->>'pack_size', v_prod.pack_size, ''),
                v_hsn, v_qty, v_rate, v_disc, v_taxable,
                v_gst_pct, v_cgst_r, v_cgst, v_sgst_r, v_sgst,
                v_igst_r, v_igst, v_line_gst, v_inclusive, v_exempt, v_taxable + v_line_gst
            ) returning id into v_bi_id;

            -- Inventory & FEFO deduction
            if v_pid is not null and v_prod.id is not null then
                if (v_prod.current_stock - v_qty) < 0 and not v_global_neg then
                    raise exception 'Insufficient stock for %. Available: %, Requested: %', v_prod.name, v_prod.current_stock, v_qty;
                end if;
                v_remaining := v_qty;
                v_req_batch_id := nullif(v_item->>'batch_id', '')::uuid;

                if v_req_batch_id is not null then
                    select * into v_batch from public.product_batches where id = v_req_batch_id for update;
                    if not found then
                        raise exception 'Selected batch not found for %', v_prod.name;
                    end if;
                    if v_batch.is_recalled then
                        raise exception 'Cannot sell recalled batch % of %', v_batch.batch_number, v_prod.name;
                    end if;
                    if v_batch.expiry_date is not null and v_batch.expiry_date < current_date then
                        raise exception 'Cannot sell expired batch % of %', v_batch.batch_number, v_prod.name;
                    end if;
                    if v_batch.available_quantity < v_remaining and not v_global_neg then
                        raise exception 'Insufficient quantity in batch % for %', v_batch.batch_number, v_prod.name;
                    end if;
                    update public.product_batches set available_quantity = available_quantity - v_remaining, updated_at = now() where id = v_batch.id;
                    v_chosen_batch_id := v_batch.id;
                    v_chosen_batch_no := v_batch.batch_number;
                else
                    for v_batch in
                        select * from public.product_batches
                        where product_id = v_pid
                          and available_quantity > 0
                          and not is_recalled
                          and (expiry_date is null or expiry_date >= current_date)
                        order by expiry_date asc nulls last, created_at asc
                        for update
                    loop
                        exit when v_remaining <= 0;
                        v_take := least(v_remaining, v_batch.available_quantity);
                        update public.product_batches set available_quantity = available_quantity - v_take, updated_at = now() where id = v_batch.id;
                        if v_chosen_batch_id is null then
                            v_chosen_batch_id := v_batch.id;
                            v_chosen_batch_no := v_batch.batch_number;
                        end if;
                        v_remaining := v_remaining - v_take;
                    end loop;
                    if v_remaining > 0 and not v_global_neg and exists (select 1 from public.product_batches where product_id = v_pid) then
                        raise exception 'Insufficient non-expired, non-recalled batch stock for %', v_prod.name;
                    end if;
                end if;

                if v_chosen_batch_id is not null then
                    update public.bill_items set batch_id = v_chosen_batch_id, batch_number = v_chosen_batch_no where id = v_bi_id;
                end if;

                update public.products set current_stock = current_stock - v_qty, updated_at = now()
                where id = v_pid returning current_stock into v_new_stock;

                insert into public.stock_movements (
                    product_id, batch_id, batch_number, movement_type, reference_type,
                    reference_number, bill_id, quantity_delta, unit_cost, balance_after,
                    from_location, reason, authorized_by
                ) values (
                    v_pid, v_chosen_batch_id, coalesce(v_chosen_batch_no, ''), 'sale_out', 'bill',
                    v_bill_no, v_bill_id, -v_qty, v_prod.purchase_cost, v_new_stock,
                    v_prod.storage_location, 'POS Sale - ' || v_bill_no, p_staff_id
                );
            end if;
        end;
    end loop;

    -- Immutable farmer account ledger debit
    v_running := v_farmer.outstanding_balance + v_grand_total;
    insert into public.account_ledger (
        farmer_id, entry_type, reference_number, bill_id, description,
        debit_amount, credit_amount, running_balance, created_by
    ) values (
        p_farmer_id, 'debit', v_bill_no, v_bill_id,
        'POS Invoice - ' || v_bill_no, v_grand_total, 0, v_running, p_staff_id
    );

    -- Optional upfront payment
    if v_applied_paid > 0 then
        v_receipt_no := 'SKAS-R' || lpad(nextval('public.receipt_number_seq')::text, 4, '0');
        v_running := greatest(v_running - v_applied_paid, 0);

        insert into public.payments (
            receipt_number, farmer_id, amount_paid, payment_mode, balance_after,
            status, confirmed_by, reference_note
        ) values (
            v_receipt_no, p_farmer_id, v_applied_paid, v_mode,
            v_running, 'confirmed', p_staff_id, 'POS payment against ' || v_bill_no
        ) returning id into v_payment_id;

        insert into public.payment_allocations (payment_id, bill_id, allocated_amount)
        values (v_payment_id, v_bill_id, v_applied_paid);

        insert into public.account_ledger (
            farmer_id, entry_type, reference_number, bill_id, payment_id, description,
            debit_amount, credit_amount, running_balance, created_by
        ) values (
            p_farmer_id, 'credit', v_receipt_no, v_bill_id, v_payment_id,
            'POS Payment (' || upper(v_mode) || ') - ' || v_receipt_no,
            0, v_applied_paid, v_running, p_staff_id
        );

        -- Automatic Daily Cash Book posting for cash sales
        if v_mode = 'cash' then
            v_txn_no := 'CB-' || nextval('public.cash_txn_seq');
            insert into public.cash_book_entries (
                txn_number, entry_date, direction, category, amount, description,
                payment_mode, bill_id, payment_id, idempotency_key, created_by
            ) values (
                v_txn_no, current_date, 'in', 'cash_sale', v_applied_paid,
                'Cash sale ' || v_bill_no || ' (' || v_farmer.full_name || ')',
                'cash', v_bill_id, v_payment_id, 'bill-cash-' || v_bill_id::text, p_staff_id
            );
        end if;
    end if;

    update public.farmers set
        total_purchase = total_purchase + v_grand_total,
        total_paid = total_paid + v_applied_paid,
        outstanding_balance = v_running,
        updated_at = now()
    where id = p_farmer_id;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values ('staff', p_staff_id, 'CREATE_POS_BILL', 'bill', v_bill_id,
            jsonb_build_object('bill_number', v_bill_no, 'total', v_grand_total, 'paid', v_applied_paid, 'mode', v_mode, 'gst', v_total_gst));

    return jsonb_build_object(
        'bill_id', v_bill_id,
        'bill_number', v_bill_no,
        'total_amount', v_grand_total,
        'amount_paid', v_applied_paid,
        'balance_due', v_balance_due,
        'taxable_value', v_total_taxable,
        'cgst_amount', v_total_cgst,
        'sgst_amount', v_total_sgst,
        'igst_amount', v_total_igst,
        'total_gst', v_total_gst,
        'status', v_status
    );
end;
$$;

-- Atomic RPC: Record Cash Book Entry (rejects closed days, enforces idempotency)
create or replace function public.record_cash_book_entry_atomic(
    p_entry_date date,
    p_direction text,
    p_category text,
    p_amount numeric,
    p_description text,
    p_staff_id uuid,
    p_idempotency_key text default null
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing public.cash_book_entries%rowtype;
    v_closed boolean;
    v_txn_no text;
    v_row public.cash_book_entries%rowtype;
begin
    if coalesce(p_amount, 0) <= 0 then
        raise exception 'Amount must be greater than zero';
    end if;
    if trim(coalesce(p_description, '')) = '' then
        raise exception 'Description is required';
    end if;

    if p_idempotency_key is not null and trim(p_idempotency_key) <> '' then
        select * into v_existing from public.cash_book_entries where idempotency_key = trim(p_idempotency_key);
        if found then
            return to_jsonb(v_existing);
        end if;
    end if;

    select is_closed into v_closed from public.daily_shop_closings where closing_date = coalesce(p_entry_date, current_date);
    if coalesce(v_closed, false) then
        raise exception 'Day % is closed. Master Admin must reopen it before posting new entries.', p_entry_date;
    end if;

    v_txn_no := 'CB-' || nextval('public.cash_txn_seq');
    insert into public.cash_book_entries (
        txn_number, entry_date, direction, category, amount, description,
        payment_mode, idempotency_key, created_by
    ) values (
        v_txn_no, coalesce(p_entry_date, current_date), lower(p_direction), lower(p_category),
        round(p_amount, 2), trim(p_description), 'cash',
        nullif(trim(coalesce(p_idempotency_key, '')), ''), p_staff_id
    ) returning * into v_row;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values ('staff', p_staff_id, 'CASH_BOOK_ENTRY', 'cash_book', v_row.id,
            jsonb_build_object('txn_number', v_row.txn_number, 'direction', v_row.direction, 'category', v_row.category, 'amount', v_row.amount));

    return to_jsonb(v_row);
end;
$$;

-- Atomic RPC: Daily Shop Closing (computes authoritative totals, enforces shortage/excess reason, locks day)
create or replace function public.close_day_atomic(
    p_closing_date date,
    p_actual_physical_cash numeric,
    p_difference_reason text,
    p_staff_id uuid
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing public.daily_shop_closings%rowtype;
    v_opening numeric(12,2) := 0;
    v_cash_in numeric(12,2) := 0;
    v_cash_out numeric(12,2) := 0;
    v_expected numeric(12,2) := 0;
    v_diff numeric(12,2) := 0;
    v_cash_sales numeric(12,2) := 0;
    v_credit_sales numeric(12,2) := 0;
    v_total_sales numeric(12,2) := 0;
    v_upi numeric(12,2) := 0;
    v_bank numeric(12,2) := 0;
    v_collections numeric(12,2) := 0;
    v_supplier_pay numeric(12,2) := 0;
    v_expenses numeric(12,2) := 0;
    v_result public.daily_shop_closings%rowtype;
begin
    select * into v_existing from public.daily_shop_closings where closing_date = p_closing_date for update;
    if found and v_existing.is_closed then
        raise exception 'Day % is already closed and locked.', p_closing_date;
    end if;

    select
        coalesce(sum(amount) filter (where direction = 'in' and category = 'opening'), 0),
        coalesce(sum(amount) filter (where direction = 'in' and category <> 'opening'), 0),
        coalesce(sum(amount) filter (where direction = 'out'), 0),
        coalesce(sum(amount) filter (where direction = 'out' and category = 'supplier_payment'), 0),
        coalesce(sum(amount) filter (where direction = 'out' and category in ('shop_expense', 'transport_expense', 'staff_expense', 'other_payment')), 0)
    into v_opening, v_cash_in, v_cash_out, v_supplier_pay, v_expenses
    from public.cash_book_entries
    where entry_date = p_closing_date;

    select
        coalesce(sum(total_amount), 0),
        coalesce(sum(amount_paid) filter (where lower(payment_mode) = 'cash'), 0),
        coalesce(sum(balance_due), 0)
    into v_total_sales, v_cash_sales, v_credit_sales
    from public.bills
    where bill_date::date = p_closing_date and not coalesce(is_cancelled, false);

    select
        coalesce(sum(amount_paid), 0),
        coalesce(sum(amount_paid) filter (where lower(payment_mode) = 'upi'), 0),
        coalesce(sum(amount_paid) filter (where lower(payment_mode) in ('bank_transfer', 'bank', 'neft', 'rtgs')), 0)
    into v_collections, v_upi, v_bank
    from public.payments
    where payment_date::date = p_closing_date and status = 'confirmed';

    v_expected := round(v_opening + v_cash_in - v_cash_out, 2);
    v_diff := round(coalesce(p_actual_physical_cash, 0) - v_expected, 2);

    if v_diff <> 0 and length(trim(coalesce(p_difference_reason, ''))) < 3 then
        raise exception 'An explanation is required when actual physical cash differs from expected cash (Difference: %)', v_diff;
    end if;

    insert into public.daily_shop_closings (
        closing_date, opening_cash, expected_closing_cash, actual_physical_cash,
        cash_difference, difference_reason, cash_sales, upi_collections,
        bank_collections, credit_sales, total_sales, total_collections,
        supplier_payments, total_expenses, is_closed, closed_by, closed_at, updated_at
    ) values (
        p_closing_date, v_opening, v_expected, round(coalesce(p_actual_physical_cash, 0), 2),
        v_diff, trim(coalesce(p_difference_reason, '')), v_cash_sales, v_upi,
        v_bank, v_credit_sales, v_total_sales, v_collections,
        v_supplier_pay, v_expenses, true, p_staff_id, now(), now()
    )
    on conflict (closing_date) do update set
        opening_cash = excluded.opening_cash,
        expected_closing_cash = excluded.expected_closing_cash,
        actual_physical_cash = excluded.actual_physical_cash,
        cash_difference = excluded.cash_difference,
        difference_reason = excluded.difference_reason,
        cash_sales = excluded.cash_sales,
        upi_collections = excluded.upi_collections,
        bank_collections = excluded.bank_collections,
        credit_sales = excluded.credit_sales,
        total_sales = excluded.total_sales,
        total_collections = excluded.total_collections,
        supplier_payments = excluded.supplier_payments,
        total_expenses = excluded.total_expenses,
        is_closed = true,
        closed_by = p_staff_id,
        closed_at = now(),
        updated_at = now()
    returning * into v_result;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values ('staff', p_staff_id, 'CLOSE_DAY', 'daily_shop_closing', v_result.id,
            jsonb_build_object('date', p_closing_date, 'expected', v_expected, 'actual', p_actual_physical_cash, 'diff', v_diff));

    return to_jsonb(v_result);
end;
$$;

-- Row Level Security for Phase 5 tables (service-role backend only)
alter table public.business_settings enable row level security;
alter table public.cash_book_entries enable row level security;
alter table public.daily_shop_closings enable row level security;
alter table public.credit_notes enable row level security;

drop policy if exists "deny_all_business_settings" on public.business_settings;
create policy "deny_all_business_settings" on public.business_settings for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_cash_book" on public.cash_book_entries;
create policy "deny_all_cash_book" on public.cash_book_entries for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_shop_closings" on public.daily_shop_closings;
create policy "deny_all_shop_closings" on public.daily_shop_closings for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_credit_notes" on public.credit_notes;
create policy "deny_all_credit_notes" on public.credit_notes for all to anon, authenticated using (false) with check (false);

-- ═══════════════════════════════════════════════════════════════════════════
-- PHASE 6: SRI KUMARAN FARMER REWARDS (LOYALTY, REFERRALS, OFFERS & CRM)
-- ═══════════════════════════════════════════════════════════════════════════

create sequence if not exists public.redemption_code_seq start 1001;

-- Reuse existing farmers & products tables
alter table public.farmers
    add column if not exists referral_code text unique,
    add column if not exists loyalty_status text not null default 'active' check (loyalty_status in ('active', 'paused', 'disabled')),
    add column if not exists membership_level text not null default 'silver' check (membership_level in ('silver', 'gold', 'platinum')),
    add column if not exists membership_manual_override boolean not null default false,
    add column if not exists membership_override_reason text not null default '',
    add column if not exists points_balance integer not null default 0,
    add column if not exists total_points_earned integer not null default 0,
    add column if not exists total_points_redeemed integer not null default 0;

alter table public.products
    add column if not exists loyalty_eligible boolean not null default true;

-- Backfill unique referral codes for existing registered farmers if blank
update public.farmers
set referral_code = 'SKAS' || upper(substring(md5(id::text), 1, 6))
where referral_code is null or trim(referral_code) = '';

-- Singleton Loyalty, Membership & Referral Program Configuration (Admin-controlled)
create table if not exists public.loyalty_settings (
    id integer primary key default 1 check (id = 1),
    enabled boolean not null default false,
    program_name text not null default 'Sri Kumaran Farmer Rewards',
    earn_spend_unit numeric(12,2) not null default 1000 check (earn_spend_unit > 0),
    earn_points_per_unit integer not null default 10 check (earn_points_per_unit >= 0),
    max_points_per_bill integer not null default 500 check (max_points_per_bill >= 0),
    award_on_unpaid_credit boolean not null default false,
    redemption_points_unit integer not null default 500 check (redemption_points_unit > 0),
    redemption_value_inr numeric(12,2) not null default 50 check (redemption_value_inr >= 0),
    min_redeem_points integer not null default 100 check (min_redeem_points >= 0),
    max_discount_per_bill numeric(12,2) not null default 500 check (max_discount_per_bill >= 0),
    silver_threshold numeric(12,2) not null default 0,
    gold_threshold numeric(12,2) not null default 25000,
    platinum_threshold numeric(12,2) not null default 75000,
    gold_bonus_percent numeric(5,2) not null default 10,
    platinum_bonus_percent numeric(5,2) not null default 20,
    priority_visit_tiers text[] not null default '{platinum}',
    referral_enabled boolean not null default false,
    referral_reward_points integer not null default 100,
    referral_min_purchase numeric(12,2) not null default 1000,
    referral_max_per_farmer integer not null default 10,
    referral_start_date date,
    referral_end_date date,
    updated_by uuid references public.staff_users(id),
    updated_at timestamptz not null default now()
);
insert into public.loyalty_settings (id) values (1) on conflict (id) do nothing;

-- Immutable Reward Points Ledger (never overwrite or delete history)
create table if not exists public.loyalty_ledger (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid not null references public.farmers(id),
    bill_id uuid references public.bills(id),
    bill_number text not null default '',
    redemption_id uuid,
    referral_id uuid,
    txn_type text not null check (txn_type in ('earn', 'redeem', 'reversal', 'referral_bonus', 'manual_adjust', 'tier_bonus')),
    points_delta integer not null,
    balance_after integer not null,
    description text not null,
    idempotency_key text unique,
    authorized_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);
create index if not exists idx_loyalty_ledger_farmer on public.loyalty_ledger (farmer_id, created_at desc);

create or replace function public.prevent_loyalty_ledger_mutation()
returns trigger language plpgsql set search_path = public as $$
begin
    raise exception 'loyalty_ledger is immutable; record a reversal or adjustment entry instead';
end;
$$;

drop trigger if exists trg_immutable_loyalty_ledger on public.loyalty_ledger;
create trigger trg_immutable_loyalty_ledger
before update or delete on public.loyalty_ledger
for each row execute function public.prevent_loyalty_ledger_mutation();

-- Admin-managed Reward Catalog (promotional benefits, NOT cash)
create table if not exists public.reward_catalog (
    id uuid primary key default gen_random_uuid(),
    title text not null,
    reward_type text not null check (reward_type in ('reward_product', 'discount_coupon', 'purchase_discount', 'special_offer', 'loyalty_benefit')),
    description text not null default '',
    points_required integer not null check (points_required > 0),
    benefit_value_inr numeric(12,2) not null default 0 check (benefit_value_inr >= 0),
    is_active boolean not null default true,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);

-- Reward Redemptions
create table if not exists public.reward_redemptions (
    id uuid primary key default gen_random_uuid(),
    redemption_code text not null unique,
    farmer_id uuid not null references public.farmers(id),
    reward_id uuid references public.reward_catalog(id),
    reward_title text not null,
    points_used integer not null check (points_used > 0),
    benefit_value_inr numeric(12,2) not null default 0,
    status text not null default 'confirmed' check (status in ('pending', 'confirmed', 'cancelled')),
    idempotency_key text unique,
    confirmed_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);

-- Farmer Referral Program (prevents self-referrals & duplicate mobile numbers)
create table if not exists public.farmer_referrals (
    id uuid primary key default gen_random_uuid(),
    referrer_farmer_id uuid not null references public.farmers(id),
    referred_farmer_id uuid references public.farmers(id),
    referral_code text not null,
    referred_name text not null default '',
    referred_mobile text not null unique,
    status text not null default 'invited' check (status in ('invited', 'registered', 'first_purchase', 'approved', 'credited', 'flagged', 'rejected')),
    suspicious_flag boolean not null default false,
    flag_reason text not null default '',
    reward_points integer not null default 0,
    qualifying_bill_id uuid references public.bills(id),
    admin_notes text not null default '',
    reviewed_by uuid references public.staff_users(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- Smart Farmer Offers
create table if not exists public.farmer_offers (
    id uuid primary key default gen_random_uuid(),
    offer_name text not null,
    offer_type text not null check (offer_type in ('seasonal', 'crop', 'product', 'loyalty', 'new_farmer', 'festival', 'bulk')),
    description text not null default '',
    eligible_product_ids uuid[] not null default '{}',
    eligible_tiers text[] not null default '{}',
    min_purchase_amount numeric(12,2) not null default 0,
    discount_type text not null check (discount_type in ('flat', 'percent')),
    discount_value numeric(12,2) not null check (discount_value >= 0),
    valid_from date not null default current_date,
    valid_to date,
    usage_limit integer not null default 0,
    used_count integer not null default 0,
    image_url text,
    is_active boolean not null default true,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists public.offer_redemptions (
    id uuid primary key default gen_random_uuid(),
    offer_id uuid not null references public.farmer_offers(id),
    bill_id uuid not null references public.bills(id),
    farmer_id uuid not null references public.farmers(id),
    discount_applied numeric(12,2) not null default 0,
    idempotency_key text unique,
    created_at timestamptz not null default now()
);

create index if not exists idx_notifications_farmer on public.notifications (farmer_id, created_at desc);

-- Atomic RPC: Award Loyalty Points after an eligible bill + recalculate membership + qualify referral
create or replace function public.award_bill_loyalty_points_atomic(
    p_bill_id uuid,
    p_staff_id uuid default null
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_cfg public.loyalty_settings%rowtype;
    v_bill public.bills%rowtype;
    v_farmer public.farmers%rowtype;
    v_existing public.loyalty_ledger%rowtype;
    v_eligible_spend numeric(12,2) := 0;
    v_base_pts integer := 0;
    v_bonus_pct numeric(5,2) := 0;
    v_total_pts integer := 0;
    v_new_balance integer := 0;
    v_new_tier text;
    v_lifetime_spend numeric(12,2) := 0;
    v_ref public.farmer_referrals%rowtype;
begin
    select * into v_cfg from public.loyalty_settings where id = 1;
    if not found or not v_cfg.enabled then
        return jsonb_build_object('awarded', false, 'reason', 'Loyalty program disabled');
    end if;

    select * into v_bill from public.bills where id = p_bill_id;
    if not found or coalesce(v_bill.is_cancelled, false) then
        return jsonb_build_object('awarded', false, 'reason', 'Bill missing or cancelled');
    end if;

    -- Prevent duplicate award
    select * into v_existing from public.loyalty_ledger where idempotency_key = 'bill-earn-' || p_bill_id::text;
    if found then
        return jsonb_build_object('awarded', false, 'duplicate', true, 'points', v_existing.points_delta);
    end if;

    -- Do not award on unpaid credit purchases unless policy enabled
    if v_bill.balance_due > 0 and not v_cfg.award_on_unpaid_credit then
        return jsonb_build_object('awarded', false, 'reason', 'Unpaid credit purchase excluded by policy');
    end if;

    select * into v_farmer from public.farmers where id = v_bill.farmer_id for update;
    if not found or v_farmer.loyalty_status <> 'active' then
        return jsonb_build_object('awarded', false, 'reason', 'Farmer loyalty account inactive');
    end if;

    -- Eligible line items only
    select coalesce(sum(bi.line_total), 0) into v_eligible_spend
    from public.bill_items bi
    left join public.products p on p.id = bi.product_id
    where bi.bill_id = p_bill_id
      and coalesce(p.loyalty_eligible, true) = true;

    if v_eligible_spend <= 0 then
        return jsonb_build_object('awarded', false, 'reason', 'No loyalty-eligible products');
    end if;

    v_base_pts := floor(v_eligible_spend / v_cfg.earn_spend_unit)::integer * v_cfg.earn_points_per_unit;
    if v_farmer.membership_level = 'platinum' then
        v_bonus_pct := v_cfg.platinum_bonus_percent;
    elsif v_farmer.membership_level = 'gold' then
        v_bonus_pct := v_cfg.gold_bonus_percent;
    end if;
    v_total_pts := round(v_base_pts * (1.0 + (v_bonus_pct / 100.0)))::integer;
    if v_cfg.max_points_per_bill > 0 then
        v_total_pts := least(v_total_pts, v_cfg.max_points_per_bill);
    end if;

    if v_total_pts > 0 then
        v_new_balance := v_farmer.points_balance + v_total_pts;
        insert into public.loyalty_ledger (
            farmer_id, bill_id, bill_number, txn_type, points_delta, balance_after,
            description, idempotency_key, authorized_by
        ) values (
            v_farmer.id, v_bill.id, v_bill.bill_number, 'earn', v_total_pts, v_new_balance,
            'Earned on eligible purchase ' || v_bill.bill_number, 'bill-earn-' || p_bill_id::text, p_staff_id
        );
        update public.farmers set
            points_balance = v_new_balance,
            total_points_earned = total_points_earned + v_total_pts,
            updated_at = now()
        where id = v_farmer.id;

        insert into public.notifications (farmer_id, title, message, category)
        values (v_farmer.id, 'Reward Points Earned', 'You earned ' || v_total_pts || ' reward points on Bill ' || v_bill.bill_number || '. Balance: ' || v_new_balance || ' pts.', 'loyalty');
    else
        v_new_balance := v_farmer.points_balance;
    end if;

    -- Recalculate Membership Level from actual eligible completed purchases
    if not v_farmer.membership_manual_override then
        select coalesce(sum(total_amount), 0) into v_lifetime_spend
        from public.bills
        where farmer_id = v_farmer.id and not coalesce(is_cancelled, false);

        v_new_tier := case
            when v_lifetime_spend >= v_cfg.platinum_threshold then 'platinum'
            when v_lifetime_spend >= v_cfg.gold_threshold then 'gold'
            else 'silver'
        end;
        if v_new_tier <> v_farmer.membership_level then
            update public.farmers set membership_level = v_new_tier, updated_at = now() where id = v_farmer.id;
            insert into public.notifications (farmer_id, title, message, category)
            values (v_farmer.id, 'Loyalty Level Updated', 'Congratulations! Your Sri Kumaran Farmer Rewards level is now ' || upper(v_new_tier) || '.', 'loyalty');
        end if;
    end if;

    -- Check referral first qualifying purchase (never auto-credits without Admin approval)
    if v_cfg.referral_enabled and v_bill.total_amount >= v_cfg.referral_min_purchase then
        select * into v_ref from public.farmer_referrals
        where referred_farmer_id = v_farmer.id and status in ('invited', 'registered')
        limit 1;
        if found then
            update public.farmer_referrals set
                status = 'first_purchase',
                qualifying_bill_id = v_bill.id,
                reward_points = v_cfg.referral_reward_points,
                updated_at = now()
            where id = v_ref.id;
        end if;
    end if;

    return jsonb_build_object('awarded', v_total_pts > 0, 'points', v_total_pts, 'balance', v_new_balance);
end;
$$;

-- Atomic RPC: Reverse awarded loyalty points on bill cancellation/return
create or replace function public.reverse_bill_loyalty_points_atomic(
    p_bill_id uuid,
    p_staff_id uuid,
    p_reason text
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_earn public.loyalty_ledger%rowtype;
    v_existing public.loyalty_ledger%rowtype;
    v_farmer public.farmers%rowtype;
    v_new_bal integer;
begin
    select * into v_earn from public.loyalty_ledger where idempotency_key = 'bill-earn-' || p_bill_id::text;
    if not found then
        return jsonb_build_object('reversed', false, 'reason', 'No points were awarded for this bill');
    end if;
    select * into v_existing from public.loyalty_ledger where idempotency_key = 'bill-rev-' || p_bill_id::text;
    if found then
        return jsonb_build_object('reversed', false, 'duplicate', true);
    end if;

    select * into v_farmer from public.farmers where id = v_earn.farmer_id for update;
    v_new_bal := greatest(v_farmer.points_balance - v_earn.points_delta, 0);

    insert into public.loyalty_ledger (
        farmer_id, bill_id, bill_number, txn_type, points_delta, balance_after,
        description, idempotency_key, authorized_by
    ) values (
        v_farmer.id, p_bill_id, v_earn.bill_number, 'reversal', -v_earn.points_delta, v_new_bal,
        'Reversal for cancelled/returned bill ' || v_earn.bill_number || ' (' || coalesce(p_reason, '') || ')',
        'bill-rev-' || p_bill_id::text, p_staff_id
    );

    update public.farmers set points_balance = v_new_bal, updated_at = now() where id = v_farmer.id;
    return jsonb_build_object('reversed', true, 'points_reversed', v_earn.points_delta, 'balance', v_new_bal);
end;
$$;

-- Atomic RPC: Redeem reward points (backend validated, immutable audit history)
create or replace function public.redeem_reward_points_atomic(
    p_farmer_id uuid,
    p_reward_id uuid,
    p_staff_id uuid default null,
    p_idempotency_key text default null
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing public.reward_redemptions%rowtype;
    v_cfg public.loyalty_settings%rowtype;
    v_reward public.reward_catalog%rowtype;
    v_farmer public.farmers%rowtype;
    v_code text;
    v_red_id uuid;
    v_new_bal integer;
begin
    if p_idempotency_key is not null and trim(p_idempotency_key) <> '' then
        select * into v_existing from public.reward_redemptions where idempotency_key = trim(p_idempotency_key);
        if found then
            return to_jsonb(v_existing);
        end if;
    end if;

    select * into v_cfg from public.loyalty_settings where id = 1;
    if not coalesce(v_cfg.enabled, false) then
        raise exception 'Loyalty program is currently disabled';
    end if;

    select * into v_reward from public.reward_catalog where id = p_reward_id and is_active = true;
    if not found then
        raise exception 'Reward benefit not found or inactive';
    end if;

    select * into v_farmer from public.farmers where id = p_farmer_id for update;
    if not found or v_farmer.loyalty_status <> 'active' then
        raise exception 'Farmer loyalty account is inactive';
    end if;
    if v_reward.points_required < v_cfg.min_redeem_points then
        raise exception 'Minimum redemption requirement is % points', v_cfg.min_redeem_points;
    end if;
    if v_farmer.points_balance < v_reward.points_required then
        raise exception 'Insufficient reward points. Available: %, Required: %', v_farmer.points_balance, v_reward.points_required;
    end if;

    v_new_bal := v_farmer.points_balance - v_reward.points_required;
    v_code := 'RWD-' || nextval('public.redemption_code_seq');

    insert into public.reward_redemptions (
        redemption_code, farmer_id, reward_id, reward_title, points_used,
        benefit_value_inr, status, idempotency_key, confirmed_by
    ) values (
        v_code, p_farmer_id, v_reward.id, v_reward.title, v_reward.points_required,
        least(v_reward.benefit_value_inr, v_cfg.max_discount_per_bill), 'confirmed',
        nullif(trim(coalesce(p_idempotency_key, '')), ''), p_staff_id
    ) returning id into v_red_id;

    insert into public.loyalty_ledger (
        farmer_id, redemption_id, txn_type, points_delta, balance_after,
        description, idempotency_key, authorized_by
    ) values (
        p_farmer_id, v_red_id, 'redeem', -v_reward.points_required, v_new_bal,
        'Redeemed: ' || v_reward.title || ' (' || v_code || ')',
        'redeem-' || v_red_id::text, p_staff_id
    );

    update public.farmers set
        points_balance = v_new_bal,
        total_points_redeemed = total_points_redeemed + v_reward.points_required,
        updated_at = now()
    where id = p_farmer_id;

    insert into public.notifications (farmer_id, title, message, category)
    values (p_farmer_id, 'Reward Points Redeemed', 'You redeemed ' || v_reward.points_required || ' pts for ' || v_reward.title || ' (Code: ' || v_code || '). Promotional benefit only.', 'loyalty');

    return jsonb_build_object(
        'id', v_red_id, 'redemption_code', v_code, 'reward_title', v_reward.title,
        'points_used', v_reward.points_required, 'benefit_value_inr', least(v_reward.benefit_value_inr, v_cfg.max_discount_per_bill),
        'balance_after', v_new_bal, 'status', 'confirmed'
    );
end;
$$;

-- Atomic RPC: Manual Admin Points Adjustment with Mandatory Reason
create or replace function public.adjust_loyalty_points_atomic(
    p_farmer_id uuid,
    p_points_delta integer,
    p_reason text,
    p_staff_id uuid,
    p_idempotency_key text default null
) returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_farmer public.farmers%rowtype;
    v_new_bal integer;
begin
    if coalesce(p_points_delta, 0) = 0 then
        raise exception 'Points adjustment cannot be zero';
    end if;
    if length(trim(coalesce(p_reason, ''))) < 3 then
        raise exception 'A reason is required for manual points adjustment';
    end if;

    select * into v_farmer from public.farmers where id = p_farmer_id for update;
    if not found then
        raise exception 'Farmer not found';
    end if;
    v_new_bal := greatest(v_farmer.points_balance + p_points_delta, 0);

    insert into public.loyalty_ledger (
        farmer_id, txn_type, points_delta, balance_after,
        description, idempotency_key, authorized_by
    ) values (
        p_farmer_id, 'manual_adjust', p_points_delta, v_new_bal,
        'Admin Adjustment: ' || trim(p_reason),
        nullif(trim(coalesce(p_idempotency_key, '')), ''), p_staff_id
    );

    update public.farmers set
        points_balance = v_new_bal,
        total_points_earned = case when p_points_delta > 0 then total_points_earned + p_points_delta else total_points_earned end,
        updated_at = now()
    where id = p_farmer_id;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values ('master_admin', p_staff_id, 'LOYALTY_POINTS_ADJUST', 'farmer', p_farmer_id,
            jsonb_build_object('delta', p_points_delta, 'reason', trim(p_reason), 'new_balance', v_new_bal));

    insert into public.notifications (farmer_id, title, message, category)
    values (p_farmer_id, 'Reward Points Updated', 'Your reward balance was adjusted by ' || p_points_delta || ' pts. Reason: ' || trim(p_reason), 'loyalty');

    return jsonb_build_object('farmer_id', p_farmer_id, 'points_delta', p_points_delta, 'balance_after', v_new_bal);
end;
$$;

-- Row Level Security for Phase 6 tables (service-role backend only; farmers access strictly via scoped JWT API)
alter table public.loyalty_settings enable row level security;
alter table public.loyalty_ledger enable row level security;
alter table public.reward_catalog enable row level security;
alter table public.reward_redemptions enable row level security;
alter table public.farmer_referrals enable row level security;
alter table public.farmer_offers enable row level security;
alter table public.offer_redemptions enable row level security;

drop policy if exists "deny_all_loyalty_settings" on public.loyalty_settings;
create policy "deny_all_loyalty_settings" on public.loyalty_settings for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_loyalty_ledger" on public.loyalty_ledger;
create policy "deny_all_loyalty_ledger" on public.loyalty_ledger for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_reward_catalog" on public.reward_catalog;
create policy "deny_all_reward_catalog" on public.reward_catalog for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_reward_redemptions" on public.reward_redemptions;
create policy "deny_all_reward_redemptions" on public.reward_redemptions for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_farmer_referrals" on public.farmer_referrals;
create policy "deny_all_farmer_referrals" on public.farmer_referrals for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_farmer_offers" on public.farmer_offers;
create policy "deny_all_farmer_offers" on public.farmer_offers for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_offer_redemptions" on public.offer_redemptions;
create policy "deny_all_offer_redemptions" on public.offer_redemptions for all to anon, authenticated using (false) with check (false);

-- ═══════════════════════════════════════════════════════════════════════════
-- PHASE 8: MASTER ADMIN CONTROL, MULTI-BRANCH, RBAC, AUDIT LOG & BACKUPS
-- ═══════════════════════════════════════════════════════════════════════════

-- 1. Extend staff_role enum safely for Branch Manager (and preserve existing roles)
do $$
begin
    alter type public.staff_role add value if not exists 'branch_manager';
    alter type public.staff_role add value if not exists 'collection_staff';
    alter type public.staff_role add value if not exists 'stock_manager';
exception when duplicate_object then null;
end $$;

-- 2. Optional Multi-Branch Shops table (existing single-branch workflow continues unchanged)
create table if not exists public.branches (
    id uuid primary key default gen_random_uuid(),
    branch_code text not null unique,
    branch_name text not null,
    address text not null default '',
    mobile_number text not null default '',
    district text not null default '',
    gstin text,
    state_code text not null default '',
    manager_id uuid references public.staff_users(id),
    is_active boolean not null default true,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index if not exists idx_branches_active on public.branches (is_active);

-- 3. Staff RBAC, Branch Assignment, Token Version (for instant revocation/password reset) & Activity
alter table public.staff_users
    add column if not exists branch_id uuid references public.branches(id),
    add column if not exists permissions jsonb not null default '{}'::jsonb,
    add column if not exists token_version integer not null default 1,
    add column if not exists last_login_at timestamptz,
    add column if not exists suspended_reason text not null default '',
    add column if not exists password_reset_at timestamptz;

-- 4. Optional nullable branch_id on operational tables (preserves all existing single-branch records)
alter table public.bills
    add column if not exists branch_id uuid references public.branches(id);
alter table public.payments
    add column if not exists branch_id uuid references public.branches(id);
alter table public.cash_book_entries
    add column if not exists branch_id uuid references public.branches(id);
alter table public.purchase_entries
    add column if not exists branch_id uuid references public.branches(id);
alter table public.suppliers
    add column if not exists branch_id uuid references public.branches(id);
alter table public.product_batches
    add column if not exists branch_id uuid references public.branches(id);
alter table public.field_visit_requests
    add column if not exists branch_id uuid references public.branches(id);

-- Performance indexes for Master Admin analytics, pagination & branch filtering
create index if not exists idx_bills_date_branch on public.bills (bill_date desc, branch_id);
create index if not exists idx_payments_date_branch on public.payments (payment_date desc, branch_id);
create index if not exists idx_farmers_created_active on public.farmers (created_at desc, is_active);
create index if not exists idx_visits_status_date on public.field_visit_requests (status, created_at desc);
create index if not exists idx_batches_expiry_product on public.product_batches (expiry_date, product_id);

-- 5. Enhance immutable audit_logs (never silently delete or mutate financial/admin history)
alter table public.audit_logs
    add column if not exists reason text not null default '',
    add column if not exists branch_id uuid references public.branches(id),
    add column if not exists ip_address text not null default '';

create index if not exists idx_audit_logs_created_action on public.audit_logs (created_at desc, action);
create index if not exists idx_audit_logs_actor on public.audit_logs (actor_id, created_at desc);

create or replace function public.prevent_audit_log_mutation()
returns trigger language plpgsql set search_path = public as $$
begin
    raise exception 'audit_logs is append-only and cannot be modified or deleted';
end;
$$;

drop trigger if exists trg_immutable_audit_logs on public.audit_logs;
create trigger trg_immutable_audit_logs
before update or delete on public.audit_logs
for each row execute function public.prevent_audit_log_mutation();

-- 6. Backup History table (tracks every backend-generated Master Admin export)
create table if not exists public.backup_logs (
    id uuid primary key default gen_random_uuid(),
    export_type text not null check (export_type in (
        'full_backup', 'farmers', 'bills', 'payments',
        'ledger', 'inventory', 'suppliers', 'field_visits', 'audit_logs'
    )),
    format text not null default 'json' check (format in ('json', 'csv')),
    record_count integer not null default 0,
    byte_size integer not null default 0,
    sha256_checksum text not null default '',
    requested_by uuid references public.staff_users(id),
    notes text not null default '',
    created_at timestamptz not null default now()
);
create index if not exists idx_backup_logs_created on public.backup_logs (created_at desc);

create or replace function public.prevent_backup_log_mutation()
returns trigger language plpgsql set search_path = public as $$
begin
    raise exception 'backup_logs is append-only';
end;
$$;

drop trigger if exists trg_immutable_backup_logs on public.backup_logs;
create trigger trg_immutable_backup_logs
before update or delete on public.backup_logs
for each row execute function public.prevent_backup_log_mutation();

-- 7. Centralized Admin Settings (extend existing business_settings singleton)
alter table public.business_settings
    add column if not exists logo_url text,
    add column if not exists default_language text not null default 'en' check (default_language in ('en', 'ta')),
    add column if not exists invoice_prefix text not null default 'SKAS-INV-',
    add column if not exists receipt_prefix text not null default 'SKAS-RCP-',
    add column if not exists farmer_id_prefix text not null default 'SKAS-F',
    add column if not exists credit_default_limit numeric(12,2) not null default 0 check (credit_default_limit >= 0),
    add column if not exists credit_default_due_days integer not null default 30 check (credit_default_due_days >= 0),
    add column if not exists notifications_enabled boolean not null default true,
    add column if not exists stock_alert_default integer not null default 10 check (stock_alert_default >= 0),
    add column if not exists multi_branch_enabled boolean not null default false,
    add column if not exists backup_retention_days integer not null default 30 check (backup_retention_days >= 1);

-- 8. Row Level Security on new Phase 8 tables (backend service-role only; strict zero-trust)
alter table public.branches enable row level security;
alter table public.backup_logs enable row level security;

drop policy if exists "deny_all_branches" on public.branches;
create policy "deny_all_branches" on public.branches for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_backup_logs" on public.backup_logs;
create policy "deny_all_backup_logs" on public.backup_logs for all to anon, authenticated using (false) with check (false);

-- ═══════════════════════════════════════════════════════════════════════════
-- PHASE 9: FARMER SELF-SERVICE PORTAL (QR ID, BILL VERIFY, CERTIFICATES & WA)
-- ═══════════════════════════════════════════════════════════════════════════

create sequence if not exists public.certificate_ref_seq start 1001;

-- 1. Opaque Farmer QR Digital ID tokens (NEVER encodes PII, passwords, OTPs, or ledger)
create table if not exists public.farmer_qr_tokens (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid not null references public.farmers(id),
    token_value text not null unique,
    token_hash text not null unique,
    status text not null default 'active' check (status in ('active', 'revoked')),
    issued_by uuid references public.staff_users(id),
    revoked_by uuid references public.staff_users(id),
    revoke_reason text not null default '',
    created_at timestamptz not null default now(),
    revoked_at timestamptz
);
create index if not exists idx_farmer_qr_farmer_status on public.farmer_qr_tokens (farmer_id, status);

-- 2. Unique Bill Verification QR tokens (public check exposes strictly limited invoice validity only)
create table if not exists public.bill_verification_tokens (
    id uuid primary key default gen_random_uuid(),
    bill_id uuid not null unique references public.bills(id),
    verification_code text not null unique,
    token_hash text not null unique,
    is_active boolean not null default true,
    scan_count integer not null default 0,
    last_scanned_at timestamptz,
    created_at timestamptz not null default now()
);
create index if not exists idx_bill_verify_code on public.bill_verification_tokens (verification_code);

-- 3. Account Balance Certificates (generated strictly from actual ledger records)
create table if not exists public.account_certificates (
    id uuid primary key default gen_random_uuid(),
    certificate_ref text not null unique,
    farmer_id uuid not null references public.farmers(id),
    period_from date,
    period_to date not null default current_date,
    as_of_date date not null default current_date,
    opening_balance numeric(12,2) not null default 0,
    total_purchases numeric(12,2) not null default 0,
    total_payments numeric(12,2) not null default 0,
    closing_balance numeric(12,2) not null default 0,
    status text not null default 'pending' check (status in ('pending', 'approved', 'rejected')),
    requested_by_role text not null default 'farmer',
    approved_by uuid references public.staff_users(id),
    approval_notes text not null default '',
    created_at timestamptz not null default now(),
    approved_at timestamptz
);
create index if not exists idx_certificates_farmer on public.account_certificates (farmer_id, created_at desc);

-- 4. Append-only Certificate Approval History
create table if not exists public.certificate_approval_history (
    id uuid primary key default gen_random_uuid(),
    certificate_id uuid not null references public.account_certificates(id),
    action text not null check (action in ('requested', 'approved', 'rejected', 'downloaded')),
    actor_role text not null,
    actor_id uuid,
    notes text not null default '',
    created_at timestamptz not null default now()
);

-- 5. Append-only QR & Passbook Access Audit Logs
create table if not exists public.qr_access_audit_logs (
    id uuid primary key default gen_random_uuid(),
    qr_type text not null check (qr_type in ('farmer_id', 'bill_verify', 'passbook', 'certificate')),
    target_id uuid,
    actor_role text not null,
    actor_id uuid,
    result text not null check (result in ('success', 'revoked', 'not_found', 'unauthorized', 'regenerated')),
    details jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now()
);
create index if not exists idx_qr_audit_created on public.qr_access_audit_logs (created_at desc);

create or replace function public.prevent_phase9_audit_mutation()
returns trigger language plpgsql set search_path = public as $$
begin
    raise exception 'This audit history table is append-only';
end;
$$;

drop trigger if exists trg_immutable_cert_history on public.certificate_approval_history;
create trigger trg_immutable_cert_history
before update or delete on public.certificate_approval_history
for each row execute function public.prevent_phase9_audit_mutation();

drop trigger if exists trg_immutable_qr_audit on public.qr_access_audit_logs;
create trigger trg_immutable_qr_audit
before update or delete on public.qr_access_audit_logs
for each row execute function public.prevent_phase9_audit_mutation();

-- 6. Extend business_settings for WhatsApp Support & Certificate Signatory Details
alter table public.business_settings
    add column if not exists whatsapp_support_number text not null default '',
    add column if not exists whatsapp_support_message text not null default 'Hello Sri Kumaran Agro Service, I need assistance with my farmer account. My Farmer ID is {FARMER_ID}.',
    add column if not exists whatsapp_support_hours text not null default 'Mon–Sat, 8:00 AM – 8:00 PM',
    add column if not exists whatsapp_include_farmer_id boolean not null default true,
    add column if not exists certificate_signatory_name text not null default 'Authorized Signatory',
    add column if not exists certificate_signatory_title text not null default 'Sri Kumaran Agro Service',
    add column if not exists certificate_require_approval boolean not null default true;

-- 7. Row Level Security on Phase 9 tables (service-role backend only; zero-trust)
alter table public.farmer_qr_tokens enable row level security;
alter table public.bill_verification_tokens enable row level security;
alter table public.account_certificates enable row level security;
alter table public.certificate_approval_history enable row level security;
alter table public.qr_access_audit_logs enable row level security;

drop policy if exists "deny_all_farmer_qr_tokens" on public.farmer_qr_tokens;
create policy "deny_all_farmer_qr_tokens" on public.farmer_qr_tokens for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_bill_verify_tokens" on public.bill_verification_tokens;
create policy "deny_all_bill_verify_tokens" on public.bill_verification_tokens for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_account_certificates" on public.account_certificates;
create policy "deny_all_account_certificates" on public.account_certificates for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_cert_history" on public.certificate_approval_history;
create policy "deny_all_cert_history" on public.certificate_approval_history for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_qr_audit_logs" on public.qr_access_audit_logs;
create policy "deny_all_qr_audit_logs" on public.qr_access_audit_logs for all to anon, authenticated using (false) with check (false);






-- ═══════════════════════════════════════════════════════════════════════════
-- PHASE 11: MOBILE PWA, OFFLINE BILL SYNC, PUSH NOTIFICATIONS & PAYMENT INTENTS
-- (Supabase PostgreSQL ONLY — zero Firebase/Firestore dependency)
-- ═══════════════════════════════════════════════════════════════════════════

-- 1. Notification deduplication key (prevents duplicate alerts for the same event)
alter table public.notifications
    add column if not exists dedup_key text,
    add column if not exists event_type text not null default 'general';
create unique index if not exists idx_notifications_dedup_key
    on public.notifications (dedup_key)
    where dedup_key is not null;

-- 2. Farmer configurable notification preferences (transactional alerts stay always on)
create table if not exists public.farmer_notification_preferences (
    farmer_id uuid primary key references public.farmers(id) on delete cascade,
    promotional_enabled boolean not null default true,
    advisory_enabled boolean not null default true,
    offers_enabled boolean not null default true,
    statement_alerts_enabled boolean not null default true,
    updated_at timestamptz not null default now()
);

-- 3. Push notification subscriptions (Web Push VAPID / device registration; NO Firebase)
create table if not exists public.push_subscriptions (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid references public.farmers(id) on delete cascade,
    staff_id uuid references public.staff_users(id) on delete cascade,
    channel text not null check (channel in ('web_push', 'android_local_sync')),
    endpoint text not null unique,
    p256dh text not null default '',
    auth_key text not null default '',
    device_label text not null default '',
    is_active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index if not exists idx_push_subs_farmer on public.push_subscriptions (farmer_id, is_active);

-- 4. Offline Staff Bill Draft Sync Queue (strict idempotency prevents duplicate invoices)
create table if not exists public.offline_bill_sync_queue (
    id uuid primary key default gen_random_uuid(),
    idempotency_key text not null unique,
    staff_id uuid not null references public.staff_users(id),
    farmer_id uuid not null references public.farmers(id),
    sync_status text not null check (sync_status in ('synced', 'rejected')),
    bill_id uuid references public.bills(id),
    bill_number text not null default '',
    payload jsonb not null default '{}'::jsonb,
    error_message text not null default '',
    created_offline_at timestamptz,
    synced_at timestamptz not null default now()
);
create index if not exists idx_offline_sync_staff on public.offline_bill_sync_queue (staff_id, synced_at desc);

-- 5. Farmer Payment Intents (NO fake payment verification — stays pending until verified by webhook or authorized staff)
create sequence if not exists public.payment_intent_seq start 5001;
create table if not exists public.payment_intents (
    id uuid primary key default gen_random_uuid(),
    intent_ref text not null unique,
    farmer_id uuid not null references public.farmers(id),
    amount numeric(12,2) not null check (amount > 0),
    payment_mode text not null check (payment_mode in ('upi', 'bank_transfer', 'shop_cash', 'gateway')),
    utr_reference text not null default '',
    status text not null default 'pending_verification' check (status in ('pending_verification', 'verified', 'rejected', 'expired')),
    notes text not null default '',
    verified_by uuid references public.staff_users(id),
    verified_at timestamptz,
    created_at timestamptz not null default now()
);
create index if not exists idx_payment_intents_farmer on public.payment_intents (farmer_id, created_at desc);

-- 6. Zero-trust RLS (accessed strictly through service-role backend APIs)
alter table public.farmer_notification_preferences enable row level security;
alter table public.push_subscriptions enable row level security;
alter table public.offline_bill_sync_queue enable row level security;
alter table public.payment_intents enable row level security;

drop policy if exists "deny_all_farmer_notif_prefs" on public.farmer_notification_preferences;
create policy "deny_all_farmer_notif_prefs" on public.farmer_notification_preferences for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_push_subscriptions" on public.push_subscriptions;
create policy "deny_all_push_subscriptions" on public.push_subscriptions for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_offline_bill_sync_queue" on public.offline_bill_sync_queue;
create policy "deny_all_offline_bill_sync_queue" on public.offline_bill_sync_queue for all to anon, authenticated using (false) with check (false);
drop policy if exists "deny_all_payment_intents" on public.payment_intents;
create policy "deny_all_payment_intents" on public.payment_intents for all to anon, authenticated using (false) with check (false);

-- ═════════════════════════════════════════════════════════════════════════════
-- PHASE 20 — SECURE ADMIN AUTH HARDENING (Password Change, Lockout & Reset)
-- Strictly Supabase PostgreSQL only. Zero Firebase / Firestore.
-- ═════════════════════════════════════════════════════════════════════════════

alter table public.staff_users
  add column if not exists must_change_password boolean not null default false,
  add column if not exists failed_login_attempts integer not null default 0,
  add column if not exists locked_until timestamptz,
  add column if not exists password_changed_at timestamptz,
  add column if not exists mfa_enabled boolean not null default false;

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

alter table public.admin_password_resets enable row level security;
drop policy if exists "deny_all_admin_password_resets" on public.admin_password_resets;
create policy "deny_all_admin_password_resets"
  on public.admin_password_resets
  for all to anon, authenticated
  using (false) with check (false);


-- ============================================================================
-- REPAIR ADDENDUM A — staff_users Column Parity & Nullable mobile_number
-- (Fixes ERROR: 42P01 & avoids provisioning collisions when mobile is blank)
-- ============================================================================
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

alter table public.staff_users alter column mobile_number drop not null;

create unique index if not exists uidx_staff_users_email_lower
    on public.staff_users (lower(email));
create unique index if not exists uidx_staff_users_mobile_nonempty
    on public.staff_users (mobile_number)
    where mobile_number is not null and mobile_number <> '';
create index if not exists idx_staff_users_role_active
    on public.staff_users (role, is_active);

-- Ensure public.farmers.token_version & audit_logs metadata columns exist
alter table public.farmers
    add column if not exists token_version integer not null default 1;

alter table public.audit_logs
    add column if not exists reason text not null default '',
    add column if not exists branch_id uuid,
    add column if not exists ip_address text not null default '';

-- Ensure shared updated_at trigger function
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

drop trigger if exists trg_staff_users_updated_at on public.staff_users;
create trigger trg_staff_users_updated_at
    before update on public.staff_users
    for each row execute function public.set_updated_at();

drop trigger if exists trg_farmers_updated_at on public.farmers;
create trigger trg_farmers_updated_at
    before update on public.farmers
    for each row execute function public.set_updated_at();

drop trigger if exists trg_products_updated_at on public.products;
create trigger trg_products_updated_at
    before update on public.products
    for each row execute function public.set_updated_at();

drop trigger if exists trg_field_visit_requests_updated_at on public.field_visit_requests;
create trigger trg_field_visit_requests_updated_at
    before update on public.field_visit_requests
    for each row execute function public.set_updated_at();

drop trigger if exists trg_branches_updated_at on public.branches;
create trigger trg_branches_updated_at
    before update on public.branches
    for each row execute function public.set_updated_at();

drop trigger if exists trg_suppliers_updated_at on public.suppliers;
create trigger trg_suppliers_updated_at
    before update on public.suppliers
    for each row execute function public.set_updated_at();

drop trigger if exists trg_product_batches_updated_at on public.product_batches;
create trigger trg_product_batches_updated_at
    before update on public.product_batches
    for each row execute function public.set_updated_at();

drop trigger if exists trg_purchase_entries_updated_at on public.purchase_entries;
create trigger trg_purchase_entries_updated_at
    before update on public.purchase_entries
    for each row execute function public.set_updated_at();

drop trigger if exists trg_whatsapp_message_logs_updated_at on public.whatsapp_message_logs;
create trigger trg_whatsapp_message_logs_updated_at
    before update on public.whatsapp_message_logs
    for each row execute function public.set_updated_at();

drop trigger if exists trg_payment_reminder_settings_updated_at on public.payment_reminder_settings;
create trigger trg_payment_reminder_settings_updated_at
    before update on public.payment_reminder_settings
    for each row execute function public.set_updated_at();

drop trigger if exists trg_shop_inventory_settings_updated_at on public.shop_inventory_settings;
create trigger trg_shop_inventory_settings_updated_at
    before update on public.shop_inventory_settings
    for each row execute function public.set_updated_at();

drop trigger if exists trg_business_settings_updated_at on public.business_settings;
create trigger trg_business_settings_updated_at
    before update on public.business_settings
    for each row execute function public.set_updated_at();

drop trigger if exists trg_daily_shop_closings_updated_at on public.daily_shop_closings;
create trigger trg_daily_shop_closings_updated_at
    before update on public.daily_shop_closings
    for each row execute function public.set_updated_at();

drop trigger if exists trg_loyalty_settings_updated_at on public.loyalty_settings;
create trigger trg_loyalty_settings_updated_at
    before update on public.loyalty_settings
    for each row execute function public.set_updated_at();

drop trigger if exists trg_farmer_referrals_updated_at on public.farmer_referrals;
create trigger trg_farmer_referrals_updated_at
    before update on public.farmer_referrals
    for each row execute function public.set_updated_at();

drop trigger if exists trg_farmer_offers_updated_at on public.farmer_offers;
create trigger trg_farmer_offers_updated_at
    before update on public.farmer_offers
    for each row execute function public.set_updated_at();

drop trigger if exists trg_farmer_notification_preferences_updated_at on public.farmer_notification_preferences;
create trigger trg_farmer_notification_preferences_updated_at
    before update on public.farmer_notification_preferences
    for each row execute function public.set_updated_at();

drop trigger if exists trg_push_subscriptions_updated_at on public.push_subscriptions;
create trigger trg_push_subscriptions_updated_at
    before update on public.push_subscriptions
    for each row execute function public.set_updated_at();

-- Additional performance indexes
create index if not exists idx_bills_farmer_date on public.bills (farmer_id, bill_date desc);
create index if not exists idx_bills_status_due on public.bills (status, due_date) where balance_due > 0;
create index if not exists idx_bill_items_bill_id on public.bill_items (bill_id);
create index if not exists idx_payments_farmer_date on public.payments (farmer_id, payment_date desc);
create index if not exists idx_payment_allocations_bill_id on public.payment_allocations (bill_id);
create index if not exists idx_payment_allocations_payment_id on public.payment_allocations (payment_id);
create index if not exists idx_field_visits_farmer_created on public.field_visit_requests (farmer_id, created_at desc);
create index if not exists idx_field_visit_reports_request_id on public.field_visit_reports (visit_request_id);
create index if not exists idx_audit_logs_entity_created on public.audit_logs (entity_type, entity_id, created_at desc);

-- ============================================================================
-- REPAIR ADDENDUM B — Missing Table: public.farmer_auth_identities (MiniMoth)
-- ============================================================================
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

drop trigger if exists trg_farmer_auth_identities_updated_at on public.farmer_auth_identities;
create trigger trg_farmer_auth_identities_updated_at
    before update on public.farmer_auth_identities
    for each row execute function public.set_updated_at();

alter table public.farmer_auth_identities enable row level security;
drop policy if exists "deny_all_farmer_auth_identities" on public.farmer_auth_identities;
create policy "deny_all_farmer_auth_identities"
    on public.farmer_auth_identities
    for all to anon, authenticated
    using (false) with check (false);

-- ============================================================================
-- REPAIR ADDENDUM C — Missing Table: public.role_permissions (Admin RBAC Matrix)
-- ============================================================================
create table if not exists public.role_permissions (
    role public.staff_role not null,
    permission_key text not null,
    description text not null default '',
    is_allowed boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    primary key (role, permission_key)
);

drop trigger if exists trg_role_permissions_updated_at on public.role_permissions;
create trigger trg_role_permissions_updated_at
    before update on public.role_permissions
    for each row execute function public.set_updated_at();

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

    begin
        insert into public.role_permissions (role, permission_key, description, is_allowed) values
            ('branch_manager', 'farmers:manage', 'Manage farmers in assigned branch', true),
            ('branch_manager', 'bills:create', 'Create bills in assigned branch', true),
            ('branch_manager', 'payments:record', 'Record payments in assigned branch', true),
            ('branch_manager', 'reports:view', 'View branch reports and staff performance', true),
            ('stock_manager', 'inventory:manage', 'Manage stock, batches, suppliers, and purchases', true),
            ('collection_staff', 'payments:record', 'Record field payment collections', true),
            ('collection_staff', 'farmers:view', 'View overdue farmer balances', true)
        on conflict (role, permission_key) do nothing;
    exception when invalid_text_representation or sqlstate '55P04' then
        raise notice 'Extended staff_role values were added in this session; re-run the role_permissions seed block once if needed.';
    end;
end $$;

alter table public.role_permissions enable row level security;
drop policy if exists "deny_all_role_permissions" on public.role_permissions;
create policy "deny_all_role_permissions"
    on public.role_permissions
    for all to anon, authenticated
    using (false) with check (false);

-- ============================================================================
-- REPAIR ADDENDUM D — Missing Ledger Hardening RPCs & Duplicate Guards
-- ============================================================================
create unique index if not exists uidx_ledger_bill_debit
    on public.account_ledger (bill_id)
    where entry_type = 'debit' and bill_id is not null;
create unique index if not exists uidx_ledger_payment_credit
    on public.account_ledger (payment_id)
    where entry_type = 'credit' and payment_id is not null;
create unique index if not exists uidx_ledger_single_reversal
    on public.account_ledger (reverses_entry_id)
    where entry_type = 'reversal' and reverses_entry_id is not null;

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
as $$
    select
        f.id,
        f.opening_balance,
        coalesce(sum(l.debit_amount), 0)::numeric(12,2),
        coalesce(sum(l.credit_amount), 0)::numeric(12,2),
        (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0))::numeric(12,2),
        f.outstanding_balance,
        (f.outstanding_balance - (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0)))::numeric(12,2)
    from public.farmers f
    left join public.account_ledger l on l.farmer_id = f.id
    where f.id = p_farmer_id
    group by f.id, f.opening_balance, f.outstanding_balance;
$$;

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
as $$
declare
    v_opening numeric(12,2) := 0;
    v_closing numeric(12,2) := 0;
begin
    select f.opening_balance into v_opening
    from public.farmers f where f.id = p_farmer_id;
    if not found then
        raise exception 'Farmer not found';
    end if;

    if p_from is not null then
        select v_opening + coalesce(sum(l.debit_amount - l.credit_amount), 0)
        into v_opening
        from public.account_ledger l
        where l.farmer_id = p_farmer_id and l.txn_date < p_from;
    end if;

    select v_opening + coalesce(sum(l.debit_amount - l.credit_amount), 0)
    into v_closing
    from public.account_ledger l
    where l.farmer_id = p_farmer_id
      and (p_from is null or l.txn_date >= p_from)
      and (p_to is null or l.txn_date <= p_to);

    return query
    select
        l.id, l.txn_date, l.entry_type, l.reference_number,
        l.bill_id, l.payment_id, l.description, l.debit_amount, l.credit_amount,
        (v_opening + sum(l.debit_amount - l.credit_amount) over (order by l.txn_date asc, l.created_at asc, l.id asc))::numeric(12,2),
        v_opening::numeric(12,2),
        v_closing::numeric(12,2)
    from public.account_ledger l
    where l.farmer_id = p_farmer_id
      and (p_from is null or l.txn_date >= p_from)
      and (p_to is null or l.txn_date <= p_to)
    order by l.txn_date asc, l.created_at asc, l.id asc;
end;
$$;

create or replace function public.reverse_ledger_entry_atomic(
    p_entry_id uuid,
    p_staff_id uuid,
    p_reason text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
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

    select id into v_existing from public.account_ledger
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

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values (
        'master_admin', p_staff_id, 'REVERSE_LEDGER_ENTRY', 'account_ledger', v_rev_id,
        jsonb_build_object('reverses_entry_id', v_orig.id, 'reference_number', v_rev_no, 'reason', trim(p_reason), 'balance_after', v_new_balance)
    );

    return jsonb_build_object('reversal_entry_id', v_rev_id, 'reference_number', v_rev_no, 'balance_after', v_new_balance);
end;
$$;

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
as $$
    select
        f.id, f.farmer_code, f.full_name, f.outstanding_balance,
        (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0))::numeric(12,2),
        (f.outstanding_balance - (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0)))::numeric(12,2)
    from public.farmers f
    left join public.account_ledger l on l.farmer_id = f.id
    group by f.id, f.farmer_code, f.full_name, f.opening_balance, f.outstanding_balance
    order by abs(f.outstanding_balance - (f.opening_balance + coalesce(sum(l.debit_amount), 0) - coalesce(sum(l.credit_amount), 0))) desc;
$$;

-- ============================================================================
-- REPAIR ADDENDUM E — Strict Least-Privilege Privileges (service_role Backend)
-- ============================================================================
revoke all on all tables in schema public from anon, authenticated;
grant select on public.products to anon, authenticated;
grant select on
    public.farmers, public.bills, public.bill_items,
    public.payments, public.payment_allocations, public.account_ledger,
    public.field_visit_requests, public.field_visit_reports,
    public.notifications, public.whatsapp_message_logs
to authenticated;

grant select, insert, update, delete on all tables in schema public to service_role;
grant usage, select on all sequences in schema public to service_role;

-- Revoke ALL 19 SECURITY DEFINER financial/operational RPCs from public/anon/authenticated
revoke execute on function public.create_bill_atomic(uuid, uuid, jsonb, numeric, text, text) from public, anon, authenticated;
revoke execute on function public.create_bill_with_stock_atomic(uuid, uuid, jsonb, numeric, text, text, boolean) from public, anon, authenticated;
revoke execute on function public.create_pos_bill_atomic(uuid, uuid, jsonb, numeric, text, text, boolean, text, boolean) from public, anon, authenticated;
revoke execute on function public.cancel_bill_reverse_stock_atomic(uuid, uuid, text) from public, anon, authenticated;
revoke execute on function public.record_payment_atomic(uuid, uuid, uuid[], numeric, text, text, text) from public, anon, authenticated;
revoke execute on function public.calculate_farmer_balance(uuid) from public, anon, authenticated;
revoke execute on function public.get_farmer_account_statement(uuid, timestamptz, timestamptz) from public, anon, authenticated;
revoke execute on function public.reverse_ledger_entry_atomic(uuid, uuid, text) from public, anon, authenticated;
revoke execute on function public.reconcile_farmer_balances() from public, anon, authenticated;
revoke execute on function public.confirm_purchase_entry_atomic(uuid, uuid) from public, anon, authenticated;
revoke execute on function public.record_supplier_payment_atomic(uuid, uuid, numeric, text, text, text, uuid) from public, anon, authenticated;
revoke execute on function public.adjust_stock_atomic(uuid, uuid, numeric, text, uuid, text, boolean) from public, anon, authenticated;
revoke execute on function public.transfer_stock_atomic(uuid, uuid, numeric, text, text, text, uuid, text) from public, anon, authenticated;
revoke execute on function public.record_cash_book_entry_atomic(date, text, text, numeric, text, uuid, text) from public, anon, authenticated;
revoke execute on function public.close_day_atomic(date, numeric, text, uuid) from public, anon, authenticated;
revoke execute on function public.award_bill_loyalty_points_atomic(uuid, uuid) from public, anon, authenticated;
revoke execute on function public.reverse_bill_loyalty_points_atomic(uuid, uuid, text) from public, anon, authenticated;
revoke execute on function public.redeem_reward_points_atomic(uuid, uuid, uuid, text) from public, anon, authenticated;
revoke execute on function public.adjust_loyalty_points_atomic(uuid, integer, text, uuid, text) from public, anon, authenticated;

-- Grant execution exclusively to the backend service_role
grant execute on function public.create_bill_atomic(uuid, uuid, jsonb, numeric, text, text) to service_role;
grant execute on function public.create_bill_with_stock_atomic(uuid, uuid, jsonb, numeric, text, text, boolean) to service_role;
grant execute on function public.create_pos_bill_atomic(uuid, uuid, jsonb, numeric, text, text, boolean, text, boolean) to service_role;
grant execute on function public.cancel_bill_reverse_stock_atomic(uuid, uuid, text) to service_role;
grant execute on function public.record_payment_atomic(uuid, uuid, uuid[], numeric, text, text, text) to service_role;
grant execute on function public.calculate_farmer_balance(uuid) to service_role;
grant execute on function public.get_farmer_account_statement(uuid, timestamptz, timestamptz) to service_role;
grant execute on function public.reverse_ledger_entry_atomic(uuid, uuid, text) to service_role;
grant execute on function public.reconcile_farmer_balances() to service_role;
grant execute on function public.confirm_purchase_entry_atomic(uuid, uuid) to service_role;
grant execute on function public.record_supplier_payment_atomic(uuid, uuid, numeric, text, text, text, uuid) to service_role;
grant execute on function public.adjust_stock_atomic(uuid, uuid, numeric, text, uuid, text, boolean) to service_role;
grant execute on function public.transfer_stock_atomic(uuid, uuid, numeric, text, text, text, uuid, text) to service_role;
grant execute on function public.record_cash_book_entry_atomic(date, text, text, numeric, text, uuid, text) to service_role;
grant execute on function public.close_day_atomic(date, numeric, text, uuid) to service_role;
grant execute on function public.award_bill_loyalty_points_atomic(uuid, uuid) to service_role;
grant execute on function public.reverse_bill_loyalty_points_atomic(uuid, uuid, text) to service_role;
grant execute on function public.redeem_reward_points_atomic(uuid, uuid, uuid, text) to service_role;
grant execute on function public.adjust_loyalty_points_atomic(uuid, integer, text, uuid, text) to service_role;

-- ============================================================================
-- SECTION 10 — NON-DESTRUCTIVE VALIDATION QUERIES (Run to verify completion)
-- ============================================================================
select
    t.table_name,
    c.relrowsecurity as rls_enabled,
    (select count(*) from pg_policies p where p.schemaname = 'public' and p.tablename = t.table_name) as policy_count
from information_schema.tables t
join pg_class c on c.relname = t.table_name
join pg_namespace n on n.oid = c.relnamespace and n.nspname = 'public'
where t.table_schema = 'public'
  and t.table_type = 'BASE TABLE'
order by t.table_name;

select proname as function_name, prosecdef as is_security_definer
from pg_proc p
join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public'
  and p.proname in (
    'adjust_loyalty_points_atomic',
    'adjust_stock_atomic',
    'award_bill_loyalty_points_atomic',
    'calculate_farmer_balance',
    'cancel_bill_reverse_stock_atomic',
    'close_day_atomic',
    'confirm_purchase_entry_atomic',
    'create_bill_atomic',
    'create_bill_with_stock_atomic',
    'create_pos_bill_atomic',
    'get_farmer_account_statement',
    'reconcile_farmer_balances',
    'record_cash_book_entry_atomic',
    'record_payment_atomic',
    'record_supplier_payment_atomic',
    'redeem_reward_points_atomic',
    'reverse_bill_loyalty_points_atomic',
    'reverse_ledger_entry_atomic',
    'transfer_stock_atomic'
  )
order by proname;
