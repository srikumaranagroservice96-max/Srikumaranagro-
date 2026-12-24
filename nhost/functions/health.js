import { createSkasApp } from './_shared/app.js';
import { builtinJwt, sendWebResponseToExpress } from './_shared/nhostBridge.js';

/**
 * Nhost Serverless Function 2: Live Health & Schema Readiness Probe
 * Endpoint: https://<subdomain>.functions.<region>.nhost.run/v1/health
 */
export default async function handler(req, res) {
  try {
    const { app } = createSkasApp({ jwt: builtinJwt, mountPrefixes: [] });
    const webReq = new Request('https://functions.nhost.run/api/health', {
      method: 'GET',
      headers: { Accept: 'application/json' },
    });
    const webRes = await app.handle(webReq);
    await sendWebResponseToExpress(webRes, res);
  } catch (err) {
    res.status(500).json({
      ok: false,
      provider: 'nhost-postgres',
      error: err?.message || 'Health probe failed.',
    });
  }
}
