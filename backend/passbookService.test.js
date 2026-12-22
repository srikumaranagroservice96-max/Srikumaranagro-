import test from 'node:test';
import assert from 'node:assert/strict';
import {
  classifyLedgerTransaction,
  computePassbookLedger,
  buildBillDetail,
  buildPassbookCsv,
  buildPassbookPdfBuffer,
  resolveStatementRange,
} from './passbookService.js';

const baseFarmer = {
  id: 'farmer-1',
  farmer_code: 'SKAS-F0001',
  full_name: 'Karthik Raman',
  mobile_number: '9876543210',
  village: 'Erode',
  district: 'Erode',
  opening_balance: 500,
  credit_limit: 20000,
  outstanding_balance: 2200,
};

test('classifies all 6 canonical transaction types accurately', () => {
  assert.equal(classifyLedgerTransaction({ entry_type: 'debit', reference_number: 'SKAS-INV-001', bill_id: 'b1', debit_amount: 1000 }), 'Purchase Bill');
  assert.equal(classifyLedgerTransaction({ entry_type: 'credit', reference_number: 'RCP-001', payment_id: 'p1', credit_amount: 400 }), 'Payment Received');
  assert.equal(classifyLedgerTransaction({ entry_type: 'adjustment', reference_number: 'CADJ-001', description: 'Credit Adjustment: rebate', credit_amount: 100 }), 'Credit Adjustment');
  assert.equal(classifyLedgerTransaction({ entry_type: 'adjustment', reference_number: 'DADJ-001', description: 'Debit Adjustment: transport', debit_amount: 200 }), 'Debit Adjustment');
  assert.equal(classifyLedgerTransaction({ entry_type: 'adjustment', reference_number: 'DADJ-002', description: 'Bill correction: qty', debit_amount: 50 }), 'Bill Correction');
  assert.equal(classifyLedgerTransaction({ entry_type: 'reversal', reference_number: 'REV-RCP-001', payment_id: 'p1', description: 'REVERSAL of RCP-001', debit_amount: 400 }), 'Payment Reversal');
});

test('computes chronological running balance for bill, partial payment, adjustments & reversal', () => {
  const rows = [
    { id: 'l1', txn_date: '2026-12-01T10:00:00Z', created_at: '2026-12-01T10:00:00Z', entry_type: 'debit', reference_number: 'SKAS-INV-001', bill_id: 'b1', description: 'Bill SKAS-INV-001', debit_amount: 2500, credit_amount: 0 },
    { id: 'l2', txn_date: '2026-12-05T10:00:00Z', created_at: '2026-12-05T10:00:00Z', entry_type: 'credit', reference_number: 'RCP-001', payment_id: 'p1', description: 'Payment received (cash)', debit_amount: 0, credit_amount: 1000 },
    { id: 'l3', txn_date: '2026-12-10T10:00:00Z', created_at: '2026-12-10T10:00:00Z', entry_type: 'adjustment', reference_number: 'CADJ-001', description: 'Credit Adjustment: seasonal rebate', debit_amount: 0, credit_amount: 200 },
    { id: 'l4', txn_date: '2026-12-12T10:00:00Z', created_at: '2026-12-12T10:00:00Z', entry_type: 'reversal', reference_number: 'REV-RCP-001', payment_id: 'p1', reverses_entry_id: 'l2', description: 'REVERSAL of RCP-001 bounced', debit_amount: 400, credit_amount: 0 },
  ];
  const bills = [
    { id: 'b1', bill_number: 'SKAS-INV-001', bill_date: '2026-12-01', due_date: '2026-12-15', total_amount: 2500, amount_paid: 1000, balance_due: 1500, status: 'partial', is_cancelled: false },
  ];
  const payments = [
    { id: 'p1', receipt_number: 'RCP-001', status: 'confirmed' },
  ];

  const pb = computePassbookLedger({ farmer: baseFarmer, ledgerRows: rows, bills, payments, sortOrder: 'asc' });
  // 500 opening + 2500 - 1000 - 200 + 400 = 2200
  assert.equal(pb.opening_balance, 500);
  assert.equal(pb.total_purchases, 2500);
  assert.equal(pb.total_payments, 1000);
  assert.equal(pb.credit_adjustments, 200);
  assert.equal(pb.payment_reversals, 400);
  assert.equal(pb.closing_balance, 2200);
  assert.equal(pb.balance_drift, 0);
  assert.equal(pb.transactions.length, 4);
  assert.equal(pb.transactions[0].running_balance, 3000);
  assert.equal(pb.transactions[1].running_balance, 2000);
  assert.equal(pb.transactions[1].is_reversed, true);
  assert.equal(pb.transactions[1].status, 'Reversed');
  assert.equal(pb.transactions[2].running_balance, 1800);
  assert.equal(pb.transactions[3].running_balance, 2200);
  assert.equal(pb.outstanding_bills.length, 1);
  assert.equal(pb.outstanding_bills[0].balance_due, 1500);
});

