package com.example.core.common

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.domain.model.DefaultCategories
import com.example.domain.model.Receipt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class ReportExporter(private val context: Context) {

    private val exportsDir: File
        get() = File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }

    suspend fun generateCsvFile(
        receipts: List<Receipt>,
        datePattern: String = "MM/dd/yyyy"
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(exportsDir, "snapreceipt_report_${System.currentTimeMillis()}.csv")
            val sb = StringBuilder()
            sb.appendLine("Receipt ID,Merchant,Purchase Date,Category,Subtotal,Tax,Tip,Total,Currency,Notes")
            receipts.forEach { r ->
                val merchant = csvEscape(r.merchantName ?: "Unknown Merchant")
                val date = csvEscape(DateFormatter.formatEpochDay(r.purchaseDateEpochDay, datePattern))
                val category = csvEscape(DefaultCategories.byId(r.categoryId).name)
                val subtotal = r.subtotalCents?.let { MoneyFormatter.formatCentsForInput(it) } ?: ""
                val tax = r.taxCents?.let { MoneyFormatter.formatCentsForInput(it) } ?: ""
                val tip = r.tipCents?.let { MoneyFormatter.formatCentsForInput(it) } ?: ""
                val total = MoneyFormatter.formatCentsForInput(r.totalCents ?: 0L)
                val currency = csvEscape(r.currencyCode)
                val notes = csvEscape(r.notes.orEmpty())
                sb.appendLine("${csvEscape(r.id)},$merchant,$date,$category,$subtotal,$tax,$tip,$total,$currency,$notes")
            }
            file.writeText(sb.toString(), Charsets.UTF_8)
            file
        }
    }

    suspend fun generatePdfReport(
        receipts: List<Receipt>,
        reportTitle: String,
        dateRangeLabel: String,
        datePattern: String = "MM/dd/yyyy"
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(exportsDir, "snapreceipt_report_${System.currentTimeMillis()}.pdf")
            val pdf = PdfDocument()
            val pageWidth = 612
            val pageHeight = 792
            val margin = 40f

            val titlePaint = Paint().apply {
                color = Color.parseColor("#17263D")
                textSize = 20f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val headingPaint = Paint().apply {
                color = Color.parseColor("#17263D")
                textSize = 13f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val bodyPaint = Paint().apply {
                color = Color.parseColor("#202938")
                textSize = 11f
                typeface = Typeface.DEFAULT
            }
            val mutedPaint = Paint().apply {
                color = Color.parseColor("#697586")
                textSize = 10f
                typeface = Typeface.DEFAULT
            }
            val linePaint = Paint().apply {
                color = Color.parseColor("#E5EAF0")
                strokeWidth = 1f
            }

            var pageNumber = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            var canvas = page.canvas
            var y = 48f

            fun newPageIfNeeded(requiredHeight: Float) {
                if (y + requiredHeight > pageHeight - 48f) {
                    pdf.finishPage(page)
                    pageNumber++
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    canvas = page.canvas
                    y = 48f
                }
            }

            canvas.drawText(reportTitle, margin, y, titlePaint)
            y += 20f
            canvas.drawText("Date Range: $dateRangeLabel", margin, y, mutedPaint)
            y += 15f
            canvas.drawText("Generated: ${DateFormatter.formatTimestamp(System.currentTimeMillis())}", margin, y, mutedPaint)
            y += 22f

            val totalCents = receipts.sumOf { it.totalCents ?: 0L }
            canvas.drawText("Total Recorded Spending: ${MoneyFormatter.formatCents(totalCents)}", margin, y, headingPaint)
            y += 16f
            canvas.drawText("Saved Receipts: ${receipts.size}", margin, y, bodyPaint)
            y += 14f
            canvas.drawText("Note: Summary reflects saved receipts only and may not represent all bank transactions.", margin, y, mutedPaint)
            y += 22f
            canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
            y += 20f

            canvas.drawText("Category Totals", margin, y, headingPaint)
            y += 16f
            val categoryTotals = receipts.groupBy { it.categoryId }
                .mapValues { (_, list) -> list.sumOf { it.totalCents ?: 0L } }
                .entries.sortedByDescending { it.value }
            categoryTotals.forEach { (catId, sum) ->
                newPageIfNeeded(18f)
                val catName = DefaultCategories.byId(catId).name
                canvas.drawText(catName, margin, y, bodyPaint)
                canvas.drawText(MoneyFormatter.formatCents(sum), pageWidth - margin - 80f, y, bodyPaint)
                y += 15f
            }

            y += 10f
            newPageIfNeeded(36f)
            canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
            y += 20f
            canvas.drawText("Expense Table", margin, y, headingPaint)
            y += 18f

            canvas.drawText("Date", margin, y, headingPaint)
            canvas.drawText("Merchant", margin + 80f, y, headingPaint)
            canvas.drawText("Category", margin + 270f, y, headingPaint)
            canvas.drawText("Total", pageWidth - margin - 70f, y, headingPaint)
            y += 8f
            canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
            y += 15f

            receipts.forEach { r ->
                newPageIfNeeded(20f)
                val dateStr = DateFormatter.formatEpochDay(r.purchaseDateEpochDay, datePattern)
                val merchant = (r.merchantName ?: "Unknown").take(26)
                val cat = DefaultCategories.byId(r.categoryId).name.take(20)
                val totalStr = MoneyFormatter.formatCents(r.totalCents ?: 0L, r.currencyCode)
                canvas.drawText(dateStr, margin, y, bodyPaint)
                canvas.drawText(merchant, margin + 80f, y, bodyPaint)
                canvas.drawText(cat, margin + 270f, y, bodyPaint)
                canvas.drawText(totalStr, pageWidth - margin - 70f, y, bodyPaint)
                y += 16f
            }

            pdf.finishPage(page)
            FileOutputStream(file).use { out -> pdf.writeTo(out) }
            pdf.close()
            file
        }
    }

    fun getUriForFile(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun createShareFileIntent(file: File, mimeType: String, subject: String): Intent {
        val uri = getUriForFile(file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun createShareImagesIntent(imagePaths: List<String>, subject: String): Intent? {
        val uris = imagePaths.mapNotNull { path ->
            val f = File(path)
            if (f.exists()) getUriForFile(f) else null
        }
        if (uris.isEmpty()) return null
        return if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uris.first())
                putExtra(Intent.EXTRA_SUBJECT, subject)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    suspend fun copyFileToUri(sourceFile: File, targetUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("Unable to write to chosen destination.")
            Unit
        }
    }

    private fun csvEscape(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n')
        return if (needsQuotes) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }
}
