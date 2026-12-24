package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.example.data.model.Bill
import com.example.data.model.Farmer
import com.example.data.model.LedgerEntry
import com.example.data.model.Payment
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object PdfExporter {
    fun exportAndShareBillPdf(context: Context, farmer: Farmer, bill: Bill, verificationCode: String? = null): Result<File> =
        runCatching {
            val file = generateBillPdfFile(context, farmer, bill, verificationCode)
            sharePdf(context, file, "Share Bill ${bill.billNumber}")
            file
        }

    fun printBillPdf(context: Context, farmer: Farmer, bill: Bill, verificationCode: String? = null): Result<Unit> =
        runCatching {
            val file = generateBillPdfFile(context, farmer, bill, verificationCode)
            printPdfFile(context, file, "SKAS Bill ${bill.billNumber}")
        }

    fun exportAndShareLedgerPdf(
        context: Context,
        farmer: Farmer,
        entries: List<LedgerEntry>,
        bills: List<Bill> = emptyList(),
        payments: List<Payment> = emptyList(),
        periodLabel: String = "All Transactions",
    ): Result<File> = runCatching {
        val file = generateLedgerPdfFile(context, farmer, entries, bills, payments, periodLabel)
        sharePdf(context, file, "Share Account Statement")
        file
    }

    fun printLedgerStatementPdf(
        context: Context,
        farmer: Farmer,
        entries: List<LedgerEntry>,
        bills: List<Bill> = emptyList(),
        payments: List<Payment> = emptyList(),
        periodLabel: String = "All Transactions",
    ): Result<Unit> = runCatching {
        val file = generateLedgerPdfFile(context, farmer, entries, bills, payments, periodLabel)
        printPdfFile(context, file, "SKAS Statement ${farmer.farmerCode}")
    }

    fun openWhatsAppChat(context: Context, phoneNumber: String, message: String): Result<Unit> =
        runCatching {
            val digits = phoneNumber.filter { it.isDigit() }
            val e164 = if (digits.length == 10) "91$digits" else digits
            val uri = Uri.parse("https://wa.me/$e164?text=${Uri.encode(message)}")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

    private fun generateBillPdfFile(context: Context, farmer: Farmer, bill: Bill, verificationCode: String? = null): File {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas

        val headerPaint = Paint().apply {
            color = Color.parseColor("#14532D")
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, 595f, 96f, headerPaint)

        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint().apply {
            color = Color.parseColor("#DCFCE7")
            textSize = 11f
        }
        canvas.drawText("SRI KUMARAN AGRO SERVICE", 32f, 44f, titlePaint)
        canvas.drawText("Your Trusted Partner in Farming  •  Tax Invoice / Bill", 32f, 68f, subPaint)

        val textPaint = Paint().apply {
            color = Color.parseColor("#0F2116")
            textSize = 12f
        }
        val boldPaint = Paint(textPaint).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val mutedPaint = Paint().apply {
            color = Color.parseColor("#4A6152")
            textSize = 10f
        }

        var y = 128f
        canvas.drawText("Bill No: ${bill.billNumber}", 32f, y, boldPaint)
        canvas.drawText("Date: ${CurrencyFormatter.formatDateShort(bill.billDate)}", 400f, y, boldPaint)
        y += 22f
        canvas.drawText("Farmer: ${farmer.fullName} (${farmer.farmerCode})", 32f, y, textPaint)
        canvas.drawText("Mobile: ${farmer.mobileNumber}", 400f, y, textPaint)
        y += 18f
        canvas.drawText("Location: ${farmer.village}, ${farmer.district}", 32f, y, mutedPaint)
        y += 28f

        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1f
        }
        canvas.drawLine(32f, y, 563f, y, linePaint)
        y += 18f
        canvas.drawText("Product / Brand / Pack", 32f, y, boldPaint)
        canvas.drawText("Qty", 300f, y, boldPaint)
        canvas.drawText("Rate", 360f, y, boldPaint)
        canvas.drawText("GST", 430f, y, boldPaint)
        canvas.drawText("Total", 495f, y, boldPaint)
        y += 10f
        canvas.drawLine(32f, y, 563f, y, linePaint)
        y += 20f

        for (item in bill.items) {
            val label = listOf(item.productName, item.brand, item.packSize)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            canvas.drawText(label.take(36), 32f, y, textPaint)
            canvas.drawText("${item.quantity}", 300f, y, textPaint)
            canvas.drawText(CurrencyFormatter.formatInr(item.unitPrice), 350f, y, mutedPaint)
            canvas.drawText("${item.gstPercent}%", 430f, y, mutedPaint)
            canvas.drawText(CurrencyFormatter.formatInr(item.lineTotal), 485f, y, textPaint)
            y += 22f
            if (y > 700f) break
        }

        y += 14f
        canvas.drawLine(32f, y, 563f, y, linePaint)
        y += 24f
        canvas.drawText("Subtotal:", 360f, y, textPaint)
        canvas.drawText(CurrencyFormatter.formatInr(bill.subtotal), 475f, y, textPaint)
        y += 20f
        canvas.drawText("Discount:", 360f, y, textPaint)
        canvas.drawText("-${CurrencyFormatter.formatInr(bill.totalDiscount)}", 475f, y, textPaint)
        y += 20f
        canvas.drawText("GST:", 360f, y, textPaint)
        canvas.drawText(CurrencyFormatter.formatInr(bill.totalGst), 475f, y, textPaint)
        y += 24f
        canvas.drawText("Total Amount:", 360f, y, boldPaint)
        canvas.drawText(CurrencyFormatter.formatInr(bill.totalAmount), 475f, y, boldPaint)
        y += 20f
        canvas.drawText("Amount Paid:", 360f, y, textPaint)
        canvas.drawText(CurrencyFormatter.formatInr(bill.amountPaid), 475f, y, textPaint)
        y += 20f
        canvas.drawText("Balance Due:", 360f, y, boldPaint)
        canvas.drawText(CurrencyFormatter.formatInr(bill.balanceDue), 475f, y, boldPaint)

        // Phase 9: Embed opaque Bill Verification QR (no PII inside QR)
        if (!verificationCode.isNullOrBlank()) {
            val qrBitmap = QrCodeUtil.generateQrBitmap("SKAS-VERIFY:${verificationCode.uppercase()}", 180)
            if (qrBitmap != null) {
                canvas.drawBitmap(qrBitmap, 32f, 650f, null)
                canvas.drawText("Scan to verify bill authenticity", 32f, 820f, mutedPaint)
                canvas.drawText("Ref: ${verificationCode.uppercase()}", 140f, 740f, mutedPaint)
            }
        }

        doc.finishPage(page)
        val file = savePdf(context, doc, "SKAS_Bill_${bill.billNumber.replace("/", "_")}.pdf")
        doc.close()
        return file
    }

    private fun generateLedgerPdfFile(
        context: Context,
        farmer: Farmer,
        entries: List<LedgerEntry>,
        bills: List<Bill>,
        payments: List<Payment>,
        periodLabel: String,
    ): File {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas

        val headerPaint = Paint().apply { color = Color.parseColor("#14532D") }
        canvas.drawRect(0f, 0f, 595f, 96f, headerPaint)
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint().apply {
            color = Color.parseColor("#DCFCE7")
            textSize = 11f
        }
        canvas.drawText("SRI KUMARAN AGRO SERVICE", 32f, 40f, titlePaint)
        canvas.drawText("Farmer Account Statement  •  Period: $periodLabel", 32f, 64f, subPaint)

        val textPaint = Paint().apply {
            color = Color.parseColor("#0F2116")
            textSize = 10f
        }
        val boldPaint = Paint(textPaint).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1f
        }
        var y = 120f
        canvas.drawText("Farmer: ${farmer.fullName} (${farmer.farmerCode})", 32f, y, boldPaint)
        canvas.drawText("Mobile: ${farmer.mobileNumber}", 380f, y, textPaint)
        y += 16f
        canvas.drawText("Opening Balance: ${CurrencyFormatter.formatInr(farmer.openingBalance)}", 32f, y, textPaint)
        canvas.drawText("Bills: ${bills.size}  •  Payments: ${payments.size}", 230f, y, textPaint)
        canvas.drawText("Closing Due: ${CurrencyFormatter.formatInr(farmer.outstandingBalance)}", 380f, y, boldPaint)
        if (!farmer.paymentDueDate.isNullOrBlank()) {
            y += 15f
            canvas.drawText("Payment Due Date: ${farmer.paymentDueDate}", 32f, y, boldPaint)
        }
        y += 14f
        canvas.drawLine(32f, y, 563f, y, linePaint)
        y += 18f

        canvas.drawText("Date", 32f, y, boldPaint)
        canvas.drawText("Ref No.", 104f, y, boldPaint)
        canvas.drawText("Particulars", 188f, y, boldPaint)
        canvas.drawText("Debit", 358f, y, boldPaint)
        canvas.drawText("Credit", 422f, y, boldPaint)
        canvas.drawText("Balance", 492f, y, boldPaint)
        y += 14f

        for (entry in entries.take(30)) {
            canvas.drawText(CurrencyFormatter.formatDateShort(entry.txnDate), 32f, y, textPaint)
            canvas.drawText(entry.referenceNumber.take(12), 104f, y, textPaint)
            canvas.drawText(entry.description.take(26), 188f, y, textPaint)
            canvas.drawText(if (entry.debitAmount > 0) CurrencyFormatter.formatInr(entry.debitAmount) else "—", 355f, y, textPaint)
            canvas.drawText(if (entry.creditAmount > 0) CurrencyFormatter.formatInr(entry.creditAmount) else "—", 420f, y, textPaint)
            canvas.drawText(CurrencyFormatter.formatInr(entry.runningBalance), 490f, y, textPaint)
            y += 18f
        }

        doc.finishPage(page)
        val file = savePdf(context, doc, "SKAS_Statement_${farmer.farmerCode.ifBlank { "Account" }}.pdf")
        doc.close()
        return file
    }

    fun exportAndSharePassbookPdf(
        context: Context,
        passbook: com.example.data.model.FarmerPassbookResponse,
        statementLabel: String = "Complete Account History",
    ): Result<File> = runCatching {
        val file = generatePassbookPdfFile(context, passbook, statementLabel)
        sharePdf(context, file, "Share Digital Passbook (${passbook.farmerCode})")
        file
    }

    fun printPassbookPdf(
        context: Context,
        passbook: com.example.data.model.FarmerPassbookResponse,
        statementLabel: String = "Complete Account History",
    ): Result<Unit> = runCatching {
        val file = generatePassbookPdfFile(context, passbook, statementLabel)
        printPdfFile(context, file, "SKAS Passbook ${passbook.farmerCode}")
    }

    fun exportAndSharePassbookCsv(
        context: Context,
        passbook: com.example.data.model.FarmerPassbookResponse,
    ): Result<File> = runCatching {
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val safeCode = passbook.farmerCode.ifBlank { "Account" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "SKAS_Passbook_${safeCode}.csv")
        val sb = StringBuilder()
        fun esc(s: String): String {
            val safe = if (s.isNotEmpty() && s[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) "'$s" else s
            return if (safe.any { it == ',' || it == '"' || it == '\n' }) "\"${safe.replace("\"", "\"\"")}\"" else safe
        }
        sb.appendLine("SRI KUMARAN AGRO SERVICE,Farmer Digital Passbook Statement")
        sb.appendLine("Farmer,${esc(passbook.fullName)},Account ID,${esc(passbook.farmerCode)}")
        sb.appendLine("Mobile,${esc(passbook.mobileNumber)},Location,${esc("${passbook.village}, ${passbook.district}")}")
        sb.appendLine("Opening Balance,${"%.2f".format(passbook.openingBalance)},Closing Balance,${"%.2f".format(passbook.closingBalance)}")
        sb.appendLine("Total Purchases,${"%.2f".format(passbook.totalPurchases)},Total Payments,${"%.2f".format(passbook.totalPayments)}")
        sb.appendLine()
        sb.appendLine("Date,Bill / Receipt No,Type,Description,Credit (INR),Debit (INR),Balance (INR),Status")
        for (t in passbook.transactions) {
            sb.appendLine(
                listOf(
                    t.txnDate.take(10),
                    t.referenceNumber,
                    t.txnType,
                    t.description,
                    if (t.creditAmount > 0) "%.2f".format(t.creditAmount) else "",
                    if (t.debitAmount > 0) "%.2f".format(t.debitAmount) else "",
                    "%.2f".format(t.runningBalance),
                    t.status,
                ).joinToString(",") { esc(it) },
            )
        }
        file.writeText(sb.toString())
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Export Passbook CSV (${passbook.farmerCode})"))
        file
    }

    private fun generatePassbookPdfFile(
        context: Context,
        passbook: com.example.data.model.FarmerPassbookResponse,
        statementLabel: String,
    ): File {
        val doc = PdfDocument()
        val headerPaint = Paint().apply { color = Color.parseColor("#14532D") }
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint().apply {
            color = Color.parseColor("#DCFCE7")
            textSize = 10f
        }
        val textPaint = Paint().apply {
            color = Color.parseColor("#0F2116")
            textSize = 9.5f
        }
        val boldPaint = Paint(textPaint).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val mutedPaint = Paint().apply {
            color = Color.parseColor("#4A6152")
            textSize = 8.5f
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1f
        }
        val generatedOn = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNum).create())
        var canvas = page.canvas

        fun drawHeader(isFirst: Boolean) {
            canvas.drawRect(0f, 0f, 595f, 84f, headerPaint)
            canvas.drawText(passbook.businessName.ifBlank { "SRI KUMARAN AGRO SERVICE" }, 28f, 34f, titlePaint)
            val contactLine = listOf(passbook.businessPhone, passbook.businessAddress).filter { it.isNotBlank() }.joinToString("  •  ")
            canvas.drawText(
                "$statementLabel  •  Generated: $generatedOn${if (!isFirst) "  (Page $pageNum)" else ""}",
                28f,
                54f,
                subPaint,
            )
            if (contactLine.isNotBlank()) {
                canvas.drawText(contactLine.take(90), 28f, 70f, subPaint)
            }
        }

        fun drawTableHeader(yStart: Float): Float {
            var y = yStart
            canvas.drawLine(28f, y, 567f, y, linePaint)
            y += 14f
            if (passbook.statementMode == "outstanding_bills") {
                canvas.drawText("Bill No", 28f, y, boldPaint)
                canvas.drawText("Bill Date", 145f, y, boldPaint)
                canvas.drawText("Due Date", 230f, y, boldPaint)
                canvas.drawText("Total", 335f, y, boldPaint)
                canvas.drawText("Paid", 415f, y, boldPaint)
                canvas.drawText("Balance", 495f, y, boldPaint)
            } else {
                canvas.drawText("Date", 28f, y, boldPaint)
                canvas.drawText("Bill/Receipt", 92f, y, boldPaint)
                canvas.drawText("Description", 174f, y, boldPaint)
                canvas.drawText("Credit", 360f, y, boldPaint)
                canvas.drawText("Debit", 425f, y, boldPaint)
                canvas.drawText("Balance", 492f, y, boldPaint)
            }
            y += 6f
            canvas.drawLine(28f, y, 567f, y, linePaint)
            return y + 14f
        }

        drawHeader(isFirst = true)
        var y = 106f
        canvas.drawText("Farmer: ${passbook.fullName} (${passbook.farmerCode})", 28f, y, boldPaint)
        canvas.drawText("Mobile: ${passbook.mobileNumber.ifBlank { "—" }}", 370f, y, textPaint)
        y += 15f
        val loc = listOf(passbook.village, passbook.district).filter { it.isNotBlank() }.joinToString(", ")
        canvas.drawText("Village/District: ${loc.ifBlank { "—" }}", 28f, y, mutedPaint)
        canvas.drawText("Last Txn: ${passbook.lastTransactionDate?.take(10) ?: "—"}", 370f, y, mutedPaint)
        y += 18f
        canvas.drawText("Opening: ${CurrencyFormatter.formatInr(passbook.openingBalance)}", 28f, y, textPaint)
        canvas.drawText("Purchases: ${CurrencyFormatter.formatInr(passbook.totalPurchases)}", 175f, y, textPaint)
        canvas.drawText("Payments: ${CurrencyFormatter.formatInr(passbook.totalPayments)}", 325f, y, textPaint)
        canvas.drawText("Closing: ${CurrencyFormatter.formatInr(passbook.closingBalance)}", 460f, y, boldPaint)
        y += 14f
        canvas.drawText(
            "Credit Adj: ${CurrencyFormatter.formatInr(passbook.creditAdjustments)}   •   Debit Adj: ${CurrencyFormatter.formatInr(passbook.debitAdjustments)}",
            28f,
            y,
            mutedPaint,
        )
        y += 12f
        y = drawTableHeader(y)

        fun ensureSpace() {
            if (y > 785f) {
                doc.finishPage(page)
                pageNum += 1
                page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNum).create())
                canvas = page.canvas
                drawHeader(isFirst = false)
                y = drawTableHeader(100f)
            }
        }

        if (passbook.statementMode == "outstanding_bills") {
            if (passbook.outstandingBills.isEmpty()) {
                canvas.drawText("No outstanding bills. Account is clear.", 28f, y, mutedPaint)
                y += 16f
            } else {
                for (b in passbook.outstandingBills) {
                    ensureSpace()
                    canvas.drawText(b.billNumber.take(18), 28f, y, textPaint)
                    canvas.drawText(b.billDate.take(10), 145f, y, textPaint)
                    canvas.drawText(b.dueDate?.take(10) ?: "—", 230f, y, mutedPaint)
                    canvas.drawText(CurrencyFormatter.formatInr(b.totalAmount), 332f, y, textPaint)
                    canvas.drawText(CurrencyFormatter.formatInr(b.amountPaid), 412f, y, textPaint)
                    canvas.drawText(CurrencyFormatter.formatInr(b.balanceDue), 492f, y, boldPaint)
                    y += 16f
                }
            }
        } else {
            if (passbook.transactions.isEmpty()) {
                canvas.drawText("No transactions recorded for this period.", 28f, y, mutedPaint)
                y += 16f
            } else {
                for (t in passbook.transactions) {
                    ensureSpace()
                    canvas.drawText(t.txnDate.take(10), 28f, y, textPaint)
                    canvas.drawText(t.referenceNumber.take(13), 92f, y, textPaint)
                    canvas.drawText(t.description.ifBlank { t.txnType }.take(30), 174f, y, textPaint)
                    canvas.drawText(if (t.creditAmount > 0) CurrencyFormatter.formatInr(t.creditAmount) else "—", 358f, y, textPaint)
                    canvas.drawText(if (t.debitAmount > 0) CurrencyFormatter.formatInr(t.debitAmount) else "—", 422f, y, textPaint)
                    canvas.drawText(CurrencyFormatter.formatInr(t.runningBalance), 490f, y, boldPaint)
                    y += 16f
                }
            }
        }

        ensureSpace()
        y += 6f
        canvas.drawLine(28f, y, 567f, y, linePaint)
        y += 16f
        canvas.drawText("Note: Purchase (Debit) increases balance owed. Payment (Credit) decreases balance owed.", 28f, y, mutedPaint)
        y += 12f
        canvas.drawText("Authorized adjustments & reversals are strictly audited. Generated directly from live account records.", 28f, y, mutedPaint)

        doc.finishPage(page)
        val safeCode = passbook.farmerCode.ifBlank { "Account" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = savePdf(context, doc, "SKAS_Passbook_${safeCode}_${passbook.statementMode}.pdf")
        doc.close()
        return file
    }

    private fun savePdf(context: Context, document: PdfDocument, fileName: String): File {
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out -> document.writeTo(out) }
        return file
    }

    private fun sharePdf(context: Context, file: File, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    private fun printPdfFile(context: Context, file: File, jobName: String) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?,
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(file.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?,
            ) {
                if (destination == null) {
                    callback?.onWriteFailed("Unable to open print destination")
                    return
                }
                runCatching {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }.onFailure { err ->
                    callback?.onWriteFailed(err.message)
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }
}

object ReportExporter {
    fun exportAndShareOverduePdf(context: android.content.Context, rows: List<com.example.data.model.OverdueBillRow>): Result<java.io.File> =
        runCatching {
            val doc = android.graphics.pdf.PdfDocument()
            val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create())
            val c = page.canvas
            val header = android.graphics.Paint().apply { color = android.graphics.Color.parseColor("#14532D") }
            c.drawRect(0f, 0f, 595f, 84f, header)
            val title = android.graphics.Paint().apply { color = android.graphics.Color.WHITE; textSize = 18f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
            c.drawText("SRI KUMARAN AGRO SERVICE", 28f, 38f, title)
            title.textSize = 11f
            c.drawText("Overdue & Outstanding Bills Report (${rows.size} bills)", 28f, 60f, title)
            val p = android.graphics.Paint().apply { color = android.graphics.Color.parseColor("#0F2116"); textSize = 9.5f }
            val b = android.graphics.Paint(p).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
            var y = 112f
            c.drawText("Farmer", 28f, y, b)
            c.drawText("Bill No.", 160f, y, b)
            c.drawText("Due Date", 250f, y, b)
            c.drawText("Days", 340f, y, b)
            c.drawText("Outstanding", 440f, y, b)
            y += 16f
            rows.take(34).forEach { r ->
                c.drawText(r.farmerName.take(20), 28f, y, p)
                c.drawText(r.billNumber.take(12), 160f, y, p)
                c.drawText(r.dueDate.take(10), 250f, y, p)
                c.drawText("${r.daysOverdue}d", 340f, y, p)
                c.drawText(CurrencyFormatter.formatInr(r.outstandingAmount), 440f, y, p)
                y += 18f
            }
            doc.finishPage(page)
            val dir = java.io.File(context.cacheDir, "pdfs").apply { mkdirs() }
            val file = java.io.File(dir, "SKAS_Outstanding_Report.pdf")
            java.io.FileOutputStream(file).use { doc.writeTo(it) }
            doc.close()
            shareFile(context, file, "application/pdf", "Share Outstanding Report")
            file
        }

    fun exportAndShareCreditPdf(context: android.content.Context, rows: List<com.example.data.model.CreditReportRow>): Result<java.io.File> =
        runCatching {
            val doc = android.graphics.pdf.PdfDocument()
            val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create())
            val c = page.canvas
            val header = android.graphics.Paint().apply { color = android.graphics.Color.parseColor("#14532D") }
            c.drawRect(0f, 0f, 595f, 84f, header)
            val title = android.graphics.Paint().apply { color = android.graphics.Color.WHITE; textSize = 18f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
            c.drawText("SRI KUMARAN AGRO SERVICE", 28f, 38f, title)
            title.textSize = 11f
            c.drawText("Farmer Credit Report (${rows.size} accounts)", 28f, 60f, title)
            val p = android.graphics.Paint().apply { color = android.graphics.Color.parseColor("#0F2116"); textSize = 9.5f }
            val b = android.graphics.Paint(p).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
            var y = 112f
            c.drawText("Farmer", 28f, y, b)
            c.drawText("Limit", 180f, y, b)
            c.drawText("Outstanding", 265f, y, b)
            c.drawText("Available", 360f, y, b)
            c.drawText("Status", 455f, y, b)
            y += 16f
            rows.take(34).forEach { r ->
                c.drawText("${r.farmerName.take(18)} (${r.farmerCode})", 28f, y, p)
                c.drawText(CurrencyFormatter.formatInr(r.creditLimit), 180f, y, p)
                c.drawText(CurrencyFormatter.formatInr(r.outstandingBalance), 265f, y, p)
                c.drawText(CurrencyFormatter.formatInr(r.availableCredit), 360f, y, p)
                c.drawText(r.creditStatus, 455f, y, p)
                y += 18f
            }
            doc.finishPage(page)
            val dir = java.io.File(context.cacheDir, "pdfs").apply { mkdirs() }
            val file = java.io.File(dir, "SKAS_Farmer_Credit_Report.pdf")
            java.io.FileOutputStream(file).use { doc.writeTo(it) }
            doc.close()
            shareFile(context, file, "application/pdf", "Share Credit Report PDF")
            file
        }

    fun exportAndShareCreditCsv(context: android.content.Context, rows: List<com.example.data.model.CreditReportRow>): Result<java.io.File> =
        runCatching {
            val sb = StringBuilder()
            sb.append('\uFEFF') // UTF-8 BOM for Microsoft Excel compatibility
            sb.appendLine("Farmer Name,Farmer ID,Village,Approved Credit Limit,Outstanding Balance,Available Credit,Overdue Amount,Last Payment Date,Last Purchase Date,Credit Status")
            rows.forEach { r ->
                val esc = { v: String ->
                    val safe = if (v.isNotEmpty() && v[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) "'$v" else v
                    "\"${safe.replace("\"", "\"\"")}\""
                }
                sb.appendLine(
                    listOf(
                        esc(r.farmerName), esc(r.farmerCode), esc(r.village),
                        r.creditLimit, r.outstandingBalance, r.availableCredit, r.overdueAmount,
                        esc(r.lastPaymentDate ?: ""), esc(r.lastPurchaseDate ?: ""), esc(r.creditStatus),
                    ).joinToString(","),
                )
            }
            val dir = java.io.File(context.cacheDir, "pdfs").apply { mkdirs() }
            val file = java.io.File(dir, "SKAS_Farmer_Credit_Report.csv")
            file.writeText(sb.toString())
            shareFile(context, file, "text/csv", "Export Credit Report (Excel CSV)")
            file
        }

    private fun shareFile(context: android.content.Context, file: java.io.File, mime: String, title: String) {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = mime
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(android.content.Intent.createChooser(intent, title))
    }
}

