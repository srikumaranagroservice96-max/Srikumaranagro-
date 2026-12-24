package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminNotificationsOverviewResponse
import com.example.data.model.CreateNotificationCampaignRequest
import com.example.data.model.NotificationBrandingSettings
import com.example.data.model.NotificationDeliveryLog
import com.example.data.model.NotificationFarmerMatch
import com.example.data.model.NotificationPreviewRequest
import com.example.data.model.NotificationPreviewResponse
import com.example.data.model.ReminderScheduleSettings
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.theme.agroPrimaryButtonColors

private enum class NotifAdminSubTab(val label: String) {
    OVERVIEW("Overview"),
    CAMPAIGNS("Send / Campaigns"),
    SCHEDULE("Schedule"),
    LOGS("History & Logs"),
}

@Composable
fun AdminNotificationsPane(
    isMasterAdmin: Boolean,
    overview: AdminNotificationsOverviewResponse,
    logs: List<NotificationDeliveryLog>,
    logFilter: String,
    farmerSearchResults: List<NotificationFarmerMatch>,
    previewResult: NotificationPreviewResponse?,
    onRefresh: (String) -> Unit,
    onSearchFarmers: (String) -> Unit,
    onPreviewNotification: (NotificationPreviewRequest) -> Unit,
    onClearPreview: () -> Unit,
    onProcessScheduled: () -> Unit,
    onToggleCategory: (String, Boolean, Boolean) -> Unit,
    onSaveSchedule: (ReminderScheduleSettings) -> Unit,
    onSaveBranding: (NotificationBrandingSettings) -> Unit,
    onSendCampaign: (CreateNotificationCampaignRequest, () -> Unit) -> Unit,
    onRunCreditReminders: () -> Unit,
    onRetryLog: (String) -> Unit,
) {
    var subTab by remember { mutableStateOf(NotifAdminSubTab.OVERVIEW) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            NotifAdminSubTab.entries.forEach { tab ->
                FilterChip(
                    selected = subTab == tab,
                    onClick = { subTab = tab },
                    label = { Text(tab.label, fontWeight = if (subTab == tab) FontWeight.Bold else FontWeight.Medium) },
                    modifier = Modifier.testTag("admin_notif_subtab_${tab.name.lowercase()}"),
                )
            }
        }

        when (subTab) {
            NotifAdminSubTab.OVERVIEW -> AdminNotifOverviewSection(
                isMasterAdmin = isMasterAdmin,
                overview = overview,
                onRefresh = { onRefresh(logFilter) },
                onSaveBranding = onSaveBranding,
                onRunCreditReminders = onRunCreditReminders,
                onProcessScheduled = onProcessScheduled,
            )

            NotifAdminSubTab.CAMPAIGNS -> AdminNotifCampaignSection(
                isMasterAdmin = isMasterAdmin,
                overview = overview,
                farmerSearchResults = farmerSearchResults,
                previewResult = previewResult,
                onSearchFarmers = onSearchFarmers,
                onPreviewNotification = onPreviewNotification,
                onClearPreview = onClearPreview,
                onSendCampaign = onSendCampaign,
            )

            NotifAdminSubTab.SCHEDULE -> AdminNotifScheduleSection(
                isMasterAdmin = isMasterAdmin,
                overview = overview,
                onToggleCategory = onToggleCategory,
                onSaveSchedule = onSaveSchedule,
            )

            NotifAdminSubTab.LOGS -> AdminNotifLogsSection(
                isMasterAdmin = isMasterAdmin,
                logs = logs,
                logFilter = logFilter,
                onFilterChange = onRefresh,
                onRetryLog = onRetryLog,
            )
        }
    }
}

