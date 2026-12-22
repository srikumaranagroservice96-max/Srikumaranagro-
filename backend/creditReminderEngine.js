import { formatInr } from './pushService.js';

export const DEFAULT_REMINDER_STAGES = [
  { stage_key: 'before_3',   display_name: '3 Days Before Due Date', day_offset: -3, is_enabled: true, push_enabled: true, priority: 'normal', title_en: 'Payment Due Reminder',        title_ta: 'கட்டண கெடு நினைவூட்டல்',        sort_order: 1 },
  { stage_key: 'on_due',     display_name: 'On Due Date',             day_offset: 0,  is_enabled: true, push_enabled: true, priority: 'high',   title_en: 'Payment Due Today',           title_ta: 'இன்று கட்டண கெடு தேதி',         sort_order: 2 },
  { stage_key: 'after_3',    display_name: '3 Days After Due Date',   day_offset: 3,  is_enabled: true, push_enabled: true, priority: 'normal', title_en: 'Payment Due Reminder',        title_ta: 'கட்டண நினைவூட்டல்',            sort_order: 3 },
  { stage_key: 'overdue_7',  display_name: '7 Days Overdue',          day_offset: 7,  is_enabled: true, push_enabled: true, priority: 'high',   title_en: 'Outstanding Credit Alert',    title_ta: 'நிலுவைக் கடன் எச்சரிக்கை',       sort_order: 4 },
  { stage_key: 'overdue_15', display_name: '15 Days Overdue',         day_offset: 15, is_enabled: true, push_enabled: true, priority: 'high',   title_en: 'Outstanding Credit Alert',    title_ta: 'முக்கிய கடன் நிலுவை எச்சரிக்கை', sort_order: 5 },
  { stage_key: 'overdue_30', display_name: '30 Days Overdue',         day_offset: 30, is_enabled: true, push_enabled: true, priority: 'high',   title_en: 'Urgent Overdue Credit Alert', title_ta: 'அவசர நிலுவைக் கடன் எச்சரிக்கை',  sort_order: 6 },
];

/**
 * Computes exact date string (YYYY-MM-DD) and hour (0-23) in Asia/Kolkata (or supplied TZ).
 */
export function getIstDateParts(date = new Date(), timeZone = 'Asia/Kolkata') {
  const safeTz = timeZone || 'Asia/Kolkata';
  const fmt = new Intl.DateTimeFormat('en-CA', {
    timeZone: safeTz,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    hour12: false,
  });
  const parts = Object.fromEntries(fmt.formatToParts(date).map((p) => [p.type, p.value]));
  const rawHour = Number(parts.hour || 0);
  return {
    dateIso: `${parts.year}-${parts.month}-${parts.day}`,
    monthIso: `${parts.year}-${parts.month}`,
    hour: rawHour === 24 ? 0 : rawHour,
    timeZone: safeTz,
  };
}

/**
 * Returns true if hourIst falls inside the quiet-hours window [startHour, endHour).
 * Correctly handles overnight spans such as 21 -> 8 (9 PM to 8 AM).
 */
export function isWithinQuietHours(hourIst, startHour = 21, endHour = 8) {
  const h = Number(hourIst);
  const s = Number(startHour);
  const e = Number(endHour);
  if (s === e) return false; // disabled when identical
  if (s < e) return h >= s && h < e;
  return h >= s || h < e;
}

export function addDaysIso(dateIso, days) {
  const base = new Date(`${String(dateIso).slice(0, 10)}T00:00:00Z`);
  if (Number.isNaN(base.getTime())) return String(dateIso).slice(0, 10);
  base.setUTCDate(base.getUTCDate() + Number(days || 0));
  return base.toISOString().slice(0, 10);
}

export function computeBillDueDate(bill, fallbackDueDays = 30) {
  if (bill?.due_date) return String(bill.due_date).slice(0, 10);
  const billDate = bill?.bill_date ? String(bill.bill_date).slice(0, 10) : getIstDateParts().dateIso;
  const duePeriod = Number(bill?.credit_due_period_days ?? bill?.farmers?.credit_due_period_days ?? fallbackDueDays ?? 30);
  return addDaysIso(billDate, Math.max(1, duePeriod));
}

