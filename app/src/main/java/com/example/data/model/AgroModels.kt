package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

enum class AppLanguage(val code: String, val label: String) {
    ENGLISH("en", "EN"),
    TAMIL("ta", "தமிழ்"),
}

enum class UserRole(val apiValue: String) {
    FARMER("farmer"),
    MASTER_ADMIN("master_admin"),
    BRANCH_MANAGER("branch_manager"),
    BILLING_STAFF("billing_staff"),
    FIELD_OFFICER("field_officer"),
    COLLECTION_STAFF("collection_staff"),
    STOCK_MANAGER("stock_manager");

    companion object {
        fun fromApi(value: String?): UserRole =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: FARMER
    }
}

enum class CreditStatus(val apiValue: String, val label: String) {
    APPROVED("approved", "Approved"),
    LIMIT_REACHED("limit_reached", "Credit Limit Reached"),
    OVER_LIMIT("over_limit", "Over Limit"),
    ON_HOLD("on_hold", "On Hold"),
    DISABLED("disabled", "Credit Disabled");

    companion object {
        fun fromApi(value: String?): CreditStatus =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: APPROVED
    }
}

enum class OverdueCategory(val apiValue: String, val label: String) {
    NOT_DUE("not_due", "Not Due"),
    DAYS_1_15("days_1_15", "1–15 Days"),
    DAYS_16_30("days_16_30", "16–30 Days"),
    DAYS_31_60("days_31_60", "31–60 Days"),
    DAYS_61_90("days_61_90", "61–90 Days"),
    ABOVE_90("above_90", "Above 90 Days");

    companion object {
        fun fromApi(value: String?): OverdueCategory =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: NOT_DUE
    }
}

enum class BillStatus(val apiValue: String) {
    PAID("paid"),
    PARTIALLY_PAID("partially_paid"),
    CREDIT_OUTSTANDING("credit_outstanding");

    companion object {
        fun fromApi(value: String?): BillStatus =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: CREDIT_OUTSTANDING
    }
}

enum class PaymentMode(val apiValue: String, val displayEn: String, val displayTa: String) {
    CASH("cash", "Cash", "ரொக்கம்"),
    UPI("upi", "UPI", "யுபிஐ (UPI)"),
    BANK_TRANSFER("bank_transfer", "Bank Transfer", "வங்கி பரிமாற்றம்"),
    CHEQUE("cheque", "Cheque", "காசோலை"),
    OTHER("other", "Other", "பிற முறை");

    companion object {
        fun fromApi(value: String?): PaymentMode =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: CASH
    }
}

enum class VisitRequestType(val apiValue: String, val displayEn: String, val displayTa: String) {
    CROP_DISEASE("crop_disease", "Crop Disease", "பயிர் நோய்"),
    PEST_PROBLEM("pest_problem", "Pest Problem", "பூச்சி தாக்குதல்"),
    PLANT_GROWTH("plant_growth_problem", "Plant Growth Problem", "பயிர் வளர்ச்சி பிரச்சனை"),
    PRODUCT_GUIDANCE("product_application_guidance", "Product Application Guidance", "மருந்து பயன்பாட்டு வழிகாட்டி"),
    FERTILIZER_GUIDANCE("fertilizer_guidance", "Fertilizer Guidance", "உர வழிகாட்டுதல்"),
    FIELD_INSPECTION("field_inspection", "Field Inspection", "வயல் ஆய்வு"),
    GENERAL_ADVICE("general_agriculture_advice", "General Agriculture Advice", "பொது விவசாய ஆலோசனை");

    companion object {
        fun fromApi(value: String?): VisitRequestType =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: GENERAL_ADVICE
    }
}

enum class VisitStatus(val apiValue: String, val displayEn: String, val displayTa: String) {
    REQUESTED("requested", "Requested", "கோரப்பட்டது"),
    APPROVED("approved", "Approved", "அங்கீகரிக்கப்பட்டது"),
    ASSIGNED("assigned", "Assigned", "ஒதுக்கப்பட்டது"),
    VISIT_SCHEDULED("visit_scheduled", "Visit Scheduled", "பார்வை திட்டமிடப்பட்டது"),
    COMPLETED("completed", "Field Visit Completed", "பார்வை முடிந்தது"),
    CANCELLED("cancelled", "Cancelled", "ரத்து செய்யப்பட்டது");

