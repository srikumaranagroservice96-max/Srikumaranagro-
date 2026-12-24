import crypto from 'node:crypto';
import { Buffer } from 'node:buffer';
import { getEnvObject } from '../env.js';

function signRs256Jwt(payload, privateKey) {
  const encode = (obj) => Buffer.from(JSON.stringify(obj)).toString('base64url');
  const signingInput = `${encode({ alg: 'RS256', typ: 'JWT' })}.${encode(payload)}`;
  const signer = crypto.createSign('RSA-SHA256');
  signer.update(signingInput);
  signer.end();
  return `${signingInput}.${signer.sign(privateKey, 'base64url')}`;
}

const FCM_SCOPE = 'https://www.googleapis.com/auth/firebase.messaging';
const INVALID_TOKEN_CODES = new Set([
  'UNREGISTERED',
  'NOT_FOUND',
  'SENDER_ID_MISMATCH',
  'INVALID_ARGUMENT',
]);

let cachedToken = { token: '', expiresAt: 0 };

/**
 * Loads FCM HTTP v1 service-account credentials strictly from server-side env vars.
 * FCM is used ONLY as the native Android OS push delivery transport — all app data,
 * device tokens, campaigns, preferences, and delivery logs live in configured database.
 */
export function getFcmCredentials(env = getEnvObject()) {
  const rawJson = String(env.FCM_SERVICE_ACCOUNT_JSON || '').trim();
  if (rawJson) {
    try {
      const parsed = JSON.parse(rawJson);
      if (parsed.project_id && parsed.client_email && parsed.private_key) {
        return {
          projectId: String(parsed.project_id).trim(),
          clientEmail: String(parsed.client_email).trim(),
          privateKey: String(parsed.private_key).replace(/\\n/g, '\n'),
        };
      }
    } catch {
      return null;
    }
  }
  const projectId = String(env.FCM_PROJECT_ID || '').trim();
  const clientEmail = String(env.FCM_CLIENT_EMAIL || '').trim();
  const privateKey = String(env.FCM_PRIVATE_KEY || '').replace(/\\n/g, '\n').trim();
  if (projectId && clientEmail && privateKey) {
    return { projectId, clientEmail, privateKey };
  }
  return null;
}

export function isFcmConfigured(env = getEnvObject()) {
  return Boolean(getFcmCredentials(env));
}

export function getPushProviderStatus(env = getEnvObject()) {
  const fcmReady = isFcmConfigured(env);
  const vapidReady = Boolean(env.VAPID_PUBLIC_KEY && env.VAPID_PRIVATE_KEY);
  return {
    fcm_configured: fcmReady,
    web_push_configured: vapidReady,
    primary_android_provider: fcmReady ? 'fcm_http_v1' : 'not_configured',
    mode_label: fcmReady
      ? 'Live Android Push (FCM HTTP v1)'
      : 'In-App Only (Set FCM_SERVICE_ACCOUNT_JSON in server environment variables for background Android push)',
  };
}

export async function getFcmAccessToken({ env = getEnvObject(), fetchImpl = fetch } = {}) {
  const creds = getFcmCredentials(env);
  if (!creds) throw new Error('FCM service account credentials are not configured on the backend.');

  const now = Math.floor(Date.now() / 1000);
  if (cachedToken.token && cachedToken.expiresAt > now + 120) {
    return { token: cachedToken.token, projectId: creds.projectId };
  }

  const assertion = signRs256Jwt(
    {
      iss: creds.clientEmail,
      scope: FCM_SCOPE,
      aud: 'https://oauth2.googleapis.com/token',
      iat: now,
      exp: now + 3600,
    },
    creds.privateKey,
  );

  const res = await fetchImpl('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion,
    }),
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok || !body.access_token) {
    throw new Error(body.error_description || body.error || `OAuth token exchange failed (${res.status}).`);
  }
  cachedToken = {
    token: body.access_token,
    expiresAt: now + Math.max(300, Number(body.expires_in || 3600)),
  };
  return { token: cachedToken.token, projectId: creds.projectId };
}

