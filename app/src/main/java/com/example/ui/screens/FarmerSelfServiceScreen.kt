package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.Farmer
import com.example.data.model.FarmerCertificatesResponse
import com.example.data.model.FarmerPassbookResponse
import com.example.data.model.FarmerQrIdResponse
import com.example.data.model.PublicBillVerificationResponse
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.DetailRow
import com.example.ui.components.StatusBadge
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
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.util.CurrencyFormatter
import com.example.util.Phase9Exporter
import com.example.util.QrCodeUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FarmerPassbookScreen(
    farmer: Farmer,
    passbook: FarmerPassbookResponse,
    statusMessage: String?,
    errorMessage: String?,
    onFilterDates: (String?, String?) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var fromDate by remember { mutableStateOf(passbook.periodFrom.orEmpty()) }
    var toDate by remember { mutableStateOf(passbook.periodTo.orEmpty()) }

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
                    Text("Read-only verified ledger • ${passbook.farmerCode.ifBlank { farmer.farmerCode }}", style = MaterialTheme.typography.bodySmall, color = SoftMintContainer)
                }
                IconButton(onClick = { onFilterDates(fromDate.ifBlank { null }, toDate.ifBlank { null }) }) {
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
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = passbook.fullName.ifBlank { farmer.fullName },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Farmer ID: ${passbook.farmerCode.ifBlank { farmer.farmerCode }}  •  Last Txn: ${passbook.lastTransactionDate?.take(10) ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        DetailRow("Opening Balance", CurrencyFormatter.formatInr(passbook.openingBalance))
                        DetailRow("Total Purchases (Debit)", CurrencyFormatter.formatInr(passbook.totalPurchases), valueColor = DebitRed)
                        DetailRow("Total Payments (Credit)", CurrencyFormatter.formatInr(passbook.totalPayments), valueColor = CreditGreen)
                        DetailRow("Available Credit Limit", CurrencyFormatter.formatInr(passbook.availableCredit), valueColor = StatusInfoText)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        DetailRow(
                            "Closing / Outstanding",
                            CurrencyFormatter.formatInr(passbook.closingBalance),
                            valueColor = if (passbook.closingBalance > 0) DebitRed else CreditGreen,
                            boldValue = true,
                        )
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Filter by Date (YYYY-MM-DD)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = fromDate,
                                onValueChange = { fromDate = it },
                                label = { Text("From") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = toDate,
                                onValueChange = { toDate = it },
                                label = { Text("To") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    fromDate = ""
                                    toDate = ""
                                    onFilterDates(null, null)
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) { Text("All") }
                            Button(
                                onClick = { onFilterDates(fromDate.ifBlank { null }, toDate.ifBlank { null }) },
                                colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("passbook_apply_filter"),
                            ) { Text("Apply") }
                        }
                    }
                }
            }

            if (passbook.transactions.isEmpty()) {
                item {
                    AgroEmptyState(
                        icon = Icons.Rounded.MenuBook,
                        title = "No Passbook Transactions",
                        body = "Bills and recorded payments from Sri Kumaran Agro Service will appear here automatically.",
                    )
                }
            } else {
                items(passbook.transactions, key = { it.id.ifBlank { "${it.txnDate}_${it.referenceNumber}" } }) { txn ->
                    val isDebit = txn.debitAmount > 0
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(txn.referenceNumber.ifBlank { txn.txnType }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(txn.txnDate.take(10), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusBadge(
                                    label = txn.status,
                                    textColor = if (isDebit) StatusDueText else StatusPaidText,
                                    backgroundColor = if (isDebit) StatusDueBg else StatusPaidBg,
                                )
                            }
                            if (txn.description.isNotBlank()) {
                                Text(txn.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = if (isDebit) "Dr ${CurrencyFormatter.formatInr(txn.debitAmount)}" else "Cr ${CurrencyFormatter.formatInr(txn.creditAmount)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isDebit) DebitRed else CreditGreen,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Bal: ${CurrencyFormatter.formatInr(txn.runningBalance)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FarmerQrIdScreen(
    qrId: FarmerQrIdResponse,
    statusMessage: String?,
    errorMessage: String?,
    onRegenerate: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var showConfirmRegen by remember { mutableStateOf(false) }
    val qrBitmap = remember(qrId.qrToken) {
        if (qrId.qrToken.isNotBlank()) QrCodeUtil.generateQrImageBitmap(qrId.qrToken, 512) else null
    }
    val active = qrId.isActive && qrId.qrStatus == "active"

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
                IconButton(onClick = onBack, modifier = Modifier.testTag("qr_id_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Farmer Digital QR ID", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Show this card at the shop counter", style = MaterialTheme.typography.bodySmall, color = SoftMintContainer)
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.5.dp, ForestGreen.copy(alpha = 0.35f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Brush.linearGradient(listOf(ForestGreenDark, ForestGreen)))
                                .padding(18.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column {
                                    Text("SRI KUMARAN AGRO SERVICE", style = MaterialTheme.typography.labelLarge, color = SoftMintContainer, fontWeight = FontWeight.Bold)
                                    Text("Official Farmer Digital ID", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
                                }
                                StatusBadge(
                                    label = if (active) "ACTIVE" else "REVOKED",
                                    textColor = if (active) StatusPaidText else StatusDueText,
                                    backgroundColor = if (active) StatusPaidBg else StatusDueBg,
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                        ) {
                            Text(
                                text = qrId.fullName.ifBlank { "Farmer Account" },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            StatusBadge(
                                label = "ID: ${qrId.farmerCode.ifBlank { "—" }}",
                                textColor = ForestGreenDark,
                                backgroundColor = SoftMintContainer,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Mobile: ${qrId.maskedMobile.ifBlank { "—" }}  •  ${listOf(qrId.village, qrId.district).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "—" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            Spacer(modifier = Modifier.height(18.dp))
                            if (qrBitmap != null && active) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.size(220.dp),
                                ) {
                                    Image(
                                        bitmap = qrBitmap,
                                        contentDescription = "Farmer Digital QR Code",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = StatusDueBg,
                                    modifier = Modifier.size(220.dp),
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(16.dp),
                                    ) {
                                        Icon(Icons.Rounded.QrCode2, null, tint = StatusDueText, modifier = Modifier.size(48.dp))
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = if (qrId.qrToken.isBlank()) "Loading QR ID..." else "QR ID is inactive or revoked. Tap Regenerate.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StatusDueText,
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Security note: This QR holds only a revocable token — no phone number, password, OTP, or balance data.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { Phase9Exporter.exportFarmerIdCardPdf(context, qrId, printDirectly = false) },
                        enabled = qrId.qrToken.isNotBlank() && active,
                        colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(50.dp).testTag("download_farmer_qr_pdf"),
                    ) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("PDF Card", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { Phase9Exporter.exportFarmerIdCardPdf(context, qrId, printDirectly = true) },
                        enabled = qrId.qrToken.isNotBlank() && active,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(50.dp).testTag("print_farmer_qr_card"),
                    ) {
                        Icon(Icons.Rounded.Print, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Print", maxLines = 1)
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = { showConfirmRegen = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("regenerate_farmer_qr_btn"),
                ) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Regenerate QR Code (Revokes Old QR)")
                }
            }
        }
    }

    if (showConfirmRegen) {
        AlertDialog(
            onDismissRequest = { showConfirmRegen = false },
            title = { Text("Regenerate Farmer QR ID?") },
            text = { Text("Your current QR code will stop working immediately and a new secure token will be issued.") },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmRegen = false
                        onRegenerate()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                ) { Text("Regenerate") }
            },
            dismissButton = { TextButton(onClick = { showConfirmRegen = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun FarmerCertificatesScreen(
    farmer: Farmer,
    response: FarmerCertificatesResponse,
    statusMessage: String?,
    errorMessage: String?,
    onRequestCertificate: (String?, String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var periodFrom by remember { mutableStateOf("") }
    var asOfDate by remember { mutableStateOf(today) }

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
                IconButton(onClick = onBack, modifier = Modifier.testTag("certs_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Account Balance Certificates", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Verified ledger balance statements", style = MaterialTheme.typography.bodySmall, color = SoftMintContainer)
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
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Request New Certificate", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Balances are computed directly from your verified ledger up to the selected date.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = periodFrom,
                                onValueChange = { periodFrom = it },
                                label = { Text("From (Optional)") },
                                placeholder = { Text("YYYY-MM-DD") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = asOfDate,
                                onValueChange = { asOfDate = it },
                                label = { Text("As-Of Date") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Button(
                            onClick = { onRequestCertificate(periodFrom.ifBlank { null }, asOfDate.ifBlank { today }) },
                            colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("request_certificate_button"),
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, null, Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Generate / Request Certificate")
                        }
                    }
                }
            }

            if (response.items.isEmpty()) {
                item {
                    AgroEmptyState(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        title = "No Certificates Yet",
                        body = "Request an official account balance certificate for bank, society, or personal records.",
                    )
                }
            } else {
                items(response.items, key = { it.id }) { cert ->
                    val (bg, fg) = when (cert.status.lowercase()) {
                        "approved" -> StatusPaidBg to StatusPaidText
                        "rejected" -> StatusDueBg to StatusDueText
                        else -> StatusPartialBg to StatusPartialText
                    }
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(cert.certificateRef, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                StatusBadge(cert.status.uppercase(), fg, bg)
                            }
                            Text(
                                text = "Period: ${cert.periodFrom ?: "Inception"} → ${cert.periodTo}  •  As of ${cert.asOfDate}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            DetailRow("Closing Balance", CurrencyFormatter.formatInr(cert.closingBalance), boldValue = true)
                            if (cert.approvalNotes.isNotBlank()) {
                                Text("Note: ${cert.approvalNotes}", style = MaterialTheme.typography.bodySmall, color = StatusInfoText)
                            }
                            if (cert.status.equals("approved", ignoreCase = true)) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(
                                    onClick = { Phase9Exporter.exportCertificatePdf(context, farmer, cert, response) },
                                    colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("download_cert_${cert.certificateRef}"),
                                ) {
                                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Download Certificate PDF")
                                }
                            } else {
                                Text(
                                    text = if (cert.status.equals("pending", true)) "Awaiting Admin approval before PDF download." else "This request was declined.",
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

@Composable
fun BillVerificationDialog(
    result: PublicBillVerificationResponse,
    onDismiss: () -> Unit,
) {
    val (icon, title, tint, bg) = when (result.verificationStatus) {
        "VALID_INVOICE" -> Quad(Icons.Rounded.CheckCircle, "Verified Authentic Invoice", StatusPaidText, StatusPaidBg)
        "CANCELLED_INVOICE" -> Quad(Icons.Rounded.WarningAmber, "Cancelled Invoice", StatusPartialText, StatusPartialBg)
        "INVOICE_NOT_FOUND" -> Quad(Icons.Rounded.ErrorOutline, "Invoice Not Found", StatusDueText, StatusDueBg)
        else -> Quad(Icons.Rounded.ErrorOutline, "Verification Unavailable", StatusInfoText, StatusInfoBg)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(icon, null, tint = tint, modifier = Modifier.size(34.dp)) },
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(10.dp), color = bg, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = result.verificationStatus.replace('_', ' '),
                        color = tint,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                DetailRow("Business", result.businessName)
                if (result.billNumber.isNotBlank()) DetailRow("Bill Number", result.billNumber, boldValue = true)
                if (result.billDate.isNotBlank()) DetailRow("Bill Date", result.billDate)
                if (result.billTotal != null) DetailRow("Bill Total", CurrencyFormatter.formatInr(result.billTotal))
                if (result.paymentStatus.isNotBlank()) DetailRow("Payment Status", result.paymentStatus.uppercase())
                Text(
                    text = "For farmer privacy, personal contact details and ledger history are never shown during bill verification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = HarvestGold),
            ) { Text("Close") }
        },
    )
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
