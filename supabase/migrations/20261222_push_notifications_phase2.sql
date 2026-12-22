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

commit;
