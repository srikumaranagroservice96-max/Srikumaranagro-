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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.ProductionQuantityLimits
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AdjustStockRequest
import com.example.data.model.ExpiryStatus
import com.example.data.model.Product
import com.example.data.model.StockStatus
import com.example.data.model.TransferStockRequest
import com.example.data.model.UserRole
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.FreshGreen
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

@Composable
fun AdminInventoryPane(
    role: UserRole,
    uiState: MainUiState,
    onAdjustStock: (AdjustStockRequest, () -> Unit) -> Unit,
    onTransferStock: (TransferStockRequest, () -> Unit) -> Unit,
    onUpdateProduct: (String, Map<String, Any?>, () -> Unit) -> Unit,
    onToggleBatchRecall: (String, Boolean, String) -> Unit,
    onToggleAllowNegative: (Boolean) -> Unit,
) {
    val canMutate = role == UserRole.MASTER_ADMIN || role == UserRole.STOCK_MANAGER
    var subTab by remember { mutableIntStateOf(0) } // 0=Products, 1=Batches, 2=Low Stock, 3=History
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<StockStatus?>(null) }
    var expiryFilter by remember { mutableStateOf<ExpiryStatus?>(null) }

    var adjustTarget by remember { mutableStateOf<Product?>(null) }
    var transferTarget by remember { mutableStateOf<Product?>(null) }
    var editTarget by remember { mutableStateOf<Product?>(null) }

    val d = uiState.inventoryDashboard
    val subTabs = listOf("Products", "Batches", "Alerts", "History")

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Total Products", "${d.totalProducts}", Icons.Rounded.Inventory2, ForestGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Stock Qty", "${d.totalStockQuantity}", Icons.Rounded.ShoppingBag, ForestGreen, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Purchase Value", CurrencyFormatter.formatInr(d.totalStockPurchaseValue), Icons.Rounded.LocalShipping, ForestGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Today Purchases", CurrencyFormatter.formatInr(d.todaysStockPurchases), Icons.Rounded.ShoppingBag, CreditGreen, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Low Stock", "${d.lowStockProducts}", Icons.Rounded.WarningAmber, StatusPartialText, StatusPartialBg, modifier = Modifier.weight(1f))
                SummaryMetricCard("Out of Stock", "${d.outOfStockProducts}", Icons.Rounded.ProductionQuantityLimits, StatusDueText, StatusDueBg, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Near Expiry", "${d.nearExpiryProducts}", Icons.Rounded.WarningAmber, StatusPartialText, StatusPartialBg, modifier = Modifier.weight(1f))
                SummaryMetricCard("Expired", "${d.expiredProducts}", Icons.Rounded.WarningAmber, StatusDueText, StatusDueBg, modifier = Modifier.weight(1f))
            }
        }
        if (role == UserRole.MASTER_ADMIN) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Allow Negative Stock", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Keep OFF unless Admin temporarily permits overselling.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = d.allowNegativeStock, onCheckedChange = onToggleAllowNegative, modifier = Modifier.testTag("toggle_negative_stock"))
                    }
                }
            }
        }
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                subTabs.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = subTab == idx,
                        onClick = { subTab = idx },
                        shape = SegmentedButtonDefaults.itemShape(idx, subTabs.size),
                    ) { Text(label, maxLines = 1) }
                }
            }
        }

        when (subTab) {
            0 -> {
                item {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search name, brand, SKU, barcode...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        FilterChip(selected = statusFilter == null, onClick = { statusFilter = null }, label = { Text("All") })
                        StockStatus.entries.forEach { st ->
                            FilterChip(selected = statusFilter == st, onClick = { statusFilter = st }, label = { Text(st.label) })
                        }
                    }
                }
                val filtered = uiState.inventoryProducts.filter { p ->
                    val matchQ = search.isBlank() || listOf(p.name, p.brand, p.sku.orEmpty(), p.barcode.orEmpty(), p.category).any { it.contains(search, true) }
                    val matchSt = statusFilter == null || StockStatus.fromApi(p.stockStatus) == statusFilter
                    matchQ && matchSt
                }
                if (filtered.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.Inventory2, "No Matching Products", "Add products or adjust filters to inspect stock.") }
                } else {
                    items(filtered, key = { it.id }) { p ->
                        val st = StockStatus.fromApi(p.stockStatus)
                        val (fg, bg) = when (st) {
                            StockStatus.IN_STOCK -> StatusPaidText to StatusPaidBg
                            StockStatus.LOW_STOCK -> StatusPartialText to StatusPartialBg
                            else -> StatusDueText to StatusDueBg
                        }
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(p.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text("${p.brand} • ${p.category} • ${p.packSize} • ${p.storageLocation}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    StatusBadge(st.label, fg, bg)
                                }
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("Stock: ${p.currentStock} (Min ${p.minStockAlertLevel})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text("Sell: ${CurrencyFormatter.formatInr(p.sellingPrice)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                }
                                if (p.preferredSupplierName.isNotBlank() || !p.sku.isNullOrBlank()) {
                                    Text(
                                        listOfNotNull(p.sku?.let { "SKU: $it" }, p.preferredSupplierName.takeIf { it.isNotBlank() }?.let { "Supplier: $it" }).joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (canMutate) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                        OutlinedButton(onClick = { adjustTarget = p }) { Text("Adjust Stock") }
                                        OutlinedButton(onClick = { transferTarget = p }) { Text("Transfer") }
                                        OutlinedButton(onClick = { editTarget = p }) { Text("Edit Details") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        FilterChip(selected = expiryFilter == null, onClick = { expiryFilter = null }, label = { Text("All Batches") })
                        listOf(ExpiryStatus.EXPIRING_30, ExpiryStatus.EXPIRING_60, ExpiryStatus.EXPIRING_90, ExpiryStatus.EXPIRED, ExpiryStatus.RECALLED).forEach { st ->
                            FilterChip(selected = expiryFilter == st, onClick = { expiryFilter = st }, label = { Text(st.label) })
                        }
                    }
                }
                val batches = uiState.productBatches.filter { expiryFilter == null || ExpiryStatus.fromApi(it.expiryStatus) == expiryFilter }
                if (batches.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.Inventory2, "No Batch Records", "Confirm supplier purchase entries to create FEFO batch stock.") }
                } else {
                    items(batches, key = { it.id }) { b ->
                        val st = ExpiryStatus.fromApi(b.expiryStatus)
                        val (fg, bg) = when (st) {
                            ExpiryStatus.VALID, ExpiryStatus.NO_EXPIRY -> StatusPaidText to StatusPaidBg
                            ExpiryStatus.EXPIRING_90, ExpiryStatus.EXPIRING_60 -> StatusInfoText to StatusInfoBg
                            ExpiryStatus.EXPIRING_30 -> StatusPartialText to StatusPartialBg
                            else -> StatusDueText to StatusDueBg
                        }
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("${b.productName} • Batch ${b.batchNumber}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    StatusBadge(st.label, fg, bg)
                                }
                                Text("Avail: ${b.availableQuantity} (Free: ${b.freeQuantity}) • Cost: ${CurrencyFormatter.formatInr(b.purchasePrice)}", style = MaterialTheme.typography.bodySmall)
                                Text("Mfg: ${b.manufacturingDate ?: "—"} • Exp: ${b.expiryDate ?: "None"} • Loc: ${b.storageLocation}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (canMutate) {
                                    OutlinedButton(onClick = { onToggleBatchRecall(b.id, !b.isRecalled, if (b.isRecalled) "Cleared" else "Manual safety recall") }) {
                                        Text(if (b.isRecalled) "Clear Recall" else "Recall / Block Sale")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                if (uiState.lowStockAlerts.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.WarningAmber, "Stock Levels Healthy", "All products are above their minimum stock alert thresholds.") }
                } else {
                    items(uiState.lowStockAlerts, key = { it.productId }) { alert ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = StatusPartialBg),
                            border = BorderStroke(1.dp, StatusPartialText.copy(alpha = 0.35f)),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("${alert.productName} (${alert.brand})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    StatusBadge(StockStatus.fromApi(alert.stockStatus).label, StatusDueText, StatusDueBg)
                                }
                                Text("Current: ${alert.currentStock} • Min Alert: ${alert.minStockAlertLevel} • Avg Sales: ${alert.avgSalesQuantity}/mo", style = MaterialTheme.typography.bodySmall)
                                Text("Suggested Reorder: ${alert.suggestedReorderQty} • Supplier: ${alert.preferredSupplierName.ifBlank { "Unassigned" }}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                Text("Last Purchase: ${alert.lastPurchaseDate ?: "—"}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            3 -> {
                if (uiState.stockMovements.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.History, "No Stock Movements", "Confirmed purchases, bill deductions, and adjustments appear here.") }
                } else {
                    items(uiState.stockMovements, key = { it.id }) { m ->
                        val positive = m.quantityDelta >= 0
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
                                    Text("${m.productName} • ${m.movementType.replace('_', ' ').uppercase()}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text("${m.referenceNumber} ${if (m.batchNumber.isNotBlank()) "• Batch ${m.batchNumber}" else ""} • ${m.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("By: ${m.authorizedByName.ifBlank { "System" }} • Bal: ${m.balanceAfter}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    "${if (positive) "+" else ""}${m.quantityDelta}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (positive) CreditGreen else DebitRed,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    adjustTarget?.let { p ->
        var delta by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adjustTarget = null },
            title = { Text("Adjust Stock: ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Current stock: ${p.currentStock}. Enter +qty to add or -qty to deduct.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(delta, { delta = it }, label = { Text("Quantity Delta (+/-)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(reason, { reason = it }, label = { Text("Mandatory Reason (audited)") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAdjustStock(AdjustStockRequest(p.id, null, delta.toDoubleOrNull() ?: 0.0, reason.trim())) { adjustTarget = null }
                    },
                    enabled = (delta.toDoubleOrNull() ?: 0.0) != 0.0 && reason.trim().length >= 3,
                    colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                ) { Text("Record Adjustment") }
            },
            dismissButton = { TextButton(onClick = { adjustTarget = null }) { Text("Cancel") } },
        )
    }

    transferTarget?.let { p ->
        var qty by remember { mutableStateOf("") }
        var toLoc by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { transferTarget = null },
            title = { Text("Transfer Stock: ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("From: ${p.storageLocation}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(qty, { qty = it }, label = { Text("Quantity") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(toLoc, { toLoc = it }, label = { Text("Destination Location (e.g. Godown B)") }, singleLine = true)
                    OutlinedTextField(reason, { reason = it }, label = { Text("Reason") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onTransferStock(TransferStockRequest(p.id, null, qty.toDoubleOrNull() ?: 0.0, p.storageLocation, toLoc.trim(), reason.trim())) { transferTarget = null }
                    },
                    enabled = (qty.toDoubleOrNull() ?: 0.0) > 0 && toLoc.isNotBlank(),
                    colors = agroPrimaryButtonColors(),
                ) { Text("Transfer") }
            },
            dismissButton = { TextButton(onClick = { transferTarget = null }) { Text("Cancel") } },
        )
    }

    editTarget?.let { p ->
        var category by remember { mutableStateOf(p.category) }
        var sku by remember { mutableStateOf(p.sku.orEmpty()) }
        var barcode by remember { mutableStateOf(p.barcode.orEmpty()) }
        var minAlert by remember { mutableStateOf(p.minStockAlertLevel.toString()) }
        var location by remember { mutableStateOf(p.storageLocation) }
        var cost by remember { mutableStateOf(p.purchaseCost?.toString().orEmpty()) }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("Edit Stock Details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(category, { category = it }, label = { Text("Category") }, singleLine = true)
                    OutlinedTextField(sku, { sku = it }, label = { Text("SKU") }, singleLine = true)
                    OutlinedTextField(barcode, { barcode = it }, label = { Text("Barcode") }, singleLine = true)
                    OutlinedTextField(minAlert, { minAlert = it }, label = { Text("Min Stock Alert Level") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(location, { location = it }, label = { Text("Storage Location") }, singleLine = true)
                    OutlinedTextField(cost, { cost = it }, label = { Text("Purchase Cost (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val map = mutableMapOf<String, Any?>(
                        "category" to category.trim(),
                        "sku" to sku.trim().ifBlank { null },
                        "barcode" to barcode.trim().ifBlank { null },
                        "min_stock_alert_level" to (minAlert.toDoubleOrNull() ?: 0.0),
                        "storage_location" to location.trim(),
                    )
                    cost.toDoubleOrNull()?.let { map["purchase_cost"] = it }
                    onUpdateProduct(p.id, map) { editTarget = null }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("Cancel") } },
        )
    }
}
