-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — Complete Core PostgreSQL Schema (Supabase Ready)
--
-- How to run:
--   Supabase Dashboard → SQL Editor → New Query → Paste ALL → Run
--
-- Includes:
--   • Enum types (staff_role, bill_status, ledger_entry_type, payment_status,
--     credit_status, visit_status, visit_request_type)
--   • staff_users (all Phase 1–20 columns) + admin_password_resets + role_permissions
--   • farmers + otp_challenges + products
--   • bills + bill_items + payments + payment_allocations + account_ledger (immutable)
--   • field_visit_requests + field_visit_reports + notifications + audit_logs
--   • Foreign keys, checks, sequences, partial/composite indexes, updated_at triggers
--   • Atomic billing (create_bill_atomic), bill-wise payment allocation
--     (record_payment_atomic), balance calculation (calculate_farmer_balance),
--     statement (get_farmer_account_statement), ledger reversal, reconciliation
--   • Row Level Security (RLS) + least-privilege grants (anon/authenticated/service_role)
--
-- Safety guarantees:
--   • Strictly Supabase PostgreSQL ONLY. Zero Firebase/Firestore/MongoDB.
--   • Non-destructive & idempotent: never drops tables or deletes data.
--   • Zero hardcoded secrets or passwords.
-- ============================================================================

create extension if not exists "pgcrypto";

-- ── 1. ENUM TYPES (Idempotent, outside transaction block for PG compat) ──────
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
    create type public.credit_status as enum ('approved', 'limit_reached', 'over_limit', 'on_hold', 'disabled');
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

-- ── 2. SEQUENCES ─────────────────────────────────────────────────────────────
create sequence if not exists public.bill_number_seq start 1001;
create sequence if not exists public.receipt_number_seq start 1;
create sequence if not exists public.visit_request_seq start 1;

-- ── 3. SHARED updated_at TRIGGER FUNCTION ────────────────────────────────────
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

-- ── 4. STAFF USERS, PASSWORD RESETS & ADMIN RBAC ─────────────────────────────
create table if not exists public.staff_users (
    id uuid primary key default gen_random_uuid(),
    full_name text not null,
    email text not null unique,
    mobile_number text,
    role public.staff_role not null default 'field_officer',
    password_hash text not null,
    is_active boolean not null default true,
    monthly_collection_target numeric(12,2) not null default 0 check (monthly_collection_target >= 0),
    branch_id uuid,
    permissions jsonb not null default '{}'::jsonb,
    token_version integer not null default 1 check (token_version >= 1),
    last_login_at timestamptz,
    suspended_reason text not null default '',
    password_reset_at timestamptz,
    must_change_password boolean not null default false,
    failed_login_attempts integer not null default 0 check (failed_login_attempts >= 0),
    locked_until timestamptz,
    password_changed_at timestamptz,
    mfa_enabled boolean not null default false,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint staff_users_mobile_format_chk check (
        mobile_number is null
        or mobile_number = ''
        or mobile_number ~ '^[6-9][0-9]{9}$'
    )
);

-- Ensure Phase 3/8/20 columns exist on pre-existing staff_users tables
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

alter table public.staff_users
    alter column mobile_number drop not null;

create unique index if not exists uidx_staff_users_email_lower
    on public.staff_users (lower(email));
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

create table if not exists public.role_permissions (
    role public.staff_role not null,
    permission_key text not null,
    description text not null default '',
    is_allowed boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    primary key (role, permission_key)
);

