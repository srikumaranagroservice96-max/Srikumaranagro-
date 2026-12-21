package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

enum class StockStatus(val apiValue: String, val label: String) {
    IN_STOCK("in_stock", "In Stock"),
    LOW_STOCK("low_stock", "Low Stock"),
    CRITICAL("critical", "Critical"),
    OUT_OF_STOCK("out_of_stock", "Out of Stock");

    companion object {
        fun fromApi(value: String?): StockStatus =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: IN_STOCK
    }
}

enum class ExpiryStatus(val apiValue: String, val label: String) {
    VALID("valid", "Valid"),
    NO_EXPIRY("no_expiry", "No Expiry"),
    EXPIRING_90("expiring_90", "Expiring ≤90d"),
    EXPIRING_60("expiring_60", "Expiring ≤60d"),
    EXPIRING_30("expiring_30", "Expiring ≤30d"),
    EXPIRED("expired", "Expired"),
    RECALLED("recalled", "Recalled");

    companion object {
        fun fromApi(value: String?): ExpiryStatus =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: VALID
    }
}

enum class StockReportType(val apiValue: String, val label: String) {
    CURRENT_STOCK("current_stock", "Current Stock"),
    BATCH_WISE("batch_wise", "Batch-Wise"),
    LOW_STOCK("low_stock", "Low Stock"),
    EXPIRY("expiry", "Expiry"),
    PURCHASES("purchases", "Purchases"),
    MOVEMENTS("movements", "Movements"),
    PRODUCT_SALES("product_sales", "Product Sales"),
    VALUATION("valuation", "Valuation"),
}

