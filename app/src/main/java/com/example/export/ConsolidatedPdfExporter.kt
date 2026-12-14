package com.example.export

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.EntityGroupDoc
import com.example.data.model.ReceiptDoc
import com.example.domain.ReceiptDomainLogic
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Generates Consolidated Receipt Report PDFs directly on-device using Android PdfDocument,
 * styled to match the clean blue-accented tabular report layout with full Kannada + English Unicode rendering.
 */
class ConsolidatedPdfExporter(private val context: Context) {

    private val pageWidth = 595 // A4 points (72 dpi)
    private val pageHeight = 842
    private val marginX = 34f
    private val contentWidth = pageWidth - marginX * 2

    private enum class ReportKind { TEMPLE, VEGETABLE, GENERAL }

    private data class ColumnSpec(
        val title: String,
        val widthFraction: Float,
        val rightAligned: Boolean = false
    )

    private data class ReportGroup(
        val name: String,
        val address: String,
        val categoryLabel: String,
        val kind: ReportKind,
        val receipts: List<ReceiptDoc>,
        val dateRangeText: String,
        val totalAmount: Double
    )

    fun generateConsolidatedPdf(
        receipts: List<ReceiptDoc>,
        entityGroups: List<EntityGroupDoc>,
        reportTitle: String = "Consolidated Receipt Report",
        templeGroupedMode: Boolean = false
    ): File {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val prefix = if (templeGroupedMode) "ReceiptIQ_Temple_Report" else "ReceiptIQ_Consolidated"
        val outFile = File(exportsDir, "${prefix}_$stamp.pdf")

        val regularFace = buildReportTypeface(bold = false)
        val boldFace = buildReportTypeface(bold = true)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFace
            textSize = 18f
            color = Color.parseColor("#111827")
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regularFace
            textSize = 9f
            color = Color.parseColor("#4B5563")
        }
        val groupTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFace
            textSize = 13.5f
            color = Color.parseColor("#1E3A8A")
        }
        val groupMetaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regularFace
            textSize = 9.2f
            color = Color.parseColor("#374151")
        }
        val tableHeaderTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFace
            textSize = 8.8f
            color = Color.WHITE
        }
        val cellTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regularFace
            textSize = 8.8f
            color = Color.parseColor("#1F2937")
        }
        val summaryBoldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFace
            textSize = 9.8f
            color = Color.parseColor("#1F2937")
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regularFace
            textSize = 8f
            color = Color.parseColor("#68758A")
        }

        val headerBlueFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2859E8")
            style = Paint.Style.FILL
        }
        val accentDividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2859E8")
            strokeWidth = 1.8f
            style = Paint.Style.STROKE
        }
        val cellBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D8DEEA")
            strokeWidth = 0.6f
            style = Paint.Style.STROKE
        }
        val evenRowFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F9FAFB")
            style = Paint.Style.FILL
        }
        val whiteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val groupFooterFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F3F6FF")
            style = Paint.Style.FILL
        }
        val groupFooterBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C7D2FE")
            strokeWidth = 0.9f
            style = Paint.Style.STROKE
        }
        val overallFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EEF2FF")
            style = Paint.Style.FILL
        }
        val overallBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6366F1")
            strokeWidth = 1.1f
            style = Paint.Style.STROKE
        }

        val doc = PdfDocument()
        var pageNumber = 1
        var currentPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = currentPage.canvas
        var y = 38f

        fun finishAndStartNewPage() {
            drawPageFooter(canvas, pageNumber, footerPaint)
            doc.finishPage(currentPage)
            pageNumber++
            currentPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = currentPage.canvas
            y = 38f
        }

        fun ensureSpace(needed: Float): Boolean {
            if (y + needed > pageHeight - 44f) {
                finishAndStartNewPage()
                return true
            }
            return false
        }

        fun buildStaticLayout(
            text: CharSequence,
            paint: TextPaint,
            width: Float,
            align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
        ): StaticLayout {
            val safeWidth = width.toInt().coerceAtLeast(10)
            return StaticLayout.Builder
                .obtain(text, 0, text.length, paint, safeWidth)
                .setAlignment(align)
                .setLineSpacing(1.5f, 1.0f)
                .setIncludePad(false)
                .build()
        }

        fun drawStaticLayout(layout: StaticLayout, x: Float, topY: Float) {
            canvas.save()
            canvas.translate(x, topY)
            layout.draw(canvas)
            canvas.restore()
        }

        fun drawLabeledMeta(label: String, value: String) {
            val spannable = SpannableStringBuilder().apply {
                append(label)
                setSpan(StyleSpan(Typeface.BOLD), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(" ")
                append(value)
            }
            val layout = buildStaticLayout(spannable, groupMetaPaint, contentWidth)
            ensureSpace(layout.height + 4f)
            drawStaticLayout(layout, marginX, y)
            y += layout.height + 3.5f
        }

        fun drawTableHeader(columns: List<ColumnSpec>, colWidths: List<Float>) {
            val cellPadX = 6f
            val cellPadY = 6.5f
            val layouts = columns.mapIndexed { idx, col ->
                val align = if (col.rightAligned) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                buildStaticLayout(col.title, tableHeaderTextPaint, colWidths[idx] - cellPadX * 2, align)
            }
            val rowHeight = (layouts.maxOfOrNull { it.height } ?: 12) + cellPadY * 2
            ensureSpace(rowHeight + 18f)

            var x = marginX
            columns.forEachIndexed { idx, _ ->
                val w = colWidths[idx]
                canvas.drawRect(x, y, x + w, y + rowHeight, headerBlueFill)
                canvas.drawRect(x, y, x + w, y + rowHeight, cellBorderPaint)
                val textY = y + (rowHeight - layouts[idx].height) / 2f
                drawStaticLayout(layouts[idx], x + cellPadX, textY)
                x += w
            }
            y += rowHeight
        }

        fun drawTableRow(
            values: List<String>,
            columns: List<ColumnSpec>,
            colWidths: List<Float>,
            isEven: Boolean
        ) {
            val cellPadX = 6f
            val cellPadY = 6.5f
            val layouts = values.mapIndexed { idx, value ->
                val align = if (columns[idx].rightAligned) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                buildStaticLayout(value, cellTextPaint, colWidths[idx] - cellPadX * 2, align)
            }
            val rowHeight = (layouts.maxOfOrNull { it.height } ?: 12) + cellPadY * 2
            val brokePage = ensureSpace(rowHeight)
            if (brokePage) {
                drawTableHeader(columns, colWidths)
            }

            val bgPaint = if (isEven) evenRowFill else whiteFill
            var x = marginX
            values.forEachIndexed { idx, _ ->
                val w = colWidths[idx]
                canvas.drawRect(x, y, x + w, y + rowHeight, bgPaint)
                canvas.drawRect(x, y, x + w, y + rowHeight, cellBorderPaint)
                drawStaticLayout(layouts[idx], x + cellPadX, y + cellPadY)
                x += w
            }
            y += rowHeight
        }

        // 1. Report Title & Metadata (exact reference header style)
        val effectiveTitle = reportTitle.ifBlank { "Consolidated Receipt Report" }
        val titleLayout = buildStaticLayout(effectiveTitle, titlePaint, contentWidth)
        drawStaticLayout(titleLayout, marginX, y)
        y += titleLayout.height + 5f

        val utcFmt = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val metaText = "Generated: ${utcFmt.format(Date())} · Selected receipts: ${receipts.size}"
        val metaLayout = buildStaticLayout(metaText, metaPaint, contentWidth)
        drawStaticLayout(metaLayout, marginX, y)
        y += metaLayout.height + 16f

        if (receipts.isEmpty()) {
            val emptyLayout = buildStaticLayout("No receipts available for this report selection.", cellTextPaint, contentWidth)
            drawStaticLayout(emptyLayout, marginX, y)
        } else {
            val groups = buildReportGroups(receipts, entityGroups, templeGroupedMode)
            val combinedTotal = groups.sumOf { it.totalAmount }

            groups.forEachIndexed { groupIdx, group ->
                if (groupIdx > 0) {
                    finishAndStartNewPage()
                }

                // Group Header (Deep Navy Entity Name + Address / Category / Date Range + Blue Divider)
                val groupTitleLayout = buildStaticLayout(group.name, groupTitlePaint, contentWidth)
                ensureSpace(groupTitleLayout.height + 58f)
                drawStaticLayout(groupTitleLayout, marginX, y)
                y += groupTitleLayout.height + 6f

                if (group.address.isNotBlank()) {
                    drawLabeledMeta("Address:", group.address)
                }
                drawLabeledMeta("Category:", group.categoryLabel)
                drawLabeledMeta("Date Range:", group.dateRangeText)

                y += 5f
                canvas.drawLine(marginX, y, marginX + contentWidth, y, accentDividerPaint)
                y += 12f

                // Columns per category kind
                val columns = when (group.kind) {
                    ReportKind.TEMPLE -> listOf(
                        ColumnSpec("Sl. No.", 0.08f),
                        ColumnSpec("Receipt No.", 0.16f),
                        ColumnSpec("Date", 0.14f),
                        ColumnSpec("Donor Name", 0.42f),
                        ColumnSpec("Amount", 0.20f, rightAligned = true)
                    )
                    ReportKind.VEGETABLE -> listOf(
                        ColumnSpec("Sl. No.", 0.07f),
                        ColumnSpec("Receipt No.", 0.12f),
                        ColumnSpec("Date", 0.12f),
                        ColumnSpec("Item / Product", 0.31f),
                        ColumnSpec("Quantity", 0.11f),
                        ColumnSpec("Unit Price", 0.13f, rightAligned = true),
                        ColumnSpec("Amount", 0.14f, rightAligned = true)
                    )
                    ReportKind.GENERAL -> listOf(
                        ColumnSpec("Sl. No.", 0.07f),
                        ColumnSpec("Receipt No.", 0.13f),
                        ColumnSpec("Date", 0.12f),
                        ColumnSpec("Details / Items", 0.38f),
                        ColumnSpec("Payment Method", 0.15f),
                        ColumnSpec("Amount", 0.15f, rightAligned = true)
                    )
                }
                val colWidths = columns.map { it.widthFraction * contentWidth }

                drawTableHeader(columns, colWidths)

                group.receipts.forEachIndexed { idx, r ->
                    val slNo = (idx + 1).toString()
                    val recNo = r.extractedReceiptNumber?.takeIf { it.isNotBlank() } ?: "—"
                    val dateStr = formatShortDate(r.extractedDateMillis)
                    val amtStr = formatReportCurrency(r.extractedAmount)

                    val rowValues = when (group.kind) {
                        ReportKind.TEMPLE -> {
                            val donor = r.extractedDonor?.takeIf { it.isNotBlank() }
                                ?: r.fields.firstOrNull {
                                    it.key.equals("donor_name", ignoreCase = true) ||
                                        it.key.equals("payer_name", ignoreCase = true)
                                }?.value?.takeIf { it.isNotBlank() }
                                ?: r.originalFilename
                            listOf(slNo, recNo, dateStr, donor, amtStr)
                        }
                        ReportKind.VEGETABLE -> {
                            val itemDesc = if (r.items.isNotEmpty()) {
                                r.items.joinToString(", ") { it.name }
                            } else {
                                r.fields.firstOrNull {
                                    it.key.contains("item", ignoreCase = true) ||
                                        it.key.contains("product", ignoreCase = true)
                                }?.value ?: r.originalFilename
                            }
                            val qtyStr = if (r.items.size == 1) {
                                formatQty(r.items.first().quantity)
                            } else if (r.items.isNotEmpty()) {
                                "${r.items.size} items"
                            } else "—"
                            val unitStr = if (r.items.size == 1 && r.items.first().unitPrice != null) {
                                formatReportCurrency(r.items.first().unitPrice)
                            } else "—"
                            listOf(slNo, recNo, dateStr, itemDesc, qtyStr, unitStr, amtStr)
                        }
                        ReportKind.GENERAL -> {
                            val details = when {
                                r.items.isNotEmpty() -> r.items.joinToString(", ") { it.name }
                                !r.extractedDonor.isNullOrBlank() -> r.extractedDonor
                                else -> r.originalFilename
                            }
                            val method = r.extractedPaymentMethod?.takeIf { it.isNotBlank() } ?: "—"
                            listOf(slNo, recNo, dateStr, details, method, amtStr)
                        }
                    }

                    drawTableRow(rowValues, columns, colWidths, isEven = idx % 2 == 1)
                }

                // Group Footer Box (Ice-Blue Rounded Card)
                y += 10f
                val countLine = "Total number of receipts: ${group.receipts.size}"
                val amountLabel = if (group.kind == ReportKind.TEMPLE) {
                    "Total donation amount: ${formatReportCurrency(group.totalAmount)}"
                } else {
                    "Total amount: ${formatReportCurrency(group.totalAmount)}"
                }
                val countLayout = buildStaticLayout(countLine, summaryBoldPaint, contentWidth - 22f)
                val amountLayout = buildStaticLayout(amountLabel, summaryBoldPaint, contentWidth - 22f)
                val footerBoxHeight = countLayout.height + amountLayout.height + 24f
                ensureSpace(footerBoxHeight + 8f)

                val footerRect = RectF(marginX, y, marginX + contentWidth, y + footerBoxHeight)
                canvas.drawRoundRect(footerRect, 5f, 5f, groupFooterFill)
                canvas.drawRoundRect(footerRect, 5f, 5f, groupFooterBorder)
                drawStaticLayout(countLayout, marginX + 11f, y + 9f)
                drawStaticLayout(amountLayout, marginX + 11f, y + 13f + countLayout.height)
                y += footerBoxHeight + 12f
            }

            // Overall Summary Box (Indigo-Bordered Rounded Card)
            val overallText = "Overall Summary: ${receipts.size} receipt(s) across ${groups.size} group(s) · Combined Total: ${formatReportCurrency(combinedTotal)}"
            val overallLayout = buildStaticLayout(overallText, summaryBoldPaint, contentWidth - 22f)
            val overallHeight = overallLayout.height + 20f
            ensureSpace(overallHeight + 6f)

            val overallRect = RectF(marginX, y, marginX + contentWidth, y + overallHeight)
            canvas.drawRoundRect(overallRect, 5f, 5f, overallFill)
            canvas.drawRoundRect(overallRect, 5f, 5f, overallBorder)
            drawStaticLayout(overallLayout, marginX + 11f, y + 10f)
        }

        drawPageFooter(canvas, pageNumber, footerPaint)
        doc.finishPage(currentPage)

        FileOutputStream(outFile).use { fos ->
            doc.writeTo(fos)
        }
        doc.close()
        return outFile
    }

    private fun buildReportTypeface(bold: Boolean): Typeface {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val weight = if (bold) FontStyle.FONT_WEIGHT_BOLD else FontStyle.FONT_WEIGHT_NORMAL
                val style = FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT)
                val primaryFont = Font.Builder(context.resources, if (bold) R.font.plus_jakarta_sans else R.font.inter)
                    .setWeight(weight)
                    .setSlant(FontStyle.FONT_SLANT_UPRIGHT)
                    .build()
                val kannadaFont = Font.Builder(context.resources, R.font.noto_sans_kannada)
                    .setWeight(weight)
                    .setSlant(FontStyle.FONT_SLANT_UPRIGHT)
                    .build()
                val primaryFamily = FontFamily.Builder(primaryFont).build()
                val kannadaFamily = FontFamily.Builder(kannadaFont).build()
                return Typeface.CustomFallbackBuilder(primaryFamily)
                    .addCustomFallback(kannadaFamily)
                    .setStyle(style)
                    .build()
            } catch (_: Exception) {
                // Fall back below
            }
        }
        val base = ResourcesCompat.getFont(context, R.font.noto_sans_kannada) ?: Typeface.DEFAULT
        return if (bold) Typeface.create(base, Typeface.BOLD) else base
    }

    private fun buildReportGroups(
        receipts: List<ReceiptDoc>,
        entityGroups: List<EntityGroupDoc>,
        templeGroupedMode: Boolean
    ): List<ReportGroup> {
        val entityLookup = entityGroups.associateBy { it.id }

        val grouped = LinkedHashMap<String, MutableList<ReceiptDoc>>()
        for (r in receipts) {
            val categoryLabel = r.categoryName?.takeIf { it.isNotBlank() } ?: "Uncategorized"
            val entityObj = r.entityGroupId?.let { entityLookup[it] }
            val entityName = entityObj?.name?.takeIf { it.isNotBlank() }
                ?: r.entityName?.takeIf { it.isNotBlank() }
                ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME
            val key = "${categoryLabel.lowercase(Locale.ENGLISH)}::${r.entityGroupId ?: entityName.trim().lowercase(Locale.ENGLISH)}"
            grouped.getOrPut(key) { mutableListOf() }.add(r)
        }

        return grouped.values.map { list ->
            val first = list.first()
            val categoryLabel = first.categoryName?.takeIf { it.isNotBlank() } ?: "Uncategorized"
            val entityObj = list.firstNotNullOfOrNull { it.entityGroupId?.let { id -> entityLookup[id] } }
            val entityName = entityObj?.name?.takeIf { it.isNotBlank() }
                ?: list.firstNotNullOfOrNull { it.entityName?.takeIf { n -> n.isNotBlank() } }
                ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME
            val address = entityObj?.address?.takeIf { it.isNotBlank() }
                ?: list.firstNotNullOfOrNull { r ->
                    r.fields.firstOrNull {
                        it.key.contains("address", ignoreCase = true) &&
                            !it.key.contains("donor", ignoreCase = true) &&
                            it.value.isNotBlank()
                    }?.value
                }.orEmpty()

            val kind = detectKind(categoryLabel, list, templeGroupedMode)
            val sortedReceipts = list.sortedWith(
                compareBy<ReceiptDoc> { it.extractedAmount == null }
                    .thenByDescending { it.extractedAmount ?: 0.0 }
                    .thenByDescending { it.extractedDateMillis ?: Long.MIN_VALUE }
            )
            val validDates = list.mapNotNull { it.extractedDateMillis }
            val dateRange = formatDateRange(validDates)
            val total = list.sumOf { it.extractedAmount ?: 0.0 }

            ReportGroup(
                name = entityName,
                address = address,
                categoryLabel = categoryLabel,
                kind = kind,
                receipts = sortedReceipts,
                dateRangeText = dateRange,
                totalAmount = total
            )
        }
    }

    private fun detectKind(
        categoryLabel: String,
        receipts: List<ReceiptDoc>,
        templeGroupedMode: Boolean
    ): ReportKind {
        val cat = categoryLabel.lowercase(Locale.ENGLISH)
        if (templeGroupedMode ||
            cat.contains("temple") ||
            cat.contains("donation") ||
            cat.contains("seva") ||
            cat.contains("trust") ||
            cat.contains("devasthana")
        ) {
            return ReportKind.TEMPLE
        }
        if (cat.contains("vegetable") || cat.contains("grocery") || cat.contains("produce") || cat.contains("kirana")) {
            return ReportKind.VEGETABLE
        }
        val hasTempleField = receipts.any { r ->
            r.fields.any {
                it.key.equals("temple_name", ignoreCase = true) ||
                    it.key.equals("donor_name", ignoreCase = true)
            }
        }
        return if (hasTempleField) ReportKind.TEMPLE else ReportKind.GENERAL
    }

    private fun formatShortDate(millis: Long?): String {
        if (millis == null) return "—"
        return SimpleDateFormat("dd/MM/yy", Locale.ENGLISH).format(Date(millis))
    }

    private fun formatDateRange(dates: List<Long>): String {
        if (dates.isEmpty()) return "—"
        val fmt = SimpleDateFormat("dd/MM/yyyy", Locale.ENGLISH)
        val minStr = fmt.format(Date(dates.min()))
        val maxStr = fmt.format(Date(dates.max()))
        return if (minStr == maxStr) minStr else "$minStr – $maxStr"
    }

    private fun formatReportCurrency(amount: Double?): String {
        if (amount == null) return "—"
        val df = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
        return "₹${df.format(amount)}"
    }

    private fun formatQty(qty: Double): String {
        return if (qty == qty.toLong().toDouble()) qty.toLong().toString() else String.format(Locale.US, "%.2f", qty)
    }

    private fun drawPageFooter(canvas: Canvas, pageNumber: Int, paint: Paint) {
        val footerY = pageHeight - 18f
        canvas.drawText("Smart Receipt Analysis System", marginX, footerY, paint)
        val pageLabel = "Page $pageNumber"
        val labelWidth = paint.measureText(pageLabel)
        canvas.drawText(pageLabel, marginX + contentWidth - labelWidth, footerY, paint)
    }

    data class DownloadedFileResult(
        val fileName: String,
        val displayLocation: String,
        val contentUri: android.net.Uri
    )

    /**
     * Saves the generated PDF or Excel report directly to the device's Downloads/ReceiptIQ folder
     * without invoking the Android share sheet and without requiring broad storage permissions.
     */
    fun saveToDeviceDownloads(sourceFile: File, mimeType: String): DownloadedFileResult {
        val fileName = sourceFile.name
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(android.provider.MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    android.provider.MediaStore.Downloads.RELATIVE_PATH,
                    "${android.os.Environment.DIRECTORY_DOWNLOADS}/ReceiptIQ"
                )
                put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create file in Downloads folder.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Could not open Downloads output stream.")

                val publishValues = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, publishValues, null, null)
                return DownloadedFileResult(
                    fileName = fileName,
                    displayLocation = "Downloads/ReceiptIQ/$fileName",
                    contentUri = uri
                )
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val downloadsDir = File(
                context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                "ReceiptIQ"
            ).apply { mkdirs() }
            val dest = File(downloadsDir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            return DownloadedFileResult(
                fileName = fileName,
                displayLocation = "Downloads/ReceiptIQ/$fileName",
                contentUri = uri
            )
        }
    }

    fun openDownloadedFile(uri: android.net.Uri, mimeType: String): Boolean {
        return try {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(viewIntent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
