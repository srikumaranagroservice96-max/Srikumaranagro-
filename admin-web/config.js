/**
 * Sri Kumaran Agro Service — Admin Website Nhost Public Configuration
 *
 * SECURITY:
 * - Only put PUBLIC Nhost project identifiers or your public HTTPS Functions URL here.
 * - NEVER put NHOST_ADMIN_SECRET, HASURA_GRAPHQL_ADMIN_SECRET, JWT_SECRET, CRON_SECRET,
 *   DATABASE_URL, MINIMOTH_API_KEY, WHATSAPP_ACCESS_TOKEN, or RESEND_API_KEY in this file.
 */
window.SKAS_ADMIN_CONFIG = Object.freeze({
  NHOST_SUBDOMAIN: 'YOUR_NHOST_SUBDOMAIN',
  NHOST_REGION: 'YOUR_NHOST_REGION',
  // Optional explicit override (e.g. https://<subdomain>.functions.<region>.nhost.run/v1)
  API_BASE_URL: 'https://YOUR_NHOST_SUBDOMAIN.functions.YOUR_NHOST_REGION.nhost.run/v1',
  AUTO_REFRESH_MS: 20000,
  REQUEST_TIMEOUT_MS: 20000,
  BRAND_NAME: 'Sri Kumaran Agro Service',
});
