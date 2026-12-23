-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — FARMER PUSH NOTIFICATION SYSTEM MIGRATION
-- File: supabase/migrations/20261221_push_notifications_system.sql
--
-- Strictly additive & idempotent. Reuses existing tables:
--   public.notifications
--   public.push_subscriptions
--   public.farmer_notification_preferences
--   public.payment_reminder_settings
--   public.farmer_offers
--   public.business_settings
--
-- Adds missing tables:
--   public.notification_category_settings
--   public.notification_campaigns
--   public.notification_delivery_logs
--
-- Security: RLS enabled on every table. No Firebase/Firestore database used.
-- Run inside Supabase SQL Editor (safe to re-run multiple times).
-- ============================================================================

begin;

-- 0. Ensure prerequisite base tables exist (matches supabase/schema.sql exactly;
--    no-ops safely when schema.sql was already applied; creates zero duplicates)
create table if not exists public.push_subscriptions (
    id uuid primary key default gen_random_uuid(),
    farmer_id uuid references public.farmers(id) on delete cascade,
    staff_id uuid references public.staff_users(id) on delete cascade,
    channel text not null default 'fcm_android' check (channel in ('web_push', 'android_local_sync', 'fcm_android')),
    endpoint text not null unique,
    p256dh text not null default '',
    auth_key text not null default '',
    device_label text not null default '',
    is_active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index if not exists idx_push_subs_farmer on public.push_subscriptions (farmer_id, is_active);

create table if not exists public.farmer_notification_preferences (
    farmer_id uuid primary key references public.farmers(id) on delete cascade,
    promotional_enabled boolean not null default true,
    advisory_enabled boolean not null default true,
    offers_enabled boolean not null default true,
    statement_alerts_enabled boolean not null default true,
    updated_at timestamptz not null default now()
);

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
insert into public.payment_reminder_settings (id) values (1) on conflict (id) do nothing;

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

-- 1. Extend public.notifications for rich deep-links, read tracking & soft-delete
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
    add column if not exists campaign_id uuid;

do $$
begin
    if not exists (
        select 1 from pg_constraint
        where conname = 'notifications_priority_check'
          and conrelid = 'public.notifications'::regclass
    ) then
        alter table public.notifications
            add constraint notifications_priority_check
            check (priority in ('low', 'normal', 'high'));
    end if;
end $$;

create unique index if not exists idx_notifications_dedup_key
    on public.notifications (dedup_key)
    where dedup_key is not null;

create index if not exists idx_notifications_farmer_visible
    on public.notifications (farmer_id, deleted_by_farmer, created_at desc);

create index if not exists idx_notifications_farmer_unread
    on public.notifications (farmer_id, is_read)
    where deleted_by_farmer = false and is_read = false;

-- 2. Extend public.push_subscriptions for real Android FCM device tokens
--    (FCM is used strictly as Android OS push transport; ALL data lives in Supabase)
alter table public.push_subscriptions
    add column if not exists device_token text,
    add column if not exists platform text not null default 'android',
    add column if not exists app_version text not null default '',
    add column if not exists last_seen_at timestamptz not null default now(),
    add column if not exists last_success_at timestamptz,
    add column if not exists last_failure_at timestamptz,
    add column if not exists failure_count integer not null default 0,
    add column if not exists invalidated_reason text;

-- Allow 'fcm_android' channel alongside existing 'web_push' and 'android_local_sync'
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

create index if not exists idx_push_subs_active_channel
    on public.push_subscriptions (farmer_id, channel, is_active);

create index if not exists idx_push_subs_device_token
    on public.push_subscriptions (device_token)
    where device_token is not null;

-- 3. Extend public.farmer_notification_preferences with granular toggles
alter table public.farmer_notification_preferences
    add column if not exists push_enabled boolean not null default true,
    add column if not exists field_visit_alerts_enabled boolean not null default true,
    add column if not exists credit_reminders_enabled boolean not null default true,
    add column if not exists announcement_alerts_enabled boolean not null default true;

-- 4. Extend public.payment_reminder_settings for admin-configurable reminder schedule
alter table public.payment_reminder_settings
    add column if not exists reminder_hour_ist integer not null default 9,
    add column if not exists max_reminders_per_cycle integer not null default 3,
    add column if not exists overdue_escalation_days integer not null default 7,
    add column if not exists shop_contact_phone text not null default '',
    add column if not exists last_run_at timestamptz;

do $$
begin
    if not exists (
        select 1 from pg_constraint
        where conname = 'reminder_hour_ist_range'
          and conrelid = 'public.payment_reminder_settings'::regclass
    ) then
        alter table public.payment_reminder_settings
            add constraint reminder_hour_ist_range
            check (reminder_hour_ist >= 0 and reminder_hour_ist <= 23);
    end if;
end $$;

-- 5. Extend public.farmer_offers for targeted distribution
alter table public.farmer_offers
    add column if not exists product_category text not null default '',
    add column if not exists target_scope text not null default 'all',
    add column if not exists target_values jsonb not null default '[]'::jsonb;

do $$
begin
    if not exists (
        select 1 from pg_constraint
        where conname = 'farmer_offers_target_scope_check'
          and conrelid = 'public.farmer_offers'::regclass
    ) then
        alter table public.farmer_offers
            add constraint farmer_offers_target_scope_check
            check (target_scope in ('all', 'selected_farmers', 'villages', 'districts', 'groups'));
    end if;
end $$;

-- 6. Extend public.business_settings with notification branding sender name & phone
alter table public.business_settings
    add column if not exists notification_sender_name text not null default 'Sri Kumaran Agro Service',
    add column if not exists notification_contact_phone text not null default '';

-- 7. NEW TABLE: Admin-configurable notification category settings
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

insert into public.notification_category_settings (category_key, display_name, description, is_enabled, push_enabled, is_transactional, default_priority)
values
    ('new_purchase', 'New Purchase Recorded', 'Automatic alert when a farmer purchase bill is saved.', true, true, true, 'high'),
    ('bill_generated', 'New Bill Generated', 'Bill summary alert with invoice number and amount.', true, true, true, 'high'),
    ('bill_corrected', 'Bill Corrected / Cancelled', 'Alert when a bill is reversed or adjusted by credit note.', true, true, true, 'high'),
    ('credit_due', 'Credit Payment Reminder', 'Scheduled reminder for outstanding credit balances.', true, true, true, 'normal'),
    ('payment_received', 'Payment Received', 'Validated payment confirmation with receipt details.', true, true, true, 'high'),
    ('new_offer', 'New Offer', 'Admin-created product or discount offers.', true, true, false, 'normal'),
    ('seasonal_offer', 'Seasonal Agriculture Offer', 'Seasonal campaign offers for eligible farmers.', true, true, false, 'normal'),
    ('field_visit_approved', 'Field Visit Approved', 'Sent when a field visit request is approved/assigned.', true, true, true, 'normal'),
    ('field_visit_scheduled', 'Field Visit Scheduled', 'Sent when a field visit date is scheduled.', true, true, true, 'normal'),
    ('field_visit_completed', 'Field Visit Completed', 'Sent when the field officer finishes the visit/report.', true, true, true, 'normal'),
    ('statement_available', 'Account Statement Available', 'Alert when a monthly or custom account statement is ready.', true, true, false, 'normal'),
    ('credit_limit_changed', 'Credit Limit Changed', 'Alert when approved credit limit or status changes.', true, true, true, 'high'),
    ('payment_reminder', 'Payment Reminder', 'Manual or escalated overdue payment reminders.', true, true, true, 'normal'),
    ('order_ready', 'Order Ready for Collection', 'Alert when a farmer order is packed and ready at the shop.', true, true, true, 'high'),
    ('shop_announcement', 'Shop Announcement', 'Important shop hours, stock arrival, or advisory notices.', true, true, false, 'normal')
on conflict (category_key) do nothing;

-- 8. NEW TABLE: Admin notification campaigns (offers, announcements, reminders)
create table if not exists public.notification_campaigns (
    id uuid primary key default gen_random_uuid(),
    campaign_type text not null check (campaign_type in ('offer', 'seasonal_offer', 'announcement', 'credit_reminder', 'order_ready')),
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
    status text not null default 'draft' check (status in ('draft', 'processing', 'completed', 'partial', 'failed')),
    idempotency_key text unique,
    created_by uuid references public.staff_users(id) on delete set null,
    created_at timestamptz not null default now(),
    completed_at timestamptz
);

create index if not exists idx_notif_campaigns_created on public.notification_campaigns (created_at desc);

-- Add FK on notifications.campaign_id if missing
do $$
begin
    if not exists (
        select 1 from pg_constraint
        where conname = 'notifications_campaign_id_fkey'
          and conrelid = 'public.notifications'::regclass
    ) then
        alter table public.notifications
            add constraint notifications_campaign_id_fkey
            foreign key (campaign_id) references public.notification_campaigns(id) on delete set null;
    end if;
end $$;

-- 9. NEW TABLE: Real push delivery & retry logs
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
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists idx_notif_logs_status_retry
    on public.notification_delivery_logs (status, next_retry_at, created_at desc);

create index if not exists idx_notif_logs_notification
    on public.notification_delivery_logs (notification_id);

create index if not exists idx_notif_logs_farmer
    on public.notification_delivery_logs (farmer_id, created_at desc);

-- 10. updated_at triggers (safe create)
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

drop trigger if exists trg_notif_category_updated_at on public.notification_category_settings;
create trigger trg_notif_category_updated_at
    before update on public.notification_category_settings
    for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_notif_logs_updated_at on public.notification_delivery_logs;
create trigger trg_notif_logs_updated_at
    before update on public.notification_delivery_logs
    for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_push_subs_updated_at on public.push_subscriptions;
create trigger trg_push_subs_updated_at
    before update on public.push_subscriptions
    for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_farmer_notif_prefs_updated_at on public.farmer_notification_preferences;
create trigger trg_farmer_notif_prefs_updated_at
    before update on public.farmer_notification_preferences
    for each row execute function public.set_notif_updated_at();

-- 11. Helper RPC: Mark all visible notifications read for a farmer
create or replace function public.mark_all_farmer_notifications_read(p_farmer_id uuid)
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
    v_count integer;
begin
    update public.notifications
    set is_read = true,
        read_at = coalesce(read_at, now())
    where farmer_id = p_farmer_id
      and deleted_by_farmer = false
      and is_read = false;
    get diagnostics v_count = row_count;
    return v_count;
end;
$$;

-- 12. Row-Level Security (RLS) & Least-Privilege Grants
alter table public.push_subscriptions enable row level security;
alter table public.farmer_notification_preferences enable row level security;
alter table public.payment_reminder_settings enable row level security;
alter table public.farmer_offers enable row level security;
alter table public.business_settings enable row level security;
alter table public.notification_category_settings enable row level security;
alter table public.notification_campaigns enable row level security;
alter table public.notification_delivery_logs enable row level security;

-- Lock admin/internal tables from direct anon/authenticated access (accessed strictly via service-role backend)
drop policy if exists "deny_all_reminder_settings" on public.payment_reminder_settings;
create policy "deny_all_reminder_settings"
    on public.payment_reminder_settings for all to anon, authenticated
    using (false) with check (false);

drop policy if exists "deny_all_farmer_offers" on public.farmer_offers;
create policy "deny_all_farmer_offers"
    on public.farmer_offers for all to anon, authenticated
    using (false) with check (false);

drop policy if exists "deny_all_business_settings" on public.business_settings;
create policy "deny_all_business_settings"
    on public.business_settings for all to anon, authenticated
    using (false) with check (false);

drop policy if exists "deny_all_notif_categories" on public.notification_category_settings;
create policy "deny_all_notif_categories"
    on public.notification_category_settings for all to anon, authenticated
    using (false) with check (false);

drop policy if exists "deny_all_notif_campaigns" on public.notification_campaigns;
create policy "deny_all_notif_campaigns"
    on public.notification_campaigns for all to anon, authenticated
    using (false) with check (false);

drop policy if exists "deny_all_notif_delivery_logs" on public.notification_delivery_logs;
create policy "deny_all_notif_delivery_logs"
    on public.notification_delivery_logs for all to anon, authenticated
    using (false) with check (false);

-- Ensure farmers can only read their own non-deleted notifications via JWT claim `farmer_id`
-- (Matches supabase/schema.sql & 20261221_full_core_postgresql.sql; avoids non-existent auth_user_id)
drop policy if exists "notifications_select_own" on public.notifications;
create policy "notifications_select_own"
    on public.notifications for select to authenticated
    using (
        deleted_by_farmer = false
        and farmer_id::text = auth.jwt() ->> 'farmer_id'
    );

-- Ensure farmers can only view their own push device registrations (never other farmers' tokens)
drop policy if exists "deny_all_push_subscriptions" on public.push_subscriptions;
drop policy if exists "push_subs_select_own" on public.push_subscriptions;
create policy "push_subs_select_own"
    on public.push_subscriptions for select to authenticated
    using (farmer_id::text = auth.jwt() ->> 'farmer_id');

-- Ensure farmers can only view their own preferences
drop policy if exists "deny_all_farmer_notif_prefs" on public.farmer_notification_preferences;
drop policy if exists "farmer_notif_prefs_select_own" on public.farmer_notification_preferences;
create policy "farmer_notif_prefs_select_own"
    on public.farmer_notification_preferences for select to authenticated
    using (farmer_id::text = auth.jwt() ->> 'farmer_id');

-- Least-privilege table grants
revoke all on public.payment_reminder_settings, public.farmer_offers, public.business_settings,
    public.notification_category_settings, public.notification_campaigns,
    public.notification_delivery_logs from anon, authenticated;
revoke insert, update, delete on public.push_subscriptions, public.farmer_notification_preferences,
    public.notifications from anon, authenticated;

grant select, insert, update, delete on
    public.push_subscriptions, public.farmer_notification_preferences,
    public.payment_reminder_settings, public.farmer_offers, public.business_settings,
    public.notification_category_settings, public.notification_campaigns,
    public.notification_delivery_logs to service_role;

-- Revoke execute from public/anon on service-role RPC
revoke all on function public.mark_all_farmer_notifications_read(uuid) from public, anon, authenticated;
grant execute on function public.mark_all_farmer_notifications_read(uuid) to service_role;

commit;