test('date range filter rolls prior transactions into period opening balance', () => {
  const rows = [
    { id: 'l1', txn_date: '2026-11-20T08:00:00Z', entry_type: 'debit', reference_number: 'SKAS-INV-001', bill_id: 'b1', debit_amount: 1000, credit_amount: 0 },
    { id: 'l2', txn_date: '2026-12-02T08:00:00Z', entry_type: 'credit', reference_number: 'RCP-002', payment_id: 'p2', debit_amount: 0, credit_amount: 300 },
  ];
  const pb = computePassbookLedger({ farmer: baseFarmer, ledgerRows: rows, from: '2026-12-01', to: '2026-12-31' });
  assert.equal(pb.opening_balance, 1500); // 500 + 1000 prior
  assert.equal(pb.total_payments, 300);
  assert.equal(pb.closing_balance, 1200);
  assert.equal(pb.transactions.length, 1);
});

test('detects drift when cached balance diverges from ledger sum', () => {
  const pb = computePassbookLedger({
    farmer: { ...baseFarmer, outstanding_balance: 999 },
    ledgerRows: [{ id: 'l1', txn_date: '2026-12-01', entry_type: 'debit', reference_number: 'SKAS-INV-1', debit_amount: 100, credit_amount: 0 }],
  });
  // Ledger = 500 + 100 = 600; cached = 999; drift = 399
  assert.equal(pb.computed_ledger_balance, 600);
  assert.equal(pb.balance_drift, 399);
});

test('buildBillDetail computes bill-wise remaining balance and payment history', () => {
  const detail = buildBillDetail({
    bill: { id: 'b1', bill_number: 'SKAS-INV-10', bill_date: '2026-12-01', due_date: '2026-12-15', total_amount: 3000, amount_paid: 1200, balance_due: 1800 },
    items: [{ id: 'i1', product_name: 'Urea 45kg', quantity: 5, unit_price: 600, line_total: 3000 }],
    allocations: [{ payment_id: 'p1', allocated_amount: 1200 }],
    paymentsById: new Map([['p1', { id: 'p1', receipt_number: 'RCP-10', payment_date: '2026-12-04', payment_mode: 'upi', amount_paid: 1200, status: 'confirmed' }]]),
  });
  assert.equal(detail.status, 'partial');
  assert.equal(detail.remaining_balance, 1800);
  assert.equal(detail.items[0].product_name, 'Urea 45kg');
  assert.equal(detail.payment_history.length, 1);
  assert.equal(detail.payment_history[0].receipt_number, 'RCP-10');
});

test('generates valid PDF statement buffer and CSV export', () => {
  const range = resolveStatementRange({ mode: 'monthly', nowDate: new Date('2026-12-15T00:00:00Z') });
  assert.equal(range.from, '2026-12-01');
  assert.equal(range.to, '2026-12-31');

  const pb = computePassbookLedger({
    farmer: baseFarmer,
    ledgerRows: [{ id: 'l1', txn_date: '2026-12-05', entry_type: 'debit', reference_number: 'SKAS-INV-01', bill_id: 'b1', description: 'Fertilizer purchase', debit_amount: 1000, credit_amount: 0 }],
    bills: [{ id: 'b1', bill_number: 'SKAS-INV-01', bill_date: '2026-12-05', total_amount: 1000, amount_paid: 0, balance_due: 1000, is_cancelled: false }],
  });

  const pdf = buildPassbookPdfBuffer({ passbook: pb, business: { business_name: 'SRI KUMARAN AGRO SERVICE', phone: '9876543210' }, statementLabel: range.label });
  assert.ok(Buffer.isBuffer(pdf));
  assert.ok(pdf.length > 300);
  assert.equal(pdf.subarray(0, 8).toString('latin1'), '%PDF-1.4');

  const csv = buildPassbookCsv({ passbook: pb, business: { phone: '9876543210' } });
  assert.ok(csv.includes('SRI KUMARAN AGRO SERVICE'));
  assert.ok(csv.includes('SKAS-INV-01'));
  assert.ok(csv.includes('1000.00'));
});
