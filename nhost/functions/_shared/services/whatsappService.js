import crypto from 'node:crypto';
import { Buffer } from 'node:buffer';
import { getEnvObject, readEnv } from '../env.js';

export const WA_DEFAULT_TEMPLATES = [
  { template_key: 'bill_generated',      meta_template_name: 'skas_bill_notification',  display_name: 'Purchase Bill Generated',       category: 'utility',   language_code: 'en', header_type: 'document', approval_status: 'pending', is_enabled: true },
  { template_key: 'payment_receipt',     meta_template_name: 'skas_payment_receipt',    display_name: 'Payment Receipt Confirmation',  category: 'utility',   language_code: 'en', header_type: 'document', approval_status: 'pending', is_enabled: true },
  { template_key: 'account_statement',   meta_template_name: 'skas_account_statement',  display_name: 'Account Statement Delivery',    category: 'utility',   language_code: 'en', header_type: 'document', approval_status: 'pending', is_enabled: true },
  { template_key: 'reminder_upcoming',   meta_template_name: 'skas_reminder_upcoming',  display_name: 'Credit Due Upcoming Reminder',  category: 'utility',   language_code: 'en', header_type: 'none',     approval_status: 'pending', is_enabled: true },
  { template_key: 'reminder_due_today',  meta_template_name: 'skas_reminder_due_today', display_name: 'Credit Due Today Reminder',     category: 'utility',   language_code: 'en', header_type: 'none',     approval_status: 'pending', is_enabled: true },
  { template_key: 'reminder_overdue_7',  meta_template_name: 'skas_reminder_overdue_7', display_name: '7 Days Overdue Credit Alert',   category: 'utility',   language_code: 'en', header_type: 'none',     approval_status: 'pending', is_enabled: true },
  { template_key: 'reminder_overdue_15', meta_template_name: 'skas_reminder_overdue_15',display_name: '15 Days Overdue Credit Alert',  category: 'utility',   language_code: 'en', header_type: 'none',     approval_status: 'pending', is_enabled: true },
  { template_key: 'reminder_overdue_30', meta_template_name: 'skas_reminder_overdue_30',display_name: '30 Days Overdue Credit Alert',  category: 'utility',   language_code: 'en', header_type: 'none',     approval_status: 'pending', is_enabled: true },
  { template_key: 'manual_custom',       meta_template_name: 'skas_farmer_update',      display_name: 'Manual Farmer Message',         category: 'utility',   language_code: 'en', header_type: 'none',     approval_status: 'pending', is_enabled: true },
  { template_key: 'bulk_notice',         meta_template_name: 'skas_bulk_announcement',  display_name: 'Bulk Farmer Group Notice',      category: 'marketing', language_code: 'en', header_type: 'none',     approval_status: 'pending', is_enabled: true },
];

export const REMINDER_STAGE_TO_WA_KEY = {
  before_3: 'reminder_upcoming',
  on_due: 'reminder_due_today',
  after_3: 'reminder_overdue_7',
  overdue_7: 'reminder_overdue_7',
  overdue_15: 'reminder_overdue_15',
  overdue_30: 'reminder_overdue_30',
};

const RATE_LIMIT_ERROR_CODES = new Set([4, 17, 613, 80007, 130429, 131056]);
const NON_RETRYABLE_ERROR_CODES = new Set([131026, 131047, 132000, 132001, 132005, 132012, 132015, 132016]);

export function formatAmount(value) {
  const num = Number(value || 0);
  if (!Number.isFinite(num)) return '0.00';
  return num.toFixed(2);
}

/**
 * Validates and normalizes an Indian mobile number to WhatsApp E.164 digits without '+'.
 * Throws an Error for invalid numbers.
 */
export function normalizeWaMobile(raw) {
  const digits = String(raw || '').replace(/\D/g, '');
  let local10 = digits;
  if (digits.length === 12 && digits.startsWith('91')) local10 = digits.slice(2);
  else if (digits.length === 11 && digits.startsWith('0')) local10 = digits.slice(1);
  if (!/^[6-9]\d{9}$/.test(local10)) {
    throw new Error(`Invalid Indian mobile number for WhatsApp: ${String(raw || '').slice(0, 20)}`);
  }
  return `91${local10}`;
}