object InventoryReportExporter {
    fun exportStockReportPdf(
        context: Context,
        title: String,
        report: com.example.data.model.StockReportResponse,
        printDirectly: Boolean = false,
    ): Result<File> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        val header = Paint().apply { color = Color.parseColor("#14532D") }
        c.drawRect(0f, 0f, 595f, 84f, header)
        val hPaint = Paint().apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText("SRI KUMARAN AGRO SERVICE", 28f, 36f, hPaint)
        hPaint.textSize = 11f
        c.drawText("$title (${report.rows.size} rows) • Total: ${CurrencyFormatter.formatInr(report.totalValue)}", 28f, 58f, hPaint)

        val p = Paint().apply { color = Color.parseColor("#0F2116"); textSize = 9.5f }
        val b = Paint(p).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        var y = 110f
        c.drawText("Item / Reference", 28f, y, b)
        c.drawText("Metric", 285f, y, b)
        c.drawText("Status", 385f, y, b)
        c.drawText("Value", 470f, y, b)
        y += 16f
        report.rows.take(36).forEach { r ->
            c.drawText(r.title.take(36), 28f, y, p)
            c.drawText(r.metric1.take(15), 285f, y, p)
            c.drawText(r.status.take(14), 385f, y, p)
            c.drawText(CurrencyFormatter.formatInr(r.value), 470f, y, p)
            y += 18f
        }
        doc.finishPage(page)
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Stock_Report_${report.reportType}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        if (printDirectly) {
            printFile(context, file, "SKAS $title")
        } else {
            shareFile(context, file, "application/pdf", "Share $title PDF")
        }
        file
    }

    fun exportStockReportCsv(
        context: Context,
        title: String,
        report: com.example.data.model.StockReportResponse,
    ): Result<File> = runCatching {
        val sb = StringBuilder()
        sb.append('\uFEFF') // UTF-8 BOM for Microsoft Excel
        sb.appendLine("Item,Details,Metric 1,Metric 2,Value,Status")
        val esc = { v: String ->
            val safe = if (v.isNotEmpty() && v[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) "'$v" else v
            "\"${safe.replace("\"", "\"\"")}\""
        }
        report.rows.forEach { r ->
            sb.appendLine(listOf(esc(r.title), esc(r.subtitle), esc(r.metric1), esc(r.metric2), r.value, esc(r.status)).joinToString(","))
        }
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_${report.reportType}.csv")
        file.writeText(sb.toString())
        shareFile(context, file, "text/csv", "Export $title (Excel CSV)")
        file
    }

    fun printPurchaseInvoice(context: Context, entry: com.example.data.model.PurchaseEntry): Result<Unit> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        val header = Paint().apply { color = Color.parseColor("#14532D") }
        c.drawRect(0f, 0f, 595f, 84f, header)
        val hPaint = Paint().apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText("SRI KUMARAN AGRO SERVICE", 28f, 36f, hPaint)
        hPaint.textSize = 11f
        c.drawText("Purchase Entry: ${entry.purchaseCode} • Status: ${entry.status.uppercase()}", 28f, 58f, hPaint)
        val p = Paint().apply { color = Color.parseColor("#0F2116"); textSize = 10f }
        val b = Paint(p).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        var y = 112f
        c.drawText("Supplier: ${entry.supplierName}", 28f, y, b)
        c.drawText("Invoice No: ${entry.supplierInvoiceNumber}", 360f, y, b)
        y += 18f
        c.drawText("Date: ${entry.purchaseDate}", 28f, y, p)
        c.drawText("Payment: ${entry.paymentStatus}", 360f, y, p)
        y += 24f
        c.drawText("Product / Batch", 28f, y, b)
        c.drawText("Qty+Free", 270f, y, b)
        c.drawText("Cost", 355f, y, b)
        c.drawText("Expiry", 425f, y, b)
        c.drawText("Total", 495f, y, b)
        y += 18f
        entry.items.take(28).forEach { it ->
            c.drawText("${it.productName.take(24)} (${it.batchNumber})", 28f, y, p)
            c.drawText("${it.quantity}+${it.freeQuantity}", 270f, y, p)
            c.drawText(CurrencyFormatter.formatInr(it.purchasePrice), 350f, y, p)
            c.drawText((it.expiryDate ?: "—").take(10), 425f, y, p)
            c.drawText(CurrencyFormatter.formatInr(it.lineTotal), 490f, y, p)
            y += 18f
        }
        y += 16f
        c.drawText("Total Purchase Amount: ${CurrencyFormatter.formatInr(entry.totalAmount)}", 310f, y, b)
        y += 18f
        c.drawText("Amount Paid: ${CurrencyFormatter.formatInr(entry.amountPaid)}", 310f, y, p)
        doc.finishPage(page)
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Purchase_${entry.purchaseCode}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        printFile(context, file, "SKAS Purchase ${entry.purchaseCode}")
    }

    private fun shareFile(context: Context, file: File, mime: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    private fun printFile(context: Context, file: File, jobName: String) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(o: PrintAttributes?, n: PrintAttributes?, cs: CancellationSignal?, cb: LayoutResultCallback?, e: Bundle?) {
                if (cs?.isCanceled == true) { cb?.onLayoutCancelled(); return }
                cb?.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
            }

            override fun onWrite(p: Array<out PageRange>?, dest: ParcelFileDescriptor?, cs: CancellationSignal?, cb: WriteResultCallback?) {
                if (dest == null) { cb?.onWriteFailed("No destination"); return }
                runCatching {
                    FileInputStream(file).use { inp -> FileOutputStream(dest.fileDescriptor).use { out -> inp.copyTo(out) } }
                    cb?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }.onFailure { cb?.onWriteFailed(it.message) }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }
}

