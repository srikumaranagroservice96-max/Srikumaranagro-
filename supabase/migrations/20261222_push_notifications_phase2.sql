-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — ADVANCED PUSH NOTIFICATIONS PHASE 2 MIGRATION
-- File: supabase/migrations/20261222_push_notifications_phase2.sql
--
-- Strictly additive & idempotent. Run AFTER 20261221_push_notifications_system.sql.
-- Supabase PostgreSQL ONLY — no Firebase Firestore database.
--
-- Adds missing columns, constraints, indexes, and event categories for:
--   1. Farmer preferred language (English 'en' / Tamil 'ta')
--   2. Notification attachments, sender tracking & language metadata
--   3. Scheduled campaigns & campaign priority/language mode
--   4. New automatic event categories:
--        partial_payment, credit_balance_increased, outstanding_balance_changed
-- ============================================================================

begin;

-- 0. Safety bootstrap: ensure notification & FK prerequisite tables exist
--    (Matches 20261221_push_notifications_system.sql identically; no-ops safely when Phase 1 already ran; zero duplicates)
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
    created_by uuid references public.staff_users(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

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
    created_by uuid references public.staff_users(id) on delete set null,
    created_at timestamptz not null default now(),
    completed_at timestamptz
);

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

-- 1. Farmer preferred notification language (English / Tamil)
alter table public.farmers
    add column if not exists preferred_language text not null default 'en';

do $$
begin
    if not exists (
        select 1 from pg_constraint
        where conname = 'farmers_preferred_language_check'
          and conrelid = 'public.farmers'::regclass
    ) then
        alter table public.farmers
            add constraint farmers_preferred_language_check
            check (preferred_language in ('en', 'ta'));
    end if;
end $$;

create index if not exists idx_farmers_search_mobile
    on public.farmers (mobile_number);

create index if not exists idx_farmers_village_district
    on public.farmers (village, district);

-- 2. Extend public.notifications with language, optional attachment URL & sender info
alter table public.notifications
    add column if not exists language text not null default 'en',
    add column if not exists attachment_url text,
    add column if not exists sent_by uuid references public.staff_users(id) on delete set null,
    add column if not exists sender_name text not null default 'Sri Kumaran Agro Service';

do $$
begin
    if not exists (
        select 1 from pg_constraint
        where conname = 'notifications_language_check'
          and conrelid = 'public.notifications'::regclass
    ) then
        alter table public.notifications
            add constraint notifications_language_check
            check (language in ('en', 'ta'));
    end if;
end $$;

-- 3. Extend public.notification_campaigns for scheduling, language mode, priority,
--    attachments, manual individual farmer alerts & sender display name
alter table public.notification_campaigns
    add column if not exists language_mode text not null default 'preferred',
    add column if not exists priority text not null default 'normal',
    add column if not exists attachment_url text,
    add column if not exists target_type text,
    add column if not exists target_id text,
    add column if not exists scheduled_at timestamptz,
    add column if not exists sender_name text not null default '';

-- Update campaign_type, status, language_mode & priority check constraints safely
do $$
declare
    v_con text;
begin
    for v_con in
        select conname
        from pg_constraint
        where conrelid = 'public.notification_campaigns'::regclass
          and contype = 'c'
          and (
            pg_get_constraintdef(oid) ilike '%campaign_type%'
            or pg_get_constraintdef(oid) ilike '%status%'
            or pg_get_constraintdef(oid) ilike '%language_mode%'
            or pg_get_constraintdef(oid) ilike '%priority%'
          )
    loop
        execute format('alter table public.notification_campaigns drop constraint %I', v_con);
    end loop;

    alter table public.notification_campaigns
        add constraint notification_campaigns_type_check
        check (campaign_type in ('manual', 'offer', 'seasonal_offer', 'announcement', 'credit_reminder', 'payment_alert', 'order_ready'));

    alter table public.notification_campaigns
        add constraint notification_campaigns_status_check
        check (status in ('draft', 'scheduled', 'processing', 'completed', 'partial', 'failed'));

    alter table public.notification_campaigns
        add constraint notification_campaigns_lang_mode_check
        check (language_mode in ('en', 'ta', 'preferred'));

    alter table public.notification_campaigns
        add constraint notification_campaigns_priority_check
        check (priority in ('low', 'normal', 'high'));
end $$;

create index if not exists idx_notif_campaigns_created
    on public.notification_campaigns (created_at desc);

create index if not exists idx_notif_campaigns_scheduled
    on public.notification_campaigns (status, scheduled_at)
    where status = 'scheduled' and scheduled_at is not null;

-- 4. Seed new automatic business event categories
insert into public.notification_category_settings (category_key, display_name, description, is_enabled, push_enabled, is_transactional, default_priority)
values
    ('partial_payment', 'Partial Payment Recorded', 'Automatic alert when a partial payment leaves a remaining balance.', true, true, true, 'high'),
    ('credit_balance_increased', 'Credit Balance Increased', 'Automatic alert when a purchase increases a farmer''s credit balance.', true, true, true, 'high'),
    ('outstanding_balance_changed', 'Outstanding Balance Changed', 'Automatic alert when a farmer''s net account balance changes.', true, true, true, 'normal'),
    ('manual_admin', 'Direct Shop Message', 'Targeted notifications sent directly by Admin to selected farmers.', true, true, false, 'normal')
on conflict (category_key) do nothing;

-- 5. Keep notification_delivery_logs sender visibility easy for Admin History
alter table public.notification_delivery_logs
    add column if not exists sender_name text not null default '',
    add column if not exists language text not null default 'en';

-- 6. Strict RLS & Least-Privilege Grants (complete, properly quoted statements)
alter table public.push_subscriptions enable row level security;
alter table public.farmer_offers enable row level security;
alter table public.notification_category_settings enable row level security;
alter table public.notification_campaigns enable row level security;
alter table public.notification_delivery_logs enable row level security;

drop policy if exists "deny_all_farmer_offers" on public.farmer_offers;
create policy "deny_all_farmer_offers"
    on public.farmer_offers for all to anon, authenticated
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

drop policy if exists "deny_all_push_subscriptions" on public.push_subscriptions;
drop policy if exists "push_subs_select_own" on public.push_subscriptions;
create policy "push_subs_select_own"
    on public.push_subscriptions for select to authenticated
    using (farmer_id::text = auth.jwt() ->> 'farmer_id');

revoke all on public.farmer_offers, public.notification_category_settings,
    public.notification_campaigns, public.notification_delivery_logs
    from anon, authenticated;
revoke insert, update, delete on public.push_subscriptions from anon, authenticated;

grant select, insert, update, delete on
    public.push_subscriptions, public.farmer_offers,
    public.notification_category_settings, public.notification_campaigns,
    public.notification_delivery_logs
    to service_role;

commit;
