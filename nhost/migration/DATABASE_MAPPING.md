# Sri Kumaran Agro Service — Nhost Migration Mapping

| Layer | Legacy Architecture | Nhost Free Architecture |
|---|---|---|
| Database | PostgreSQL / Server Adapter | Nhost Managed PostgreSQL 16 (`NUMERIC(14,2)` currency) |
| Data API | REST / PostgREST | Hasura GraphQL (`/v1/graphql`) accessed server-side via Nhost Functions |
| Auth & RBAC | Legacy JWT / Auth | Nhost Auth (`signUp.enabled = false`) + Hasura row/column permissions + server HS256 JWT for MiniMoth OTP |
| File Storage | Private Buckets | Nhost Storage private buckets (`bill-pdfs`, `payment-receipts`, `farmer-documents`) + HMAC expiring download tokens |
| Serverless Backend | Express / Edge Functions | **5 Nhost Functions** (within 10-function Free limit): `api`, `health`, `credit-reminder`, `push-send`, `whatsapp-service` |
| Scheduled Jobs | External Cron | Hasura Cron Triggers (`nhost/metadata/cron_triggers.yaml`) protected by `CRON_SECRET` |
| Atomic Accounting RPCs | 19 PL/pgSQL RPCs | 19 server-side atomic operations (`nhost/functions/_shared/rpcs.js`) with locks & idempotency keys |

## Zero-Trust Security Boundaries
- `NHOST_ADMIN_SECRET` / `HASURA_GRAPHQL_ADMIN_SECRET` live **exclusively** in Nhost Function server environment variables.
- Anonymous role has **zero** Hasura permissions on every table.
- Farmers can **only** `SELECT` their own profile, bills, payments, ledger, notifications, and field visits; all balance/ledger writes occur server-side.
