/**
 * Minimal independent Nhost Serverless Function for GET /v1/api/health.
 *
 * Intentionally has ZERO shared helper imports, ZERO npm dependencies, and
 * ZERO database/env dependencies so deployment & gateway routing can be
 * isolated from app/database initialization failures.
 */
export default function handler(req, res) {
  const method = String(req?.method || 'GET').toUpperCase();
  if (method === 'OPTIONS') {
    res.setHeader('Allow', 'GET, OPTIONS');
    return res.status(204).end();
  }
  if (method !== 'GET' && method !== 'HEAD') {
    res.setHeader('Allow', 'GET, OPTIONS');
    return res.status(405).json({ status: 'error', error: 'Method not allowed' });
  }
  res.setHeader('Cache-Control', 'no-store');
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  return res.status(200).json({ status: 'ok', service: 'functions' });
}
