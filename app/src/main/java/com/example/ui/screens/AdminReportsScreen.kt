package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.CreditStatus
import com.example.data.model.RankedValue
import com.example.data.model.TrendPoint
import com.example.data.model.UserRole
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter
import com.example.util.ReportExporter

@Composable
fun AdminReportsPane(
    role: UserRole,
    uiState: MainUiState,
    onRefreshRange: (from: String?, to: String?) -> Unit,
) {
    var reportTab by remember { mutableIntStateOf(0) } // 0=Business, 1=Profit (Admin), 2=Credit Report
    val tabs = if (role == UserRole.MASTER_ADMIN) listOf("Business", "Profit", "Credit") else listOf("Business", "Credit")

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(modifier = Modifier.height(10.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = reportTab == idx,
                    onClick = { reportTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, tabs.size),
                    modifier = Modifier.testTag("report_tab_${label.lowercase()}"),
                ) { Text(label) }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        val selectedName = tabs.getOrNull(reportTab) ?: "Business"
        when (selectedName) {
            "Business" -> BusinessReportsTab(uiState, onRefreshRange)
            "Profit" -> ProfitReportsTab(uiState)
            "Credit" -> FarmerCreditReportTab(uiState)
        }
    }
}

@Composable
private fun BusinessReportsTab(
    uiState: MainUiState,
    onRefreshRange: (String?, String?) -> Unit,
) {
    val r = uiState.businessReport
    val ranges = listOf("All", "Today", "Last 7 Days", "Last 30 Days", "Current Month")
    var selectedRange by remember { mutableStateOf("All") }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            val dateFmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                ranges.forEach { label ->
                    FilterChip(
                        selected = selectedRange == label,
                        onClick = {
                            selectedRange = label
                            val cal = java.util.Calendar.getInstance()
                            val todayStr = dateFmt.format(cal.time)
                            val (from, to) = when (label) {
                                "Today" -> todayStr to todayStr
                                "Last 7 Days" -> {
                                    cal.add(java.util.Calendar.DAY_OF_YEAR, -6)
                                    dateFmt.format(cal.time) to todayStr
                                }
                                "Last 30 Days" -> {
                                    cal.add(java.util.Calendar.DAY_OF_YEAR, -29)
                                    dateFmt.format(cal.time) to todayStr
                                }
                                "Current Month" -> {
                                    cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
                                    dateFmt.format(cal.time) to todayStr
                                }
                                else -> null to null
                            }
                            onRefreshRange(from, to)
                        },
                        label = { Text(label) },
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Today's Sales", CurrencyFormatter.formatInr(r.todaysSales), Icons.Rounded.TrendingUp, ForestGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Monthly Sales", CurrencyFormatter.formatInr(r.monthlySales), Icons.Rounded.Analytics, ForestGreen, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Payments Received", CurrencyFormatter.formatInr(r.totalPaymentsReceived), Icons.Rounded.Payments, CreditGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Total Outstanding", CurrencyFormatter.formatInr(r.totalOutstanding), Icons.Rounded.AccountBalanceWallet, DebitRed, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Overdue Due", CurrencyFormatter.formatInr(r.overdueOutstanding), Icons.Rounded.WarningAmber, StatusDueText, StatusDueBg, modifier = Modifier.weight(1f))
                SummaryMetricCard("Credit Accounts", "${r.activeCreditAccounts} / ${r.totalFarmerAccounts}", Icons.Rounded.Group, ForestGreen, modifier = Modifier.weight(1f))
            }
        }
        item {
            MiniBarChartCard("Daily Sales Trend", r.salesTrend, ForestGreen)
        }
        item {
            MiniBarChartCard("Payment Collection Trend", r.collectionTrend, FreshGreen)
        }
        item {
            RankedBarCard("Top Selling Products", r.topProducts, ForestGreen)
        }
        item {
            RankedBarCard("Highest Outstanding Farmers", r.highestOutstandingFarmers, DebitRed)
        }
    }
}