-- ── 5. FARMERS & OTP CHALLENGES ──────────────────────────────────────────────
create table if not exists public.farmers (
    id uuid primary key default gen_random_uuid(),
    farmer_code text not null unique,
    full_name text not null,
    mobile_number text not null unique check (mobile_number ~ '^[6-9][0-9]{9}$'),
    village text not null default '',
    district text not null default '',
    credit_limit numeric(12,2) not null default 0 check (credit_limit >= 0),
    opening_balance numeric(12,2) not null default 0,
    total_purchase numeric(12,2) not null default 0,
    total_paid numeric(12,2) not null default 0,
    outstanding_balance numeric(12,2) not null default 0,
    credit_start_date date,
    credit_due_period_days integer not null default 30 check (credit_due_period_days >= 0),
    credit_status public.credit_status not null default 'approved',
    credit_admin_notes text not null default '',
    whatsapp_consent boolean not null default false,
    assigned_collector_id uuid references public.staff_users(id),
    is_approved boolean not null default true,
    is_active boolean not null default true,
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
alter table public.farmers
    add column if not exists credit_start_date date,
    add column if not exists credit_due_period_days integer not null default 30,
    add column if not exists credit_status public.credit_status not null default 'approved',
    add column if not exists credit_admin_notes text not null default '',
    add column if not exists whatsapp_consent boolean not null default false,
    add column if not exists assigned_collector_id uuid references public.staff_users(id);
create index if not exists idx_farmers_mobile_active
    on public.farmers (mobile_number)
    where is_active = true and is_approved = true;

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
create index if not exists idx_otp_mobile_created
    on public.otp_challenges (mobile_number, created_at desc);

-- ── 6. PRODUCTS ──────────────────────────────────────────────────────────────
create table if not exists public.products (
    id uuid primary key default gen_random_uuid(),
    name text not null,
    brand text not null default '',
    pack_size text not null default '',
    selling_price numeric(12,2) not null check (selling_price >= 0),
    purchase_cost numeric(12,2) check (purchase_cost is null or purchase_cost >= 0),
    gst_percent numeric(5,2) not null default 0 check (gst_percent >= 0 and gst_percent <= 28),
    gst_treatment text not null default 'exclusive',
    image_url text,
    is_active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- ── 7. BILLS & BILL ITEMS ────────────────────────────────────────────────────
create table if not exists public.bills (
    id uuid primary key default gen_random_uuid(),
    bill_number text not null unique,
    farmer_id uuid not null references public.farmers(id),
    bill_date timestamptz not null default now(),
    due_date date,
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
alter table public.bills
    add column if not exists due_date date;
create index if not exists idx_bills_farmer_date
    on public.bills (farmer_id, bill_date desc);
create index if not exists idx_bills_status_due
    on public.bills (status, due_date)
    where balance_due > 0;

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
create index if not exists idx_bill_items_bill_id
    on public.bill_items (bill_id);

-- ── 8. PAYMENTS & BILL-WISE ALLOCATIONS ──────────────────────────────────────
create table if not exists public.payments (
    id uuid primary key default gen_random_uuid(),
    receipt_number text not null unique,
    farmer_id uuid not null references public.farmers(id),
    payment_date timestamptz not null default now(),
    amount_paid numeric(12,2) not null check (amount_paid > 0),
    payment_mode text not null,
    reference_note text,
    balance_after numeric(12,2) not null,
    status public.payment_status not null default 'confirmed',
    idempotency_key text unique,
    confirmed_by uuid references public.staff_users(id),
    created_at timestamptz not null default now()
);
alter table public.payments
    add column if not exists idempotency_key text unique;
create index if not exists idx_payments_farmer_date
    on public.payments (farmer_id, payment_date desc);

create table if not exists public.payment_allocations (
    id uuid primary key default gen_random_uuid(),
    payment_id uuid not null references public.payments(id) on delete restrict,
    bill_id uuid not null references public.bills(id) on delete restrict,
    allocated_amount numeric(12,2) not null check (allocated_amount > 0),
    created_at timestamptz not null default now()
);
create index if not exists idx_payment_allocations_bill_id
    on public.payment_allocations (bill_id);
create index if not exists idx_payment_allocations_payment_id
    on public.payment_allocations (payment_id);

-- ── 9. IMMUTABLE CREDIT / DEBIT ACCOUNT LEDGER ───────────────────────────────
create table if not exists public.account_ledger (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid not null references public.farmers(id),
    txn_date timestamptz not null default now(),
    entry_type public.ledger_entry_type not null,
    reference_number text not null,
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
create index if not exists idx_ledger_farmer_date
    on public.account_ledger (farmer_id, txn_date asc, created_at asc);
create unique index if not exists uidx_ledger_bill_debit
    on public.account_ledger (bill_id)
    where entry_type = 'debit' and bill_id is not null;
create unique index if not exists uidx_ledger_payment_credit
    on public.account_ledger (payment_id)
    where entry_type = 'credit' and payment_id is not null;
create unique index if not exists uidx_ledger_single_reversal
    on public.account_ledger (reverses_entry_id)
    where entry_type = 'reversal' and reverses_entry_id is not null;

create or replace function public.prevent_ledger_mutation()
returns trigger
language plpgsql
set search_path = public
as $$
begin
    raise exception 'account_ledger is immutable; record a reversal or adjustment entry instead';
end;
$$;

drop trigger if exists trg_immutable_ledger on public.account_ledger;
create trigger trg_immutable_ledger
    before update or delete on public.account_ledger
    for each row execute function public.prevent_ledger_mutation();

-- ── 10. FIELD VISIT REQUESTS, REPORTS, NOTIFICATIONS & AUDIT LOGS ────────────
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
create index if not exists idx_field_visits_farmer_created
    on public.field_visit_requests (farmer_id, created_at desc);
create index if not exists idx_field_visits_status_preferred
    on public.field_visit_requests (status, preferred_visit_date);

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
create index if not exists idx_audit_logs_entity_created
    on public.audit_logs (entity_type, entity_id, created_at desc);

-- ── 11. OPTIONAL FK TO public.branches (Only if branches exists) ─────────────
do $$
begin
    if to_regclass('public.branches') is not null
       and not exists (
           select 1 from pg_constraint
           where conname = 'fk_staff_users_branch_id'
             and conrelid = 'public.staff_users'::regclass
       )
    then
        alter table public.staff_users
            add constraint fk_staff_users_branch_id
            foreign key (branch_id) references public.branches(id)
            on delete set null;
    end if;
end $$;

-- ── 12. UPDATED_AT TRIGGERS ──────────────────────────────────────────────────
drop trigger if exists trg_staff_users_updated_at on public.staff_users;
create trigger trg_staff_users_updated_at
    before update on public.staff_users
    for each row execute function public.set_updated_at();

drop trigger if exists trg_role_permissions_updated_at on public.role_permissions;
create trigger trg_role_permissions_updated_at
    before update on public.role_permissions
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

-- ── 13. SEED BASELINE RBAC PERMISSIONS (Safe for single-run SQL Editor) ──────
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

    -- Guard extended enum values in case SQL Editor runs all statements in one implicit txn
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
        raise notice 'Extended staff_role enum values were just added in this transaction; re-run this seed block once to insert branch_manager/stock_manager/collection_staff permissions.';
    end;
end $$;

-- ── 14. SECURE DATABASE FUNCTIONS (service_role backend only) ────────────────
create or replace function public.create_bill_atomic(
    p_farmer_id uuid,
    p_staff_id uuid,
    p_items jsonb,
    p_amount_paid numeric,
    p_payment_mode text,
    p_notes text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_farmer public.farmers%rowtype;
    v_bill_id uuid;
    v_bill_no text;
    v_payment_id uuid;
    v_receipt_no text;
    v_item jsonb;
    v_subtotal numeric(12,2) := 0;
    v_discount numeric(12,2) := 0;
    v_gst numeric(12,2) := 0;
    v_total numeric(12,2) := 0;
    v_paid numeric(12,2) := greatest(coalesce(p_amount_paid, 0), 0);
    v_balance_due numeric(12,2) := 0;
    v_status public.bill_status;
    v_running numeric(12,2);
begin
    select * into v_farmer from public.farmers where id = p_farmer_id for update;
    if not found then
        raise exception 'Farmer not found';
    end if;

    v_bill_no := 'SKAS-' || nextval('public.bill_number_seq');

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
            v_subtotal := v_subtotal + v_base;
            v_discount := v_discount + v_disc;
            v_gst := v_gst + v_line_gst;
        end;
    end loop;

    v_total := greatest(v_subtotal - v_discount, 0) + v_gst;
    v_paid := least(v_paid, v_total);
    v_balance_due := greatest(v_total - v_paid, 0);

    if v_balance_due = 0 then
        v_status := 'paid';
    elsif v_paid > 0 then
        v_status := 'partially_paid';
    else
        v_status := 'credit_outstanding';
    end if;

    insert into public.bills (
        bill_number, farmer_id, due_date, subtotal, total_discount, total_gst,
        total_amount, amount_paid, balance_due, status, notes, created_by
    ) values (
        v_bill_no, p_farmer_id,
        (current_date + coalesce(v_farmer.credit_due_period_days, 30)),
        v_subtotal, v_discount, v_gst,
        v_total, v_paid, v_balance_due, v_status, p_notes, p_staff_id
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
                v_item->>'product_name',
                coalesce(v_item->>'brand', ''),
                coalesce(v_item->>'pack_size', ''),
                v_qty, v_price, v_disc, v_gst_pct, v_line_gst, v_taxable + v_line_gst
            );
        end;
    end loop;

    v_running := v_farmer.outstanding_balance + v_total;
    insert into public.account_ledger (
        farmer_id, entry_type, reference_number, bill_id, description,
        debit_amount, credit_amount, running_balance, created_by
    ) values (
        p_farmer_id, 'debit', v_bill_no, v_bill_id,
        'Bill Purchase - ' || v_bill_no, v_total, 0, v_running, p_staff_id
    );

    if v_paid > 0 then
        v_receipt_no := 'SKAS-R' || lpad(nextval('public.receipt_number_seq')::text, 4, '0');
        v_running := greatest(v_running - v_paid, 0);

        insert into public.payments (
            receipt_number, farmer_id, amount_paid, payment_mode, balance_after,
            status, confirmed_by, reference_note
        ) values (
            v_receipt_no, p_farmer_id, v_paid, coalesce(p_payment_mode, 'cash'),
            v_running, 'confirmed', p_staff_id, 'Payment against ' || v_bill_no
        ) returning id into v_payment_id;

        insert into public.payment_allocations (payment_id, bill_id, allocated_amount)
        values (v_payment_id, v_bill_id, v_paid);

        insert into public.account_ledger (
            farmer_id, entry_type, reference_number, bill_id, payment_id, description,
            debit_amount, credit_amount, running_balance, created_by
        ) values (
            p_farmer_id, 'credit', v_receipt_no, v_bill_id, v_payment_id,
            'Payment Received (' || coalesce(p_payment_mode, 'cash') || ') - ' || v_receipt_no,
            0, v_paid, v_running, p_staff_id
        );
    end if;

    update public.farmers set
        total_purchase = total_purchase + v_total,
        total_paid = total_paid + v_paid,
        outstanding_balance = v_running,
        updated_at = now()
    where id = p_farmer_id;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values (
        'staff', p_staff_id, 'CREATE_BILL', 'bill', v_bill_id,
        jsonb_build_object('bill_number', v_bill_no, 'total', v_total, 'paid', v_paid)
    );

    return jsonb_build_object(
        'bill_id', v_bill_id,
        'bill_number', v_bill_no,
        'total_amount', v_total,
        'balance_due', v_balance_due
    );
end;
$$;

create or replace function public.record_payment_atomic(
    p_farmer_id uuid,
    p_staff_id uuid,
    p_bill_ids uuid[],
    p_amount_paid numeric,
    p_payment_mode text,
    p_reference_note text default null,
    p_idempotency_key text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_farmer public.farmers%rowtype;
    v_existing public.payments%rowtype;
    v_payment_id uuid;
    v_receipt_no text;
    v_pay_amount numeric(12,2) := coalesce(p_amount_paid, 0);
    v_remaining numeric(12,2) := coalesce(p_amount_paid, 0);
    v_bill public.bills%rowtype;
    v_alloc numeric(12,2);
    v_new_balance numeric(12,2);
    v_new_status public.bill_status;
    v_allocations jsonb := '[]'::jsonb;
begin
    if v_pay_amount <= 0 then
        raise exception 'Payment amount must be greater than zero';
    end if;

    if p_idempotency_key is not null and trim(p_idempotency_key) <> '' then
        select * into v_existing from public.payments where idempotency_key = trim(p_idempotency_key);
        if found then
            return jsonb_build_object(
                'payment_id', v_existing.id,
                'receipt_number', v_existing.receipt_number,
                'balance_after', v_existing.balance_after,
                'idempotent_replay', true
            );
        end if;
    end if;

    select * into v_farmer from public.farmers where id = p_farmer_id for update;
    if not found then
        raise exception 'Farmer not found';
    end if;

    v_receipt_no := 'SKAS-R' || lpad(nextval('public.receipt_number_seq')::text, 4, '0');
    v_new_balance := greatest(v_farmer.outstanding_balance - v_pay_amount, 0);

    insert into public.payments (
        receipt_number, farmer_id, amount_paid, payment_mode, reference_note,
        balance_after, status, idempotency_key, confirmed_by
    ) values (
        v_receipt_no, p_farmer_id, v_pay_amount, coalesce(nullif(trim(p_payment_mode), ''), 'cash'),
        coalesce(p_reference_note, ''), v_new_balance, 'confirmed',
        nullif(trim(coalesce(p_idempotency_key, '')), ''), p_staff_id
    ) returning id into v_payment_id;

    -- Allocate FIFO across selected bills (or all unpaid bills if p_bill_ids is empty/null)
    for v_bill in
        select * from public.bills
        where farmer_id = p_farmer_id
          and balance_due > 0
          and (p_bill_ids is null or array_length(p_bill_ids, 1) is null or id = any(p_bill_ids))
        order by bill_date asc, created_at asc
        for update
    loop
        exit when v_remaining <= 0;
        v_alloc := least(v_remaining, v_bill.balance_due);
        v_new_status := case when (v_bill.balance_due - v_alloc) <= 0 then 'paid'::public.bill_status else 'partially_paid'::public.bill_status end;

        update public.bills set
            amount_paid = amount_paid + v_alloc,
            balance_due = greatest(balance_due - v_alloc, 0),
            status = v_new_status
        where id = v_bill.id;

        insert into public.payment_allocations (payment_id, bill_id, allocated_amount)
        values (v_payment_id, v_bill.id, v_alloc);

        v_allocations := v_allocations || jsonb_build_object(
            'bill_id', v_bill.id,
            'bill_number', v_bill.bill_number,
            'allocated_amount', v_alloc
        );
        v_remaining := v_remaining - v_alloc;
    end loop;

    insert into public.account_ledger (
        farmer_id, entry_type, reference_number, payment_id, description,
        debit_amount, credit_amount, running_balance, created_by
    ) values (
        p_farmer_id, 'credit', v_receipt_no, v_payment_id,
        'Payment Received (' || coalesce(nullif(trim(p_payment_mode), ''), 'cash') || ') - ' || v_receipt_no,
        0, v_pay_amount, v_new_balance, p_staff_id
    );

    update public.farmers set
        total_paid = total_paid + v_pay_amount,
        outstanding_balance = v_new_balance,
        updated_at = now()
    where id = p_farmer_id;

    insert into public.audit_logs (actor_role, actor_id, action, entity_type, entity_id, details)
    values (
        'staff', p_staff_id, 'RECORD_PAYMENT', 'payment', v_payment_id,
        jsonb_build_object('receipt_number', v_receipt_no, 'amount_paid', v_pay_amount, 'allocations', v_allocations)
    );

    return jsonb_build_object(
        'payment_id', v_payment_id,
        'receipt_number', v_receipt_no,
        'balance_after', v_new_balance,
        'allocations', v_allocations
    );
end;
$$;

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

-- ── 15. ROW LEVEL SECURITY (RLS) & LEAST-PRIVILEGE GRANTS ────────────────────
alter table public.staff_users enable row level security;
alter table public.admin_password_resets enable row level security;
alter table public.role_permissions enable row level security;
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

-- Lock down sensitive backend-only tables
drop policy if exists "deny_all_staff" on public.staff_users;
create policy "deny_all_staff" on public.staff_users for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_admin_password_resets" on public.admin_password_resets;
create policy "deny_all_admin_password_resets" on public.admin_password_resets for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_role_permissions" on public.role_permissions;
create policy "deny_all_role_permissions" on public.role_permissions for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_otp" on public.otp_challenges;
create policy "deny_all_otp" on public.otp_challenges for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_audit" on public.audit_logs;
create policy "deny_all_audit" on public.audit_logs for all to anon, authenticated using (false) with check (false);

-- Farmers can read only their own records via JWT claim `farmer_id`
drop policy if exists "farmer_select_own" on public.farmers;
create policy "farmer_select_own" on public.farmers
    for select to authenticated using (id::text = auth.jwt() ->> 'farmer_id');

drop policy if exists "bills_select_own" on public.bills;
create policy "bills_select_own" on public.bills
    for select to authenticated using (farmer_id::text = auth.jwt() ->> 'farmer_id');

drop policy if exists "bill_items_select_own" on public.bill_items;
create policy "bill_items_select_own" on public.bill_items
    for select to authenticated using (
        exists (
            select 1 from public.bills b
            where b.id = bill_items.bill_id
              and b.farmer_id::text = auth.jwt() ->> 'farmer_id'
        )
    );

drop policy if exists "payments_select_own" on public.payments;
create policy "payments_select_own" on public.payments
    for select to authenticated using (farmer_id::text = auth.jwt() ->> 'farmer_id');

drop policy if exists "payment_allocations_select_own" on public.payment_allocations;
create policy "payment_allocations_select_own" on public.payment_allocations
    for select to authenticated using (
        exists (
            select 1 from public.payments p
            where p.id = payment_allocations.payment_id
              and p.farmer_id::text = auth.jwt() ->> 'farmer_id'
        )
    );

drop policy if exists "ledger_select_own" on public.account_ledger;
create policy "ledger_select_own" on public.account_ledger
    for select to authenticated using (farmer_id::text = auth.jwt() ->> 'farmer_id');

drop policy if exists "visits_select_own" on public.field_visit_requests;
create policy "visits_select_own" on public.field_visit_requests
    for select to authenticated using (farmer_id::text = auth.jwt() ->> 'farmer_id');

drop policy if exists "visits_insert_own_requested" on public.field_visit_requests;
create policy "visits_insert_own_requested" on public.field_visit_requests
    for insert to authenticated with check (
        farmer_id::text = auth.jwt() ->> 'farmer_id'
        and status = 'requested'::public.visit_status
        and assigned_officer_id is null
    );

drop policy if exists "field_visit_reports_select_own" on public.field_visit_reports;
create policy "field_visit_reports_select_own" on public.field_visit_reports
    for select to authenticated using (
        exists (
            select 1 from public.field_visit_requests vr
            where vr.id = field_visit_reports.visit_request_id
              and vr.farmer_id::text = auth.jwt() ->> 'farmer_id'
        )
    );

drop policy if exists "notifications_select_own" on public.notifications;
create policy "notifications_select_own" on public.notifications
    for select to authenticated using (farmer_id::text = auth.jwt() ->> 'farmer_id');

drop policy if exists "products_select_active" on public.products;
create policy "products_select_active" on public.products
    for select to anon, authenticated using (is_active = true);

-- Revoke direct client writes on financial & server-only tables
revoke all on public.staff_users, public.admin_password_resets, public.role_permissions,
    public.otp_challenges, public.audit_logs from anon, authenticated;
revoke insert, update, delete on public.farmers, public.bills, public.bill_items,
    public.payments, public.payment_allocations, public.account_ledger,
    public.products, public.field_visit_reports, public.notifications from anon, authenticated;

-- Restrict RPC execution strictly to service_role backend
revoke execute on function public.create_bill_atomic(uuid, uuid, jsonb, numeric, text, text) from public, anon, authenticated;
revoke execute on function public.record_payment_atomic(uuid, uuid, uuid[], numeric, text, text, text) from public, anon, authenticated;
revoke execute on function public.calculate_farmer_balance(uuid) from public, anon, authenticated;
revoke execute on function public.get_farmer_account_statement(uuid, timestamptz, timestamptz) from public, anon, authenticated;
revoke execute on function public.reverse_ledger_entry_atomic(uuid, uuid, text) from public, anon, authenticated;
revoke execute on function public.reconcile_farmer_balances() from public, anon, authenticated;

grant select, insert, update, delete on
    public.staff_users, public.admin_password_resets, public.role_permissions,
    public.farmers, public.otp_challenges, public.products,
    public.bills, public.bill_items, public.payments, public.payment_allocations,
    public.account_ledger, public.field_visit_requests, public.field_visit_reports,
    public.notifications, public.audit_logs
to service_role;

grant usage, select on sequence
    public.bill_number_seq, public.receipt_number_seq, public.visit_request_seq
to service_role;

grant execute on function public.create_bill_atomic(uuid, uuid, jsonb, numeric, text, text) to service_role;
grant execute on function public.record_payment_atomic(uuid, uuid, uuid[], numeric, text, text, text) to service_role;
grant execute on function public.calculate_farmer_balance(uuid) to service_role;
grant execute on function public.get_farmer_account_statement(uuid, timestamptz, timestamptz) to service_role;
grant execute on function public.reverse_ledger_entry_atomic(uuid, uuid, text) to service_role;
grant execute on function public.reconcile_farmer_balances() to service_role;
