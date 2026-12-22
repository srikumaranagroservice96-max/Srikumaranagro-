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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.example.data.model.StockReportType
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter
import com.example.util.InventoryReportExporter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Composable
fun AdminStockReportsPane(
    uiState: MainUiState,
    onLoadReport: (type: String, from: String?, to: String?, productId: String?, supplierId: String?) -> Unit,
) {
    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(StockReportType.CURRENT_STOCK) }
    var selectedRange by remember { mutableStateOf("All") }
    val ranges = listOf("All", "Today", "7d", "30d", "Month")
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }

    fun computeDates(label: String): Pair<String?, String?> {
        val cal = Calendar.getInstance()
        val today = dateFmt.format(cal.time)
        return when (label) {
            "Today" -> today to today
            "7d" -> { cal.add(Calendar.DAY_OF_YEAR, -6); dateFmt.format(cal.time) to today }
            "30d" -> { cal.add(Calendar.DAY_OF_YEAR, -29); dateFmt.format(cal.time) to today }
            "Month" -> { cal.set(Calendar.DAY_OF_MONTH, 1); dateFmt.format(cal.time) to today }
            else -> null to null
        }
    }

    val report = uiState.activeStockReport

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                StockReportType.entries.forEach { t ->
                    FilterChip(
                        selected = selectedType == t,
                        onClick = {
                            selectedType = t
                            val (from, to) = computeDates(selectedRange)
                            onLoadReport(t.apiValue, from, to, null, null)
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                ranges.forEach { label ->
                    FilterChip(
                        selected = selectedRange == label,
                        onClick = {
                            selectedRange = label
                            val (from, to) = computeDates(label)
                            onLoadReport(selectedType.apiValue, from, to, null, null)
                        },
                        label = { Text(label) },
                    )
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                    Column {
                        Text("${selectedType.label} Report", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("${report.rows.size} rows", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(CurrencyFormatter.formatInr(report.totalValue), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { InventoryReportExporter.exportStockReportPdf(context, selectedType.label, report, printDirectly = false) },
                    modifier = Modifier.weight(1f).testTag("export_stock_pdf"),
                ) { Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("PDF", maxLines = 1) }
                OutlinedButton(
                    onClick = { InventoryReportExporter.exportStockReportCsv(context, selectedType.label, report) },
                    modifier = Modifier.weight(1f).testTag("export_stock_csv"),
                ) { Icon(Icons.Rounded.TableChart, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Excel", maxLines = 1) }
                OutlinedButton(
                    onClick = { InventoryReportExporter.exportStockReportPdf(context, selectedType.label, report, printDirectly = true) },
                    modifier = Modifier.weight(1f).testTag("print_stock_report"),
                ) { Icon(Icons.Rounded.Print, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Print", maxLines = 1) }
            }
        }
        if (report.rows.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Analytics, "No Report Data", "Select another report type or date filter to view live inventory metrics.") }
        } else {
            itemsIndexed(report.rows, key = { idx, r -> "${idx}_${r.title}" }) { _, r ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(r.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(r.status.replace('_', ' ').uppercase(), StatusInfoText, StatusInfoBg)
                        }
                        if (r.subtitle.isNotBlank()) Text(r.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(listOf(r.metric1, r.metric2).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                            Text(CurrencyFormatter.formatInr(r.value), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}
