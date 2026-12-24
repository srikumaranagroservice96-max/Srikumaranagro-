package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.localization.stringsFor
import com.example.data.model.AppLanguage
import com.example.data.model.Farmer
import com.example.data.model.LedgerEntry
import com.example.data.model.Payment
import com.example.data.model.PaymentMode
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter
import com.example.util.PdfExporter

@Composable
fun AccountLedgerScreen(
    farmer: Farmer,
    uiState: MainUiState,
) {
    val s = stringsFor(uiState.language)
    val context = LocalContext.current
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Ledger, 1 = Payments

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = s.myAccountStatement,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        PdfExporter.exportAndShareLedgerPdf(
                            context, farmer, uiState.ledgerEntries, uiState.bills, uiState.payments,
                        ).onFailure { err ->
                            android.widget.Toast.makeText(
                                context,
                                err.message ?: "Unable to export statement PDF.",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("download_statement_button"),
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("PDF")
                }
                OutlinedButton(
                    onClick = {
                        PdfExporter.printLedgerStatementPdf(
                            context, farmer, uiState.ledgerEntries, uiState.bills, uiState.payments,
                        ).onFailure { err ->
                            android.widget.Toast.makeText(
                                context,
                                err.message ?: "Unable to print statement PDF.",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("print_statement_button"),
                ) {
                    Text(s.printStatement, maxLines = 1)
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        // Opening / Closing Balance Banner
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ForestGreen),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Text(s.openingBalance, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primaryContainer)
                        Text(
                            CurrencyFormatter.formatInr(farmer.openingBalance),
                            style = MaterialTheme.typography.titleLarge,
                            color = androidx.compose.ui.graphics.Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(s.closingBalance, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primaryContainer)
                        Text(
                            CurrencyFormatter.formatInr(farmer.outstandingBalance),
                            style = MaterialTheme.typography.titleLarge,
                            color = androidx.compose.ui.graphics.Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (!farmer.paymentDueDate.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${s.paymentDueDate}: ${farmer.paymentDueDate}",
                        style = MaterialTheme.typography.labelMedium,
                        color = androidx.compose.ui.graphics.Color(0xFFFEF3C7),
                    )
                }
                val summary = uiState.farmerAccountSummary
                if (summary != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.22f))
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Text(
                                if (uiState.language == AppLanguage.TAMIL) "மொத்த கொள்முதல்" else "Total Purchases",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            )
                            Text(
                                CurrencyFormatter.formatInr(summary.totalPurchases),
                                style = MaterialTheme.typography.titleSmall,
                                color = androidx.compose.ui.graphics.Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (uiState.language == AppLanguage.TAMIL) "மொத்த கட்டணம்" else "Total Payments",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            )
                            Text(
                                CurrencyFormatter.formatInr(summary.totalPayments),
                                style = MaterialTheme.typography.titleSmall,
                                color = androidx.compose.ui.graphics.Color(0xFFBBF7D0),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (uiState.language == AppLanguage.TAMIL) "காலதாமதம்" else "Overdue Amount",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            )
                            Text(
                                CurrencyFormatter.formatInr(summary.overdueAmount),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (summary.overdueAmount > 0.01) androidx.compose.ui.graphics.Color(0xFFFECACA) else androidx.compose.ui.graphics.Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (!summary.lastPaymentDate.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = (if (uiState.language == AppLanguage.TAMIL) "கடைசி கட்டணம்: " else "Last Payment: ") +
                                CurrencyFormatter.formatDateShort(summary.lastPaymentDate),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        )
                    }
                }
            }
        }

        val dueBills = uiState.farmerAccountSummary?.billDueDates.orEmpty()
        if (dueBills.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth().testTag("bill_due_dates_card"),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (uiState.language == AppLanguage.TAMIL) "பில் கெடு தேதிகள்" else "Bill-wise Due Dates",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    dueBills.take(4).forEach { bd ->
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "#${bd.billNumber} • ${CurrencyFormatter.formatDateShort(bd.dueDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (bd.isOverdue) com.example.ui.theme.agroDebitInk() else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                CurrencyFormatter.formatInr(bd.balanceDue) + if (bd.isOverdue) " (${bd.daysFromDue}d late)" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (bd.isOverdue) com.example.ui.theme.agroDebitInk() else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                modifier = Modifier.testTag("tab_ledger"),
            ) { Text(s.ledgerTab) }
            SegmentedButton(
                selected = activeTab == 1,
                onClick = { activeTab = 1 },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                modifier = Modifier.testTag("tab_payments"),
            ) { Text(s.paymentsTab) }
        }
        Spacer(modifier = Modifier.height(10.dp))

        if (activeTab == 0) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = s.accountingRuleNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            if (uiState.ledgerEntries.isEmpty()) {
                AgroEmptyState(
                    icon = Icons.Rounded.AccountBalanceWallet,
                    title = s.emptyLedgerTitle,
                    body = s.emptyLedgerBody,
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(uiState.ledgerEntries, key = { it.id }) { entry ->
                        LedgerEntryCard(entry = entry, language = uiState.language)
                    }
                }
            }
        } else {
            if (uiState.payments.isEmpty()) {
                AgroEmptyState(
                    icon = Icons.Rounded.Payments,
                    title = s.emptyPaymentsTitle,
                    body = s.emptyPaymentsBody,
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(uiState.payments, key = { it.id }) { payment ->
                        PaymentCard(payment = payment, language = uiState.language)
                    }
                }
            }
        }
    }
}

@Composable
fun LedgerEntryCard(entry: LedgerEntry, language: AppLanguage) {
    val s = stringsFor(language)
    val isDebit = entry.debitAmount > 0
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (isDebit) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                        contentDescription = if (isDebit) s.debitLabel else s.creditLabel,
                        tint = if (isDebit) DebitRed else CreditGreen,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(entry.referenceNumber, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            CurrencyFormatter.formatDateShort(entry.txnDate),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = if (isDebit) "+ ${CurrencyFormatter.formatInr(entry.debitAmount)}" else "- ${CurrencyFormatter.formatInr(entry.creditAmount)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isDebit) DebitRed else CreditGreen,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(entry.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (isDebit) s.debitLabel else s.creditLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isDebit) DebitRed else CreditGreen,
                )
                Text(
                    text = "${s.runningBalance}: ${CurrencyFormatter.formatInr(entry.runningBalance)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun PaymentCard(payment: Payment, language: AppLanguage) {
    val s = stringsFor(language)
    val mode = PaymentMode.fromApi(payment.paymentMode)
    val confirmed = payment.status.equals("confirmed", ignoreCase = true)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Text(payment.receiptNumber, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        CurrencyFormatter.formatDateShort(payment.paymentDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusBadge(
                    label = if (confirmed) s.confirmed else s.pendingConfirmation,
                    textColor = if (confirmed) StatusPaidText else StatusPartialText,
                    backgroundColor = if (confirmed) StatusPaidBg else StatusPartialBg,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Text(s.paymentMode, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (language == AppLanguage.TAMIL) mode.displayTa else mode.displayEn, style = MaterialTheme.typography.bodyMedium)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(s.amountPaid, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(CurrencyFormatter.formatInr(payment.amountPaid), style = MaterialTheme.typography.titleMedium, color = agroCreditInk(), fontWeight = FontWeight.Bold)
                }
            }
            if (!payment.referenceNote.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(payment.referenceNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${s.remainingAfter}: ${CurrencyFormatter.formatInr(payment.balanceAfter)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
