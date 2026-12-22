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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.Farmer
import com.example.data.model.OfflineBillDraft
import com.example.data.model.OfflineCatalogItem
import com.example.data.model.OfflineDraftLine
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.DetailRow
import com.example.ui.components.StatusBadge
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.util.CurrencyFormatter

@Composable
fun AdminOfflineBillingPane(
    isOnline: Boolean,
    farmers: List<Farmer>,
    catalog: List<OfflineCatalogItem>,
    catalogSnapshotAt: String,
    drafts: List<OfflineBillDraft>,
    onSaveDraft: (String, String, List<OfflineDraftLine>, Double, String, String) -> Unit,
    onSyncNow: () -> Unit,
    onRetryDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit,
) {
    var farmerIdInput by remember { mutableStateOf("") }
    var selectedProduct by remember { mutableStateOf<OfflineCatalogItem?>(null) }
    var qtyText by remember { mutableStateOf("1") }
    var paidText by remember { mutableStateOf("0") }
    var paymentMode by remember { mutableStateOf("credit") }
    var notes by remember { mutableStateOf("") }
    var localWarning by remember { mutableStateOf<String?>(null) }
    val draftLines = remember { mutableStateListOf<OfflineDraftLine>() }

    val pendingCount = drafts.count { it.syncStatus == "pending_sync" }
    val matchedFarmer = remember(farmers, farmerIdInput) {
        farmers.firstOrNull {
            it.id == farmerIdInput.trim() || it.farmerCode.equals(farmerIdInput.trim(), ignoreCase = true)
        }
    }
    val estTotal = draftLines.sumOf { it.estimatedTotal }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isOnline) StatusPaidBg else StatusPartialBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            if (isOnline) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                            null,
                            tint = if (isOnline) StatusPaidText else StatusPartialText,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                if (isOnline) "Online — Ready to Sync" else "Offline Mode — Draft Bills Only",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isOnline) StatusPaidText else StatusPartialText,
                            )
                            Text(
                                "Catalog snapshot: ${catalogSnapshotAt.ifBlank { "Not yet synced" }.take(16)}  •  Pending: $pendingCount",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isOnline) StatusPaidText else StatusPartialText,
                            )
                        }
                    }
                    Button(
                        onClick = onSyncNow,
                        enabled = isOnline && pendingCount > 0,
                        colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                        modifier = Modifier.height(48.dp).testTag("sync_offline_drafts_btn"),
                    ) {
                        Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sync")
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Create Offline Draft Bill", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Official bill number, stock deduction, credit check, and ledger posting happen strictly on the server during sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = farmerIdInput,
                        onValueChange = { farmerIdInput = it },
                        label = { Text("Farmer ID (Code or UUID)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("offline_farmer_input"),
                    )
                    if (matchedFarmer != null) {
                        Text(
                            "Matched: ${matchedFarmer.fullName} (${matchedFarmer.farmerCode})",
                            style = MaterialTheme.typography.bodySmall,
                            color = agroCreditInk(),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    if (catalog.isEmpty()) {
                        Text(
                            "No cached catalog yet. Connect once to download products for offline drafting.",
                            style = MaterialTheme.typography.bodySmall,
                            color = agroDebitInk(),
                        )
                    } else {
                        Text("Select Cached Product", style = MaterialTheme.typography.labelLarge)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            catalog.take(40).forEach { prod ->
                                FilterChip(
                                    selected = selectedProduct?.id == prod.id,
                                    onClick = {
                                        selectedProduct = prod
                                        localWarning = null
                                    },
                                    label = { Text("${prod.name} (${prod.currentStock})") },
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = qtyText,
                                onValueChange = { qtyText = it },
                                label = { Text("Qty") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    val p = selectedProduct ?: return@Button
                                    val q = qtyText.toDoubleOrNull() ?: 0.0
                                    if (q <= 0) {
                                        localWarning = "Enter quantity greater than 0."
                                    } else if (q > p.currentStock) {
                                        localWarning = "Quantity exceeds last cached stock (${p.currentStock})."
                                    } else {
                                        draftLines.add(
                                            OfflineDraftLine(
                                                productId = p.id,
                                                productName = p.name,
                                                quantity = q,
                                                unitPrice = p.sellingPrice,
                                                gstPercent = if (p.isGstExempt) 0.0 else p.gstPercent,
                                            ),
                                        )
                                        qtyText = "1"
                                        localWarning = null
                                    }
                                },
                                enabled = selectedProduct != null,
                                colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                modifier = Modifier.height(52.dp),
                            ) {
                                Icon(Icons.Rounded.Add, null)
                                Text("Add")
                            }
                        }
                    }

                    localWarning?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = agroDebitInk())
                    }

                    if (draftLines.isNotEmpty()) {
                        HorizontalDivider()
                        draftLines.forEachIndexed { idx, line ->
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    "${line.productName} × ${line.quantity} (${CurrencyFormatter.formatInr(line.estimatedTotal)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { draftLines.removeAt(idx) }) {
                                    Icon(Icons.Rounded.Delete, "Remove line", tint = DebitRed)
                                }
                            }
                        }
                        DetailRow("Estimated Total (subject to server price)", CurrencyFormatter.formatInr(estTotal), boldValue = true)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = paidText,
                            onValueChange = { paidText = it },
                            label = { Text("Paid at Counter (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("cash" to "Cash", "upi" to "UPI", "credit" to "Credit").forEach { (k, l) ->
                            FilterChip(selected = paymentMode == k, onClick = { paymentMode = k }, label = { Text(l) })
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            onSaveDraft(
                                matchedFarmer?.id ?: farmerIdInput.trim(),
                                matchedFarmer?.let { "${it.fullName} (${it.farmerCode})" } ?: farmerIdInput.trim(),
                                draftLines.toList(),
                                paidText.toDoubleOrNull() ?: 0.0,
                                paymentMode,
                                notes,
                            )
                            draftLines.clear()
                            paidText = "0"
                            notes = ""
                        },
                        enabled = farmerIdInput.isNotBlank() && draftLines.isNotEmpty(),
                        colors = agroPrimaryButtonColors(),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("save_offline_draft_btn"),
                    ) { Text("Save Draft as Pending Sync") }
                }
            }
        }

        item { Text("Offline Draft Queue (${drafts.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }

        if (drafts.isEmpty()) {
            item {
                AgroEmptyState(
                    Icons.Rounded.CloudDone,
                    "No Offline Drafts",
                    "Draft bills created during network outages appear here until safely synced.",
                )
            }
        } else {
            items(drafts, key = { it.idempotencyKey }) { d ->
                val (bg, fg) = when (d.syncStatus) {
                    "synced", "duplicate" -> StatusPaidBg to StatusPaidText
                    "rejected" -> StatusDueBg to StatusDueText
                    else -> StatusPartialBg to StatusPartialText
                }
                Card(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(d.farmerLabel.ifBlank { d.farmerId }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    "${d.items.size} items • Est. ${CurrencyFormatter.formatInr(d.estimatedGrandTotal)} • ${d.createdOfflineAt.take(16).replace('T', ' ')}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            StatusBadge(d.syncStatus.replace('_', ' ').uppercase(), fg, bg)
                        }
                        if (d.serverBillNumber.isNotBlank()) {
                            Text("Confirmed Bill: ${d.serverBillNumber}", style = MaterialTheme.typography.bodySmall, color = agroCreditInk(), fontWeight = FontWeight.Bold)
                        }
                        if (d.errorMessage.isNotBlank()) {
                            Surface(shape = RoundedCornerShape(8.dp), color = StatusDueBg, modifier = Modifier.fillMaxWidth()) {
                                Text("Validation Error: ${d.errorMessage}", style = MaterialTheme.typography.bodySmall, color = StatusDueText, modifier = Modifier.padding(8.dp))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (d.syncStatus == "rejected") {
                                Button(
                                    onClick = { onRetryDraft(d.idempotencyKey) },
                                    colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                    modifier = Modifier.height(48.dp),
                                ) { Text("Retry Sync") }
                            }
                            if (d.syncStatus != "synced" && d.syncStatus != "duplicate") {
                                OutlinedButton(
                                    onClick = { onDeleteDraft(d.idempotencyKey) },
                                    modifier = Modifier.height(48.dp),
                                ) { Text("Discard Draft") }
                            }
                        }
                    }
                }
            }
        }
    }
}