object GstInvoiceExporter {
    enum class Action { DOWNLOAD_PDF, PRINT, SHARE, WHATSAPP }

    fun exportInvoice(
        context: Context,
        bill: com.example.data.model.Bill,
        farmer: com.example.data.model.Farmer,
        settings: com.example.data.model.BusinessSettings,
        action: Action,
    ): Result<File> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas

        val brand = bill.businessNameSnapshot.ifBlank { settings.businessName }.ifBlank { "SRI KUMARAN AGRO SERVICE" }
        val bizAddr = bill.businessAddressSnapshot.ifBlank { settings.address }
        val bizPhone = bill.businessPhoneSnapshot.ifBlank { settings.phone }
        val bizGstin = bill.businessGstinSnapshot?.takeIf { it.isNotBlank() } ?: settings.gstin?.takeIf { it.isNotBlank() }
        val terms = bill.invoiceTermsSnapshot.ifBlank { settings.invoiceTerms }

        // Header Banner
        c.drawRect(0f, 0f, 595f, 96f, Paint().apply { color = Color.parseColor("#14532D") })
        // Simple crisp emblem circle
        c.drawCircle(44f, 46f, 20f, Paint().apply { color = Color.parseColor("#22C55E"); isAntiAlias = true })
        c.drawText("SK", 33f, 51f, Paint().apply {
            color = Color.WHITE; textSize = 14f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        })