@Composable
private fun AdminNotifOverviewSection(
    isMasterAdmin: Boolean,
    overview: AdminNotificationsOverviewResponse,
    onRefresh: () -> Unit,
    onSaveBranding: (NotificationBrandingSettings) -> Unit,
    onRunCreditReminders: () -> Unit,
    onProcessScheduled: () -> Unit,
) {
    var senderName by remember(overview.branding.senderName) { mutableStateOf(overview.branding.senderName) }
    var contactPhone by remember(overview.branding.contactPhone) { mutableStateOf(overview.branding.contactPhone) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = ForestGreenDark),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Push Provider Status", style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Bold)
                        StatusBadge(
                            label = if (overview.providerStatus.fcmConfigured) "FCM LIVE" else "SETUP NEEDED",
                            textColor = if (overview.providerStatus.fcmConfigured) StatusPaidText else StatusPartialText,
                            backgroundColor = if (overview.providerStatus.fcmConfigured) StatusPaidBg else StatusPartialBg,
                        )
                    }
                    Text(
                        text = if (overview.providerStatus.fcmConfigured) {
                            "Firebase Cloud Messaging HTTP v1 is configured in server environment variables. Background Android push notifications (English & Tamil) are active."
                        } else {
                            "In-app notifications use your configured backend server. Add FCM_SERVICE_ACCOUNT_JSON to server environment variables and google-services.json in app/ to enable killed/background Android pushes."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SoftMintContainer,
                    )
                    OutlinedButton(
                        onClick = onRefresh,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Refresh Status", color = Color.White)
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Android Devices", overview.activeAndroidDevices.toString(), Icons.Rounded.NotificationsActive, ForestGreen, SoftMintContainer, modifier = Modifier.weight(1f))
                SummaryMetricCard("Sent", overview.totalSent.toString(), Icons.Rounded.Send, StatusPaidText, StatusPaidBg, modifier = Modifier.weight(1f))
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Failed", overview.totalFailed.toString(), Icons.Rounded.Campaign, StatusDueText, StatusDueBg, modifier = Modifier.weight(1f))
                SummaryMetricCard("Skipped", overview.totalSkipped.toString(), Icons.Rounded.Schedule, StatusPartialText, StatusPartialBg, modifier = Modifier.weight(1f))
            }
        }

        if (isMasterAdmin) {
            item {
                Card(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Automatic Checks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Run due/approaching credit reminders or process scheduled notification campaigns now. Duplicate alerts are prevented automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onRunCreditReminders,
                            colors = agroPrimaryButtonColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("run_credit_reminders_btn"),
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Run Due Credit Reminders")
                        }
                        OutlinedButton(
                            onClick = onProcessScheduled,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("process_scheduled_btn"),
                        ) {
                            Text("Process Scheduled Campaigns Now", color = ForestGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Sender Branding & Contact", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = senderName,
                            onValueChange = { senderName = it },
                            label = { Text("Shop Sender Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = contactPhone,
                            onValueChange = { contactPhone = it },
                            label = { Text("Shop Contact Phone") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { onSaveBranding(NotificationBrandingSettings(senderName.trim(), contactPhone.trim())) },
                            colors = agroPrimaryButtonColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_notif_branding_btn"),
                        ) { Text("Save Branding") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminNotifCampaignSection(
    isMasterAdmin: Boolean,
    overview: AdminNotificationsOverviewResponse,
    farmerSearchResults: List<NotificationFarmerMatch>,
    previewResult: NotificationPreviewResponse?,
    onSearchFarmers: (String) -> Unit,
    onPreviewNotification: (NotificationPreviewRequest) -> Unit,
    onClearPreview: () -> Unit,
    onSendCampaign: (CreateNotificationCampaignRequest, () -> Unit) -> Unit,
) {
    var campaignType by remember { mutableStateOf("manual") }
    var targetScope by remember { mutableStateOf("selected_farmers") }
    var targetValuesText by remember { mutableStateOf("") }
    var farmerSearchQuery by remember { mutableStateOf("") }
    var selectedFarmers by remember { mutableStateOf<List<NotificationFarmerMatch>>(emptyList()) }
    var languageMode by remember { mutableStateOf("preferred") }
    var priorityMode by remember { mutableStateOf("normal") }
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var productCategory by remember { mutableStateOf("") }
    var discountLabel by remember { mutableStateOf("") }
    var validUntil by remember { mutableStateOf("") }
    var imageUrl by remember { mutableStateOf("") }
    var attachmentUrl by remember { mutableStateOf("") }
    var scheduledAt by remember { mutableStateOf("") }

    fun buildRequest(): CreateNotificationCampaignRequest {
        val values = if (targetScope == "selected_farmers") {
            selectedFarmers.map { it.id }
        } else {
            targetValuesText.split(",").map { it.trim() }.filter { it.isNotBlank() }
        }
        val mappedCategory = when (campaignType) {
            "payment_alert" -> "payment"
            "offer", "seasonal_offer" -> "offer"
            "credit_reminder" -> "credit"
            else -> "announcement"
        }
        return CreateNotificationCampaignRequest(
            campaignType = campaignType,
            title = title.trim(),
            message = message.trim(),
            category = mappedCategory,
            languageMode = languageMode,
            priority = priorityMode,
            targetScope = targetScope,
            targetValues = values,
            productCategory = productCategory.trim(),
            discountLabel = discountLabel.trim(),
            validUntil = validUntil.trim().ifBlank { null },
            imageUrl = imageUrl.trim().ifBlank { null },
            attachmentUrl = attachmentUrl.trim().ifBlank { null },
            scheduledAt = scheduledAt.trim().ifBlank { null },
        )
    }

    if (previewResult != null) {
        AlertDialog(
            onDismissRequest = onClearPreview,
            title = { Text("Preview (${previewResult.language.uppercase()} • ${previewResult.priority.uppercase()})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(previewResult.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(previewResult.message, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Category: ${previewResult.category} • Button: ${previewResult.actionLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!previewResult.attachmentUrl.isNullOrBlank()) {
                        Text("Attachment: ${previewResult.attachmentUrl}", style = MaterialTheme.typography.labelSmall, color = ForestGreen)
                    }
                    if (scheduledAt.isNotBlank()) {
                        Text("Scheduled for: $scheduledAt", style = MaterialTheme.typography.labelSmall, color = StatusInfoText)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSendCampaign(buildRequest()) {
                            title = ""
                            message = ""
                            selectedFarmers = emptyList()
                            targetValuesText = ""
                            productCategory = ""
                            discountLabel = ""
                            validUntil = ""
                            imageUrl = ""
                            attachmentUrl = ""
                            scheduledAt = ""
                        }
                    },
                    colors = agroPrimaryButtonColors(),
                ) { Text(if (scheduledAt.isNotBlank()) "Confirm Schedule" else "Confirm & Send") }
            },
            dismissButton = {
                TextButton(onClick = onClearPreview) { Text("Edit") }
            },
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (isMasterAdmin) {
            item {
                Card(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Compose Farmer Notification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                        Text("Category", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            listOf(
                                "manual" to "Direct Message",
                                "payment_alert" to "Payment Alert",
                                "credit_reminder" to "Credit Reminder",
                                "offer" to "New Offer",
                                "seasonal_offer" to "Seasonal Offer",
                                "announcement" to "Announcement",
                            ).forEach { (key, label) ->
                                FilterChip(
                                    selected = campaignType == key,
                                    onClick = {
                                        campaignType = key
                                        if (key == "payment_alert") priorityMode = "high"
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }

                        Text("Language", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("preferred" to "Farmer Preferred", "en" to "English", "ta" to "தமிழ்").forEach { (key, label) ->
                                FilterChip(selected = languageMode == key, onClick = { languageMode = key }, label = { Text(label) })
                            }
                        }

                        Text("Priority", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("normal" to "Normal", "high" to "Important / High").forEach { (key, label) ->
                                FilterChip(selected = priorityMode == key, onClick = { priorityMode = key }, label = { Text(label) })
                            }
                        }

                        Text("Recipients", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            listOf(
                                "selected_farmers" to "Search / Select Farmers",
                                "all" to "All Farmers",
                                "villages" to "By Village",
                                "districts" to "By District",
                                "groups" to "Customer Groups",
                            ).forEach { (key, label) ->
                                FilterChip(selected = targetScope == key, onClick = { targetScope = key }, label = { Text(label) })
                            }
                        }

                        if (targetScope == "selected_farmers") {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = farmerSearchQuery,
                                    onValueChange = { farmerSearchQuery = it },
                                    label = { Text("Search name or mobile number") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).testTag("notif_farmer_search_input"),
                                )
                                Button(
                                    onClick = { onSearchFarmers(farmerSearchQuery) },
                                    colors = agroPrimaryButtonColors(),
                                    modifier = Modifier.height(52.dp).testTag("notif_farmer_search_btn"),
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = "Search farmers")
                                }
                            }
                            if (selectedFarmers.isNotEmpty()) {
                                Text("Selected (${selectedFarmers.size}):", style = MaterialTheme.typography.labelSmall, color = ForestGreen, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    selectedFarmers.forEach { sf ->
                                        FilterChip(
                                            selected = true,
                                            onClick = { selectedFarmers = selectedFarmers.filterNot { it.id == sf.id } },
                                            label = { Text("${sf.fullName} ×") },
                                        )
                                    }
                                }
                            }
                            if (farmerSearchResults.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    farmerSearchResults.take(8).forEach { f ->
                                        val isPicked = selectedFarmers.any { it.id == f.id }
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isPicked) SoftMintContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedFarmers = if (isPicked) {
                                                        selectedFarmers.filterNot { it.id == f.id }
                                                    } else {
                                                        selectedFarmers + f
                                                    }
                                                },
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(10.dp),
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("${f.fullName} (${f.farmerCode})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                                    Text("${f.mobileNumber} • ${f.village} • ${f.preferredLanguage.uppercase()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Text(if (isPicked) "Added" else "+ Add", color = ForestGreen, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (targetScope != "all") {
                            OutlinedTextField(
                                value = targetValuesText,
                                onValueChange = { targetValuesText = it },
                                label = { Text("Comma-separated $targetScope") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Notification Title (English / தமிழ்)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("campaign_title_input"),
                        )
                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it },
                            label = { Text("Message Body (English / தமிழ்)") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth().testTag("campaign_message_input"),
                        )
                        if (campaignType == "offer" || campaignType == "seasonal_offer") {
                            OutlinedTextField(value = productCategory, onValueChange = { productCategory = it }, label = { Text("Product Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = discountLabel, onValueChange = { discountLabel = it }, label = { Text("Discount Label (e.g., 10% OFF)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = validUntil, onValueChange = { validUntil = it }, label = { Text("Valid Until (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        OutlinedTextField(
                            value = imageUrl,
                            onValueChange = { imageUrl = it },
                            label = { Text("Optional Banner Image HTTPS URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = attachmentUrl,
                            onValueChange = { attachmentUrl = it },
                            label = { Text("Optional Attachment / Bill Link HTTPS URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = scheduledAt,
                            onValueChange = { scheduledAt = it },
                            label = { Text("Optional Schedule ISO (e.g. 2026-12-25T09:00:00+05:30)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("campaign_schedule_input"),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    onPreviewNotification(
                                        NotificationPreviewRequest(
                                            campaignType = campaignType,
                                            languageMode = if (languageMode == "ta") "ta" else "en",
                                            priority = priorityMode,
                                            title = title.trim(),
                                            message = message.trim(),
                                            productCategory = productCategory.trim(),
                                            discountLabel = discountLabel.trim(),
                                            validUntil = validUntil.trim().ifBlank { null },
                                            imageUrl = imageUrl.trim().ifBlank { null },
                                            attachmentUrl = attachmentUrl.trim().ifBlank { null },
                                            sampleFarmerName = selectedFarmers.firstOrNull()?.fullName ?: "Farmer",
                                        ),
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(50.dp).testTag("preview_campaign_btn"),
                            ) {
                                Text("Preview", color = ForestGreen, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = {
                                    onSendCampaign(buildRequest()) {
                                        title = ""
                                        message = ""
                                        selectedFarmers = emptyList()
                                        targetValuesText = ""
                                        productCategory = ""
                                        discountLabel = ""
                                        validUntil = ""
                                        imageUrl = ""
                                        attachmentUrl = ""
                                        scheduledAt = ""
                                    }
                                },
                                colors = agroPrimaryButtonColors(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(50.dp).testTag("send_campaign_btn"),
                            ) {
                                Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (scheduledAt.isNotBlank()) "Schedule" else "Send Now")
                            }
                        }
                    }
                }
            }
        }

        item { Text("Recent & Scheduled Campaigns", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (overview.campaigns.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Campaign, "No Campaigns Yet", "Sent and scheduled notifications will appear here.") }
        } else {
            items(overview.campaigns, key = { it.id }) { c ->
                Card(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(c.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(c.status.uppercase(), if (c.status == "scheduled") StatusInfoText else StatusPaidText, if (c.status == "scheduled") StatusInfoBg else StatusPaidBg)
                        }
                        Text(c.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "Lang: ${c.languageMode.uppercase()} • Priority: ${c.priority.uppercase()} • Sent: ${c.sentCount} • Skipped: ${c.skippedCount}" +
                                (if (c.senderName.isNotBlank()) " • By: ${c.senderName}" else ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!c.scheduledAt.isNullOrBlank()) {
                            Text("Scheduled: ${c.scheduledAt.take(16).replace('T', ' ')}", style = MaterialTheme.typography.labelSmall, color = StatusInfoText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminNotifScheduleSection(
    isMasterAdmin: Boolean,
    overview: AdminNotificationsOverviewResponse,
    onToggleCategory: (String, Boolean, Boolean) -> Unit,
    onSaveSchedule: (ReminderScheduleSettings) -> Unit,
) {
    val rs = overview.reminderSettings
    var enabled by remember(rs) { mutableStateOf(rs.enabled) }
    var freqDays by remember(rs) { mutableStateOf(rs.frequencyDays.toString()) }
    var minAmt by remember(rs) { mutableStateOf(rs.minOutstandingAmount.toInt().toString()) }
    var hourIst by remember(rs) { mutableStateOf(rs.reminderHourIst.toString()) }
    var maxPerCycle by remember(rs) { mutableStateOf(rs.maxRemindersPerCycle.toString()) }
    var shopPhone by remember(rs) { mutableStateOf(rs.shopContactPhone) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Card(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Credit Due Reminder Schedule", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Enable Automatic Credit Reminders", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = enabled, onCheckedChange = { if (isMasterAdmin) enabled = it }, enabled = isMasterAdmin)
                    }
                    OutlinedTextField(value = freqDays, onValueChange = { freqDays = it }, label = { Text("Repeat Every (days)") }, enabled = isMasterAdmin, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = minAmt, onValueChange = { minAmt = it }, label = { Text("Minimum Outstanding Balance (₹)") }, enabled = isMasterAdmin, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = hourIst, onValueChange = { hourIst = it }, label = { Text("Preferred Hour IST (0-23)") }, enabled = isMasterAdmin, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = maxPerCycle, onValueChange = { maxPerCycle = it }, label = { Text("Max Reminders Per Cycle") }, enabled = isMasterAdmin, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = shopPhone, onValueChange = { shopPhone = it }, label = { Text("Shop Contact Phone") }, enabled = isMasterAdmin, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (isMasterAdmin) {
                        Button(
                            onClick = {
                                onSaveSchedule(
                                    rs.copy(
                                        enabled = enabled,
                                        frequencyDays = (freqDays.toIntOrNull() ?: 7).coerceIn(1, 90),
                                        minOutstandingAmount = (minAmt.toDoubleOrNull() ?: 500.0).coerceAtLeast(0.0),
                                        reminderHourIst = (hourIst.toIntOrNull() ?: 9).coerceIn(0, 23),
                                        maxRemindersPerCycle = (maxPerCycle.toIntOrNull() ?: 3).coerceIn(1, 10),
                                        shopContactPhone = shopPhone.trim(),
                                    ),
                                )
                            },
                            colors = agroPrimaryButtonColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_reminder_schedule_btn"),
                        ) { Text("Save Schedule") }
                    }
                }
            }
        }

        item { Text("Notification Categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(overview.categories, key = { it.categoryKey }) { cat ->
            Card(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cat.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(cat.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (cat.isTransactional) StatusBadge("CORE", StatusPaidText, StatusPaidBg)
                    }
                    HorizontalDivider()
                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("In-App", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = cat.isEnabled, enabled = isMasterAdmin, onCheckedChange = { onToggleCategory(cat.categoryKey, it, cat.pushEnabled) })
                        Text("Push", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = cat.pushEnabled, enabled = isMasterAdmin && cat.isEnabled, onCheckedChange = { onToggleCategory(cat.categoryKey, cat.isEnabled, it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminNotifLogsSection(
    isMasterAdmin: Boolean,
    logs: List<NotificationDeliveryLog>,
    logFilter: String,
    onFilterChange: (String) -> Unit,
    onRetryLog: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            listOf("all" to "All", "sent" to "Sent", "failed" to "Failed", "skipped" to "Skipped").forEach { (key, label) ->
                FilterChip(selected = logFilter == key, onClick = { onFilterChange(key) }, label = { Text(label) })
            }
        }

        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (logs.isEmpty()) {
                item { AgroEmptyState(Icons.Rounded.NotificationsActive, "No Delivery Logs", "Every FCM push attempt and skip reason will appear here once events occur.") }
            } else {
                items(logs, key = { it.id }) { log ->
                    val (bg, fg) = when (log.status.lowercase()) {
                        "sent" -> StatusPaidBg to StatusPaidText
                        "failed", "invalid_token" -> StatusDueBg to StatusDueText
                        else -> StatusPartialBg to StatusPartialText
                    }
                    Card(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(log.title.ifBlank { log.eventType.replace('_', ' ') }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                StatusBadge(log.status.uppercase(), fg, bg)
                            }
                            Text(
                                "${log.farmerName.ifBlank { "Farmer" }} ${if (log.farmerCode.isNotBlank()) "(${log.farmerCode})" else ""} • ${log.category.uppercase()} • ${log.language.uppercase()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Sender: ${log.senderName.ifBlank { "System" }} • Attempts: ${log.attemptCount} • ${log.createdAt.take(16).replace('T', ' ')}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!log.errorMessage.isNullOrBlank()) {
                                Text(log.errorMessage, style = MaterialTheme.typography.bodySmall, color = DebitRed)
                            }
                            if (isMasterAdmin && log.status.equals("failed", ignoreCase = true)) {
                                OutlinedButton(
                                    onClick = { onRetryLog(log.id) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(48.dp).testTag("retry_log_${log.id}"),
                                ) { Text("Retry Delivery", color = ForestGreen, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }
        }
    }
}
