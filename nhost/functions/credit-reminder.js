import { createSkasApp } from './_shared/app.js';
import { verifyCronSecret } from './_shared/cronAuth.js';
import { builtinJwt, expressReqToWebRequest } from './_shared/nhostBridge.js';

/**
 * Nhost Serverless Function 3: CRON-protected Credit Reminder Worker
 * Triggered every 15 minutes by Hasura Cron Trigger (x-cron-secret verified).
 */
export default async function handler(req, res) {
  const webReq = expressReqToWebRequest(req, ['/v1/credit-reminder']);
  const auth = verifyCronSecret(webReq);
  if (!auth.ok) {
    return res.status(auth.status || 401).json({ error: auth.error || 'Unauthorized cron trigger.' });
  }
  try {
    const skas = createSkasApp({ jwt: builtinJwt, mountPrefixes: [] });
    if (!skas.backendConfigured) {
      return res.status(503).json({ ok: false, error: 'Nhost database not configured.' });
    }
    const result = await skas.runAutomatedCreditReminderScheduler({
      triggerSource: 'auto_cron',
      force: Boolean(req.body?.force),
    });
    return res.status(200).json({ ok: true, job: 'credit-reminder', result });
  } catch (err) {
    return res.status(500).json({ ok: false, error: err?.message || 'Credit reminder job failed.' });
  }
}
