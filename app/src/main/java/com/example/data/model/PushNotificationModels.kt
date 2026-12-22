package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class PushProviderStatus(
    @Json(name = "fcm_configured") val fcmConfigured: Boolean = false,
    @Json(name = "web_push_configured") val webPushConfigured: Boolean = false,
    @Json(name = "primary_android_provider") val primaryAndroidProvider: String = "not_configured",
    @Json(name = "mode_label") val modeLabel: String = "Checking…",
)

@JsonClass(generateAdapter = true)
data class RegisteredPushDevice(
    val id: String = "",
    val channel: String = "fcm_android",
    val platform: String = "android",
    @Json(name = "device_label") val deviceLabel: String = "Android Device",
    @Json(name = "app_version") val appVersion: String = "",
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "last_seen_at") val lastSeenAt: String = "",
    @Json(name = "last_success_at") val lastSuccessAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class PushDevicesResponse(
    val items: List<RegisteredPushDevice> = emptyList(),
    @Json(name = "fcm_configured") val fcmConfigured: Boolean = false,
    @Json(name = "provider_status") val providerStatus: PushProviderStatus = PushProviderStatus(),
)

@JsonClass(generateAdapter = true)
data class NotificationCategorySetting(
    @Json(name = "category_key") val categoryKey: String = "",
    @Json(name = "display_name") val displayName: String = "",
    val description: String = "",
    @Json(name = "is_enabled") val isEnabled: Boolean = true,
    @Json(name = "push_enabled") val pushEnabled: Boolean = true,
    @Json(name = "is_transactional") val isTransactional: Boolean = false,
    @Json(name = "default_priority") val defaultPriority: String = "normal",
)

@JsonClass(generateAdapter = true)
data class NotificationCategoryUpdateRequest(
    @Json(name = "is_enabled") val isEnabled: Boolean,
    @Json(name = "push_enabled") val pushEnabled: Boolean,
)