    companion object {
        fun fromApi(value: String?): VisitStatus =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: REQUESTED
    }
}

@JsonClass(generateAdapter = true)
data class Farmer(
    val id: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "full_name") val fullName: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val village: String = "",
    val district: String = "",
    @Json(name = "block_taluk") val blockTaluk: String = "",
    val state: String = "Tamil Nadu",
    @Json(name = "credit_limit") val creditLimit: Double = 0.0,
    @Json(name = "opening_balance") val openingBalance: Double = 0.0,
    @Json(name = "total_purchase") val totalPurchase: Double = 0.0,
    @Json(name = "total_paid") val totalPaid: Double = 0.0,
    @Json(name = "outstanding_balance") val outstandingBalance: Double = 0.0,
    @Json(name = "approval_status") val approvalStatus: String = "approved",
    @Json(name = "is_approved") val isApproved: Boolean = true,
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "profile_completed") val profileCompleted: Boolean = true,
    @Json(name = "phone_e164") val phoneE164: String? = null,
    @Json(name = "phone_verified_at") val phoneVerifiedAt: String? = null,
    @Json(name = "whatsapp_consent") val whatsappConsent: Boolean = true,
    @Json(name = "payment_due_date") val paymentDueDate: String? = null,
    @Json(name = "credit_start_date") val creditStartDate: String? = null,
    @Json(name = "credit_due_period_days") val creditDuePeriodDays: Int = 30,
    @Json(name = "credit_status") val creditStatus: String = "approved",
    @Json(name = "credit_admin_notes") val creditAdminNotes: String = "",
    @Json(name = "assigned_collector_id") val assignedCollectorId: String? = null,
    val address: String = "",
    val gstin: String? = null,
    @Json(name = "state_code") val stateCode: String = "",
) {
    val creditAvailable: Double get() = (creditLimit - outstandingBalance).coerceAtLeast(0.0)
    val isPendingReview: Boolean
        get() = !isApproved || approvalStatus.lowercase() in setOf("new", "pending", "pending_review")
    val needsProfileCompletion: Boolean
        get() = !profileCompleted || (approvalStatus.equals("new", ignoreCase = true) && fullName.trim().length < 2)
}

