-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — WHATSAPP BUSINESS AUTOMATION PHASE 4
-- File: supabase/migrations/20261224_whatsapp_automation_phase4.sql
--
-- Strictly additive & idempotent. Run AFTER:
--   1. supabase/schema.sql (or 20261221_full_core_postgresql.sql)
--   2. 20261221_push_notifications_system.sql
--   3. 20261222_push_notifications_phase2.sql
--   4. 20261223_credit_reminder_system_phase3.sql
--
-- Reuses existing tables:
--   public.farmers, public.bills, public.payments, public.account_ledger,
--   public.whatsapp_message_logs, public.payment_reminder_settings,
--   public.notifications
--
-- Adds ONLY missing Phase 4 functionality:
--   - Extended whatsapp_message_logs (payment receipts, statements, PDF metadata,
--     dedup keys, retry scheduling, webhook status timestamps, bulk groups)
--   - Admin-managed approved Meta WhatsApp templates registry
--   - Immutable incoming webhook status audit table
--   - Strict RLS policies (no secrets or admin configs exposed to clients)
-- ============================================================================

begin;

-- 0. Ensure public.whatsapp_message_logs exists (matches supabase/schema.sql exactly;
--    no-ops safely when schema.sql was already applied)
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

-- Ensure WhatsApp consent & opt-out columns used by backend routes exist on public.farmers
alter table public.farmers
    add column if not exists whatsapp_consent boolean not null default false,
    add column if not exists whatsapp_opt_out_at timestamptz,
    add column if not exists payment_due_date date;

-- 1. Extend public.whatsapp_message_logs safely
alter table public.whatsapp_message_logs
    add column if not exists payment_id uuid references public.payments(id) on delete set null,
    add column if not exists dedup_key text,
    add column if not exists language text not null default 'en',
    add column if not exists template_category text not null default 'utility',
    add column if not exists statement_type text,
    add column if not exists statement_from date,
    add column if not exists statement_to date,
    add column if not exists pdf_media_id text,
    add column if not exists pdf_filename text,
    add column if not exists pdf_url text,
    add column if not exists delivery_stage text,
    add column if not exists campaign_group text,
    add column if not exists error_code text,
    add column if not exists provider_status_at timestamptz,
    add column if not exists delivered_at timestamptz,
    add column if not exists read_at timestamptz,
    add column if not exists next_retry_at timestamptz,
    add column if not exists metadata jsonb not null default '{}'::jsonb;

-- Widen message_type check constraint to support payment receipts & bulk notices
do $$
declare
    c record;
begin
    for c in
        select conname
        from pg_constraint
        where conrelid = 'public.whatsapp_message_logs'::regclass
          and contype = 'c'
          and pg_get_constraintdef(oid) ilike '%message_type%'
    loop
        execute format('alter table public.whatsapp_message_logs drop constraint %I', c.conname);
    end loop;
end $$;

alter table public.whatsapp_message_logs
    add constraint whatsapp_message_logs_message_type_check
    check (message_type in ('bill', 'payment', 'statement', 'reminder', 'custom', 'bulk'));

-- Widen status check constraint to support quiet hours, paid stop, unconfigured, duplicate skips
do $$
declare
    c record;
begin
    for c in
        select conname
        from pg_constraint
        where conrelid = 'public.whatsapp_message_logs'::regclass
          and contype = 'c'
          and pg_get_constraintdef(oid) ilike '%status%'
    loop
        execute format('alter table public.whatsapp_message_logs drop constraint %I', c.conname);
    end loop;
end $$;

alter table public.whatsapp_message_logs
    add constraint whatsapp_message_logs_status_check
    check (status in (
        'queued',
        'sent',
        'delivered',
        'read',
        'failed',
        'skipped_opt_out',
        'skipped_quiet_hours',
        'skipped_not_configured',
        'skipped_paid',
        'skipped_duplicate'
    ));

create unique index if not exists idx_wa_logs_dedup_key
    on public.whatsapp_message_logs (dedup_key)
    where dedup_key is not null;