export function computeDaysFromDue(dueDateIso, todayIstIso) {
  const dueMs = new Date(`${String(dueDateIso).slice(0, 10)}T00:00:00Z`).getTime();
  const todayMs = new Date(`${String(todayIstIso).slice(0, 10)}T00:00:00Z`).getTime();
  if (Number.isNaN(dueMs) || Number.isNaN(todayMs)) return 0;
  return Math.round((todayMs - dueMs) / 86_400_000);
}

export function makeBillStageDedupKey(billId, stageKey) {
  return `cr_${String(billId)}_${String(stageKey)}`;
}

/**
 * Plans the per-bill schedule records for all configured stages when a bill has unpaid balance.
 */
export function planBillSchedules({ bill, stages = DEFAULT_REMINDER_STAGES, fallbackDueDays = 30 }) {
  const balanceDue = Math.round(Number(bill?.balance_due || 0) * 100) / 100;
  if (!bill?.id || !bill?.farmer_id || bill?.is_cancelled || balanceDue <= 0.01) {
    return [];
  }
  const dueDate = computeBillDueDate(bill, fallbackDueDays);
  return (stages || DEFAULT_REMINDER_STAGES).map((st) => ({
    bill_id: bill.id,
    farmer_id: bill.farmer_id,
    stage_key: st.stage_key,
    bill_number: String(bill.bill_number || ''),
    due_date: dueDate,
    scheduled_for_date: addDaysIso(dueDate, Number(st.day_offset || 0)),
    expected_due_amount: balanceDue,
    dedup_key: makeBillStageDedupKey(bill.id, st.stage_key),
    status: 'pending',
  }));
}

/**
 * Generates exact Phase 3 English and Tamil credit reminder notification copy.
 */
export function buildCreditReminderCopy({
  stageConfig,
  farmerName = 'Farmer',
  billNumber = '',
  dueAmount = 0,
  overdueAmount = 0,
  dueDate = '',
  daysFromDue = 0,
  shopContact = '',
  language = 'en',
}) {
  const isTa = String(language || 'en').toLowerCase() === 'ta';
  const safeName = String(farmerName || (isTa ? 'விவசாயி' : 'Farmer')).trim();
  const formattedDue = formatInr(dueAmount);
  const formattedOverdue = formatInr(overdueAmount > 0 ? overdueAmount : dueAmount);
  const isOverdue = Number(daysFromDue) > 0 || String(stageConfig?.stage_key || '').startsWith('overdue_');
  const phoneNote = shopContact
    ? (isTa ? ` தொடர்புக்கு: ${shopContact}.` : ` Contact: ${shopContact}.`)
    : '';

  if (isOverdue) {
    const title = isTa
      ? (stageConfig?.title_ta || 'நிலுவைக் கடன் எச்சரிக்கை')
      : (stageConfig?.title_en || 'Outstanding Credit Alert');
    const daysText = Number(daysFromDue) > 0
      ? (isTa ? ` (${daysFromDue} நாட்கள் காலதாமதம்)` : ` (${daysFromDue} days overdue)`)
      : '';
    const message = isTa
      ? `வணக்கம் ${safeName}, பில் #${billNumber || 'N/A'} க்கான உங்கள் நிலுவைத் தொகை ₹${formattedOverdue}${daysText}. தயவுசெய்து உங்கள் விவசாயி கணக்கைப் பார்க்கவும்.${phoneNote}`
      : `Dear ${safeName}, your overdue balance is ₹${formattedOverdue}${billNumber ? ` for bill #${billNumber}` : ''}${daysText}. Please review your farmer account.${phoneNote}`;
    return {
      title,
      message,
      priority: stageConfig?.priority || 'high',
      category: 'credit',
      actionLabel: isTa ? 'கணக்கைப் பார்க்க' : 'View Account',
      language: isTa ? 'ta' : 'en',
    };
  }

  const title = isTa
    ? (stageConfig?.title_ta || 'கட்டண கெடு நினைவூட்டல்')
    : (stageConfig?.title_en || 'Payment Due Reminder');
  const dueDateLine = dueDate
    ? (isTa ? ` (கெடு தேதி: ${dueDate})` : ` (Due: ${dueDate})`)
    : '';
  const message = isTa
    ? `வணக்கம் ${safeName}, உங்கள் பில் #${billNumber || 'N/A'} க்கு ₹${formattedDue} நிலுவை உள்ளது${dueDateLine}. பணம் செலுத்த ஸ்ரீ குமரன் அக்ரோ சர்வீஸைத் தொடர்பு கொள்ளவும்.${phoneNote}`
    : `Dear ${safeName}, your bill #${billNumber || 'N/A'} has an outstanding amount of ₹${formattedDue}${dueDateLine}. Please contact Sri Kumaran Agro Service for payment.${phoneNote}`;
  return {
    title,
    message,
    priority: stageConfig?.priority || (daysFromDue === 0 ? 'high' : 'normal'),
    category: 'credit',
    actionLabel: isTa ? 'பில் பார்க்க' : 'View Bill',
    language: isTa ? 'ta' : 'en',
  };
}

