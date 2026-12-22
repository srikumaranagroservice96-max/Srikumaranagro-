package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class PassbookOutstandingBill(
    val id: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "bill_date") val billDate: String = "",
    @Json(name = "due_date") val dueDate: String? = null,
    @Json(name = "total_amount") val totalAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "balance_due") val balanceDue: Double = 0.0,
    val status: String = "credit_outstanding",
)

@JsonClass(generateAdapter = true)
data class PassbookBillItemRow(
    val id: String = "",
    @Json(name = "product_name") val productName: String = "",
    val brand: String = "",
    @Json(name = "pack_size") val packSize: String = "",
    val quantity: Double = 0.0,
    @Json(name = "unit_price") val unitPrice: Double = 0.0,
    @Json(name = "discount_amount") val discountAmount: Double = 0.0,
    @Json(name = "gst_percent") val gstPercent: Double = 0.0,
    @Json(name = "line_total") val lineTotal: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class PassbookBillPaymentRow(
    @Json(name = "payment_id") val paymentId: String = "",
    @Json(name = "receipt_number") val receiptNumber: String = "",
    @Json(name = "payment_date") val paymentDate: String = "",
    @Json(name = "payment_mode") val paymentMode: String = "cash",
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "allocated_amount") val allocatedAmount: Double = 0.0,
    val status: String = "confirmed",
    @Json(name = "reference_note") val referenceNote: String = "",
)

@JsonClass(generateAdapter = true)
data class PassbookBillDetailResponse(
    val id: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "bill_date") val billDate: String = "",
    @Json(name = "due_date") val dueDate: String? = null,
    val subtotal: Double = 0.0,
    @Json(name = "total_discount") val totalDiscount: Double = 0.0,
    @Json(name = "total_gst") val totalGst: Double = 0.0,
    @Json(name = "total_amount") val totalAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "remaining_balance") val remainingBalance: Double = 0.0,
    @Json(name = "payment_mode") val paymentMode: String = "credit",
    val status: String = "credit_outstanding",
    val notes: String = "",
    val items: List<PassbookBillItemRow> = emptyList(),
    @Json(name = "payment_history") val paymentHistory: List<PassbookBillPaymentRow> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class AccountCorrectionRequest(
    val id: String = "",
    @Json(name = "request_code") val requestCode: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "farmer_mobile") val farmerMobile: String = "",
    @Json(name = "bill_id") val billId: String? = null,
    @Json(name = "payment_id") val paymentId: String? = null,
    @Json(name = "ledger_entry_id") val ledgerEntryId: String? = null,
    @Json(name = "reference_number") val referenceNumber: String? = null,
    @Json(name = "request_type") val requestType: String = "balance_check",
    val description: String = "",
    val status: String = "open",
    @Json(name = "admin_notes") val adminNotes: String? = null,
    @Json(name = "created_at") val createdAt: String = "",
    @Json(name = "reviewed_at") val reviewedAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreateCorrectionRequestBody(
    @Json(name = "request_type") val requestType: String,
    val description: String,
    @Json(name = "reference_number") val referenceNumber: String? = null,
    @Json(name = "bill_id") val billId: String? = null,
    @Json(name = "payment_id") val paymentId: String? = null,
    @Json(name = "ledger_entry_id") val ledgerEntryId: String? = null,
)

@JsonClass(generateAdapter = true)
data class CorrectionRequestSingleResponse(
    val request: AccountCorrectionRequest = AccountCorrectionRequest(),
)

@JsonClass(generateAdapter = true)
data class CorrectionRequestsListResponse(
    val items: List<AccountCorrectionRequest> = emptyList(),
    @Json(name = "migration_pending") val migrationPending: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ResolveCorrectionRequestBody(
    val status: String,
    @Json(name = "admin_notes") val adminNotes: String = "",
)

@JsonClass(generateAdapter = true)
data class AdminPassbookAdjustmentRequest(
    val direction: String, // "credit" or "debit"
    val amount: Double,
    val reason: String,
    @Json(name = "entry_label") val entryLabel: String = "",
    @Json(name = "bill_id") val billId: String? = null,
    @Json(name = "idempotency_key") val idempotencyKey: String? = null,
)

@JsonClass(generateAdapter = true)
data class AdminPassbookAdjustmentResult(
    @Json(name = "entry_id") val entryId: String = "",
    @Json(name = "reference_number") val referenceNumber: String = "",
    val direction: String = "credit",
    val amount: Double = 0.0,
    @Json(name = "balance_after") val balanceAfter: Double = 0.0,
    val duplicate: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class AdminPassbookAdjustmentResponse(
    val success: Boolean = false,
    val adjustment: AdminPassbookAdjustmentResult = AdminPassbookAdjustmentResult(),
)

@JsonClass(generateAdapter = true)
data class ReverseLedgerEntryRequest(
    @Json(name = "entry_id") val entryId: String,
    val reason: String,
)
