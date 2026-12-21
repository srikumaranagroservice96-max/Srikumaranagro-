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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminPhase9Overview
import com.example.data.model.StaffQrScanResult
import com.example.data.model.SupportConfigResponse
import com.example.data.model.UserRole
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.DetailRow
import com.example.ui.components.StatusBadge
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
import com.example.ui.viewmodel.AdminTab
import com.example.util.CurrencyFormatter

@Composable
fun AdminQrScannerPane(
    role: UserRole,
    scannedFarmer: StaffQrScanResult?,
    onScanInput: (String) -> Unit,
    onVerifyBillCode: (String) -> Unit,
    onClearScanned: () -> Unit,
    onNavigateTab: (AdminTab) -> Unit,
) {
    var farmerInput by remember { mutableStateOf("") }
    var billCodeInput by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.QrCodeScanner, null, tint = ForestGreen)
                        Text("Farmer QR / ID Lookup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Scan or paste an opaque Farmer QR token (SKF_...) or enter a Farmer ID (e.g. SKAS-F0001). Data shown is strictly scoped to ${role.apiValue.replace('_', ' ')}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = farmerInput,
                        onValueChange = { farmerInput = it },
                        label = { Text("QR Token or Farmer ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("staff_qr_lookup_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onScanInput(farmerInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("staff_qr_lookup_submit"),
                        ) { Text("Verify Farmer") }
                        if (scannedFarmer != null) {
                            OutlinedButton(
                                onClick = {
                                    farmerInput = ""
                                    onClearScanned()
                                },
                                modifier = Modifier.height(48.dp),
                            ) { Text("Clear") }
                        }
                    }
                }
            }
        }

        if (scannedFarmer != null) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.5.dp, ForestGreen.copy(alpha = 0.45f)),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Text(scannedFarmer.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "${scannedFarmer.farmerCode} • ${scannedFarmer.maskedMobile}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            StatusBadge(
                                label = if (scannedFarmer.isActive) "ACTIVE" else "INACTIVE",
                                textColor = if (scannedFarmer.isActive) StatusPaidText else StatusDueText,
                                backgroundColor = if (scannedFarmer.isActive) StatusPaidBg else StatusDueBg,
                            )
                        }
                        Text(
                            listOf(scannedFarmer.village, scannedFarmer.district).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "—" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider()

                        // Role-scoped financial rows (null means server omitted them for privacy)
                        if (scannedFarmer.outstandingBalance != null) {
                            DetailRow(
                                "Outstanding Balance",
                                CurrencyFormatter.formatInr(scannedFarmer.outstandingBalance),
                                valueColor = if (scannedFarmer.outstandingBalance > 0) DebitRed else CreditGreen,
                                boldValue = true,
                            )
                        }
                        if (scannedFarmer.creditLimit != null) {
                            DetailRow("Approved Credit Limit", CurrencyFormatter.formatInr(scannedFarmer.creditLimit))
                        }
                        if (scannedFarmer.availableCredit != null) {
                            DetailRow("Available Credit", CurrencyFormatter.formatInr(scannedFarmer.availableCredit))
                        }
                        if (!scannedFarmer.creditStatus.isNullOrBlank()) {
                            DetailRow("Credit Status", scannedFarmer.creditStatus.uppercase())
                        }
                        if (scannedFarmer.outstandingBalance == null && scannedFarmer.creditLimit == null) {
                            Text(
                                "Financial balances are hidden for your role (${role.apiValue.replace('_', ' ')}).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            if (scannedFarmer.canCreateBill) {
                                Button(
                                    onClick = { onNavigateTab(AdminTab.POS) },
                                    colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Icon(Icons.Rounded.ReceiptLong, null, Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Create Bill")
                                }
                            }
                            if (scannedFarmer.canRecordPayment) {
                                OutlinedButton(
                                    onClick = { onNavigateTab(AdminTab.PAYMENTS) },
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Payments, null, Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Record Payment")
                                }
                            }
                            if (scannedFarmer.canViewVisits) {
                                OutlinedButton(
                                    onClick = { onNavigateTab(AdminTab.VISITS) },
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Agriculture, null, Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Field Visits")
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.VerifiedUser, null, tint = ForestGreen)
                        Text("Verify Invoice QR Code", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    OutlinedTextField(
                        value = billCodeInput,
                        onValueChange = { billCodeInput = it },
                        label = { Text("Bill Verification Code (SKB-...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("verify_bill_code_input"),
                    )
                    Button(
                        onClick = { onVerifyBillCode(billCodeInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("verify_bill_code_submit"),
                    ) { Text("Check Bill Authenticity") }
                }
            }
        }
    }
}

@Composable
fun AdminPhase9ControlPane(
    isMasterAdmin: Boolean,
    overview: AdminPhase9Overview,
    onRevokeQr: (String, String) -> Unit,
    onRegenerateQr: (String) -> Unit,
    onReviewCertificate: (String, Boolean, String) -> Unit,
    onSaveSupportSettings: (SupportConfigResponse) -> Unit,
) {
    var selectedSection by remember { mutableIntStateOf(0) }
    val sections = listOf("QR IDs", "Bill Scans", "Certificates", "Access Audit", "Support Setup")

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            sections.forEachIndexed { idx, label ->
                FilterChip(
                    selected = selectedSection == idx,
                    onClick = { selectedSection = idx },
                    label = { Text(label) },
                )
            }
        }

        when (selectedSection) {
            0 -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (overview.qrTokens.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.QrCodeScanner, "No QR IDs Issued", "Farmer QR tokens appear here once farmers open their Digital QR ID.") }
                } else {
                    items(overview.qrTokens, key = { it.id }) { tk ->
                        Card(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Column {
                                        Text("${tk.farmerName} (${tk.farmerCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text("Issued: ${tk.createdAt.take(10)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    StatusBadge(
                                        tk.status.uppercase(),
                                        if (tk.status == "active") StatusPaidText else StatusDueText,
                                        if (tk.status == "active") StatusPaidBg else StatusDueBg,
                                    )
                                }
                                if (tk.revokeReason.isNotBlank()) {
                                    Text("Reason: ${tk.revokeReason}", style = MaterialTheme.typography.bodySmall, color = StatusDueText)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (tk.status == "active") {
                                        OutlinedButton(onClick = { onRevokeQr(tk.farmerId, "Revoked by Admin") }, modifier = Modifier.height(48.dp)) { Text("Revoke") }
                                    }
                                    Button(
                                        onClick = { onRegenerateQr(tk.farmerId) },
                                        colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                                        modifier = Modifier.height(48.dp),
                                    ) { Text("Regenerate") }
                                }
                            }
                        }
                    }
                }
            }

            1 -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (overview.billVerifications.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.VerifiedUser, "No Bill QR Logs", "Verification tokens generated with POS bills appear here.") }
                } else {
                    items(overview.billVerifications, key = { it.id }) { bv ->
                        Card(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                            ) {
                                Column {
                                    Text(bv.billNumber, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text("Code: ${bv.verificationCode} • ${bv.billDate.take(10)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("Scans: ${bv.scanCount} • Last: ${bv.lastScannedAt?.take(10) ?: "Never"}", style = MaterialTheme.typography.bodySmall)
                                }
                                StatusBadge(
                                    if (bv.isCancelled) "CANCELLED" else "VALID",
                                    if (bv.isCancelled) StatusPartialText else StatusPaidText,
                                    if (bv.isCancelled) StatusPartialBg else StatusPaidBg,
                                )
                            }
                        }
                    }
                }
            }

            2 -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (overview.certificates.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.VerifiedUser, "No Certificates", "Farmer balance certificate requests appear here for approval.") }
                } else {
                    items(overview.certificates, key = { it.id }) { cert ->
                        Card(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Column {
                                        Text(cert.certificateRef, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text("${cert.farmerName} (${cert.farmerCode}) • As of ${cert.asOfDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    val (bg, fg) = when (cert.status.lowercase()) {
                                        "approved" -> StatusPaidBg to StatusPaidText
                                        "rejected" -> StatusDueBg to StatusDueText
                                        else -> StatusPartialBg to StatusPartialText
                                    }
                                    StatusBadge(cert.status.uppercase(), fg, bg)
                                }
                                DetailRow("Closing Balance", CurrencyFormatter.formatInr(cert.closingBalance), boldValue = true)
                                if (cert.status.equals("pending", ignoreCase = true)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { onReviewCertificate(cert.id, true, "Approved after ledger check") },
                                            colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                                            modifier = Modifier.weight(1f).height(48.dp),
                                        ) { Text("Approve") }
                                        OutlinedButton(
                                            onClick = { onReviewCertificate(cert.id, false, "Please verify with shop desk") },
                                            modifier = Modifier.weight(1f).height(48.dp),
                                        ) { Text("Reject") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            3 -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (overview.auditLogs.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.QrCodeScanner, "No Access Logs Yet", "QR scans and passbook verifications are appended here immutably.") }
                } else {
                    items(overview.auditLogs, key = { it.id }) { log ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                            ) {
                                Column {
                                    Text("${log.qrType.uppercase()} • ${log.actorRole}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(log.createdAt.take(19).replace('T', ' '), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusBadge(
                                    log.result.uppercase(),
                                    if (log.result == "success") StatusPaidText else StatusPartialText,
                                    if (log.result == "success") StatusPaidBg else StatusPartialBg,
                                )
                            }
                        }
                    }
                }
            }

            4 -> {
                var cfg by remember { mutableStateOf(overview.supportConfig) }
                LaunchedEffect(overview.supportConfig) { cfg = overview.supportConfig }
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Card(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("WhatsApp Support & Certificate Setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                OutlinedTextField(
                                    value = cfg.whatsappSupportNumber,
                                    onValueChange = { cfg = cfg.copy(whatsappSupportNumber = it) },
                                    label = { Text("WhatsApp Support Number") },
                                    singleLine = true,
                                    enabled = isMasterAdmin,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = cfg.whatsappSupportMessage,
                                    onValueChange = { cfg = cfg.copy(whatsappSupportMessage = it) },
                                    label = { Text("Prefilled Safe Message ({FARMER_ID})") },
                                    enabled = isMasterAdmin,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = cfg.whatsappSupportHours,
                                    onValueChange = { cfg = cfg.copy(whatsappSupportHours = it) },
                                    label = { Text("Support Hours") },
                                    singleLine = true,
                                    enabled = isMasterAdmin,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Include Farmer ID in message", style = MaterialTheme.typography.bodyMedium)
                                    Switch(
                                        checked = cfg.whatsappIncludeFarmerId,
                                        onCheckedChange = { cfg = cfg.copy(whatsappIncludeFarmerId = it) },
                                        enabled = isMasterAdmin,
                                    )
                                }
                                HorizontalDivider()
                                OutlinedTextField(
                                    value = cfg.certificateSignatoryName,
                                    onValueChange = { cfg = cfg.copy(certificateSignatoryName = it) },
                                    label = { Text("Certificate Signatory Name") },
                                    singleLine = true,
                                    enabled = isMasterAdmin,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = cfg.certificateSignatoryTitle,
                                    onValueChange = { cfg = cfg.copy(certificateSignatoryTitle = it) },
                                    label = { Text("Signatory Title") },
                                    singleLine = true,
                                    enabled = isMasterAdmin,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Require Admin approval for certificates", style = MaterialTheme.typography.bodyMedium)
                                    Switch(
                                        checked = cfg.certificateRequireApproval,
                                        onCheckedChange = { cfg = cfg.copy(certificateRequireApproval = it) },
                                        enabled = isMasterAdmin,
                                    )
                                }
                                if (isMasterAdmin) {
                                    Button(
                                        onClick = { onSaveSupportSettings(cfg) },
                                        colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("save_support_settings_btn"),
                                    ) { Text("Save Support & Certificate Settings") }
                                } else {
                                    Text(
                                        "Only Master Admin can edit support and certificate configuration.",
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