create index if not exists idx_wa_logs_provider_msg_id
    on public.whatsapp_message_logs (provider_message_id)
    where provider_message_id is not null;

create index if not exists idx_wa_logs_status_retry
    on public.whatsapp_message_logs (status, next_retry_at)
    where status = 'failed' and next_retry_at is not null;

create index if not exists idx_wa_logs_type_sent
    on public.whatsapp_message_logs (message_type, sent_at desc);

create index if not exists idx_wa_logs_payment
    on public.whatsapp_message_logs (payment_id)
    where payment_id is not null;

-- 2. NEW TABLE: Approved Meta WhatsApp Business template registry
create table if not exists public.whatsapp_templates (
    template_key text primary key,
    meta_template_name text not null,
    display_name text not null,
    category text not null default 'utility' check (category in ('utility', 'marketing', 'authentication')),
    language_code text not null default 'en' check (language_code in ('en', 'ta')),
    header_type text not null default 'none' check (header_type in ('none', 'document')),
    body_preview text not null,
    variable_hints text not null default '',
    approval_status text not null default 'pending' check (approval_status in ('draft', 'pending', 'approved', 'rejected')),
    is_enabled boolean not null default true,
    updated_by uuid references public.staff_users(id) on delete set null,
    updated_at timestamptz not null default now()
);

insert into public.whatsapp_templates
    (template_key, meta_template_name, display_name, category, language_code, header_type, body_preview, variable_hints, approval_status, is_enabled)
values
    ('bill_generated', 'skas_bill_notification', 'Purchase Bill Generated', 'utility', 'en', 'document',
     'Dear {{1}}, your purchase bill {{2}} from Sri Kumaran Agro Service has been generated on {{3}}. Bill Amount: ₹{{4}}, Paid: ₹{{5}}, Balance: ₹{{6}}. Items: {{7}}.',
     '1:Farmer, 2:Bill#, 3:Date, 4:Total, 5:Paid, 6:Balance, 7:Items', 'pending', true),
    ('payment_receipt', 'skas_payment_receipt', 'Payment Receipt Confirmation', 'utility', 'en', 'document',
     'Dear {{1}}, we received your payment of ₹{{2}} on {{3}} (Ref: {{4}}, Mode: {{5}}). Allocation: {{6}}. Remaining Balance: ₹{{7}}.',
     '1:Farmer, 2:Amount, 3:Date, 4:Receipt#, 5:Mode, 6:Allocation, 7:Balance', 'pending', true),
    ('account_statement', 'skas_account_statement', 'Account Statement Delivery', 'utility', 'en', 'document',
     'Dear {{1}}, your {{2}} account statement ({{3}}) from Sri Kumaran Agro Service is ready. Opening: ₹{{4}}, Purchases: ₹{{5}}, Paid: ₹{{6}}, Closing Balance: ₹{{7}}.',
     '1:Farmer, 2:Type, 3:Period, 4:Opening, 5:Purchases, 6:Paid, 7:Closing', 'pending', true),
    ('reminder_upcoming', 'skas_reminder_upcoming', 'Credit Due Upcoming Reminder', 'utility', 'en', 'none',
     'Dear {{1}}, friendly reminder from Sri Kumaran Agro Service: bill {{2}} has ₹{{3}} due on {{4}}.',
     '1:Farmer, 2:Bill#, 3:Due Amount, 4:Due Date', 'pending', true),
    ('reminder_due_today', 'skas_reminder_due_today', 'Credit Due Today Reminder', 'utility', 'en', 'none',
     'Dear {{1}}, your bill {{2}} balance of ₹{{3}} is due today ({{4}}). Please contact Sri Kumaran Agro Service.',
     '1:Farmer, 2:Bill#, 3:Due Amount, 4:Due Date', 'pending', true),
    ('reminder_overdue_7', 'skas_reminder_overdue_7', '7 Days Overdue Credit Alert', 'utility', 'en', 'none',
     'Dear {{1}}, your bill {{2}} balance of ₹{{3}} is 7 days overdue (Due: {{4}}). Please arrange payment.',
     '1:Farmer, 2:Bill#, 3:Overdue Amount, 4:Due Date', 'pending', true),
    ('reminder_overdue_15', 'skas_reminder_overdue_15', '15 Days Overdue Credit Alert', 'utility', 'en', 'none',
     'Dear {{1}}, your bill {{2}} balance of ₹{{3}} is 15 days overdue (Due: {{4}}). Kindly contact Sri Kumaran Agro Service.',
     '1:Farmer, 2:Bill#, 3:Overdue Amount, 4:Due Date', 'pending', true),
    ('reminder_overdue_30', 'skas_reminder_overdue_30', '30 Days Overdue Credit Alert', 'utility', 'en', 'none',
     'Dear {{1}}, urgent reminder: bill {{2}} balance of ₹{{3}} is 30+ days overdue (Due: {{4}}). Please settle or contact us.',
     '1:Farmer, 2:Bill#, 3:Overdue Amount, 4:Due Date', 'pending', true),
    ('manual_custom', 'skas_farmer_update', 'Manual Farmer Message', 'utility', 'en', 'none',
     'Dear {{1}}, {{2}} — Sri Kumaran Agro Service.',
     '1:Farmer, 2:Message', 'pending', true),
    ('bulk_notice', 'skas_bulk_announcement', 'Bulk Farmer Group Notice', 'marketing', 'en', 'none',
     'Dear {{1}}, {{2}} — Sri Kumaran Agro Service.',
     '1:Farmer, 2:Announcement', 'pending', true)
