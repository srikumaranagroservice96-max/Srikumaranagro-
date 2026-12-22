-- ============================================================================
-- SRI KUMARAN AGRO SERVICE — AUTOMATED CREDIT REMINDER SYSTEM PHASE 3
-- File: supabase/migrations/20261223_credit_reminder_system_phase3.sql
--
-- Strictly additive & idempotent. Run AFTER:
--   1. 20261221_push_notifications_system.sql
--   2. 20261222_push_notifications_phase2.sql
--
-- Reuses existing tables:
--   public.farmers, public.bills, public.payments, public.account_ledger,
--   public.notifications, public.notification_delivery_logs,
--   public.payment_reminder_settings
--
-- Adds ONLY missing Phase 3 functionality:
--   - Farmer reminder pause flags
--   - Quiet hours & Asia/Kolkata scheduler settings
--   - Configurable 6-stage credit reminder rules
--   - Per-bill reminder schedule records with DB unique dedup keys
--   - Scheduler execution history & strict RLS policies
-- ============================================================================

begin;

-- 1. Allow Admin to pause/resume credit reminders for individual farmers
alter table public.farmers
    add column if not exists reminders_paused boolean not null default false,
    add column if not exists reminders_paused_reason text,
    add column if not exists reminders_paused_at timestamptz,
    add column if not exists reminders_paused_by uuid references public.staff_users(id) on delete set null;

-- 2. Extend payment_reminder_settings with quiet hours (Asia/Kolkata) & auto scheduler toggle
alter table public.payment_reminder_settings
    add column if not exists quiet_hours_start integer not null default 21,
    add column if not exists quiet_hours_end integer not null default 8,
    add column if not exists timezone text not null default 'Asia/Kolkata',
    add column if not exists auto_scheduler_enabled boolean not null default true,
    add column if not exists default_due_days integer not null default 30;

do $$
begin
    if not exists (
        select 1 from pg_constraint
        where conname = 'reminder_quiet_hours_range'
          and conrelid = 'public.payment_reminder_settings'::regclass
    ) then
        alter table public.payment_reminder_settings
            add constraint reminder_quiet_hours_range
            check (
                quiet_hours_start >= 0 and quiet_hours_start <= 23
                and quiet_hours_end >= 0 and quiet_hours_end <= 23
            );
    end if;
end $$;

-- 3. NEW TABLE: Configurable 6-stage credit reminder schedule rules
create table if not exists public.credit_reminder_stage_configs (
    stage_key text primary key,
    display_name text not null,
    day_offset integer not null, -- negative = days before due, 0 = on due date, positive = days overdue
    is_enabled boolean not null default true,
    push_enabled boolean not null default true,
    priority text not null default 'normal' check (priority in ('low', 'normal', 'high')),
    title_en text not null,
    title_ta text not null,
    sort_order integer not null default 0,
    updated_by uuid references public.staff_users(id) on delete set null,
    updated_at timestamptz not null default now()
);

insert into public.credit_reminder_stage_configs
    (stage_key, display_name, day_offset, is_enabled, push_enabled, priority, title_en, title_ta, sort_order)
values
    ('before_3',   '3 Days Before Due Date', -3, true, true, 'normal', 'Payment Due Reminder',        'கட்டண கெடு நினைவூட்டல்',        1),
    ('on_due',     'On Due Date',             0, true, true, 'high',   'Payment Due Today',           'இன்று கட்டண கெடு தேதி',         2),
    ('after_3',    '3 Days After Due Date',   3, true, true, 'normal', 'Payment Due Reminder',        'கட்டண நினைவூட்டல்',            3),
    ('overdue_7',  '7 Days Overdue',          7, true, true, 'high',   'Outstanding Credit Alert',    'நிலுவைக் கடன் எச்சரிக்கை',       4),
    ('overdue_15', '15 Days Overdue',        15, true, true, 'high',   'Outstanding Credit Alert',    'முக்கிய கடன் நிலுவை எச்சரிக்கை', 5),
    ('overdue_30', '30 Days Overdue',        30, true, true, 'high',   'Urgent Overdue Credit Alert', 'அவசர நிலுவைக் கடன் எச்சரிக்கை',  6)
on conflict (stage_key) do nothing;

-- 4. NEW TABLE: Per-bill reminder schedule records with DB duplicate prevention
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

create index if not exists idx_credit_sched_due_pending
    on public.credit_reminder_schedules (status, scheduled_for_date)
    where status in ('pending', 'failed');

create index if not exists idx_credit_sched_bill
    on public.credit_reminder_schedules (bill_id);

create index if not exists idx_credit_sched_farmer
    on public.credit_reminder_schedules (farmer_id, created_at desc);

-- 5. NEW TABLE: Scheduler execution audit/history table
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

create index if not exists idx_credit_exec_logs_time
    on public.credit_reminder_execution_logs (executed_at desc);

-- 6. updated_at triggers
drop trigger if exists trg_credit_stage_updated_at on public.credit_reminder_stage_configs;
create trigger trg_credit_stage_updated_at
    before update on public.credit_reminder_stage_configs
    for each row execute function public.set_notif_updated_at();

drop trigger if exists trg_credit_sched_updated_at on public.credit_reminder_schedules;
create trigger trg_credit_sched_updated_at
    before update on public.credit_reminder_schedules
    for each row execute function public.set_notif_updated_at();

-- 7. Strict RLS: Farmers cannot edit credit amounts, reminder configs, or reminder history
alter table public.credit_reminder_stage_configs enable row level security;
alter table public.credit_reminder_schedules enable row level security;
alter table public.credit_reminder_execution_logs enable row level security;

drop policy if exists "deny_all_credit_stage_configs" on public.credit_reminder_stage_configs;
create policy "deny_all_credit_stage_configs"
    on public.credit_reminder_stage_configs for all to anon, authenticated
    using (false) with check (false);

drop policy if exists "deny_all_credit_schedules" on public.credit_reminder_schedules;
create policy "deny_all_credit_schedules"
    on public.credit_reminder_schedules for all to anon, authenticated
    using (false) with check (false);

drop policy if exists "deny_all_credit_exec_logs" on public.credit_reminder_execution_logs;
create policy "deny_all_credit_exec_logs"
    on public.credit_reminder_execution_logs for all to anon, authenticated
    using (false) with check (false);

-- Helpful index on bills for fast overdue aging & scheduler queries
create index if not exists idx_bills_unpaid_due
    on public.bills (due_date, balance_due)
    where is_cancelled = false and balance_due > 0;

commit;