export function resetFcmTokenCache() {
  cachedToken = { token: '', expiresAt: 0 };
}

export function mapAndroidChannel(eventType = '') {
  switch (eventType) {
    case 'new_purchase':
    case 'bill_generated':
    case 'bill_corrected':
    case 'payment_received':
    case 'partial_payment':
    case 'payment_alert':
    case 'order_ready':
      return 'skas_bills_payments';
    case 'credit_due':
    case 'payment_reminder':
    case 'credit_balance_increased':
    case 'outstanding_balance_changed':
    case 'credit_limit_changed':
      return 'skas_credit_reminders';
    case 'field_visit_approved':
    case 'field_visit_scheduled':
    case 'field_visit_completed':
      return 'skas_field_visits';
    case 'new_offer':
    case 'seasonal_offer':
    case 'shop_announcement':
    case 'statement_available':
      return 'skas_offers_announcements';
    default:
      return 'skas_account_alerts';
  }
}

export function sanitizeHttpsUrl(rawUrl) {
  const value = String(rawUrl || '').trim();
  if (!value) return null;
  try {
    const parsed = new URL(value);
    if (parsed.protocol !== 'https:') return null;
    return parsed.toString().slice(0, 1000);
  } catch {
    return null;
  }
}

export function resolveFarmerLanguage(languageMode = 'preferred', farmerPreferredLang = 'en') {
  const mode = String(languageMode || 'preferred').trim().toLowerCase();
  if (mode === 'ta') return 'ta';
  if (mode === 'en') return 'en';
  return String(farmerPreferredLang || 'en').trim().toLowerCase() === 'ta' ? 'ta' : 'en';
}

export function normalizePriority(rawPriority = 'normal') {
  const p = String(rawPriority || 'normal').trim().toLowerCase();
  if (p === 'high' || p === 'important' || p === 'urgent') return 'high';
  if (p === 'low') return 'low';
  return 'normal';
}

export function extractFcmErrorCode(errBody) {
  const details = Array.isArray(errBody?.error?.details) ? errBody.error.details : [];
  const fcmDetail = details.find((d) => d && typeof d.errorCode === 'string');
  if (fcmDetail) return fcmDetail.errorCode;
  return String(errBody?.error?.status || 'UNKNOWN');
}

export function isInvalidTokenError(httpStatus, errorCode, errorMessage = '') {
  if (httpStatus === 404) return true;
  if (INVALID_TOKEN_CODES.has(String(errorCode || '').toUpperCase())) {
    if (errorCode !== 'INVALID_ARGUMENT') return true;
    return /registration token/i.test(String(errorMessage || ''));
  }
  return /unregistered|not a valid fcm registration token/i.test(String(errorMessage || ''));
}

/**
 * Dispatches one real Android notification via FCM HTTP v1 API.
 * Includes both `notification` (OS display in background/killed) and `data` (deep-link routing).
 */
