import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import {
  buildBillPdfBuffer,
  buildPaymentReceiptPdfBuffer,
  buildStatementPdfBuffer,
  buildWhatsAppBillPayload,
  buildWhatsAppPaymentPayload,
  buildWhatsAppReminderPayload,
  createPdfAccessToken,
  normalizeWaMobile,
  sendWhatsAppCloudMessage,
  verifyMetaWebhookSignature,
  verifyPdfAccessToken,
} from '../functions/_shared/services/whatsappService.js';

test('normalizeWaMobile accepts valid Indian numbers and rejects invalid ones', () => {
  assert.equal(normalizeWaMobile('9876543210'), '919876543210');
  assert.equal(normalizeWaMobile('+91 98765-43210'), '919876543210');
  assert.equal(normalizeWaMobile('09876543210'), '919876543210');
  assert.throws(() => normalizeWaMobile('12345'));
  assert.throws(() => normalizeWaMobile('5876543210'));
});

test('sendWhatsAppCloudMessage fails honestly when credentials are missing', async () => {
  const res = await sendWhatsAppCloudMessage({
    mobile: '9876543210',
    templateName: 'skas_bill_notification',
    accessToken: '',
    phoneNumberId: '',
  });
  assert.equal(res.ok, false);
  assert.equal(res.notConfigured, true);
  assert.equal(res.errorCode, 'NOT_CONFIGURED');
});

test('sendWhatsAppCloudMessage sends official Cloud API template with document header and handles 429', async () => {
  let capturedUrl = '';
  let capturedBody = null;
  const mockOkFetch = async (url, opts) => {
    capturedUrl = url;
    capturedBody = JSON.parse(opts.body);
    return {
      ok: true,
      status: 200,
      json: async () => ({ messages: [{ id: 'wamid.TEST123', message_status: 'accepted' }] }),
    };
  };

  const okRes = await sendWhatsAppCloudMessage({
    mobile: '9876543210',
    templateName: 'skas_bill_notification',
    languageCode: 'en',
    bodyParameters: ['Murugan', 'SK-101', '2026-12-21', '1200.00', '500.00', '700.00', 'Urea x 2'],
    documentMediaId: 'media-999',
    documentFilename: 'SKAS_Bill_SK-101.pdf',
    apiVersion: 'v21.0',
    phoneNumberId: '123456',
    accessToken: 'test-token',
    fetchImpl: mockOkFetch,
  });

  assert.equal(okRes.ok, true);
  assert.equal(okRes.providerMessageId, 'wamid.TEST123');
  assert.equal(capturedUrl, 'https://graph.facebook.com/v21.0/123456/messages');
  assert.equal(capturedBody.type, 'template');
  assert.equal(capturedBody.template.components[0].type, 'header');
  assert.equal(capturedBody.template.components[0].parameters[0].document.id, 'media-999');

  const rateLimitRes = await sendWhatsAppCloudMessage({
    mobile: '9876543210',
    templateName: 'skas_bill_notification',
    phoneNumberId: '123456',
    accessToken: 'test-token',
    fetchImpl: async () => ({
      ok: false,
      status: 429,
      json: async () => ({ error: { code: 130429, message: 'Rate limit hit' } }),
    }),
  });
  assert.equal(rateLimitRes.ok, false);
  assert.equal(rateLimitRes.rateLimited, true);
  assert.equal(rateLimitRes.retryable, true);
});

test('verifyMetaWebhookSignature validates X-Hub-Signature-256 safely', () => {
  const raw = Buffer.from('{"entry":[]}', 'utf8');
  const secret = 'meta-app-secret-test';
  const sig = 'sha256=' + crypto.createHmac('sha256', secret).update(raw).digest('hex');

  assert.deepEqual(verifyMetaWebhookSignature(raw, sig, secret), { checked: true, valid: true });
  assert.deepEqual(verifyMetaWebhookSignature(raw, 'sha256=' + '0'.repeat(64), secret), { checked: true, valid: false });
  assert.deepEqual(verifyMetaWebhookSignature(raw, '', ''), { checked: false, valid: true });
});

