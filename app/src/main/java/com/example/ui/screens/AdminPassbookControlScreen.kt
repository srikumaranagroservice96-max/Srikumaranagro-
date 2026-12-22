package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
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
import com.example.data.model.AccountCorrectionRequest
import com.example.data.model.AdminPassbookAdjustmentRequest
import com.example.data.model.Farmer
import com.example.data.model.FarmerPassbookResponse
import com.example.data.model.PassbookTransaction
import com.example.data.model.UserRole
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.DetailRow
import com.example.ui.components.StatusBadge
import com.example.ui.theme.CreditGreen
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
import com.example.util.CurrencyFormatter
import com.example.util.PdfExporter
import java.util.UUID
import kotlin.math.abs

@Composable
fun AdminPassbookControlPane(
    role: UserRole,
    farmers: List<Farmer>,
    selectedPassbook: FarmerPassbookResponse?,
    correctionRequests: List<AccountCorrectionRequest>,
    isLoading: Boolean,
    onOpenFarmerPassbook: (farmerId: String, mode: String, from: String?, to: String?, sort: String) -> Unit,
    onRecordAdjustment: (farmerId: String, AdminPassbookAdjustmentRequest, () -> Unit) -> Unit,
    onReverseEntry: (farmerId: String, entryId: String, reason: String, () -> Unit) -> Unit,
    onResolveCorrection: (id: String, status: String, notes: String, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    var subTab by remember { mutableIntStateOf(0) } // 0=Ledger, 1=Bills, 2=Requests
    var search by remember { mutableStateOf("") }
    var showAdjustDialog by remember { mutableStateOf(false) }
    var reverseTarget by remember { mutableStateOf<PassbookTransaction?>(null) }
    var reviewTarget by remember { mutableStateOf<AccountCorrectionRequest?>(null) }

    val canAdjust = role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER
    val canReverse = role == UserRole.MASTER_ADMIN
    val canExportCsv = role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER || role == UserRole.BILLING_STAFF

    val filteredFarmers = remember(farmers, search) {
        farmers.filter {
            search.isBlank() ||
                it.fullName.contains(search, ignoreCase = true) ||
                it.farmerCode.contains(search, ignoreCase = true) ||
                it.mobileNumber.contains(search)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf("Ledger", "Bills", "Requests (${correctionRequests.count { it.status == "open" }})").forEachIndexed { idx, label ->
                item {
                    FilterChip(
                        selected = subTab == idx,
                        onClick = { subTab = idx },
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("admin_pb_tab_$idx"),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (subTab == 2) {
            AdminCorrectionRequestsTab(
                canReview = canAdjust,
                requests = correctionRequests,
                onReview = { reviewTarget = it },
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search farmer account, mobile, or code...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search farmers") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_pb_search"),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filteredFarmers.take(15), key = { it.id }) { f ->
                            FilterChip(
                                selected = selectedPassbook?.farmerId == f.id,
                                onClick = { onOpenFarmerPassbook(f.id, "all", null, null, "asc") },
                                label = { Text("${f.fullName} (${f.farmerCode})", maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }

                if (selectedPassbook == null) {
                    item {
                        AgroEmptyState(
                            icon = Icons.Rounded.MenuBook,
                            title = "Select a Farmer Account",
                            body = "Choose a farmer above (or tap Passbook from the Farmers tab) to view their live digital passbook, bills, PDFs, and audited adjustments.",
                        )
                    }
                } else {
                    item {
                        val isBalanced = abs(selectedPassbook.balanceDrift) < 0.01
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(selectedPassbook.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${selectedPassbook.farmerCode} • ${selectedPassbook.mobileNumber} • ${selectedPassbook.village}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { onOpenFarmerPassbook(selectedPassbook.farmerId, selectedPassbook.statementMode, null, null, "asc") }) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh passbook")
                                    }
                                }
                                StatusBadge(
                                    label = if (isBalanced) "Reconciled ✓" else "Drift: ${CurrencyFormatter.formatInr(selectedPassbook.balanceDrift)}",
                                    textColor = if (isBalanced) StatusPaidText else StatusDueText,
                                    backgroundColor = if (isBalanced) StatusPaidBg else StatusDueBg,
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                DetailRow("Opening Balance", CurrencyFormatter.formatInr(selectedPassbook.openingBalance))
                                DetailRow("Total Purchases (Dr)", CurrencyFormatter.formatInr(selectedPassbook.totalPurchases), valueColor = agroDebitInk())
                                DetailRow("Total Payments (Cr)", CurrencyFormatter.formatInr(selectedPassbook.totalPayments), valueColor = CreditGreen)
                                DetailRow(
                                    "Adjustments (Cr / Dr)",
                                    "-${CurrencyFormatter.formatInr(selectedPassbook.creditAdjustments)} / +${CurrencyFormatter.formatInr(selectedPassbook.debitAdjustments)}",
                                    valueColor = StatusInfoText,
                                )
                                DetailRow(
                                    "Outstanding Balance",
                                    CurrencyFormatter.formatInr(selectedPassbook.outstandingBalance),
                                    valueColor = if (selectedPassbook.outstandingBalance > 0) agroDebitInk() else CreditGreen,
                                    boldValue = true,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { PdfExporter.exportAndSharePassbookPdf(context, selectedPassbook, "Account Statement") },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = "Export PDF", modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("PDF", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = { PdfExporter.printPassbookPdf(context, selectedPassbook, "Account Passbook") },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Print, contentDescription = "Print Passbook", modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Print", maxLines = 1)
                                    }
                                    if (canExportCsv) {
                                        OutlinedButton(
                                            onClick = { PdfExporter.exportAndSharePassbookCsv(context, selectedPassbook) },
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Rounded.TableChart, contentDescription = "Export CSV", modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("CSV", maxLines = 1)
                                        }
                                    }
                                }
                                if (canAdjust) {
                                    Button(
                                        onClick = { showAdjustDialog = true },
                                        enabled = !isLoading,
                                        colors = agroPrimaryButtonColors(),
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("admin_pb_adjust_btn"),
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Record Authorized Adjustment")
                                    }
                                }
                            }
                        }
                    }

                    if (subTab == 0) {
                        if (selectedPassbook.transactions.isEmpty()) {
                            item {
                                AgroEmptyState(Icons.Rounded.History, "No Ledger Transactions", "Bills, payments, and adjustments will appear here.")
                            }
                        } else {
                            items(selectedPassbook.transactions, key = { it.id }) { txn ->
                                val isDebit = txn.debitAmount > 0
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(txn.referenceNumber.ifBlank { txn.txnType }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                Text("${txn.txnDate.take(10)} • ${txn.txnType}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            StatusBadge(
                                                label = txn.status,
                                                textColor = if (txn.isReversed) StatusPartialText else if (isDebit) StatusDueText else StatusPaidText,
                                                backgroundColor = if (txn.isReversed) StatusPartialBg else if (isDebit) StatusDueBg else StatusPaidBg,
                                            )
                                        }
                                        Text(txn.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            Text(
                                                if (isDebit) "Dr ${CurrencyFormatter.formatInr(txn.debitAmount)}" else "Cr ${CurrencyFormatter.formatInr(txn.creditAmount)}",
                                                color = if (isDebit) agroDebitInk() else CreditGreen,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text("Bal: ${CurrencyFormatter.formatInr(txn.runningBalance)}", fontWeight = FontWeight.SemiBold)
                                        }
                                        if (canReverse && !txn.isReversed && txn.entryType != "reversal") {
                                            OutlinedButton(
                                                onClick = { reverseTarget = txn },
                                                modifier = Modifier.heightIn(min = 48.dp).testTag("admin_pb_reverse_${txn.id}"),
                                            ) {
                                                Icon(Icons.Rounded.Undo, contentDescription = "Reverse entry", modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Reverse Entry (Audited)")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        if (selectedPassbook.outstandingBills.isEmpty()) {
                            item {
                                AgroEmptyState(Icons.Rounded.AccountBalanceWallet, "No Outstanding Bills", "All bills for this farmer are settled.")
                            }
                        } else {
                            items(selectedPassbook.outstandingBills, key = { it.id }) { b ->
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            Text(b.billNumber, fontWeight = FontWeight.Bold)
                                            Text("Due: ${CurrencyFormatter.formatInr(b.balanceDue)}", color = agroDebitInk(), fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            "Date: ${b.billDate} • Paid: ${CurrencyFormatter.formatInr(b.amountPaid)} / ${CurrencyFormatter.formatInr(b.totalAmount)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdjustDialog && selectedPassbook != null) {
        AdminAdjustmentDialog(
            farmerName = selectedPassbook.fullName,
            onDismiss = { showAdjustDialog = false },
            onConfirm = { direction, amount, reason ->
                onRecordAdjustment(
                    selectedPassbook.farmerId,
                    AdminPassbookAdjustmentRequest(
                        direction = direction,
                        amount = amount,
                        reason = reason,
                        idempotencyKey = "adj_${UUID.randomUUID()}",
                    ),
                ) {
                    showAdjustDialog = false
                }
            },
        )
    }

    reverseTarget?.let { entry ->
        if (selectedPassbook != null) {
            AdminReverseEntryDialog(
                entry = entry,
                onDismiss = { reverseTarget = null },
                onConfirm = { reason ->
                    onReverseEntry(selectedPassbook.farmerId, entry.id, reason) {
                        reverseTarget = null
                    }
                },
            )
        }
    }

    reviewTarget?.let { req ->
        AdminResolveCorrectionDialog(
            request = req,
            onDismiss = { reviewTarget = null },
            onConfirm = { status, notes ->
                onResolveCorrection(req.id, status, notes) {
                    reviewTarget = null
                }
            },
        )
    }
}

@Composable
private fun AdminCorrectionRequestsTab(
    canReview: Boolean,
    requests: List<AccountCorrectionRequest>,
    onReview: (AccountCorrectionRequest) -> Unit,
) {
    if (requests.isEmpty()) {
        AgroEmptyState(Icons.Rounded.CheckCircle, "No Verification Requests", "Farmer account correction and balance verification requests appear here.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(requests, key = { it.id }) { req ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${req.farmerName} (${req.farmerCode})", fontWeight = FontWeight.Bold)
                            Text("${req.requestCode} • ${req.requestType.replace('_', ' ')}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusBadge(
                            label = req.status.replace('_', ' ').uppercase(),
                            textColor = if (req.status == "resolved") StatusPaidText else if (req.status == "rejected") StatusDueText else StatusPartialText,
                            backgroundColor = if (req.status == "resolved") StatusPaidBg else if (req.status == "rejected") StatusDueBg else StatusPartialBg,
                        )
                    }
                    if (!req.referenceNumber.isNullOrBlank()) {
                        Text("Ref: ${req.referenceNumber}", style = MaterialTheme.typography.labelMedium, color = StatusInfoText)
                    }
                    Text(req.description, style = MaterialTheme.typography.bodySmall)
                    if (!req.adminNotes.isNullOrBlank()) {
                        Text("Admin note: ${req.adminNotes}", style = MaterialTheme.typography.labelSmall, color = ForestGreen)
                    }
                    if (canReview && req.status != "resolved" && req.status != "rejected") {
                        OutlinedButton(onClick = { onReview(req) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Review / Update Status")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminAdjustmentDialog(
    farmerName: String,
    onDismiss: () -> Unit,
    onConfirm: (direction: String, amount: Double, reason: String) -> Unit,
) {
    var direction by remember { mutableStateOf("credit") }
    var amount by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Authorized Adjustment ($farmerName)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = direction == "credit",
                        onClick = { direction = "credit" },
                        label = { Text("Credit (Reduces Due)") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                    FilterChip(
                        selected = direction == "debit",
                        onClick = { direction = "debit" },
                        label = { Text("Debit (Adds Due)") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Amount (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("adj_amount_input"),
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Audit Reason (min 5 chars)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("adj_reason_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(direction, amount.toDoubleOrNull() ?: 0.0, reason.trim()) },
                enabled = (amount.toDoubleOrNull() ?: 0.0) > 0 && reason.trim().length >= 5,
                colors = agroPrimaryButtonColors(),
                modifier = Modifier.testTag("adj_confirm_button"),
            ) { Text("Post Adjustment") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AdminReverseEntryDialog(
    entry: PassbookTransaction,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StatusDueText)
                Text("Reverse ${entry.referenceNumber}")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Creates an immutable reversal entry to cancel this transaction. Original ledger rows are never deleted.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Mandatory Reversal Reason (min 5 chars)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(reason.trim()) },
                enabled = reason.trim().length >= 5,
                colors = ButtonDefaults.buttonColors(containerColor = StatusDueText),
            ) { Text("Post Reversal") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AdminResolveCorrectionDialog(
    request: AccountCorrectionRequest,
    onDismiss: () -> Unit,
    onConfirm: (status: String, notes: String) -> Unit,
) {
    var status by remember { mutableStateOf("resolved") }
    var notes by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review ${request.requestCode}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("under_review" to "Reviewing", "resolved" to "Resolve", "rejected" to "Reject").forEach { (key, label) ->
                        FilterChip(
                            selected = status == key,
                            onClick = { status = key },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Admin Resolution Note") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(status, notes.trim()) }, colors = agroPrimaryButtonColors()) { Text("Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
