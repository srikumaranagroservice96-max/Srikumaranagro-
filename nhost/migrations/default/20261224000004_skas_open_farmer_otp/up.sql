-- Sri Kumaran Agro Service — Open Farmer OTP Login & Profile Completion Migration
-- Allows any farmer with a verified Indian mobile number to sign in via MiniMoth OTP.
-- New farmers start with approval_status = 'new' (or 'pending_review' after profile completion),
-- can access their own dashboard, and require admin approval only for business-verified features.
-- Strictly additive and idempotent: preserves all existing farmer records and balances.

ALTER TABLE public.farmers
  ADD COLUMN IF NOT EXISTS block_taluk TEXT,
  ADD COLUMN IF NOT EXISTS state TEXT DEFAULT 'Tamil Nadu',
  ADD COLUMN IF NOT EXISTS profile_completed BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS phone_e164 TEXT,
  ADD COLUMN IF NOT EXISTS phone_verified_at TIMESTAMPTZ;

-- Expand approval_status check constraint to include 'new' and 'pending_review'
DO $$
DECLARE
  r RECORD;
BEGIN
  FOR r IN
    SELECT conname
    FROM pg_constraint
    WHERE conrelid = 'public.farmers'::regclass
      AND contype = 'c'
      AND pg_get_constraintdef(oid) ILIKE '%approval_status%'
  LOOP
    EXECUTE format('ALTER TABLE public.farmers DROP CONSTRAINT %I', r.conname);
  END LOOP;
END $$;

ALTER TABLE public.farmers
  ADD CONSTRAINT farmers_approval_status_check
  CHECK (approval_status IN ('new', 'pending_review', 'pending', 'approved', 'rejected', 'suspended'));

-- Backfill normalized E.164 phone numbers where mobile_number contains a valid 10-digit Indian mobile
UPDATE public.farmers
SET phone_e164 = '+91' || RIGHT(REGEXP_REPLACE(mobile_number, '\D', '', 'g'), 10)
WHERE phone_e164 IS NULL
  AND LENGTH(REGEXP_REPLACE(mobile_number, '\D', '', 'g')) >= 10
  AND RIGHT(REGEXP_REPLACE(mobile_number, '\D', '', 'g'), 10) ~ '^[6-9][0-9]{9}$';

-- Existing farmers with non-empty names are already onboarded and should not be interrupted
UPDATE public.farmers
SET profile_completed = TRUE
WHERE profile_completed = FALSE
  AND approval_status IN ('approved', 'pending', 'pending_review')
  AND LENGTH(TRIM(COALESCE(full_name, ''))) >= 2;

-- Enforce one farmer account per verified E.164 phone number at the database layer
CREATE UNIQUE INDEX IF NOT EXISTS idx_farmers_phone_e164_unique
  ON public.farmers(phone_e164)
  WHERE phone_e164 IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_farmers_review_queue
  ON public.farmers(approval_status, profile_completed, created_at DESC);
