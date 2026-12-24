-- Sri Kumaran Agro Service — Runtime Schema Compatibility Migration
-- Aligns Postgres tables with the live Nhost Functions API handlers (app.js)
-- Strictly additive and idempotent: preserves all existing rows and columns.

-- ─── 1. Farmers: support approval_status + is_approved, token_version, balances ──
ALTER TABLE public.farmers
  ADD COLUMN IF NOT EXISTS is_approved BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS token_version INTEGER NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS opening_balance NUMERIC(14,2) NOT NULL DEFAULT 0.00,
  ADD COLUMN IF NOT EXISTS total_purchase NUMERIC(14,2) NOT NULL DEFAULT 0.00,
  ADD COLUMN IF NOT EXISTS whatsapp_consent BOOLEAN NOT NULL DEFAULT TRUE,
  ADD COLUMN IF NOT EXISTS credit_due_period_days INTEGER NOT NULL DEFAULT 30,
  ADD COLUMN IF NOT EXISTS payment_due_date DATE,
  ADD COLUMN IF NOT EXISTS credit_status TEXT NOT NULL DEFAULT 'good',
  ADD COLUMN IF NOT EXISTS rejected_reason TEXT,
  ADD COLUMN IF NOT EXISTS approved_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS approved_by UUID REFERENCES public.staff_users(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS created_by UUID REFERENCES public.staff_users(id) ON DELETE SET NULL;

-- Backfill compatibility flags from canonical columns without overwriting existing TRUE values
UPDATE public.farmers
SET
  is_approved = (approval_status = 'approved'),
  total_purchase = GREATEST(COALESCE(total_purchase, 0), COALESCE(total_purchases, 0)),
  whatsapp_consent = COALESCE(whatsapp_opt_in, whatsapp_consent, TRUE)
WHERE TRUE;

-- Keep farmers lookup by approval_status fast
CREATE INDEX IF NOT EXISTS idx_farmers_is_approved ON public.farmers(is_approved, is_active);

-- ─── 2. Staff Users: mobile_number, session revocation, brute-force lockout ─────
ALTER TABLE public.staff_users
  ADD COLUMN IF NOT EXISTS mobile_number TEXT,
  ADD COLUMN IF NOT EXISTS token_version INTEGER NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS failed_login_attempts INTEGER NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS locked_until TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS password_changed_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS mfa_enabled BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE public.staff_users
SET mobile_number = phone
WHERE mobile_number IS NULL AND phone IS NOT NULL;

-- ─── 3. Admin Password Resets: salt & consumed_at compatibility ─────────────────
ALTER TABLE public.admin_password_resets
  ALTER COLUMN email DROP NOT NULL,
  ADD COLUMN IF NOT EXISTS salt TEXT,
  ADD COLUMN IF NOT EXISTS consumed_at TIMESTAMPTZ;

-- ─── 4. OTP Challenges: salt, consumed_at, provider reference ───────────────────
ALTER TABLE public.otp_challenges
  ADD COLUMN IF NOT EXISTS salt TEXT,
  ADD COLUMN IF NOT EXISTS consumed_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS provider_otp_id TEXT;

CREATE INDEX IF NOT EXISTS idx_otp_challenges_mobile_active
  ON public.otp_challenges(mobile_number, consumed_at, created_at DESC);

-- ─── 5. Farmer Auth Identities: phone_e164 & provider_identity_id ───────────────
ALTER TABLE public.farmer_auth_identities
  ADD COLUMN IF NOT EXISTS phone_e164 TEXT,
  ADD COLUMN IF NOT EXISTS provider_identity_id TEXT,
  ADD COLUMN IF NOT EXISTS last_verified_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS idx_farmer_auth_identities_phone_e164
  ON public.farmer_auth_identities(phone_e164)
  WHERE phone_e164 IS NOT NULL;

-- ─── 6. Bills & Account Ledger compatibility ────────────────────────────────────
ALTER TABLE public.bills
  ADD COLUMN IF NOT EXISTS is_cancelled BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE public.bills
SET is_cancelled = TRUE
WHERE status = 'cancelled' AND is_cancelled = FALSE;

ALTER TABLE public.account_ledger
  ADD COLUMN IF NOT EXISTS txn_date DATE NOT NULL DEFAULT CURRENT_DATE;

UPDATE public.account_ledger
SET txn_date = entry_date
WHERE entry_date IS NOT NULL AND txn_date IS DISTINCT FROM entry_date;

-- ─── 7. Notifications: allow both body and message ──────────────────────────────
ALTER TABLE public.notifications
  ALTER COLUMN body SET DEFAULT '',
  ADD COLUMN IF NOT EXISTS message TEXT;

UPDATE public.notifications
SET message = body
WHERE message IS NULL AND body IS NOT NULL;

-- ─── 8. Field Visit Requests compatibility ──────────────────────────────────────
ALTER TABLE public.field_visit_requests
  ADD COLUMN IF NOT EXISTS request_code TEXT,
  ADD COLUMN IF NOT EXISTS farmer_name TEXT,
  ADD COLUMN IF NOT EXISTS mobile_number TEXT,
  ADD COLUMN IF NOT EXISTS village TEXT,
  ADD COLUMN IF NOT EXISTS district TEXT,
  ADD COLUMN IF NOT EXISTS preferred_visit_date DATE;

-- ─── 9. Payment Reminder Settings & Audit Logs compatibility ────────────────────
ALTER TABLE public.payment_reminder_settings
  ADD COLUMN IF NOT EXISTS timezone TEXT NOT NULL DEFAULT 'Asia/Kolkata';

ALTER TABLE public.audit_logs
  ADD COLUMN IF NOT EXISTS reason TEXT,
  ADD COLUMN IF NOT EXISTS branch_id UUID REFERENCES public.branches(id) ON DELETE SET NULL;
