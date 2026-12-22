import test from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_REMINDER_STAGES,
  buildCreditReminderCopy,
  computeCreditCollectionSummary,
  computeDaysFromDue,
  getIstDateParts,
  isWithinQuietHours,
  makeBillStageDedupKey,
  planBillSchedules,
} from './creditReminderEngine.js';

test('getIstDateParts and quiet hours enforce Asia/Kolkata overnight window', () => {
  // 2026-12-21T16:30:00Z == 2026-12-21 22:00 IST (quiet)
  const lateIst = getIstDateParts(new Date('2026-12-21T16:30:00Z'), 'Asia/Kolkata');
  assert.equal(lateIst.dateIso, '2026-12-21');
  assert.equal(lateIst.hour, 22);
  assert.equal(isWithinQuietHours(lateIst.hour, 21, 8), true);

  // 2026-12-22T01:30:00Z == 2026-12-22 07:00 IST (quiet)
  const earlyIst = getIstDateParts(new Date('2026-12-22T01:30:00Z'), 'Asia/Kolkata');
  assert.equal(earlyIst.hour, 7);
  assert.equal(isWithinQuietHours(earlyIst.hour, 21, 8), true);

  // 2026-12-22T04:00:00Z == 2026-12-22 09:30 IST (allowed)
  const morningIst = getIstDateParts(new Date('2026-12-22T04:00:00Z'), 'Asia/Kolkata');
  assert.equal(morningIst.hour, 9);
  assert.equal(isWithinQuietHours(morningIst.hour, 21, 8), false);
});

test('planBillSchedules creates 6 deduped stages and skips paid/cancelled bills', () => {
  const unpaidBill = {
    id: 'bill-123',
    farmer_id: 'f-1',
    bill_number: 'SK-101',
    bill_date: '2026-12-01',
    due_date: '2026-12-31',
    balance_due: 2500,
    is_cancelled: false,
  };
  const plan = planBillSchedules({ bill: unpaidBill, stages: DEFAULT_REMINDER_STAGES });
  assert.equal(plan.length, 6);
  assert.equal(plan[0].stage_key, 'before_3');
  assert.equal(plan[0].scheduled_for_date, '2026-12-28');
  assert.equal(plan[0].dedup_key, makeBillStageDedupKey('bill-123', 'before_3'));
  assert.equal(plan[5].stage_key, 'overdue_30');
  assert.equal(plan[5].scheduled_for_date, '2027-01-30');

  // Fully paid or cancelled bill produces zero pending reminders
  assert.equal(planBillSchedules({ bill: { ...unpaidBill, balance_due: 0 } }).length, 0);
  assert.equal(planBillSchedules({ bill: { ...unpaidBill, is_cancelled: true } }).length, 0);
});

test('buildCreditReminderCopy formats English & Tamil due and overdue alerts accurately', () => {
  const dueEn = buildCreditReminderCopy({
    stageConfig: DEFAULT_REMINDER_STAGES[0],
    farmerName: 'Selvam',
    billNumber: 'INV-55',
    dueAmount: 1200,
    dueDate: '2026-12-24',
    daysFromDue: -3,
    language: 'en',
  });
  assert.equal(dueEn.title, 'Payment Due Reminder');
  assert.match(dueEn.message, /Dear Selvam, your bill #INV-55 has an outstanding amount of ₹1,200\.00/);

  const overdueTa = buildCreditReminderCopy({
    stageConfig: DEFAULT_REMINDER_STAGES[3],
    farmerName: 'செல்வம்',
    billNumber: 'INV-55',
    dueAmount: 1200,
    overdueAmount: 1200,
    daysFromDue: 7,
    language: 'ta',
  });
  assert.equal(overdueTa.title, 'நிலுவைக் கடன் எச்சரிக்கை');
  assert.match(overdueTa.message, /செல்வம்/);
  assert.match(overdueTa.message, /₹1,200\.00/);
  assert.equal(overdueTa.language, 'ta');
});

test('computeCreditCollectionSummary calculates exact aging buckets & partial payment balances', () => {
  const todayIst = '2026-12-21';
  assert.equal(computeDaysFromDue('2026-12-14', todayIst), 7);
  const farmers = [
    { id: 'f1', full_name: 'A', village: 'Erode', district: 'Erode', reminders_paused: false },
    { id: 'f2', full_name: 'B', village: 'Gobi', district: 'Erode', reminders_paused: true },
    { id: 'f3', full_name: 'C', village: 'Pollachi', district: 'Coimbatore', reminders_paused: false },
  ];
  const bills = [
    { id: 'b1', farmer_id: 'f1', bill_number: 'B1', bill_date: '2026-11-01', due_date: '2026-12-14', total_amount: 2000, amount_paid: 500, balance_due: 1500, is_cancelled: false }, // 7d overdue
    { id: 'b2', farmer_id: 'f2', bill_number: 'B2', bill_date: '2026-10-01', due_date: '2026-12-06', total_amount: 3000, amount_paid: 0, balance_due: 3000, is_cancelled: false }, // 15d overdue
    { id: 'b3', farmer_id: 'f3', bill_number: 'B3', bill_date: '2026-09-01', due_date: '2026-11-20', total_amount: 4000, amount_paid: 1000, balance_due: 3000, is_cancelled: false }, // 31d overdue
    { id: 'b4', farmer_id: 'f1', bill_number: 'B4', bill_date: '2026-12-01', due_date: '2026-12-24', total_amount: 1000, amount_paid: 0, balance_due: 1000, is_cancelled: false }, // upcoming
    { id: 'b5', farmer_id: 'f1', bill_number: 'B5', bill_date: '2026-11-01', due_date: '2026-11-15', total_amount: 5000, amount_paid: 5000, balance_due: 0, is_cancelled: false }, // paid - excluded
  ];
  const payments = [
    { amount_paid: 500, payment_date: '2026-12-10' },
    { amount_paid: 1000, payment_date: '2026-12-18' },
    { amount_paid: 2000, payment_date: '2026-11-20' }, // previous month excluded
  ];

  const sum = computeCreditCollectionSummary({ farmers, bills, payments, todayIst });
  assert.equal(sum.total_outstanding_credit, 8500);
  assert.equal(sum.total_overdue_credit, 7500);
  assert.equal(sum.farmers_with_pending_count, 3);
  assert.equal(sum.farmers_overdue_7_count, 3);
  assert.equal(sum.farmers_overdue_15_count, 2);
  assert.equal(sum.farmers_overdue_30_count, 1);
  assert.equal(sum.collection_this_month, 1500);
  assert.equal(sum.pending_bills.length, 4);
  assert.equal(sum.pending_bills[0].bill_number, 'B3');
  assert.equal(sum.pending_bills[0].aging_bucket, '30+');
});
