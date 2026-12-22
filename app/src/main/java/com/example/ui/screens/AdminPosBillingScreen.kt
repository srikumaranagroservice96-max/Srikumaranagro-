package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.BarcodeLookupResponse
import com.example.data.model.BusinessSettings
import com.example.data.model.Farmer
import com.example.data.model.PosBillLineRequest
import com.example.data.model.PosBillReceipt
import com.example.data.model.PosBillRequest
import com.example.data.model.PosCartItem
import com.example.data.model.Product
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.HarvestGold
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.agroWarningInk
import com.example.util.CurrencyFormatter
import com.example.util.GstInvoiceExporter
import java.util.UUID

@Composable
fun AdminPosBillingPane(
    farmers: List<Farmer>,
    products: List<Product>,
    businessSettings: BusinessSettings,
    isMasterAdmin: Boolean,
    lastReceipt: PosBillReceipt?,
    onLookupBarcode: (String, (BarcodeLookupResponse) -> Unit) -> Unit,
    onSubmitPosBill: (PosBillRequest, (PosBillReceipt) -> Unit) -> Unit,
    onClearReceipt: () -> Unit,
    onSaveBusinessSettings: (BusinessSettings, () -> Unit) -> Unit,
    onRequestCreditOverride: (String, Double, Double, String) -> Unit,
) {
    val context = LocalContext.current
    var selectedFarmerId by remember(farmers) { mutableStateOf(farmers.firstOrNull()?.id ?: "") }
    val selectedFarmer = farmers.firstOrNull { it.id == selectedFarmerId }

    var searchQuery by remember { mutableStateOf("") }
    var barcodeInput by remember { mutableStateOf("") }
    val cart = remember { mutableStateListOf<PosCartItem>() }

    var paymentMode by remember { mutableStateOf("cash") }
    var amountPaidText by remember { mutableStateOf("") }
    var isInterState by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }
    var idempotencyKey by remember { mutableStateOf(UUID.randomUUID().toString()) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showScannerDialog by remember { mutableStateOf(false) }
    var showCreditBlockDialog by remember { mutableStateOf(false) }
    var cameraPermissionMessage by remember { mutableStateOf<String?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            cameraPermissionMessage = null
            showScannerDialog = true
        } else {
            cameraPermissionMessage = "Camera permission denied. You can still type or scan with a USB barcode scanner."
        }
    }

    val standardModes = listOf("cash", "upi", "bank_transfer", "credit", "partial")
    val allModes = (standardModes + businessSettings.customPaymentModes.map { it.lowercase() }).distinct()

    fun addProductToCart(product: Product, batchId: String? = null, batchNo: String? = null, warnings: List<String> = emptyList()) {
        val idx = cart.indexOfFirst { it.product.id == product.id && it.selectedBatchId == batchId }
        if (idx >= 0) {
            val cur = cart[idx]
            cart[idx] = cur.copy(quantity = cur.quantity + 1.0)
        } else {
            cart.add(PosCartItem(product = product, selectedBatchId = batchId, selectedBatchNumber = batchNo, quantity = 1.0, warnings = warnings))
        }
    }

    // Live authoritative preview matching backend GST rules
    var subtotal = 0.0
    var totalDiscount = 0.0
    var taxableSum = 0.0
    var gstSum = 0.0
    cart.forEach { item ->
        val gross = item.quantity * item.product.sellingPrice
        val disc = item.discountAmount.coerceAtLeast(0.0)
        val net = (gross - disc).coerceAtLeast(0.0)
        val rate = if (!businessSettings.gstEnabled || item.product.isGstExempt) 0.0 else item.product.gstPercent
        val taxable = if (item.product.taxInclusive && rate > 0.0) net / (1.0 + rate / 100.0) else net
        val gst = if (item.product.taxInclusive && rate > 0.0) net - taxable else taxable * rate / 100.0
        subtotal += gross
        totalDiscount += disc
        taxableSum += taxable
        gstSum += gst
    }
    val cgst = if (isInterState) 0.0 else gstSum / 2.0
    val sgst = if (isInterState) 0.0 else gstSum - cgst
    val igst = if (isInterState) gstSum else 0.0
    val grandTotal = taxableSum + gstSum
    val amountPaid = when (paymentMode) {
        "credit" -> 0.0
        "cash", "upi", "bank_transfer" -> amountPaidText.toDoubleOrNull() ?: grandTotal
        else -> amountPaidText.toDoubleOrNull() ?: 0.0
    }.coerceAtLeast(0.0)
    val balanceDue = (grandTotal - amountPaid).coerceAtLeast(0.0)
    val projectedOutstanding = (selectedFarmer?.outstandingBalance ?: 0.0) + balanceDue
    val exceedsCredit = selectedFarmer != null && (
        selectedFarmer.creditStatus == "disabled" ||
            selectedFarmer.creditStatus == "on_hold" ||
            projectedOutstanding > selectedFarmer.creditLimit
        )

    val filteredProducts = products.filter {
        val q = searchQuery.trim().lowercase()
        q.isEmpty() || it.name.lowercase().contains(q) || it.brand.lowercase().contains(q) || (it.barcode ?: "").lowercase().contains(q)
    }.take(12)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("POS Billing", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (businessSettings.gstEnabled) "GST Active (${businessSettings.gstin ?: "No GSTIN"})" else "Non-GST / Bill of Supply",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isMasterAdmin) {
                    IconButton(
                        onClick = { showSettingsDialog = true },
                        modifier = Modifier.testTag("pos_gst_settings_btn"),
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Business and GST Settings")
                    }
                }
            }
        }

        // Farmer Selection + Credit Status
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1. Select Farmer", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (farmers.isEmpty()) {
                        Text("No registered farmers found.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(farmers.take(25), key = { it.id }) { farmer ->
                                FilterChip(
                                    selected = farmer.id == selectedFarmerId,
                                    onClick = { selectedFarmerId = farmer.id },
                                    label = { Text("${farmer.fullName} (${farmer.farmerCode})") },
                                )
                            }
                        }
                    }
                    selectedFarmer?.let { f ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Due: ${CurrencyFormatter.formatInr(f.outstandingBalance)}", style = MaterialTheme.typography.bodySmall)
                            Text("Limit: ${CurrencyFormatter.formatInr(f.creditLimit)}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Avail: ${CurrencyFormatter.formatInr(f.creditAvailable)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (f.creditAvailable <= 0) DebitRed else CreditGreen,
                            )
                        }
                    }
                }
            }
        }

        // Barcode Input (USB HID wedge + Camera button) & Product Search
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2. Scan Barcode or Search Product", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = barcodeInput,
                            onValueChange = { barcodeInput = it },
                            label = { Text("Barcode (USB scanner + Enter)") },
                            leadingIcon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                val code = barcodeInput.trim()
                                barcodeInput = ""
                                onLookupBarcode(code) { resp ->
                                    val firstBatch = resp.sellableBatches.firstOrNull()
                                    addProductToCart(resp.product, firstBatch?.id, firstBatch?.batchNumber, resp.warnings)
                                }
                            }),
                            modifier = Modifier.weight(1f).testTag("pos_barcode_input"),
                        )
                        IconButton(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                if (granted) showScannerDialog = true else cameraLauncher.launch(Manifest.permission.CAMERA)
                            },
                            modifier = Modifier.testTag("pos_camera_scan_btn"),
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Scan barcode with camera")
                        }
                    }
                    cameraPermissionMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = agroWarningInk())
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search product name or brand") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("pos_product_search"),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filteredProducts, key = { it.id }) { prod ->
                            Card(
                                onClick = { addProductToCart(prod) },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(prod.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${prod.brand} • ${CurrencyFormatter.formatInr(prod.sellingPrice)} • Stk: ${prod.currentStock}",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Cart Items
        if (cart.isNotEmpty()) {
            item {
                Text("3. Bill Items (${cart.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            items(cart, key = { "${it.product.id}_${it.selectedBatchId ?: "auto"}" }) { line ->
                val idx = cart.indexOf(line)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${line.product.name} (${line.product.packSize})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Rate ${CurrencyFormatter.formatInr(line.product.sellingPrice)} • Stock ${line.product.currentStock} • GST ${if (line.product.isGstExempt || !businessSettings.gstEnabled) "0% (Exempt)" else "${line.product.gstPercent}%"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (line.selectedBatchNumber != null) {
                                    Text("Batch: ${line.selectedBatchNumber}", style = MaterialTheme.typography.labelSmall, color = agroCreditInk())
                                }
                                if (line.warnings.isNotEmpty()) {
                                    Text(line.warnings.joinToString("; "), style = MaterialTheme.typography.labelSmall, color = agroDebitInk())
                                }
                            }
                            IconButton(onClick = { if (idx >= 0) cart.removeAt(idx) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove item", tint = DebitRed)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = {
                                    if (idx >= 0 && line.quantity > 1.0) cart[idx] = line.copy(quantity = line.quantity - 1.0)
                                }) { Icon(Icons.Default.Remove, contentDescription = "Decrease quantity") }
                                Text(String.format(java.util.Locale.US, "%.0f", line.quantity), fontWeight = FontWeight.Bold)
                                IconButton(onClick = {
                                    if (idx >= 0) cart[idx] = line.copy(quantity = line.quantity + 1.0)
                                }) { Icon(Icons.Default.Add, contentDescription = "Increase quantity") }
                            }
                            OutlinedTextField(
                                value = if (line.discountAmount == 0.0) "" else line.discountAmount.toString(),
                                onValueChange = { v ->
                                    if (idx >= 0) cart[idx] = line.copy(discountAmount = v.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0)
                                },
                                label = { Text("Disc ₹") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.width(104.dp),
                            )
                        }
                    }
                }
            }
        }

        // Totals, GST Toggle, Payment Mode & Submit
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("4. Payment & Tax Summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Inter-State Sale (IGST)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = isInterState, onCheckedChange = { isInterState = it })
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(allModes) { mode ->
                            FilterChip(
                                selected = paymentMode == mode,
                                onClick = { paymentMode = mode },
                                label = { Text(mode.replace("_", " ").uppercase()) },
                            )
                        }
                    }
                    if (paymentMode != "credit") {
                        OutlinedTextField(
                            value = amountPaidText,
                            onValueChange = { amountPaidText = it },
                            label = { Text("Amount Received (blank = full total)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("pos_amount_received"),
                        )
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Invoice Notes (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HorizontalDivider()
                    SummaryLine("Subtotal", subtotal)
                    SummaryLine("Discount", totalDiscount)
                    SummaryLine("Taxable Value", taxableSum)
                    if (isInterState) {
                        SummaryLine("IGST", igst)
                    } else {
                        SummaryLine("CGST", cgst)
                        SummaryLine("SGST", sgst)
                    }
                    SummaryLine("Grand Total", grandTotal, bold = true)
                    SummaryLine("Amount Paid", amountPaid)
                    SummaryLine("Balance Due", balanceDue, bold = true, alert = balanceDue > 0.0)

                    if (exceedsCredit && !isMasterAdmin) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = DebitRed, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Farmer Credit Limit Exceeded", color = agroDebitInk(), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }
                    }

                    Button(
                        onClick = {
                            if (selectedFarmer == null || cart.isEmpty()) return@Button
                            if (exceedsCredit && !isMasterAdmin) {
                                showCreditBlockDialog = true
                                return@Button
                            }
                            val req = PosBillRequest(
                                farmerId = selectedFarmer.id,
                                items = cart.map {
                                    PosBillLineRequest(
                                        productId = it.product.id,
                                        batchId = it.selectedBatchId,
                                        productName = it.product.name,
                                        brand = it.product.brand,
                                        packSize = it.product.packSize,
                                        hsnCode = it.product.hsnCode,
                                        quantity = it.quantity,
                                        unitPrice = it.product.sellingPrice,
                                        discountAmount = it.discountAmount,
                                        gstPercent = it.product.gstPercent,
                                        isTaxInclusive = it.product.taxInclusive,
                                        isExempt = it.product.isGstExempt,
                                    )
                                },
                                amountPaid = amountPaid,
                                paymentMode = paymentMode,
                                notes = notes.trim(),
                                isInterState = isInterState,
                                idempotencyKey = idempotencyKey,
                            )
                            onSubmitPosBill(req) {
                                cart.clear()
                                amountPaidText = ""
                                notes = ""
                                idempotencyKey = UUID.randomUUID().toString()
                            }
                        },
                        enabled = cart.isNotEmpty() && selectedFarmer != null,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("pos_generate_invoice_btn"),
                    ) {
                        Icon(Icons.Default.ShoppingCart, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Generate Invoice (${CurrencyFormatter.formatInr(grandTotal)})")
                    }
                }
            }
        }

        // Last Generated Invoice Actions (PDF / Print / Share / WhatsApp)
        if (lastReceipt?.bill != null && selectedFarmer != null) {
            val invBill = lastReceipt.bill
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Invoice ${invBill.billNumber} Issued", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("Total: ${CurrencyFormatter.formatInr(invBill.totalAmount)} • Paid: ${CurrencyFormatter.formatInr(invBill.amountPaid)} • Due: ${CurrencyFormatter.formatInr(invBill.balanceDue)}", style = MaterialTheme.typography.bodySmall)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { GstInvoiceExporter.exportInvoice(context, invBill, selectedFarmer, businessSettings, GstInvoiceExporter.Action.DOWNLOAD_PDF) },
                                modifier = Modifier.weight(1f),
                            ) { Text("PDF") }
                            OutlinedButton(
                                onClick = { GstInvoiceExporter.exportInvoice(context, invBill, selectedFarmer, businessSettings, GstInvoiceExporter.Action.PRINT) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Print")
                            }
                            OutlinedButton(
                                onClick = { GstInvoiceExporter.exportInvoice(context, invBill, selectedFarmer, businessSettings, GstInvoiceExporter.Action.SHARE) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Button(
                                onClick = { GstInvoiceExporter.exportInvoice(context, invBill, selectedFarmer, businessSettings, GstInvoiceExporter.Action.WHATSAPP) },
                                modifier = Modifier.weight(1f),
                            ) { Text("WA") }
                        }
                        TextButton(onClick = onClearReceipt, modifier = Modifier.align(Alignment.End)) { Text("Dismiss") }
                    }
                }
            }
        }
    }

    if (showScannerDialog) {
        var scannedCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showScannerDialog = false },
            title = { Text("Scan or Enter Barcode") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Camera permission is active. Point a USB/Bluetooth barcode scanner or enter the product barcode below to add it to the POS cart.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = scannedCode,
                        onValueChange = { scannedCode = it },
                        label = { Text("Barcode") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (scannedCode.isNotBlank()) {
                        onLookupBarcode(scannedCode.trim()) { resp ->
                            val firstBatch = resp.sellableBatches.firstOrNull()
                            addProductToCart(resp.product, firstBatch?.id, firstBatch?.batchNumber, resp.warnings)
                        }
                        showScannerDialog = false
                    }
                }) { Text("Add to Bill") }
            },
            dismissButton = { TextButton(onClick = { showScannerDialog = false }) { Text("Cancel") } },
        )
    }

    if (showCreditBlockDialog && selectedFarmer != null) {
        AlertDialog(
            onDismissRequest = { showCreditBlockDialog = false },
            title = { Text("Farmer Credit Limit Exceeded") },
            text = {
                Text(
                    "Projected outstanding ${CurrencyFormatter.formatInr(projectedOutstanding)} exceeds approved credit limit ${CurrencyFormatter.formatInr(selectedFarmer.creditLimit)}. Collect more payment or request Admin approval.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRequestCreditOverride(selectedFarmer.id, grandTotal, amountPaid, "POS billing credit override request")
                    showCreditBlockDialog = false
                }) { Text("Request Approval") }
            },
            dismissButton = { TextButton(onClick = { showCreditBlockDialog = false }) { Text("Collect More / Cancel") } },
        )
    }

    if (showSettingsDialog) {
        BusinessGstSettingsDialog(
            current = businessSettings,
            onDismiss = { showSettingsDialog = false },
            onSave = { updated ->
                onSaveBusinessSettings(updated) { showSettingsDialog = false }
            },
        )
    }
}

