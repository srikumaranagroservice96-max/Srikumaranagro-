import { createSkasApp } from './_shared/app.js';
import { verifyCronSecret } from './_shared/cronAuth.js';
import { builtinJwt, expressReqToWebRequest } from './_shared/nhostBridge.js';

/**
 * Nhost Serverless Function 4: CRON-protected Push Notification Campaign Dispatcher
 * Triggered every 5 minutes by Hasura Cron Trigger (FCM HTTP v1 transport).
 */
export default async function handler(req, res) {
  const webReq = expressReqToWebRequest(req, ['/v1/push-send']);
  const auth = verifyCronSecret(webReq);
  if (!auth.ok) {
    return res.status(auth.status || 401).json({ error: auth.error || 'Unauthorized cron trigger.' });
  }
  try {
    const skas = createSkasApp({ jwt: builtinJwt, mountPrefixes: [] });
    if (!skas.backendConfigured) {
      return res.status(503).json({ ok: false, error: 'Nhost database not configured.' });
    }
    await skas.processDueScheduledCampaigns();
    return res.status(200).json({ ok: true, job: 'push-send', fcm_configured: skas.isFcmConfigured() });
  } catch (err) {
    return res.status(500).json({ ok: false, error: err?.message || 'Push campaign dispatch failed.' });
  }
}
