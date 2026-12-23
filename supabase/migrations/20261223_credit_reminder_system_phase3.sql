-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — AUTOMATED CREDIT REMINDER SYSTEM PHASE 3
-- File: supabase/migrations/20261223_credit_reminder_system_phase3.sql
-- Strictly additive & idempotent. Supabase PostgreSQL ONLY (no Firebase).
-- Requires core tables: farmers, staff_users, bills, notifications.
-- ============================================================================

begin;

-- 0. Verify core prerequisite tables exist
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
    if to_regclass('public.notifications') is null then
        raise exception 'Missing public.notifications. Run 20261221_full_core_postgresql.sql first.';
    end if;
end $$;

-- 1. Trigger helper function (created before any trigger references it)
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

-- 2. Prerequisite tables: push_subscriptions & farmer_notification_preferences
create table if not exists public.push_subscriptions (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid references public.farmers(id) on delete cascade,
    staff_id uuid references public.staff_users(id) on delete cascade,
    channel text not null default 'fcm_android' check (channel in ('web_push', 'android_local_sync', 'fcm_android')),
    endpoint text not null unique,
    p256dh text not null default '',
    auth_key text not null default '',
    device_label text not null default '',
    device_token text,
    platform text not null default 'android',
    app_version text not null default '',
    is_active boolean not null default true,
    last_seen_at timestamptz not null default now(),
    last_success_at timestamptz,
    last_failure_at timestamptz,
    failure_count integer not null default 0,
    invalidated_reason text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

alter table public.push_subscriptions
    add column if not exists device_token text,
    add column if not exists platform text not null default 'android',
    add column if not exists app_version text not null default '',
    add column if not exists last_seen_at timestamptz not null default now(),
    add column if not exists last_success_at timestamptz,
    add column if not exists last_failure_at timestamptz,
    add column if not exists failure_count integer not null default 0,
    add column if not exists invalidated_reason text;

do $$
declare
    v_con text;
begin
    for v_con in
        select conname
        from pg_constraint
        where conrelid = 'public.push_subscriptions'::regclass
          and contype = 'c'
          and pg_get_constraintdef(oid) ilike '%channel%'
    loop
        execute format('alter table public.push_subscriptions drop constraint %I', v_con);
    end loop;

    alter table public.push_subscriptions
        add constraint push_subscriptions_channel_check
        check (channel in ('web_push', 'android_local_sync', 'fcm_android'));
end $$;

create index if not exists idx_push_subs_farmer on public.push_subscriptions (farmer_id, is_active);
create index if not exists idx_push_subs_active_channel on public.push_subscriptions (farmer_id, channel, is_active);
create index if not exists idx_push_subs_device_token on public.push_subscriptions (device_token) where device_token is not null;

create table if not exists public.farmer_notification_preferences (
    farmer_id uuid primary key references public.farmers(id) on delete cascade,
    promotional_enabled boolean not null default true,
    advisory_enabled boolean not null default true,
    offers_enabled boolean not null default true,
    statement_alerts_enabled boolean not null default true,
    push_enabled boolean not null default true,
    field_visit_alerts_enabled boolean not null default true,
    credit_reminders_enabled boolean not null default true,
    announcement_alerts_enabled boolean not null default true,
    updated_at timestamptz not null default now()
);

alter table public.farmer_notification_preferences
    add column if not exists push_enabled boolean not null default true,
    add column if not exists field_visit_alerts_enabled boolean not null default true,
    add column if not exists credit_reminders_enabled boolean not null default true,
    add column if not exists announcement_alerts_enabled boolean not null default true;

-- 3. Prerequisite table: payment_reminder_settings (singleton id = 1)
create table if not exists public.payment_reminder_settings (
    id integer primary key default 1 check (id = 1),
    enabled boolean not null default false,
    is_enabled boolean not null default true,
    frequency_days integer not null default 7 check (frequency_days >= 1 and frequency_days <= 90),
    due_date date,
    min_outstanding_amount numeric(12,2) not null default 500 check (min_outstanding_amount >= 0),
    template_name text not null default 'skas_payment_reminder',
    message_template text not null default 'SRI KUMARAN AGRO SERVICE' || chr(10) || 'Dear {Farmer Name},' || chr(10) || 'Your account currently has an outstanding balance of ₹{Outstanding Balance}.' || chr(10) || 'Please contact our shop for payment or account clarification.' || chr(10) || 'Thank you.',
    reminder_hour_ist integer not null default 9,
    max_reminders_per_cycle integer not null default 3,
    overdue_escalation_days integer not null default 7,
    shop_contact_phone text not null default '',
    last_run_at timestamptz,
    quiet_hours_start integer not null default 21,
    quiet_hours_end integer not null default 8,
    timezone text not null default 'Asia/Kolkata',
    auto_scheduler_enabled boolean not null default true,
    default_due_days integer not null default 30,
    max_reminders_per_week integer not null default 3,
    min_hours_between_reminders integer not null default 24,
    updated_by uuid references public.staff_users(id) on delete set null,
    updated_at timestamptz not null default now()
);

alter table public.payment_reminder_settings
    add column if not exists is_enabled boolean not null default true,
    add column if not exists reminder_hour_ist integer not null default 9,
    add column if not exists max_reminders_per_cycle integer not null default 3,
    add column if not exists overdue_escalation_days integer not null default 7,
    add column if not exists shop_contact_phone text not null default '',
    add column if not exists last_run_at timestamptz,
    add column if not exists quiet_hours_start integer not null default 21,
    add column if not exists quiet_hours_end integer not null default 8,
    add column if not exists timezone text not null default 'Asia/Kolkata',
    add column if not exists auto_scheduler_enabled boolean not null default true,
    add column if not exists default_due_days integer not null default 30,
    add column if not exists max_reminders_per_week integer not null default 3,
    add column if not exists min_hours_between_reminders integer not null default 24;

insert into public.payment_reminder_settings (id) values (1) on conflict (id) do nothing;

do $$
begin
    if not exists (select 1 from pg_constraint where conname = 'reminder_hour_ist_range' and conrelid = 'public.payment_reminder_settings'::regclass) then
        alter table public.payment_reminder_settings add constraint reminder_hour_ist_range check (reminder_hour_ist between 0 and 23);
    end if;
    if not exists (select 1 from pg_constraint where conname = 'reminder_quiet_hours_range' and conrelid = 'public.payment_reminder_settings'::regclass) then
        alter table public.payment_reminder_settings add constraint reminder_quiet_hours_range check (quiet_hours_start between 0 and 23 and quiet_hours_end between 0 and 23);
    end if;
    if not exists (select 1 from pg_constraint where conname = 'reminder_default_due_days_range' and conrelid = 'public.payment_reminder_settings'::regclass) then
        alter table public.payment_reminder_settings add constraint reminder_default_due_days_range check (default_due_days between 1 and 365);
    end if;
    if not exists (select 1 from pg_constraint where conname = 'reminder_max_per_week_range' and conrelid = 'public.payment_reminder_settings'::regclass) then
        alter table public.payment_reminder_settings add constraint reminder_max_per_week_range check (max_reminders_per_week between 1 and 14);
    end if;
    if not exists (select 1 from pg_constraint where conname = 'reminder_min_hours_range' and conrelid = 'public.payment_reminder_settings'::regclass) then
        alter table public.payment_reminder_settings add constraint reminder_min_hours_range check (min_hours_between_reminders between 0 and 168);
    end if;
end $$;

-- 4. Prerequisite tables: business_settings, farmer_offers, categories, campaigns, delivery logs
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
    notification_sender_name text not null default 'Sri Kumaran Agro Service',
    notification_contact_phone text not null default '',
    updated_by uuid references public.staff_users(id) on delete set null,
    updated_at timestamptz not null default now()
);