        val hTitle = Paint().apply {
            color = Color.WHITE; textSize = 17f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val hSub = Paint().apply { color = Color.parseColor("#DCFCE7"); textSize = 9.5f; isAntiAlias = true }
        c.drawText(brand, 74f, 32f, hTitle)
        if (bizAddr.isNotBlank()) c.drawText(bizAddr.take(66), 74f, 48f, hSub)
        val contactLine = buildString {
            if (bizPhone.isNotBlank()) append("Ph: $bizPhone")
            if (bizGstin != null) {
                if (isNotEmpty()) append("  •  ")
                append("GSTIN: $bizGstin")
            }
        }
        if (contactLine.isNotBlank()) c.drawText(contactLine, 74f, 64f, hSub)
        c.drawText(if (bizGstin != null) "TAX INVOICE" else "BILL OF SUPPLY / INVOICE", 74f, 82f, Paint(hSub).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })

        val p = Paint().apply { color = Color.parseColor("#0F2116"); textSize = 8.5f; isAntiAlias = true }
        val b = Paint(p).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val linePaint = Paint().apply { color = Color.parseColor("#D1E7D8"); strokeWidth = 1f }

        // Invoice & Customer Meta
        var y = 116f
        c.drawText("Invoice No: ${bill.billNumber}", 24f, y, b)
        c.drawText("Date: ${bill.billDate.take(10)}", 395f, y, b)
        y += 15f
        c.drawText("Customer: ${farmer.fullName} (${farmer.farmerCode})", 24f, y, p)
        c.drawText("Payment Mode: ${bill.paymentMode.uppercase()}", 395f, y, p)
        y += 14f
        val custAddr = bill.customerAddressSnapshot?.takeIf { it.isNotBlank() }
            ?: farmer.address.ifBlank { listOf(farmer.village, farmer.district).filter { it.isNotBlank() }.joinToString(", ") }
        c.drawText("Mobile: ${farmer.mobileNumber}  ${if (custAddr.isNotBlank()) "• $custAddr".take(45) else ""}", 24f, y, p)
        c.drawText("Tax Type: ${if (bill.isInterState) "Inter-State (IGST)" else "Intra-State (CGST+SGST)"}", 395f, y, p)
        y += 14f
        val custGstin = bill.customerGstinSnapshot?.takeIf { it.isNotBlank() } ?: farmer.gstin?.takeIf { it.isNotBlank() }
        if (custGstin != null) {
            c.drawText("Customer GSTIN: $custGstin", 24f, y, p)
            y += 14f
        }
        c.drawLine(24f, y, 571f, y, linePaint)
        y += 14f

