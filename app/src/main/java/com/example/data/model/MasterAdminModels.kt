package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

enum class DashboardRange(val apiValue: String, val label: String) {
    TODAY("today", "Today"),
    YESTERDAY("yesterday", "Yesterday"),
    LAST_7_DAYS("last_7_days", "7 Days"),
    LAST_30_DAYS("last_30_days", "30 Days"),
    CURRENT_MONTH("current_month", "This Month"),
    PREVIOUS_MONTH("previous_month", "Last Month"),
    CUSTOM("custom", "Custom"),
}

enum class ConsolidatedReportType(val apiValue: String, val label: String) {
    SALES("sales", "Sales"),
    COLLECTIONS("collections", "Collections"),
    CREDIT_OUTSTANDING("credit_outstanding", "Farmer Credit"),
    SUPPLIER_OUTSTANDING("supplier_outstanding", "Supplier Due"),
    INVENTORY_VALUATION("inventory_valuation", "Stock Value"),
    GROSS_PROFIT("gross_profit", "Gross Profit"),
    BRANCH_SALES("branch_sales", "Branch Sales"),
    PRODUCT_SALES("product_sales", "Product Sales"),
    FARMER_PURCHASES("farmer_purchases", "Farmer Buys"),
    FIELD_VISITS("field_visits", "Field Visits"),
}

