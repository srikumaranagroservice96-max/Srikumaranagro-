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

/**
 * Bridges Nhost Functions' Express-style (req, res) handler to a Web-Standard Request/Response router.
 * Normalizes `/v1/api/...`, `/api/...`, and Express-stripped relative paths (e.g. `/health`) to `/api/...`.
 */
export function expressReqToWebRequest(req, stripPrefixes = ['/v1/api', '/api'], { defaultApiPrefix = false } = {}) {
  const proto = req.headers?.['x-forwarded-proto'] || 'https';
  const host = req.headers?.host || 'functions.nhost.run';
  const rawUrl = req.originalUrl || req.url || '/';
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
  for (const [k, v] of Object.entries(req.headers || {})) {
    if (v === undefined) continue;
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
  webRes.headers.forEach((v, k) => {
    expressRes.setHeader(k, v);
  });
  const buf = Buffer.from(await webRes.arrayBuffer());
  expressRes.end(buf);
}
