package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.CreditCollectionDashboardResponse
import com.example.data.model.CreditExecutionLog
import com.example.data.model.CreditReminderScheduleRow
import com.example.data.model.CreditReminderSettings
import com.example.data.model.CreditStageConfig
import com.example.data.model.PendingCreditBillRow
import com.example.data.model.UpdateCreditStageRequest
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.util.CurrencyFormatter

private enum class CreditHubSubTab(val label: String) {
    COLLECTION("Collection"),
    RULES("Rules"),
    HISTORY("History"),
    FAILED("Failed"),
}

@Composable
fun AdminCreditCollectionPane(
    isMasterAdmin: Boolean,
    canPauseFarmers: Boolean,
    dashboard: CreditCollectionDashboardResponse,
    onRefresh: (String) -> Unit,
    onUpdateStage: (String, UpdateCreditStageRequest) -> Unit,
    onSaveQuietHours: (CreditReminderSettings) -> Unit,
    onToggleFarmerPause: (String, Boolean, String) -> Unit,
    onRunScheduler: (Boolean) -> Unit,
    onRetrySchedule: (String) -> Unit,
) {
    var subTab by remember { mutableStateOf(CreditHubSubTab.COLLECTION) }
    var searchQuery by remember { mutableStateOf("") }
    var agingFilter by remember { mutableStateOf("all") }
    var pauseTarget by remember { mutableStateOf<PendingCreditBillRow?>(null) }

    val filteredBills = remember(dashboard.pendingBills, searchQuery, agingFilter) {
        dashboard.pendingBills.filter { b ->
            val bucketOk = agingFilter == "all" || b.agingBucket == agingFilter
            val q = searchQuery.trim().lowercase()
            val queryOk = q.isBlank() || listOf(
                b.farmerName, b.farmerCode, b.mobileNumber, b.village, b.district, b.billNumber,
            ).any { it.lowercase().contains(q) }
            bucketOk && queryOk
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            CreditHubSubTab.entries.forEach { tab ->
                val label = if (tab == CreditHubSubTab.FAILED && dashboard.failedSchedules.isNotEmpty()) {
                    "${tab.label} (${dashboard.failedSchedules.size})"
                } else {
                    tab.label
                }
                FilterChip(
                    selected = subTab == tab,
                    onClick = { subTab = tab },
                    label = { Text(label, fontWeight = if (subTab == tab) FontWeight.Bold else FontWeight.Normal) },
                    modifier = Modifier.testTag("credit_hub_tab_${tab.name.lowercase()}"),
                )
            }
        }

        when (subTab) {
            CreditHubSubTab.COLLECTION -> LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        SummaryMetricCard(
                            title = "Total Outstanding",
                            value = CurrencyFormatter.formatInr(dashboard.totalOutstandingCredit),
                            icon = Icons.Rounded.AccountBalanceWallet,
                            accentColor = DebitRed,
                            subtitle = "${dashboard.farmersWithPendingCount} farmers pending",
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricCard(
                            title = "Total Overdue",
                            value = CurrencyFormatter.formatInr(dashboard.totalOverdueCredit),
                            icon = Icons.Rounded.WarningAmber,
                            accentColor = StatusDueText,
                            iconBgColor = StatusDueBg,
                            subtitle = "As of ${dashboard.todayIst.ifBlank { "Today IST" }}",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        SummaryMetricCard(
                            title = "7d / 15d / 30d+",
                            value = "${dashboard.farmersOverdue7Count} / ${dashboard.farmersOverdue15Count} / ${dashboard.farmersOverdue30Count}",
                            icon = Icons.Rounded.Group,
                            accentColor = StatusPartialText,
                            iconBgColor = StatusPartialBg,
                            subtitle = "Overdue farmers",
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricCard(
                            title = "This Month Paid",
                            value = CurrencyFormatter.formatInr(dashboard.collectionThisMonth),
                            icon = Icons.Rounded.Payments,
                            accentColor = ForestGreen,
                            iconBgColor = StatusPaidBg,
                            subtitle = "Confirmed collections",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (dashboard.quietHoursActive) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StatusInfoBg,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(12.dp),
                            ) {
                                Icon(Icons.Rounded.NotificationsPaused, "Quiet hours active", tint = StatusInfoText)
                                Text(
                                    "Quiet hours active (${dashboard.settings.quietHoursStart}:00–${dashboard.settings.quietHoursEnd}:00 IST). Automated sends pause until morning.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusInfoText,
                                )
                            }
                        }
                    }
                }
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Name, mobile, village, district, bill #") },
                            leadingIcon = { Icon(Icons.Rounded.Search, "Search pending bills") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("credit_collection_search"),
                        )
                        OutlinedButton(
                            onClick = { onRefresh(searchQuery) },
                            modifier = Modifier.testTag("credit_collection_refresh"),
                        ) {
                            Icon(Icons.Rounded.Refresh, "Refresh credit collection", Modifier.size(18.dp))
                        }
                    }
                }
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        listOf(
                            "all" to "All",
                            "upcoming" to "Upcoming",
                            "1-6" to "1–6d",
                            "7-14" to "7–14d",
                            "15-29" to "15–29d",
                            "30+" to "30+d",
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = agingFilter == key,
                                onClick = { agingFilter = key },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                if (filteredBills.isEmpty()) {
                    item {
                        AgroEmptyState(
                            icon = Icons.Rounded.AccountBalanceWallet,
                            title = "No Pending Credit Bills",
                            body = "All matching farmer bills are settled or no unpaid bills exist.",
                        )
                    }
                } else {
                    items(filteredBills, key = { it.billId }) { bill ->
                        PendingCreditBillCard(
                            bill = bill,
                            canPauseFarmers = canPauseFarmers,
                            onPauseClick = {
                                if (bill.remindersPaused) {
                                    onToggleFarmerPause(bill.farmerId, false, "")
                                } else {
                                    pauseTarget = bill
                                }
                            },
                        )
                    }
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }

            CreditHubSubTab.RULES -> CreditRulesTab(
                isMasterAdmin = isMasterAdmin,
                settings = dashboard.settings,
                stages = dashboard.stages,
                onUpdateStage = onUpdateStage,
                onSaveQuietHours = onSaveQuietHours,
                onRunScheduler = onRunScheduler,
            )

            CreditHubSubTab.HISTORY -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        "Scheduler Execution Logs",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (dashboard.executionLogs.isEmpty()) {
                    item {
                        Text(
                            "No scheduler runs recorded yet. Automated checks run every 15 minutes in Asia/Kolkata.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(dashboard.executionLogs.take(10), key = { it.id.ifBlank { it.executedAt } }) { log ->
                        ExecutionLogCard(log)
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Recent Bill Reminder History",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (dashboard.recentSchedules.isEmpty()) {
                    item {
                        AgroEmptyState(
                            icon = Icons.Rounded.History,
                            title = "No Reminder History Yet",
                            body = "Once bills with credit balances are created and the scheduler runs, every attempt appears here.",
                        )
                    }
                } else {
                    items(dashboard.recentSchedules, key = { it.id }) { row ->
                        ScheduleHistoryCard(row = row, canRetry = false, onRetry = {})
                    }
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }

            CreditHubSubTab.FAILED -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (dashboard.failedSchedules.isEmpty()) {
                    item {
                        AgroEmptyState(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "No Failed Reminders",
                            body = "All processed credit reminder deliveries completed without errors.",
                        )
                    }
                } else {
                    items(dashboard.failedSchedules, key = { it.id }) { row ->
                        ScheduleHistoryCard(
                            row = row,
                            canRetry = isMasterAdmin,
                            onRetry = { onRetrySchedule(row.id) },
                        )
                    }
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    pauseTarget?.let { target ->
        var reason by remember(target) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pauseTarget = null },
            title = { Text("Pause Credit Reminders") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Pause automated payment reminders for ${target.farmerName} (${target.mobileNumber})?",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onToggleFarmerPause(target.farmerId, true, reason.trim())
                        pauseTarget = null
                    },
                    colors = agroPrimaryButtonColors(),
                ) { Text("Pause") }
            },
            dismissButton = {
                TextButton(onClick = { pauseTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PendingCreditBillCard(
    bill: PendingCreditBillRow,
    canPauseFarmers: Boolean,
    onPauseClick: () -> Unit,
) {
    val overdue = bill.daysOverdue > 0
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(bill.farmerName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${bill.mobileNumber} • ${listOf(bill.village, bill.district).filter { it.isNotBlank() }.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Bill #${bill.billNumber} • Due ${bill.dueDate}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        CurrencyFormatter.formatInr(bill.dueAmount),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (overdue) agroDebitInk() else ForestGreen,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    StatusBadge(
                        label = when {
                            bill.daysOverdue >= 30 -> "${bill.daysOverdue}d Overdue"
                            bill.daysOverdue > 0 -> "${bill.daysOverdue}d Overdue"
                            bill.daysOverdue == 0 -> "Due Today"
                            else -> "In ${-bill.daysOverdue}d"
                        },
                        textColor = when {
                            bill.daysOverdue >= 15 -> StatusDueText
                            bill.daysOverdue > 0 -> StatusPartialText
                            else -> StatusPaidText
                        },
                        backgroundColor = when {
                            bill.daysOverdue >= 15 -> StatusDueBg
                            bill.daysOverdue > 0 -> StatusPartialBg
                            else -> StatusPaidBg
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(
                        label = if (bill.preferredLanguage == "ta") "தமிழ்" else "EN",
                        textColor = StatusInfoText,
                        backgroundColor = StatusInfoBg,
                    )
                    if (bill.remindersPaused) {
                        StatusBadge(
                            label = "Paused",
                            textColor = StatusPartialText,
                            backgroundColor = StatusPartialBg,
                        )
                    }
                }
                if (canPauseFarmers) {
                    OutlinedButton(
                        onClick = onPauseClick,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("toggle_pause_farmer_${bill.farmerId}"),
                    ) {
                        Text(if (bill.remindersPaused) "Resume Reminders" else "Pause Reminders")
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditRulesTab(
    isMasterAdmin: Boolean,
    settings: CreditReminderSettings,
    stages: List<CreditStageConfig>,
    onUpdateStage: (String, UpdateCreditStageRequest) -> Unit,
    onSaveQuietHours: (CreditReminderSettings) -> Unit,
    onRunScheduler: (Boolean) -> Unit,
) {
    var autoEnabled by remember(settings) { mutableStateOf(settings.autoSchedulerEnabled) }
    var quietStart by remember(settings) { mutableStateOf(settings.quietHoursStart.toString()) }
    var quietEnd by remember(settings) { mutableStateOf(settings.quietHoursEnd.toString()) }
    var defaultDueDays by remember(settings) { mutableStateOf(settings.defaultDueDays.toString()) }
    var maxPerWeek by remember(settings) { mutableStateOf(settings.maxRemindersPerWeek.toString()) }
    var minHours by remember(settings) { mutableStateOf(settings.minHoursBetweenReminders.toString()) }
    var forceIgnoreQuiet by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Schedule, "Quiet hours and scheduler", tint = ForestGreen)
                        Text("Scheduler & Quiet Hours (Asia/Kolkata)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Automatic 15-min backend scheduler", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = autoEnabled, onCheckedChange = { autoEnabled = it }, enabled = isMasterAdmin)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = quietStart,
                            onValueChange = { quietStart = it.filter(Char::isDigit).take(2) },
                            label = { Text("Quiet Start (0–23)") },
                            enabled = isMasterAdmin,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = quietEnd,
                            onValueChange = { quietEnd = it.filter(Char::isDigit).take(2) },
                            label = { Text("Quiet End (0–23)") },
                            enabled = isMasterAdmin,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = defaultDueDays,
                            onValueChange = { defaultDueDays = it.filter(Char::isDigit).take(3) },
                            label = { Text("Default Due Days") },
                            enabled = isMasterAdmin,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = maxPerWeek,
                            onValueChange = { maxPerWeek = it.filter(Char::isDigit).take(2) },
                            label = { Text("Max / Week") },
                            enabled = isMasterAdmin,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = minHours,
                            onValueChange = { minHours = it.filter(Char::isDigit).take(3) },
                            label = { Text("Min Gap (h)") },
                            enabled = isMasterAdmin,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!settings.lastRunAt.isNullOrBlank()) {
                        Text(
                            "Last run: ${settings.lastRunAt}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isMasterAdmin) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    onSaveQuietHours(
                                        settings.copy(
                                            autoSchedulerEnabled = autoEnabled,
                                            quietHoursStart = quietStart.toIntOrNull()?.coerceIn(0, 23) ?: 21,
                                            quietHoursEnd = quietEnd.toIntOrNull()?.coerceIn(0, 23) ?: 8,
                                            defaultDueDays = defaultDueDays.toIntOrNull()?.coerceIn(1, 365) ?: 30,
                                            maxRemindersPerWeek = maxPerWeek.toIntOrNull()?.coerceIn(1, 14) ?: 3,
                                            minHoursBetweenReminders = minHours.toIntOrNull()?.coerceIn(0, 168) ?: 24,
                                        ),
                                    )
                                },
                                colors = agroPrimaryButtonColors(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_quiet_hours_button"),
                            ) {
                                Text("Save Settings")
                            }
                        }
                        HorizontalDivider()
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Force override quiet hours", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = forceIgnoreQuiet, onCheckedChange = { forceIgnoreQuiet = it })
                        }
                        OutlinedButton(
                            onClick = { onRunScheduler(forceIgnoreQuiet) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("run_credit_scheduler_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, "Run scheduler now", Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Run Scheduler Now")
                        }
                    }
                }
            }
        }

        item {
            Text(
                "6-Stage Reminder Schedule",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }

        items(stages, key = { it.stageKey }) { st ->
            StageConfigCard(stage = st, editable = isMasterAdmin, onSave = { req -> onUpdateStage(st.stageKey, req) })
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun StageConfigCard(
    stage: CreditStageConfig,
    editable: Boolean,
    onSave: (UpdateCreditStageRequest) -> Unit,
) {
    var enabled by remember(stage) { mutableStateOf(stage.isEnabled) }
    var pushEnabled by remember(stage) { mutableStateOf(stage.pushEnabled) }
    var dayOffset by remember(stage) { mutableStateOf(stage.dayOffset.toString()) }
    var priority by remember(stage) { mutableStateOf(stage.priority) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stage.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("${stage.titleEn} / ${stage.titleTa}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = enabled, onCheckedChange = { enabled = it }, enabled = editable)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = dayOffset,
                    onValueChange = { v -> if (v.isEmpty() || v == "-" || v.toIntOrNull() != null) dayOffset = v },
                    label = { Text("Day Offset") },
                    enabled = editable,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.width(110.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Push Notification", style = MaterialTheme.typography.labelSmall)
                    Switch(checked = pushEnabled, onCheckedChange = { pushEnabled = it }, enabled = editable && enabled)
                }
                if (editable) {
                    Button(
                        onClick = {
                            onSave(
                                UpdateCreditStageRequest(
                                    dayOffset = dayOffset.toIntOrNull()?.coerceIn(-30, 365) ?: stage.dayOffset,
                                    isEnabled = enabled,
                                    pushEnabled = pushEnabled,
                                    priority = priority,
                                ),
                            )
                        },
                        colors = agroPrimaryButtonColors(),
                    ) { Text("Save") }
                }
            }
            if (editable) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("normal", "high").forEach { p ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = { Text(p.replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExecutionLogCard(log: CreditExecutionLog) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("${log.runDateIst} ${String.format("%02d", log.runHourIst)}:00 IST", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                StatusBadge(
                    label = if (log.quietHoursSkipped) "Quiet Skipped" else log.triggerSource,
                    textColor = if (log.quietHoursSkipped) StatusInfoText else StatusPaidText,
                    backgroundColor = if (log.quietHoursSkipped) StatusInfoBg else StatusPaidBg,
                )
            }
            Text(
                "Evaluated: ${log.evaluatedCount} • Sent: ${log.sentCount} • Skipped: ${log.skippedCount} • Paid/Cancelled: ${log.cancelledPaidCount} • Failed: ${log.failedCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!log.errorMessage.isNullOrBlank()) {
                Text(log.errorMessage, style = MaterialTheme.typography.labelSmall, color = agroDebitInk())
            }
        }
    }
}

@Composable
private fun ScheduleHistoryCard(
    row: CreditReminderScheduleRow,
    canRetry: Boolean,
    onRetry: () -> Unit,
) {
    val (bg, fg) = when (row.status) {
        "sent" -> StatusPaidBg to StatusPaidText
        "failed" -> StatusDueBg to StatusDueText
        "paused", "skipped" -> StatusPartialBg to StatusPartialText
        "cancelled_paid" -> StatusInfoBg to StatusInfoText
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${row.farmerName} • Bill #${row.billNumber}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Stage: ${row.stageKey} • Scheduled: ${row.scheduledForDate} • Due: ${CurrencyFormatter.formatInr(row.expectedDueAmount)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusBadge(label = row.status.replace('_', ' ').uppercase(), textColor = fg, backgroundColor = bg)
            }
            if (!row.lastError.isNullOrBlank()) {
                Text("Note: ${row.lastError}", style = MaterialTheme.typography.labelSmall, color = if (row.status == "failed") agroDebitInk() else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (canRetry && row.status == "failed") {
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onRetry, modifier = Modifier.testTag("retry_credit_sched_${row.id}")) {
                        Text("Retry Reminder")
                    }
                }
            }
        }
    }
}
