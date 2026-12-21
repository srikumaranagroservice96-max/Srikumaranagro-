package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Store
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ChartPoint
import com.example.data.model.DashboardRange
import com.example.data.model.MasterDashboardResponse
import com.example.data.model.ShopBranch
import com.example.data.model.UserRole
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.HarvestGold
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.viewmodel.AdminTab
import com.example.util.CurrencyFormatter

@Composable
fun MasterAdminDashboardPane(
    role: UserRole,
    dashboard: MasterDashboardResponse,
    selectedRange: String,
    customFrom: String,
    customTo: String,
    branches: List<ShopBranch>,
    selectedBranchId: String?,
    onChangeRange: (String, String?, String?, String?) -> Unit,
    onNavigateTab: (AdminTab) -> Unit,
) {
    var showCustomDate by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Branded Executive Hero Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(ForestGreenDark, ForestGreen)))
                    .padding(horizontal = 16.dp, vertical = 18.dp),
            ) {
                Column {
                    Text(
                        text = "SRI KUMARAN AGRO SERVICE",
                        style = MaterialTheme.typography.labelLarge,
                        color = SoftMintContainer,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (role == UserRole.MASTER_ADMIN) "Master Admin Control Center" else "Branch Manager Dashboard",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    if (dashboard.from.isNotBlank() && dashboard.to.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Period: ${dashboard.from} to ${dashboard.to}  •  Live Database Metrics",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }

        // Date Range Filters
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                ) {
                    DashboardRange.entries.forEach { range ->
                        FilterChip(
                            selected = selectedRange == range.apiValue,
                            onClick = {
                                if (range == DashboardRange.CUSTOM) {
                                    showCustomDate = true
                                } else {
                                    onChangeRange(range.apiValue, null, null, selectedBranchId)
                                }
                            },
                            label = { Text(range.label) },
                            modifier = Modifier.testTag("master_range_${range.apiValue}"),
                        )
                    }
                }
                if (branches.isNotEmpty() && role == UserRole.MASTER_ADMIN) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                    ) {
                        FilterChip(
                            selected = selectedBranchId == null,
                            onClick = { onChangeRange(selectedRange, customFrom.ifBlank { null }, customTo.ifBlank { null }, null) },
                            label = { Text("All Branches") },
                        )
                        branches.filter { it.isActive }.forEach { br ->
                            FilterChip(
                                selected = selectedBranchId == br.id,
                                onClick = { onChangeRange(selectedRange, customFrom.ifBlank { null }, customTo.ifBlank { null }, br.id) },
                                label = { Text(br.branchName) },
                            )
                        }
                    }
                }
            }
        }

        // 12 Real-DB KPI Summary Cards (2-column grid)
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryMetricCard("Today's Sales", CurrencyFormatter.formatInr(dashboard.todaySales), Icons.Rounded.PointOfSale, ForestGreen, modifier = Modifier.weight(1f))
                    SummaryMetricCard("Monthly Sales", CurrencyFormatter.formatInr(dashboard.monthlySales), Icons.Rounded.TrendingUp, CreditGreen, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryMetricCard("Total Farmers", "${dashboard.totalFarmers}", Icons.Rounded.Group, ForestGreen, subtitle = "${dashboard.activeFarmers} active", modifier = Modifier.weight(1f))
                    SummaryMetricCard("Today's Collections", CurrencyFormatter.formatInr(dashboard.todayCollections), Icons.Rounded.Payments, CreditGreen, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryMetricCard("Outstanding Credit", CurrencyFormatter.formatInr(dashboard.totalOutstanding), Icons.Rounded.AccountBalanceWallet, DebitRed, StatusDueBg, modifier = Modifier.weight(1f))
                    SummaryMetricCard("Overdue Accounts", "${dashboard.overdueFarmerAccounts}", Icons.Rounded.WarningAmber, StatusDueText, StatusDueBg, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryMetricCard("Total Stock Value", CurrencyFormatter.formatInr(dashboard.totalStockValue), Icons.Rounded.Inventory2, ForestGreen, modifier = Modifier.weight(1f))
                    SummaryMetricCard("Low Stock Items", "${dashboard.lowStockProducts}", Icons.Rounded.WarningAmber, HarvestGold, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryMetricCard("Today's Visits", "${dashboard.todayFieldVisits}", Icons.Rounded.Agriculture, StatusInfoText, StatusInfoBg, subtitle = "${dashboard.pendingVisits} pending", modifier = Modifier.weight(1f))
                    SummaryMetricCard("Pending Requests", "${dashboard.pendingFarmerRequests}", Icons.Rounded.Badge, StatusInfoText, StatusInfoBg, subtitle = "${dashboard.staffActivityToday} staff actions today", modifier = Modifier.weight(1f))
                }
            }
        }

        // 6 Real-DB Analytics Charts
        item {
            Text(
                text = "Business Analytics",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
                BarChartCard("Daily Sales Trend", dashboard.dailySalesChart, ForestGreen, isCurrency = true)
                LineChartCard("Monthly Revenue (6 Months)", dashboard.monthlyRevenueChart, FreshGreen, isCurrency = true)
                BarChartCard("Payment Collections", dashboard.collectionChart, CreditGreen, isCurrency = true)
                BarChartCard("Outstanding Balance Aging", dashboard.outstandingChart, DebitRed, isCurrency = true)
                HorizontalBarChartCard("Top Product Sales", dashboard.productSalesChart, ForestGreen)
                LineChartCard("Farmer Account Growth", dashboard.farmerGrowthChart, HarvestGold, isCurrency = false)
            }
        }

        // Quick Master Control Hub
        item {
            Text(
                text = "Centralized Admin Control",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        item {
            val actions = buildList {
                add(Triple("Farmers", Icons.Rounded.Group, AdminTab.FARMERS))
                add(Triple("Products", Icons.Rounded.Inventory2, AdminTab.INVENTORY))
                add(Triple("POS Billing", Icons.Rounded.PointOfSale, AdminTab.POS))
                add(Triple("Suppliers", Icons.Rounded.LocalShipping, AdminTab.SUPPLIERS))
                add(Triple("Field Visits", Icons.Rounded.Agriculture, AdminTab.VISITS))
                add(Triple("Loyalty", Icons.Rounded.WorkspacePremium, AdminTab.LOYALTY))
                add(Triple("Reports", Icons.Rounded.Assessment, AdminTab.MASTER_REPORTS))
                add(Triple("Staff", Icons.Rounded.Badge, AdminTab.STAFF))
                add(Triple("Branches", Icons.Rounded.Store, AdminTab.BRANCHES))
                if (role == UserRole.MASTER_ADMIN) {
                    add(Triple("Audit Logs", Icons.Rounded.History, AdminTab.AUDIT_LOGS))
                    add(Triple("Backups", Icons.Rounded.Backup, AdminTab.BACKUPS))
                    add(Triple("Settings", Icons.Rounded.Settings, AdminTab.SETTINGS))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
                actions.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { (label, icon, tab) ->
                            ControlHubTile(label, icon, { onNavigateTab(tab) }, Modifier.weight(1f))
                        }
                        repeat(3 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    if (showCustomDate) {
        var from by remember { mutableStateOf(customFrom.ifBlank { dashboard.from }) }
        var to by remember { mutableStateOf(customTo.ifBlank { dashboard.to }) }
        AlertDialog(
            onDismissRequest = { showCustomDate = false },
            title = { Text("Custom Date Range") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(from, { from = it }, label = { Text("From (YYYY-MM-DD)") }, singleLine = true)
                    OutlinedTextField(to, { to = it }, label = { Text("To (YYYY-MM-DD)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onChangeRange(DashboardRange.CUSTOM.apiValue, from.trim(), to.trim(), selectedBranchId)
                        showCustomDate = false
                    },
                    enabled = from.length == 10 && to.length == 10,
                ) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showCustomDate = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ControlHubTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.height(74.dp).testTag("hub_${label.lowercase().replace(' ', '_')}"),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(8.dp),
        ) {
            Icon(icon, contentDescription = label, tint = ForestGreen, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BarChartCard(
    title: String,
    points: List<ChartPoint>,
    barColor: Color,
    isCurrency: Boolean,
) {
    val total = remember(points) { points.sumOf { it.value } }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (isCurrency) CurrencyFormatter.formatInr(total) else "${total.toInt()}",
                    style = MaterialTheme.typography.labelLarge,
                    color = barColor,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            if (points.isEmpty() || points.all { it.value <= 0.0 }) {
                Text("No database records for this period yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxVal = (points.maxOfOrNull { it.value } ?: 1.0).coerceAtLeast(1.0)
                Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
                    val slotW = size.width / points.size
                    val barW = (slotW * 0.62f).coerceAtLeast(6f)
                    points.forEachIndexed { i, pt ->
                        val ratio = (pt.value / maxVal).toFloat().coerceIn(0f, 1f)
                        val barH = (size.height - 6f) * ratio
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(i * slotW + (slotW - barW) / 2f, size.height - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(6f, 6f),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    points.take(6).forEach {
                        Text(it.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun LineChartCard(
    title: String,
    points: List<ChartPoint>,
    lineColor: Color,
    isCurrency: Boolean,
) {
    val latest = points.lastOrNull()?.value ?: 0.0
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (isCurrency) CurrencyFormatter.formatInr(latest) else "${latest.toInt()} total",
                    style = MaterialTheme.typography.labelLarge,
                    color = lineColor,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            if (points.isEmpty()) {
                Text("No trend data available yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxVal = (points.maxOfOrNull { it.value } ?: 1.0).coerceAtLeast(1.0)
                Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
                    val step = if (points.size <= 1) 0f else size.width / (points.size - 1)
                    val path = Path()
                    points.forEachIndexed { idx, pt ->
                        val x = idx * step
                        val y = size.height - ((pt.value / maxVal).toFloat() * (size.height - 16f)) - 8f
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        drawCircle(color = lineColor, radius = 6f, center = Offset(x, y))
                    }
                    if (points.size > 1) {
                        drawPath(path = path, color = lineColor, style = Stroke(width = 4f))
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    points.forEach {
                        Text(it.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalBarChartCard(
    title: String,
    points: List<ChartPoint>,
    barColor: Color,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (points.isEmpty()) {
                Text("No product sales recorded for this period.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxVal = (points.maxOfOrNull { it.value } ?: 1.0).coerceAtLeast(1.0)
                points.forEach { pt ->
                    val frac = (pt.value / maxVal).toFloat().coerceIn(0.03f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(pt.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(CurrencyFormatter.formatInr(pt.value), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = barColor)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(SoftMintContainer),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(frac)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(barColor),
                            )
                        }
                    }
                }
            }
        }
    }
}
