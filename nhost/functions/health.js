import { createSkasApp } from './_shared/app.js';
import {
  builtinJwt,
  getInvocationId,
  logSafeFunctionError,
  sendWebResponseToExpress,
} from './_shared/nhostBridge.js';

/**
 * Nhost Serverless Function 2: Live Health & Schema Readiness Probe
 * Endpoint: https://<subdomain>.functions.<region>.nhost.run/v1/health
 */
export default async function handler(req, res) {
  const invocationId = getInvocationId(req);
  if (typeof res.setHeader === 'function') {
    res.setHeader('X-Invocation-Id', invocationId);
  }
  let stage = 'app_init';
  try {
    const { app } = createSkasApp({ jwt: builtinJwt, mountPrefixes: [] });
    const method = String(req?.method || 'GET').toUpperCase() === 'OPTIONS' ? 'OPTIONS' : 'GET';
    const headers = { Accept: 'application/json', 'x-request-id': invocationId };
    if (req?.headers?.origin) headers.Origin = String(req.headers.origin);
    stage = 'route_dispatch';
    const webReq = new Request('https://functions.nhost.run/api/health', { method, headers });
    const webRes = await app.handle(webReq);
    stage = 'response_write';
    await sendWebResponseToExpress(webRes, res);
  } catch (err) {
    logSafeFunctionError('health', invocationId, err, stage);
    if (!res.headersSent) {
      res.status(500).json({
        ok: false,
        provider: 'nhost-postgres',
        error: 'Health probe failed.',
        invocation_id: invocationId,
        stage,
      });
    }
  }
}