export function isWhatsAppConfigured(env = getEnvObject()) {
  return Boolean(String(env.WHATSAPP_ACCESS_TOKEN || '').trim() && String(env.WHATSAPP_PHONE_NUMBER_ID || '').trim());
}

export function getWhatsAppProviderStatus(env = getEnvObject()) {
  const configured = isWhatsAppConfigured(env);
  return {
    configured,
    api_version: String(env.WHATSAPP_API_VERSION || 'v21.0'),
    verify_token_configured: Boolean(String(env.WHATSAPP_VERIFY_TOKEN || '').trim()),
    webhook_signature_verified: Boolean(String(env.WHATSAPP_APP_SECRET || '').trim()),
    public_base_url_configured: Boolean(String(env.PUBLIC_BASE_URL || env.APP_BASE_URL || '').trim()),
    mode_label: configured
      ? 'Meta WhatsApp Business Cloud API configured'
      : 'Not configured — set WHATSAPP_ACCESS_TOKEN & WHATSAPP_PHONE_NUMBER_ID in server environment variables',
  };
}

export function computeNextWaRetryIso(attemptCount = 1, nowMs = Date.now()) {
  const delaysMin = [5, 30, 120];
  const idx = Math.max(0, Math.min(delaysMin.length - 1, Number(attemptCount || 1) - 1));
  return new Date(nowMs + delaysMin[idx] * 60_000).toISOString();
}

/**
 * Verifies Meta X-Hub-Signature-256 HMAC-SHA256 webhook signature using timing-safe comparison.
 */
export function verifyMetaWebhookSignature(rawBodyBuffer, signatureHeader, appSecret) {
  const secret = String(appSecret || '').trim();
  if (!secret) return { checked: false, valid: true };
  if (!signatureHeader || !String(signatureHeader).startsWith('sha256=')) {
    return { checked: true, valid: false };
  }
  const providedHex = String(signatureHeader).slice('sha256='.length).trim().toLowerCase();
  if (!/^[0-9a-f]{64}$/.test(providedHex)) {
    return { checked: true, valid: false };
  }
  const bodyBuf = Buffer.isBuffer(rawBodyBuffer) ? rawBodyBuffer : Buffer.from(String(rawBodyBuffer || ''), 'utf8');
  const expectedHex = crypto.createHmac('sha256', secret).update(bodyBuf).digest('hex');
  const valid = crypto.timingSafeEqual(Buffer.from(providedHex, 'hex'), Buffer.from(expectedHex, 'hex'));
  return { checked: true, valid };
}

/**
 * Signs a short-lived opaque document retrieval token (24h default TTL) with HMAC-SHA256
 * so Meta servers can fetch generated PDFs without exposing JWTs or secrets.
 */
export function createPdfAccessToken(secret, payload, ttlSeconds = 86_400) {
  const key = String(secret || '').trim();
  if (!key) throw new Error('Signing secret missing for PDF access token.');
  const exp = Math.floor(Date.now() / 1000) + Math.max(60, Number(ttlSeconds || 86_400));
  const body = Buffer.from(JSON.stringify({ ...payload, exp })).toString('base64url');
  const sig = crypto.createHmac('sha256', key).update(body).digest('base64url');
  return `${body}.${sig}`;
}