alter table public.business_settings
    add column if not exists notification_sender_name text not null default 'Sri Kumaran Agro Service',
    add column if not exists notification_contact_phone text not null default '';

insert into public.business_settings (id) values (1) on conflict (id) do nothing;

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
    product_category text not null default '',
    target_scope text not null default 'all' check (target_scope in ('all', 'selected_farmers', 'villages', 'districts', 'groups')),
    target_values jsonb not null default '[]'::jsonb,
    is_active boolean not null default true,
    created_by uuid references public.staff_users(id) on delete set null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

alter table public.farmer_offers
    add column if not exists product_category text not null default '',
    add column if not exists target_scope text not null default 'all',
    add column if not exists target_values jsonb not null default '[]'::jsonb;

create table if not exists public.notification_category_settings (
    category_key text primary key,
    display_name text not null,
    description text not null default '',
    is_enabled boolean not null default true,
    push_enabled boolean not null default true,
    is_transactional boolean not null default false,
    default_priority text not null default 'normal' check (default_priority in ('low', 'normal', 'high')),
    updated_by uuid references public.staff_users(id) on delete set null,
    updated_at timestamptz not null default now()
);

insert into public.notification_category_settings (category_key, display_name, description, is_enabled, push_enabled, is_transactional, default_priority) values
    ('credit_due', 'Credit Payment Reminder', 'Scheduled reminder for outstanding credit balances.', true, true, true, 'normal'),
    ('payment_reminder', 'Payment Reminder', 'Manual or escalated overdue payment reminders.', true, true, true, 'normal'),
    ('payment_received', 'Payment Received', 'Validated payment confirmation with receipt details.', true, true, true, 'high'),
    ('partial_payment', 'Partial Payment Recorded', 'Automatic alert when a partial payment leaves a remaining balance.', true, true, true, 'high'),
    ('credit_balance_increased', 'Credit Balance Increased', 'Automatic alert when a purchase increases a farmer''s credit balance.', true, true, true, 'high'),
    ('outstanding_balance_changed', 'Outstanding Balance Changed', 'Automatic alert when a farmer''s net account balance changes.', true, true, true, 'normal')