@Composable
private fun ProfitReportsTab(uiState: MainUiState) {
    val p = uiState.profitReport
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!p.isProfitComplete) {
            item {
                Surface(shape = RoundedCornerShape(14.dp), color = StatusPartialBg, border = BorderStroke(1.dp, StatusPartialText.copy(alpha = 0.4f))) {
                    Text(
                        text = if (p.missingCostItemsCount > 0) {
                            "${p.missingCostItemsCount} sold item(s) are missing Purchase Cost. Actual profit is withheld for items without cost data."
                        } else {
                            "Add Product Purchase Cost in Products to compute actual gross profit from real sales."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusPartialText,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Sales Revenue", CurrencyFormatter.formatInr(p.salesRevenue), Icons.Rounded.TrendingUp, ForestGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard(
                    "Gross Profit",
                    p.grossProfit?.let { CurrencyFormatter.formatInr(it) } ?: "Cost Missing",
                    Icons.Rounded.Analytics,
                    CreditGreen,
                    subtitle = p.grossProfitMargin?.let { "Margin: ${"%.1f".format(it)}%" },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Cost of Goods Sold", p.costOfGoodsSold?.let { CurrencyFormatter.formatInr(it) } ?: "—", Icons.Rounded.AccountBalanceWallet, ForestGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Payments Received", CurrencyFormatter.formatInr(p.paymentsReceived), Icons.Rounded.Payments, CreditGreen, subtitle = "Receivables: ${CurrencyFormatter.formatInr(p.outstandingReceivables)}", modifier = Modifier.weight(1f))
            }
        }
        if (p.productBreakdown.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Analytics, "No Sales Data Yet", "Product-wise revenue, COGS, and gross profit will appear here after bills are recorded.") }
        } else {
            items(p.productBreakdown, key = { it.productName }) { item ->
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.productName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Qty: ${item.quantity} • Revenue: ${CurrencyFormatter.formatInr(item.revenue)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            text = if (item.hasCost && item.grossProfit != null) CurrencyFormatter.formatInr(item.grossProfit) else "Missing Cost",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (item.hasCost) CreditGreen else StatusPartialText,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FarmerCreditReportTab(uiState: MainUiState) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<CreditStatus?>(null) }

    val filtered = remember(uiState.creditReport, search, statusFilter) {
        uiState.creditReport.filter { r ->
            (statusFilter == null || CreditStatus.fromApi(r.creditStatus) == statusFilter) &&
                (search.isBlank() || r.farmerName.contains(search, true) || r.farmerCode.contains(search, true))
        }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { ReportExporter.exportAndShareCreditPdf(context, filtered) }, modifier = Modifier.weight(1f).testTag("export_credit_pdf_button")) {
                    Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("PDF")
                }
                OutlinedButton(onClick = { ReportExporter.exportAndShareCreditCsv(context, filtered) }, modifier = Modifier.weight(1f).testTag("export_credit_excel_button")) {
                    Icon(Icons.Rounded.TableChart, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Excel CSV")
                }
            }
        }
        item {
            OutlinedTextField(search, { search = it }, placeholder = { Text("Search credit report...") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                FilterChip(selected = statusFilter == null, onClick = { statusFilter = null }, label = { Text("All") })
                CreditStatus.entries.forEach { st ->
                    FilterChip(selected = statusFilter == st, onClick = { statusFilter = st }, label = { Text(st.label) })
                }
            }
        }
        if (filtered.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Group, "No Credit Records", "Farmer credit utilization and aging reports will appear here.") }
        } else {
            items(filtered, key = { it.farmerId }) { r ->
                val cs = CreditStatus.fromApi(r.creditStatus)
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("${r.farmerName} (${r.farmerCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            StatusBadge(cs.label, if (cs == CreditStatus.APPROVED) StatusPaidText else StatusDueText, if (cs == CreditStatus.APPROVED) StatusPaidBg else StatusDueBg)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Limit: ${CurrencyFormatter.formatInr(r.creditLimit)} • Due: ${CurrencyFormatter.formatInr(r.outstandingBalance)} • Avail: ${CurrencyFormatter.formatInr(r.availableCredit)}", style = MaterialTheme.typography.bodySmall)
                        Text("Overdue: ${CurrencyFormatter.formatInr(r.overdueAmount)} • Last Pay: ${r.lastPaymentDate?.take(10) ?: "—"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniBarChartCard(title: String, points: List<TrendPoint>, barColor: Color) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(10.dp))
            if (points.isEmpty()) {
                Text("No trend data yet for the selected period.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxVal = (points.maxOfOrNull { it.value } ?: 1.0).coerceAtLeast(1.0)
                Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
                    val slotWidth = size.width / points.size
                    val barWidth = slotWidth * 0.58f
                    points.forEachIndexed { idx, pt ->
                        val frac = (pt.value / maxVal).toFloat().coerceIn(0.05f, 1f)
                        val barH = size.height * frac
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(idx * slotWidth + (slotWidth - barWidth) / 2f, size.height - barH),
                            size = Size(barWidth, barH),
                            cornerRadius = CornerRadius(6f, 6f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RankedBarCard(title: String, items: List<RankedValue>, color: Color) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (items.isEmpty()) {
                Text("No records yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                items.forEach { row ->
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(row.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text(CurrencyFormatter.formatInr(row.value), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color)
                    }
                }
            }
        }
    }
}