        // Table Header
        c.drawRect(24f, y - 10f, 571f, y + 6f, Paint().apply { color = Color.parseColor("#EEF7F1") })
        c.drawText("Product", 28f, y, b)
        c.drawText("HSN", 168f, y, b)
        c.drawText("Qty", 216f, y, b)
        c.drawText("Rate", 248f, y, b)
        c.drawText("Disc", 295f, y, b)
        c.drawText("Taxable", 336f, y, b)
        c.drawText(if (bill.isInterState) "IGST" else "CGST+SGST", 396f, y, b)
        c.drawText("Total", 514f, y, b)
        y += 16f

        bill.items.take(22).forEach { it ->
            c.drawText(it.productName.take(22), 28f, y, p)
            c.drawText((it.hsnCode ?: "—").take(8), 168f, y, p)
            c.drawText(String.format(java.util.Locale.US, "%.2f", it.quantity).trimEnd('0').trimEnd('.'), 216f, y, p)
            c.drawText(String.format(java.util.Locale.US, "%.2f", it.unitPrice), 246f, y, p)
            c.drawText(String.format(java.util.Locale.US, "%.2f", it.discountAmount), 293f, y, p)
            c.drawText(String.format(java.util.Locale.US, "%.2f", it.taxableValue), 336f, y, p)
            val taxLabel = if (it.isExempt) {
                "Exempt"
            } else if (bill.isInterState) {
                "${it.igstRate}% / ${String.format(java.util.Locale.US, "%.2f", it.igstAmount)}"
            } else {
                "${String.format(java.util.Locale.US, "%.2f", it.cgstAmount)}+${String.format(java.util.Locale.US, "%.2f", it.sgstAmount)}"
            }
            c.drawText(taxLabel, 396f, y, p)
            c.drawText(CurrencyFormatter.formatInr(it.lineTotal), 506f, y, p)
            y += 17f
        }

        y += 6f
        c.drawLine(24f, y, 571f, y, linePaint)
        y += 18f