on conflict (category_key) do nothing;

create table if not exists public.notification_campaigns (
    id uuid primary key default gen_random_uuid(),
    campaign_type text not null default 'manual' check (campaign_type in ('manual', 'offer', 'seasonal_offer', 'announcement', 'credit_reminder', 'payment_alert', 'order_ready')),
    title text not null,
    message text not null,
    category text not null default 'shop_announcement',
    offer_id uuid references public.farmer_offers(id) on delete set null,
    product_category text not null default '',
    discount_label text not null default '',
    valid_until date,
    image_url text,
    action_label text not null default 'View Details',
    target_scope text not null default 'all' check (target_scope in ('all', 'selected_farmers', 'villages', 'districts', 'groups')),
    target_values jsonb not null default '[]'::jsonb,
    target_count integer not null default 0,
    sent_count integer not null default 0,
    failed_count integer not null default 0,
    skipped_count integer not null default 0,
    status text not null default 'draft' check (status in ('draft', 'scheduled', 'processing', 'completed', 'partial', 'failed')),
    idempotency_key text unique,
    language_mode text not null default 'preferred' check (language_mode in ('en', 'ta', 'preferred')),
    priority text not null default 'normal' check (priority in ('low', 'normal', 'high')),
    attachment_url text,
    target_type text,
    target_id text,
    scheduled_at timestamptz,
    sender_name text not null default '',
    created_by uuid references public.staff_users(id) on delete set null,
    created_at timestamptz not null default now(),
    completed_at timestamptz
);

alter table public.notification_campaigns
    add column if not exists language_mode text not null default 'preferred',
    add column if not exists priority text not null default 'normal',
    add column if not exists attachment_url text,
    add column if not exists target_type text,
    add column if not exists target_id text,
    add column if not exists scheduled_at timestamptz,
    add column if not exists sender_name text not null default '';

