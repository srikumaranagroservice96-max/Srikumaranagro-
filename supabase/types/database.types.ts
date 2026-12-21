/**
 * SRI KUMARAN AGRO SERVICE — Strict TypeScript Database Types
 * Matches supabase/schema.sql + supabase/migrations/20261221_core_production_hardening.sql
 * Strictly Supabase PostgreSQL ONLY. Zero Firebase/Firestore.
 */

export type StaffRole =
  | 'master_admin'
  | 'branch_manager'
  | 'billing_staff'
  | 'field_officer'
  | 'stock_manager'
  | 'collection_staff';

export type BillStatus = 'paid' | 'partially_paid' | 'credit_outstanding';
export type LedgerEntryType = 'debit' | 'credit' | 'adjustment' | 'reversal';
export type PaymentStatus = 'pending_confirmation' | 'confirmed' | 'rejected';
export type CreditStatus = 'approved' | 'limit_reached' | 'over_limit' | 'on_hold' | 'disabled';

export type VisitStatus =
  | 'requested'
  | 'approved'
  | 'assigned'
  | 'visit_scheduled'
  | 'completed'
  | 'cancelled';

export type VisitRequestType =
  | 'crop_disease'
  | 'pest_problem'
  | 'plant_growth_problem'
  | 'product_application_guidance'
  | 'fertilizer_guidance'
  | 'field_inspection'
  | 'general_agriculture_advice';

export interface StaffUserRow {
  id: string;
  full_name: string;
  email: string;
  mobile_number: string | null;
  role: StaffRole;
  is_active: boolean;
  monthly_collection_target: number;
  branch_id: string | null;
  permissions: Record<string, unknown>;
  token_version: number;
  last_login_at: string | null;
  suspended_reason: string;
  password_reset_at: string | null;
  must_change_password: boolean;
  failed_login_attempts: number;
  locked_until: string | null;
  password_changed_at: string | null;
  mfa_enabled: boolean;
  created_at: string;
  updated_at: string;
}

export interface RolePermissionRow {
  role: StaffRole;
  permission_key: string;
  description: string;
  is_allowed: boolean;
  created_at: string;
  updated_at: string;
}

export interface FarmerRow {
  id: string;
  farmer_code: string;
  full_name: string;
  mobile_number: string;
  village: string;
  district: string;
  credit_limit: number;
  opening_balance: number;
  total_purchase: number;
  total_paid: number;
  outstanding_balance: number;
  credit_start_date: string | null;
  credit_due_period_days: number;
  credit_status: CreditStatus;
  credit_admin_notes: string;
  whatsapp_consent: boolean;
  is_approved: boolean;
  is_active: boolean;
  created_by: string | null;
  created_at: string;
  updated_at: string;
}

export interface BillRow {
  id: string;
  bill_number: string;
  farmer_id: string;
  bill_date: string;
  due_date: string | null;
  subtotal: number;
  total_discount: number;
  total_gst: number;
  total_amount: number;
  amount_paid: number;
  balance_due: number;
  status: BillStatus;
  notes: string | null;
  created_by: string | null;
  created_at: string;
}

export interface BillItemRow {
  id: string;
  bill_id: string;
  product_id: string | null;
  product_name: string;
  brand: string;
  pack_size: string;
  quantity: number;
  unit_price: number;
  discount_amount: number;
  gst_percent: number;
  gst_amount: number;
  line_total: number;
}

export interface PaymentRow {
  id: string;
  receipt_number: string;
  farmer_id: string;
  payment_date: string;
  amount_paid: number;
  payment_mode: string;
  reference_note: string | null;
  balance_after: number;
  status: PaymentStatus;
  idempotency_key: string | null;
  confirmed_by: string | null;
  created_at: string;
}

export interface PaymentAllocationRow {
  id: string;
  payment_id: string;
  bill_id: string;
  allocated_amount: number;
  created_at: string;
}

export interface AccountLedgerRow {
  id: string;
  farmer_id: string;
  txn_date: string;
  entry_type: LedgerEntryType;
  reference_number: string;
  bill_id: string | null;
  payment_id: string | null;
  reverses_entry_id: string | null;
  description: string;
  debit_amount: number;
  credit_amount: number;
  running_balance: number;
  created_by: string | null;
  created_at: string;
}

export interface FieldVisitRequestRow {
  id: string;
  request_code: string;
  farmer_id: string;
  farmer_name: string;
  mobile_number: string;
  village: string;
  district: string;
  crop_name: string;
  field_location: string;
  request_type: VisitRequestType;
  problem_description: string;
  preferred_visit_date: string;
  scheduled_visit_date: string | null;
  photo_urls: string[];
  voice_note_url: string | null;
  status: VisitStatus;
  assigned_officer_id: string | null;
  created_at: string;
  updated_at: string;
}

export interface FarmerBalanceSummary {
  farmer_id: string;
  opening_balance: number;
  total_debits: number;
  total_credits: number;
  ledger_balance: number;
  cached_balance: number;
  balance_drift: number;
}

export interface FarmerStatementRow {
  entry_id: string;
  txn_date: string;
  entry_type: LedgerEntryType;
  reference_number: string;
  bill_id: string | null;
  payment_id: string | null;
  description: string;
  debit_amount: number;
  credit_amount: number;
  running_balance: number;
  period_opening_balance: number;
  period_closing_balance: number;
}

export interface Database {
  public: {
    Tables: {
      staff_users: { Row: StaffUserRow };
      role_permissions: { Row: RolePermissionRow };
      farmers: { Row: FarmerRow };
      bills: { Row: BillRow };
      bill_items: { Row: BillItemRow };
      payments: { Row: PaymentRow };
      payment_allocations: { Row: PaymentAllocationRow };
      account_ledger: { Row: AccountLedgerRow };
      field_visit_requests: { Row: FieldVisitRequestRow };
    };
    Functions: {
      calculate_farmer_balance: {
        Args: { p_farmer_id: string };
        Returns: FarmerBalanceSummary[];
      };
      get_farmer_account_statement: {
        Args: { p_farmer_id: string; p_from?: string | null; p_to?: string | null };
        Returns: FarmerStatementRow[];
      };
      reverse_ledger_entry_atomic: {
        Args: { p_entry_id: string; p_staff_id: string; p_reason: string };
        Returns: { reversal_entry_id: string; reference_number: string; balance_after: number };
      };
      reconcile_farmer_balances: {
        Args: Record<string, never>;
        Returns: Array<{
          farmer_id: string;
          farmer_code: string;
          full_name: string;
          cached_balance: number;
          ledger_balance: number;
          drift: number;
        }>;
      };
    };
  };
}
