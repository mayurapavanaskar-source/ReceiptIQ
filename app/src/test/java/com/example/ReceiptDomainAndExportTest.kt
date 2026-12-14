package com.example

import com.example.data.model.EntityGroupDoc
import com.example.data.model.ExtractedFieldDoc
import com.example.data.model.ExtractedItemDoc
import com.example.data.model.ReceiptDoc
import com.example.domain.ReceiptDomainLogic
import com.example.export.ConsolidatedExcelExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Calendar
import java.util.zip.ZipInputStream

class ReceiptDomainAndExportTest {

    @Test
    fun indianFinancialYear_followsAprilToMarchBoundary() {
        val march31 = Calendar.getInstance().apply { set(2026, Calendar.MARCH, 31, 12, 0, 0) }.timeInMillis
        val april1 = Calendar.getInstance().apply { set(2026, Calendar.APRIL, 1, 12, 0, 0) }.timeInMillis
        assertEquals("FY 2025/26", ReceiptDomainLogic.indianFinancialYearLabel(march31))
        assertEquals("FY 2026/27", ReceiptDomainLogic.indianFinancialYearLabel(april1))
    }

    @Test
    fun parseAmountInWords_handlesKannadaAndEnglish() {
        assertEquals(501.0, ReceiptDomainLogic.parseAmountInWords("ಐನೂರು ಒಂದು ರೂಪಾಯಿ ಮಾತ್ರ"))
        assertEquals(1500.0, ReceiptDomainLogic.parseAmountInWords("ಒಂದು ಸಾವಿರದ ಐನೂರು ರೂಪಾಯಿ"))
        assertEquals(2501.0, ReceiptDomainLogic.parseAmountInWords("Two Thousand Five Hundred One Rupees Only"))
        assertEquals(100000.0, ReceiptDomainLogic.parseAmountInWords("One Lakh Rupees Only"))
    }

    @Test
    fun reconcileAmountFields_flagsMismatchAndRecoversMissingDigits() {
        val mismatchFields = listOf(
            ExtractedFieldDoc("financial_summary", "amount_in_words", "Amount in Words", "ಐನೂರು ಒಂದು ರೂಪಾಯಿ ಮಾತ್ರ", 0.95)
        )
        val mismatch = ReceiptDomainLogic.reconcileAmountFields(5000.0, mismatchFields)
        assertTrue(mismatch.warnings.any { it.contains("Amount mismatch") })

        val recovery = ReceiptDomainLogic.reconcileAmountFields(null, mismatchFields)
        assertEquals(501.0, recovery.finalAmount)
    }

    @Test
    fun entityMatcher_matchesFuzzyNamesAndPinCodes() {
        val groups = listOf(
            EntityGroupDoc(
                id = "ent_1",
                categoryId = "cat_temple",
                name = "Sri Kukke Subrahmanya Swamy Temple",
                normalizedName = "sri kukke subrahmanya swamy temple",
                address = "Subrahmanya, Dakshina Kannada 574238",
                missingFlag = false
            )
        )
        val matched = ReceiptDomainLogic.findMatchingEntityGroup(
            candidateName = "Kukke Subrahmanya Swamy Temple",
            candidateAddress = "Kukke 574238",
            categoryId = "cat_temple",
            existingGroups = groups
        )
        assertNotNull(matched)
        assertEquals("ent_1", matched?.id)
    }

    @Test
    fun consolidatedExcelExporter_producesValidOoxmlPreservingKannadaUnicode() {
        val kannadaName = "ಶ್ರೀ ಸುಬ್ರಹ್ಮಣ್ಯ ಸ್ವಾಮಿ ದೇವಸ್ಥಾನ"
        val receipt = ReceiptDoc(
            id = "rcpt_1",
            originalFilename = "temple_01.jpg",
            financialYear = "FY 2026/27",
            categoryId = "cat_temple",
            categoryName = "Temple",
            entityGroupId = "ent_1",
            entityName = kannadaName,
            extractedAmount = 501.0,
            extractedDateMillis = System.currentTimeMillis(),
            extractedDonor = "ರಮೇಶ್ ರಾವ್",
            extractedReceiptNumber = "R-108",
            extractedPaymentMethod = "Cash",
            extractionStatus = "success",
            rawText = "$kannadaName ₹501 ಐನೂರು ಒಂದು ರೂಪಾಯಿ",
            fields = listOf(
                ExtractedFieldDoc("financial_summary", "amount_in_words", "Amount in Words", "ಐನೂರು ಒಂದು ರೂಪಾಯಿ", 0.94)
            ),
            items = listOf(
                ExtractedItemDoc("ಅರ್ಚನೆ ಸೇವೆ", 1.0, 501.0, 501.0)
            )
        )
        val bytes = ConsolidatedExcelExporter.buildWorkbookBytes(listOf(receipt), emptyList())
        assertTrue(bytes.isNotEmpty())

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
            }
        }
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet5.xml"))
        val sharedStrings = entries["xl/sharedStrings.xml"].orEmpty()
        assertTrue("Kannada temple name must be preserved in UTF-8", sharedStrings.contains(kannadaName))
        assertTrue("Kannada donor name must be preserved in UTF-8", sharedStrings.contains("ರಮೇಶ್ ರಾವ್"))
    }
}