export function verifyPdfAccessToken(secret, token) {
  const key = String(secret || '').trim();
  if (!key || !token || typeof token !== 'string') return null;
  const parts = token.split('.');
  if (parts.length !== 2) return null;
  const [body, sig] = parts;
  const expected = crypto.createHmac('sha256', key).update(body).digest('base64url');
  const sigBuf = Buffer.from(sig);
  const expBuf = Buffer.from(expected);
  if (sigBuf.length !== expBuf.length || !crypto.timingSafeEqual(sigBuf, expBuf)) return null;
  try {
    const parsed = JSON.parse(Buffer.from(body, 'base64url').toString('utf8'));
    if (!parsed || typeof parsed.exp !== 'number' || parsed.exp < Math.floor(Date.now() / 1000)) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

export function classifyWhatsAppError(httpStatus, errorPayload = {}) {
  const errObj = errorPayload?.error || errorPayload || {};
  const code = Number(errObj.code || 0);
  const message = String(errObj.message || `WhatsApp API error (${httpStatus})`);
  if (httpStatus === 429 || RATE_LIMIT_ERROR_CODES.has(code)) {
    return { code: String(code || 429), message, rateLimited: true, retryable: true };
  }
  if (httpStatus >= 500) {
    return { code: String(code || httpStatus), message, rateLimited: false, retryable: true };
  }
  if (NON_RETRYABLE_ERROR_CODES.has(code) || httpStatus === 400 || httpStatus === 401 || httpStatus === 403 || httpStatus === 404) {
    return { code: String(code || httpStatus), message, rateLimited: false, retryable: false };
  }
  return { code: String(code || httpStatus || 'UNKNOWN'), message, rateLimited: false, retryable: true };
}

/**
 * Uploads a PDF binary buffer to the official Meta WhatsApp Cloud API Media endpoint.
 * POST https://graph.facebook.com/{version}/{phone_number_id}/media
 */
export async function uploadWhatsAppMedia({
  pdfBuffer,
  filename = 'document.pdf',
  apiVersion = readEnv("WHATSAPP_API_VERSION") || 'v21.0',
  phoneNumberId = readEnv("WHATSAPP_PHONE_NUMBER_ID"),
  accessToken = readEnv("WHATSAPP_ACCESS_TOKEN"),
  fetchImpl = globalThis.fetch,
}) {
  if (!accessToken || !phoneNumberId) {
    return { ok: false, notConfigured: true, errorCode: 'NOT_CONFIGURED', errorMessage: 'WhatsApp credentials are not configured on the backend.' };
  }
  const safeName = String(filename || 'document.pdf').replace(/[^a-zA-Z0-9._-]/g, '_');
  const form = new FormData();
  form.append('messaging_product', 'whatsapp');
  form.append('type', 'application/pdf');
  form.append('file', new Blob([pdfBuffer], { type: 'application/pdf' }), safeName);

  const endpoint = `https://graph.facebook.com/${apiVersion}/${phoneNumberId}/media`;
  const resp = await fetchImpl(endpoint, {
    method: 'POST',
    headers: { Authorization: `Bearer ${accessToken}` },
    body: form,
  });
  const data = await resp.json().catch(() => ({}));
  if (!resp.ok || !data?.id) {
    const classified = classifyWhatsAppError(resp.status, data);
    return { ok: false, errorCode: classified.code, errorMessage: classified.message, retryable: classified.retryable, rateLimited: classified.rateLimited };
  }
  return { ok: true, mediaId: String(data.id), filename: safeName };
}

/**
 * Dispatches an approved WhatsApp template message (or session text message) via
 * the official Meta WhatsApp Business Cloud API. Never simulates delivery.
 */
export async function sendWhatsAppCloudMessage({
  mobile,
  templateName = null,
  languageCode = 'en',
  bodyParameters = [],
  documentMediaId = null,
  documentLink = null,
  documentFilename = null,
  bodyText = '',
  apiVersion = readEnv("WHATSAPP_API_VERSION") || 'v21.0',
  phoneNumberId = readEnv("WHATSAPP_PHONE_NUMBER_ID"),
  accessToken = readEnv("WHATSAPP_ACCESS_TOKEN"),
  fetchImpl = globalThis.fetch,
}) {
  if (!accessToken || !phoneNumberId) {
    return {
      ok: false,
      notConfigured: true,
      retryable: false,
      errorCode: 'NOT_CONFIGURED',
      errorMessage: 'WhatsApp Business Cloud API credentials (WHATSAPP_ACCESS_TOKEN / WHATSAPP_PHONE_NUMBER_ID) are not configured in server environment variables.',
    };
  }

  let to;
  try {
    to = normalizeWaMobile(mobile);
  } catch (err) {
    return { ok: false, retryable: false, errorCode: 'INVALID_MOBILE', errorMessage: err.message };
  }

  const endpoint = `https://graph.facebook.com/${apiVersion}/${phoneNumberId}/messages`;
  let payload;

  if (templateName) {
    const components = [];
    if (documentMediaId || documentLink) {
      const docObj = documentMediaId
        ? { id: String(documentMediaId), ...(documentFilename ? { filename: String(documentFilename) } : {}) }
        : { link: String(documentLink), ...(documentFilename ? { filename: String(documentFilename) } : {}) };
      components.push({
        type: 'header',
        parameters: [{ type: 'document', document: docObj }],
      });
    }
    if (bodyParameters.length) {
      components.push({
        type: 'body',
        parameters: bodyParameters.map((val) => ({ type: 'text', text: String(val ?? '').slice(0, 1024) })),
      });
    }
    payload = {
      messaging_product: 'whatsapp',
      recipient_type: 'individual',
      to,
      type: 'template',
      template: {
        name: String(templateName).trim(),
        language: { code: String(languageCode || 'en') },
        ...(components.length ? { components } : {}),
      },
    };
  } else if (documentMediaId || documentLink) {
    payload = {
      messaging_product: 'whatsapp',
      recipient_type: 'individual',
      to,
      type: 'document',
      document: {
        ...(documentMediaId ? { id: String(documentMediaId) } : { link: String(documentLink) }),
        ...(documentFilename ? { filename: String(documentFilename) } : {}),
        ...(bodyText ? { caption: String(bodyText).slice(0, 1024) } : {}),
      },
    };
  } else {
    payload = {
      messaging_product: 'whatsapp',
      recipient_type: 'individual',
      to,
      type: 'text',
      text: { body: String(bodyText || '').slice(0, 4096) },
    };
  }

  const resp = await fetchImpl(endpoint, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${accessToken}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(payload),
  });
  const data = await resp.json().catch(() => ({}));
  if (!resp.ok) {
    const classified = classifyWhatsAppError(resp.status, data);
    return {
      ok: false,
      retryable: classified.retryable,
      rateLimited: classified.rateLimited,
      errorCode: classified.code,
      errorMessage: classified.message,
    };
  }
  return {
    ok: true,
    providerMessageId: data?.messages?.[0]?.id || null,
    status: data?.messages?.[0]?.message_status || 'sent',
  };
}

// ─── Structured WhatsApp Message Payload Builders ────────────────────────────
export function buildWhatsAppBillPayload({ farmer, bill, items = [], shopName = 'Sri Kumaran Agro Service' }) {
  const itemLines = (items || []).slice(0, 12).map((it) => {
    const name = String(it.product_name || it.name || 'Item');
    const qty = Number(it.quantity || 1);
    const unit = Number(it.unit_price || it.rate || 0);
    return `${name} (${qty} x Rs.${formatAmount(unit)})`;
  });
  const itemsSummary = itemLines.length ? itemLines.join(', ') : 'Refer attached bill PDF';
  const billDate = String(bill?.bill_date || new Date().toISOString()).slice(0, 10);
  const totalAmt = formatAmount(bill?.total_amount);
  const paidAmt = formatAmount(bill?.amount_paid);
  const balanceDue = formatAmount(bill?.balance_due ?? farmer?.outstanding_balance);

  const bodyText = [
    `Dear ${farmer?.full_name || 'Farmer'},`,
    '',
    `Your purchase bill ${bill?.bill_number || ''} from ${shopName} has been generated.`,
    `Bill Date: ${billDate}`,
    `Items: ${itemsSummary}`,
    '',
    `Bill Amount: ₹${totalAmt}`,
    `Paid Amount: ₹${paidAmt}`,
    `Outstanding Balance: ₹${balanceDue}`,
    '',
    'Please find your bill attached.',
  ].join('\n');

  return {
    templateKey: 'bill_generated',
    bodyText,
    parameters: [
      String(farmer?.full_name || 'Farmer'),
      String(bill?.bill_number || 'N/A'),
      billDate,
      totalAmt,
      paidAmt,
      balanceDue,
      itemsSummary.slice(0, 240),
    ],
    filename: `SKAS_Bill_${String(bill?.bill_number || bill?.id || 'invoice').replace(/[^a-zA-Z0-9_-]/g, '_')}.pdf`,
  };
}

export function buildWhatsAppPaymentPayload({ farmer, payment, allocationText = 'Account Ledger (FIFO)', remainingBalance = 0, shopName = 'Sri Kumaran Agro Service' }) {
  const payDate = String(payment?.payment_date || payment?.created_at || new Date().toISOString()).slice(0, 10);
  const ref = String(payment?.receipt_number || payment?.reference_note || payment?.id || 'Verified');
  const mode = String(payment?.payment_mode || 'cash').toUpperCase();
  const amt = formatAmount(payment?.amount_paid);
  const rem = formatAmount(remainingBalance ?? payment?.balance_after ?? farmer?.outstanding_balance);

  const bodyText = [
    `Dear ${farmer?.full_name || 'Farmer'},`,
    '',
    `Thank you! ${shopName} has recorded your verified payment.`,
    `Payment Amount: ₹${amt}`,
    `Payment Date: ${payDate}`,
    `Reference: ${ref}`,
    `Payment Method: ${mode}`,
    `Bill Allocation: ${allocationText}`,
    `Remaining Balance: ₹${rem}`,
    '',
    'Please find your payment receipt PDF attached.',
  ].join('\n');

  return {
    templateKey: 'payment_receipt',
    bodyText,
    parameters: [
      String(farmer?.full_name || 'Farmer'),
      amt,
      payDate,
      ref,
      mode,
      String(allocationText || 'Account Ledger'),
      rem,
    ],
    filename: `SKAS_Receipt_${ref.replace(/[^a-zA-Z0-9_-]/g, '_')}.pdf`,
  };
}

export function buildWhatsAppStatementPayload({
  farmer,
  statementType = 'monthly',
  periodLabel = '',
  openingBalance = 0,
  totalPurchases = 0,
  totalPaid = 0,
  closingBalance = 0,
  shopName = 'Sri Kumaran Agro Service',
}) {
  const labelMap = {
    daily: 'Daily Account Statement',
    monthly: 'Monthly Account Statement',
    date_range: 'Date-Range Account Statement',
    bill_wise: 'Bill-wise Outstanding Statement',
    payment_history: 'Payment History Statement',
  };
  const niceType = labelMap[statementType] || 'Account Statement';
  const period = String(periodLabel || new Date().toISOString().slice(0, 7));

  const bodyText = [
    shopName.toUpperCase(),
    `Dear ${farmer?.full_name || 'Farmer'} (${farmer?.farmer_code || ''}),`,
    `Your ${niceType} (${period}) is ready.`,
    `Opening Balance: ₹${formatAmount(openingBalance)}`,
    `Total Purchases: ₹${formatAmount(totalPurchases)}`,
    `Total Payments: ₹${formatAmount(totalPaid)}`,
    `Closing Outstanding: ₹${formatAmount(closingBalance)}`,
    '',
    'Please find your statement PDF attached.',
  ].join('\n');

  return {
    templateKey: 'account_statement',
    bodyText,
    parameters: [
      String(farmer?.full_name || 'Farmer'),
      niceType,
      period,
      formatAmount(openingBalance),
      formatAmount(totalPurchases),
      formatAmount(totalPaid),
      formatAmount(closingBalance),
    ],
    filename: `SKAS_Statement_${String(farmer?.farmer_code || 'farmer').replace(/[^a-zA-Z0-9_-]/g, '_')}_${statementType}.pdf`,
  };
}

export function buildWhatsAppReminderPayload({
  farmer,
  billNumber = '',
  dueAmount = 0,
  dueDate = '',
  stageKey = 'upcoming',
  shopName = 'Sri Kumaran Agro Service',
}) {
  const bal = Number(dueAmount || 0);
  if (bal <= 0.01) return null; // Never send reminder for paid balance
  const templateKey = REMINDER_STAGE_TO_WA_KEY[stageKey] || (stageKey.startsWith('reminder_') ? stageKey : 'reminder_upcoming');
  const amt = formatAmount(bal);
  const billLabel = billNumber ? `#${billNumber}` : 'Account';
  const dueStr = String(dueDate || 'Due soon').slice(0, 10);

  const stageLines = {
    reminder_upcoming: `friendly reminder that bill ${billLabel} has ₹${amt} due on ${dueStr}.`,
    reminder_due_today: `your bill ${billLabel} balance of ₹${amt} is due today (${dueStr}).`,
    reminder_overdue_7: `your bill ${billLabel} balance of ₹${amt} is 7 days overdue (Due: ${dueStr}).`,
    reminder_overdue_15: `your bill ${billLabel} balance of ₹${amt} is 15 days overdue (Due: ${dueStr}).`,
    reminder_overdue_30: `urgent reminder: bill ${billLabel} balance of ₹${amt} is 30+ days overdue (Due: ${dueStr}).`,
  };

  const bodyText = [
    `Dear ${farmer?.full_name || 'Farmer'},`,
    '',
    `From ${shopName}: ${stageLines[templateKey] || stageLines.reminder_upcoming}`,
    'Please contact our shop for payment or assistance.',
  ].join('\n');

  return {
    templateKey,
    bodyText,
    parameters: [
      String(farmer?.full_name || 'Farmer'),
      billLabel,
      amt,
      dueStr,
    ],
  };
}

// ─── Pure-Node Standards-Compliant PDF 1.4 Generator (Zero External Deps) ────
function escapePdfText(str) {
  return String(str ?? '')
    .replace(/₹/g, 'Rs.')
    .replace(/[^\x20-\x7E]/g, ' ')
    .replace(/\\/g, '\\\\')
    .replace(/\(/g, '\\(')
    .replace(/\)/g, '\\)');
}

function wrapLine(text, maxChars = 84) {
  const clean = String(text ?? '').replace(/\s+/g, ' ').trim();
  if (clean.length <= maxChars) return [clean];
  const out = [];
  let rest = clean;
  while (rest.length > maxChars) {
    let idx = rest.lastIndexOf(' ', maxChars);
    if (idx <= 10) idx = maxChars;
    out.push(rest.slice(0, idx));
    rest = rest.slice(idx).trim();
  }
  if (rest) out.push(rest);
  return out;
}

/**
 * Produces a valid multi-page A4 PDF 1.4 binary Buffer using standard Helvetica / Helvetica-Bold.
 */
export function generateSimplePdfBuffer({
  title = 'SRI KUMARAN AGRO SERVICE',
  subtitle = '',
  lines = [],
  footer = 'Generated securely by Sri Kumaran Agro Service',
}) {
  const pageWidth = 595;
  const pageHeight = 842;
  const marginX = 42;
  const startY = 788;
  const lineStep = 15;
  const maxLinesPerPage = 44;

  const wrappedRows = [];
  for (const row of lines) {
    if (typeof row === 'string') {
      for (const l of wrapLine(row, 84)) wrappedRows.push({ text: l, bold: false });
    } else if (row && typeof row === 'object') {
      if (row.divider) {
        wrappedRows.push({ divider: true });
      } else {
        for (const l of wrapLine(row.text || '', row.bold ? 76 : 84)) {
          wrappedRows.push({ text: l, bold: Boolean(row.bold), size: row.size || 10 });
        }
      }
    }
  }

  const pages = [];
  for (let i = 0; i < Math.max(1, wrappedRows.length); i += maxLinesPerPage) {
    pages.push(wrappedRows.slice(i, i + maxLinesPerPage));
  }

  const objects = [];
  const addObj = (content) => {
    objects.push(content);
    return objects.length;
  };

  const catalogId = addObj(''); // placeholder 1
  const pagesId = addObj('');   // placeholder 2
  const fontRegularId = addObj('<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>');
  const fontBoldId = addObj('<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>');

  const pageIds = [];
  pages.forEach((rows, pageIdx) => {
    const ops = [];
    // Header brand band
    ops.push('0.106 0.369 0.125 rg'); // Forest Green #1B5E20
    ops.push(`0 ${pageHeight - 62} ${pageWidth} 62 re f`);
    ops.push('1 1 1 rg');
    ops.push(`BT /F2 15 Tf ${marginX} ${pageHeight - 30} Td (${escapePdfText(title)}) Tj ET`);
    if (subtitle) {
      ops.push(`BT /F1 9 Tf ${marginX} ${pageHeight - 48} Td (${escapePdfText(subtitle)}) Tj ET`);
    }
    ops.push('0.08 0.11 0.09 rg');

    let y = startY - 30;
    for (const r of rows) {
      if (r.divider) {
        ops.push('0.75 0.80 0.76 RG 0.7 w');
        ops.push(`${marginX} ${y + 4} m ${pageWidth - marginX} ${y + 4} l S`);
        y -= 10;
      } else {
        const font = r.bold ? '/F2' : '/F1';
        const size = r.size || 10;
        ops.push(`BT ${font} ${size} Tf ${marginX} ${y} Td (${escapePdfText(r.text)}) Tj ET`);
        y -= lineStep;
      }
    }

    // Footer
    ops.push('0.45 0.48 0.46 rg');
    ops.push(`BT /F1 8 Tf ${marginX} 26 Td (${escapePdfText(`${footer} | Page ${pageIdx + 1} of ${pages.length}`)}) Tj ET`);

    const stream = ops.join('\n');
    const contentId = addObj(`<< /Length ${Buffer.byteLength(stream, 'utf8')} >>\nstream\n${stream}\nendstream`);
    const pId = addObj(
      `<< /Type /Page /Parent ${pagesId} 0 R /MediaBox [0 0 ${pageWidth} ${pageHeight}] /Resources << /Font << /F1 ${fontRegularId} 0 R /F2 ${fontBoldId} 0 R >> >> /Contents ${contentId} 0 R >>`,
    );
    pageIds.push(pId);
  });

  objects[catalogId - 1] = `<< /Type /Catalog /Pages ${pagesId} 0 R >>`;
  objects[pagesId - 1] = `<< /Type /Pages /Kids [${pageIds.map((id) => `${id} 0 R`).join(' ')}] /Count ${pageIds.length} >>`;

  const parts = [Buffer.from('%PDF-1.4\n', 'utf8')];
  const offsets = [0];
  let cursor = parts[0].length;

  objects.forEach((obj, i) => {
    offsets.push(cursor);
    const chunk = Buffer.from(`${i + 1} 0 obj\n${obj}\nendobj\n`, 'utf8');
    parts.push(chunk);
    cursor += chunk.length;
  });

  const xrefOffset = cursor;
  const xrefLines = ['xref', `0 ${objects.length + 1}`, '0000000000 65535 f '];
  for (let i = 1; i <= objects.length; i += 1) {
    xrefLines.push(`${String(offsets[i]).padStart(10, '0')} 00000 n `);
  }
  const trailer = [
    ...xrefLines,
    'trailer',
    `<< /Size ${objects.length + 1} /Root ${catalogId} 0 R >>`,
    'startxref',
    String(xrefOffset),
    '%%EOF',
  ].join('\n');
  parts.push(Buffer.from(trailer, 'utf8'));

  return Buffer.concat(parts);
}

export function buildBillPdfBuffer(farmer, bill, items = [], shop = {}) {
  const shopName = String(shop.business_name || 'SRI KUMARAN AGRO SERVICE');
  const lines = [
    { text: `INVOICE / BILL #${bill?.bill_number || ''}`, bold: true, size: 12 },
    `Bill Date: ${String(bill?.bill_date || '').slice(0, 10)}    Due Date: ${String(bill?.due_date || '-').slice(0, 10)}`,
    `Payment Mode: ${String(bill?.payment_mode || 'cash').toUpperCase()}`,
    { divider: true },
    { text: 'FARMER DETAILS', bold: true },
    `Name: ${farmer?.full_name || 'Farmer'} (${farmer?.farmer_code || ''})`,
    `Mobile: ${farmer?.mobile_number || ''}    Village: ${farmer?.village || ''}`,
    { divider: true },
    { text: 'ITEMIZED PURCHASE', bold: true },
  ];
  for (const it of items || []) {
    const qty = Number(it.quantity || 1);
    const unit = Number(it.unit_price || it.rate || 0);
    const lineTotal = Number(it.line_total ?? qty * unit);
    lines.push(`${it.product_name || it.name || 'Item'}  |  Qty: ${qty}  |  Rate: Rs.${formatAmount(unit)}  |  Total: Rs.${formatAmount(lineTotal)}`);
  }
  if (!(items || []).length) {
    lines.push('No line item breakdown recorded.');
  }
  lines.push({ divider: true });
  lines.push({ text: `Bill Total: Rs.${formatAmount(bill?.total_amount)}`, bold: true, size: 11 });
  lines.push(`Amount Paid: Rs.${formatAmount(bill?.amount_paid)}`);
  lines.push({ text: `Bill Balance Due: Rs.${formatAmount(bill?.balance_due)}`, bold: true });
  lines.push(`Account Total Outstanding: Rs.${formatAmount(farmer?.outstanding_balance)}`);
  if (bill?.notes) lines.push(`Notes: ${bill.notes}`);
  return generateSimplePdfBuffer({
    title: shopName,
    subtitle: [shop.address, shop.phone].filter(Boolean).join(' | ') || 'Official Tax Invoice / Purchase Bill',
    lines,
  });
}

export function buildPaymentReceiptPdfBuffer(farmer, payment, allocationText = 'Account Ledger (FIFO)', remainingBalance = 0, shop = {}) {
  const shopName = String(shop.business_name || 'SRI KUMARAN AGRO SERVICE');
  const lines = [
    { text: `PAYMENT RECEIPT #${payment?.receipt_number || payment?.id || ''}`, bold: true, size: 12 },
    `Payment Date: ${String(payment?.payment_date || payment?.created_at || '').slice(0, 10)}`,
    `Status: ${String(payment?.status || 'confirmed').toUpperCase()}`,
    { divider: true },
    { text: 'RECEIVED FROM', bold: true },
    `Farmer: ${farmer?.full_name || 'Farmer'} (${farmer?.farmer_code || ''})`,
    `Mobile: ${farmer?.mobile_number || ''}    Village: ${farmer?.village || ''}`,
    { divider: true },
    { text: `Amount Paid: Rs.${formatAmount(payment?.amount_paid)}`, bold: true, size: 12 },
    `Payment Method: ${String(payment?.payment_mode || 'cash').toUpperCase()}`,
    `Reference / Note: ${payment?.reference_note || '-'}`,
    `Bill Allocation: ${allocationText}`,
    { divider: true },
    { text: `Remaining Account Balance: Rs.${formatAmount(remainingBalance ?? payment?.balance_after ?? farmer?.outstanding_balance)}`, bold: true, size: 11 },
  ];
  return generateSimplePdfBuffer({
    title: shopName,
    subtitle: [shop.address, shop.phone].filter(Boolean).join(' | ') || 'Official Payment Receipt',
    lines,
  });
}

export function buildStatementPdfBuffer({
  farmer,
  statementType = 'monthly',
  periodLabel = '',
  fromDate = '',
  toDate = '',
  rows = [],
  summary = {},
  shop = {},
}) {
  const shopName = String(shop.business_name || 'SRI KUMARAN AGRO SERVICE');
  const lines = [
    { text: `ACCOUNT STATEMENT (${String(statementType).replace('_', ' ').toUpperCase()})`, bold: true, size: 12 },
    `Period: ${periodLabel || `${fromDate || 'Start'} to ${toDate || 'Today'}`}`,
    `Farmer: ${farmer?.full_name || 'Farmer'} (${farmer?.farmer_code || ''}) | Mobile: ${farmer?.mobile_number || ''}`,
    { divider: true },
    `Opening Balance: Rs.${formatAmount(summary.opening_balance ?? farmer?.opening_balance)}`,
    `Total Purchases: Rs.${formatAmount(summary.total_purchases ?? farmer?.total_purchase)}`,
    `Total Payments: Rs.${formatAmount(summary.total_paid ?? farmer?.total_paid)}`,
    { text: `Closing Outstanding Balance: Rs.${formatAmount(summary.closing_balance ?? farmer?.outstanding_balance)}`, bold: true },
    { divider: true },
    { text: 'TRANSACTIONS', bold: true },
  ];

  for (const r of rows.slice(0, 180)) {
    const dt = String(r.date || r.txn_date || r.bill_date || r.payment_date || '').slice(0, 10);
    const ref = r.ref || r.reference_number || r.bill_number || r.receipt_number || '';
    const desc = r.description || r.payment_mode || r.status || '';
    const dr = Number(r.debit ?? r.debit_amount ?? 0);
    const cr = Number(r.credit ?? r.credit_amount ?? 0);
    const bal = r.balance !== undefined ? ` | Bal: Rs.${formatAmount(r.balance)}` : (r.running_balance !== undefined ? ` | Bal: Rs.${formatAmount(r.running_balance)}` : '');
    const amtText = r.amount !== undefined
      ? `Rs.${formatAmount(r.amount)}`
      : (dr > 0 ? `Dr Rs.${formatAmount(dr)}` : `Cr Rs.${formatAmount(cr)}`);
    lines.push(`${dt} | ${ref} | ${amtText}${bal} | ${String(desc).slice(0, 32)}`);
  }
  if (!rows.length) {
    lines.push('No transactions recorded in the selected period.');
  }

  return generateSimplePdfBuffer({
    title: shopName,
    subtitle: [shop.address, shop.phone].filter(Boolean).join(' | ') || 'Official Farmer Account Statement',
    lines,
  });
}