        // Totals Summary Box
        val tx = 345f
        val vx = 485f
        c.drawText("Taxable Value:", tx, y, p); c.drawText(CurrencyFormatter.formatInr(bill.taxableValue), vx, y, p); y += 14f
        c.drawText("Total Discount:", tx, y, p); c.drawText(CurrencyFormatter.formatInr(bill.totalDiscount), vx, y, p); y += 14f
        if (bill.isInterState) {
            c.drawText("IGST:", tx, y, p); c.drawText(CurrencyFormatter.formatInr(bill.igstAmount), vx, y, p); y += 14f
        } else {
            c.drawText("CGST:", tx, y, p); c.drawText(CurrencyFormatter.formatInr(bill.cgstAmount), vx, y, p); y += 14f
            c.drawText("SGST:", tx, y, p); c.drawText(CurrencyFormatter.formatInr(bill.sgstAmount), vx, y, p); y += 14f
        }
        c.drawText("Grand Total:", tx, y + 2f, b.apply { textSize = 10.5f })
        c.drawText(CurrencyFormatter.formatInr(bill.totalAmount), vx, y + 2f, b)
        b.textSize = 8.5f
        y += 18f
        c.drawText("Amount Paid:", tx, y, p); c.drawText(CurrencyFormatter.formatInr(bill.amountPaid), vx, y, p); y += 14f
        c.drawText("Balance Due:", tx, y, b); c.drawText(CurrencyFormatter.formatInr(bill.balanceDue), vx, y, b)

        // Terms & Authorized Signature
        var fy = 732f
        c.drawLine(24f, fy, 571f, fy, linePaint)
        fy += 16f
        c.drawText("Terms & Conditions:", 24f, fy, b)
        c.drawText("For $brand", 395f, fy, b)
        fy += 14f
        c.drawText(terms.take(72), 24f, fy, p)
        fy += 34f
        c.drawLine(395f, fy, 565f, fy, Paint().apply { color = Color.parseColor("#6B7280"); strokeWidth = 1f })
        c.drawText("Authorized Signatory", 435f, fy + 12f, p)

        doc.finishPage(page)
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val safeBillNo = bill.billNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "SKAS_Invoice_${safeBillNo}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()

        when (action) {
            Action.PRINT -> {
                val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                pm?.print("SKAS ${bill.billNumber}", object : PrintDocumentAdapter() {
                    override fun onLayout(o: PrintAttributes?, n: PrintAttributes?, cs: CancellationSignal?, cb: LayoutResultCallback?, e: Bundle?) {
                        if (cs?.isCanceled == true) { cb?.onLayoutCancelled(); return }
                        cb?.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
                    }
                    override fun onWrite(pg: Array<out PageRange>?, dest: ParcelFileDescriptor?, cs: CancellationSignal?, cb: WriteResultCallback?) {
                        if (dest == null) { cb?.onWriteFailed("No destination"); return }
                        runCatching {
                            FileInputStream(file).use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }
                            cb?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                        }.onFailure { cb?.onWriteFailed(it.message) }
                    }
                }, PrintAttributes.Builder().build())
            }
            Action.WHATSAPP -> {
                val msg = buildString {
                    appendLine(brand)
                    appendLine("Dear ${farmer.fullName},")
                    appendLine("Your invoice ${bill.billNumber} has been generated.")
                    appendLine("Total: ${CurrencyFormatter.formatInr(bill.totalAmount)} | Paid: ${CurrencyFormatter.formatInr(bill.amountPaid)} | Due: ${CurrencyFormatter.formatInr(bill.balanceDue)}")
                    appendLine("Thank you for choosing Sri Kumaran Agro Service.")
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val waIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    setPackage("com.whatsapp")
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, msg)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { context.startActivity(waIntent) }.onFailure {
                    val fallback = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TEXT, msg)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(fallback, "Share Invoice"))
                }
            }
            Action.DOWNLOAD_PDF, Action.SHARE -> {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share / Save Invoice ${bill.billNumber}"))
            }
        }
        file
    }
}

object AccountingReportExporter {
    fun exportPdf(
        context: Context,
        title: String,
        report: com.example.data.model.AccountingReportResponse,
        printDirectly: Boolean = false,
    ): Result<File> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        c.drawRect(0f, 0f, 595f, 84f, Paint().apply { color = Color.parseColor("#14532D") })
        val hPaint = Paint().apply {
            color = Color.WHITE; textSize = 17f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText("SRI KUMARAN AGRO SERVICE", 28f, 34f, hPaint)
        hPaint.textSize = 11f
        c.drawText("$title (${report.rows.size} rows) • Total: ${CurrencyFormatter.formatInr(report.totalValue)}", 28f, 58f, hPaint)

        val p = Paint().apply { color = Color.parseColor("#0F2116"); textSize = 8.5f }
        val b = Paint(p).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        var y = 110f
        c.drawText("Reference / Description", 24f, y, b)
        c.drawText("Details", 270f, y, b)
        c.drawText("Status", 415f, y, b)
        c.drawText("Amount", 495f, y, b)
        y += 16f
        report.rows.take(36).forEach { r ->
            c.drawText(r.title.take(34), 24f, y, p)
            c.drawText(r.metric1.take(22), 270f, y, p)
            c.drawText(r.status.take(12), 415f, y, p)
            c.drawText(CurrencyFormatter.formatInr(r.value), 485f, y, p)
            y += 18f
        }
        doc.finishPage(page)
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Accounting_${report.reportType}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()

        if (printDirectly) {
            val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            pm?.print("SKAS $title", object : PrintDocumentAdapter() {
                override fun onLayout(o: PrintAttributes?, n: PrintAttributes?, cs: CancellationSignal?, cb: LayoutResultCallback?, e: Bundle?) {
                    if (cs?.isCanceled == true) { cb?.onLayoutCancelled(); return }
                    cb?.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
                }
                override fun onWrite(pg: Array<out PageRange>?, dest: ParcelFileDescriptor?, cs: CancellationSignal?, cb: WriteResultCallback?) {
                    if (dest == null) { cb?.onWriteFailed("No destination"); return }
                    runCatching {
                        FileInputStream(file).use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }
                        cb?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    }.onFailure { cb?.onWriteFailed(it.message) }
                }
            }, PrintAttributes.Builder().build())
        } else {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Export $title PDF"))
        }
        file
    }

    fun exportCsv(
        context: Context,
        title: String,
        report: com.example.data.model.AccountingReportResponse,
    ): Result<File> = runCatching {
        val sb = StringBuilder().append('\uFEFF')
        sb.appendLine("Title,Subtitle,Metric 1,Metric 2,Value,Status")
        val esc = { v: String -> "\"${v.replace("\"", "\"\"")}\"" }
        report.rows.forEach { r ->
            sb.appendLine(listOf(esc(r.title), esc(r.subtitle), esc(r.metric1), esc(r.metric2), r.value, esc(r.status)).joinToString(","))
        }
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_${report.reportType}.csv")
        file.writeText(sb.toString())
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Export $title (Excel CSV)"))
        file
    }
}