on conflict (template_key) do nothing;

-- 3. NEW TABLE: Immutable Meta webhook delivery status audit trail
create table if not exists public.whatsapp_webhook_events (
    id uuid primary key default gen_random_uuid(),
    event_hash text not null unique,
    provider_message_id text,
    recipient_wa_id text,
    event_status text,
    error_code text,
    error_title text,
    event_timestamp timestamptz,
    raw_payload jsonb not null default '{}'::jsonb,
    received_at timestamptz not null default now()
);

create index if not exists idx_wa_webhook_msg
    on public.whatsapp_webhook_events (provider_message_id, received_at desc);

-- 4. updated_at trigger on whatsapp_templates (reuses set_notif_updated_at when available)
do $$
begin
    if exists (select 1 from pg_proc where proname = 'set_notif_updated_at') then
        drop trigger if exists trg_wa_templates_updated_at on public.whatsapp_templates;
        create trigger trg_wa_templates_updated_at
            before update on public.whatsapp_templates
            for each row execute function public.set_notif_updated_at();
    end if;
end $$;

-- 5. Strict RLS: only backend service_role may read/write templates & webhook logs
alter table public.whatsapp_message_logs enable row level security;
alter table public.whatsapp_templates enable row level security;
alter table public.whatsapp_webhook_events enable row level security;

drop policy if exists "wa_logs_select_own" on public.whatsapp_message_logs;
create policy "wa_logs_select_own"
    on public.whatsapp_message_logs for select to authenticated
    using (farmer_id::text = auth.jwt() ->> 'farmer_id');

drop policy if exists "deny_all_whatsapp_templates" on public.whatsapp_templates;
create policy "deny_all_whatsapp_templates"
    on public.whatsapp_templates for all to anon, authenticated
    using (false) with check (false);

drop policy if exists "deny_all_whatsapp_webhook_events" on public.whatsapp_webhook_events;
create policy "deny_all_whatsapp_webhook_events"
    on public.whatsapp_webhook_events for all to anon, authenticated
    using (false) with check (false);

revoke insert, update, delete on public.whatsapp_message_logs from anon, authenticated;
revoke all on public.whatsapp_templates, public.whatsapp_webhook_events from anon, authenticated;
grant select, insert, update, delete on
    public.whatsapp_message_logs, public.whatsapp_templates, public.whatsapp_webhook_events to service_role;

commit;
