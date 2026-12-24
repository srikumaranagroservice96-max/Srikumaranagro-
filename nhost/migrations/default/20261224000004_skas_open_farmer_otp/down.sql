-- Rollback for 20261224000004_skas_open_farmer_otp (keeps data intact)
DROP INDEX IF EXISTS idx_farmers_review_queue;
DROP INDEX IF EXISTS idx_farmers_phone_e164_unique;

ALTER TABLE public.farmers
  DROP COLUMN IF EXISTS phone_verified_at,
  DROP COLUMN IF EXISTS phone_e164,
  DROP COLUMN IF EXISTS profile_completed,
  DROP COLUMN IF EXISTS state,
  DROP COLUMN IF EXISTS block_taluk;
