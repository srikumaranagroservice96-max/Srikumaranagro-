import crypto from 'node:crypto';

/**
 * Minimal HS256 JWT implementation using Node.js built-in crypto (zero external deps).
 * Enforces explicit HS256 header algorithm validation to block alg-confusion attacks.
 */
export const builtinJwt = {
  sign(payload, secret, opts = {}) {
    const header = { alg: 'HS256', typ: 'JWT' };
    const now = Math.floor(Date.now() / 1000);
    const body = { ...payload, iat: now };
    if (opts.expiresIn) {
      const m = String(opts.expiresIn).match(/^(\d+)([smhd])$/i);
      const mult = m ? { s: 1, m: 60, h: 3600, d: 86400 }[m[2].toLowerCase()] : 1;
      body.exp = now + (m ? Number(m[1]) * mult : Number(opts.expiresIn) || 3600);
    }
    const h = Buffer.from(JSON.stringify(header)).toString('base64url');
    const p = Buffer.from(JSON.stringify(body)).toString('base64url');
    const sig = crypto.createHmac('sha256', secret).update(`${h}.${p}`).digest('base64url');
    return `${h}.${p}.${sig}`;
  },
  verify(token, secret) {
    const parts = String(token || '').split('.');
    if (parts.length !== 3) throw new Error('Invalid token format');
    const [h, p, sig] = parts;
    let header;
    try {
      header = JSON.parse(Buffer.from(h, 'base64url').toString('utf8'));
    } catch {
      throw new Error('Invalid JWT header');
    }
    if (!header || header.alg !== 'HS256') {
      throw new Error('Unsupported JWT algorithm');
    }
    const expected = crypto.createHmac('sha256', secret).update(`${h}.${p}`).digest('base64url');
    const a = Buffer.from(sig);
    const b = Buffer.from(expected);
    if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
      throw new Error('Invalid JWT signature');
    }
    let decoded;
    try {
      decoded = JSON.parse(Buffer.from(p, 'base64url').toString('utf8'));
    } catch {
      throw new Error('Invalid JWT payload');
    }
    if (decoded.exp && decoded.exp < Math.floor(Date.now() / 1000)) {
      throw new Error('JWT expired');
    }
    return decoded;
  },
};

export function redactSensitiveText(input) {
  return String(input || '')
    .replace(/eyJ[a-zA-Z0-9._-]+/g, '[redacted-jwt]')
    .replace(/Bearer\s+[a-zA-Z0-9._-]+/gi, 'Bearer [redacted]')
    .replace(/mm_(?:live|test)_[a-zA-Z0-9_-]+/gi, '[redacted-key]')
    .replace(/(password|otp|secret|token|api[_-]?key)["']?\s*[:=]\s*["']?[^\s,"'}]+/gi, '$1=[redacted]')
    .replace(/\b\d{6}\b/g, '[redacted-code]')
    .slice(0, 240);
}

export function getInvocationId(req) {
  const incoming = String(
    req?.headers?.['x-request-id'] ||
    req?.headers?.['x-invocation-id'] ||
    req?.headers?.['x-b3-traceid'] ||
    '',
  ).trim();
  return /^[a-zA-Z0-9._-]{8,64}$/.test(incoming) ? incoming : crypto.randomUUID();
}

export function logSafeFunctionError(functionName, invocationId, err, stage = 'handler') {
  console.error(JSON.stringify({
    ts: new Date().toISOString(),
    level: 'error',
    function: functionName,
    invocation_id: invocationId,
    stage,
    error_name: String(err?.name || 'Error').slice(0, 64),
    error_message: redactSensitiveText(err?.message || String(err || 'Unknown error')),
  }));
}

/**
 * Bridges Nhost Functions' Express-style (req, res) handler to a Web-Standard Request/Response router.
 * Normalizes `/v1/api/...`, `/api/...`, and Express-stripped relative paths (e.g. `/health`) to `/api/...`.
 */
export function expressReqToWebRequest(req, stripPrefixes = ['/v1/api', '/api'], { defaultApiPrefix = false } = {}) {
  const rawProto = String(req.headers?.['x-forwarded-proto'] || 'https').split(',')[0].trim().toLowerCase();
  const proto = rawProto === 'http' || rawProto === 'https' ? rawProto : 'https';
  const rawHost = String(req.headers?.host || 'functions.nhost.run').split(',')[0].trim();
  const host = /^[a-zA-Z0-9.-]+(?::\d{1,5})?$/.test(rawHost) ? rawHost : 'functions.nhost.run';
  const rawUrl = String(req.originalUrl || req.url || '/');
  const u = new URL(rawUrl, `${proto}://${host}`);
  let matched = false;
  for (const prefix of stripPrefixes) {
    if (u.pathname === prefix || u.pathname.startsWith(`${prefix}/`)) {
      if (prefix === '/v1/api') {
        u.pathname = `/api${u.pathname.slice(prefix.length)}`;
      }
      matched = true;
      break;
    }
  }
  if (!matched && defaultApiPrefix && !u.pathname.startsWith('/api/')) {
    u.pathname = u.pathname === '/' ? '/api/' : `/api${u.pathname.startsWith('/') ? '' : '/'}${u.pathname}`;
  }
  const method = String(req.method || 'GET').toUpperCase();
  const headers = new Headers();
  const skipHeaders = new Set(['content-length', 'transfer-encoding', 'connection', 'keep-alive', 'accept-encoding']);
  for (const [k, v] of Object.entries(req.headers || {})) {
    if (v === undefined || skipHeaders.has(k.toLowerCase())) continue;
    headers.set(k, Array.isArray(v) ? v.join(', ') : String(v));
  }
  let body;
  if (method !== 'GET' && method !== 'HEAD' && req.body !== undefined) {
    if (typeof req.body === 'string' || Buffer.isBuffer(req.body)) {
      body = req.body;
    } else {
      body = JSON.stringify(req.body);
      if (!headers.has('content-type')) headers.set('content-type', 'application/json');
    }
  }
  return new Request(u.toString(), { method, headers, body });
}

export async function sendWebResponseToExpress(webRes, expressRes) {
  expressRes.status(webRes.status);
  const cookies = typeof webRes.headers.getSetCookie === 'function' ? webRes.headers.getSetCookie() : [];
  webRes.headers.forEach((v, k) => {
    const lk = k.toLowerCase();
    if (lk === 'transfer-encoding' || lk === 'content-encoding' || (lk === 'set-cookie' && cookies.length > 0)) return;
    expressRes.setHeader(k, v);
  });
  if (cookies.length > 0) {
    expressRes.setHeader('Set-Cookie', cookies);
  }
  const buf = Buffer.from(await webRes.arrayBuffer());
  expressRes.end(buf);
}
