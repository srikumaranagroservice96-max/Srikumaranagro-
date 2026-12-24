import { createSkasApp } from './_shared/app.js';
import {
  builtinJwt,
  expressReqToWebRequest,
  getInvocationId,
  logSafeFunctionError,
  sendWebResponseToExpress,
} from './_shared/nhostBridge.js';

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
  const invocationId = getInvocationId(req);
  if (typeof res.setHeader === 'function') {
    res.setHeader('X-Invocation-Id', invocationId);
  }
  let stage = 'request_conversion';
  try {
    const webReq = expressReqToWebRequest(req, ['/v1/api', '/api'], { defaultApiPrefix: true });
    stage = 'app_init';
    const { app } = getApp();
    stage = 'route_dispatch';
    const webRes = await app.handle(webReq);
    stage = 'response_write';
    await sendWebResponseToExpress(webRes, res);
  } catch (err) {
    logSafeFunctionError('api', invocationId, err, stage);
    if (!res.headersSent) {
      res.status(500).json({
        error: 'Internal Nhost API error.',
        invocation_id: invocationId,
        stage,
      });
    }
  }
}