object LoyaltyReportExporter {
    fun exportLoyaltyPdf(
        context: Context,
        dashboard: com.example.data.model.AdminLoyaltyDashboard,
    ): Result<File> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        c.drawRect(0f, 0f, 595f, 88f, Paint().apply { color = Color.parseColor("#14532D") })
        val hPaint = Paint().apply {
            color = Color.WHITE; textSize = 17f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText("SRI KUMARAN FARMER REWARDS", 28f, 34f, hPaint)
        hPaint.textSize = 10.5f
        c.drawText(
            "Members: ${dashboard.totalLoyaltyFarmers} • Issued: ${dashboard.totalPointsIssued} pts • Redeemed: ${dashboard.totalPointsRedeemed} pts • Liability: ${CurrencyFormatter.formatInr(dashboard.pointsLiabilityInr)}",
            28f, 60f, hPaint,
        )
        val p = Paint().apply { color = Color.parseColor("#0F2116"); textSize = 9f }
        val b = Paint(p).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        var y = 114f
        c.drawText("Farmer", 28f, y, b)
        c.drawText("Tier", 230f, y, b)
        c.drawText("Earned", 310f, y, b)
        c.drawText("Redeemed", 390f, y, b)
        c.drawText("Balance", 480f, y, b)
        y += 16f
        dashboard.topFarmers.take(34).forEach { f ->
            c.drawText("${f.fullName.take(22)} (${f.farmerCode})", 28f, y, p)
            c.drawText(f.membershipLevel.uppercase(), 230f, y, p)
            c.drawText("${f.totalPointsEarned}", 310f, y, p)
            c.drawText("${f.totalPointsRedeemed}", 390f, y, p)
            c.drawText("${f.pointsBalance} pts", 480f, y, p)
            y += 18f
        }
        doc.finishPage(page)
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Farmer_Rewards_Report.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Export Farmer Rewards PDF"))
        file
    }

    fun exportLoyaltyCsv(
        context: Context,
        dashboard: com.example.data.model.AdminLoyaltyDashboard,
    ): Result<File> = runCatching {
        val sb = StringBuilder().append('\uFEFF')
        sb.appendLine("Farmer Code,Farmer Name,Village,Membership Tier,Total Earned,Total Redeemed,Points Balance")
        val esc = { v: String -> "\"${v.replace("\"", "\"\"")}\"" }
        dashboard.topFarmers.forEach { f ->
            sb.appendLine(listOf(esc(f.farmerCode), esc(f.fullName), esc(f.village), esc(f.membershipLevel.uppercase()), f.totalPointsEarned, f.totalPointsRedeemed, f.pointsBalance).joinToString(","))
        }
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Farmer_Rewards.csv")
        file.writeText(sb.toString())
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Export Farmer Rewards (Excel CSV)"))
        file
    }
}

object MasterAdminExporter {
    fun exportReportPdf(
        context: Context,
        report: com.example.data.model.ConsolidatedReportResponse,
        printDirectly: Boolean = false,
    ): Result<File> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        c.drawRect(0f, 0f, 595f, 88f, Paint().apply { color = Color.parseColor("#14532D") })
        val hPaint = Paint().apply {
            color = Color.WHITE; textSize = 15f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText("SRI KUMARAN AGRO SERVICE", 24f, 30f, hPaint)
        hPaint.textSize = 11f
        c.drawText("${report.title}  (${report.from} to ${report.to})", 24f, 52f, hPaint)
        hPaint.textSize = 9.5f
        c.drawText("Summary Total: ${CurrencyFormatter.formatInr(report.totalAmount)}  •  Rows: ${report.rows.size}", 24f, 72f, hPaint)

        val p = Paint().apply { color = Color.parseColor("#0F2116"); textSize = 8.2f }
        val b = Paint(p).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val colCount = report.columns.size.coerceAtLeast(1)
        val colW = 547f / colCount
        var y = 114f
        report.columns.forEachIndexed { idx, col ->
            c.drawText(col.take(16), 24f + idx * colW, y, b)
        }
        y += 16f
        report.rows.take(36).forEach { row ->
            row.forEachIndexed { idx, cell ->
                if (idx < colCount) c.drawText(cell.take(18), 24f + idx * colW, y, p)
            }
            y += 18f
        }
        doc.finishPage(page)
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Master_${report.reportType}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()

        if (printDirectly) {
            val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            pm?.print("SKAS ${report.title}", object : PrintDocumentAdapter() {
                override fun onLayout(o: PrintAttributes?, n: PrintAttributes?, cs: CancellationSignal?, cb: LayoutResultCallback?, e: Bundle?) {
                    if (cs?.isCanceled == true) { cb?.onLayoutCancelled(); return }
                    cb?.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
                }
                override fun onWrite(pg: Array<out PageRange>?, dest: ParcelFileDescriptor?, cs: CancellationSignal?, cb: WriteResultCallback?) {
                    if (dest == null) { cb?.onWriteFailed("No destination"); return }
                    runCatching {
                        FileInputStream(file).use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }
                        cb?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    }.onFailure { cb?.onWriteFailed(it.message) }
                }
            }, PrintAttributes.Builder().build())
        } else {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Export ${report.title} PDF"))
        }
        file
    }

    fun exportReportCsv(
        context: Context,
        report: com.example.data.model.ConsolidatedReportResponse,
    ): Result<File> = runCatching {
        val sb = StringBuilder().append('\uFEFF')
        val esc = { v: String -> "\"${v.replace("\"", "\"\"")}\"" }
        sb.appendLine(report.columns.joinToString(",") { esc(it) })
        report.rows.forEach { row ->
            sb.appendLine(row.joinToString(",") { esc(it) })
        }
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Master_${report.reportType}.csv")
        file.writeText(sb.toString())
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Export ${report.title} (Excel CSV)"))
        file
    }

    fun shareBackupFile(
        context: Context,
        backup: com.example.data.model.BackupExportResponse,
    ): Result<File> = runCatching {
        val dir = File(context.cacheDir, "backups").apply { mkdirs() }
        val safeName = backup.filename.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "skas_backup.${backup.format}" }
        val file = File(dir, safeName)
        file.writeText(backup.content)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = if (backup.format == "csv") "text/csv" else "application/json"
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = mime; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Save Secure Backup ($safeName)"))
        file
    }
}

