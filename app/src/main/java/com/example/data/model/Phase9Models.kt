package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class PassbookTransaction(
    val id: String = "",
    @Json(name = "txn_date") val txnDate: String = "",
    @Json(name = "reference_number") val referenceNumber: String = "",
    @Json(name = "txn_type") val txnType: String = "",
    @Json(name = "entry_type") val entryType: String = "",
    val description: String = "",
    @Json(name = "debit_amount") val debitAmount: Double = 0.0,
    @Json(name = "credit_amount") val creditAmount: Double = 0.0,
    @Json(name = "running_balance") val runningBalance: Double = 0.0,
    @Json(name = "bill_id") val billId: String? = null,
    @Json(name = "payment_id") val paymentId: String? = null,
    @Json(name = "is_reversed") val isReversed: Boolean = false,
    val status: String = "Posted",
)

@JsonClass(generateAdapter = true)
data class FarmerPassbookResponse(
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "full_name") val fullName: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val village: String = "",
    val district: String = "",
    @Json(name = "opening_balance") val openingBalance: Double = 0.0,
    @Json(name = "total_purchases") val totalPurchases: Double = 0.0,
    @Json(name = "total_payments") val totalPayments: Double = 0.0,
    @Json(name = "credit_adjustments") val creditAdjustments: Double = 0.0,
    @Json(name = "debit_adjustments") val debitAdjustments: Double = 0.0,
    @Json(name = "bill_corrections_net") val billCorrectionsNet: Double = 0.0,
    @Json(name = "payment_reversals") val paymentReversals: Double = 0.0,
    @Json(name = "net_adjustments") val netAdjustments: Double = 0.0,
    @Json(name = "outstanding_balance") val outstandingBalance: Double = 0.0,
    @Json(name = "computed_ledger_balance") val computedLedgerBalance: Double = 0.0,
    @Json(name = "balance_drift") val balanceDrift: Double = 0.0,
    @Json(name = "available_credit") val availableCredit: Double = 0.0,
    @Json(name = "credit_limit") val creditLimit: Double = 0.0,
    @Json(name = "closing_balance") val closingBalance: Double = 0.0,
    @Json(name = "last_transaction_date") val lastTransactionDate: String? = null,
    @Json(name = "period_from") val periodFrom: String? = null,
    @Json(name = "period_to") val periodTo: String? = null,
    @Json(name = "statement_mode") val statementMode: String = "all",
    @Json(name = "business_name") val businessName: String = "SRI KUMARAN AGRO SERVICE",
    @Json(name = "business_phone") val businessPhone: String = "",
    @Json(name = "business_address") val businessAddress: String = "",
    val transactions: List<PassbookTransaction> = emptyList(),
    @Json(name = "outstanding_bills") val outstandingBills: List<PassbookOutstandingBill> = emptyList(),
    @Json(name = "correction_requests") val correctionRequests: List<AccountCorrectionRequest> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class FarmerQrIdResponse(
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "full_name") val fullName: String = "",
    @Json(name = "masked_mobile") val maskedMobile: String = "",
    val village: String = "",
    val district: String = "",
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "qr_token") val qrToken: String = "",
    @Json(name = "qr_status") val qrStatus: String = "active",
    @Json(name = "issued_at") val issuedAt: String = "",
)

@JsonClass(generateAdapter = true)
data class StaffQrScanRequest(
    @Json(name = "qr_token_or_code") val qrTokenOrCode: String,
)

@JsonClass(generateAdapter = true)
data class StaffQrScanResult(
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "full_name") val fullName: String = "",
    @Json(name = "masked_mobile") val maskedMobile: String = "",
    val village: String = "",
    val district: String = "",
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "outstanding_balance") val outstandingBalance: Double? = null,
    @Json(name = "credit_limit") val creditLimit: Double? = null,
    @Json(name = "available_credit") val availableCredit: Double? = null,
    @Json(name = "credit_status") val creditStatus: String? = null,
    @Json(name = "can_create_bill") val canCreateBill: Boolean = false,
    @Json(name = "can_record_payment") val canRecordPayment: Boolean = false,
    @Json(name = "can_view_visits") val canViewVisits: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class BillVerifyTokenResponse(
    @Json(name = "verification_code") val verificationCode: String = "",
    @Json(name = "is_active") val isActive: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class PublicBillVerificationResponse(
    @Json(name = "verification_status") val verificationStatus: String = "VERIFICATION_UNAVAILABLE",
    @Json(name = "business_name") val businessName: String = "SRI KUMARAN AGRO SERVICE",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "bill_date") val billDate: String = "",
    @Json(name = "bill_total") val billTotal: Double? = null,
    @Json(name = "payment_status") val paymentStatus: String = "",
)

