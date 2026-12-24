# Sri Kumaran Agro Service — Separate Admin Website

A responsive, zero-build-step Admin Website that connects directly to the **Nhost Free Serverless Functions (`/nhost/functions/`)** shared with the Farmer Android App and PWA.

Zero Supabase, zero Render, and zero Appwrite dependencies.

## Features Preserved
- Master Admin login, farmer approvals, directory, bills & invoice PDFs, payments & receipt PDFs, credit collection & reminders, digital passbook, corrections, products & inventory, field visits, push notifications, WhatsApp center, reports, staff/RBAC, **Master Admin-only Backend API Configuration**, settings, audit logs, and auth logs.

## 1. Configure `admin-web/config.js`
Set your public Nhost identifiers:
- `NHOST_SUBDOMAIN`: your Nhost project subdomain
- `NHOST_REGION`: your Nhost project region (e.g., `ap-south-1`)
- `API_BASE_URL`: optional explicit override (`https://<subdomain>.functions.<region>.nhost.run/v1`)

> Never put `NHOST_ADMIN_SECRET`, `HASURA_GRAPHQL_ADMIN_SECRET`, `JWT_SECRET`, `CRON_SECRET`, `DATABASE_URL`, `MINIMOTH_API_KEY`, `WHATSAPP_ACCESS_TOKEN`, or `RESEND_API_KEY` in `admin-web/`.

## 2. Host Over HTTPS
Serve `/admin-web/` statically over HTTPS and add that origin to `ALLOWED_ORIGIN` and `ADMIN_WEB_URL` in **Nhost Dashboard → Settings → Secrets**.
