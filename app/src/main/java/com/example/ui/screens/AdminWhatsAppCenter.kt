package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Message
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.Farmer
import com.example.data.model.ReminderSettings
import com.example.data.model.SendWhatsAppBulkRequest
import com.example.data.model.SendWhatsAppBulkResponse
import com.example.data.model.UpdateWhatsAppTemplateRequest
import com.example.data.model.UserRole
import com.example.data.model.WhatsAppMessageLog
import com.example.data.model.WhatsAppProviderStatus
import com.example.data.model.WhatsAppTemplateConfig
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter
import com.example.util.PdfExporter

@Composable
fun AdminWhatsAppCenterPane(
    role: UserRole,
    uiState: MainUiState,
    onSendBill: (String) -> Unit,
    onSendPayment: (String) -> Unit,
    onSendStatement: (String, String, String, String?, String?) -> Unit,
    onSendReminder: (String) -> Unit,
    onSendManual: (String, String, String) -> Unit,
    onSendBulk: (SendWhatsAppBulkRequest, (SendWhatsAppBulkResponse) -> Unit) -> Unit,
    onRetryMessage: (String) -> Unit,
    onRefreshHub: (String, String, String) -> Unit,
    onUpdateTemplate: (String, UpdateWhatsAppTemplateRequest) -> Unit,
    onSaveReminderSettings: (ReminderSettings) -> Unit,
    onToggleConsent: (Farmer) -> Unit,
) {
    var subTab by remember { mutableIntStateOf(0) } // 0=Send, 1=Bulk, 2=History, 3=Templates, 4=Settings
    val canEditTemplates = role == UserRole.MASTER_ADMIN
    val tabLabels = listOf("Send", "Bulk", "History", "Templates", "Settings")

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(tabLabels.size) { idx ->
                val label = tabLabels[idx]
                FilterChip(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    label = { Text(label, maxLines = 1, fontWeight = if (subTab == idx) FontWeight.Bold else FontWeight.Medium) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("wa_subtab_${label.lowercase()}"),
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        when (subTab) {
            0 -> WhatsAppSendTab(
                uiState = uiState,
                onSendBill = onSendBill,
                onSendPayment = onSendPayment,
                onSendStatement = onSendStatement,
                onSendReminder = onSendReminder,
                onSendManual = onSendManual,
                onRefresh = { onRefreshHub(uiState.whatsAppTypeFilter, uiState.whatsAppStatusFilter, "") },
            )
            1 -> WhatsAppBulkTab(
                uiState = uiState,
                onSendBulk = onSendBulk,
            )
            2 -> WhatsAppHistoryTab(
                uiState = uiState,
                onRetry = onRetryMessage,
                onRefreshHub = onRefreshHub,
            )
            3 -> WhatsAppTemplatesTab(
                canEdit = canEditTemplates,
                templates = uiState.whatsAppTemplates,
                isLoading = uiState.isLoading,
                onUpdateTemplate = onUpdateTemplate,
            )
            4 -> WhatsAppSettingsAndConsentTab(
                canEdit = canEditTemplates,
                initial = uiState.reminderSettings,
                farmers = uiState.adminFarmers,
                onSave = onSaveReminderSettings,
                onToggleConsent = onToggleConsent,
            )
        }
    }
}

@Composable
private fun WhatsAppProviderBanner(
    provider: WhatsAppProviderStatus,
    onRefresh: () -> Unit,
) {
    val bg = if (provider.configured) StatusPaidBg else StatusPartialBg
    val fg = if (provider.configured) StatusPaidText else StatusPartialText
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) {
            Icon(
                imageVector = if (provider.configured) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = if (provider.configured) "WhatsApp configured" else "WhatsApp setup required",
                tint = fg,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (provider.configured) "Meta Cloud API Configured (${provider.apiVersion})" else "WhatsApp Cloud API Not Configured",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                )
                Text(
                    text = if (provider.configured) {
                        val webhookTxt = if (provider.webhookSignatureVerified) "HMAC webhook verified" else "Set WHATSAPP_APP_SECRET for signed webhooks"
                        val pdfTxt = if (provider.publicBaseUrlConfigured) "Signed PDF links active" else "Media upload only"
                        "$webhookTxt • $pdfTxt"
                    } else {
                        "Delivery is never simulated. Configure WHATSAPP_ACCESS_TOKEN and WHATSAPP_PHONE_NUMBER_ID in server environment variables."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = fg,
                )
            }
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.testTag("wa_refresh_status_button"),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh WhatsApp status", tint = fg)
            }
        }
    }
}