/**
 * Pure transaction-safe calculator for Admin Credit Collection Dashboard metrics.
 */
export function computeCreditCollectionSummary({
  farmers = [],
  bills = [],
  payments = [],
  todayIst = getIstDateParts().dateIso,
  fallbackDueDays = 30,
}) {
  const farmerMap = new Map();
  for (const f of farmers) farmerMap.set(f.id, f);

  const monthPrefix = String(todayIst).slice(0, 7);
  let totalOutstanding = 0;
  let totalOverdue = 0;
  const pendingFarmerIds = new Set();
  const overdue7FarmerIds = new Set();
  const overdue15FarmerIds = new Set();
  const overdue30FarmerIds = new Set();

  const billRows = [];
  for (const b of bills) {
    if (b.is_cancelled) continue;
    const dueAmt = Math.round(Number(b.balance_due || 0) * 100) / 100;
    if (dueAmt <= 0.01) continue;
    const farmer = farmerMap.get(b.farmer_id) || b.farmers || {};
    const dueDate = computeBillDueDate(b, fallbackDueDays);
    const daysOverdue = computeDaysFromDue(dueDate, todayIst);

    totalOutstanding += dueAmt;
    pendingFarmerIds.add(b.farmer_id);
    if (daysOverdue > 0) totalOverdue += dueAmt;
    if (daysOverdue >= 7) overdue7FarmerIds.add(b.farmer_id);
    if (daysOverdue >= 15) overdue15FarmerIds.add(b.farmer_id);
    if (daysOverdue >= 30) overdue30FarmerIds.add(b.farmer_id);

    billRows.push({
      bill_id: b.id,
      bill_number: b.bill_number || '',
      farmer_id: b.farmer_id,
      farmer_name: farmer.full_name || 'Farmer',
      farmer_code: farmer.farmer_code || '',
      mobile_number: farmer.mobile_number || '',
      village: farmer.village || '',
      district: farmer.district || '',
      preferred_language: farmer.preferred_language || 'en',
      reminders_paused: Boolean(farmer.reminders_paused),
      bill_date: String(b.bill_date || '').slice(0, 10),
      due_date: dueDate,
      bill_amount: Number(b.total_amount || 0),
      amount_paid: Number(b.amount_paid || 0),
      due_amount: dueAmt,
      days_overdue: daysOverdue,
      aging_bucket: daysOverdue >= 30 ? '30+' : daysOverdue >= 15 ? '15-29' : daysOverdue >= 7 ? '7-14' : daysOverdue > 0 ? '1-6' : 'upcoming',
    });
  }

  let collectionThisMonth = 0;
  for (const p of payments) {
    const pDate = String(p.payment_date || p.created_at || '').slice(0, 7);
    if (pDate === monthPrefix) {
      collectionThisMonth += Number(p.amount_paid || 0);
    }
  }

  billRows.sort((a, b) => b.days_overdue - a.days_overdue || b.due_amount - a.due_amount);

  return {
    today_ist: todayIst,
    total_outstanding_credit: Math.round(totalOutstanding * 100) / 100,
    total_overdue_credit: Math.round(totalOverdue * 100) / 100,
    farmers_with_pending_count: pendingFarmerIds.size,
    farmers_overdue_7_count: overdue7FarmerIds.size,
    farmers_overdue_15_count: overdue15FarmerIds.size,
    farmers_overdue_30_count: overdue30FarmerIds.size,
    collection_this_month: Math.round(collectionThisMonth * 100) / 100,
    pending_bills: billRows,
  };
}
