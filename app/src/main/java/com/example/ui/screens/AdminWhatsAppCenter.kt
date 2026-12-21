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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.example.data.model.UserRole
import com.example.data.model.WhatsAppMessageLog
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter
import com.example.util.PdfExporter

@Composable
fun AdminWhatsAppCenterPane(
    role: UserRole,
    uiState: MainUiState,
    onSendBill: (String) -> Unit,
    onSendStatement: (String, String) -> Unit,
    onSendReminder: (String) -> Unit,
    onRetryMessage: (String) -> Unit,
    onSaveReminderSettings: (ReminderSettings) -> Unit,
    onToggleConsent: (Farmer) -> Unit,
) {
    var subTab by remember { mutableIntStateOf(0) } // 0=Send, 1=History, 2=Reminders, 3=Consent

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(modifier = Modifier.height(10.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val labels = listOf("Send", "History", "Reminders", "Consent")
            labels.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, labels.size),
                    modifier = Modifier.testTag("wa_subtab_${label.lowercase()}"),
                ) {
                    Text(label, maxLines = 1)
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        when (subTab) {
            0 -> WhatsAppSendTab(uiState, onSendBill, onSendStatement, onSendReminder)
            1 -> WhatsAppHistoryTab(uiState.whatsappMessages, onRetryMessage)
            2 -> WhatsAppReminderSettingsTab(role == UserRole.MASTER_ADMIN, uiState.reminderSettings, onSaveReminderSettings)
            3 -> WhatsAppConsentTab(uiState.adminFarmers, onToggleConsent)
        }
    }
}

@Composable
private fun WhatsAppSendTab(
    uiState: MainUiState,
    onSendBill: (String) -> Unit,
    onSendStatement: (String, String) -> Unit,
    onSendReminder: (String) -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var period by remember { mutableStateOf("Current Month") }
    var billIdInput by remember { mutableStateOf(uiState.lastCreatedBillId ?: "") }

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
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Send Bill on WhatsApp", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = billIdInput,
                        onValueChange = { billIdInput = it },
                        label = { Text("Bill ID (UUID)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onSendBill(billIdInput.trim()) },
                        enabled = billIdInput.isNotBlank() && !uiState.isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                        modifier = Modifier.fillMaxWidth().testTag("wa_send_bill_button"),
                    ) {
                        Icon(Icons.Rounded.Send, null, Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send Bill PDF on WhatsApp")
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = period,
                onValueChange = { period = it },
                label = { Text("Statement Period Label") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search farmer name, mobile, or ID...") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (filteredFarmers.isEmpty()) {
            item {
                AgroEmptyState(
                    icon = Icons.Rounded.Chat,
                    title = "No Matching Farmers",
                    body = "Registered farmers will appear here to send statements, payment reminders, and print PDFs.",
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
                                Text("${farmer.farmerCode} • ${farmer.mobileNumber}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(CurrencyFormatter.formatInr(farmer.outstandingBalance), style = MaterialTheme.typography.titleSmall, color = if (farmer.outstandingBalance > 0) DebitRed else ForestGreen, fontWeight = FontWeight.Bold)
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
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("PDF", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { PdfExporter.printLedgerStatementPdf(context, farmer, emptyList(), periodLabel = period) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Print, null, Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Print", maxLines = 1)
                            }
                            Button(
                                onClick = { onSendStatement(farmer.id, period) },
                                enabled = farmer.whatsappConsent,
                                colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                modifier = Modifier.weight(1.2f),
                            ) { Text("Statement", maxLines = 1) }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = { onSendReminder(farmer.id) },
                            enabled = farmer.whatsappConsent && farmer.outstandingBalance > 0,
                            colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send Payment Reminder")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WhatsAppHistoryTab(
    messages: List<WhatsAppMessageLog>,
    onRetry: (String) -> Unit,
) {
    if (messages.isEmpty()) {
        AgroEmptyState(
            icon = Icons.Rounded.History,
            title = "No Messages Sent Yet",
            body = "WhatsApp bill deliveries, account statements, and payment reminders will appear here with real delivery statuses.",
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(messages, key = { it.id }) { msg ->
            val (fg, bg) = when (msg.status.lowercase()) {
                "delivered", "read", "sent" -> StatusPaidText to StatusPaidBg
                "failed" -> StatusDueText to StatusDueBg
                "skipped_opt_out" -> StatusPartialText to StatusPartialBg
                else -> StatusInfoText to StatusInfoBg
            }
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${msg.messageType.uppercase()} • ${msg.farmerName.ifBlank { msg.recipientMobile }}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("${msg.recipientMobile} • ${CurrencyFormatter.formatDateShort(msg.sentAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusBadge(msg.status.replace('_', ' ').uppercase(), fg, bg)
                    }
                    if (!msg.errorMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(msg.errorMessage, style = MaterialTheme.typography.bodySmall, color = StatusDueText)
                    }
                    if (msg.status.equals("failed", ignoreCase = true)) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = { onRetry(msg.id) }) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry Delivery")
                        }
                    }
                }
            }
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
                        Text("Skips ₹0 accounts, duplicates & opted-out farmers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = enabled, onCheckedChange = { enabled = it }, enabled = canEdit)
                }
            }
        }
        item {
            OutlinedTextField(freq, { freq = it.filter { c -> c.isDigit() } }, label = { Text("Reminder Frequency (Days)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = canEdit, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(dueDate, { dueDate = it }, label = { Text("Default Due Date (YYYY-MM-DD)") }, enabled = canEdit, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(minAmt, { minAmt = it }, label = { Text("Minimum Outstanding Amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = canEdit, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(template, { template = it }, label = { Text("Reminder Message Template") }, minLines = 4, enabled = canEdit, modifier = Modifier.fillMaxWidth())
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
