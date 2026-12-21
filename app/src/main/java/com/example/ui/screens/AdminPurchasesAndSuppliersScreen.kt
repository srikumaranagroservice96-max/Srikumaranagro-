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
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ReceiptLong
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.CreatePurchaseEntryRequest
import com.example.data.model.CreateSupplierRequest
import com.example.data.model.PurchaseEntryItem
import com.example.data.model.RecordSupplierPaymentRequest
import com.example.data.model.Supplier
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter
import com.example.util.InventoryReportExporter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun AdminPurchasesPane(
    uiState: MainUiState,
    onCreatePurchase: (CreatePurchaseEntryRequest, () -> Unit) -> Unit,
    onConfirmPurchase: (String) -> Unit,
) {
    val context = LocalContext.current
    var showNew by remember { mutableStateOf(false) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Button(
                onClick = { showNew = true },
                colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("new_purchase_button"),
            ) {
                Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("New Supplier Purchase Entry")
            }
        }
        if (uiState.purchaseEntries.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.ReceiptLong, "No Purchase Entries", "Record supplier invoices as Draft or Confirmed to update batch stock and payables.") }
        } else {
            items(uiState.purchaseEntries, key = { it.id }) { pe ->
                val confirmed = pe.status == "confirmed"
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${pe.purchaseCode} • ${pe.supplierName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("Inv: ${pe.supplierInvoiceNumber} • Date: ${pe.purchaseDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusBadge(pe.status.uppercase(), if (confirmed) StatusPaidText else StatusPartialText, if (confirmed) StatusPaidBg else StatusPartialBg)
                        }
                        Text("Total: ${CurrencyFormatter.formatInr(pe.totalAmount)} • Paid: ${CurrencyFormatter.formatInr(pe.amountPaid)} • ${pe.paymentStatus}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!confirmed) {
                                Button(onClick = { onConfirmPurchase(pe.id) }, colors = ButtonDefaults.buttonColors(containerColor = FreshGreen), modifier = Modifier.weight(1f)) {
                                    Text("Confirm & Add Stock", maxLines = 1)
                                }
                            }
                            OutlinedButton(onClick = { InventoryReportExporter.printPurchaseInvoice(context, pe) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Print, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Print Invoice", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNew) {
        val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
        var selectedSupplierId by remember { mutableStateOf(uiState.suppliers.firstOrNull()?.id.orEmpty()) }
        var invoiceNo by remember { mutableStateOf("") }
        var selectedProductId by remember { mutableStateOf(uiState.inventoryProducts.firstOrNull()?.id.orEmpty()) }
        var batchNo by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("") }
        var freeQty by remember { mutableStateOf("0") }
        var cost by remember { mutableStateOf("") }
        var gst by remember { mutableStateOf("0") }
        var expiry by remember { mutableStateOf("") }
        var amountPaid by remember { mutableStateOf("0") }
        var idempotencyKey by remember { mutableStateOf(UUID.randomUUID().toString()) }

        val prod = uiState.inventoryProducts.firstOrNull { it.id == selectedProductId }
        val base = (qty.toDoubleOrNull() ?: 0.0) * (cost.toDoubleOrNull() ?: 0.0)
        val previewTotal = base + (base * ((gst.toDoubleOrNull() ?: 0.0) / 100.0))

        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("Supplier Purchase Entry") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Supplier:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        uiState.suppliers.forEach { sup ->
                            FilterChip(selected = selectedSupplierId == sup.id, onClick = { selectedSupplierId = sup.id }, label = { Text(sup.supplierName) })
                        }
                    }
                    OutlinedTextField(invoiceNo, { invoiceNo = it }, label = { Text("Supplier Invoice No.") }, singleLine = true)
                    Text("Product:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        uiState.inventoryProducts.forEach { p ->
                            FilterChip(selected = selectedProductId == p.id, onClick = { selectedProductId = p.id }, label = { Text(p.name) })
                        }
                    }
                    OutlinedTextField(batchNo, { batchNo = it }, label = { Text("Batch Number") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(qty, { qty = it }, label = { Text("Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(freeQty, { freeQty = it }, label = { Text("Free") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(cost, { cost = it }, label = { Text("Cost (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(gst, { gst = it }, label = { Text("GST %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(expiry, { expiry = it }, label = { Text("Expiry Date (YYYY-MM-DD)") }, singleLine = true)
                    OutlinedTextField(amountPaid, { amountPaid = it }, label = { Text("Paid Now (₹) • Total: ${CurrencyFormatter.formatInr(previewTotal)}") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val line = PurchaseEntryItem(
                            productId = selectedProductId,
                            productName = prod?.name.orEmpty(),
                            batchNumber = batchNo.trim(),
                            packSize = prod?.packSize.orEmpty(),
                            quantity = qty.toDoubleOrNull() ?: 0.0,
                            freeQuantity = freeQty.toDoubleOrNull() ?: 0.0,
                            purchasePrice = cost.toDoubleOrNull() ?: 0.0,
                            gstPercent = gst.toDoubleOrNull() ?: 0.0,
                            expiryDate = expiry.trim().ifBlank { null },
                        )
                        onCreatePurchase(
                            CreatePurchaseEntryRequest(
                                supplierId = selectedSupplierId,
                                supplierInvoiceNumber = invoiceNo.trim(),
                                purchaseDate = today,
                                amountPaid = amountPaid.toDoubleOrNull() ?: 0.0,
                                confirmNow = true,
                                idempotencyKey = idempotencyKey,
                                items = listOf(line),
                            ),
                        ) { showNew = false }
                    },
                    enabled = selectedSupplierId.isNotBlank() && selectedProductId.isNotBlank() && invoiceNo.isNotBlank() && batchNo.isNotBlank() && (qty.toDoubleOrNull() ?: 0.0) > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                ) { Text("Save & Confirm") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val line = PurchaseEntryItem(
                            productId = selectedProductId,
                            productName = prod?.name.orEmpty(),
                            batchNumber = batchNo.trim(),
                            packSize = prod?.packSize.orEmpty(),
                            quantity = qty.toDoubleOrNull() ?: 0.0,
                            freeQuantity = freeQty.toDoubleOrNull() ?: 0.0,
                            purchasePrice = cost.toDoubleOrNull() ?: 0.0,
                            gstPercent = gst.toDoubleOrNull() ?: 0.0,
                            expiryDate = expiry.trim().ifBlank { null },
                        )
                        onCreatePurchase(
                            CreatePurchaseEntryRequest(
                                supplierId = selectedSupplierId,
                                supplierInvoiceNumber = invoiceNo.trim(),
                                purchaseDate = today,
                                amountPaid = amountPaid.toDoubleOrNull() ?: 0.0,
                                confirmNow = false,
                                idempotencyKey = idempotencyKey,
                                items = listOf(line),
                            ),
                        ) { showNew = false }
                    },
                    enabled = selectedSupplierId.isNotBlank() && selectedProductId.isNotBlank() && invoiceNo.isNotBlank() && batchNo.isNotBlank() && (qty.toDoubleOrNull() ?: 0.0) > 0,
                ) { Text("Save Draft") }
            },
        )
    }
}

@Composable
fun AdminSuppliersPane(
    uiState: MainUiState,
    onCreateSupplier: (CreateSupplierRequest, () -> Unit) -> Unit,
    onOpenLedger: (String) -> Unit,
    onCloseLedger: () -> Unit,
    onRecordPayment: (RecordSupplierPaymentRequest, () -> Unit) -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }
    var payTarget by remember { mutableStateOf<Supplier?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Button(
                onClick = { showAdd = true },
                colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("add_supplier_button"),
            ) {
                Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Add Supplier")
            }
        }
        if (uiState.suppliers.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.LocalShipping, "No Suppliers Added", "Add suppliers to track purchases, payables, ledgers, and payment receipts.") }
        } else {
            items(uiState.suppliers, key = { it.id }) { sup ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sup.supplierName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("${sup.companyName} • ${sup.mobileNumber} ${if (sup.gstin.isNotBlank()) "• GST: ${sup.gstin}" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                CurrencyFormatter.formatInr(sup.outstandingPayable),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (sup.outstandingPayable > 0) DebitRed else CreditGreen,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text("Purchases: ${CurrencyFormatter.formatInr(sup.totalPurchases)} • Paid: ${CurrencyFormatter.formatInr(sup.totalPayments)}", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onOpenLedger(sup.id) }, modifier = Modifier.weight(1f)) { Text("Ledger", maxLines = 1) }
                            Button(onClick = { payTarget = sup }, colors = ButtonDefaults.buttonColors(containerColor = FreshGreen), modifier = Modifier.weight(1f)) { Text("Pay Supplier", maxLines = 1) }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var company by remember { mutableStateOf("") }
        var mobile by remember { mutableStateOf("") }
        var gstin by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        var opening by remember { mutableStateOf("0") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Supplier") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Supplier Name") }, singleLine = true)
                    OutlinedTextField(company, { company = it }, label = { Text("Company Name") }, singleLine = true)
                    OutlinedTextField(mobile, { mobile = it.filter { c -> c.isDigit() }.take(10) }, label = { Text("Mobile (10 digits)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true)
                    OutlinedTextField(gstin, { gstin = it }, label = { Text("GSTIN (optional)") }, singleLine = true)
                    OutlinedTextField(address, { address = it }, label = { Text("Address") }, singleLine = true)
                    OutlinedTextField(opening, { opening = it }, label = { Text("Opening Payable (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateSupplier(CreateSupplierRequest(name.trim(), company.trim(), mobile, address = address.trim(), gstin = gstin.trim(), openingBalance = opening.toDoubleOrNull() ?: 0.0)) { showAdd = false }
                    },
                    enabled = name.isNotBlank() && mobile.length == 10,
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }

    payTarget?.let { sup ->
        var amount by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        var idempotencyKey by remember { mutableStateOf(UUID.randomUUID().toString()) }
        AlertDialog(
            onDismissRequest = { payTarget = null },
            title = { Text("Pay Supplier: ${sup.supplierName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Outstanding Payable: ${CurrencyFormatter.formatInr(sup.outstandingPayable)}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(amount, { amount = it }, label = { Text("Amount Paid (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(note, { note = it }, label = { Text("Reference / Bank UTR") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRecordPayment(
                            RecordSupplierPaymentRequest(sup.id, amountPaid = amount.toDoubleOrNull() ?: 0.0, referenceNote = note.trim(), idempotencyKey = idempotencyKey),
                        ) { payTarget = null }
                    },
                    enabled = (amount.toDoubleOrNull() ?: 0.0) > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = FreshGreen),
                ) { Text("Confirm Payment") }
            },
            dismissButton = { TextButton(onClick = { payTarget = null }) { Text("Cancel") } },
        )
    }

    uiState.selectedSupplierLedger?.let { resp ->
        AlertDialog(
            onDismissRequest = onCloseLedger,
            title = { Text("Ledger: ${resp.supplier.supplierName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Payable: ${CurrencyFormatter.formatInr(resp.supplier.outstandingPayable)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = DebitRed)
                    if (resp.ledger.isEmpty()) {
                        Text("No ledger entries yet.")
                    } else {
                        resp.ledger.take(12).forEach { e ->
                            Text("${e.referenceNumber}: Dr ${CurrencyFormatter.formatInr(e.debitAmount)} / Cr ${CurrencyFormatter.formatInr(e.creditAmount)} → ${CurrencyFormatter.formatInr(e.runningBalance)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onCloseLedger) { Text("Close") } },
        )
    }
}
