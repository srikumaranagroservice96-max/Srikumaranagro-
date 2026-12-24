import crypto from 'node:crypto';
import { Buffer } from 'node:buffer';
import { readEnv } from './env.js';

/**
 * Verifies scheduled backend API server invocations (native `schedule` trigger
 * or authenticated `x-cron-secret` HTTP call). Fails closed for HTTP triggers
 * when CRON_SECRET is unset.
 */
export function verifyCronSecret(req, cronTrigger = '') {
  const trigger = String(cronTrigger || req.headers.get('x-cron-trigger') || '').trim().toLowerCase();
  if (trigger === 'schedule') {
    return { ok: true, status: 200, error: null, trigger: 'schedule' };
  }
  const configured = readEnv('CRON_SECRET').trim();
  if (!configured) {
    return {
      ok: false,
      status: 503,
      error: 'CRON_SECRET is not configured in server environment variables.',
    };
  }
  const headerSecret = (req.headers.get('x-cron-secret') || '').trim();
  const authHeader = (req.headers.get('authorization') || '').trim();
  const bearerSecret = authHeader.toLowerCase().startsWith('bearer ')
    ? authHeader.slice(7).trim()
    : '';
  const provided = headerSecret || bearerSecret;
  if (!provided) {
    return { ok: false, status: 401, error: 'Missing cron authorization secret.' };
  }
  const expectedDigest = crypto.createHash('sha256').update(configured).digest();
  const providedDigest = crypto.createHash('sha256').update(provided).digest();
  if (!crypto.timingSafeEqual(Buffer.from(expectedDigest), Buffer.from(providedDigest))) {
    return { ok: false, status: 403, error: 'Invalid cron authorization secret.' };
  }
  return { ok: true, status: 200, error: null, trigger: 'http' };
}

export function jsonResponse(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'strict-origin-when-cross-origin',
      'X-Frame-Options': 'DENY',
      ...extraHeaders,
    },
  });
}