object Phase9Exporter {
    fun exportFarmerIdCardPdf(
        context: Context,
        qrId: com.example.data.model.FarmerQrIdResponse,
        printDirectly: Boolean = false,
    ): Result<File> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 380, 1).create())
        val c = page.canvas

        // Card background
        c.drawColor(Color.WHITE)
        c.drawRect(0f, 0f, 595f, 86f, Paint().apply { color = Color.parseColor("#14532D") })
        val title = Paint().apply {
            color = Color.WHITE; textSize = 18f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val sub = Paint().apply { color = Color.parseColor("#DCFCE7"); textSize = 10.5f; isAntiAlias = true }
        c.drawText("SRI KUMARAN AGRO SERVICE", 28f, 38f, title)
        c.drawText("Digital Farmer Identity Card  •  Your Trusted Partner in Farming", 28f, 62f, sub)

        val label = Paint().apply { color = Color.parseColor("#4A6152"); textSize = 10f; isAntiAlias = true }
        val value = Paint().apply {
            color = Color.parseColor("#0F2116"); textSize = 14f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }

        var y = 126f
        c.drawText("FARMER NAME", 28f, y, label); y += 20f
        c.drawText(qrId.fullName.ifBlank { "Farmer" }, 28f, y, value); y += 28f
        c.drawText("UNIQUE FARMER ID", 28f, y, label); y += 20f
        c.drawText(qrId.farmerCode.ifBlank { "—" }, 28f, y, value); y += 28f
        c.drawText("MOBILE (MASKED)", 28f, y, label); y += 18f
        c.drawText(qrId.maskedMobile.ifBlank { "—" }, 28f, y, value.apply { textSize = 12f }); y += 26f
        c.drawText("VILLAGE / DISTRICT", 28f, y, label); y += 18f
        val loc = listOf(qrId.village, qrId.district).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "—" }
        c.drawText(loc, 28f, y, value); y += 26f
        val statusColor = if (qrId.isActive && qrId.qrStatus == "active") "#15803D" else "#B91C1C"
        c.drawText(
            "STATUS: ${if (qrId.isActive && qrId.qrStatus == "active") "ACTIVE" else "INACTIVE / REVOKED"}",
            28f,
            y,
            Paint().apply { color = Color.parseColor(statusColor); textSize = 11f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true },
        )

        // Real opaque QR token on right side (zero PII inside QR)
        if (qrId.qrToken.isNotBlank()) {
            val qrBmp = QrCodeUtil.generateQrBitmap(qrId.qrToken, 200)
            if (qrBmp != null) {
                c.drawBitmap(qrBmp, 362f, 114f, null)
            }
            c.drawText("Scan at shop counter", 408f, 330f, label)
        }
        c.drawText("QR contains only a revocable opaque verification token.", 28f, 356f, Paint(label).apply { textSize = 8.5f })

        doc.finishPage(page)
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Farmer_ID_${qrId.farmerCode.ifBlank { "Card" }}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()

        if (printDirectly) {
            printPdfDirect(context, file, "SKAS Farmer ID ${qrId.farmerCode}")
        } else {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Share Farmer Digital ID Card"))
        }
        file
    }

    fun exportCertificatePdf(
        context: Context,
        farmer: Farmer,
        cert: com.example.data.model.AccountCertificate,
        resp: com.example.data.model.FarmerCertificatesResponse,
        printDirectly: Boolean = false,
    ): Result<File> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas

        c.drawRect(0f, 0f, 595f, 108f, Paint().apply { color = Color.parseColor("#14532D") })
        val hTitle = Paint().apply {
            color = Color.WHITE; textSize = 20f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val hSub = Paint().apply { color = Color.parseColor("#DCFCE7"); textSize = 10.5f; isAntiAlias = true }
        c.drawText(resp.businessName.ifBlank { "SRI KUMARAN AGRO SERVICE" }, 32f, 40f, hTitle)
        if (resp.businessAddress.isNotBlank()) c.drawText(resp.businessAddress.take(70), 32f, 60f, hSub)
        if (resp.businessPhone.isNotBlank()) c.drawText("Phone: ${resp.businessPhone}", 32f, 78f, hSub)
        c.drawText("ACCOUNT BALANCE CERTIFICATE", 32f, 96f, Paint(hSub).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) })

        val p = Paint().apply { color = Color.parseColor("#0F2116"); textSize = 11.5f; isAntiAlias = true }
        val b = Paint(p).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val muted = Paint().apply { color = Color.parseColor("#4A6152"); textSize = 9.5f; isAntiAlias = true }
        val line = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 1f }

        var y = 148f
        c.drawText("Certificate Reference: ${cert.certificateRef}", 32f, y, b)
        c.drawText("Status: ${cert.status.uppercase()}", 420f, y, b)
        y += 20f
        c.drawText("Statement Period: ${cert.periodFrom ?: "Inception"} to ${cert.periodTo}", 32f, y, p)
        y += 20f
        c.drawText("Balance As Of Date: ${cert.asOfDate}", 32f, y, b)
        y += 26f
        c.drawLine(32f, y, 563f, y, line); y += 26f

        c.drawText("This is to certify that the account balance maintained by Sri Kumaran Agro Service", 32f, y, p); y += 20f
        c.drawText("for the following farmer account as per our recorded ledger entries is as follows:", 32f, y, p); y += 34f

        c.drawText("Farmer Name:", 42f, y, muted); c.drawText(cert.farmerName.ifBlank { farmer.fullName }, 210f, y, b); y += 22f
        c.drawText("Unique Farmer ID:", 42f, y, muted); c.drawText(cert.farmerCode.ifBlank { farmer.farmerCode }, 210f, y, b); y += 22f
        c.drawText("Village / District:", 42f, y, muted)
        c.drawText(listOf(farmer.village, farmer.district).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "—" }, 210f, y, p)
        y += 32f

        c.drawRect(32f, y - 16f, 563f, y + 120f, Paint().apply { color = Color.parseColor("#F0FDF4") })
        c.drawText("Account Summary (As of ${cert.asOfDate})", 46f, y + 4f, b); y += 30f
        c.drawText("Opening Balance:", 46f, y, p); c.drawText(CurrencyFormatter.formatInr(cert.openingBalance), 390f, y, b); y += 22f
        c.drawText("Total Purchases (Debit):", 46f, y, p); c.drawText(CurrencyFormatter.formatInr(cert.totalPurchases), 390f, y, p); y += 22f
        c.drawText("Total Payments (Credit):", 46f, y, p); c.drawText(CurrencyFormatter.formatInr(cert.totalPayments), 390f, y, p); y += 24f
        c.drawText("Closing Outstanding Balance:", 46f, y, b)
        c.drawText(CurrencyFormatter.formatInr(cert.closingBalance), 390f, y, b.apply { textSize = 13f })
        b.textSize = 11.5f
        y += 58f

        c.drawText("Disclaimer:", 32f, y, b); y += 16f
        c.drawText("This balance certificate reflects recorded transactions up to ${cert.asOfDate} only.", 32f, y, muted); y += 14f
        c.drawText("Transactions posted after this date, pending adjustments, or cancelled entries are excluded.", 32f, y, muted)

        val sy = 700f
        c.drawLine(360f, sy, 555f, sy, line)
        c.drawText(resp.signatoryName.ifBlank { "Authorized Signatory" }, 360f, sy + 18f, b)
        c.drawText(resp.signatoryTitle.ifBlank { "Sri Kumaran Agro Service" }, 360f, sy + 34f, muted)

        doc.finishPage(page)
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val file = File(dir, "SKAS_Certificate_${cert.certificateRef.replace("/", "_")}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()

        if (printDirectly) {
            printPdfDirect(context, file, "SKAS Certificate ${cert.certificateRef}")
        } else {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Download / Share Balance Certificate"))
        }
        file
    }

    fun openWhatsAppSupport(
        context: Context,
        config: com.example.data.model.SupportConfigResponse,
        farmerCode: String,
    ): Result<Unit> = runCatching {
        val digits = config.whatsappSupportNumber.filter { it.isDigit() }
        require(digits.isNotBlank()) { "Shop WhatsApp support number is not configured yet." }
        val e164 = if (digits.length == 10) "91$digits" else digits
        val safeTemplate = config.whatsappSupportMessage
            .ifBlank { "Hello Sri Kumaran Agro Service, I need assistance with my farmer account." }
        val finalMsg = if (config.whatsappIncludeFarmerId && farmerCode.isNotBlank()) {
            if (safeTemplate.contains("{FARMER_ID}")) safeTemplate.replace("{FARMER_ID}", farmerCode)
            else "$safeTemplate (Farmer ID: $farmerCode)"
        } else {
            safeTemplate.replace("{FARMER_ID}", "").trim()
        }
        val uri = Uri.parse("https://wa.me/$e164?text=${Uri.encode(finalMsg)}")
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun printPdfDirect(context: Context, file: File, jobName: String) {
        val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        pm.print(jobName, object : PrintDocumentAdapter() {
            override fun onLayout(o: PrintAttributes?, n: PrintAttributes?, cs: CancellationSignal?, cb: LayoutResultCallback?, e: Bundle?) {
                if (cs?.isCanceled == true) { cb?.onLayoutCancelled(); return }
                cb?.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
            }
            override fun onWrite(pg: Array<out PageRange>?, dest: ParcelFileDescriptor?, cs: CancellationSignal?, cb: WriteResultCallback?) {
                if (dest == null) { cb?.onWriteFailed("No destination"); return }
                runCatching {
                    FileInputStream(file).use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }
                    cb?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }.onFailure { cb?.onWriteFailed(it.message) }
            }
        }, PrintAttributes.Builder().build())
    }
}



