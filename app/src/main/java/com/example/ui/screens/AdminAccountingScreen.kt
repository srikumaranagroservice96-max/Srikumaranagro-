package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AccountingReportResponse
import com.example.data.model.AccountingReportType
import com.example.data.model.CreateCashBookEntryRequest
import com.example.data.model.DailyAccountingSummary
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.HarvestGold
import com.example.util.AccountingReportExporter
import com.example.util.CurrencyFormatter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

private fun isoToday(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

private fun isoDaysAgo(days: Int): String {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, -days)
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
}

@Composable
fun AdminCashBookPane(
    summary: DailyAccountingSummary,
    onLoadDate: (String) -> Unit,
    onAddEntry: (CreateCashBookEntryRequest, () -> Unit) -> Unit,
) {
    var selectedDate by remember { mutableStateOf(summary.date.ifBlank { isoToday() }) }
    var showAddDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Daily Cash Book", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (summary.closing?.isClosed == true) "LOCKED (Day Closed)" else "Open for entries",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (summary.closing?.isClosed == true) DebitRed else CreditGreen,
                    )
                }
                Button(
                    onClick = { showAddDialog = true },
                    enabled = summary.closing?.isClosed != true,
                    modifier = Modifier.testTag("cash_book_add_btn"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Entry")
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = selectedDate,
                    onValueChange = { selectedDate = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onLoadDate(selectedDate.trim()) }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Load cash book date")
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricBox("Opening", summary.openingCash, Modifier.weight(1f))
                MetricBox("Cash In", summary.cashIn, Modifier.weight(1f), positive = true)
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricBox("Cash Out", summary.cashOut, Modifier.weight(1f), alert = summary.cashOut > 0)
                MetricBox("Closing Cash", summary.expectedClosingCash, Modifier.weight(1f))
            }
        }

        if (summary.entries.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No cash book entries recorded for $selectedDate.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else {
            items(summary.entries, key = { it.id }) { e ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${e.txnNumber} • ${e.category.replace("_", " ").uppercase()}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Text(e.description, style = MaterialTheme.typography.bodySmall)
                            Text("By: ${e.createdByName.ifBlank { "Staff" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            "${if (e.direction == "in") "+" else "-"}${CurrencyFormatter.formatInr(e.amount)}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (e.direction == "in") CreditGreen else DebitRed,
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var direction by remember { mutableStateOf("in") }
        var category by remember { mutableStateOf("opening") }
        var amount by remember { mutableStateOf("") }
        var description by remember { mutableStateOf("") }
        val inCats = listOf("opening", "farmer_payment", "cash_sale", "other_receipt")
        val outCats = listOf("supplier_payment", "shop_expense", "transport_expense", "staff_expense", "other_payment")
        val cats = if (direction == "in") inCats else outCats

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Post Cash Book Entry") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = direction == "in", onClick = { direction = "in"; category = "opening" }, label = { Text("Cash In") })
                        FilterChip(selected = direction == "out", onClick = { direction = "out"; category = "shop_expense" }, label = { Text("Cash Out") })
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(cats) { cat ->
                            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.replace("_", " ")) })
                        }
                    }
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it },
                        label = { Text("Amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description (required)") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amount.toDoubleOrNull() ?: 0.0
                    if (amt > 0.0 && description.isNotBlank()) {
                        onAddEntry(
                            CreateCashBookEntryRequest(
                                entryDate = selectedDate.trim().ifBlank { isoToday() },
                                direction = direction,
                                category = category,
                                amount = amt,
                                description = description.trim(),
                                idempotencyKey = UUID.randomUUID().toString(),
                            ),
                        ) { showAddDialog = false }
                    }
                }) { Text("Post Entry") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun AdminShopClosingPane(
    summary: DailyAccountingSummary,
    isMasterAdmin: Boolean,
    onLoadDate: (String) -> Unit,
    onCloseDay: (String, Double, String) -> Unit,
    onReopenDay: (String, String) -> Unit,
) {
    var selectedDate by remember { mutableStateOf(summary.date.ifBlank { isoToday() }) }
    var actualCashText by remember(summary.closing?.actualPhysicalCash) {
        mutableStateOf(summary.closing?.actualPhysicalCash?.toString() ?: "")
    }
    var reason by remember { mutableStateOf(summary.closing?.differenceReason ?: "") }
    var showReopenDialog by remember { mutableStateOf(false) }

    val actualCash = actualCashText.toDoubleOrNull() ?: 0.0
    val diff = actualCash - summary.expectedClosingCash
    val isClosed = summary.closing?.isClosed == true

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Daily Shop Closing", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (isClosed) "Closed & Locked by ${summary.closing?.closedByName?.ifBlank { "Staff" }}" else "Pending Closing",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isClosed) CreditGreen else HarvestGold,
                    )
                }
                Icon(if (isClosed) Icons.Default.Lock else Icons.Default.LockOpen, contentDescription = null, tint = if (isClosed) CreditGreen else HarvestGold)
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = selectedDate, onValueChange = { selectedDate = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.weight(1f))
                IconButton(onClick = { onLoadDate(selectedDate.trim()) }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh closing date")
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Daily Register Summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    HorizontalDivider()
                    CloseLine("Opening Cash", summary.openingCash)
                    CloseLine("Total Sales", summary.totalSales)
                    CloseLine("Cash Sales", summary.cashSales)
                    CloseLine("UPI Collections", summary.upiCollections)
                    CloseLine("Bank Collections", summary.bankCollections)
                    CloseLine("Credit Sales", summary.creditSales)
                    CloseLine("Total Collections", summary.totalCollections)
                    CloseLine("Supplier Payments", summary.supplierPayments)
                    CloseLine("Shop & Other Expenses", summary.totalExpenses)
                    HorizontalDivider()
                    CloseLine("Expected Closing Cash", summary.expectedClosingCash, bold = true)
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = actualCashText,
                        onValueChange = { actualCashText = it },
                        label = { Text("Actual Physical Cash Count (₹)") },
                        enabled = !isClosed,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("closing_actual_cash_input"),
                    )
                    if (actualCashText.isNotBlank()) {
                        Text(
                            when {
                                kotlin.math.abs(diff) < 0.01 -> "Cash Matched (₹0.00 difference)"
                                diff < 0 -> "Cash Shortage: ${CurrencyFormatter.formatInr(diff)}"
                                else -> "Cash Excess: +${CurrencyFormatter.formatInr(diff)}"
                            },
                            fontWeight = FontWeight.Bold,
                            color = if (kotlin.math.abs(diff) < 0.01) CreditGreen else DebitRed,
                        )
                    }
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text(if (kotlin.math.abs(diff) >= 0.01) "Explanation (Required for difference)" else "Closing Remarks (Optional)") },
                        enabled = !isClosed,
                        modifier = Modifier.fillMaxWidth().testTag("closing_reason_input"),
                    )
                    if (!isClosed) {
                        Button(
                            onClick = { onCloseDay(selectedDate.trim(), actualCash, reason.trim()) },
                            enabled = actualCashText.isNotBlank() && (kotlin.math.abs(diff) < 0.01 || reason.trim().length >= 3),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("close_day_btn"),
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Close & Lock Day")
                        }
                    } else if (isMasterAdmin) {
                        OutlinedButton(
                            onClick = { showReopenDialog = true },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("reopen_day_btn"),
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Reopen Closed Day (Admin Only)")
                        }
                    }
                }
            }
        }
    }

    if (showReopenDialog) {
        var reopenReason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showReopenDialog = false },
            title = { Text("Reopen $selectedDate") },
            text = {
                OutlinedTextField(
                    value = reopenReason,
                    onValueChange = { reopenReason = it },
                    label = { Text("Mandatory audit reason") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (reopenReason.trim().length >= 3) {
                            onReopenDay(selectedDate.trim(), reopenReason.trim())
                            showReopenDialog = false
                        }
                    },
                ) { Text("Reopen") }
            },
            dismissButton = { TextButton(onClick = { showReopenDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun AdminAccountingReportsPane(
    report: AccountingReportResponse,
    onLoadReport: (String, String, String, String) -> Unit,
) {
    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(AccountingReportType.DAILY_SALES) }
    var fromDate by remember { mutableStateOf(isoDaysAgo(30)) }
    var toDate by remember { mutableStateOf(isoToday()) }
    var searchQuery by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Accounting & Billing Reports", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AccountingReportType.entries) { rt ->
                    FilterChip(
                        selected = selectedType == rt,
                        onClick = {
                            selectedType = rt
                            onLoadReport(rt.apiValue, fromDate, toDate, searchQuery)
                        },
                        label = { Text(rt.label) },
                    )
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = fromDate == isoToday(),
                    onClick = {
                        fromDate = isoToday(); toDate = isoToday()
                        onLoadReport(selectedType.apiValue, fromDate, toDate, searchQuery)
                    },
                    label = { Text("Today") },
                )
                FilterChip(
                    selected = fromDate == isoDaysAgo(7),
                    onClick = {
                        fromDate = isoDaysAgo(7); toDate = isoToday()
                        onLoadReport(selectedType.apiValue, fromDate, toDate, searchQuery)
                    },
                    label = { Text("7 Days") },
                )
                FilterChip(
                    selected = fromDate == isoDaysAgo(30),
                    onClick = {
                        fromDate = isoDaysAgo(30); toDate = isoToday()
                        onLoadReport(selectedType.apiValue, fromDate, toDate, searchQuery)
                    },
                    label = { Text("30 Days") },
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Filter by invoice, farmer, staff, product") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { onLoadReport(selectedType.apiValue, fromDate, toDate, searchQuery) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Apply report filter")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { AccountingReportExporter.exportPdf(context, selectedType.label, report, printDirectly = false) },
                    modifier = Modifier.weight(1f),
                ) { Text("PDF") }
                OutlinedButton(
                    onClick = { AccountingReportExporter.exportCsv(context, selectedType.label, report) },
                    modifier = Modifier.weight(1f),
                ) { Text("Excel CSV") }
                OutlinedButton(
                    onClick = { AccountingReportExporter.exportPdf(context, selectedType.label, report, printDirectly = true) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Print, contentDescription = "Print report")
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "${selectedType.label} • ${report.rows.size} rows • Total: ${CurrencyFormatter.formatInr(report.totalValue)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        items(report.rows) { row ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(row.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        if (row.subtitle.isNotBlank()) Text(row.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (row.metric1.isNotBlank() || row.metric2.isNotBlank()) {
                            Text(listOf(row.metric1, row.metric2).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text(CurrencyFormatter.formatInr(row.value), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun MetricBox(label: String, value: Double, modifier: Modifier = Modifier, positive: Boolean = false, alert: Boolean = false) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                CurrencyFormatter.formatInr(value),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = when {
                    alert -> DebitRed
                    positive -> CreditGreen
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
private fun CloseLine(label: String, value: Double, bold: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text(CurrencyFormatter.formatInr(value), style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium)
    }
}