@Composable
private fun WhatsAppSendTab(
    uiState: MainUiState,
    onSendBill: (String) -> Unit,
    onSendPayment: (String) -> Unit,
    onSendStatement: (String, String, String, String?, String?) -> Unit,
    onSendReminder: (String) -> Unit,
    onSendManual: (String, String, String) -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val overview = uiState.whatsAppOverview
    var query by remember { mutableStateOf("") }
    var period by remember { mutableStateOf("Current Month") }
    var statementType by remember { mutableStateOf("monthly") }
    var fromDate by remember { mutableStateOf("") }
    var toDate by remember { mutableStateOf("") }
    var billIdInput by remember(uiState.lastCreatedBillId) { mutableStateOf(uiState.lastCreatedBillId ?: "") }
    var paymentIdInput by remember { mutableStateOf("") }
    var manualTargetFarmer by remember { mutableStateOf<Farmer?>(null) }

    val statementTypes = remember {
        listOf(
            "daily" to "Daily",
            "monthly" to "Monthly",
            "date_range" to "Date Range",
            "bill_wise" to "Bill-Wise",
            "payment_history" to "Payments",
        )
    }

    val filteredFarmers = remember(uiState.adminFarmers, query) {
        uiState.adminFarmers.filter {
            query.isBlank() ||
                it.fullName.contains(query, ignoreCase = true) ||
                it.mobileNumber.contains(query) ||
                it.farmerCode.contains(query, ignoreCase = true)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            WhatsAppProviderBanner(provider = overview.provider, onRefresh = onRefresh)
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryMetricCard(
                        title = "Bills",
                        value = overview.byType.bill.toString(),
                        icon = Icons.Rounded.Description,
                        accentColor = ForestGreen,
                        modifier = Modifier.weight(1f),
                    )
                    SummaryMetricCard(
                        title = "Payments",
                        value = overview.byType.payment.toString(),
                        icon = Icons.Rounded.ReceiptLong,
                        accentColor = ForestGreen,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryMetricCard(
                        title = "Statements",
                        value = overview.byType.statement.toString(),
                        icon = Icons.Rounded.PictureAsPdf,
                        accentColor = StatusInfoText,
                        iconBgColor = StatusInfoBg,
                        modifier = Modifier.weight(1f),
                    )
                    SummaryMetricCard(
                        title = "Failed",
                        value = overview.byStatus.failed.toString(),
                        icon = Icons.Rounded.ErrorOutline,
                        accentColor = StatusDueText,
                        iconBgColor = StatusDueBg,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Send Bill PDF", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = billIdInput,
                        onValueChange = { billIdInput = it },
                        label = { Text("Bill ID (UUID)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("wa_bill_id_input"),
                    )
                    Button(
                        onClick = { onSendBill(billIdInput.trim()) },
                        enabled = billIdInput.isNotBlank() && !uiState.isLoading,
                        colors = agroPrimaryButtonColors(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wa_send_bill_button"),
                    ) {
                        Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send Bill PDF on WhatsApp")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Send Payment Receipt PDF", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = paymentIdInput,
                        onValueChange = { paymentIdInput = it },
                        label = { Text("Payment ID (UUID)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("wa_payment_id_input"),
                    )
                    OutlinedButton(
                        onClick = { onSendPayment(paymentIdInput.trim()) },
                        enabled = paymentIdInput.isNotBlank() && !uiState.isLoading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wa_send_payment_button"),
                    ) {
                        Icon(Icons.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send Payment Receipt PDF")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Account Statement Options", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(statementTypes) { (key, label) ->
                            FilterChip(
                                selected = statementType == key,
                                onClick = { statementType = key },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("wa_stmt_type_$key"),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = period,
                        onValueChange = { period = it },
                        label = { Text("Statement Period Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (statementType == "date_range") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = fromDate,
                                onValueChange = { fromDate = it },
                                label = { Text("From (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = toDate,
                                onValueChange = { toDate = it },
                                label = { Text("To (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search farmer name, mobile, or ID...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search farmers") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("wa_farmer_search_input"),
                    )
                }
            }
        }

        if (filteredFarmers.isEmpty()) {
            item {
                AgroEmptyState(
                    icon = Icons.Rounded.Chat,
                    title = "No Matching Farmers",
                    body = "Registered farmers will appear here to send statements, payment reminders, manual messages, and print PDFs.",
                )
            }
        } else {
            items(filteredFarmers, key = { it.id }) { farmer ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(farmer.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    "${farmer.farmerCode} • ${farmer.mobileNumber}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    CurrencyFormatter.formatInr(farmer.outstandingBalance),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (farmer.outstandingBalance > 0) agroDebitInk() else ForestGreen,
                                    fontWeight = FontWeight.Bold,
                                )
                                StatusBadge(
                                    label = if (farmer.whatsappConsent) "Opted In" else "Opted Out",
                                    textColor = if (farmer.whatsappConsent) StatusPaidText else StatusDueText,
                                    backgroundColor = if (farmer.whatsappConsent) StatusPaidBg else StatusDueBg,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { PdfExporter.exportAndShareLedgerPdf(context, farmer, emptyList(), periodLabel = period) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = "Share PDF", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("PDF", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { PdfExporter.printLedgerStatementPdf(context, farmer, emptyList(), periodLabel = period) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.Print, contentDescription = "Print statement", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Print", maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    onSendStatement(
                                        farmer.id,
                                        period,
                                        statementType,
                                        fromDate.ifBlank { null },
                                        toDate.ifBlank { null },
                                    )
                                },
                                enabled = farmer.whatsappConsent && !uiState.isLoading,
                                colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                modifier = Modifier.weight(1.25f).heightIn(min = 48.dp),
                            ) {
                                Text("Statement", maxLines = 1)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { manualTargetFarmer = farmer },
                                enabled = farmer.whatsappConsent && !uiState.isLoading,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("wa_manual_msg_${farmer.id}"),
                            ) {
                                Icon(Icons.Rounded.Message, contentDescription = "Send custom message", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Message", maxLines = 1)
                            }
                            Button(
                                onClick = { onSendReminder(farmer.id) },
                                enabled = farmer.whatsappConsent && farmer.outstandingBalance > 0 && !uiState.isLoading,
                                colors = agroPrimaryButtonColors(),
                                modifier = Modifier.weight(1.3f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.NotificationsActive, contentDescription = "Send payment reminder", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Reminder", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    manualTargetFarmer?.let { target ->
        ManualWhatsAppDialog(
            farmer = target,
            onDismiss = { manualTargetFarmer = null },
            onConfirm = { text ->
                onSendManual(target.id, text, "manual_custom")
                manualTargetFarmer = null
            },
        )
    }
}

@Composable
private fun ManualWhatsAppDialog(
    farmer: Farmer,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var message by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send WhatsApp to ${farmer.fullName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Uses approved template 'manual_custom' via Meta Cloud API. Recipient: ${farmer.mobileNumber}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text("Message Text") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("wa_manual_dialog_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(message.trim()) },
                enabled = message.isNotBlank(),
                colors = agroPrimaryButtonColors(),
                modifier = Modifier.testTag("wa_manual_dialog_send"),
            ) {
                Text("Send")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun WhatsAppBulkTab(
    uiState: MainUiState,
    onSendBulk: (SendWhatsAppBulkRequest, (SendWhatsAppBulkResponse) -> Unit) -> Unit,
) {
    var group by remember { mutableStateOf("all_opted_in") }
    var groupValue by remember { mutableStateOf("") }
    var templateKey by remember { mutableStateOf("bulk_notice") }
    var message by remember { mutableStateOf("") }
    var showConfirm by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<SendWhatsAppBulkResponse?>(null) }

    val groups = remember {
        listOf(
            "all_opted_in" to "All Opted-In",
            "pending_credit" to "Pending Credit",
            "overdue" to "Overdue",
            "village" to "Village",
            "district" to "District",
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Groups, contentDescription = null, tint = ForestGreen)
                        Text("Bulk Send to Authorized Farmers", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "Only farmers with active WhatsApp opt-in consent will receive bulk messages. Opted-out accounts are automatically skipped.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(groups) { (key, label) ->
                            FilterChip(
                                selected = group == key,
                                onClick = { group = key },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("wa_bulk_group_$key"),
                            )
                        }
                    }
                    if (group == "village" || group == "district") {
                        OutlinedTextField(
                            value = groupValue,
                            onValueChange = { groupValue = it },
                            label = { Text(if (group == "village") "Village Name" else "District Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("wa_bulk_group_value"),
                        )
                    }
                    val enabledTemplates = remember(uiState.whatsAppTemplates) {
                        uiState.whatsAppTemplates.filter { it.isEnabled }.ifEmpty {
                            listOf(WhatsAppTemplateConfig(templateKey = "bulk_notice", displayName = "Bulk Notice"))
                        }
                    }
                    Text("Template", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(enabledTemplates, key = { it.templateKey }) { tpl ->
                            FilterChip(
                                selected = templateKey == tpl.templateKey,
                                onClick = { templateKey = tpl.templateKey },
                                label = { Text(tpl.displayName.ifBlank { tpl.templateKey }, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = { Text("Announcement / Notice Message") },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth().testTag("wa_bulk_message_input"),
                    )
                    Button(
                        onClick = { showConfirm = true },
                        enabled = message.isNotBlank() && ((group != "village" && group != "district") || groupValue.isNotBlank()) && !uiState.isLoading,
                        colors = agroPrimaryButtonColors(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("wa_bulk_send_button"),
                    ) {
                        Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Review & Send Bulk Message")
                    }
                }
            }
        }

        lastResult?.let { res ->
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = StatusInfoBg),
                    border = BorderStroke(1.dp, StatusInfoText.copy(alpha = 0.35f)),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Last Bulk Delivery Summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = StatusInfoText)
                        Text(
                            "Target: ${res.targetCount} • Sent: ${res.sentCount} • Failed: ${res.failedCount} • Skipped: ${res.skippedCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusInfoText,
                        )
                    }
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Confirm Bulk WhatsApp Send") },
            text = {
                Text("Send template '$templateKey' to group '${group.replace('_', ' ')}'${if (groupValue.isNotBlank()) " ($groupValue)" else ""}?\n\nMessage:\n${message.trim()}")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        onSendBulk(
                            SendWhatsAppBulkRequest(
                                group = group,
                                groupValue = groupValue.trim(),
                                message = message.trim(),
                                templateKey = templateKey,
                            ),
                        ) { res ->
                            lastResult = res
                        }
                    },
                    colors = agroPrimaryButtonColors(),
                    modifier = Modifier.testTag("wa_bulk_confirm_button"),
                ) {
                    Text("Send Now")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun WhatsAppHistoryTab(
    uiState: MainUiState,
    onRetry: (String) -> Unit,
    onRefreshHub: (String, String, String) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val typeFilters = remember {
        listOf("all" to "All", "bill" to "Bill", "payment" to "Payment", "statement" to "Statement", "reminder" to "Reminder", "custom" to "Custom", "bulk" to "Bulk")
    }
    val statusFilters = remember {
        listOf("all" to "Any Status", "failed" to "Failed", "sent" to "Sent", "delivered" to "Delivered", "read" to "Read")
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search farmer or mobile...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search history") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { onRefreshHub(uiState.whatsAppTypeFilter, uiState.whatsAppStatusFilter, search) },
                modifier = Modifier.testTag("wa_history_refresh_button"),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh history")
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(typeFilters) { (key, label) ->
                FilterChip(
                    selected = uiState.whatsAppTypeFilter == key,
                    onClick = { onRefreshHub(key, uiState.whatsAppStatusFilter, search) },
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(statusFilters) { (key, label) ->
                FilterChip(
                    selected = uiState.whatsAppStatusFilter == key,
                    onClick = { onRefreshHub(uiState.whatsAppTypeFilter, key, search) },
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        val messages = uiState.whatsappMessages
        if (messages.isEmpty()) {
            AgroEmptyState(
                icon = Icons.Rounded.History,
                title = "No Messages Found",
                body = "WhatsApp bill PDFs, payment receipts, statements, reminders, and bulk messages appear here with real provider statuses.",
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(messages, key = { it.id }) { msg ->
                    WhatsAppLogCard(msg = msg, onRetry = onRetry)
                }
            }
        }
    }
}

@Composable
private fun WhatsAppLogCard(
    msg: WhatsAppMessageLog,
    onRetry: (String) -> Unit,
) {
    val (fg, bg) = when (msg.status.lowercase()) {
        "delivered", "read", "sent" -> StatusPaidText to StatusPaidBg
        "failed" -> StatusDueText to StatusDueBg
        "skipped_opt_out", "skipped_quiet_hours", "skipped_not_configured" -> StatusPartialText to StatusPartialBg
        else -> StatusInfoText to StatusInfoBg
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${msg.messageType.uppercase()} • ${msg.farmerName.ifBlank { msg.recipientMobile }}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "${msg.recipientMobile} • ${CurrencyFormatter.formatDateShort(msg.sentAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusBadge(msg.status.replace('_', ' ').uppercase(), fg, bg)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                if (msg.templateName.isNotBlank()) {
                    StatusBadge(msg.templateName, StatusInfoText, StatusInfoBg)
                }
                if (msg.pdfAttached) {
                    StatusBadge(msg.pdfFilename?.ifBlank { "PDF" } ?: "PDF", StatusPaidText, StatusPaidBg)
                }
                if (!msg.statementType.isNullOrBlank()) {
                    StatusBadge(msg.statementType.replace('_', ' '), StatusInfoText, StatusInfoBg)
                }
                if (!msg.deliveryStage.isNullOrBlank()) {
                    StatusBadge(msg.deliveryStage.replace('_', ' '), StatusPartialText, StatusPartialBg)
                }
            }
            if (!msg.providerMessageId.isNullOrBlank()) {
                Text(
                    "Meta ID: ${msg.providerMessageId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!msg.errorMessage.isNullOrBlank()) {
                val errPrefix = if (!msg.errorCode.isNullOrBlank()) "[${msg.errorCode}] " else ""
                Text("$errPrefix${msg.errorMessage}", style = MaterialTheme.typography.bodySmall, color = agroDebitInk())
            }
            if (msg.status.equals("failed", ignoreCase = true)) {
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { onRetry(msg.id) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("wa_retry_${msg.id}"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Retry delivery", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Retry Delivery")
                }
            }
        }
    }
}

@Composable
private fun WhatsAppTemplatesTab(
    canEdit: Boolean,
    templates: List<WhatsAppTemplateConfig>,
    isLoading: Boolean,
    onUpdateTemplate: (String, UpdateWhatsAppTemplateRequest) -> Unit,
) {
    var editing by remember { mutableStateOf<WhatsAppTemplateConfig?>(null) }

    if (templates.isEmpty()) {
        AgroEmptyState(
            icon = Icons.Rounded.Description,
            title = "No Templates Loaded",
            body = "Initialize your configured database to create the WhatsApp tables and seed the 10 approved Meta WhatsApp template slots.",
        )
        return
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!canEdit) {
            item {
                Text(
                    "Read-only view. Only Master Admin can update WhatsApp template mappings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(templates, key = { it.templateKey }) { tpl ->
            val (fg, bg) = when (tpl.approvalStatus.lowercase()) {
                "approved" -> StatusPaidText to StatusPaidBg
                "rejected" -> StatusDueText to StatusDueBg
                "pending" -> StatusPartialText to StatusPartialBg
                else -> StatusInfoText to StatusInfoBg
            }
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tpl.displayName.ifBlank { tpl.templateKey }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${tpl.metaTemplateName} • ${tpl.languageCode.uppercase()} • ${tpl.headerType.uppercase()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusBadge(tpl.approvalStatus.uppercase(), fg, bg)
                    }
                    if (tpl.bodyPreview.isNotBlank()) {
                        Text(tpl.bodyPreview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (tpl.isEnabled) "Enabled" else "Disabled",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tpl.isEnabled) ForestGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (canEdit) {
                            OutlinedButton(
                                onClick = { editing = tpl },
                                enabled = !isLoading,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("wa_edit_tpl_${tpl.templateKey}"),
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit template", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Edit")
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { tpl ->
        EditTemplateDialog(
            template = tpl,
            onDismiss = { editing = null },
            onSave = { req ->
                onUpdateTemplate(tpl.templateKey, req)
                editing = null
            },
        )
    }
}

@Composable
private fun EditTemplateDialog(
    template: WhatsAppTemplateConfig,
    onDismiss: () -> Unit,
    onSave: (UpdateWhatsAppTemplateRequest) -> Unit,
) {
    var metaName by remember(template) { mutableStateOf(template.metaTemplateName) }
    var lang by remember(template) { mutableStateOf(template.languageCode) }
    var headerType by remember(template) { mutableStateOf(template.headerType) }
    var approval by remember(template) { mutableStateOf(template.approvalStatus) }
    var enabled by remember(template) { mutableStateOf(template.isEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${template.displayName.ifBlank { template.templateKey }}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = metaName,
                    onValueChange = { metaName = it },
                    label = { Text("Meta Template Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("en", "ta").forEach { code ->
                        FilterChip(
                            selected = lang == code,
                            onClick = { lang = code },
                            label = { Text(code.uppercase()) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    listOf("none", "document").forEach { h ->
                        FilterChip(
                            selected = headerType == h,
                            onClick = { headerType = h },
                            label = { Text(h.replaceFirstChar { it.uppercase() }) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("draft", "pending", "approved", "rejected")) { status ->
                        FilterChip(
                            selected = approval == status,
                            onClick = { approval = status },
                            label = { Text(status.replaceFirstChar { it.uppercase() }) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Enabled", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        UpdateWhatsAppTemplateRequest(
                            metaTemplateName = metaName.trim(),
                            languageCode = lang,
                            approvalStatus = approval,
                            headerType = headerType,
                            category = template.category,
                            isEnabled = enabled,
                        ),
                    )
                },
                enabled = metaName.isNotBlank(),
                colors = agroPrimaryButtonColors(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun WhatsAppSettingsAndConsentTab(
    canEdit: Boolean,
    initial: ReminderSettings,
    farmers: List<Farmer>,
    onSave: (ReminderSettings) -> Unit,
    onToggleConsent: (Farmer) -> Unit,
) {
    var innerTab by remember { mutableIntStateOf(0) } // 0=Reminders, 1=Consent

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf("Reminders", "Consent").forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = innerTab == idx,
                    onClick = { innerTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, 2),
                    modifier = Modifier.testTag("wa_settings_inner_${label.lowercase()}"),
                ) {
                    Text(label, maxLines = 1)
                }
            }
        }
        if (innerTab == 0) {
            WhatsAppReminderSettingsTab(canEdit, initial, onSave)
        } else {
            WhatsAppConsentTab(farmers, onToggleConsent)
        }
    }
}

@Composable
private fun WhatsAppReminderSettingsTab(
    canEdit: Boolean,
    initial: ReminderSettings,
    onSave: (ReminderSettings) -> Unit,
) {
    var enabled by remember(initial) { mutableStateOf(initial.enabled) }
    var freq by remember(initial) { mutableStateOf(initial.frequencyDays.toString()) }
    var dueDate by remember(initial) { mutableStateOf(initial.dueDate ?: "") }
    var minAmt by remember(initial) { mutableStateOf(initial.minOutstandingAmount.toString()) }
    var template by remember(initial) { mutableStateOf(initial.messageTemplate) }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Payment Reminders", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("Skips ₹0 accounts, duplicates, quiet hours (IST) & opted-out farmers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = enabled, onCheckedChange = { enabled = it }, enabled = canEdit)
                }
            }
        }
        item {
            OutlinedTextField(
                freq,
                { freq = it.filter { c -> c.isDigit() } },
                label = { Text("Reminder Frequency (Days)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                enabled = canEdit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            OutlinedTextField(
                dueDate,
                { dueDate = it },
                label = { Text("Default Due Date (YYYY-MM-DD)") },
                enabled = canEdit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            OutlinedTextField(
                minAmt,
                { minAmt = it },
                label = { Text("Minimum Outstanding Amount (₹)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                enabled = canEdit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            OutlinedTextField(
                template,
                { template = it },
                label = { Text("Reminder Message Template") },
                minLines = 4,
                enabled = canEdit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (canEdit) {
            item {
                Button(
                    onClick = {
                        onSave(
                            ReminderSettings(
                                enabled = enabled,
                                frequencyDays = (freq.toIntOrNull() ?: 7).coerceIn(1, 90),
                                dueDate = dueDate.ifBlank { null },
                                minOutstandingAmount = (minAmt.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                                messageTemplate = template.trim(),
                            ),
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("save_reminder_settings_button"),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Reminder Settings")
                }
            }
        }
    }
}

@Composable
private fun WhatsAppConsentTab(
    farmers: List<Farmer>,
    onToggleConsent: (Farmer) -> Unit,
) {
    if (farmers.isEmpty()) {
        AgroEmptyState(Icons.Rounded.Chat, "No Farmers Found", "Farmer WhatsApp opt-in and opt-out preferences are managed here.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(farmers, key = { it.id }) { farmer ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(farmer.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("${farmer.farmerCode} • ${farmer.mobileNumber}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = farmer.whatsappConsent, onCheckedChange = { onToggleConsent(farmer) })
                }
            }
        }
    }
}
