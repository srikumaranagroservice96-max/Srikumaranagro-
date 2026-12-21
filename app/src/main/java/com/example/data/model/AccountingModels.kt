package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class BusinessSettings(
    @Json(name = "business_name") val businessName: String = "SRI KUMARAN AGRO SERVICE",
    val address: String = "",
    val phone: String = "",
    val email: String = "",
    val gstin: String? = null,
    @Json(name = "state_code") val stateCode: String = "",
    @Json(name = "gst_enabled") val gstEnabled: Boolean = false,
    @Json(name = "invoice_terms") val invoiceTerms: String = "Goods once sold will be adjusted only via authorized credit note.",
    @Json(name = "custom_payment_modes") val customPaymentModes: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class BarcodeLookupResponse(
    val product: Product = Product(),
    @Json(name = "sellable_batches") val sellableBatches: List<ProductBatch> = emptyList(),
    val warnings: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class PosBillLineRequest(
    @Json(name = "product_id") val productId: String? = null,
    @Json(name = "batch_id") val batchId: String? = null,
    @Json(name = "product_name") val productName: String,
    val brand: String = "",
    @Json(name = "pack_size") val packSize: String = "",
    @Json(name = "hsn_code") val hsnCode: String? = null,
    val quantity: Double,
    @Json(name = "unit_price") val unitPrice: Double,
    @Json(name = "discount_amount") val discountAmount: Double = 0.0,
    @Json(name = "gst_percent") val gstPercent: Double = 0.0,
    @Json(name = "is_tax_inclusive") val isTaxInclusive: Boolean = false,
    @Json(name = "is_exempt") val isExempt: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class PosBillRequest(
    @Json(name = "farmer_id") val farmerId: String,
    val items: List<PosBillLineRequest>,
    @Json(name = "amount_paid") val amountPaid: Double,
    @Json(name = "payment_mode") val paymentMode: String,
    val notes: String = "",
    @Json(name = "is_inter_state") val isInterState: Boolean = false,
    @Json(name = "idempotency_key") val idempotencyKey: String,
    @Json(name = "credit_override_id") val creditOverrideId: String? = null,
)

@JsonClass(generateAdapter = true)
data class PosBillReceipt(
    @Json(name = "bill_id") val billId: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "total_amount") val totalAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "balance_due") val balanceDue: Double = 0.0,
    @Json(name = "taxable_value") val taxableValue: Double = 0.0,
    @Json(name = "cgst_amount") val cgstAmount: Double = 0.0,
    @Json(name = "sgst_amount") val sgstAmount: Double = 0.0,
    @Json(name = "igst_amount") val igstAmount: Double = 0.0,
    @Json(name = "total_gst") val totalGst: Double = 0.0,
    val status: String = "credit_outstanding",
    val duplicate: Boolean = false,
    val bill: Bill? = null,
)

@JsonClass(generateAdapter = true)
data class CashBookEntry(
    val id: String = "",
    @Json(name = "txn_number") val txnNumber: String = "",
    @Json(name = "entry_date") val entryDate: String = "",
    val direction: String = "in",
    val category: String = "other_receipt",
    val amount: Double = 0.0,
    val description: String = "",
    @Json(name = "payment_mode") val paymentMode: String = "cash",
    @Json(name = "created_by_name") val createdByName: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class CreateCashBookEntryRequest(
    @Json(name = "entry_date") val entryDate: String,
    val direction: String,
    val category: String,
    val amount: Double,
    val description: String,
    @Json(name = "idempotency_key") val idempotencyKey: String,
)

@JsonClass(generateAdapter = true)
data class DailyShopClosing(
    val id: String = "",
    @Json(name = "closing_date") val closingDate: String = "",
    @Json(name = "opening_cash") val openingCash: Double = 0.0,
    @Json(name = "expected_closing_cash") val expectedClosingCash: Double = 0.0,
    @Json(name = "actual_physical_cash") val actualPhysicalCash: Double = 0.0,
    @Json(name = "cash_difference") val cashDifference: Double = 0.0,
    @Json(name = "difference_reason") val differenceReason: String = "",
    @Json(name = "cash_sales") val cashSales: Double = 0.0,
    @Json(name = "upi_collections") val upiCollections: Double = 0.0,
    @Json(name = "bank_collections") val bankCollections: Double = 0.0,
    @Json(name = "credit_sales") val creditSales: Double = 0.0,
    @Json(name = "total_sales") val totalSales: Double = 0.0,
    @Json(name = "total_collections") val totalCollections: Double = 0.0,
    @Json(name = "supplier_payments") val supplierPayments: Double = 0.0,
    @Json(name = "total_expenses") val totalExpenses: Double = 0.0,
    @Json(name = "is_closed") val isClosed: Boolean = false,
    @Json(name = "closed_by_name") val closedByName: String = "",
    @Json(name = "closed_at") val closedAt: String? = null,
    @Json(name = "reopen_reason") val reopenReason: String = "",
)

@JsonClass(generateAdapter = true)
data class DailyAccountingSummary(
    val date: String = "",
    @Json(name = "opening_cash") val openingCash: Double = 0.0,
    @Json(name = "cash_in") val cashIn: Double = 0.0,
    @Json(name = "cash_out") val cashOut: Double = 0.0,
    @Json(name = "expected_closing_cash") val expectedClosingCash: Double = 0.0,
    @Json(name = "supplier_payments") val supplierPayments: Double = 0.0,
    @Json(name = "total_expenses") val totalExpenses: Double = 0.0,
    @Json(name = "cash_sales") val cashSales: Double = 0.0,
    @Json(name = "upi_collections") val upiCollections: Double = 0.0,
    @Json(name = "bank_collections") val bankCollections: Double = 0.0,
    @Json(name = "credit_sales") val creditSales: Double = 0.0,
    @Json(name = "total_sales") val totalSales: Double = 0.0,
    @Json(name = "total_collections") val totalCollections: Double = 0.0,
    val entries: List<CashBookEntry> = emptyList(),
    val closing: DailyShopClosing? = null,
)

@JsonClass(generateAdapter = true)
data class CloseDayRequest(
    @Json(name = "closing_date") val closingDate: String,
    @Json(name = "actual_physical_cash") val actualPhysicalCash: Double,
    @Json(name = "difference_reason") val differenceReason: String,
)

enum class AccountingReportType(val apiValue: String, val label: String) {
    DAILY_SALES("daily_sales", "Daily Sales"),
    GST_SALES("gst_sales", "GST Sales"),
    CREDIT_SALES("credit_sales", "Credit Sales"),
    CASH_COLLECTION("cash_collection", "Cash Collection"),
    UPI_COLLECTION("upi_collection", "UPI Collection"),
    PAYMENT_MODES("payment_modes", "Payment Modes"),
    CASH_BOOK("cash_book", "Cash Book"),
    SHOP_CLOSING("shop_closing", "Shop Closing"),
    PRODUCT_SALES("product_sales", "Product Sales"),
    STAFF_BILLING("staff_billing", "Staff Billing"),
}

@JsonClass(generateAdapter = true)
data class AccountingReportRow(
    val title: String = "",
    val subtitle: String = "",
    val metric1: String = "",
    val metric2: String = "",
    val value: Double = 0.0,
    val status: String = "",
)

@JsonClass(generateAdapter = true)
data class AccountingReportResponse(
    @Json(name = "report_type") val reportType: String = "",
    val rows: List<AccountingReportRow> = emptyList(),
    @Json(name = "total_value") val totalValue: Double = 0.0,
)

// Client-side POS cart line (supports fast barcode increment & live GST preview)
data class PosCartItem(
    val product: Product,
    val selectedBatchId: String? = null,
    val selectedBatchNumber: String? = null,
    val quantity: Double = 1.0,
    val discountAmount: Double = 0.0,
    val warnings: List<String> = emptyList(),
)
