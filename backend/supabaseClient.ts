/**
 * SRI KUMARAN AGRO SERVICE — TypeScript Supabase Backend Integration
 * Strictly SERVER-SIDE ONLY. Never import this file in browser, PWA, or Android APK code.
 * Never expose SUPABASE_SERVICE_ROLE_KEY to clients.
 */
import { createClient, type SupabaseClient } from '@supabase/supabase-js';
import type {
  BillRow,
  FarmerBalanceSummary,
  FarmerRow,
  FarmerStatementRow,
  StaffRole,
} from '../supabase/types/database.types.js';

export function createServiceSupabaseClient(): SupabaseClient {
  const url = process.env.SUPABASE_URL;
  const serviceKey = process.env.SUPABASE_SERVICE_ROLE_KEY;
  if (!url || !serviceKey) {
    throw new Error('SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY must be configured on the server.');
  }
  return createClient(url, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });
}

export async function getFarmerByMobile(
  supabase: SupabaseClient,
  mobile10: string,
): Promise<FarmerRow | null> {
  const clean = mobile10.replace(/\D/g, '').slice(-10);
  const { data, error } = await supabase
    .from('farmers')
    .select('*')
    .eq('mobile_number', clean)
    .maybeSingle();
  if (error) throw error;
  return (data as FarmerRow | null) ?? null;
}

export async function getFarmerBillsWithItems(
  supabase: SupabaseClient,
  farmerId: string,
): Promise<Array<BillRow & { bill_items: unknown[]; payment_allocations: unknown[] }>> {
  const { data, error } = await supabase
    .from('bills')
    .select('*, bill_items(*), payment_allocations(*)')
    .eq('farmer_id', farmerId)
    .order('bill_date', { ascending: false });
  if (error) throw error;
  return (data ?? []) as Array<BillRow & { bill_items: unknown[]; payment_allocations: unknown[] }>;
}

export async function getFarmerBalance(
  supabase: SupabaseClient,
  farmerId: string,
): Promise<FarmerBalanceSummary | null> {
  const { data, error } = await supabase.rpc('calculate_farmer_balance', {
    p_farmer_id: farmerId,
  });
  if (error) throw error;
  const rows = (data ?? []) as FarmerBalanceSummary[];
  return rows[0] ?? null;
}

export async function getFarmerStatement(
  supabase: SupabaseClient,
  farmerId: string,
  fromIso?: string | null,
  toIso?: string | null,
): Promise<FarmerStatementRow[]> {
  const { data, error } = await supabase.rpc('get_farmer_account_statement', {
    p_farmer_id: farmerId,
    p_from: fromIso ?? null,
    p_to: toIso ?? null,
  });
  if (error) throw error;
  return (data ?? []) as FarmerStatementRow[];
}

export async function reverseLedgerEntry(
  supabase: SupabaseClient,
  entryId: string,
  staffId: string,
  reason: string,
) {
  const { data, error } = await supabase.rpc('reverse_ledger_entry_atomic', {
    p_entry_id: entryId,
    p_staff_id: staffId,
    p_reason: reason,
  });
  if (error) throw error;
  return data;
}

export async function reconcileAllBalances(supabase: SupabaseClient) {
  const { data, error } = await supabase.rpc('reconcile_farmer_balances');
  if (error) throw error;
  return data ?? [];
}

export async function hasRolePermission(
  supabase: SupabaseClient,
  role: StaffRole,
  permissionKey: string,
): Promise<boolean> {
  if (role === 'master_admin') return true;
  const { data, error } = await supabase
    .from('role_permissions')
    .select('is_allowed')
    .eq('role', role)
    .eq('permission_key', permissionKey)
    .maybeSingle();
  if (error) return false;
  return Boolean(data?.is_allowed);
}
