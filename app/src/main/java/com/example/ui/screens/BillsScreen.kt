package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.example.data.localization.stringsFor
import com.example.data.model.Bill
import com.example.data.model.BillStatus
import com.example.data.model.Farmer
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.DetailRow
import com.example.ui.components.StatusBadge
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter
import com.example.util.PdfExporter

@Composable
fun BillsScreen(
    farmer: Farmer,
    uiState: MainUiState,
    onSelectBill: (Bill?) -> Unit,
    onFetchBillVerifyCode: (String, Boolean, (String?) -> Unit) -> Unit,
    onVerifyBillCode: (String) -> Unit,
) {
    val selected = uiState.selectedBill
    if (selected != null) {
        BillDetailScreen(
            farmer = farmer,
            bill = selected,
            uiState = uiState,
            onBack = { onSelectBill(null) },
            onFetchBillVerifyCode = onFetchBillVerifyCode,
            onVerifyBillCode = onVerifyBillCode,
        )
        return
    }

    val s = stringsFor(uiState.language)
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<BillStatus?>(null) }

    val filteredBills = remember(uiState.bills, searchQuery, statusFilter) {
        uiState.bills.filter { bill ->
            val matchesStatus = statusFilter == null || BillStatus.fromApi(bill.status) == statusFilter
            val matchesQuery = searchQuery.isBlank() ||
                bill.billNumber.contains(searchQuery, ignoreCase = true) ||
                bill.items.any { it.productName.contains(searchQuery, ignoreCase = true) }
            matchesStatus && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = s.navBills,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text(s.searchBillHint) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bill_search_input"),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            FilterChip(
                selected = statusFilter == null,
                onClick = { statusFilter = null },
                label = { Text(s.all) },
            )
            FilterChip(
                selected = statusFilter == BillStatus.PAID,
                onClick = { statusFilter = BillStatus.PAID },
                label = { Text(s.paid) },
            )
            FilterChip(
                selected = statusFilter == BillStatus.PARTIALLY_PAID,
                onClick = { statusFilter = BillStatus.PARTIALLY_PAID },
                label = { Text(s.partiallyPaid) },
            )
            FilterChip(
                selected = statusFilter == BillStatus.CREDIT_OUTSTANDING,
                onClick = { statusFilter = BillStatus.CREDIT_OUTSTANDING },
                label = { Text(s.creditOutstanding) },
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        if (filteredBills.isEmpty()) {
            AgroEmptyState(
                icon = Icons.Rounded.ReceiptLong,
                title = s.emptyBillsTitle,
                body = s.emptyBillsBody,
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(filteredBills, key = { it.id }) { bill ->
                    BillSummaryCard(
                        bill = bill,
                        language = uiState.language,
                        onClick = { onSelectBill(bill) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BillSummaryCard(
    bill: Bill,
    language: com.example.data.model.AppLanguage,
    onClick: () -> Unit,
) {
    val s = stringsFor(language)
    val (label, textColor, bgColor) = when (BillStatus.fromApi(bill.status)) {
        BillStatus.PAID -> Triple(s.paid, StatusPaidText, StatusPaidBg)
        BillStatus.PARTIALLY_PAID -> Triple(s.partiallyPaid, StatusPartialText, StatusPartialBg)
        BillStatus.CREDIT_OUTSTANDING -> Triple(s.creditOutstanding, StatusDueText, StatusDueBg)
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("bill_card_${bill.billNumber}"),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Text(
                        text = bill.billNumber,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = CurrencyFormatter.formatDateShort(bill.billDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusBadge(label = label, textColor = textColor, backgroundColor = bgColor)
            }
            if (bill.items.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = bill.items.joinToString(", ") { "${it.productName} (${it.quantity})" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Text(s.totalAmount, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(CurrencyFormatter.formatInr(bill.totalAmount), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(s.amountPaid, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(CurrencyFormatter.formatInr(bill.amountPaid), style = MaterialTheme.typography.titleSmall, color = agroCreditInk())
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(s.balanceDue, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        CurrencyFormatter.formatInr(bill.balanceDue),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (bill.balanceDue > 0) DebitRed else CreditGreen,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun BillDetailScreen(
    farmer: Farmer,
    bill: Bill,
    uiState: MainUiState,
    onBack: () -> Unit,
    onFetchBillVerifyCode: (String, Boolean, (String?) -> Unit) -> Unit,
    onVerifyBillCode: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val s = stringsFor(uiState.language)

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Spacer(modifier = Modifier.width(6.dp))
                Column {
                    Text(bill.billNumber, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(CurrencyFormatter.formatDateShort(bill.billDate), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Products", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))
                    bill.items.forEach { item ->
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(item.productName, style = MaterialTheme.typography.titleSmall)
                                Text(CurrencyFormatter.formatInr(item.lineTotal), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = listOf(item.brand, item.packSize, "Qty: ${item.quantity} × ${CurrencyFormatter.formatInr(item.unitPrice)}", if (item.gstPercent > 0) "GST ${item.gstPercent}%" else "")
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    DetailRow(s.subtotal, CurrencyFormatter.formatInr(bill.subtotal))
                    DetailRow(s.discount, "-${CurrencyFormatter.formatInr(bill.totalDiscount)}")
                    DetailRow(s.gst, CurrencyFormatter.formatInr(bill.totalGst))
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    DetailRow(s.totalAmount, CurrencyFormatter.formatInr(bill.totalAmount), boldValue = true)
                    DetailRow(s.amountPaid, CurrencyFormatter.formatInr(bill.amountPaid), valueColor = CreditGreen)
                    DetailRow(
                        s.balanceDue,
                        CurrencyFormatter.formatInr(bill.balanceDue),
                        valueColor = if (bill.balanceDue > 0) DebitRed else CreditGreen,
                        boldValue = true,
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = {
                            onFetchBillVerifyCode(bill.id, true) { code ->
                                PdfExporter.exportAndShareBillPdf(context, farmer, bill, verificationCode = code)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("download_pdf_bill_button"),
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("PDF Bill", maxLines = 1)
                    }
                    androidx.compose.material3.OutlinedButton(
                        onClick = {
                            onFetchBillVerifyCode(bill.id, true) { code ->
                                PdfExporter.printBillPdf(context, farmer, bill, verificationCode = code)
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("print_bill_button"),
                    ) {
                        Text(s.printBill, maxLines = 1)
                    }
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        onFetchBillVerifyCode(bill.id, true) { code ->
                            if (!code.isNullOrBlank()) onVerifyBillCode(code)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("verify_bill_authenticity_button"),
                ) {
                    Text("Verify Bill QR Authenticity", maxLines = 1)
                }
            }
        }
    }
}