@JsonClass(generateAdapter = true)
data class StaffUser(
    val id: String = "",
    @Json(name = "full_name") val fullName: String = "",
    val email: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val role: String = "field_officer",
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "monthly_collection_target") val monthlyCollectionTarget: Double = 0.0,
    @Json(name = "branch_id") val branchId: String? = null,
    @Json(name = "last_login_at") val lastLoginAt: String? = null,
    @Json(name = "suspended_reason") val suspendedReason: String = "",
    @Json(name = "password_reset_at") val passwordResetAt: String? = null,
    @Json(name = "must_change_password") val mustChangePassword: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class Product(
    val id: String = "",
    val name: String = "",
    val brand: String = "",
    val category: String = "General",
    @Json(name = "pack_size") val packSize: String = "",
    val sku: String? = null,
    val barcode: String? = null,
    @Json(name = "selling_price") val sellingPrice: Double = 0.0,
    @Json(name = "purchase_cost") val purchaseCost: Double? = null,
    @Json(name = "gst_percent") val gstPercent: Double = 0.0,
    @Json(name = "opening_stock") val openingStock: Double = 0.0,
    @Json(name = "current_stock") val currentStock: Double = 0.0,
    @Json(name = "min_stock_alert_level") val minStockAlertLevel: Double = 0.0,
    @Json(name = "preferred_supplier_id") val preferredSupplierId: String? = null,
    @Json(name = "preferred_supplier_name") val preferredSupplierName: String = "",
    @Json(name = "storage_location") val storageLocation: String = "Main Store",
    @Json(name = "stock_status") val stockStatus: String = "in_stock",
    @Json(name = "image_url") val imageUrl: String? = null,
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "hsn_code") val hsnCode: String? = null,
    @Json(name = "tax_inclusive") val taxInclusive: Boolean = false,
    @Json(name = "is_gst_exempt") val isGstExempt: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class BillItem(
    val id: String = "",
    @Json(name = "product_id") val productId: String? = null,
    @Json(name = "batch_id") val batchId: String? = null,
    @Json(name = "batch_number") val batchNumber: String? = null,
    @Json(name = "product_name") val productName: String = "",
    val brand: String = "",
    @Json(name = "pack_size") val packSize: String = "",
    val quantity: Double = 1.0,
    @Json(name = "unit_price") val unitPrice: Double = 0.0,
    @Json(name = "discount_amount") val discountAmount: Double = 0.0,
    @Json(name = "gst_percent") val gstPercent: Double = 0.0,
    @Json(name = "gst_amount") val gstAmount: Double = 0.0,
    @Json(name = "line_total") val lineTotal: Double = 0.0,
    @Json(name = "hsn_code") val hsnCode: String? = null,
    @Json(name = "taxable_value") val taxableValue: Double = 0.0,
    @Json(name = "cgst_rate") val cgstRate: Double = 0.0,
    @Json(name = "cgst_amount") val cgstAmount: Double = 0.0,
    @Json(name = "sgst_rate") val sgstRate: Double = 0.0,
    @Json(name = "sgst_amount") val sgstAmount: Double = 0.0,
    @Json(name = "igst_rate") val igstRate: Double = 0.0,
    @Json(name = "igst_amount") val igstAmount: Double = 0.0,
    @Json(name = "is_tax_inclusive") val isTaxInclusive: Boolean = false,
    @Json(name = "is_exempt") val isExempt: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class Bill(
    val id: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "bill_date") val billDate: String = "",
    val subtotal: Double = 0.0,
    @Json(name = "total_discount") val totalDiscount: Double = 0.0,
    @Json(name = "taxable_value") val taxableValue: Double = 0.0,
    @Json(name = "cgst_amount") val cgstAmount: Double = 0.0,
    @Json(name = "sgst_amount") val sgstAmount: Double = 0.0,
    @Json(name = "igst_amount") val igstAmount: Double = 0.0,
    @Json(name = "total_gst") val totalGst: Double = 0.0,
    @Json(name = "total_amount") val totalAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "balance_due") val balanceDue: Double = 0.0,
    val status: String = "credit_outstanding",
    @Json(name = "payment_mode") val paymentMode: String = "credit",
    @Json(name = "is_inter_state") val isInterState: Boolean = false,
    @Json(name = "business_name_snapshot") val businessNameSnapshot: String = "SRI KUMARAN AGRO SERVICE",
    @Json(name = "business_address_snapshot") val businessAddressSnapshot: String = "",
    @Json(name = "business_phone_snapshot") val businessPhoneSnapshot: String = "",
    @Json(name = "business_gstin_snapshot") val businessGstinSnapshot: String? = null,
    @Json(name = "customer_gstin_snapshot") val customerGstinSnapshot: String? = null,
    @Json(name = "customer_address_snapshot") val customerAddressSnapshot: String? = null,
    @Json(name = "invoice_terms_snapshot") val invoiceTermsSnapshot: String = "",
    val notes: String? = null,
    @Json(name = "bill_items") val items: List<BillItem> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class Payment(
    val id: String = "",
    @Json(name = "receipt_number") val receiptNumber: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "payment_date") val paymentDate: String = "",
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "payment_mode") val paymentMode: String = "cash",
    @Json(name = "reference_note") val referenceNote: String? = null,
    @Json(name = "balance_after") val balanceAfter: Double = 0.0,
    val status: String = "confirmed",
)