@JsonClass(generateAdapter = true)
data class NotificationCampaign(
    val id: String = "",
    @Json(name = "campaign_type") val campaignType: String = "announcement",
    val title: String = "",
    val message: String = "",
    val category: String = "announcement",
    @Json(name = "product_category") val productCategory: String = "",
    @Json(name = "discount_label") val discountLabel: String = "",
    @Json(name = "valid_until") val validUntil: String? = null,
    @Json(name = "image_url") val imageUrl: String? = null,
    @Json(name = "target_scope") val targetScope: String = "all",
    @Json(name = "language_mode") val languageMode: String = "preferred",
    val priority: String = "normal",
    @Json(name = "attachment_url") val attachmentUrl: String? = null,
    @Json(name = "scheduled_at") val scheduledAt: String? = null,
    @Json(name = "sender_name") val senderName: String = "",
    @Json(name = "target_count") val targetCount: Int = 0,
    @Json(name = "sent_count") val sentCount: Int = 0,
    @Json(name = "failed_count") val failedCount: Int = 0,
    @Json(name = "skipped_count") val skippedCount: Int = 0,
    val status: String = "completed",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class CreateNotificationCampaignRequest(
    @Json(name = "campaign_type") val campaignType: String = "manual",
    val title: String,
    val message: String,
    val category: String = "announcement",
    @Json(name = "language_mode") val languageMode: String = "preferred",
    val priority: String = "normal",
    @Json(name = "target_scope") val targetScope: String = "all",
    @Json(name = "target_values") val targetValues: List<String> = emptyList(),
    @Json(name = "product_category") val productCategory: String = "",
    @Json(name = "discount_label") val discountLabel: String = "",
    @Json(name = "discount_type") val discountType: String = "percent",
    @Json(name = "discount_value") val discountValue: Double = 0.0,
    @Json(name = "valid_until") val validUntil: String? = null,
    @Json(name = "image_url") val imageUrl: String? = null,
    @Json(name = "attachment_url") val attachmentUrl: String? = null,
    @Json(name = "target_type") val targetType: String? = null,
    @Json(name = "target_id") val targetId: String? = null,
    @Json(name = "scheduled_at") val scheduledAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class CampaignDispatchResponse(
    val campaign: NotificationCampaign? = null,
    @Json(name = "target_count") val targetCount: Int = 0,
    @Json(name = "sent_count") val sentCount: Int = 0,
    @Json(name = "failed_count") val failedCount: Int = 0,
    @Json(name = "skipped_count") val skippedCount: Int = 0,
    val scheduled: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class NotificationFarmerMatch(
    val id: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "full_name") val fullName: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val village: String = "",
    val district: String = "",
    @Json(name = "preferred_language") val preferredLanguage: String = "en",
    @Json(name = "outstanding_balance") val outstandingBalance: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class NotificationPreviewRequest(
    @Json(name = "campaign_type") val campaignType: String = "manual",
    @Json(name = "language_mode") val languageMode: String = "en",
    val priority: String = "normal",
    val category: String = "announcement",
    val title: String = "",
    val message: String = "",
    @Json(name = "product_category") val productCategory: String = "",
    @Json(name = "discount_label") val discountLabel: String = "",
    @Json(name = "valid_until") val validUntil: String? = null,
    @Json(name = "image_url") val imageUrl: String? = null,
    @Json(name = "attachment_url") val attachmentUrl: String? = null,
    @Json(name = "sample_farmer_name") val sampleFarmerName: String = "Farmer",
)

@JsonClass(generateAdapter = true)
data class NotificationPreviewResponse(
    val title: String = "",
    val message: String = "",
    val category: String = "announcement",
    val priority: String = "normal",
    val language: String = "en",
    @Json(name = "image_url") val imageUrl: String? = null,
    @Json(name = "attachment_url") val attachmentUrl: String? = null,
    @Json(name = "action_label") val actionLabel: String = "Open App",
)

@JsonClass(generateAdapter = true)
data class ProcessScheduledResponse(
    val processed: Int = 0,
    @Json(name = "sent_total") val sentTotal: Int = 0,
)

@JsonClass(generateAdapter = true)
data class NotificationDeliveryLog(
    val id: String = "",
    @Json(name = "notification_id") val notificationId: String? = null,
    @Json(name = "farmer_id") val farmerId: String? = null,
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    val title: String = "",
    val category: String = "",
    val language: String = "en",
    @Json(name = "sender_name") val senderName: String = "",
    @Json(name = "event_type") val eventType: String = "general",
    val provider: String = "fcm_android",
    val status: String = "pending",
    @Json(name = "attempt_count") val attemptCount: Int = 0,
    @Json(name = "provider_message_id") val providerMessageId: String? = null,
    @Json(name = "error_code") val errorCode: String? = null,
    @Json(name = "error_message") val errorMessage: String? = null,
    @Json(name = "created_at") val createdAt: String = "",
    @Json(name = "last_attempt_at") val lastAttemptAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class ReminderScheduleSettings(
    val enabled: Boolean = false,
    @Json(name = "frequency_days") val frequencyDays: Int = 7,
    @Json(name = "min_outstanding_amount") val minOutstandingAmount: Double = 500.0,
    @Json(name = "reminder_hour_ist") val reminderHourIst: Int = 9,
    @Json(name = "max_reminders_per_cycle") val maxRemindersPerCycle: Int = 3,
    @Json(name = "overdue_escalation_days") val overdueEscalationDays: Int = 7,
    @Json(name = "shop_contact_phone") val shopContactPhone: String = "",
    @Json(name = "last_run_at") val lastRunAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class NotificationBrandingSettings(
    @Json(name = "sender_name") val senderName: String = "Sri Kumaran Agro Service",
    @Json(name = "contact_phone") val contactPhone: String = "",
)

@JsonClass(generateAdapter = true)
data class AdminNotificationsOverviewResponse(
    @Json(name = "provider_status") val providerStatus: PushProviderStatus = PushProviderStatus(),
    @Json(name = "active_android_devices") val activeAndroidDevices: Int = 0,
    @Json(name = "total_sent") val totalSent: Int = 0,
    @Json(name = "total_failed") val totalFailed: Int = 0,
    @Json(name = "total_skipped") val totalSkipped: Int = 0,
    val categories: List<NotificationCategorySetting> = emptyList(),
    val campaigns: List<NotificationCampaign> = emptyList(),
    @Json(name = "reminder_settings") val reminderSettings: ReminderScheduleSettings = ReminderScheduleSettings(),
    val branding: NotificationBrandingSettings = NotificationBrandingSettings(),
)

@JsonClass(generateAdapter = true)
data class RunCreditRemindersResponse(
    val eligible: Int = 0,
    @Json(name = "sent_count") val sentCount: Int = 0,
    @Json(name = "skipped_count") val skippedCount: Int = 0,
)

@JsonClass(generateAdapter = true)
data class OrderReadyNotifyRequest(
    @Json(name = "farmer_id") val farmerId: String,
    @Json(name = "bill_id") val billId: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
)

@JsonClass(generateAdapter = true)
data class RetryDeliveryResponse(
    val success: Boolean = false,
    val log: NotificationDeliveryLog? = null,
)
