import crypto from 'node:crypto';
import { Buffer } from 'node:buffer';
import { readEnv, isProductionEnv } from './env.js';

function compileRoutePattern(pattern) {
  const keys = [];
  const escaped = pattern
    .replace(/\/+$/, '')
    .replace(/([.+*?^${}()|[\]\\])/g, '\\$1')
    .replace(/:([a-zA-Z_][a-zA-Z0-9_]*)/g, (_m, key) => {
      keys.push(key);
      return '([^/]+)';
    });
  const normalized = escaped === '' ? '/' : escaped;
  return {
    keys,
    regex: new RegExp(`^${normalized}/?$`),
  };
}

function parseQuery(searchParams) {
  const query = {};
  for (const [k, v] of searchParams.entries()) {
    if (Object.prototype.hasOwnProperty.call(query, k)) {
      if (Array.isArray(query[k])) query[k].push(v);
      else query[k] = [query[k], v];
    } else {
      query[k] = v;
    }
  }
  return query;
}

function buildCorsHeaders(originHeader, allowedOrigins) {
  const headers = {
    'Access-Control-Allow-Methods': 'GET, POST, PUT, PATCH, DELETE, OPTIONS',
    'Access-Control-Allow-Headers': 'Content-Type, Authorization, x-client-info, x-request-id, x-cron-secret',
    'Access-Control-Max-Age': '86400',
    'X-Content-Type-Options': 'nosniff',
    'Referrer-Policy': 'strict-origin-when-cross-origin',
    'X-Frame-Options': 'DENY',
  };
  const origin = String(originHeader || '').trim().replace(/\/+$/, '');
  if (!origin) return headers;
  const isDevLocal =
    !isProductionEnv() && /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/i.test(origin);
  if (allowedOrigins.includes(origin) || isDevLocal) {
    headers['Access-Control-Allow-Origin'] = origin;
    headers['Access-Control-Allow-Credentials'] = 'true';
    headers.Vary = 'Origin';
  }
  return headers;
}

export function getAllowedOrigins() {
  return Array.from(
    new Set(
      [readEnv('ALLOWED_ORIGIN'), readEnv('FRONTEND_URL'), readEnv('ADMIN_WEB_URL')]
        .filter(Boolean)
        .flatMap((v) => String(v).split(','))
        .map((s) => s.trim().replace(/\/+$/, ''))
        .filter(Boolean),
    ),
  );
}

/**
 * Lightweight zero-dependency Web-Standard Request -> Response router
 * for backend API server (Node.js runtime).
 */