@JsonClass(generateAdapter = true)
data class LedgerEntry(
    val id: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "txn_date") val txnDate: String = "",
    @Json(name = "entry_type") val entryType: String = "debit",
    @Json(name = "reference_number") val referenceNumber: String = "",
    @Json(name = "bill_id") val billId: String? = null,
    @Json(name = "payment_id") val paymentId: String? = null,
    val description: String = "",
    @Json(name = "debit_amount") val debitAmount: Double = 0.0,
    @Json(name = "credit_amount") val creditAmount: Double = 0.0,
    @Json(name = "running_balance") val runningBalance: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class FieldVisitReport(
    val id: String = "",
    @Json(name = "visit_notes") val visitNotes: String = "",
    @Json(name = "recommended_products") val recommendedProducts: String = "",
    @Json(name = "follow_up_instructions") val followUpInstructions: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class FieldVisitRequest(
    val id: String = "",
    @Json(name = "request_code") val requestCode: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val village: String = "",
    val district: String = "",
    @Json(name = "crop_name") val cropName: String = "",
    @Json(name = "field_location") val fieldLocation: String = "",
    @Json(name = "request_type") val requestType: String = "general_agriculture_advice",
    @Json(name = "problem_description") val problemDescription: String = "",
    @Json(name = "preferred_visit_date") val preferredVisitDate: String = "",
    @Json(name = "scheduled_visit_date") val scheduledVisitDate: String? = null,
    @Json(name = "assigned_officer_name") val assignedOfficerName: String? = null,
    val status: String = "requested",
    @Json(name = "field_visit_reports") val reports: List<FieldVisitReport> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class AppNotification(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val category: String = "general",
    @Json(name = "event_type") val eventType: String = "general",
    @Json(name = "target_type") val targetType: String? = null,
    @Json(name = "target_id") val targetId: String? = null,
    @Json(name = "action_label") val actionLabel: String? = null,
    @Json(name = "image_url") val imageUrl: String? = null,
    @Json(name = "attachment_url") val attachmentUrl: String? = null,
    val priority: String = "normal",
    val language: String = "en",
    @Json(name = "sender_name") val senderName: String = "Sri Kumaran Agro Service",
    @Json(name = "is_read") val isRead: Boolean = false,
    @Json(name = "read_at") val readAt: String? = null,
    @Json(name = "created_at") val createdAt: String = "",
)

// API Request & Response Envelopes
@JsonClass(generateAdapter = true)
data class SendOtpRequest(
    @Json(name = "mobile_number") val mobileNumber: String,
    val phone: String = "",
)

@JsonClass(generateAdapter = true)
data class SendOtpResponse(
    val success: Boolean = false,
    val provider: String? = null,
    @Json(name = "otp_id") val otpId: String? = null,
    @Json(name = "delivery_channel") val deliveryChannel: String? = null,
    @Json(name = "is_new_farmer") val isNewFarmer: Boolean = false,
    @Json(name = "resend_after_seconds") val resendAfterSeconds: Int = 60,
    @Json(name = "expires_in_seconds") val expiresInSeconds: Int = 300,
    val error: String? = null,
)

@JsonClass(generateAdapter = true)
data class OtpStatusResponse(
    @Json(name = "otp_id") val otpId: String = "",
    val status: String = "unknown",
    val channel: String = "whatsapp_or_sms",
    @Json(name = "delivered_at") val deliveredAt: String? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    val verified: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class VerifyOtpRequest(
    @Json(name = "mobile_number") val mobileNumber: String,
    val otp: String,
    val phone: String = "",
)

@JsonClass(generateAdapter = true)
data class RefreshSessionRequest(
    @Json(name = "refresh_handle") val refreshHandle: String,
)

@JsonClass(generateAdapter = true)
data class LogoutRequest(
    @Json(name = "refresh_handle") val refreshHandle: String? = null,
)

@JsonClass(generateAdapter = true)
data class AuthSessionResponse(
    @Json(name = "access_token") val accessToken: String = "",
    @Json(name = "session_refresh_handle") val sessionRefreshHandle: String? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    val provider: String? = null,
    @Json(name = "session_id") val sessionId: String? = null,
    val role: String = "farmer",
    val farmer: Farmer? = null,
    val staff: StaffUser? = null,
    @Json(name = "is_new_farmer") val isNewFarmer: Boolean = false,
    @Json(name = "requires_profile_completion") val requiresProfileCompletion: Boolean = false,
    @Json(name = "must_change_password") val mustChangePassword: Boolean = false,
    val error: String? = null,
)

@JsonClass(generateAdapter = true)
data class FarmerSelfProfileUpdateRequest(
    @Json(name = "full_name") val fullName: String? = null,
    val village: String? = null,
    val district: String? = null,
    @Json(name = "block_taluk") val blockTaluk: String? = null,
    val state: String? = null,
    @Json(name = "whatsapp_consent") val whatsappConsent: Boolean? = null,
    val language: String? = null,
    @Json(name = "complete_profile") val completeProfile: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class StaffLoginRequest(val email: String, val password: String)

@JsonClass(generateAdapter = true)
data class ChangeStaffPasswordRequest(
    @Json(name = "current_password") val currentPassword: String,
    @Json(name = "new_password") val newPassword: String,
)

@JsonClass(generateAdapter = true)
data class RequestPasswordResetBody(val email: String)

@JsonClass(generateAdapter = true)
data class SimpleMessageResponse(
    val success: Boolean = false,
    val message: String = "",
    val error: String? = null,
)

@JsonClass(generateAdapter = true)
data class FarmerDashboardResponse(
    val farmer: Farmer = Farmer(),
    @Json(name = "latest_bill") val latestBill: Bill? = null,
    @Json(name = "account_summary") val accountSummary: FarmerAccountSummary? = null,
)

@JsonClass(generateAdapter = true)
data class ItemsResponse<T>(val items: List<T> = emptyList())

@JsonClass(generateAdapter = true)
data class CreateFieldVisitRequest(
    val village: String,
    val district: String,
    @Json(name = "crop_name") val cropName: String,
    @Json(name = "field_location") val fieldLocation: String,
    @Json(name = "request_type") val requestType: String,
    @Json(name = "problem_description") val problemDescription: String,
    @Json(name = "preferred_visit_date") val preferredVisitDate: String,
)

@JsonClass(generateAdapter = true)
data class FarmerRegistrationRequest(
    @Json(name = "full_name") val fullName: String,
    @Json(name = "mobile_number") val mobileNumber: String,
    val village: String,
    val district: String,
)

@JsonClass(generateAdapter = true)
data class CreateFarmerRequest(
    @Json(name = "farmer_code") val farmerCode: String,
    @Json(name = "full_name") val fullName: String,
    @Json(name = "mobile_number") val mobileNumber: String,
    val village: String,
    val district: String,
    @Json(name = "credit_limit") val creditLimit: Double,
    @Json(name = "opening_balance") val openingBalance: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class CreateProductRequest(
    val name: String,
    val brand: String,
    val category: String = "General",
    @Json(name = "pack_size") val packSize: String,
    val sku: String? = null,
    val barcode: String? = null,
    @Json(name = "selling_price") val sellingPrice: Double,
    @Json(name = "purchase_cost") val purchaseCost: Double? = null,
    @Json(name = "gst_percent") val gstPercent: Double,
    @Json(name = "opening_stock") val openingStock: Double = 0.0,
    @Json(name = "current_stock") val currentStock: Double = 0.0,
    @Json(name = "min_stock_alert_level") val minStockAlertLevel: Double = 0.0,
    @Json(name = "storage_location") val storageLocation: String = "Main Store",
    @Json(name = "image_url") val imageUrl: String? = null,
    @Json(name = "hsn_code") val hsnCode: String? = null,
    @Json(name = "tax_inclusive") val taxInclusive: Boolean = false,
    @Json(name = "is_gst_exempt") val isGstExempt: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class CreateBillLineRequest(
    @Json(name = "product_id") val productId: String? = null,
    @Json(name = "batch_id") val batchId: String? = null,
    @Json(name = "batch_number") val batchNumber: String? = null,
    @Json(name = "product_name") val productName: String,
    val brand: String = "",
    @Json(name = "pack_size") val packSize: String = "",
    val quantity: Double,
    @Json(name = "unit_price") val unitPrice: Double,
    @Json(name = "discount_amount") val discountAmount: Double = 0.0,
    @Json(name = "gst_percent") val gstPercent: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class CreateBillRequest(
    @Json(name = "farmer_id") val farmerId: String,
    val items: List<CreateBillLineRequest>,
    @Json(name = "amount_paid") val amountPaid: Double,
    @Json(name = "payment_mode") val paymentMode: String,
    val notes: String = "",
)

@JsonClass(generateAdapter = true)
data class RecordPaymentRequest(
    @Json(name = "farmer_id") val farmerId: String,
    @Json(name = "bill_ids") val billIds: List<String> = emptyList(),
    @Json(name = "amount_paid") val amountPaid: Double,
    @Json(name = "payment_mode") val paymentMode: String,
    @Json(name = "reference_note") val referenceNote: String = "",
    @Json(name = "idempotency_key") val idempotencyKey: String = "",
)

@JsonClass(generateAdapter = true)
data class UpdateVisitRequest(
    val status: String? = null,
    @Json(name = "assigned_officer_id") val assignedOfficerId: String? = null,
    @Json(name = "scheduled_visit_date") val scheduledVisitDate: String? = null,
    @Json(name = "visit_notes") val visitNotes: String? = null,
    @Json(name = "recommended_products") val recommendedProducts: String? = null,
    @Json(name = "follow_up_instructions") val followUpInstructions: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreateStaffRequest(
    @Json(name = "full_name") val fullName: String,
    val email: String,
    @Json(name = "mobile_number") val mobileNumber: String,
    val role: String,
    val password: String,
)

// ─── Phase 2: WhatsApp Business Integration & Account Statement Models ───────
@JsonClass(generateAdapter = true)
data class WhatsAppMessageLog(
    val id: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "bill_id") val billId: String? = null,
    @Json(name = "payment_id") val paymentId: String? = null,
    @Json(name = "message_type") val messageType: String = "bill",
    @Json(name = "template_name") val templateName: String = "",
    @Json(name = "recipient_mobile") val recipientMobile: String = "",
    @Json(name = "message_body") val messageBody: String = "",
    @Json(name = "pdf_attached") val pdfAttached: Boolean = false,
    @Json(name = "pdf_filename") val pdfFilename: String? = null,
    @Json(name = "provider_message_id") val providerMessageId: String? = null,
    @Json(name = "statement_type") val statementType: String? = null,
    @Json(name = "delivery_stage") val deliveryStage: String? = null,
    val status: String = "queued",
    @Json(name = "error_code") val errorCode: String? = null,
    @Json(name = "error_message") val errorMessage: String? = null,
    @Json(name = "retry_count") val retryCount: Int = 0,
    @Json(name = "sent_at") val sentAt: String = "",
)

@JsonClass(generateAdapter = true)
data class ReminderSettings(
    val enabled: Boolean = false,
    @Json(name = "frequency_days") val frequencyDays: Int = 7,
    @Json(name = "due_date") val dueDate: String? = null,
    @Json(name = "min_outstanding_amount") val minOutstandingAmount: Double = 500.0,
    @Json(name = "message_template") val messageTemplate: String =
        "SRI KUMARAN AGRO SERVICE\nDear {Farmer Name},\nYour account currently has an outstanding balance of ₹{Outstanding Balance}.\nPlease contact our shop for payment or account clarification.\nThank you.",
)

@JsonClass(generateAdapter = true)
data class FarmerStatementResponse(
    val farmer: Farmer = Farmer(),
    val bills: List<Bill> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val ledger: List<LedgerEntry> = emptyList(),
    @Json(name = "payment_due_date") val paymentDueDate: String? = null,
    @Json(name = "shop_whatsapp_number") val shopWhatsAppNumber: String = "",
)

@JsonClass(generateAdapter = true)
data class SendWhatsAppBillRequest(
    @Json(name = "bill_id") val billId: String,
    @Json(name = "attach_pdf") val attachPdf: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class SendWhatsAppStatementRequest(
    @Json(name = "farmer_id") val farmerId: String,
    @Json(name = "period_label") val periodLabel: String = "All Transactions",
    @Json(name = "statement_type") val statementType: String = "monthly",
    @Json(name = "from_date") val fromDate: String? = null,
    @Json(name = "to_date") val toDate: String? = null,
)

@JsonClass(generateAdapter = true)
data class SendWhatsAppReminderRequest(
    @Json(name = "farmer_id") val farmerId: String,
)

@JsonClass(generateAdapter = true)
data class UpdateWhatsAppConsentRequest(
    @Json(name = "whatsapp_consent") val whatsappConsent: Boolean,
    @Json(name = "payment_due_date") val paymentDueDate: String? = null,
)

// ─── Phase 3: Credit Management, Overdue, Collections, BI & Profit Models ────
@JsonClass(generateAdapter = true)
data class UpdateFarmerCreditRequest(
    @Json(name = "credit_limit") val creditLimit: Double,
    @Json(name = "credit_start_date") val creditStartDate: String? = null,
    @Json(name = "credit_due_period_days") val creditDuePeriodDays: Int = 30,
    @Json(name = "credit_status") val creditStatus: String = "approved",
    @Json(name = "credit_admin_notes") val creditAdminNotes: String = "",
    @Json(name = "assigned_collector_id") val assignedCollectorId: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreditOverrideRequest(
    val id: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "requested_bill_amount") val requestedBillAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "projected_outstanding") val projectedOutstanding: Double = 0.0,
    @Json(name = "credit_limit_snapshot") val creditLimitSnapshot: Double = 0.0,
    val reason: String = "",
    val status: String = "pending",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class CreateCreditOverrideRequest(
    @Json(name = "farmer_id") val farmerId: String,
    @Json(name = "requested_bill_amount") val requestedBillAmount: Double,
    @Json(name = "amount_paid") val amountPaid: Double,
    val reason: String = "",
)

@JsonClass(generateAdapter = true)
data class OverdueBillRow(
    @Json(name = "bill_id") val billId: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "bill_date") val billDate: String = "",
    @Json(name = "due_date") val dueDate: String = "",
    @Json(name = "days_overdue") val daysOverdue: Int = 0,
    val category: String = "not_due",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val village: String = "",
    @Json(name = "bill_amount") val billAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "outstanding_amount") val outstandingAmount: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class CollectorDashboardResponse(
    @Json(name = "assigned_farmers_count") val assignedFarmersCount: Int = 0,
    @Json(name = "outstanding_accounts_count") val outstandingAccountsCount: Int = 0,
    @Json(name = "collection_target") val collectionTarget: Double = 0.0,
    @Json(name = "todays_collections") val todaysCollections: Double = 0.0,
    @Json(name = "monthly_collections") val monthlyCollections: Double = 0.0,
    @Json(name = "assigned_farmers") val assignedFarmers: List<Farmer> = emptyList(),
    @Json(name = "recent_collections") val recentCollections: List<Payment> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class TrendPoint(val label: String = "", val value: Double = 0.0)

@JsonClass(generateAdapter = true)
data class RankedValue(val name: String = "", val value: Double = 0.0)

@JsonClass(generateAdapter = true)
data class BusinessReportResponse(
    @Json(name = "todays_sales") val todaysSales: Double = 0.0,
    @Json(name = "monthly_sales") val monthlySales: Double = 0.0,
    @Json(name = "total_purchases") val totalPurchases: Double = 0.0,
    @Json(name = "total_payments_received") val totalPaymentsReceived: Double = 0.0,
    @Json(name = "total_outstanding") val totalOutstanding: Double = 0.0,
    @Json(name = "overdue_outstanding") val overdueOutstanding: Double = 0.0,
    @Json(name = "total_farmer_accounts") val totalFarmerAccounts: Int = 0,
    @Json(name = "active_credit_accounts") val activeCreditAccounts: Int = 0,
    @Json(name = "sales_trend") val salesTrend: List<TrendPoint> = emptyList(),
    @Json(name = "collection_trend") val collectionTrend: List<TrendPoint> = emptyList(),
    @Json(name = "top_products") val topProducts: List<RankedValue> = emptyList(),
    @Json(name = "highest_outstanding_farmers") val highestOutstandingFarmers: List<RankedValue> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ProductProfitRow(
    @Json(name = "product_name") val productName: String = "",
    val quantity: Double = 0.0,
    val revenue: Double = 0.0,
    val cogs: Double? = null,
    @Json(name = "gross_profit") val grossProfit: Double? = null,
    @Json(name = "has_cost") val hasCost: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ProfitReportResponse(
    @Json(name = "sales_revenue") val salesRevenue: Double = 0.0,
    @Json(name = "cost_of_goods_sold") val costOfGoodsSold: Double? = null,
    @Json(name = "gross_profit") val grossProfit: Double? = null,
    @Json(name = "gross_profit_margin") val grossProfitMargin: Double? = null,
    @Json(name = "outstanding_receivables") val outstandingReceivables: Double = 0.0,
    @Json(name = "payments_received") val paymentsReceived: Double = 0.0,
    @Json(name = "missing_cost_items_count") val missingCostItemsCount: Int = 0,
    @Json(name = "is_profit_complete") val isProfitComplete: Boolean = false,
    @Json(name = "product_breakdown") val productBreakdown: List<ProductProfitRow> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class CreditReportRow(
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    val village: String = "",
    @Json(name = "credit_limit") val creditLimit: Double = 0.0,
    @Json(name = "outstanding_balance") val outstandingBalance: Double = 0.0,
    @Json(name = "available_credit") val availableCredit: Double = 0.0,
    @Json(name = "overdue_amount") val overdueAmount: Double = 0.0,
    @Json(name = "last_payment_date") val lastPaymentDate: String? = null,
    @Json(name = "last_purchase_date") val lastPurchaseDate: String? = null,
    @Json(name = "credit_status") val creditStatus: String = "approved",
)
