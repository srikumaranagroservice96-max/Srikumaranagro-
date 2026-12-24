/**
 * Live Nhost Serverless Function for GET /v1/api/health.
 *
 * Returns HTTP 200 whenever the health handler itself is operational, with
 * separate, secret-free statuses for Functions runtime, Auth, Storage,
 * GraphQL connectivity, PostgreSQL connectivity, MiniMoth configuration,
 * and MiniMoth provider connectivity.
 *
 * Dynamically loads shared modules inside try/catch so a missing env var or
 * initialization fault is reported accurately instead of crashing with an
 * opaque HTTP 500.
 */
function applySafeCors(req, res) {
  const origin = String(req?.headers?.origin || '').trim().replace(/\/+$/, '');
  const allowed = [
    process.env.ALLOWED_ORIGIN,
    process.env.FRONTEND_URL,
    process.env.ADMIN_WEB_URL,
  ]
    .filter(Boolean)
    .flatMap((v) => String(v).split(','))
    .map((s) => s.trim().replace(/\/+$/, ''))
    .filter(Boolean);
  res.setHeader('Access-Control-Allow-Methods', 'GET, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization, x-client-info, x-request-id');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Cache-Control', 'no-store');
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  if (origin && allowed.includes(origin)) {
    res.setHeader('Access-Control-Allow-Origin', origin);
    res.setHeader('Access-Control-Allow-Credentials', 'true');
    res.setHeader('Vary', 'Origin');
  }
}

function buildFallbackPayload(reason) {
  const hasMiniMothKey = Boolean(String(process.env.MINIMOTH_API_KEY || '').trim());
  const rawMiniMothUrl = String(process.env.MINIMOTH_API_URL || 'https://api.minimoth.dev').trim();
  const validMiniMothUrl = /^https:\/\//i.test(rawMiniMothUrl);
  const minimothReady = hasMiniMothKey && validMiniMothUrl;
  return {
    ok: false,
    status: 'degraded',
    classification: 'BACKEND_SERVICE_ERROR',
    service: 'sri-kumaran-agro-service-nhost-api',
    runtime: 'nhost-functions',
    provider: 'nhost-postgres',
    database_configured: false,
    database_reachable: false,
    schema_ready: false,
    missing_tables: [],
    database_error_code: 'HEALTH_INIT_ERROR',
    database_error: reason,
    jwt_configured: Boolean(String(process.env.JWT_SECRET || process.env.NHOST_JWT_SECRET || '').trim()),
    minimoth_configured: minimothReady,
    minimoth_available: false,
    config: {
      minimoth_api_key_configured: hasMiniMothKey,
      minimoth_api_url_valid: validMiniMothUrl,
    },
    services: {
      functions: { ok: true, status: 200, runtime: 'nhost-functions' },
      auth: { ok: null, status: 0, error: 'not_probed' },
      storage: { ok: null, status: 0, error: 'not_probed' },
      graphql: { ok: null, status: 0, error: 'init_error' },
      database: { ok: null, schema_ready: false, error_code: 'HEALTH_INIT_ERROR', latency_ms: 0 },
      otp_provider: {
        ok: false,
        provider: 'minimoth',
        configured: minimothReady,
        available: false,
        url_valid: validMiniMothUrl,
        status: 0,
        error: minimothReady ? 'not_probed' : 'minimoth_api_key_missing',
      },
    },
    timestamp: new Date().toISOString(),
  };
}

export default async function handler(req, res) {
  applySafeCors(req, res);
  const method = String(req?.method || 'GET').toUpperCase();
  if (method === 'OPTIONS') {
    res.setHeader('Allow', 'GET, OPTIONS');
    return res.status(204).end();
  }
  if (method !== 'GET' && method !== 'HEAD') {
    res.setHeader('Allow', 'GET, OPTIONS');
    return res.status(405).json({ ok: false, status: 'error', error: 'Method not allowed' });
  }

  let invocationId = '';
  let stage = 'shared_import';
  try {
    const [{ createSkasApp }, bridge] = await Promise.all([
      import('../_shared/app.js'),
      import('../_shared/nhostBridge.js'),
    ]);
    invocationId = bridge.getInvocationId(req);
    if (typeof res.setHeader === 'function') {
      res.setHeader('X-Invocation-Id', invocationId);
    }

    stage = 'app_init';
    const { app } = createSkasApp({ jwt: bridge.builtinJwt, mountPrefixes: [] });
    const headers = { Accept: 'application/json', 'x-request-id': invocationId };
    if (req?.headers?.origin) headers.Origin = String(req.headers.origin);

    stage = 'route_dispatch';
    const webReq = new Request('https://functions.nhost.run/api/health', { method: 'GET', headers });
    const webRes = await app.handle(webReq);

    stage = 'response_write';
    const rawText = await webRes.text();
    let payload = null;
    try {
      payload = rawText ? JSON.parse(rawText) : null;
    } catch {
      payload = null;
    }

    if (payload && typeof payload === 'object') {
      // Ensure separate top-level & per-service functions status is always accurate.
      payload.services = {
        ...(payload.services && typeof payload.services === 'object' ? payload.services : {}),
        functions: { ok: true, status: 200, runtime: 'nhost-functions' },
      };
      // Return HTTP 200 whenever the health handler itself executed cleanly.
      return res.status(200).json(payload);
    }

    return res.status(200).json(buildFallbackPayload('Health handler returned an empty response.'));
  } catch (err) {
    const safeMsg = String(err?.name || 'Error').slice(0, 48);
    console.error(JSON.stringify({
      ts: new Date().toISOString(),
      level: 'error',
      function: 'api/health',
      invocation_id: invocationId || 'unknown',
      stage,
      error_name: safeMsg,
    }));
    return res.status(200).json(
      buildFallbackPayload(`Health check dependency error during ${stage} (${safeMsg}).`),
    );
  }
}
