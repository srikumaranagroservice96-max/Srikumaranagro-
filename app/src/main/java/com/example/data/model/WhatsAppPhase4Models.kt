package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class WhatsAppProviderStatus(
    val configured: Boolean = false,
    @Json(name = "api_version") val apiVersion: String = "v21.0",
    @Json(name = "verify_token_configured") val verifyTokenConfigured: Boolean = false,
    @Json(name = "webhook_signature_verified") val webhookSignatureVerified: Boolean = false,
    @Json(name = "public_base_url_configured") val publicBaseUrlConfigured: Boolean = false,
    @Json(name = "mode_label") val modeLabel: String = "Not configured",
)

@JsonClass(generateAdapter = true)
data class WhatsAppTypeCounts(
    val bill: Int = 0,
    val payment: Int = 0,
    val statement: Int = 0,
    val reminder: Int = 0,
    val custom: Int = 0,
    val bulk: Int = 0,
)

@JsonClass(generateAdapter = true)
data class WhatsAppStatusCounts(
    val sent: Int = 0,
    val delivered: Int = 0,
    val read: Int = 0,
    val failed: Int = 0,
    val skipped: Int = 0,
    val queued: Int = 0,
)

@JsonClass(generateAdapter = true)
data class WhatsAppOverviewResponse(
    val provider: WhatsAppProviderStatus = WhatsAppProviderStatus(),
    @Json(name = "total_messages") val totalMessages: Int = 0,
    @Json(name = "by_type") val byType: WhatsAppTypeCounts = WhatsAppTypeCounts(),
    @Json(name = "by_status") val byStatus: WhatsAppStatusCounts = WhatsAppStatusCounts(),
    @Json(name = "templates_total") val templatesTotal: Int = 0,
    @Json(name = "templates_approved") val templatesApproved: Int = 0,
)

@JsonClass(generateAdapter = true)
data class WhatsAppTemplateConfig(
    @Json(name = "template_key") val templateKey: String = "",
    @Json(name = "meta_template_name") val metaTemplateName: String = "",
    @Json(name = "display_name") val displayName: String = "",
    val category: String = "utility",
    @Json(name = "language_code") val languageCode: String = "en",
    @Json(name = "header_type") val headerType: String = "none",
    @Json(name = "body_preview") val bodyPreview: String = "",
    @Json(name = "variable_hints") val variableHints: String = "",
    @Json(name = "approval_status") val approvalStatus: String = "pending",
    @Json(name = "is_enabled") val isEnabled: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class WhatsAppTemplatesResponse(
    val items: List<WhatsAppTemplateConfig> = emptyList(),
    @Json(name = "migration_pending") val migrationPending: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class UpdateWhatsAppTemplateRequest(
    @Json(name = "meta_template_name") val metaTemplateName: String,
    @Json(name = "language_code") val languageCode: String = "en",
    @Json(name = "approval_status") val approvalStatus: String = "pending",
    @Json(name = "header_type") val headerType: String = "none",
    val category: String = "utility",
    @Json(name = "is_enabled") val isEnabled: Boolean = true,
    @Json(name = "body_preview") val bodyPreview: String? = null,
)

@JsonClass(generateAdapter = true)
data class UpdateWhatsAppTemplateResponse(
    val template: WhatsAppTemplateConfig = WhatsAppTemplateConfig(),
)

@JsonClass(generateAdapter = true)
data class SendWhatsAppPaymentRequest(
    @Json(name = "payment_id") val paymentId: String,
    @Json(name = "allocation_text") val allocationText: String = "Account Ledger (FIFO)",
)

@JsonClass(generateAdapter = true)
data class SendWhatsAppManualRequest(
    @Json(name = "farmer_id") val farmerId: String,
    val message: String,
    @Json(name = "template_key") val templateKey: String = "manual_custom",
)

@JsonClass(generateAdapter = true)
data class SendWhatsAppBulkRequest(
    val group: String = "all_opted_in",
    @Json(name = "group_value") val groupValue: String = "",
    val message: String,
    @Json(name = "template_key") val templateKey: String = "bulk_notice",
    @Json(name = "farmer_ids") val farmerIds: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class SendWhatsAppBulkResponse(
    val group: String = "",
    @Json(name = "target_count") val targetCount: Int = 0,
    @Json(name = "sent_count") val sentCount: Int = 0,
    @Json(name = "failed_count") val failedCount: Int = 0,
    @Json(name = "skipped_count") val skippedCount: Int = 0,
)