@JsonClass(generateAdapter = true)
data class AccountCertificate(
    val id: String = "",
    @Json(name = "certificate_ref") val certificateRef: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "period_from") val periodFrom: String? = null,
    @Json(name = "period_to") val periodTo: String = "",
    @Json(name = "as_of_date") val asOfDate: String = "",
    @Json(name = "opening_balance") val openingBalance: Double = 0.0,
    @Json(name = "total_purchases") val totalPurchases: Double = 0.0,
    @Json(name = "total_payments") val totalPayments: Double = 0.0,
    @Json(name = "closing_balance") val closingBalance: Double = 0.0,
    val status: String = "pending",
    @Json(name = "approval_notes") val approvalNotes: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class FarmerCertificatesResponse(
    val items: List<AccountCertificate> = emptyList(),
    @Json(name = "business_name") val businessName: String = "SRI KUMARAN AGRO SERVICE",
    @Json(name = "business_address") val businessAddress: String = "",
    @Json(name = "business_phone") val businessPhone: String = "",
    @Json(name = "signatory_name") val signatoryName: String = "Authorized Signatory",
    @Json(name = "signatory_title") val signatoryTitle: String = "Sri Kumaran Agro Service",
)

@JsonClass(generateAdapter = true)
data class RequestCertificateBody(
    @Json(name = "period_from") val periodFrom: String? = null,
    @Json(name = "as_of_date") val asOfDate: String,
)

@JsonClass(generateAdapter = true)
data class SupportConfigResponse(
    @Json(name = "business_name") val businessName: String = "SRI KUMARAN AGRO SERVICE",
    @Json(name = "whatsapp_support_number") val whatsappSupportNumber: String = "",
    @Json(name = "whatsapp_support_message") val whatsappSupportMessage: String = "Hello Sri Kumaran Agro Service, I need assistance with my farmer account. My Farmer ID is {FARMER_ID}.",
    @Json(name = "whatsapp_support_hours") val whatsappSupportHours: String = "Mon–Sat, 8:00 AM – 8:00 PM",
    @Json(name = "whatsapp_include_farmer_id") val whatsappIncludeFarmerId: Boolean = true,
    @Json(name = "certificate_signatory_name") val certificateSignatoryName: String = "Authorized Signatory",
    @Json(name = "certificate_signatory_title") val certificateSignatoryTitle: String = "Sri Kumaran Agro Service",
    @Json(name = "certificate_require_approval") val certificateRequireApproval: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class AdminQrTokenSummary(
    val id: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    val status: String = "active",
    @Json(name = "revoke_reason") val revokeReason: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class AdminBillVerificationSummary(
    val id: String = "",
    @Json(name = "bill_id") val billId: String = "",
    @Json(name = "verification_code") val verificationCode: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "bill_date") val billDate: String = "",
    @Json(name = "is_cancelled") val isCancelled: Boolean = false,
    @Json(name = "scan_count") val scanCount: Int = 0,
    @Json(name = "last_scanned_at") val lastScannedAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class QrAccessAuditLog(
    val id: String = "",
    @Json(name = "qr_type") val qrType: String = "",
    @Json(name = "actor_role") val actorRole: String = "",
    val result: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class AdminPhase9Overview(
    @Json(name = "qr_tokens") val qrTokens: List<AdminQrTokenSummary> = emptyList(),
    @Json(name = "bill_verifications") val billVerifications: List<AdminBillVerificationSummary> = emptyList(),
    val certificates: List<AccountCertificate> = emptyList(),
    @Json(name = "audit_logs") val auditLogs: List<QrAccessAuditLog> = emptyList(),
    @Json(name = "support_config") val supportConfig: SupportConfigResponse = SupportConfigResponse(),
)