export function createApiRouter({ mountPrefixes = [], maxBodyBytes = 2 * 1024 * 1024 } = {}) {
  const routes = [];
  const middlewares = [];

  function register(method, path, ...handlers) {
    const flatHandlers = handlers.flat().filter((h) => typeof h === 'function');
    const { keys, regex } = compileRoutePattern(path);
    routes.push({ method: method.toUpperCase(), path, keys, regex, handlers: flatHandlers });
  }

  function use(fn) {
    if (typeof fn === 'function') middlewares.push(fn);
  }

  function stripMountPrefix(pathname) {
    let p = pathname || '/';
    for (const prefix of mountPrefixes) {
      if (p === prefix || p.startsWith(`${prefix}/`)) {
        p = p.slice(prefix.length) || '/';
        break;
      }
    }
    if (!p.startsWith('/')) p = `/${p}`;
    return p.length > 1 ? p.replace(/\/+$/, '') : p;
  }

  async function handle(rawRequest) {
    const startedAt = Date.now();
    const url = new URL(rawRequest.url);
    const method = rawRequest.method.toUpperCase();
    const normalizedPath = stripMountPrefix(url.pathname);
    const incomingId = String(rawRequest.headers.get('x-request-id') || '').trim();
    const reqId = /^[a-zA-Z0-9._-]{8,64}$/.test(incomingId) ? incomingId : crypto.randomUUID();
    const allowedOrigins = getAllowedOrigins();
    const corsHeaders = buildCorsHeaders(rawRequest.headers.get('origin'), allowedOrigins);

    if (method === 'OPTIONS') {
      return new Response(null, { status: 204, headers: { ...corsHeaders, 'X-Request-Id': reqId } });
    }

    const headersObj = {};
    rawRequest.headers.forEach((value, key) => {
      headersObj[key.toLowerCase()] = value;
    });

    let body = {};
    let rawBody = Buffer.alloc(0);
    if (['POST', 'PUT', 'PATCH', 'DELETE'].includes(method)) {
      try {
        const ab = await rawRequest.arrayBuffer();
        if (ab.byteLength > maxBodyBytes) {
          return new Response(JSON.stringify({ error: 'Request payload too large.' }), {
            status: 413,
            headers: {
              'Content-Type': 'application/json; charset=utf-8',
              'X-Request-Id': reqId,
              ...corsHeaders,
            },
          });
        }
        if (ab.byteLength > 0) {
          rawBody = Buffer.from(ab);
          const contentType = headersObj['content-type'] || '';
          if (contentType.includes('application/json') || rawBody[0] === 0x7b || rawBody[0] === 0x5b) {
            const text = rawBody.toString('utf8');
            if (text.trim()) {
              body = JSON.parse(text);
            }
          } else if (contentType.includes('application/x-www-form-urlencoded')) {
            const sp = new URLSearchParams(rawBody.toString('utf8'));
            body = parseQuery(sp);
          }
        }
      } catch {
        return new Response(JSON.stringify({ error: 'Invalid JSON request body.' }), {
          status: 400,
          headers: {
            'Content-Type': 'application/json; charset=utf-8',
            'X-Request-Id': reqId,
            ...corsHeaders,
          },
        });
      }
    }

    const forwarded = String(headersObj['x-forwarded-for'] || headersObj['cf-connecting-ip'] || '').split(',')[0].trim();
    const req = {
      id: reqId,
      method,
      path: normalizedPath,
      originalUrl: `${normalizedPath}${url.search}`,
      url: `${normalizedPath}${url.search}`,
      headers: headersObj,
      query: parseQuery(url.searchParams),
      params: {},
      body,
      rawBody,
      ip: forwarded || 'unknown',
      socket: { remoteAddress: forwarded || 'unknown' },
      user: null,
      get(name) {
        return headersObj[String(name || '').toLowerCase()] || undefined;
      },
      header(name) {
        return headersObj[String(name || '').toLowerCase()] || undefined;
      },
    };

    const resHeaders = new Headers();
    resHeaders.set('X-Request-Id', reqId);
    for (const [k, v] of Object.entries(corsHeaders)) {
      resHeaders.set(k, v);
    }

    let statusCode = 200;
    let finalized = false;
    let responseObj = null;

    const finalize = (payload, contentTypeOverride = null) => {
      if (finalized) return responseObj;
      finalized = true;
      res.headersSent = true;
      if (contentTypeOverride && !resHeaders.has('Content-Type')) {
        resHeaders.set('Content-Type', contentTypeOverride);
      }
      responseObj = new Response(payload, { status: statusCode, headers: resHeaders });
      const latencyMs = Date.now() - startedAt;
      if (!(normalizedPath === '/health' && statusCode < 400)) {
        console.log(
          JSON.stringify({
            ts: new Date().toISOString(),
            level: statusCode >= 500 ? 'error' : statusCode >= 400 ? 'warn' : 'info',
            request_id: reqId,
            method,
            path: normalizedPath,
            status: statusCode,
            latency_ms: latencyMs,
          }),
        );
      }
      return responseObj;
    };

    const res = {
      headersSent: false,
      get statusCode() {
        return statusCode;
      },
      set statusCode(code) {
        statusCode = Number(code) || 200;
      },
      status(code) {
        statusCode = Number(code) || 200;
        return res;
      },
      setHeader(name, value) {
        if (value !== undefined && value !== null) resHeaders.set(name, String(value));
        return res;
      },
      set(nameOrObj, value) {
        if (typeof nameOrObj === 'object' && nameOrObj !== null) {
          for (const [k, v] of Object.entries(nameOrObj)) res.setHeader(k, v);
        } else {
          res.setHeader(nameOrObj, value);
        }
        return res;
      },
      header(name, value) {
        return res.setHeader(name, value);
      },
      getHeader(name) {
        return resHeaders.get(name);
      },
      type(val) {
        const mapped =
          val === 'pdf'
            ? 'application/pdf'
            : val === 'csv'
              ? 'text/csv; charset=utf-8'
              : val === 'json'
                ? 'application/json; charset=utf-8'
                : val === 'text'
                  ? 'text/plain; charset=utf-8'
                  : val;
        resHeaders.set('Content-Type', mapped);
        return res;
      },
      json(data) {
        resHeaders.set('Content-Type', 'application/json; charset=utf-8');
        return finalize(JSON.stringify(data));
      },
      send(data) {
        if (data === undefined || data === null) {
          return finalize(null);
        }
        if (data instanceof Uint8Array || Buffer.isBuffer(data)) {
          return finalize(data, 'application/octet-stream');
        }
        if (typeof data === 'object') {
          resHeaders.set('Content-Type', 'application/json; charset=utf-8');
          return finalize(JSON.stringify(data));
        }
        return finalize(String(data), 'text/plain; charset=utf-8');
      },
      sendStatus(code) {
        statusCode = Number(code) || 200;
        const labels = {
          200: 'OK',
          201: 'Created',
          204: 'No Content',
          400: 'Bad Request',
          401: 'Unauthorized',
          403: 'Forbidden',
          404: 'Not Found',
          500: 'Internal Server Error',
        };
        resHeaders.set('Content-Type', 'text/plain; charset=utf-8');
        return finalize(statusCode === 204 ? null : (labels[statusCode] || String(statusCode)));
      },
      end(data) {
        return finalize(data === undefined ? null : data);
      },
    };

    const runChain = async (chain) => {
      let idx = 0;
      const dispatch = async (err) => {
        if (err) throw err;
        if (finalized) return;
        const fn = chain[idx++];
        if (!fn) return;
        let nextCalled = false;
        let nextErr = null;
        let nextPromise = null;
        const next = (e) => {
          nextCalled = true;
          nextErr = e || null;
          if (e) {
            nextPromise = Promise.reject(e);
            return nextPromise;
          }
          nextPromise = dispatch();
          return nextPromise;
        };
        const result = fn(req, res, next);
        if (result && typeof result.then === 'function') {
          await result;
        }
        if (nextPromise) {
          await nextPromise;
        }
        if (nextErr) throw nextErr;
        if (!finalized && !nextCalled && fn.length < 3) {
          return;
        }
      };
      await dispatch();
    };

    try {
      if (middlewares.length > 0) {
        await runChain(middlewares);
        if (finalized) return responseObj;
      }

      let matched = null;
      for (const route of routes) {
        if (route.method !== method) continue;
        const m = route.regex.exec(normalizedPath);
        if (m) {
          const params = {};
          for (let i = 0; i < route.keys.length; i += 1) {
            try {
              params[route.keys[i]] = decodeURIComponent(m[i + 1]);
            } catch {
              params[route.keys[i]] = m[i + 1];
            }
          }
          matched = { route, params };
          break;
        }
      }

      if (!matched) {
        return res.status(404).json({
          error: 'API endpoint not found.',
          method,
          path: normalizedPath,
        });
      }

      req.params = matched.params;
      await runChain(matched.route.handlers);

      if (!finalized) {
        return res.status(204).end();
      }
      return responseObj;
    } catch (err) {
      const safeMsg = String(err?.message || 'Internal server error.')
        .replace(/eyJ[a-zA-Z0-9._-]+/g, '[redacted]')
        .replace(/Bearer\s+[a-zA-Z0-9._-]+/gi, 'Bearer [redacted]')
        .slice(0, 200);
      console.error(
        JSON.stringify({
          ts: new Date().toISOString(),
          level: 'error',
          request_id: reqId,
          method,
          path: normalizedPath,
          error: safeMsg,
        }),
      );
      if (finalized) return responseObj;
      return res.status(500).json({
        error: isProductionEnv() ? 'Internal server error.' : safeMsg,
      });
    }
  }

  return {
    use,
    get: (path, ...handlers) => register('GET', path, ...handlers),
    post: (path, ...handlers) => register('POST', path, ...handlers),
    put: (path, ...handlers) => register('PUT', path, ...handlers),
    patch: (path, ...handlers) => register('PATCH', path, ...handlers),
    delete: (path, ...handlers) => register('DELETE', path, ...handlers),
    handle,
    listRoutes: () => routes.map((r) => ({ method: r.method, path: r.path })),
  };
}