@JsonClass(generateAdapter = true)
data class ChartPoint(
    val label: String = "",
    val value: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class MasterDashboardResponse(
    val range: String = "last_30_days",
    val from: String = "",
    val to: String = "",
    @Json(name = "branch_id") val branchId: String? = null,
    @Json(name = "today_sales") val todaySales: Double = 0.0,
    @Json(name = "monthly_sales") val monthlySales: Double = 0.0,
    @Json(name = "range_sales") val rangeSales: Double = 0.0,
    @Json(name = "total_farmers") val totalFarmers: Int = 0,
    @Json(name = "active_farmers") val activeFarmers: Int = 0,
    @Json(name = "total_outstanding") val totalOutstanding: Double = 0.0,
    @Json(name = "overdue_farmer_accounts") val overdueFarmerAccounts: Int = 0,
    @Json(name = "total_stock_value") val totalStockValue: Double = 0.0,
    @Json(name = "low_stock_products") val lowStockProducts: Int = 0,
    @Json(name = "today_collections") val todayCollections: Double = 0.0,
    @Json(name = "today_field_visits") val todayFieldVisits: Int = 0,
    @Json(name = "pending_visits") val pendingVisits: Int = 0,
    @Json(name = "pending_farmer_requests") val pendingFarmerRequests: Int = 0,
    @Json(name = "staff_activity_today") val staffActivityToday: Int = 0,
    @Json(name = "daily_sales_chart") val dailySalesChart: List<ChartPoint> = emptyList(),
    @Json(name = "monthly_revenue_chart") val monthlyRevenueChart: List<ChartPoint> = emptyList(),
    @Json(name = "collection_chart") val collectionChart: List<ChartPoint> = emptyList(),
    @Json(name = "outstanding_chart") val outstandingChart: List<ChartPoint> = emptyList(),
    @Json(name = "product_sales_chart") val productSalesChart: List<ChartPoint> = emptyList(),
    @Json(name = "farmer_growth_chart") val farmerGrowthChart: List<ChartPoint> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class StaffPerformanceRow(
    @Json(name = "staff_id") val staffId: String = "",
    @Json(name = "full_name") val fullName: String = "",
    val role: String = "",
    @Json(name = "branch_id") val branchId: String? = null,
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "last_login_at") val lastLoginAt: String? = null,
    @Json(name = "bills_created") val billsCreated: Int = 0,
    @Json(name = "cancelled_bills") val cancelledBills: Int = 0,
    @Json(name = "total_sales") val totalSales: Double = 0.0,
    @Json(name = "avg_bill_value") val avgBillValue: Double = 0.0,
    @Json(name = "total_collections") val totalCollections: Double = 0.0,
    @Json(name = "farmers_served") val farmersServed: Int = 0,
    @Json(name = "purchase_entries") val purchaseEntries: Int = 0,
    @Json(name = "stock_adjustments") val stockAdjustments: Int = 0,
    @Json(name = "low_stock_products") val lowStockProducts: Int = 0,
    @Json(name = "assigned_visits") val assignedVisits: Int = 0,
    @Json(name = "completed_visits") val completedVisits: Int = 0,
    @Json(name = "pending_visits") val pendingVisits: Int = 0,
)

@JsonClass(generateAdapter = true)
data class StaffPerformanceResponse(
    val from: String = "",
    val to: String = "",
    val items: List<StaffPerformanceRow> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class MasterCreateStaffRequest(
    @Json(name = "full_name") val fullName: String,
    val email: String,
    @Json(name = "mobile_number") val mobileNumber: String,
    val role: String,
    val password: String,
    @Json(name = "branch_id") val branchId: String? = null,
    @Json(name = "monthly_collection_target") val monthlyCollectionTarget: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class UpdateStaffRequest(
    val role: String? = null,
    @Json(name = "branch_id") val branchId: String? = null,
    @Json(name = "is_active") val isActive: Boolean? = null,
    @Json(name = "new_password") val newPassword: String? = null,
    val reason: String = "",
)

@JsonClass(generateAdapter = true)
data class ShopBranch(
    val id: String = "",
    @Json(name = "branch_code") val branchCode: String = "",
    @Json(name = "branch_name") val branchName: String = "",
    val address: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val district: String = "",
    val gstin: String? = null,
    @Json(name = "state_code") val stateCode: String = "",
    @Json(name = "manager_id") val managerId: String? = null,
    @Json(name = "manager_name") val managerName: String = "",
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "staff_count") val staffCount: Int = 0,
    @Json(name = "total_sales") val totalSales: Double = 0.0,
    @Json(name = "total_collections") val totalCollections: Double = 0.0,
    @Json(name = "total_outstanding") val totalOutstanding: Double = 0.0,
    @Json(name = "stock_value") val stockValue: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class CreateBranchRequest(
    @Json(name = "branch_code") val branchCode: String,
    @Json(name = "branch_name") val branchName: String,
    val address: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val district: String = "",
    val gstin: String? = null,
    @Json(name = "state_code") val stateCode: String = "",
    @Json(name = "manager_id") val managerId: String? = null,
)

@JsonClass(generateAdapter = true)
data class ConsolidatedReportResponse(
    @Json(name = "report_type") val reportType: String = "sales",
    val title: String = "",
    val from: String = "",
    val to: String = "",
    val columns: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    @Json(name = "total_amount") val totalAmount: Double = 0.0,
    @Json(name = "generated_at") val generatedAt: String = "",
)

@JsonClass(generateAdapter = true)
data class AuditLogEntry(
    val id: String = "",
    @Json(name = "actor_role") val actorRole: String = "",
    @Json(name = "actor_id") val actorId: String? = null,
    val action: String = "",
    @Json(name = "entity_type") val entityType: String = "",
    @Json(name = "entity_id") val entityId: String? = null,
    val reason: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class AuditLogPageResponse(
    val items: List<AuditLogEntry> = emptyList(),
    val page: Int = 1,
    val limit: Int = 40,
    val total: Int = 0,
)

@JsonClass(generateAdapter = true)
data class BackupHistoryEntry(
    val id: String = "",
    @Json(name = "export_type") val exportType: String = "",
    val format: String = "json",
    @Json(name = "record_count") val recordCount: Int = 0,
    @Json(name = "byte_size") val byteSize: Int = 0,
    @Json(name = "sha256_checksum") val sha256Checksum: String = "",
    val notes: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class BackupHistoryResponse(
    val items: List<BackupHistoryEntry> = emptyList(),
    @Json(name = "automated_backups_configured") val automatedBackupsConfigured: Boolean = false,
    @Json(name = "restore_procedure") val restoreProcedure: String = "",
)

@JsonClass(generateAdapter = true)
data class BackupExportRequest(
    @Json(name = "export_type") val exportType: String,
    val format: String = "json",
    val notes: String = "",
)

@JsonClass(generateAdapter = true)
data class BackupExportResponse(
    @Json(name = "export_type") val exportType: String = "",
    val format: String = "json",
    val filename: String = "",
    @Json(name = "record_count") val recordCount: Int = 0,
    @Json(name = "byte_size") val byteSize: Int = 0,
    @Json(name = "sha256_checksum") val sha256Checksum: String = "",
    val content: String = "",
)

@JsonClass(generateAdapter = true)
data class MasterAdminSettings(
    @Json(name = "business_name") val businessName: String = "SRI KUMARAN AGRO SERVICE",
    val address: String = "",
    val phone: String = "",
    val email: String = "",
    val gstin: String? = null,
    @Json(name = "state_code") val stateCode: String = "",
    @Json(name = "gst_enabled") val gstEnabled: Boolean = false,
    @Json(name = "invoice_terms") val invoiceTerms: String = "",
    @Json(name = "logo_url") val logoUrl: String? = null,
    @Json(name = "default_language") val defaultLanguage: String = "en",
    @Json(name = "invoice_prefix") val invoicePrefix: String = "SKAS-INV-",
    @Json(name = "receipt_prefix") val receiptPrefix: String = "SKAS-RCP-",
    @Json(name = "farmer_id_prefix") val farmerIdPrefix: String = "SKAS-F",
    @Json(name = "credit_default_limit") val creditDefaultLimit: Double = 0.0,
    @Json(name = "credit_default_due_days") val creditDefaultDueDays: Int = 30,
    @Json(name = "notifications_enabled") val notificationsEnabled: Boolean = true,
    @Json(name = "stock_alert_default") val stockAlertDefault: Int = 10,
    @Json(name = "multi_branch_enabled") val multiBranchEnabled: Boolean = false,
    @Json(name = "backup_retention_days") val backupRetentionDays: Int = 30,
    @Json(name = "whatsapp_configured") val whatsappConfigured: Boolean = false,
    @Json(name = "sms_otp_configured") val smsOtpConfigured: Boolean = false,
    @Json(name = "automated_backups_configured") val automatedBackupsConfigured: Boolean = false,
    val reason: String = "",
)

@JsonClass(generateAdapter = true)
data class UpdateFarmerProfileRequest(
    @Json(name = "full_name") val fullName: String,
    val village: String = "",
    val district: String = "",
    val address: String = "",
    val gstin: String? = null,
    @Json(name = "state_code") val stateCode: String = "",
    val reason: String = "",
)
