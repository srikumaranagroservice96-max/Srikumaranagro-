import { createSkasApp } from './_shared/app.js';
import { verifyCronSecret } from './_shared/cronAuth.js';
import { builtinJwt, expressReqToWebRequest, sendWebResponseToExpress } from './_shared/nhostBridge.js';

/**
 * Nhost Serverless Function 5: WhatsApp Retry Queue Worker + Signed Webhook Entrypoint
 * - POST (with x-cron-secret): runs processDueWhatsAppRetries()
 * - GET/POST (without cron header): routes to Meta webhook verification/handler (/api/webhooks/whatsapp)
 */
export default async function handler(req, res) {
  try {
    const skas = createSkasApp({ jwt: builtinJwt, mountPrefixes: [] });
    const hasCron = Boolean(req.headers?.['x-cron-secret']);
    if (hasCron) {
      const webReq = expressReqToWebRequest(req, ['/v1/whatsapp-service']);
      const auth = verifyCronSecret(webReq);
      if (!auth.ok) {
        return res.status(auth.status || 401).json({ error: auth.error || 'Unauthorized cron trigger.' });
      }
      if (!skas.backendConfigured) {
        return res.status(503).json({ ok: false, error: 'Nhost database not configured.' });
      }
      await skas.processDueWhatsAppRetries();
      return res.status(200).json({ ok: true, job: 'whatsapp-retries', whatsapp_configured: skas.isWhatsAppConfigured() });
    }

    const webReq = expressReqToWebRequest(req, ['/v1/whatsapp-service']);
    const u = new URL(webReq.url);
    u.pathname = '/api/webhooks/whatsapp';
    const whReq = new Request(u.toString(), webReq);
    const webRes = await skas.app.handle(whReq);
    return await sendWebResponseToExpress(webRes, res);
  } catch (err) {
    return res.status(500).json({ ok: false, error: err?.message || 'WhatsApp service error.' });
  }
}