create index if not exists idx_notif_campaigns_created on public.notification_campaigns (created_at desc);

create table if not exists public.notification_delivery_logs (
    id uuid primary key default gen_random_uuid(),
    notification_id uuid references public.notifications(id) on delete cascade,
    farmer_id uuid references public.farmers(id) on delete cascade,
    subscription_id uuid references public.push_subscriptions(id) on delete set null,
    campaign_id uuid references public.notification_campaigns(id) on delete set null,
    event_type text not null default 'general',
    provider text not null default 'fcm_android' check (provider in ('fcm_android', 'web_push', 'in_app')),
    status text not null default 'pending' check (status in ('pending', 'sent', 'failed', 'skipped', 'invalid_token')),
    attempt_count integer not null default 0,
    max_attempts integer not null default 3,
    provider_message_id text,
    error_code text,
    error_message text,
    next_retry_at timestamptz,
    last_attempt_at timestamptz,
    delivered_at timestamptz,
    sender_name text not null default '',
    language text not null default 'en',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

alter table public.notification_delivery_logs
    add column if not exists sender_name text not null default '',
    add column if not exists language text not null default 'en';

-- 5. Safe column additions on existing core tables: farmers, notifications, bills
alter table public.farmers
    add column if not exists preferred_language text not null default 'en',
    add column if not exists payment_due_date date,
    add column if not exists credit_due_period_days integer not null default 30,
    add column if not exists reminders_paused boolean not null default false,
    add column if not exists reminders_paused_reason text,
    add column if not exists reminders_paused_at timestamptz,
    add column if not exists reminders_paused_by uuid references public.staff_users(id) on delete set null;

do $$
begin
    if not exists (select 1 from pg_constraint where conname = 'farmers_preferred_language_check' and conrelid = 'public.farmers'::regclass) then
        alter table public.farmers add constraint farmers_preferred_language_check check (preferred_language in ('en', 'ta'));
    end if;
end $$;

alter table public.notifications
    add column if not exists dedup_key text,
    add column if not exists event_type text not null default 'general',
    add column if not exists target_type text,
    add column if not exists target_id text,
    add column if not exists action_label text,
    add column if not exists image_url text,
    add column if not exists metadata jsonb not null default '{}'::jsonb,
    add column if not exists priority text not null default 'normal',
    add column if not exists read_at timestamptz,
    add column if not exists deleted_by_farmer boolean not null default false,
    add column if not exists deleted_at timestamptz,
    add column if not exists campaign_id uuid,
    add column if not exists language text not null default 'en',
    add column if not exists attachment_url text,
    add column if not exists sent_by uuid references public.staff_users(id) on delete set null,
    add column if not exists sender_name text not null default 'Sri Kumaran Agro Service';

create unique index if not exists idx_notifications_dedup_key on public.notifications (dedup_key) where dedup_key is not null;

do $$
begin
    if not exists (select 1 from pg_constraint where conname = 'notifications_campaign_id_fkey' and conrelid = 'public.notifications'::regclass) then
        alter table public.notifications add constraint notifications_campaign_id_fkey foreign key (campaign_id) references public.notification_campaigns(id) on delete set null;
    end if;
end $$;

alter table public.bills
    add column if not exists due_date date,
    add column if not exists is_cancelled boolean not null default false;

create index if not exists idx_bills_unpaid_due on public.bills (due_date, balance_due) where is_cancelled = false and balance_due > 0;

-- 6. Phase 3 tables: stage configs, per-bill schedules & execution logs
create table if not exists public.credit_reminder_stage_configs (
    stage_key text primary key,
    display_name text not null,
    day_offset integer not null,
    is_enabled boolean not null default true,
    push_enabled boolean not null default true,
    priority text not null default 'normal' check (priority in ('low', 'normal', 'high')),
    title_en text not null,
    title_ta text not null,
    sort_order integer not null default 0,
    updated_by uuid references public.staff_users(id) on delete set null,
    updated_at timestamptz not null default now()
);

insert into public.credit_reminder_stage_configs (stage_key, display_name, day_offset, is_enabled, push_enabled, priority, title_en, title_ta, sort_order) values
    ('before_3',   '3 Days Before Due Date', -3, true, true, 'normal', 'Payment Due Reminder',        'கட்டண கெடு நினைவூட்டல்',        1),
    ('on_due',     'On Due Date',             0, true, true, 'high',   'Payment Due Today',           'இன்று கட்டண கெடு தேதி',         2),
    ('after_3',    '3 Days After Due Date',   3, true, true, 'normal', 'Payment Due Reminder',        'கட்டண நினைவூட்டல்',            3),
    ('overdue_7',  '7 Days Overdue',          7, true, true, 'high',   'Outstanding Credit Alert',    'நிலுவைக் கடன் எச்சரிக்கை',       4),
    ('overdue_15', '15 Days Overdue',        15, true, true, 'high',   'Outstanding Credit Alert',    'முக்கிய கடன் நிலுவை எச்சரிக்கை', 5),
    ('overdue_30', '30 Days Overdue',        30, true, true, 'high',   'Urgent Overdue Credit Alert', 'அவசர நிலுவைக் கடன் எச்சரிக்கை',  6)
on conflict (stage_key) do nothing;

create table if not exists public.credit_reminder_schedules (
    id uuid primary key default gen_random_uuid(),
    bill_id uuid not null references public.bills(id) on delete cascade,
    farmer_id uuid not null references public.farmers(id) on delete cascade,
    stage_key text not null references public.credit_reminder_stage_configs(stage_key) on delete cascade,
    bill_number text not null default '',
    due_date date not null,
    scheduled_for_date date not null,
    expected_due_amount numeric(14,2) not null default 0,
    dedup_key text not null unique,
    status text not null default 'pending' check (status in ('pending', 'sent', 'skipped', 'paused', 'cancelled_paid', 'failed')),
    attempt_count integer not null default 0,
    last_error text,
    notification_id uuid references public.notifications(id) on delete set null,
    language text not null default 'en' check (language in ('en', 'ta')),
    executed_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists idx_credit_sched_due_pending on public.credit_reminder_schedules (status, scheduled_for_date) where status in ('pending', 'failed');
create index if not exists idx_credit_sched_bill on public.credit_reminder_schedules (bill_id);
create index if not exists idx_credit_sched_farmer on public.credit_reminder_schedules (farmer_id, created_at desc);

create table if not exists public.credit_reminder_execution_logs (
    id uuid primary key default gen_random_uuid(),
    trigger_source text not null default 'auto_cron',
    timezone text not null default 'Asia/Kolkata',
    run_date_ist date not null,
    run_hour_ist integer not null,
    quiet_hours_skipped boolean not null default false,
    evaluated_count integer not null default 0,
    sent_count integer not null default 0,
    skipped_count integer not null default 0,
    cancelled_paid_count integer not null default 0,
    failed_count integer not null default 0,
    error_message text,
    triggered_by uuid references public.staff_users(id) on delete set null,
    executed_at timestamptz not null default now()
);

create index if not exists idx_credit_exec_logs_time on public.credit_reminder_execution_logs (executed_at desc);

-- 7. updated_at triggers
drop trigger if exists trg_push_subs_updated_at on public.push_subscriptions;
create trigger trg_push_subs_updated_at before update on public.push_subscriptions for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_farmer_notif_prefs_updated_at on public.farmer_notification_preferences;
create trigger trg_farmer_notif_prefs_updated_at before update on public.farmer_notification_preferences for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_reminder_settings_updated_at on public.payment_reminder_settings;
create trigger trg_reminder_settings_updated_at before update on public.payment_reminder_settings for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_notif_category_updated_at on public.notification_category_settings;
create trigger trg_notif_category_updated_at before update on public.notification_category_settings for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_notif_logs_updated_at on public.notification_delivery_logs;
create trigger trg_notif_logs_updated_at before update on public.notification_delivery_logs for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_credit_stage_updated_at on public.credit_reminder_stage_configs;
create trigger trg_credit_stage_updated_at before update on public.credit_reminder_stage_configs for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_credit_sched_updated_at on public.credit_reminder_schedules;
create trigger trg_credit_sched_updated_at before update on public.credit_reminder_schedules for each row execute function public.set_notif_updated_at();

-- 8. Row-Level Security (RLS) & least-privilege grants
alter table public.push_subscriptions enable row level security;
alter table public.farmer_notification_preferences enable row level security;
alter table public.payment_reminder_settings enable row level security;
alter table public.business_settings enable row level security;
alter table public.farmer_offers enable row level security;
alter table public.notification_category_settings enable row level security;
alter table public.notification_campaigns enable row level security;
alter table public.notification_delivery_logs enable row level security;
alter table public.credit_reminder_stage_configs enable row level security;
alter table public.credit_reminder_schedules enable row level security;
alter table public.credit_reminder_execution_logs enable row level security;

drop policy if exists "deny_all_reminder_settings" on public.payment_reminder_settings;
create policy "deny_all_reminder_settings" on public.payment_reminder_settings for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_business_settings" on public.business_settings;
create policy "deny_all_business_settings" on public.business_settings for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_farmer_offers" on public.farmer_offers;
create policy "deny_all_farmer_offers" on public.farmer_offers for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_notif_categories" on public.notification_category_settings;
create policy "deny_all_notif_categories" on public.notification_category_settings for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_notif_campaigns" on public.notification_campaigns;
create policy "deny_all_notif_campaigns" on public.notification_campaigns for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_notif_delivery_logs" on public.notification_delivery_logs;
create policy "deny_all_notif_delivery_logs" on public.notification_delivery_logs for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_credit_stage_configs" on public.credit_reminder_stage_configs;
create policy "deny_all_credit_stage_configs" on public.credit_reminder_stage_configs for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_credit_schedules" on public.credit_reminder_schedules;
create policy "deny_all_credit_schedules" on public.credit_reminder_schedules for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_credit_exec_logs" on public.credit_reminder_execution_logs;
create policy "deny_all_credit_exec_logs" on public.credit_reminder_execution_logs for all to anon, authenticated using (false) with check (false);

drop policy if exists "deny_all_push_subscriptions" on public.push_subscriptions;
drop policy if exists "push_subs_select_own" on public.push_subscriptions;
create policy "push_subs_select_own" on public.push_subscriptions for select to authenticated using (farmer_id::text = auth.jwt() ->> 'farmer_id');

drop policy if exists "deny_all_farmer_notif_prefs" on public.farmer_notification_preferences;
drop policy if exists "farmer_notif_prefs_select_own" on public.farmer_notification_preferences;
create policy "farmer_notif_prefs_select_own" on public.farmer_notification_preferences for select to authenticated using (farmer_id::text = auth.jwt() ->> 'farmer_id');

revoke all on public.payment_reminder_settings, public.business_settings, public.farmer_offers, public.notification_category_settings, public.notification_campaigns, public.notification_delivery_logs, public.credit_reminder_stage_configs, public.credit_reminder_schedules, public.credit_reminder_execution_logs from anon, authenticated;
revoke insert, update, delete on public.push_subscriptions, public.farmer_notification_preferences from anon, authenticated;
grant select, insert, update, delete on public.push_subscriptions, public.farmer_notification_preferences, public.payment_reminder_settings, public.business_settings, public.farmer_offers, public.notification_category_settings, public.notification_campaigns, public.notification_delivery_logs, public.credit_reminder_stage_configs, public.credit_reminder_schedules, public.credit_reminder_execution_logs to service_role;

commit;
