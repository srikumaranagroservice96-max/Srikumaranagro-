# Sri Kumaran Agro Service — Farmer PWA Guide

This package provides the installable Progressive Web App (PWA) companion alongside the native Jetpack Compose Android app (`com.aistudio.srikumaranagro.krtnvp`). It connects to the **Nhost Free Serverless Functions (`/nhost/functions/`)**.

Zero Supabase, zero Render, and zero Appwrite dependencies.

## Configuration
Set your public Nhost identifiers in `pwa/index.html`:
```html
<meta name="skas-nhost-subdomain" content="YOUR_NHOST_SUBDOMAIN" />
<meta name="skas-nhost-region" content="YOUR_NHOST_REGION" />
<meta name="skas-api-base" content="https://YOUR_NHOST_SUBDOMAIN.functions.YOUR_NHOST_REGION.nhost.run/v1" />
```
*(Never put `NHOST_ADMIN_SECRET`, `JWT_SECRET`, `CRON_SECRET`, `DATABASE_URL`, or SMS/WhatsApp secrets in `/pwa/` or the APK.)*

Serve `/pwa/` over **HTTPS** on any static host and add that origin to `ALLOWED_ORIGIN` in **Nhost Dashboard → Settings → Secrets**.
