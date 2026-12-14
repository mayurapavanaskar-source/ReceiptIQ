package com.example.export

import android.content.Context
import com.example.data.model.EntityGroupDoc
import com.example.data.model.ReceiptDoc
import com.example.domain.ReceiptDomainLogic
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin valid OOXML (.xlsx) Consolidated Excel Report Generator.
 * Sheet 1 ("Consolidated Report") mirrors the exact blue-accented Consolidated Receipt Report layout
 * with Kannada & English UTF-8 Unicode preservation, INR currency formatting (₹#,##0.00),
 * merged headers & summary cards, plus 4 structured detail tabs:
 * 1. Consolidated Report
 * 2. Receipt Summary
 * 3. Category Summary
 * 4. Item Details
 * 5. Other Extracted Text
 */
class ConsolidatedExcelExporter(private val context: Context) {

    fun generateConsolidatedExcel(
        receipts: List<ReceiptDoc>,
        entityGroups: List<EntityGroupDoc>
    ): File {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(exportsDir, "ReceiptIQ_Consolidated_$stamp.xlsx")
        val bytes = buildWorkbookBytes(receipts, entityGroups)
        FileOutputStream(outFile).use { it.write(bytes) }
        return outFile
    }

    companion object {

        private enum class ReportKind { TEMPLE, VEGETABLE, GENERAL }

        private data class ExcelGroup(
            val name: String,
            val address: String,
            val categoryLabel: String,
            val kind: ReportKind,
            val receipts: List<ReceiptDoc>,
            val dateRangeText: String,
            val totalAmount: Double
        )

        sealed interface CellVal {
            data class Str(val value: String, val style: Int = 0) : CellVal
            data class Num(val value: Double, val style: Int = 2) : CellVal
        }

        private data class SheetRow(
            val cells: List<CellVal>,
            val heightPt: Double? = null
        )

        private data class SheetSpec(
            val rows: List<SheetRow>,
            val merges: List<String> = emptyList(),
            val fixedColWidths: Map<Int, Int> = emptyMap()
        )

        // Style IDs matching buildStylesXml()
        private const val STYLE_CELL_ODD = 0
        private const val STYLE_HDR_LEFT = 1
        private const val STYLE_AMT_ODD = 2
        private const val STYLE_REPORT_TITLE = 3
        private const val STYLE_REPORT_META = 4
        private const val STYLE_GROUP_TITLE = 5
        private const val STYLE_GROUP_META = 6
        private const val STYLE_GROUP_DIVIDER = 7
        private const val STYLE_HDR_RIGHT = 8
        private const val STYLE_CELL_EVEN = 9
        private const val STYLE_AMT_EVEN = 10
        private const val STYLE_GROUP_FOOTER = 11
        private const val STYLE_OVERALL_SUMMARY = 12
        private const val STYLE_BLANK = 13

        /**
         * Pure JVM-testable OOXML builder (no Android Context required).
         */
        fun buildWorkbookBytes(
            receipts: List<ReceiptDoc>,
            entityGroups: List<EntityGroupDoc>
        ): ByteArray {
            val entityLookup = entityGroups.associateBy { it.id }

            val sheet1 = buildConsolidatedSheet(receipts, entityLookup)
            val sheet2 = buildReceiptSummarySheet(receipts, entityLookup)
            val sheet3 = buildCategorySummarySheet(receipts)
            val sheet4 = buildItemDetailsSheet(receipts)
            val sheet5 = buildOtherTextSheet(receipts)

            val sheets = listOf(
                "Consolidated Report" to sheet1,
                "Receipt Summary" to sheet2,
                "Category Summary" to sheet3,
                "Item Details" to sheet4,
                "Other Extracted Text" to sheet5
            )

            val sharedStrings = LinkedHashMap<String, Int>()
            fun stringIndex(s: String): Int = sharedStrings.getOrPut(s) { sharedStrings.size }

            val sheetXmls = sheets.map { (_, spec) ->
                buildWorksheetXml(spec, ::stringIndex)
            }

            val baos = ByteArrayOutputStream()
            ZipOutputStream(baos).use { zip ->
                fun putEntry(path: String, content: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(content.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }

                putEntry("[Content_Types].xml", buildContentTypesXml(sheets.size))
                putEntry("_rels/.rels", buildRootRelsXml())
                putEntry("xl/workbook.xml", buildWorkbookXml(sheets.map { it.first }))
                putEntry("xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheets.size))
                putEntry("xl/styles.xml", buildStylesXml())
                putEntry("xl/sharedStrings.xml", buildSharedStringsXml(sharedStrings.keys.toList()))
                sheetXmls.forEachIndexed { idx, xml ->
                    putEntry("xl/worksheets/sheet${idx + 1}.xml", xml)
                }
            }
            return baos.toByteArray()
        }

        private fun headerRow(cols: List<String>, rightAlignedCols: Set<Int> = emptySet()): SheetRow =
            SheetRow(
                cells = cols.mapIndexed { idx, title ->
                    CellVal.Str(title, style = if (idx in rightAlignedCols) STYLE_HDR_RIGHT else STYLE_HDR_LEFT)
                },
                heightPt = 24.0
            )

        private fun buildConsolidatedSheet(
            receipts: List<ReceiptDoc>,
            entityLookup: Map<String, EntityGroupDoc>
        ): SheetSpec {
            val rows = mutableListOf<SheetRow>()
            val merges = mutableListOf<String>()

            val groups = buildExcelGroups(receipts, entityLookup)
            val maxCols = groups.maxOfOrNull {
                when (it.kind) {
                    ReportKind.TEMPLE -> 5
                    ReportKind.GENERAL -> 6
                    ReportKind.VEGETABLE -> 7
                }
            } ?: 5

            fun addMergedBannerRow(text: String, style: Int, spanCols: Int, heightPt: Double) {
                val rNum = rows.size + 1
                val cells = MutableList<CellVal>(spanCols) { idx ->
                    CellVal.Str(if (idx == 0) text else "", style = style)
                }
                rows.add(SheetRow(cells, heightPt = heightPt))
                if (spanCols > 1) {
                    merges.add("A$rNum:${colLetter(spanCols - 1)}$rNum")
                }
            }

            // Title & UTC Metadata
            val utcFmt = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            addMergedBannerRow("Consolidated Receipt Report", STYLE_REPORT_TITLE, maxCols, 28.0)
            addMergedBannerRow(
                "Generated: ${utcFmt.format(Date())} · Selected receipts: ${receipts.size}",
                STYLE_REPORT_META,
                maxCols,
                19.0
            )
            rows.add(SheetRow(listOf(CellVal.Str("", STYLE_BLANK)), heightPt = 10.0))

            if (groups.isEmpty()) {
                addMergedBannerRow("No receipts available for this report selection.", STYLE_GROUP_META, maxCols, 20.0)
            } else {
                val combinedTotal = groups.sumOf { it.totalAmount }

                for (group in groups) {
                    val colCount = when (group.kind) {
                        ReportKind.TEMPLE -> 5
                        ReportKind.GENERAL -> 6
                        ReportKind.VEGETABLE -> 7
                    }

                    // Group Header Block (Deep Navy Title + Address / Category / Date Range + Blue Bottom Divider)
                    addMergedBannerRow(group.name, STYLE_GROUP_TITLE, colCount, 24.0)
                    if (group.address.isNotBlank()) {
                        addMergedBannerRow("Address: ${group.address}", STYLE_GROUP_META, colCount, 19.0)
                    }
                    addMergedBannerRow("Category: ${group.categoryLabel}", STYLE_GROUP_META, colCount, 19.0)
                    addMergedBannerRow("Date Range: ${group.dateRangeText}", STYLE_GROUP_DIVIDER, colCount, 21.0)
                    rows.add(SheetRow(listOf(CellVal.Str("", STYLE_BLANK)), heightPt = 8.0))

                    // Table Header
                    when (group.kind) {
                        ReportKind.TEMPLE -> rows.add(
                            headerRow(
                                listOf("Sl. No.", "Receipt No.", "Date", "Donor Name", "Amount"),
                                rightAlignedCols = setOf(4)
                            )
                        )
                        ReportKind.VEGETABLE -> rows.add(
                            headerRow(
                                listOf("Sl. No.", "Receipt No.", "Date", "Item / Product", "Quantity", "Unit Price", "Amount"),
                                rightAlignedCols = setOf(5, 6)
                            )
                        )
                        ReportKind.GENERAL -> rows.add(
                            headerRow(
                                listOf("Sl. No.", "Receipt No.", "Date", "Details / Items", "Payment Method", "Amount"),
                                rightAlignedCols = setOf(5)
                            )
                        )
                    }

                    // Table Body Rows
                    group.receipts.forEachIndexed { idx, r ->
                        val isEven = idx % 2 == 1
                        val textStyle = if (isEven) STYLE_CELL_EVEN else STYLE_CELL_ODD
                        val amtStyle = if (isEven) STYLE_AMT_EVEN else STYLE_AMT_ODD
                        val slNo = (idx + 1).toString()
                        val recNo = r.extractedReceiptNumber?.takeIf { it.isNotBlank() } ?: "—"
                        val dateStr = formatShortDate(r.extractedDateMillis)
                        val amtCell: CellVal = if (r.extractedAmount != null) {
                            CellVal.Num(r.extractedAmount, style = amtStyle)
                        } else {
                            CellVal.Str("—", style = textStyle)
                        }

                        val rowCells = when (group.kind) {
                            ReportKind.TEMPLE -> {
                                val donor = r.extractedDonor?.takeIf { it.isNotBlank() }
                                    ?: r.fields.firstOrNull {
                                        it.key.equals("donor_name", ignoreCase = true) ||
                                            it.key.equals("payer_name", ignoreCase = true)
                                    }?.value?.takeIf { it.isNotBlank() }
                                    ?: r.originalFilename
                                listOf(
                                    CellVal.Str(slNo, textStyle),
                                    CellVal.Str(recNo, textStyle),
                                    CellVal.Str(dateStr, textStyle),
                                    CellVal.Str(donor, textStyle),
                                    amtCell
                                )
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
                                    val q = r.items.first().quantity
                                    if (q == q.toLong().toDouble()) q.toLong().toString() else String.format(Locale.US, "%.2f", q)
                                } else if (r.items.isNotEmpty()) {
                                    "${r.items.size} items"
                                } else "—"
                                val unitCell: CellVal = if (r.items.size == 1 && r.items.first().unitPrice != null) {
                                    CellVal.Num(r.items.first().unitPrice!!, amtStyle)
                                } else {
                                    CellVal.Str("—", textStyle)
                                }
                                listOf(
                                    CellVal.Str(slNo, textStyle),
                                    CellVal.Str(recNo, textStyle),
                                    CellVal.Str(dateStr, textStyle),
                                    CellVal.Str(itemDesc, textStyle),
                                    CellVal.Str(qtyStr, textStyle),
                                    unitCell,
                                    amtCell
                                )
                            }
                            ReportKind.GENERAL -> {
                                val details = when {
                                    r.items.isNotEmpty() -> r.items.joinToString(", ") { it.name }
                                    !r.extractedDonor.isNullOrBlank() -> r.extractedDonor
                                    else -> r.originalFilename
                                }
                                val method = r.extractedPaymentMethod?.takeIf { it.isNotBlank() } ?: "—"
                                listOf(
                                    CellVal.Str(slNo, textStyle),
                                    CellVal.Str(recNo, textStyle),
                                    CellVal.Str(dateStr, textStyle),
                                    CellVal.Str(details, textStyle),
                                    CellVal.Str(method, textStyle),
                                    amtCell
                                )
                            }
                        }
                        rows.add(SheetRow(rowCells, heightPt = 21.0))
                    }

                    // Group Summary Card (Ice Blue Fill + Soft Periwinkle Border)
                    rows.add(SheetRow(listOf(CellVal.Str("", STYLE_BLANK)), heightPt = 8.0))
                    addMergedBannerRow(
                        "Total number of receipts: ${group.receipts.size}",
                        STYLE_GROUP_FOOTER,
                        colCount,
                        22.0
                    )
                    val totalLabel = if (group.kind == ReportKind.TEMPLE) {
                        "Total donation amount: ${formatReportCurrency(group.totalAmount)}"
                    } else {
                        "Total amount: ${formatReportCurrency(group.totalAmount)}"
                    }
                    addMergedBannerRow(totalLabel, STYLE_GROUP_FOOTER, colCount, 22.0)
                    rows.add(SheetRow(listOf(CellVal.Str("", STYLE_BLANK)), heightPt = 12.0))
                }

                // Overall Summary Card (Indigo-Tinted Box)
                addMergedBannerRow(
                    "Overall Summary: ${receipts.size} receipt(s) across ${groups.size} group(s) · Combined Total: ${formatReportCurrency(combinedTotal)}",
                    STYLE_OVERALL_SUMMARY,
                    maxCols,
                    26.0
                )
            }

            val widths = when (maxCols) {
                5 -> mapOf(0 to 10, 1 to 16, 2 to 14, 3 to 44, 4 to 18)
                6 -> mapOf(0 to 10, 1 to 15, 2 to 14, 3 to 38, 4 to 18, 5 to 18)
                else -> mapOf(0 to 10, 1 to 14, 2 to 13, 3 to 34, 4 to 13, 5 to 15, 6 to 17)
            }

            return SheetSpec(rows = rows, merges = merges, fixedColWidths = widths)
        }

        private fun buildExcelGroups(
            receipts: List<ReceiptDoc>,
            entityLookup: Map<String, EntityGroupDoc>
        ): List<ExcelGroup> {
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
                val kind = detectKind(categoryLabel, list)
                val sortedReceipts = list.sortedWith(
                    compareBy<ReceiptDoc> { it.extractedAmount == null }
                        .thenByDescending { it.extractedAmount ?: 0.0 }
                        .thenByDescending { it.extractedDateMillis ?: Long.MIN_VALUE }
                )
                val validDates = list.mapNotNull { it.extractedDateMillis }
                ExcelGroup(
                    name = entityName,
                    address = address,
                    categoryLabel = categoryLabel,
                    kind = kind,
                    receipts = sortedReceipts,
                    dateRangeText = formatDateRange(validDates),
                    totalAmount = list.sumOf { it.extractedAmount ?: 0.0 }
                )
            }
        }

        private fun detectKind(categoryLabel: String, receipts: List<ReceiptDoc>): ReportKind {
            val cat = categoryLabel.lowercase(Locale.ENGLISH)
            if (cat.contains("temple") || cat.contains("donation") || cat.contains("seva") ||
                cat.contains("trust") || cat.contains("devasthana")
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

        private fun formatReportCurrency(amount: Double): String {
            val df = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
            return "₹${df.format(amount)}"
        }

        private fun buildReceiptSummarySheet(
            receipts: List<ReceiptDoc>,
            entityLookup: Map<String, EntityGroupDoc>
        ): SheetSpec {
            val rows = mutableListOf<SheetRow>()
            rows.add(
                headerRow(
                    listOf(
                        "File Name", "Financial Year", "Category", "Entity",
                        "Entity Address", "OCR Engine", "Extraction Status", "Amount (INR)", "Warnings"
                    ),
                    rightAlignedCols = setOf(7)
                )
            )
            receipts.forEachIndexed { idx, r ->
                val isEven = idx % 2 == 1
                val s = if (isEven) STYLE_CELL_EVEN else STYLE_CELL_ODD
                val a = if (isEven) STYLE_AMT_EVEN else STYLE_AMT_ODD
                val addr = r.entityGroupId?.let { entityLookup[it]?.address } ?: ""
                rows.add(
                    SheetRow(
                        listOf(
                            CellVal.Str(r.originalFilename, s),
                            CellVal.Str(r.financialYear, s),
                            CellVal.Str(r.categoryName ?: "Uncategorized", s),
                            CellVal.Str(r.entityName ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME, s),
                            CellVal.Str(addr, s),
                            CellVal.Str(r.ocrEngine ?: "firebase-ai", s),
                            CellVal.Str(r.extractionStatus, s),
                            CellVal.Num(r.extractedAmount ?: 0.0, a),
                            CellVal.Str(r.warnings.joinToString("; "), s)
                        ),
                        heightPt = 20.0
                    )
                )
            }
            return SheetSpec(rows)
        }

        private fun buildCategorySummarySheet(receipts: List<ReceiptDoc>): SheetSpec {
            val rows = mutableListOf<SheetRow>()
            rows.add(headerRow(listOf("Financial Year", "Category", "Receipt Count", "Total Amount (INR)"), rightAlignedCols = setOf(3)))
            val grouped = receipts.groupBy { (it.financialYear) to (it.categoryName ?: "Uncategorized") }
            grouped.entries
                .sortedWith(compareByDescending<Map.Entry<Pair<String, String>, List<ReceiptDoc>>> { it.key.first }.thenBy { it.key.second })
                .forEachIndexed { idx, (key, list) ->
                    val isEven = idx % 2 == 1
                    val s = if (isEven) STYLE_CELL_EVEN else STYLE_CELL_ODD
                    val a = if (isEven) STYLE_AMT_EVEN else STYLE_AMT_ODD
                    rows.add(
                        SheetRow(
                            listOf(
                                CellVal.Str(key.first, s),
                                CellVal.Str(key.second, s),
                                CellVal.Num(list.size.toDouble(), s),
                                CellVal.Num(list.sumOf { it.extractedAmount ?: 0.0 }, a)
                            ),
                            heightPt = 20.0
                        )
                    )
                }
            return SheetSpec(rows)
        }

        private fun buildItemDetailsSheet(receipts: List<ReceiptDoc>): SheetSpec {
            val rows = mutableListOf<SheetRow>()
            rows.add(
                headerRow(
                    listOf("Financial Year", "Entity", "Receipt No.", "Item / Seva Name", "Quantity", "Unit Price (INR)", "Total Price (INR)"),
                    rightAlignedCols = setOf(5, 6)
                )
            )
            var idx = 0
            for (r in receipts) {
                for (item in r.items) {
                    val isEven = idx % 2 == 1
                    val s = if (isEven) STYLE_CELL_EVEN else STYLE_CELL_ODD
                    val a = if (isEven) STYLE_AMT_EVEN else STYLE_AMT_ODD
                    rows.add(
                        SheetRow(
                            listOf(
                                CellVal.Str(r.financialYear, s),
                                CellVal.Str(r.entityName ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME, s),
                                CellVal.Str(r.extractedReceiptNumber ?: r.originalFilename, s),
                                CellVal.Str(item.name, s),
                                CellVal.Num(item.quantity, s),
                                CellVal.Num(item.unitPrice ?: 0.0, a),
                                CellVal.Num(item.totalPrice ?: ((item.unitPrice ?: 0.0) * item.quantity), a)
                            ),
                            heightPt = 20.0
                        )
                    )
                    idx++
                }
            }
            return SheetSpec(rows)
        }

        private fun buildOtherTextSheet(receipts: List<ReceiptDoc>): SheetSpec {
            val rows = mutableListOf<SheetRow>()
            rows.add(headerRow(listOf("File Name", "Entity", "Extra Fields", "Raw OCR Text (Kannada / English)")))
            receipts.forEachIndexed { idx, r ->
                val s = if (idx % 2 == 1) STYLE_CELL_EVEN else STYLE_CELL_ODD
                val otherFields = r.fields
                    .filter { it.section == "additional_information" || it.section == "other_extracted_information" }
                    .joinToString(" | ") { "${it.label}: ${it.value}" }
                rows.add(
                    SheetRow(
                        listOf(
                            CellVal.Str(r.originalFilename, s),
                            CellVal.Str(r.entityName ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME, s),
                            CellVal.Str(otherFields, s),
                            CellVal.Str(r.rawText.orEmpty().take(12000), s)
                        ),
                        heightPt = 20.0
                    )
                )
            }
            return SheetSpec(rows)
        }

        private fun buildWorksheetXml(
            spec: SheetSpec,
            stringIndex: (String) -> Int
        ): String {
            val colWidths = mutableMapOf<Int, Int>()
            if (spec.fixedColWidths.isNotEmpty()) {
                colWidths.putAll(spec.fixedColWidths)
            } else {
                spec.rows.forEach { row ->
                    row.cells.forEachIndexed { colIdx, cell ->
                        val len = when (cell) {
                            is CellVal.Str -> cell.value.length.coerceIn(10, 48)
                            is CellVal.Num -> 16
                        }
                        colWidths[colIdx] = maxOf(colWidths[colIdx] ?: 12, len + 3)
                    }
                }
            }

            val sb = StringBuilder()
            sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            if (colWidths.isNotEmpty()) {
                sb.append("<cols>")
                colWidths.toSortedMap().forEach { (idx, w) ->
                    val colNum = idx + 1
                    sb.append("""<col min="$colNum" max="$colNum" width="$w" customWidth="1"/>""")
                }
                sb.append("</cols>")
            }
            sb.append("<sheetData>")
            spec.rows.forEachIndexed { rowIdx, row ->
                val rNum = rowIdx + 1
                val htAttr = if (row.heightPt != null) """ ht="${row.heightPt}" customHeight="1"""" else ""
                sb.append("""<row r="$rNum"$htAttr>""")
                row.cells.forEachIndexed { colIdx, cell ->
                    val ref = "${colLetter(colIdx)}$rNum"
                    when (cell) {
                        is CellVal.Str -> {
                            val idx = stringIndex(cell.value)
                            sb.append("""<c r="$ref" t="s" s="${cell.style}"><v>$idx</v></c>""")
                        }
                        is CellVal.Num -> {
                            sb.append("""<c r="$ref" s="${cell.style}"><v>${cell.value}</v></c>""")
                        }
                    }
                }
                sb.append("</row>")
            }
            sb.append("</sheetData>")
            if (spec.merges.isNotEmpty()) {
                sb.append("""<mergeCells count="${spec.merges.size}">""")
                spec.merges.forEach { range ->
                    sb.append("""<mergeCell ref="$range"/>""")
                }
                sb.append("</mergeCells>")
            }
            sb.append("</worksheet>")
            return sb.toString()
        }

        private fun colLetter(index: Int): String {
            var n = index
            val sb = StringBuilder()
            while (n >= 0) {
                sb.insert(0, ('A'.code + (n % 26)).toChar())
                n = (n / 26) - 1
            }
            return sb.toString()
        }

        private fun xmlEscape(s: String): String = buildString(s.length) {
            for (ch in s) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> {
                        if (ch.code >= 0x20 || ch == '\t' || ch == '\n' || ch == '\r') append(ch)
                    }
                }
            }
        }

        private fun buildSharedStringsXml(strings: List<String>): String {
            val sb = StringBuilder()
            sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            sb.append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${strings.size}" uniqueCount="${strings.size}">""")
            for (s in strings) {
                sb.append("<si><t xml:space=\"preserve\">${xmlEscape(s)}</t></si>")
            }
            sb.append("</sst>")
            return sb.toString()
        }

        private fun buildStylesXml(): String = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <numFmts count="1">
                <numFmt numFmtId="164" formatCode="&quot;₹&quot;#,##0.00"/>
              </numFmts>
              <fonts count="7">
                <font><sz val="10.5"/><color rgb="FF1F2937"/><name val="Calibri"/></font>
                <font><b/><sz val="10.5"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
                <font><b/><sz val="16"/><color rgb="FF111827"/><name val="Calibri"/></font>
                <font><sz val="9.5"/><color rgb="FF4B5563"/><name val="Calibri"/></font>
                <font><b/><sz val="13"/><color rgb="FF1E3A8A"/><name val="Calibri"/></font>
                <font><sz val="10"/><color rgb="FF374151"/><name val="Calibri"/></font>
                <font><b/><sz val="10.5"/><color rgb="FF1F2937"/><name val="Calibri"/></font>
              </fonts>
              <fills count="6">
                <fill><patternFill patternType="none"/></fill>
                <fill><patternFill patternType="gray125"/></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FF2859E8"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FFF9FAFB"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FFF3F6FF"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FFEEF2FF"/></patternFill></fill>
              </fills>
              <borders count="5">
                <border><left/><right/><top/><bottom/><diagonal/></border>
                <border>
                  <left style="thin"><color rgb="FFD8DEEA"/></left>
                  <right style="thin"><color rgb="FFD8DEEA"/></right>
                  <top style="thin"><color rgb="FFD8DEEA"/></top>
                  <bottom style="thin"><color rgb="FFD8DEEA"/></bottom>
                </border>
                <border>
                  <left/><right/><top/>
                  <bottom style="medium"><color rgb="FF2859E8"/></bottom>
                </border>
                <border>
                  <left style="thin"><color rgb="FFC7D2FE"/></left>
                  <right style="thin"><color rgb="FFC7D2FE"/></right>
                  <top style="thin"><color rgb="FFC7D2FE"/></top>
                  <bottom style="thin"><color rgb="FFC7D2FE"/></bottom>
                </border>
                <border>
                  <left style="medium"><color rgb="FF6366F1"/></left>
                  <right style="medium"><color rgb="FF6366F1"/></right>
                  <top style="medium"><color rgb="FF6366F1"/></top>
                  <bottom style="medium"><color rgb="FF6366F1"/></bottom>
                </border>
              </borders>
              <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
              <cellXfs count="14">
                <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
                <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
                <xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
                <xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
                <xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
                <xf numFmtId="0" fontId="4" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
                <xf numFmtId="0" fontId="5" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
                <xf numFmtId="0" fontId="5" fillId="0" borderId="2" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
                <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
                <xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
                <xf numFmtId="164" fontId="0" fillId="3" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
                <xf numFmtId="0" fontId="6" fillId="4" borderId="3" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
                <xf numFmtId="0" fontId="6" fillId="5" borderId="4" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
                <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
              </cellXfs>
            </styleSheet>
        """.trimIndent()

        private fun buildWorkbookXml(sheetNames: List<String>): String {
            val sheetsTag = sheetNames.mapIndexed { idx, name ->
                """<sheet name="${xmlEscape(name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("")
            return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets>$sheetsTag</sheets>
                </workbook>
            """.trimIndent()
        }

        private fun buildWorkbookRelsXml(sheetCount: Int): String {
            val rels = buildString {
                for (i in 1..sheetCount) {
                    append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
                }
                append("""<Relationship Id="rId${sheetCount + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
                append("""<Relationship Id="rId${sheetCount + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>""")
            }
            return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  $rels
                </Relationships>
            """.trimIndent()
        }

        private fun buildRootRelsXml(): String = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
            </Relationships>
        """.trimIndent()

        private fun buildContentTypesXml(sheetCount: Int): String {
            val overrides = (1..sheetCount).joinToString("") { i ->
                """<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
                  <Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>
                  $overrides
                </Types>
            """.trimIndent()
        }
    }
}
