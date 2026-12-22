package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class PwaVersionResponse(
    @Json(name = "app_name") val appName: String = "Sri Kumaran Agro Service",
    @Json(name = "short_name") val shortName: String = "Sri Kumaran Agro",
    val version: String = "1.1.0",
    @Json(name = "web_push_public_key") val webPushPublicKey: String = "",
    @Json(name = "push_provider") val pushProvider: String = "in_app_polling",
    @Json(name = "fcm_configured") val fcmConfigured: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class PaginatedNotificationsResponse(
    val items: List<AppNotification> = emptyList(),
    val page: Int = 1,
    val limit: Int = 20,
    val total: Int = 0,
    @Json(name = "unread_count") val unreadCount: Int = 0,
    @Json(name = "has_more") val hasMore: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class NotificationPreferences(
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "promotional_enabled") val promotionalEnabled: Boolean = true,
    @Json(name = "advisory_enabled") val advisoryEnabled: Boolean = true,
    @Json(name = "offers_enabled") val offersEnabled: Boolean = true,
    @Json(name = "statement_alerts_enabled") val statementAlertsEnabled: Boolean = true,
    @Json(name = "push_enabled") val pushEnabled: Boolean = true,
    @Json(name = "field_visit_alerts_enabled") val fieldVisitAlertsEnabled: Boolean = true,
    @Json(name = "credit_reminders_enabled") val creditRemindersEnabled: Boolean = true,
    @Json(name = "announcement_alerts_enabled") val announcementAlertsEnabled: Boolean = true,
    @Json(name = "preferred_language") val preferredLanguage: String = "en",
)

@JsonClass(generateAdapter = true)
data class PushSubscribeRequest(
    val channel: String = "fcm_android",
    val endpoint: String,
    @Json(name = "device_token") val deviceToken: String = "",
    val platform: String = "android",
    @Json(name = "app_version") val appVersion: String = "",
    @Json(name = "p256dh") val p256dh: String = "",
    @Json(name = "auth_key") val authKey: String = "",
    @Json(name = "device_label") val deviceLabel: String = "Android App",
)

@JsonClass(generateAdapter = true)
data class FarmerPaymentIntent(
    val id: String = "",
    @Json(name = "intent_ref") val intentRef: String = "",
    val amount: Double = 0.0,
    @Json(name = "payment_mode") val paymentMode: String = "upi",
    @Json(name = "utr_reference") val utrReference: String = "",
    val status: String = "pending_verification",
    val notes: String = "",
    @Json(name = "created_at") val createdAt: String = "",
    @Json(name = "verified_at") val verifiedAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreatePaymentIntentRequest(
    val amount: Double,
    @Json(name = "payment_mode") val paymentMode: String = "upi",
    @Json(name = "utr_reference") val utrReference: String = "",
    val notes: String = "",
)

@JsonClass(generateAdapter = true)
data class OfflineCatalogItem(
    val id: String = "",
    val name: String = "",
    val brand: String = "",
    @Json(name = "pack_size") val packSize: String = "",
    @Json(name = "selling_price") val sellingPrice: Double = 0.0,
    @Json(name = "gst_percent") val gstPercent: Double = 0.0,
    @Json(name = "current_stock") val currentStock: Double = 0.0,
    @Json(name = "hsn_code") val hsnCode: String? = null,
    @Json(name = "tax_inclusive") val taxInclusive: Boolean = false,
    @Json(name = "is_gst_exempt") val isGstExempt: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class OfflineCatalogResponse(
    val items: List<OfflineCatalogItem> = emptyList(),
    @Json(name = "snapshot_at") val snapshotAt: String = "",
)

@JsonClass(generateAdapter = true)
data class OfflineDraftLine(
    @Json(name = "product_id") val productId: String = "",
    @Json(name = "product_name") val productName: String = "",
    val quantity: Double = 1.0,
    @Json(name = "unit_price") val unitPrice: Double = 0.0,
    @Json(name = "discount_amount") val discountAmount: Double = 0.0,
    @Json(name = "gst_percent") val gstPercent: Double = 0.0,
) {
    val estimatedTotal: Double
        get() {
            val taxable = ((quantity * unitPrice) - discountAmount).coerceAtLeast(0.0)
            return taxable + (taxable * gstPercent / 100.0)
        }
}

@JsonClass(generateAdapter = true)
data class OfflineBillDraft(
    @Json(name = "idempotency_key") val idempotencyKey: String,
    @Json(name = "farmer_id") val farmerId: String,
    @Json(name = "farmer_label") val farmerLabel: String = "",
    val items: List<OfflineDraftLine> = emptyList(),
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "payment_mode") val paymentMode: String = "credit",
    val notes: String = "",
    @Json(name = "created_offline_at") val createdOfflineAt: String = "",
    @Json(name = "sync_status") val syncStatus: String = "pending_sync", // pending_sync, synced, rejected, duplicate
    @Json(name = "server_bill_number") val serverBillNumber: String = "",
    @Json(name = "error_message") val errorMessage: String = "",
) {
    val estimatedGrandTotal: Double get() = items.sumOf { it.estimatedTotal }
}

@JsonClass(generateAdapter = true)
data class OfflineSyncRequest(
    val drafts: List<OfflineBillDraft>,
)

@JsonClass(generateAdapter = true)
data class OfflineSyncItemResult(
    @Json(name = "idempotency_key") val idempotencyKey: String = "",
    val status: String = "rejected",
    @Json(name = "bill_id") val billId: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    val error: String = "",
)

@JsonClass(generateAdapter = true)
data class OfflineSyncResponse(
    val results: List<OfflineSyncItemResult> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class FarmerOfflineSnapshot(
    val accountId: String = "",
    val farmer: Farmer = Farmer(),
    val bills: List<Bill> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val passbook: FarmerPassbookResponse = FarmerPassbookResponse(),
    val qrId: FarmerQrIdResponse = FarmerQrIdResponse(),
    val lastSyncedAt: String = "",
)