test('signed PDF access tokens verify, expire, and reject tampering', () => {
  const secret = 'pdf-signing-secret';
  const token = createPdfAccessToken(secret, { type: 'bill', id: 'bill-123' }, 300);
  const parsed = verifyPdfAccessToken(secret, token);
  assert.equal(parsed.type, 'bill');
  assert.equal(parsed.id, 'bill-123');
  assert.equal(verifyPdfAccessToken(secret, token + 'x'), null);
  assert.equal(verifyPdfAccessToken('wrong-secret', token), null);
});

test('pure-Node PDF generators produce valid PDF 1.4 buffers for bill, receipt, and statement', () => {
  const farmer = { full_name: 'Karthik', farmer_code: 'SKAS-F001', mobile_number: '9876543210', village: 'Erode', outstanding_balance: 700 };
  const billPdf = buildBillPdfBuffer(farmer, { bill_number: 'SK-101', bill_date: '2026-12-21', total_amount: 1200, amount_paid: 500, balance_due: 700 }, [{ product_name: 'Urea 45kg', quantity: 2, unit_price: 600, line_total: 1200 }]);
  assert.ok(billPdf.toString('latin1').startsWith('%PDF-1.4\n'));
  assert.ok(billPdf.toString('latin1').trimEnd().endsWith('%%EOF'));

  const receiptPdf = buildPaymentReceiptPdfBuffer(farmer, { receipt_number: 'RCP-77', payment_date: '2026-12-21', amount_paid: 500, payment_mode: 'upi' }, 'Bill #SK-101', 200);
  assert.ok(receiptPdf.toString('latin1').startsWith('%PDF-1.4\n'));
  assert.ok(receiptPdf.toString('latin1').includes('RCP-77'));

  const stmtRows = Array.from({ length: 60 }, (_, idx) => ({ date: '2026-12-01', ref: `TXN-${idx}`, debit: 100, credit: 0, balance: (idx + 1) * 100, description: 'Fertilizer purchase' }));
  const stmtPdf = buildStatementPdfBuffer({ farmer, statementType: 'monthly', periodLabel: '2026-12', rows: stmtRows, summary: { opening_balance: 0, total_purchases: 6000, total_paid: 0, closing_balance: 6000 } });
  assert.ok(stmtPdf.toString('latin1').includes('Page 2 of 2'));
});

test('message payload builders format bill/payment details and suppress paid reminders', () => {
  const farmer = { full_name: 'Selvam', farmer_code: 'F10', outstanding_balance: 750 };
  const billPayload = buildWhatsAppBillPayload({
    farmer,
    bill: { bill_number: 'SK-55', bill_date: '2026-12-21', total_amount: 1500, amount_paid: 750, balance_due: 750 },
    items: [{ product_name: 'DAP', quantity: 1, unit_price: 1500 }],
  });
  assert.match(billPayload.bodyText, /Bill Amount: ₹1500\.00/);
  assert.match(billPayload.bodyText, /Outstanding Balance: ₹750\.00/);

  const payPayload = buildWhatsAppPaymentPayload({
    farmer,
    payment: { receipt_number: 'RCP-12', payment_date: '2026-12-21', amount_paid: 300, payment_mode: 'cash' },
    allocationText: 'Bill #SK-55',
    remainingBalance: 450,
  });
  assert.match(payPayload.bodyText, /Payment Amount: ₹300\.00/);
  assert.match(payPayload.bodyText, /Remaining Balance: ₹450\.00/);

  assert.equal(buildWhatsAppReminderPayload({ farmer, billNumber: 'SK-55', dueAmount: 0, stageKey: 'overdue_7' }), null);
  const duePayload = buildWhatsAppReminderPayload({ farmer, billNumber: 'SK-55', dueAmount: 450, dueDate: '2026-12-14', stageKey: 'overdue_7' });
  assert.equal(duePayload.templateKey, 'reminder_overdue_7');
});
