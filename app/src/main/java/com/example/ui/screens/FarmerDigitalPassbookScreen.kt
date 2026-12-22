package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.CreateCorrectionRequestBody
import com.example.data.model.Farmer
import com.example.data.model.FarmerPassbookResponse
import com.example.data.model.PassbookBillDetailResponse
import com.example.data.model.PassbookTransaction
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.DetailRow
import com.example.ui.components.StatusBadge
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.SoftMintContainer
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

@Composable
fun FarmerPassbookScreen(
    farmer: Farmer,
    passbook: FarmerPassbookResponse,
    selectedBillDetail: PassbookBillDetailResponse?,
    statusMessage: String?,
    errorMessage: String?,
    onFilterPassbook: (from: String?, to: String?, mode: String, sort: String) -> Unit,
    onOpenBillDetail: (String) -> Unit,
    onClearBillDetail: () -> Unit,
    onSubmitCorrection: (CreateCorrectionRequestBody, () -> Unit) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var mode by remember(passbook.statementMode) { mutableStateOf(passbook.statementMode.ifBlank { "all" }) }
    var sortOrder by remember { mutableStateOf("asc") }
    var fromDate by remember(passbook.periodFrom) { mutableStateOf(passbook.periodFrom.orEmpty()) }
    var toDate by remember(passbook.periodTo) { mutableStateOf(passbook.periodTo.orEmpty()) }
    var showCorrectionDialog by remember { mutableStateOf(false) }
    var correctionRef by remember { mutableStateOf("") }
    var correctionBillId by remember { mutableStateOf<String?>(null) }
    var correctionPaymentId by remember { mutableStateOf<String?>(null) }

    val statementModes = remember {
        listOf(
            "all" to "Complete",
            "monthly" to "Monthly",
            "date_range" to "Date Range",
            "outstanding_bills" to "Unpaid Bills",
        )
    }
    val statementLabel = when (mode) {
        "monthly" -> "Monthly Statement"
        "date_range" -> "Statement (${fromDate.ifBlank { "Start" }} to ${toDate.ifBlank { "Today" }})"
        "outstanding_bills" -> "Outstanding Bills Statement"
        else -> "Complete Account History"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Surface(color = ForestGreenDark, modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("passbook_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Digital Passbook", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Verified live ledger • ${passbook.farmerCode.ifBlank { farmer.farmerCode }}", style = MaterialTheme.typography.bodySmall, color = SoftMintContainer)
                }
                IconButton(
                    onClick = {
                        val nextSort = if (sortOrder == "asc") "desc" else "asc"
                        sortOrder = nextSort
                        onFilterPassbook(fromDate.ifBlank { null }, toDate.ifBlank { null }, mode, nextSort)
                    },
                    modifier = Modifier.testTag("passbook_sort_toggle"),
                ) {
                    Icon(Icons.Rounded.SwapVert, contentDescription = "Toggle chronological order", tint = Color.White)
                }
                IconButton(
                    onClick = { onFilterPassbook(fromDate.ifBlank { null }, toDate.ifBlank { null }, mode, sortOrder) },
                    modifier = Modifier.testTag("passbook_refresh_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh passbook", tint = Color.White)
                }
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Surface(color = StatusDueBg, modifier = Modifier.fillMaxWidth()) {
                Text(errorMessage, color = StatusDueText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
        }
        if (!statusMessage.isNullOrBlank()) {
            Surface(color = StatusPaidBg, modifier = Modifier.fillMaxWidth()) {
                Text(statusMessage, color = StatusPaidText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 1. Farmer Account Summary Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(passbook.fullName.ifBlank { farmer.fullName }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "ID: ${passbook.farmerCode.ifBlank { farmer.farmerCode }} • ${passbook.mobileNumber.ifBlank { farmer.mobileNumber }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val loc = listOf(passbook.village.ifBlank { farmer.village }, passbook.district.ifBlank { farmer.district }).filter { it.isNotBlank() }.joinToString(", ")
                                if (loc.isNotBlank()) {
                                    Text(loc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            StatusBadge(
                                label = "Read-Only",
                                textColor = StatusPaidText,
                                backgroundColor = StatusPaidBg,
                            )
                        }
                        Text(
                            "Last Transaction: ${passbook.lastTransactionDate?.take(10) ?: "—"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        DetailRow("Opening Balance", CurrencyFormatter.formatInr(passbook.openingBalance))
                        DetailRow("Total Purchases (Dr)", CurrencyFormatter.formatInr(passbook.totalPurchases), valueColor = agroDebitInk())
                        DetailRow("Total Payments (Cr)", CurrencyFormatter.formatInr(passbook.totalPayments), valueColor = CreditGreen)
                        if (passbook.creditAdjustments > 0 || passbook.debitAdjustments > 0) {
                            DetailRow(
                                "Adjustments (Cr / Dr)",
                                "-${CurrencyFormatter.formatInr(passbook.creditAdjustments)} / +${CurrencyFormatter.formatInr(passbook.debitAdjustments)}",
                                valueColor = StatusInfoText,
                            )
                        }
                        DetailRow("Available Credit Limit", CurrencyFormatter.formatInr(passbook.availableCredit), valueColor = StatusInfoText)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        DetailRow(
                            "Current Outstanding",
                            CurrencyFormatter.formatInr(passbook.outstandingBalance),
                            valueColor = if (passbook.outstandingBalance > 0) agroDebitInk() else CreditGreen,
                            boldValue = true,
                        )
                    }
                }
            }

            // 2. Digital Statement Download & Filter Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Download Statement & Filter", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(statementModes) { (key, label) ->
                                FilterChip(
                                    selected = mode == key,
                                    onClick = {
                                        mode = key
                                        onFilterPassbook(
                                            if (key == "date_range") fromDate.ifBlank { null } else null,
                                            if (key == "date_range") toDate.ifBlank { null } else null,
                                            key,
                                            sortOrder,
                                        )
                                    },
                                    label = { Text(label, maxLines = 1) },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("passbook_mode_$key"),
                                )
                            }
                        }
                        if (mode == "date_range") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = fromDate,
                                    onValueChange = { fromDate = it },
                                    label = { Text("From (YYYY-MM-DD)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = toDate,
                                    onValueChange = { toDate = it },
                                    label = { Text("To (YYYY-MM-DD)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Button(
                                onClick = { onFilterPassbook(fromDate.ifBlank { null }, toDate.ifBlank { null }, "date_range", sortOrder) },
                                colors = agroPrimaryButtonColors(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("passbook_apply_filter"),
                            ) { Text("Apply Date Range") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { PdfExporter.exportAndSharePassbookPdf(context, passbook, statementLabel) },
                                colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("passbook_download_pdf"),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = "Download PDF statement", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("PDF Statement", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { PdfExporter.printPassbookPdf(context, passbook, statementLabel) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("passbook_print_pdf"),
                            ) {
                                Icon(Icons.Rounded.Print, contentDescription = "Print passbook", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Print", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 3. Outstanding Bills (Bill-Wise Account Details)
            if (passbook.outstandingBills.isNotEmpty() || mode == "outstanding_bills") {
                item {
                    Text(
                        "Bill-Wise Outstanding (${passbook.outstandingBills.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (passbook.outstandingBills.isEmpty()) {
                    item {
                        AgroEmptyState(Icons.Rounded.AccountBalanceWallet, "All Bills Cleared", "You have no pending credit bills.")
                    }
                } else {
                    items(passbook.outstandingBills, key = { "ob_${it.id}" }) { bill ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenBillDetail(bill.id) }
                                .testTag("passbook_bill_${bill.id}"),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bill.billNumber, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            "Date: ${bill.billDate.take(10)} • Due: ${bill.dueDate?.take(10) ?: "—"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    StatusBadge(
                                        label = bill.status.replace('_', ' ').uppercase(),
                                        textColor = if (bill.amountPaid > 0) StatusPartialText else StatusDueText,
                                        backgroundColor = if (bill.amountPaid > 0) StatusPartialBg else StatusDueBg,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("Paid: ${CurrencyFormatter.formatInr(bill.amountPaid)} / ${CurrencyFormatter.formatInr(bill.totalAmount)}", style = MaterialTheme.typography.bodySmall)
                                    Text("Due: ${CurrencyFormatter.formatInr(bill.balanceDue)}", style = MaterialTheme.typography.titleSmall, color = agroDebitInk(), fontWeight = FontWeight.Bold)
                                }
                                Text("Tap to view products & payment history", style = MaterialTheme.typography.labelSmall, color = ForestGreen)
                            }
                        }
                    }
                }
            }

            // 4. Live Credit & Debit Ledger
            if (mode != "outstanding_bills") {
                item {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Live Credit & Debit Ledger", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            if (sortOrder == "asc") "Oldest → Newest" else "Newest → Oldest",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (passbook.transactions.isEmpty()) {
                    item {
                        AgroEmptyState(
                            icon = Icons.Rounded.MenuBook,
                            title = "No Passbook Transactions",
                            body = "Purchases, payments, and authorized adjustments from Sri Kumaran Agro Service will appear here automatically.",
                        )
                    }
                } else {
                    items(passbook.transactions, key = { it.id.ifBlank { "${it.txnDate}_${it.referenceNumber}" } }) { txn ->
                        PassbookLedgerRowCard(
                            txn = txn,
                            onTapBill = { billId -> onOpenBillDetail(billId) },
                            onRequestCorrection = {
                                correctionRef = txn.referenceNumber
                                correctionBillId = txn.billId
                                correctionPaymentId = txn.paymentId
                                showCorrectionDialog = true
                            },
                        )
                    }
                }
            }

            // 5. Account Verification & Contact Shop Admin
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ForestGreen)
                            Text("Account Verification & Support", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "Balances are read-only and calculated strictly from verified bills, payments, and audited adjustments. If anything looks wrong, submit a correction request.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    correctionRef = ""
                                    correctionBillId = null
                                    correctionPaymentId = null
                                    showCorrectionDialog = true
                                },
                                colors = agroPrimaryButtonColors(),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("passbook_request_correction_btn"),
                            ) {
                                Text("Request Correction", maxLines = 1)
                            }
                            if (passbook.businessPhone.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        PdfExporter.openWhatsAppChat(
                                            context,
                                            passbook.businessPhone,
                                            "Hello Sri Kumaran Agro Service, I want to verify my account (${passbook.farmerCode}). Current balance: ${CurrencyFormatter.formatInr(passbook.outstandingBalance)}.",
                                        )
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.Chat, contentDescription = "Contact shop admin", modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Contact Admin", maxLines = 1)
                                }
                            }
                        }
                        if (passbook.correctionRequests.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text("Your Recent Verification Requests", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            passbook.correctionRequests.take(5).forEach { req ->
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${req.requestCode} • ${req.requestType.replace('_', ' ')}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        Text(req.description.take(80), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (!req.adminNotes.isNullOrBlank()) {
                                            Text("Admin note: ${req.adminNotes}", style = MaterialTheme.typography.labelSmall, color = ForestGreen)
                                        }
                                    }
                                    StatusBadge(
                                        label = req.status.replace('_', ' ').uppercase(),
                                        textColor = if (req.status == "resolved") StatusPaidText else if (req.status == "rejected") StatusDueText else StatusPartialText,
                                        backgroundColor = if (req.status == "resolved") StatusPaidBg else if (req.status == "rejected") StatusDueBg else StatusPartialBg,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedBillDetail?.let { detail ->
        BillWiseDetailDialog(detail = detail, onDismiss = onClearBillDetail)
    }

    if (showCorrectionDialog) {
        FarmerCorrectionRequestDialog(
            defaultRef = correctionRef,
            onDismiss = { showCorrectionDialog = false },
            onSubmit = { type, ref, desc ->
                onSubmitCorrection(
                    CreateCorrectionRequestBody(
                        requestType = type,
                        description = desc,
                        referenceNumber = ref.ifBlank { null },
                        billId = correctionBillId,
                        paymentId = correctionPaymentId,
                    ),
                ) {
                    showCorrectionDialog = false
                }
            },
        )
    }
}

@Composable
private fun PassbookLedgerRowCard(
    txn: PassbookTransaction,
    onTapBill: (String) -> Unit,
    onRequestCorrection: () -> Unit,
) {
    val isDebit = txn.debitAmount > 0
    val (fg, bg) = when {
        txn.isReversed || txn.status.equals("cancelled", true) -> StatusPartialText to StatusPartialBg
        isDebit -> StatusDueText to StatusDueBg
        else -> StatusPaidText to StatusPaidBg
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !txn.billId.isNullOrBlank()) { txn.billId?.let(onTapBill) },
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(txn.referenceNumber.ifBlank { txn.txnType }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("${txn.txnDate.take(10)} • ${txn.txnType}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusBadge(label = txn.status, textColor = fg, backgroundColor = bg)
            }
            if (txn.description.isNotBlank()) {
                Text(txn.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (isDebit) "Dr ${CurrencyFormatter.formatInr(txn.debitAmount)}" else "Cr ${CurrencyFormatter.formatInr(txn.creditAmount)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isDebit) agroDebitInk() else CreditGreen,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Bal: ${CurrencyFormatter.formatInr(txn.runningBalance)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (!txn.billId.isNullOrBlank()) {
                    Text("Tap to view bill items & payments", style = MaterialTheme.typography.labelSmall, color = ForestGreen)
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                TextButton(onClick = onRequestCorrection) {
                    Text("Verify", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun BillWiseDetailDialog(
    detail: PassbookBillDetailResponse,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.ReceiptLong, contentDescription = null, tint = ForestGreen)
                Text("Bill ${detail.billNumber}", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                item {
                    DetailRow("Bill Date", detail.billDate.take(10))
                    DetailRow("Due Date", detail.dueDate?.take(10) ?: "—")
                    DetailRow("Status", detail.status.replace('_', ' ').uppercase())
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("Products (${detail.items.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
                items(detail.items, key = { it.id.ifBlank { it.productName } }) { item ->
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.productName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text("${item.quantity} × ${CurrencyFormatter.formatInr(item.unitPrice)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(CurrencyFormatter.formatInr(item.lineTotal), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    }
                }
                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    DetailRow("Total Amount", CurrencyFormatter.formatInr(detail.totalAmount), boldValue = true)
                    DetailRow("Amount Paid", CurrencyFormatter.formatInr(detail.amountPaid), valueColor = CreditGreen)
                    DetailRow(
                        "Remaining Balance",
                        CurrencyFormatter.formatInr(detail.remainingBalance),
                        valueColor = if (detail.remainingBalance > 0) agroDebitInk() else CreditGreen,
                        boldValue = true,
                    )
                }
                if (detail.paymentHistory.isNotEmpty()) {
                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text("Payment History (${detail.paymentHistory.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    items(detail.paymentHistory, key = { it.paymentId.ifBlank { it.receiptNumber } }) { pay ->
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pay.receiptNumber, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text("${pay.paymentDate} • ${pay.paymentMode.uppercase()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(CurrencyFormatter.formatInr(pay.allocatedAmount), style = MaterialTheme.typography.bodySmall, color = CreditGreen, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, colors = agroPrimaryButtonColors()) { Text("Close") }
        },
    )
}

@Composable
private fun FarmerCorrectionRequestDialog(
    defaultRef: String,
    onDismiss: () -> Unit,
    onSubmit: (type: String, ref: String, description: String) -> Unit,
) {
    var reqType by remember { mutableStateOf("balance_check") }
    var refNo by remember(defaultRef) { mutableStateOf(defaultRef) }
    var desc by remember { mutableStateOf("") }
    val types = listOf(
        "balance_check" to "Balance",
        "bill_mismatch" to "Bill Issue",
        "payment_missing" to "Payment",
        "wrong_entry" to "Wrong Entry",
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Request Account Verification") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(types) { (key, label) ->
                        FilterChip(
                            selected = reqType == key,
                            onClick = { reqType = key },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = refNo,
                    onValueChange = { refNo = it },
                    label = { Text("Bill / Receipt No (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Explain what needs verification") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("correction_description_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(reqType, refNo.trim(), desc.trim()) },
                enabled = desc.trim().length >= 5,
                colors = agroPrimaryButtonColors(),
                modifier = Modifier.testTag("correction_submit_button"),
            ) {
                Text("Submit Request")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
