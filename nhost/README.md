# Sri Kumaran Agro Service — Nhost Free Setup & Deployment Guide

## 1. Nhost Free Plan Limits & Important Notes
- **PostgreSQL:** 1 GB
- **Storage:** 1 GB (3 private buckets: `bill-pdfs`, `payment-receipts`, `farmer-documents`)
- **Bandwidth / Egress:** 5 GB / month
- **Serverless Functions:** Up to 10 (this app deploys **10**: `api`, `health`, `api/health`, `api/auth/send-otp`, `api/auth/verify-otp`, `api/auth/refresh`, `api/auth/logout`, `credit-reminder`, `push-send`, `whatsapp-service`)
- **Active Projects:** 1 active project per Free organization
- **Auto-Pause:** Free projects pause after **7 days of inactivity** and can be unpaused in the Nhost Dashboard.

## 2. Create Your Nhost Project
1. Sign up at [https://nhost.io/](https://nhost.io/) and create a new **Free** project (select closest region, e.g. `ap-south-1` for Tamil Nadu / India).
2. Copy your public **Subdomain** and **Region** from the project dashboard.
3. Connect this Git repository in **Nhost Dashboard → Settings → Git** (deploy root: `nhost/`), OR deploy via the Nhost CLI:
   ```bash
   nhost login
   nhost link
   nhost up   # local dev verification
   ```

## 3. Configure Server-Side Secrets (Nhost Dashboard → Settings → Environment Variables)
Never place these inside the Android APK, `admin-web/`, or `pwa/`:
- `JWT_SECRET` (random >= 32 chars)
- `CRON_SECRET` (random >= 32 chars)
- `MINIMOTH_API_KEY` (real MiniMoth OTP key)
- `ALLOWED_ORIGIN` (comma-separated HTTPS origins of your Admin Web & PWA)
- `ADMIN_WEB_URL`
- `PUBLIC_BASE_URL` (`https://<subdomain>.functions.<region>.nhost.run/v1/api`)
- Optional: `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_APP_SECRET`, `WHATSAPP_WEBHOOK_VERIFY_TOKEN`, `FCM_SERVICE_ACCOUNT_JSON`, `RESEND_API_KEY`, `RESEND_FROM_EMAIL`

*(Nhost automatically injects `NHOST_SUBDOMAIN`, `NHOST_REGION`, `NHOST_ADMIN_SECRET`, `HASURA_GRAPHQL_ADMIN_SECRET`, and `HASURA_GRAPHQL_DATABASE_URL`.)*

## 4. Apply Schema, Migrate Data & Provision Master Admin
1. Migrations in `nhost/migrations/default/20261224000001_skas_schema/up.sql` and Hasura metadata in `nhost/metadata/` apply automatically on Git deploy (or via `nhost config apply`).
2. Import existing records (keep original backup untouched until verified!):
   ```bash
   node nhost/migration/import_nhost.mjs ./your_backup_export.json
   node nhost/migration/reconcile_migration.mjs ./your_backup_export.json
   ```
3. Provision the initial Master Admin (idempotent, never uses a default password):
   ```bash
   MASTER_ADMIN_EMAIL=... MASTER_ADMIN_PASSWORD=... node nhost/scripts/provision_master_admin.mjs
   ```
4. Verify live deployment:
   ```bash
   node nhost/scripts/verify_nhost.mjs
   ```

## 5. Configure Clients (Public Values Only!)
- **Android APK (AI Studio Secrets panel):**
  - `NHOST_SUBDOMAIN=<your-subdomain>`
  - `NHOST_REGION=<your-region>`
  - `API_BASE_URL=https://<subdomain>.functions.<region>.nhost.run/v1/api/`
- **Admin Website (`admin-web/config.js`):** set `NHOST_SUBDOMAIN`, `NHOST_REGION`, and `API_BASE_URL`.
- **Farmer PWA (`pwa/index.html`):** set `<meta name="skas-nhost-subdomain">`, `<meta name="skas-nhost-region">`, and `<meta name="skas-api-base">`.

## 6. Rollback Procedure
- Rollback schema SQL is located at `nhost/migrations/default/20261224000001_skas_schema/down.sql`.
- Never delete your original database backup until `reconcile_migration.mjs` exits `0` with zero row-count mismatches and zero paise drift.