export async function sendFcmMessage({
  deviceToken,
  title,
  body,
  data = {},
  imageUrl = null,
  priority = 'normal',
  eventType = 'general',
  env = getEnvObject(),
  fetchImpl = fetch,
}) {
  const cleanToken = String(deviceToken || '').trim();
  if (!cleanToken) {
    return { ok: false, invalidToken: true, errorCode: 'EMPTY_TOKEN', errorMessage: 'Missing device token.' };
  }
  if (!isFcmConfigured(env)) {
    return { ok: false, invalidToken: false, notConfigured: true, errorCode: 'FCM_NOT_CONFIGURED', errorMessage: 'FCM credentials not set on backend.' };
  }

  let auth;
  try {
    auth = await getFcmAccessToken({ env, fetchImpl });
  } catch (err) {
    return { ok: false, invalidToken: false, errorCode: 'AUTH_ERROR', errorMessage: err.message || 'FCM auth error' };
  }

  const safeData = {};
  for (const [k, v] of Object.entries(data || {})) {
    if (v !== undefined && v !== null) safeData[String(k)] = String(v).slice(0, 1000);
  }
  safeData.title = String(title || '').slice(0, 140);
  safeData.body = String(body || '').slice(0, 500);
  safeData.event_type = String(eventType || 'general');

  const channelId = mapAndroidChannel(eventType);
  const notification = {
    title: String(title || '').slice(0, 140),
    body: String(body || '').slice(0, 240),
  };
  if (imageUrl && /^https:\/\//i.test(String(imageUrl))) {
    notification.image = String(imageUrl);
  }

  const payload = {
    message: {
      token: cleanToken,
      notification,
      data: safeData,
      android: {
        priority: priority === 'high' ? 'HIGH' : 'NORMAL',
        ttl: '86400s',
        notification: {
          channel_id: channelId,
          click_action: 'OPEN_SKAS_NOTIFICATION',
          sound: 'default',
          default_vibrate_timings: true,
          ...(imageUrl && /^https:\/\//i.test(String(imageUrl)) ? { image: String(imageUrl) } : {}),
        },
      },
    },
  };

  try {
    const res = await fetchImpl(`https://fcm.googleapis.com/v1/projects/${auth.projectId}/messages:send`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${auth.token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(payload),
    });
    const json = await res.json().catch(() => ({}));
    if (res.ok && json.name) {
      return { ok: true, messageId: json.name, invalidToken: false };
    }
    const errorCode = extractFcmErrorCode(json);
    const errorMessage = String(json?.error?.message || `FCM HTTP ${res.status}`);
    return {
      ok: false,
      invalidToken: isInvalidTokenError(res.status, errorCode, errorMessage),
      errorCode,
      errorMessage,
    };
  } catch (err) {
    return {
      ok: false,
      invalidToken: false,
      errorCode: 'NETWORK_ERROR',
      errorMessage: err.message || 'Network error dispatching FCM push.',
    };
  }
}

export function formatInr(amount) {
  const num = Number(amount || 0);
  if (!Number.isFinite(num)) return '0.00';
  return num.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

export function formatDateShort(iso) {
  if (!iso) return new Date().toISOString().slice(0, 10);
  return String(iso).slice(0, 10);
}

/**
 * Formats exact required English & Tamil copy + structured action metadata for all business events.
 */
export function buildEventNotification({ eventType, farmerName = 'Farmer', details = {}, language = 'en' }) {
  const lang = String(language || 'en').toLowerCase() === 'ta' ? 'ta' : 'en';
  const isTa = lang === 'ta';
  const safeName = String(farmerName || (isTa ? 'விவசாயி' : 'Farmer')).trim();
  const billNo = String(details.billNumber || '').trim();
  const billAmount = formatInr(details.billAmount ?? details.totalAmount ?? 0);
  const paidAmount = formatInr(details.paidAmount ?? 0);
  const outstandingAmount = formatInr(details.outstandingAmount ?? 0);
  const prevBalance = formatInr(details.previousBalance ?? 0);
  const paymentAmount = formatInr(details.paymentAmount ?? 0);
  const dateStr = formatDateShort(details.date);
  const shopPhone = String(details.shopContact || '').trim();
  const safeImage = sanitizeHttpsUrl(details.imageUrl);
  const safeAttachment = sanitizeHttpsUrl(details.attachmentUrl);

  switch (eventType) {
    case 'new_purchase': {
      const productSummary = details.productSummary
        ? (isTa ? `\nபொருட்கள்: ${details.productSummary}` : `\nItems: ${details.productSummary}`)
        : '';
      return {
        title: isTa ? 'புதிய கொள்முதல் பதிவு செய்யப்பட்டது' : 'New Purchase Recorded',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் பில் எண் #${billNo || 'N/A'} தொகை ₹${billAmount} பதிவு செய்யப்பட்டுள்ளது. உங்கள் நிலுவைத் தொகை ₹${outstandingAmount}.${productSummary}`
          : `Dear ${safeName}, your purchase bill #${billNo || 'N/A'} for ₹${billAmount} has been recorded. Your outstanding balance is ₹${outstandingAmount}.${productSummary}\nPaid: ₹${paidAmount} • Date: ${dateStr}`,
        category: 'billing',
        eventType: 'new_purchase',
        targetType: 'bill',
        targetId: String(details.billId || ''),
        actionLabel: isTa ? 'பில் பார்க்க' : 'View Bill',
        imageUrl: safeImage,
        attachmentUrl: safeAttachment,
        priority: 'high',
        language: lang,
        metadata: { bill_number: billNo, purchase_date: dateStr, items: details.items || [], total_amount: Number(details.billAmount ?? 0), paid_amount: Number(details.paidAmount ?? 0), outstanding_amount: Number(details.outstandingAmount ?? 0) },
      };
    }
    case 'bill_generated':
      return {
        title: isTa ? 'புதிய பில் உருவாக்கப்பட்டது' : 'New Bill Generated',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் புதிய பில் #${billNo || 'N/A'} தொகை ₹${billAmount} தயாராக உள்ளது. நிலுவைத் தொகை: ₹${outstandingAmount}.`
          : `Dear ${safeName}, your new bill #${billNo || 'N/A'} for ₹${billAmount} is available. Outstanding balance: ₹${outstandingAmount}.`,
        category: 'billing',
        eventType: 'bill_generated',
        targetType: 'bill',
        targetId: String(details.billId || ''),
        actionLabel: isTa ? 'பில் விவரம்' : 'View Bill Details',
        imageUrl: safeImage,
        attachmentUrl: safeAttachment,
        priority: 'high',
        language: lang,
        metadata: { bill_number: billNo, total_amount: Number(details.billAmount ?? 0), bill_date: dateStr },
      };
    case 'bill_corrected':
      return {
        title: isTa ? 'பில் திருத்தப்பட்டது' : 'Bill Amount Updated',
        message: isTa
          ? `வணக்கம் ${safeName}, பில் #${billNo || 'N/A'} திருத்தப்பட்டுள்ளது. ${details.reason || 'உங்கள் புதுப்பிக்கப்பட்ட நிலுவைத் தொகையைப் பார்க்கவும்.'}`
          : `Dear ${safeName}, bill #${billNo || 'N/A'} has been updated. ${details.reason || 'Please review your updated account balance.'}`,
        category: 'billing',
        eventType: 'bill_corrected',
        targetType: 'bill',
        targetId: String(details.billId || ''),
        actionLabel: isTa ? 'பில் விவரம்' : 'View Bill Details',
        attachmentUrl: safeAttachment,
        priority: 'high',
        language: lang,
        metadata: { bill_number: billNo, reason: details.reason || '', adjustment_amount: Number(details.adjustmentAmount || 0) },
      };
    case 'credit_balance_increased':
      return {
        title: isTa ? 'கடன் நிலுவை அதிகரித்துள்ளது' : 'Credit Balance Increased',
        message: isTa
          ? `வணக்கம் ${safeName}, பில் #${billNo || 'N/A'} மூலம் உங்கள் கடன் நிலுவை ₹${prevBalance} இல் இருந்து ₹${outstandingAmount} ஆக அதிகரித்துள்ளது.`
          : `Dear ${safeName}, your credit balance increased from ₹${prevBalance} to ₹${outstandingAmount}${billNo ? ` after bill #${billNo}` : ''}.`,
        category: 'credit',
        eventType: 'credit_balance_increased',
        targetType: 'account',
        targetId: String(details.farmerId || ''),
        actionLabel: isTa ? 'கணக்கைப் பார்க்க' : 'View Account',
        priority: 'high',
        language: lang,
        metadata: { previous_balance: Number(details.previousBalance || 0), outstanding_amount: Number(details.outstandingAmount || 0), bill_number: billNo },
      };
    case 'outstanding_balance_changed':
      return {
        title: isTa ? 'நிலுவைத் தொகை புதுப்பிக்கப்பட்டது' : 'Outstanding Balance Changed',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் கணக்கு நிலுவைத் தொகை ₹${prevBalance} இல் இருந்து ₹${outstandingAmount} ஆக மாற்றப்பட்டுள்ளது.`
          : `Dear ${safeName}, your outstanding balance has changed from ₹${prevBalance} to ₹${outstandingAmount}.`,
        category: 'credit',
        eventType: 'outstanding_balance_changed',
        targetType: 'account',
        targetId: String(details.farmerId || ''),
        actionLabel: isTa ? 'கணக்கைப் பார்க்க' : 'View Account',
        priority: 'normal',
        language: lang,
        metadata: { previous_balance: Number(details.previousBalance || 0), outstanding_amount: Number(details.outstandingAmount || 0) },
      };
    case 'credit_due':
    case 'payment_reminder': {
      const dueLine = details.dueDate
        ? (isTa ? `\nசெலுத்த வேண்டிய தேதி: ${details.dueDate}` : `\nDue Date: ${details.dueDate}`)
        : '';
      const overdueLine = Number(details.overdueAmount || 0) > 0
        ? (isTa ? `\nகாலதாமத தொகை: ₹${formatInr(details.overdueAmount)}` : `\nOverdue Amount: ₹${formatInr(details.overdueAmount)}`)
        : '';
      const approachingNote = details.approaching
        ? (isTa ? ' (கெடு தேதி நெருங்குகிறது)' : ' (due date approaching)')
        : '';
      const contactLine = shopPhone ? (isTa ? `\nதொடர்புக்கு: ${shopPhone}` : `\nContact: ${shopPhone}`) : '';
      return {
        title: isTa ? `கடன் நிலுவை நினைவூட்டல்${approachingNote}` : `Credit Payment Reminder${approachingNote}`,
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் நிலுவைத் தொகை ₹${outstandingAmount}.${dueLine}${overdueLine}${contactLine}`
          : `Dear ${safeName}, your outstanding balance is ₹${outstandingAmount}.${dueLine}${overdueLine}${contactLine}`,
        category: 'credit',
        eventType,
        targetType: 'account',
        targetId: String(details.farmerId || ''),
        actionLabel: isTa ? 'கணக்கைப் பார்க்க' : 'View Account',
        priority: Number(details.overdueAmount || 0) > 0 ? 'high' : 'normal',
        language: lang,
        metadata: { outstanding_amount: Number(details.outstandingAmount || 0), due_date: details.dueDate || null, overdue_amount: Number(details.overdueAmount || 0), approaching: Boolean(details.approaching), shop_contact: shopPhone },
      };
    }
    case 'payment_received': {
      const ref = String(details.receiptNumber || details.referenceNote || '').trim();
      const mode = String(details.paymentMode || 'cash').toUpperCase();
      const alloc = details.billAllocation
        ? (isTa ? `\nபில் ஒதுக்கீடு: ${details.billAllocation}` : `\nAllocation: ${details.billAllocation}`)
        : '';
      return {
        title: isTa ? 'பணம் செலுத்துதல் பதிவு செய்யப்பட்டது' : 'Payment Received Successfully',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் ₹${paymentAmount} பணம் செலுத்துதல் வெற்றிகரமாக பதிவு செய்யப்பட்டது. மீதமுள்ள நிலுவைத் தொகை ₹${outstandingAmount}.\nதேதி: ${dateStr} • முறை: ${mode}${ref ? ` • எண்: ${ref}` : ''}${alloc}`
          : `Dear ${safeName}, your payment of ₹${paymentAmount} has been recorded successfully. Remaining balance: ₹${outstandingAmount}.\nDate: ${dateStr} • Method: ${mode}${ref ? ` • Ref: ${ref}` : ''}${alloc}`,
        category: 'payment',
        eventType: 'payment_received',
        targetType: 'payment',
        targetId: String(details.paymentId || ''),
        actionLabel: isTa ? 'ரசீதைப் பார்க்க' : 'View Payment Receipt',
        attachmentUrl: safeAttachment,
        priority: 'high',
        language: lang,
        metadata: { payment_date: dateStr, reference: ref, payment_mode: mode, payment_amount: Number(details.paymentAmount || 0), bill_allocation: details.billAllocation || '', remaining_balance: Number(details.outstandingAmount || 0) },
      };
    }
    case 'partial_payment': {
      const ref = String(details.receiptNumber || details.referenceNote || '').trim();
      return {
        title: isTa ? 'பகுதி பணம் செலுத்துதல் பதிவு செய்யப்பட்டது' : 'Partial Payment Recorded',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் பகுதி பணம் ₹${paymentAmount} பதிவு செய்யப்பட்டுள்ளது. மீதமுள்ள நிலுவைத் தொகை ₹${outstandingAmount}.${ref ? ` (ரசீது: ${ref})` : ''}`
          : `Dear ${safeName}, your partial payment of ₹${paymentAmount} has been recorded. Remaining balance: ₹${outstandingAmount}.${ref ? ` (Ref: ${ref})` : ''}`,
        category: 'payment',
        eventType: 'partial_payment',
        targetType: 'payment',
        targetId: String(details.paymentId || ''),
        actionLabel: isTa ? 'ரசீதைப் பார்க்க' : 'View Payment Receipt',
        priority: 'high',
        language: lang,
        metadata: { payment_amount: Number(details.paymentAmount || 0), remaining_balance: Number(details.outstandingAmount || 0), reference: ref },
      };
    }
    case 'payment_alert':
      return {
        title: String(details.title || (isTa ? 'முக்கிய கட்டண அறிவிப்பு' : 'Important Payment Alert')),
        message: String(details.message || ''),
        category: 'payment',
        eventType: 'payment_alert',
        targetType: details.targetType || 'account',
        targetId: String(details.targetId || details.farmerId || ''),
        actionLabel: details.actionLabel || (isTa ? 'கணக்கைப் பார்க்க' : 'View Account'),
        imageUrl: safeImage,
        attachmentUrl: safeAttachment,
        priority: 'high',
        language: lang,
      };
    case 'new_offer':
    case 'seasonal_offer': {
      const offerTitle = String(details.offerTitle || (isTa ? 'சிறப்பு சலுகை' : 'Special Offer')).trim();
      const bits = [offerTitle];
      if (details.description) bits.push(String(details.description).trim());
      const metaBits = [];
      if (details.productCategory) metaBits.push(`${isTa ? 'வகை' : 'Category'}: ${details.productCategory}`);
      if (details.discountLabel) metaBits.push(`${isTa ? 'தள்ளுபடி' : 'Discount'}: ${details.discountLabel}`);
      if (details.validUntil) metaBits.push(`${isTa ? 'கடைசி தேதி' : 'Valid until'}: ${details.validUntil}`);
      if (metaBits.length) bits.push(metaBits.join(' • '));
      return {
        title: isTa ? 'ஸ்ரீ குமரன் அக்ரோ புதிய சலுகை' : 'New Offer from Sri Kumaran Agro Service',
        message: bits.join('\n'),
        category: 'offer',
        eventType,
        targetType: details.targetType || 'offer',
        targetId: String(details.targetId || details.offerId || ''),
        actionLabel: isTa ? 'சலுகையைப் பார்க்க' : 'View Offer',
        imageUrl: safeImage,
        attachmentUrl: safeAttachment,
        priority: normalizePriority(details.priority || 'normal'),
        language: lang,
        metadata: { offer_title: offerTitle, product_category: details.productCategory || '', discount: details.discountLabel || '', valid_until: details.validUntil || null },
      };
    }
    case 'field_visit_approved':
      return {
        title: isTa ? 'களப் பார்வை கோரிக்கை ஏற்கப்பட்டது' : 'Field Visit Request Approved',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் களப் பார்வை கோரிக்கை (${details.requestCode || ''}) ஏற்கப்பட்டுள்ளது.${details.officerName ? ` அதிகாரி: ${details.officerName}.` : ''}`
          : `Dear ${safeName}, your field visit request (${details.requestCode || ''}) has been approved.${details.officerName ? ` Officer: ${details.officerName}.` : ''}`,
        category: 'field_visit',
        eventType: 'field_visit_approved',
        targetType: 'field_visit',
        targetId: String(details.visitId || ''),
        actionLabel: isTa ? 'விவரம் பார்க்க' : 'View Visit',
        priority: 'normal',
        language: lang,
      };
    case 'field_visit_scheduled':
      return {
        title: isTa ? 'களப் பார்வை திட்டமிடப்பட்டது' : 'Field Visit Scheduled',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் களப் பார்வை (${details.requestCode || ''}) ${details.scheduledDate || 'விரைவில்'} திட்டமிடப்பட்டுள்ளது.${details.officerName ? ` அதிகாரி: ${details.officerName}.` : ''}`
          : `Dear ${safeName}, your field visit (${details.requestCode || ''}) is scheduled for ${details.scheduledDate || 'soon'}.${details.officerName ? ` Officer: ${details.officerName}.` : ''}`,
        category: 'field_visit',
        eventType: 'field_visit_scheduled',
        targetType: 'field_visit',
        targetId: String(details.visitId || ''),
        actionLabel: isTa ? 'விவரம் பார்க்க' : 'View Visit',
        priority: 'normal',
        language: lang,
      };
    case 'field_visit_completed':
      return {
        title: isTa ? 'களப் பார்வை நிறைவடைந்தது' : 'Field Visit Completed',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் களப் பார்வை (${details.requestCode || ''}) நிறைவடைந்தது. குறிப்புகள் மற்றும் பரிந்துரைகளைப் பார்க்க தட்டவும்.`
          : `Dear ${safeName}, your field visit (${details.requestCode || ''}) has been completed. Tap to view officer notes and recommended products.`,
        category: 'field_visit',
        eventType: 'field_visit_completed',
        targetType: 'field_visit',
        targetId: String(details.visitId || ''),
        actionLabel: isTa ? 'அறிக்கை பார்க்க' : 'View Report',
        priority: 'normal',
        language: lang,
      };
    case 'statement_available':
      return {
        title: isTa ? 'புதிய கணக்கு அறிக்கை தயாராக உள்ளது' : 'New Account Statement Available',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் கணக்கு அறிக்கை (${details.periodLabel || 'சமீபத்திய'}) தயாராக உள்ளது. தற்போதைய நிலுவை: ₹${outstandingAmount}.`
          : `Dear ${safeName}, your account statement (${details.periodLabel || 'Latest'}) is ready. Current balance: ₹${outstandingAmount}.`,
        category: 'statement',
        eventType: 'statement_available',
        targetType: 'account',
        targetId: String(details.farmerId || ''),
        actionLabel: isTa ? 'கணக்கைப் பார்க்க' : 'View Account',
        attachmentUrl: safeAttachment,
        priority: 'normal',
        language: lang,
      };
    case 'credit_limit_changed':
      return {
        title: isTa ? 'கடன் வரம்பு புதுப்பிக்கப்பட்டது' : 'Credit Limit Updated',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் அங்கீகரிக்கப்பட்ட கடன் வரம்பு ₹${formatInr(details.newLimit)} (நிலை: ${String(details.creditStatus || 'active').toUpperCase()}).`
          : `Dear ${safeName}, your approved credit limit is now ₹${formatInr(details.newLimit)} (Status: ${String(details.creditStatus || 'active').toUpperCase()}).`,
        category: 'credit',
        eventType: 'credit_limit_changed',
        targetType: 'account',
        targetId: String(details.farmerId || ''),
        actionLabel: isTa ? 'கணக்கைப் பார்க்க' : 'View Account',
        priority: 'high',
        language: lang,
      };
    case 'order_ready':
      return {
        title: isTa ? 'ஆர்டர் எடுத்துச் செல்ல தயாராக உள்ளது' : 'Product Ready for Collection',
        message: isTa
          ? `வணக்கம் ${safeName}, உங்கள் ஆர்டர்${billNo ? ` (#${billNo})` : ''} ஸ்ரீ குமரன் அக்ரோ சர்வீஸில் தயாராக உள்ளது.${shopPhone ? ` தொடர்புக்கு: ${shopPhone}` : ''}`
          : `Dear ${safeName}, your order${billNo ? ` (#${billNo})` : ''} is ready for collection at Sri Kumaran Agro Service.${shopPhone ? ` Contact: ${shopPhone}` : ''}`,
        category: 'billing',
        eventType: 'order_ready',
        targetType: 'bill',
        targetId: String(details.billId || ''),
        actionLabel: isTa ? 'பில் பார்க்க' : 'View Bill',
        priority: 'high',
        language: lang,
      };
    case 'manual_admin':
    case 'shop_announcement':
    default:
      return {
        title: String(details.title || (isTa ? 'கடை அறிவிப்பு' : 'Shop Announcement')),
        message: String(details.message || ''),
        category: details.category || 'announcement',
        eventType: eventType === 'manual_admin' ? 'manual_admin' : 'shop_announcement',
        targetType: details.targetType || 'account',
        targetId: String(details.targetId || details.farmerId || ''),
        actionLabel: details.actionLabel || (isTa ? 'திறக்க' : 'Open App'),
        imageUrl: safeImage,
        attachmentUrl: safeAttachment,
        priority: normalizePriority(details.priority || 'normal'),
        language: lang,
      };
  }
}

/**
 * Resolves deduplicated target farmers for admin offer/announcement campaigns.
 */
export function resolveTargetFarmers(allFarmers, targetScope = 'all', targetValues = []) {
  const active = (Array.isArray(allFarmers) ? allFarmers : []).filter((f) => f && f.id && f.is_active !== false);
  const values = (Array.isArray(targetValues) ? targetValues : [])
    .map((v) => String(v || '').trim().toLowerCase())
    .filter(Boolean);
  const valueSet = new Set(values);

  switch (targetScope) {
    case 'selected_farmers':
      return active.filter((f) => valueSet.has(String(f.id).toLowerCase()) || valueSet.has(String(f.farmer_code || '').toLowerCase()));
    case 'villages':
      return active.filter((f) => valueSet.has(String(f.village || '').trim().toLowerCase()));
    case 'districts':
      return active.filter((f) => valueSet.has(String(f.district || '').trim().toLowerCase()));
    case 'groups':
      return active.filter((f) => {
        const tier = String(f.membership_level || f.customer_group || '').trim().toLowerCase();
        const credit = String(f.credit_status || '').trim().toLowerCase();
        return valueSet.has(tier) || valueSet.has(credit);
      });
    case 'all':
    default:
      return active;
  }
}

export function computeNextRetryIso(attemptCount) {
  const mins = [2, 10, 30][Math.min(Math.max(0, attemptCount - 1), 2)];
  return new Date(Date.now() + mins * 60_000).toISOString();
}

export function makeCampaignDedupKey(prefix = 'camp') {
  return `${prefix}_${crypto.randomBytes(6).toString('hex')}`;
}
