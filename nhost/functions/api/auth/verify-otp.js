import { createSkasApp } from '../../_shared/app.js';
import {
  builtinJwt,
  expressReqToWebRequest,
  getInvocationId,
  logSafeFunctionError,
  sendWebResponseToExpress,
} from '../../_shared/nhostBridge.js';

let cachedApp = null;
function getApp() {
  if (!cachedApp) cachedApp = createSkasApp({ jwt: builtinJwt, mountPrefixes: [] });
  return cachedApp;
}

export default async function handler(req, res) {
  const invocationId = getInvocationId(req);
  if (typeof res.setHeader === 'function') res.setHeader('X-Invocation-Id', invocationId);
  let stage = 'request_conversion';
  try {
    const rawReq = {
      method: req.method,
      headers: req.headers,
      body: req.body,
      originalUrl: '/api/auth/verify-otp',
      url: '/api/auth/verify-otp',
    };
    const webReq = expressReqToWebRequest(rawReq, [], { defaultApiPrefix: false });
    stage = 'app_init';
    const { app } = getApp();
    stage = 'route_dispatch';
    const webRes = await app.handle(webReq);
    stage = 'response_write';
    await sendWebResponseToExpress(webRes, res);
  } catch (err) {
    logSafeFunctionError('auth/verify-otp', invocationId, err, stage);
    if (!res.headersSent) {
      res.status(500).json({ error: 'Unable to verify OTP.', invocation_id: invocationId, stage });
    }
  }
}