@Composable
private fun SummaryLine(label: String, value: Double, bold: Boolean = false, alert: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            label,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        )
        Text(
            CurrencyFormatter.formatInr(value),
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            color = if (alert) DebitRed else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun BusinessGstSettingsDialog(
    current: BusinessSettings,
    onDismiss: () -> Unit,
    onSave: (BusinessSettings) -> Unit,
) {
    var address by remember { mutableStateOf(current.address) }
    var phone by remember { mutableStateOf(current.phone) }
    var gstin by remember { mutableStateOf(current.gstin ?: "") }
    var stateCode by remember { mutableStateOf(current.stateCode) }
    var gstEnabled by remember { mutableStateOf(current.gstEnabled) }
    var terms by remember { mutableStateOf(current.invoiceTerms) }
    var customModes by remember { mutableStateOf(current.customPaymentModes.joinToString(", ")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Business & GST Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Enable GST Tax Invoices", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = gstEnabled, onCheckedChange = { gstEnabled = it })
                }
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Business Address") }, singleLine = true)
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Contact Phone") }, singleLine = true)
                OutlinedTextField(value = gstin, onValueChange = { gstin = it }, label = { Text("GSTIN (if registered)") }, singleLine = true)
                OutlinedTextField(value = stateCode, onValueChange = { stateCode = it }, label = { Text("State Code (e.g. 33)") }, singleLine = true)
                OutlinedTextField(value = customModes, onValueChange = { customModes = it }, label = { Text("Custom Payment Modes (comma sep.)") }, singleLine = true)
                OutlinedTextField(value = terms, onValueChange = { terms = it }, label = { Text("Invoice Terms") }, maxLines = 2)
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    current.copy(
                        address = address.trim(),
                        phone = phone.trim(),
                        gstin = gstin.trim().ifBlank { null },
                        stateCode = stateCode.trim(),
                        gstEnabled = gstEnabled,
                        invoiceTerms = terms.trim(),
                        customPaymentModes = customModes.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                    ),
                )
            }) { Text("Save Settings") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
