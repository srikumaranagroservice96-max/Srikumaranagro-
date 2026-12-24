import { createSkasApp } from './_shared/app.js';
import { builtinJwt, expressReqToWebRequest, sendWebResponseToExpress } from './_shared/nhostBridge.js';

let cachedApp = null;
function getApp() {
  if (!cachedApp) {
    cachedApp = createSkasApp({ jwt: builtinJwt, mountPrefixes: ['/v1/api'] });
  }
  return cachedApp;
}

/**
 * Nhost Serverless Function 1: Unified SKAS API Gateway (195 routes)
 * Endpoint: https://<subdomain>.functions.<region>.nhost.run/v1/api/...
 */
export default async function handler(req, res) {
  try {
    const webReq = expressReqToWebRequest(req, ['/v1/api', '/api'], { defaultApiPrefix: true });
    const { app } = getApp();
    const webRes = await app.handle(webReq);
    await sendWebResponseToExpress(webRes, res);
  } catch (err) {
    res.status(500).json({ error: err?.message || 'Internal Nhost API error.' });
  }
}
