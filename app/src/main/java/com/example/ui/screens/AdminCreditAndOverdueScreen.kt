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
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.CreditStatus
import com.example.data.model.Farmer
import com.example.data.model.OverdueCategory
import com.example.data.model.UpdateFarmerCreditRequest
import com.example.data.model.UserRole
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.agroPrimaryButtonColors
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
import com.example.util.ReportExporter

@Composable
fun AdminCreditManagementPane(
    role: UserRole,
    uiState: MainUiState,
    onUpdateCredit: (String, UpdateFarmerCreditRequest, () -> Unit) -> Unit,
    onReviewOverride: (String, Boolean) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var editingFarmer by remember { mutableStateOf<Farmer?>(null) }

    val filtered = remember(uiState.adminFarmers, search) {
        uiState.adminFarmers.filter {
            search.isBlank() || it.fullName.contains(search, true) || it.farmerCode.contains(search, true) || it.mobileNumber.contains(search)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        val pendingOverrides = uiState.creditOverrides.filter { it.status == "pending" }
        if (role == UserRole.MASTER_ADMIN && pendingOverrides.isNotEmpty()) {
            item {
                Text("Pending Credit Override Approvals", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = StatusDueText)
            }
            items(pendingOverrides, key = { it.id }) { ov ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = StatusPartialBg),
                    border = BorderStroke(1.dp, StatusPartialText.copy(alpha = 0.3f)),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("${ov.farmerName} (${ov.farmerCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Bill: ${CurrencyFormatter.formatInr(ov.requestedBillAmount)} • Projected Due: ${CurrencyFormatter.formatInr(ov.projectedOutstanding)} (Limit: ${CurrencyFormatter.formatInr(ov.creditLimitSnapshot)})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (ov.reason.isNotBlank()) Text("Reason: ${ov.reason}", style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onReviewOverride(ov.id, true) }, colors = agroPrimaryButtonColors()) {
                                Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Approve")
                            }
                            OutlinedButton(onClick = { onReviewOverride(ov.id, false) }) {
                                Icon(Icons.Rounded.Close, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Reject")
                            }
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search farmer credit accounts...") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (filtered.isEmpty()) {
            item {
                AgroEmptyState(Icons.Rounded.AccountBalance, "No Credit Accounts", "Registered farmers will appear here for credit limit configuration and audit history.")
            }
        } else {
            items(filtered, key = { it.id }) { farmer ->
                val cs = CreditStatus.fromApi(farmer.creditStatus)
                val (fg, bg) = when (cs) {
                    CreditStatus.APPROVED -> StatusPaidText to StatusPaidBg
                    CreditStatus.LIMIT_REACHED -> StatusPartialText to StatusPartialBg
                    CreditStatus.OVER_LIMIT, CreditStatus.DISABLED -> StatusDueText to StatusDueBg
                    CreditStatus.ON_HOLD -> StatusInfoText to StatusInfoBg
                }
                val progress = if (farmer.creditLimit > 0) (farmer.outstandingBalance / farmer.creditLimit).toFloat().coerceIn(0f, 1f) else 0f

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(farmer.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("${farmer.farmerCode} • Due ${farmer.creditDuePeriodDays}d", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusBadge(cs.label, fg, bg)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            color = if (farmer.outstandingBalance > farmer.creditLimit) DebitRed else ForestGreen,
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Limit: ${CurrencyFormatter.formatInr(farmer.creditLimit)}", style = MaterialTheme.typography.labelSmall)
                            Text("Due: ${CurrencyFormatter.formatInr(farmer.outstandingBalance)}", style = MaterialTheme.typography.labelSmall, color = agroDebitInk())
                            Text("Avail: ${CurrencyFormatter.formatInr(farmer.creditAvailable)}", style = MaterialTheme.typography.labelSmall, color = agroCreditInk())
                        }
                        if (farmer.creditAdminNotes.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Note: ${farmer.creditAdminNotes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (role == UserRole.MASTER_ADMIN) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(onClick = { editingFarmer = farmer }) { Text("Edit Credit Limit & Status") }
                        }
                    }
                }
            }
        }
    }

    editingFarmer?.let { f ->
        var limit by remember { mutableStateOf(f.creditLimit.toString()) }
        var dueDays by remember { mutableStateOf(f.creditDuePeriodDays.toString()) }
        var status by remember { mutableStateOf(CreditStatus.fromApi(f.creditStatus)) }
        var notes by remember { mutableStateOf(f.creditAdminNotes) }
        AlertDialog(
            onDismissRequest = { editingFarmer = null },
            title = { Text("Credit Settings: ${f.fullName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(limit, { limit = it }, label = { Text("Approved Credit Limit (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(dueDays, { dueDays = it.filter { c -> c.isDigit() } }, label = { Text("Due Period (Days)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        CreditStatus.entries.forEach { st ->
                            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st.label) })
                        }
                    }
                    OutlinedTextField(notes, { notes = it }, label = { Text("Internal Admin Notes") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateCredit(
                        f.id,
                        UpdateFarmerCreditRequest(
                            creditLimit = (limit.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            creditDuePeriodDays = (dueDays.toIntOrNull() ?: 30).coerceAtLeast(0),
                            creditStatus = status.apiValue,
                            creditAdminNotes = notes.trim(),
                        ),
                    ) { editingFarmer = null }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingFarmer = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun AdminOverduePane(
    uiState: MainUiState,
    onSendReminder: (String) -> Unit,
    onRecordCollectionClick: () -> Unit,
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var villageFilter by remember { mutableStateOf("") }
    var catFilter by remember { mutableStateOf<OverdueCategory?>(null) }

    val filtered = remember(uiState.overdueBills, search, villageFilter, catFilter) {
        uiState.overdueBills.filter { row ->
            (catFilter == null || OverdueCategory.fromApi(row.category) == catFilter) &&
                (villageFilter.isBlank() || row.village.contains(villageFilter, true)) &&
                (search.isBlank() || row.farmerName.contains(search, true) || row.billNumber.contains(search, true) || row.mobileNumber.contains(search))
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(search, { search = it }, placeholder = { Text("Search farmer, bill, mobile...") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = { ReportExporter.exportAndShareOverduePdf(context, filtered) },
                    modifier = Modifier.testTag("export_outstanding_pdf_button"),
                ) { Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp)) }
            }
        }
        item {
            OutlinedTextField(villageFilter, { villageFilter = it }, placeholder = { Text("Filter by village...") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                FilterChip(selected = catFilter == null, onClick = { catFilter = null }, label = { Text("All") })
                OverdueCategory.entries.forEach { cat ->
                    FilterChip(selected = catFilter == cat, onClick = { catFilter = cat }, label = { Text(cat.label) })
                }
            }
        }
        if (filtered.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.WarningAmber, "No Overdue Bills", "All unpaid farmer bills categorized by aging bucket will appear here.") }
        } else {
            items(filtered, key = { it.billId }) { row ->
                val cat = OverdueCategory.fromApi(row.category)
                val (fg, bg) = when (cat) {
                    OverdueCategory.NOT_DUE -> StatusPaidText to StatusPaidBg
                    OverdueCategory.DAYS_1_15, OverdueCategory.DAYS_16_30 -> StatusPartialText to StatusPartialBg
                    else -> StatusDueText to StatusDueBg
                }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${row.farmerName} (${row.farmerCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("${row.billNumber} • ${row.village} • Due: ${row.dueDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusBadge(if (row.daysOverdue > 0) "${row.daysOverdue}d Overdue" else "Not Due", fg, bg)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Bill: ${CurrencyFormatter.formatInr(row.billAmount)}", style = MaterialTheme.typography.bodySmall)
                            Text("Paid: ${CurrencyFormatter.formatInr(row.amountPaid)}", style = MaterialTheme.typography.bodySmall, color = agroCreditInk())
                            Text("Due: ${CurrencyFormatter.formatInr(row.outstandingAmount)}", style = MaterialTheme.typography.titleSmall, color = agroDebitInk(), fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onSendReminder(row.farmerId) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Remind", maxLines = 1)
                            }
                            Button(onClick = onRecordCollectionClick, colors = agroPrimaryButtonColors(), modifier = Modifier.weight(1f)) {
                                Text("Collect", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CollectorDashboardPane(
    uiState: MainUiState,
    onCollectClick: () -> Unit,
) {
    val dash = uiState.collectorDashboard
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Text("Collection Staff Dashboard", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Assigned Farmers", "${dash.assignedFarmersCount}", Icons.Rounded.Group, ForestGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Outstanding Accts", "${dash.outstandingAccountsCount}", Icons.Rounded.WarningAmber, StatusDueText, StatusDueBg, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Today's Collection", CurrencyFormatter.formatInr(dash.todaysCollections), Icons.Rounded.Payments, CreditGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Monthly / Target", CurrencyFormatter.formatInr(dash.monthlyCollections), Icons.Rounded.AccountBalance, ForestGreen, subtitle = "Target: ${CurrencyFormatter.formatInr(dash.collectionTarget)}", modifier = Modifier.weight(1f))
            }
        }
        item {
            Button(onClick = onCollectClick, colors = agroPrimaryButtonColors(), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Rounded.Payments, null); Spacer(Modifier.width(8.dp)); Text("Record Payment Collection")
            }
        }
        if (dash.assignedFarmers.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Group, "No Assigned Farmers", "Master Admin can assign farmers to this collection staff account.") }
        } else {
            items(dash.assignedFarmers, key = { it.id }) { f ->
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Column {
                            Text(f.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("${f.farmerCode} • ${f.mobileNumber} • ${f.village}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(CurrencyFormatter.formatInr(f.outstandingBalance), style = MaterialTheme.typography.titleSmall, color = agroDebitInk(), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
