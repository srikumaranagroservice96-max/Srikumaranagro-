import crypto from 'node:crypto';

/**
 * Real Nhost Storage Client (Server-Side Only — Private Buckets)
 *
 * Manages bill PDFs, payment receipts, and farmer documents inside Nhost Storage
 * (`/v1/files`) using server-only `x-hasura-admin-secret` and HMAC-SHA256
 * expiring download tokens. Zero public bucket exposure.
 */
export const ALLOWED_BUCKETS = Object.freeze([
  'bill-pdfs',
  'payment-receipts',
  'farmer-documents',
]);

export function sanitizeFileName(rawName) {
  const base = String(rawName || 'document').trim().split(/[\\/]/).pop() || 'document';
  return base.replace(/\.\./g, '_').replace(/[^a-zA-Z0-9._-]/g, '_').slice(0, 120);
}

export function createNhostStorageClient({ storageUrl, adminSecret, fetchImpl = globalThis.fetch }) {
  function assertConfigured() {
    if (!storageUrl || !adminSecret) {
      throw Object.assign(new Error('Nhost Storage URL or admin secret is not configured.'), { code: 'STORAGE_NOT_CONFIGURED' });
    }
  }

  return {
    provider: 'nhost-storage',
    async upload({ bucketId, fileName, buffer, contentType = 'application/pdf' }) {
      assertConfigured();
      if (!ALLOWED_BUCKETS.includes(bucketId)) {
        throw new Error(`Storage bucket not allowed: ${bucketId}`);
      }
      const safeName = sanitizeFileName(fileName);
      const form = new FormData();
      form.append('bucket-id', bucketId);
      form.append('file[]', new Blob([buffer], { type: contentType }), safeName);

      const res = await fetchImpl(`${storageUrl}/files`, {
        method: 'POST',
        headers: { 'x-hasura-admin-secret': adminSecret },
        body: form,
      });
      if (!res.ok) {
        const text = await res.text().catch(() => '');
        throw new Error(`Nhost Storage upload failed (HTTP ${res.status}): ${text.slice(0, 160)}`);
      }
      const json = await res.json();
      const file = json?.processedFiles?.[0] || json;
      return {
        fileId: file?.id || '',
        bucketId,
        fileName: safeName,
        size: buffer.length,
      };
    },
    async download({ fileId }) {
      assertConfigured();
      if (!/^[a-zA-Z0-9-]{8,64}$/.test(String(fileId || ''))) {
        throw new Error('Invalid Nhost Storage file ID.');
      }
      const res = await fetchImpl(`${storageUrl}/files/${encodeURIComponent(fileId)}`, {
        method: 'GET',
        headers: { 'x-hasura-admin-secret': adminSecret },
      });
      if (!res.ok) {
        throw new Error(`Nhost Storage download failed (HTTP ${res.status})`);
      }
      const arr = await res.arrayBuffer();
      return Buffer.from(arr);
    },
    async remove({ fileId }) {
      assertConfigured();
      if (!/^[a-zA-Z0-9-]{8,64}$/.test(String(fileId || ''))) {
        throw new Error('Invalid Nhost Storage file ID.');
      }
      const res = await fetchImpl(`${storageUrl}/files/${encodeURIComponent(fileId)}`, {
        method: 'DELETE',
        headers: { 'x-hasura-admin-secret': adminSecret },
      });
      if (!res.ok && res.status !== 404) {
        throw new Error(`Nhost Storage delete failed (HTTP ${res.status})`);
      }
      return { deleted: true };
    },
    createSignedDownloadToken({ fileId, bucketId, ttlSeconds = 300, secret }) {
      if (!secret) throw new Error('JWT_SECRET is required to sign download tokens.');
      const exp = Math.floor(Date.now() / 1000) + Math.min(Math.max(Number(ttlSeconds) || 300, 30), 3600);
      const payload = Buffer.from(JSON.stringify({ f: fileId, b: bucketId, exp })).toString('base64url');
      const sig = crypto.createHmac('sha256', secret).update(payload).digest('base64url');
      return `${payload}.${sig}`;
    },
    verifySignedDownloadToken(token, secret) {
      const [payload, sig] = String(token || '').split('.');
      if (!payload || !sig || !secret) return null;
      const expected = crypto.createHmac('sha256', secret).update(payload).digest('base64url');
      const a = Buffer.from(sig);
      const b = Buffer.from(expected);
      if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) return null;
      try {
        const decoded = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
        if (!decoded?.exp || decoded.exp < Math.floor(Date.now() / 1000)) return null;
        return decoded;
      } catch {
        return null;
      }
    },
  };
}
