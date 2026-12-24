import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import {
  buildEventNotification,
  isFcmConfigured,
  isInvalidTokenError,
  mapAndroidChannel,
  resetFcmTokenCache,
  resolveFarmerLanguage,
  resolveTargetFarmers,
  sanitizeHttpsUrl,
  sendFcmMessage,
} from '../functions/_shared/services/pushService.js';

function makeTestEnv() {
  const { privateKey } = crypto.generateKeyPairSync('rsa', {
    modulusLength: 2048,
    privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
    publicKeyEncoding: { type: 'spki', format: 'pem' },
  });
  return {
    FCM_PROJECT_ID: 'skas-test-proj',
    FCM_CLIENT_EMAIL: 'push@skas-test-proj.iam.gserviceaccount.com',
    FCM_PRIVATE_KEY: privateKey,
  };
}

test('buildEventNotification formats English & Tamil purchase and payment templates accurately', () => {
  const purchaseEn = buildEventNotification({
    eventType: 'new_purchase',
    farmerName: 'Murugan',
    language: 'en',
    details: {
      billId: 'b-1',
      billNumber: 'INV-1001',
      billAmount: 2500,
      paidAmount: 1000,
      outstandingAmount: 1500,
      date: '2026-12-21T10:00:00Z',
      productSummary: 'Urea x 2, DAP x 1',
    },
  });
  assert.equal(purchaseEn.title, 'New Purchase Recorded');
  assert.match(purchaseEn.message, /Dear Murugan, your purchase bill #INV-1001 for ₹2,500\.00 has been recorded\. Your outstanding balance is ₹1,500\.00\./);
  assert.equal(purchaseEn.actionLabel, 'View Bill');
  assert.equal(purchaseEn.language, 'en');

  const purchaseTa = buildEventNotification({
    eventType: 'new_purchase',
    farmerName: 'முருகன்',
    language: 'ta',
    details: {
      billId: 'b-1',
      billNumber: 'INV-1001',
      billAmount: 2500,
      paidAmount: 1000,
      outstandingAmount: 1500,
    },
  });
  assert.equal(purchaseTa.title, 'புதிய கொள்முதல் பதிவு செய்யப்பட்டது');
  assert.match(purchaseTa.message, /வணக்கம் முருகன், உங்கள் பில் எண் #INV-1001 தொகை ₹2,500\.00 பதிவு செய்யப்பட்டுள்ளது\. உங்கள் நிலுவைத் தொகை ₹1,500\.00\./);
  assert.equal(purchaseTa.language, 'ta');

  const paymentTa = buildEventNotification({
    eventType: 'payment_received',
    farmerName: 'முருகன்',
    language: 'ta',
    details: {
      paymentId: 'p-1',
      paymentAmount: 1000,
      outstandingAmount: 500,
      paymentMode: 'upi',
      receiptNumber: 'RCP-77',
    },
  });
  assert.match(paymentTa.message, /உங்கள் ₹1,000\.00 பணம் செலுத்துதல் வெற்றிகரமாக பதிவு செய்யப்பட்டது\. மீதமுள்ள நிலுவைத் தொகை ₹500\.00\./);
  assert.equal(paymentTa.targetType, 'payment');

  const partial = buildEventNotification({
    eventType: 'partial_payment',
    farmerName: 'Murugan',
    language: 'en',
    details: { paymentId: 'p-2', paymentAmount: 400, outstandingAmount: 1100 },
  });
  assert.equal(partial.title, 'Partial Payment Recorded');
  assert.equal(partial.priority, 'high');

  const creditInc = buildEventNotification({
    eventType: 'credit_balance_increased',
    farmerName: 'Murugan',
    language: 'en',
    details: { farmerId: 'f-1', billNumber: 'INV-1001', previousBalance: 500, outstandingAmount: 1500 },
  });
  assert.equal(creditInc.title, 'Credit Balance Increased');
  assert.match(creditInc.message, /₹500\.00 to ₹1,500\.00/);
});

test('resolveFarmerLanguage and sanitizeHttpsUrl enforce safe defaults', () => {
  assert.equal(resolveFarmerLanguage('ta', 'en'), 'ta');
  assert.equal(resolveFarmerLanguage('en', 'ta'), 'en');
  assert.equal(resolveFarmerLanguage('preferred', 'ta'), 'ta');
  assert.equal(resolveFarmerLanguage('preferred', 'en'), 'en');
  assert.equal(sanitizeHttpsUrl('https://example.com/bill.pdf'), 'https://example.com/bill.pdf');
  assert.equal(sanitizeHttpsUrl('http://insecure.example.com/a.pdf'), null);
  assert.equal(sanitizeHttpsUrl('javascript:alert(1)'), null);
});

test('resolveTargetFarmers filters by all, selected, villages, districts, and groups', () => {
  const farmers = [
    { id: '1', farmer_code: 'F001', village: 'Erode', district: 'Erode', membership_level: 'gold', is_active: true },
    { id: '2', farmer_code: 'F002', village: 'Gobichettipalayam', district: 'Erode', membership_level: 'silver', is_active: true },
    { id: '3', farmer_code: 'F003', village: 'Pollachi', district: 'Coimbatore', membership_level: 'gold', is_active: true },
    { id: '4', farmer_code: 'F004', village: 'Erode', district: 'Erode', membership_level: 'gold', is_active: false },
  ];
  assert.equal(resolveTargetFarmers(farmers, 'all').length, 3);
  assert.deepEqual(resolveTargetFarmers(farmers, 'selected_farmers', ['F002']).map((f) => f.id), ['2']);
  assert.deepEqual(resolveTargetFarmers(farmers, 'villages', ['erode']).map((f) => f.id), ['1']);
  assert.deepEqual(resolveTargetFarmers(farmers, 'districts', ['Coimbatore']).map((f) => f.id), ['3']);
  assert.deepEqual(resolveTargetFarmers(farmers, 'groups', ['gold']).map((f) => f.id), ['1', '3']);
});

test('sendFcmMessage dispatches valid HTTP v1 payload and classifies unregistered tokens', async () => {
  resetFcmTokenCache();
  const env = makeTestEnv();
  assert.equal(isFcmConfigured(env), true);

  const calls = [];
  const mockFetch = async (url, init) => {
    calls.push({ url, init });
    if (url.includes('oauth2.googleapis.com')) {
      return { ok: true, status: 200, json: async () => ({ access_token: 'tok-123', expires_in: 3600 }) };
    }
    return { ok: true, status: 200, json: async () => ({ name: 'projects/skas-test-proj/messages/m-1' }) };
  };

  const okRes = await sendFcmMessage({
    deviceToken: 'dev-token-abc',
    title: 'New Bill Generated',
    body: 'Bill #101 ready',
    eventType: 'bill_generated',
    priority: 'high',
    data: { target_type: 'bill', target_id: 'b-101' },
    env,
    fetchImpl: mockFetch,
  });
  assert.equal(okRes.ok, true);
  assert.equal(okRes.messageId, 'projects/skas-test-proj/messages/m-1');
  const sentBody = JSON.parse(calls[1].init.body);
  assert.equal(sentBody.message.android.notification.channel_id, mapAndroidChannel('bill_generated'));
  assert.equal(sentBody.message.data.target_id, 'b-101');

  const invalidRes = await sendFcmMessage({
    deviceToken: 'stale-token',
    title: 'Test',
    body: 'Test',
    env,
    fetchImpl: async () => ({
      ok: false,
      status: 404,
      json: async () => ({ error: { status: 'NOT_FOUND', message: 'Requested entity was not found.', details: [{ errorCode: 'UNREGISTERED' }] } }),
    }),
  });
  assert.equal(invalidRes.ok, false);
  assert.equal(invalidRes.invalidToken, true);
  assert.equal(isInvalidTokenError(404, 'UNREGISTERED', ''), true);
});

test('sendFcmMessage reports notConfigured cleanly when FCM env vars are absent', async () => {
  resetFcmTokenCache();
  const res = await sendFcmMessage({ deviceToken: 'abc', title: 'Hi', body: 'World', env: {} });
  assert.equal(res.ok, false);
  assert.equal(res.notConfigured, true);
  assert.equal(res.errorCode, 'FCM_NOT_CONFIGURED');
});