@JsonClass(generateAdapter = true)
data class InventoryDashboard(
    @Json(name = "total_products") val totalProducts: Int = 0,
    @Json(name = "total_stock_quantity") val totalStockQuantity: Double = 0.0,
    @Json(name = "total_stock_purchase_value") val totalStockPurchaseValue: Double = 0.0,
    @Json(name = "todays_stock_purchases") val todaysStockPurchases: Double = 0.0,
    @Json(name = "low_stock_products") val lowStockProducts: Int = 0,
    @Json(name = "out_of_stock_products") val outOfStockProducts: Int = 0,
    @Json(name = "near_expiry_products") val nearExpiryProducts: Int = 0,
    @Json(name = "expired_products") val expiredProducts: Int = 0,
    @Json(name = "allow_negative_stock") val allowNegativeStock: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ProductBatch(
    val id: String = "",
    @Json(name = "product_id") val productId: String = "",
    @Json(name = "product_name") val productName: String = "",
    val brand: String = "",
    @Json(name = "batch_number") val batchNumber: String = "",
    @Json(name = "manufacturing_date") val manufacturingDate: String? = null,
    @Json(name = "expiry_date") val expiryDate: String? = null,
    @Json(name = "purchase_price") val purchasePrice: Double = 0.0,
    @Json(name = "available_quantity") val availableQuantity: Double = 0.0,
    @Json(name = "free_quantity") val freeQuantity: Double = 0.0,
    @Json(name = "supplier_id") val supplierId: String? = null,
    @Json(name = "supplier_name") val supplierName: String = "",
    @Json(name = "storage_location") val storageLocation: String = "Main Store",
    @Json(name = "is_recalled") val isRecalled: Boolean = false,
    @Json(name = "recall_reason") val recallReason: String = "",
    @Json(name = "days_to_expiry") val daysToExpiry: Int? = null,
    @Json(name = "expiry_status") val expiryStatus: String = "valid",
)

@JsonClass(generateAdapter = true)
data class StockMovement(
    val id: String = "",
    @Json(name = "product_id") val productId: String = "",
    @Json(name = "product_name") val productName: String = "",
    @Json(name = "batch_number") val batchNumber: String = "",
    @Json(name = "movement_type") val movementType: String = "",
    @Json(name = "reference_number") val referenceNumber: String = "",
    @Json(name = "quantity_delta") val quantityDelta: Double = 0.0,
    @Json(name = "balance_after") val balanceAfter: Double = 0.0,
    @Json(name = "from_location") val fromLocation: String? = null,
    @Json(name = "to_location") val toLocation: String? = null,
    val reason: String = "",
    @Json(name = "authorized_by_name") val authorizedByName: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class LowStockAlert(
    @Json(name = "product_id") val productId: String = "",
    @Json(name = "product_name") val productName: String = "",
    val brand: String = "",
    @Json(name = "pack_size") val packSize: String = "",
    @Json(name = "current_stock") val currentStock: Double = 0.0,
    @Json(name = "min_stock_alert_level") val minStockAlertLevel: Double = 0.0,
    @Json(name = "stock_status") val stockStatus: String = "low_stock",
    @Json(name = "avg_sales_quantity") val avgSalesQuantity: Double = 0.0,
    @Json(name = "suggested_reorder_qty") val suggestedReorderQty: Double = 0.0,
    @Json(name = "last_purchase_date") val lastPurchaseDate: String? = null,
    @Json(name = "preferred_supplier_name") val preferredSupplierName: String = "",
)

@JsonClass(generateAdapter = true)
data class Supplier(
    val id: String = "",
    @Json(name = "supplier_name") val supplierName: String = "",
    @Json(name = "company_name") val companyName: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val email: String = "",
    val address: String = "",
    val gstin: String = "",
    @Json(name = "contact_person") val contactPerson: String = "",
    @Json(name = "opening_balance") val openingBalance: Double = 0.0,
    @Json(name = "total_purchases") val totalPurchases: Double = 0.0,
    @Json(name = "total_payments") val totalPayments: Double = 0.0,
    @Json(name = "outstanding_payable") val outstandingPayable: Double = 0.0,
    @Json(name = "is_active") val isActive: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class CreateSupplierRequest(
    @Json(name = "supplier_name") val supplierName: String,
    @Json(name = "company_name") val companyName: String = "",
    @Json(name = "mobile_number") val mobileNumber: String,
    val email: String = "",
    val address: String = "",
    val gstin: String = "",
    @Json(name = "contact_person") val contactPerson: String = "",
    @Json(name = "opening_balance") val openingBalance: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class SupplierPayment(
    val id: String = "",
    @Json(name = "receipt_number") val receiptNumber: String = "",
    @Json(name = "supplier_id") val supplierId: String = "",
    @Json(name = "payment_date") val paymentDate: String = "",
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "payment_mode") val paymentMode: String = "bank_transfer",
    @Json(name = "reference_note") val referenceNote: String = "",
    @Json(name = "balance_after") val balanceAfter: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class SupplierLedgerEntry(
    val id: String = "",
    @Json(name = "txn_date") val txnDate: String = "",
    @Json(name = "entry_type") val entryType: String = "debit",
    @Json(name = "reference_number") val referenceNumber: String = "",
    val description: String = "",
    @Json(name = "debit_amount") val debitAmount: Double = 0.0,
    @Json(name = "credit_amount") val creditAmount: Double = 0.0,
    @Json(name = "running_balance") val runningBalance: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class SupplierLedgerResponse(
    val supplier: Supplier = Supplier(),
    val ledger: List<SupplierLedgerEntry> = emptyList(),
    val purchases: List<PurchaseEntry> = emptyList(),
    val payments: List<SupplierPayment> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class RecordSupplierPaymentRequest(
    @Json(name = "supplier_id") val supplierId: String,
    @Json(name = "purchase_entry_id") val purchaseEntryId: String? = null,
    @Json(name = "amount_paid") val amountPaid: Double,
    @Json(name = "payment_mode") val paymentMode: String = "bank_transfer",
    @Json(name = "reference_note") val referenceNote: String = "",
    @Json(name = "idempotency_key") val idempotencyKey: String = "",
)

@JsonClass(generateAdapter = true)
data class PurchaseEntryItem(
    @Json(name = "product_id") val productId: String = "",
    @Json(name = "product_name") val productName: String = "",
    @Json(name = "batch_number") val batchNumber: String = "",
    @Json(name = "pack_size") val packSize: String = "",
    val quantity: Double = 0.0,
    @Json(name = "free_quantity") val freeQuantity: Double = 0.0,
    @Json(name = "purchase_price") val purchasePrice: Double = 0.0,
    @Json(name = "discount_amount") val discountAmount: Double = 0.0,
    @Json(name = "gst_percent") val gstPercent: Double = 0.0,
    @Json(name = "line_total") val lineTotal: Double = 0.0,
    @Json(name = "manufacturing_date") val manufacturingDate: String? = null,
    @Json(name = "expiry_date") val expiryDate: String? = null,
    @Json(name = "storage_location") val storageLocation: String = "Main Store",
)

@JsonClass(generateAdapter = true)
data class PurchaseEntry(
    val id: String = "",
    @Json(name = "purchase_code") val purchaseCode: String = "",
    @Json(name = "supplier_id") val supplierId: String = "",
    @Json(name = "supplier_name") val supplierName: String = "",
    @Json(name = "supplier_invoice_number") val supplierInvoiceNumber: String = "",
    @Json(name = "purchase_date") val purchaseDate: String = "",
    val status: String = "draft",
    @Json(name = "payment_status") val paymentStatus: String = "credit",
    @Json(name = "total_amount") val totalAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    val notes: String = "",
    val items: List<PurchaseEntryItem> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class CreatePurchaseEntryRequest(
    @Json(name = "supplier_id") val supplierId: String,
    @Json(name = "supplier_invoice_number") val supplierInvoiceNumber: String,
    @Json(name = "purchase_date") val purchaseDate: String,
    @Json(name = "payment_status") val paymentStatus: String = "credit",
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    val notes: String = "",
    @Json(name = "confirm_now") val confirmNow: Boolean = false,
    @Json(name = "idempotency_key") val idempotencyKey: String = "",
    val items: List<PurchaseEntryItem>,
)

@JsonClass(generateAdapter = true)
data class AdjustStockRequest(
    @Json(name = "product_id") val productId: String,
    @Json(name = "batch_id") val batchId: String? = null,
    @Json(name = "quantity_delta") val quantityDelta: Double,
    val reason: String,
    @Json(name = "allow_negative") val allowNegative: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class TransferStockRequest(
    @Json(name = "product_id") val productId: String,
    @Json(name = "batch_id") val batchId: String? = null,
    val quantity: Double,
    @Json(name = "from_location") val fromLocation: String? = null,
    @Json(name = "to_location") val toLocation: String,
    val reason: String = "",
)

@JsonClass(generateAdapter = true)
data class StockReportRow(
    val title: String = "",
    val subtitle: String = "",
    val metric1: String = "",
    val metric2: String = "",
    val value: Double = 0.0,
    val status: String = "",
)

@JsonClass(generateAdapter = true)
data class StockReportResponse(
    @Json(name = "report_type") val reportType: String = "",
    val rows: List<StockReportRow> = emptyList(),
    @Json(name = "total_value") val totalValue: Double = 0.0,
)
