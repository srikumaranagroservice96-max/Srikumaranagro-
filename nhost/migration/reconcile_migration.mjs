import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { createNhostGraphqlClient, resolveNhostEndpoints } from '../functions/_shared/nhostDb.js';

/**
 * Financial & Row-Count Reconciliation Script (Pure Integer Paise Arithmetic)
 * Compares source export JSON against live Nhost PostgreSQL rows to verify zero drift.
 *
 * Usage:
 *   NHOST_SUBDOMAIN=... NHOST_REGION=... NHOST_ADMIN_SECRET=... \
 *   node nhost/migration/reconcile_migration.mjs ./backup_export.json
 */
function toPaise(val) {
  const num = Number(val || 0);
  if (!Number.isFinite(num)) return 0n;
  return BigInt(Math.round(num * 100));
}

function formatPaise(paise) {
  const sign = paise < 0n ? '-' : '';
  const abs = paise < 0n ? -paise : paise;
  return `${sign}${abs / 100n}.${String(abs % 100n).padStart(2, '0')}`;
}

export function reconcileDataset(source, target) {
  const tables = ['farmers', 'bills', 'payments', 'account_ledger', 'products', 'field_visit_requests', 'staff_users'];
  const report = { ok: true, counts: {}, financialPaise: {}, ledgerDriftFarmers: [] };

  for (const t of tables) {
    const srcCount = (source[t] || []).length;
    const dstCount = (target[t] || []).length;
    report.counts[t] = { source: srcCount, target: dstCount, match: srcCount === dstCount };
    if (srcCount !== dstCount) report.ok = false;
  }

  const sumField = (rows, field) => (rows || []).reduce((acc, r) => acc + toPaise(r[field]), 0n);
  const billSrc = sumField(source.bills, 'total_amount');
  const billDst = sumField(target.bills, 'total_amount');
  const paySrc = sumField(source.payments, 'amount_paid');
  const payDst = sumField(target.payments, 'amount_paid');
  report.financialPaise = {
    bills_total: { source: formatPaise(billSrc), target: formatPaise(billDst), match: billSrc === billDst },
    payments_total: { source: formatPaise(paySrc), target: formatPaise(payDst), match: paySrc === payDst },
  };
  if (billSrc !== billDst || paySrc !== payDst) report.ok = false;

  const ledgerByFarmer = new Map();
  for (const entry of target.account_ledger || []) {
    if (entry.is_reversed) continue;
    const prev = ledgerByFarmer.get(entry.farmer_id) || 0n;
    ledgerByFarmer.set(entry.farmer_id, prev + toPaise(entry.debit_amount ?? entry.debit) - toPaise(entry.credit_amount ?? entry.credit));
  }
  for (const farmer of target.farmers || []) {
    const expected = toPaise(farmer.opening_balance) + (ledgerByFarmer.get(farmer.id) || 0n);
    const cached = toPaise(farmer.outstanding_balance);
    if (expected !== cached) {
      report.ok = false;
      report.ledgerDriftFarmers.push({
        farmer_id: farmer.id,
        cached_balance: formatPaise(cached),
        ledger_balance: formatPaise(expected),
      });
    }
  }
  return report;
}

const isDirectRun = process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href;
if (isDirectRun) {
  const exportPath = process.argv[2];
  if (!exportPath || !fs.existsSync(exportPath)) {
    console.error('Usage: node nhost/migration/reconcile_migration.mjs <path-to-export.json>');
    process.exit(1);
  }
  const endpoints = resolveNhostEndpoints({
    subdomain: process.env.NHOST_SUBDOMAIN,
    region: process.env.NHOST_REGION,
    graphqlUrl: process.env.NHOST_GRAPHQL_URL || process.env.HASURA_GRAPHQL_ENDPOINT,
  });
  const adminSecret = String(process.env.NHOST_ADMIN_SECRET || process.env.HASURA_GRAPHQL_ADMIN_SECRET || '').trim();
  if (!endpoints.graphqlUrl || !adminSecret) {
    console.error('Error: Set NHOST_SUBDOMAIN, NHOST_REGION, and NHOST_ADMIN_SECRET.');
    process.exit(1);
  }
  const source = JSON.parse(fs.readFileSync(exportPath, 'utf8'));
  const db = createNhostGraphqlClient({ graphqlUrl: endpoints.graphqlUrl, adminSecret });
  const target = {};
  for (const t of ['farmers', 'bills', 'payments', 'account_ledger', 'products', 'field_visit_requests', 'staff_users']) {
    const { data, error } = await db.from(t).select('*');
    if (error) {
      console.error(`Failed fetching ${t}:`, error.message);
      process.exit(1);
    }
    target[t] = data || [];
  }
  const report = reconcileDataset(source, target);
  console.log(JSON.stringify(report, null, 2));
  process.exit(report.ok ? 0 : 1);
}
