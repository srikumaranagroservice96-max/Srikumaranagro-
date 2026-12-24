-- Sri Kumaran Agro Service — Server-Side MiniMoth <-> Nhost Farmer Session Bridge
-- Keeps MiniMoth refresh tokens strictly server-side (AES-256-GCM encrypted).
-- Clients hold only the short-lived MiniMoth access token and an opaque refresh handle
-- (HttpOnly Secure cookie on web; Android Keystore AES-256-GCM on native Android).

CREATE TABLE IF NOT EXISTS public.farmer_sessions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  farmer_id UUID NOT NULL REFERENCES public.farmers(id) ON DELETE CASCADE,
  phone_e164 TEXT NOT NULL,
  provider TEXT NOT NULL DEFAULT 'minimoth',
  provider_session_id TEXT,
  provider_identity_id TEXT,
  mm_access_token_enc TEXT,
  mm_refresh_token_enc TEXT,
  client_refresh_hash TEXT NOT NULL UNIQUE,
  expires_at TIMESTAMPTZ NOT NULL,
  revoked_at TIMESTAMPTZ,
  last_rotated_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_farmer_sessions_farmer_active
  ON public.farmer_sessions(farmer_id, revoked_at, expires_at DESC);

CREATE INDEX IF NOT EXISTS idx_farmer_sessions_provider_sid
  ON public.farmer_sessions(provider_session_id)
  WHERE provider_session_id IS NOT NULL;
