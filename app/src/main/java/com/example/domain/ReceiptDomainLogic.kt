package com.example.domain

import com.example.data.model.CategoryDoc
import com.example.data.model.CategoryFieldDef
import com.example.data.model.EntityGroupDoc
import com.example.data.model.ExtractedFieldDoc
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object ReceiptDomainLogic {

    const val UNKNOWN_ENTITY_NAME = "Unknown Entity"
    const val ADDED_TRANSACTIONS_CATEGORY = "Added Transactions"

    val EXTRACTION_SECTIONS = listOf(
        "merchant_information" to "Merchant / Entity Information",
        "transaction_information" to "Transaction Details",
        "financial_summary" to "Financial Summary",
        "additional_information" to "Additional Information",
        "other_extracted_information" to "Other Extracted Information"
    )

    fun indianFinancialYearLabel(epochMillis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1 // 1..12
        val startYear = if (month >= 4) year else year - 1
        val endTwoDigit = (startYear + 1) % 100
        return String.format(Locale.US, "FY %d/%02d", startYear, endTwoDigit)
    }

    fun currentFinancialYear(): String = indianFinancialYearLabel(System.currentTimeMillis())

    fun formatDateDisplay(epochMillis: Long?): String {
        if (epochMillis == null || epochMillis <= 0L) return "—"
        return SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(Date(epochMillis))
    }

    fun formatIsoDate(epochMillis: Long?): String {
        if (epochMillis == null || epochMillis <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMillis))
    }

    fun formatMonthKey(epochMillis: Long): String {
        return SimpleDateFormat("MMM yy", Locale.ENGLISH).format(Date(epochMillis))
    }

    fun formatCurrencyInr(amount: Double?): String {
        if (amount == null) return "₹0.00"
        val formatter = DecimalFormat("#,##,##0.00")
        return "₹${formatter.format(amount)}"
    }

    fun normalizeKannadaDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '\u0CE6'..'\u0CEF') {
                sb.append(('0'.code + (ch.code - '\u0CE6'.code)).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun parseDateToMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val cleaned = normalizeKannadaDigits(raw.trim())
            .replace(".", "/")
            .replace("-", "/")
            .replace(Regex("\\s+"), " ")
        val patterns = listOf(
            "yyyy/MM/dd",
            "dd/MM/yyyy",
            "dd/MM/yy",
            "d/M/yyyy",
            "d/M/yy",
            "dd MMM yyyy",
            "d MMM yyyy",
            "MMM dd, yyyy",
            "dd MMMM yyyy"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ENGLISH).apply { isLenient = false }
                val parsed = sdf.parse(cleaned)
                if (parsed != null) {
                    val cal = Calendar.getInstance().apply { time = parsed }
                    val year = cal.get(Calendar.YEAR)
                    if (year in 1995..2100) return parsed.time
                }
            } catch (_: Exception) {
                // try next pattern
            }
        }
        // Fallback regex dd/MM/yyyy anywhere in text
        val match = Regex("(\\d{1,2})/(\\d{1,2})/(\\d{2,4})").find(cleaned)
        if (match != null) {
            val d = match.groupValues[1].toIntOrNull() ?: return null
            val m = match.groupValues[2].toIntOrNull() ?: return null
            var y = match.groupValues[3].toIntOrNull() ?: return null
            if (y < 100) y += 2000
            if (m in 1..12 && d in 1..31 && y in 1995..2100) {
                return Calendar.getInstance().apply {
                    set(y, m - 1, d, 12, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }
        }
        return null
    }

    fun parseNumericAmount(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val normalized = normalizeKannadaDigits(raw)
            .replace("₹", "")
            .replace("Rs.", "", ignoreCase = true)
            .replace("Rs", "", ignoreCase = true)
            .replace("INR", "", ignoreCase = true)
            .replace("ರೂ.", "")
            .replace("ರೂ", "")
            .replace("/-", "")
            .replace(",", "")
            .trim()
        val match = Regex("(\\d+(?:\\.\\d{1,2})?)").find(normalized)
        return match?.groupValues?.get(1)?.toDoubleOrNull()
    }

    /**
     * Parses both Kannada and English amount-in-words (including Indian Lakh/Crore and
     * common Kannada temple donation phrases like "ಐನೂರು ಒಂದು ರೂಪಾಯಿ ಮಾತ್ರ" or "ಒಂದು ಸಾವಿರ ರೂಪಾಯಿ").
     */
    fun parseAmountInWords(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        val cleaned = normalizeKannadaDigits(text)
            .replace(Regex("[₹,./\\-():]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isBlank()) return null

        // Check if text contains Kannada script
        val hasKannada = cleaned.any { it in '\u0C80'..'\u0CFF' }
        val result = if (hasKannada) {
            parseKannadaAmountWords(cleaned) ?: parseEnglishAmountWords(cleaned)
        } else {
            parseEnglishAmountWords(cleaned)
        }
        return result?.takeIf { it > 0.0 }
    }

    private val englishUnits = mapOf(
        "zero" to 0L, "one" to 1L, "two" to 2L, "three" to 3L, "four" to 4L,
        "five" to 5L, "six" to 6L, "seven" to 7L, "eight" to 8L, "nine" to 9L,
        "ten" to 10L, "eleven" to 11L, "twelve" to 12L, "thirteen" to 13L,
        "fourteen" to 14L, "fifteen" to 15L, "sixteen" to 16L, "seventeen" to 17L,
        "eighteen" to 18L, "nineteen" to 19L,
        "twenty" to 20L, "thirty" to 30L, "forty" to 40L, "fourty" to 40L,
        "fifty" to 50L, "sixty" to 60L, "seventy" to 70L, "eighty" to 80L, "ninety" to 90L
    )

    private val englishScales = mapOf(
        "hundred" to 100L,
        "thousand" to 1_000L,
        "lakh" to 100_000L,
        "lakhs" to 100_000L,
        "lac" to 100_000L,
        "lacs" to 100_000L,
        "crore" to 10_000_000L,
        "crores" to 10_000_000L
    )

    private fun parseEnglishAmountWords(input: String): Double? {
        val tokens = input.lowercase(Locale.ENGLISH)
            .split(Regex("\\s+"))
            .filter { it !in setOf("rupees", "rupee", "rs", "inr", "only", "and", "paise") }
        var total = 0L
        var current = 0L
        var matchedAny = false
        for (tok in tokens) {
            val unit = englishUnits[tok]
            val scale = englishScales[tok]
            when {
                unit != null -> {
                    current += unit
                    matchedAny = true
                }
                scale != null -> {
                    matchedAny = true
                    if (scale == 100L) {
                        current = (if (current == 0L) 1L else current) * 100L
                    } else {
                        total += (if (current == 0L) 1L else current) * scale
                        current = 0L
                    }
                }
            }
        }
        return if (matchedAny) (total + current).toDouble() else null
    }

    private val kannadaCompoundHundreds = mapOf(
        "ನೂರು" to 100L, "ನೂರ" to 100L,
        "ಇನ್ನೂರು" to 200L, "ಇನ್ನೂರ" to 200L,
        "ಮುನ್ನೂರು" to 300L, "ಮುನ್ನೂರ" to 300L,
        "ನಾನೂರು" to 400L, "ನಾನೂರ" to 400L, "ನಾಲ್ಕುನೂರು" to 400L,
        "ಐನೂರು" to 500L, "ಐನೂರ" to 500L, "ಐದುನೂರು" to 500L,
        "ಆರುನೂರು" to 600L, "ಆರುನೂರ" to 600L, "ಆರ್ನೂರು" to 600L,
        "ಏಳುನೂರು" to 700L, "ಏಳುನೂರ" to 700L,
        "ಎಂಟುನೂರು" to 800L, "ಎಂಟುನೂರ" to 800L,
        "ಒಂಬೈನೂರು" to 900L, "ಒಂಬೈನೂರ" to 900L, "ಒಂಬತ್ತುನೂರು" to 900L
    )

    private val kannadaUnits = mapOf(
        "ಒಂದು" to 1L, "ಒಂದ" to 1L,
        "ಎರಡು" to 2L, "ಎರಡ" to 2L,
        "ಮೂರು" to 3L, "ಮೂರ" to 3L,
        "ನಾಲ್ಕು" to 4L, "ನಾಲ್ಕ" to 4L,
        "ಐದು" to 5L, "ಐದ" to 5L,
        "ಆರು" to 6L, "ಆರ" to 6L,
        "ಏಳು" to 7L, "ಏಳ" to 7L,
        "ಎಂಟು" to 8L, "ಎಂಟ" to 8L,
        "ಒಂಬತ್ತು" to 9L, "ಒಂಬತ್ತ" to 9L,
        "ಹತ್ತು" to 10L, "ಹನ್ನೊಂದು" to 11L, "ಹನ್ನೆರಡು" to 12L,
        "ಹದಿಮೂರು" to 13L, "ಹದಿನಾಲ್ಕು" to 14L, "ಹದಿನೈದು" to 15L,
        "ಹದಿನಾರು" to 16L, "ಹದಿನೇಳು" to 17L, "ಹದಿನೆಂಟು" to 18L, "ಹತ್ತೊಂಬತ್ತು" to 19L,
        "ಇಪ್ಪತ್ತು" to 20L, "ಇಪ್ಪತ್ತ" to 20L, "ಇಪ್ಪತ್ತೈದು" to 25L,
        "ಮೂವತ್ತು" to 30L, "ಮೂವತ್ತ" to 30L,
        "ನಲವತ್ತು" to 40L, "ನಲವತ್ತ" to 40L,
        "ಐವತ್ತು" to 50L, "ಐವತ್ತ" to 50L, "ಐವತ್ತೊಂದು" to 51L,
        "ಅರವತ್ತು" to 60L, "ಅರವತ್ತ" to 60L,
        "ಎಪ್ಪತ್ತು" to 70L, "ಎಪ್ಪತ್ತ" to 70L,
        "ಎಂಬತ್ತು" to 80L, "ಎಂಬತ್ತ" to 80L,
        "ತೊಂಬತ್ತು" to 90L, "ತೊಂಬತ್ತ" to 90L
    )

    private val kannadaScales = mapOf(
        "ಸಾವಿರ" to 1_000L, "ಸಾವಿರದ" to 1_000L, "ಸಾವಿರಾರು" to 1_000L,
        "ಲಕ್ಷ" to 100_000L, "ಲಕ್ಷದ" to 100_000L,
        "ಕೋಟಿ" to 10_000_000L, "ಕೋಟಿಯ" to 10_000_000L
    )

    private fun parseKannadaAmountWords(input: String): Double? {
        val stopWords = setOf("ರೂಪಾಯಿ", "ರೂಪಾಯಿಗಳು", "ರೂಪಾಯಿಗಳ", "ರೂ", "ಮಾತ್ರ", "ಅಕ್ಷರಗಳಲ್ಲಿ", "ಮೊತ್ತ")
        val tokens = input.split(Regex("\\s+")).filter { it.isNotBlank() && it !in stopWords }
        var total = 0L
        var current = 0L
        var matchedAny = false

        for (rawTok in tokens) {
            val tok = rawTok.trim()
            val hundredVal = kannadaCompoundHundreds[tok]
            val unitVal = kannadaUnits[tok]
            val scaleVal = kannadaScales[tok]
            when {
                hundredVal != null -> {
                    current += hundredVal
                    matchedAny = true
                }
                unitVal != null -> {
                    current += unitVal
                    matchedAny = true
                }
                scaleVal != null -> {
                    matchedAny = true
                    total += (if (current == 0L) 1L else current) * scaleVal
                    current = 0L
                }
                // Handle suffix-attached forms like "ಇನ್ನೂರೈವತ್ತು" or "ಸಾವಿರದೈನೂರು"
                else -> {
                    val splitHit = matchKannadaPrefixSum(tok)
                    if (splitHit != null) {
                        current += splitHit
                        matchedAny = true
                    }
                }
            }
        }
        return if (matchedAny) (total + current).toDouble() else null
    }

    private fun matchKannadaPrefixSum(token: String): Long? {
        for ((hKey, hVal) in kannadaCompoundHundreds) {
            if (token.startsWith(hKey) && token.length > hKey.length) {
                val rem = token.removePrefix(hKey)
                val u = kannadaUnits[rem]
                if (u != null) return hVal + u
            }
        }
        for ((uKey, uVal) in kannadaUnits) {
            if (uVal >= 20L && token.startsWith(uKey) && token.length > uKey.length) {
                val rem = token.removePrefix(uKey)
                val tail = kannadaUnits[rem]
                if (tail != null && tail < 10L) return uVal + tail
            }
        }
        return null
    }

    data class ReconciliationResult(
        val finalAmount: Double?,
        val warnings: List<String>
    )

    /**
     * Reconciles numeric amount against Kannada/English amount-in-words and flags mismatches
     * cleanly (preserving ReceiptIQ's temple/donation handwritten-box validation logic).
     */
    fun reconcileAmountFields(
        extractedAmount: Double?,
        fields: List<ExtractedFieldDoc>,
        existingWarnings: List<String> = emptyList()
    ): ReconciliationResult {
        val warnings = existingWarnings.toMutableList()
        val amountInWordsField = fields.firstOrNull {
            it.key.equals("amount_in_words", ignoreCase = true) ||
                it.label.contains("words", ignoreCase = true)
        }?.value
        val wordsAmount = parseAmountInWords(amountInWordsField)

        val digitFieldAmount = fields.firstOrNull {
            it.key in setOf("total_amount", "amount_in_digits", "amount")
        }?.value?.let { parseNumericAmount(it) }

        val numericAmount = extractedAmount ?: digitFieldAmount

        val resolved = when {
            numericAmount != null && wordsAmount != null -> {
                if (abs(numericAmount - wordsAmount) > 0.5) {
                    warnings.add(
                        "Amount mismatch: digits show ${formatCurrencyInr(numericAmount)} while words read ${formatCurrencyInr(wordsAmount)}. Please verify during review."
                    )
                }
                numericAmount
            }
            numericAmount != null -> numericAmount
            wordsAmount != null -> {
                warnings.add("Amount recovered from amount-in-words (${formatCurrencyInr(wordsAmount)}).")
                wordsAmount
            }
            else -> {
                warnings.add("Could not confidently detect receipt total amount. Please review and enter manually.")
                null
            }
        }
        return ReconciliationResult(resolved, warnings.distinct())
    }

    fun normalizeEntityName(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .lowercase(Locale.ENGLISH)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun extractPinCode(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return Regex("\\b([1-9]\\d{5})\\b").find(normalizeKannadaDigits(text))?.groupValues?.get(1)
    }

    /**
     * Fuzzy matches an entity name + optional address against existing EntityGroups in the same category.
     */
    fun findMatchingEntityGroup(
        candidateName: String?,
        candidateAddress: String?,
        categoryId: String,
        existingGroups: List<EntityGroupDoc>
    ): EntityGroupDoc? {
        val normCandidate = normalizeEntityName(candidateName)
        if (normCandidate.isBlank() || normCandidate == normalizeEntityName(UNKNOWN_ENTITY_NAME)) {
            return existingGroups.firstOrNull { it.categoryId == categoryId && it.missingFlag }
        }
        val candidatePin = extractPinCode(candidateAddress)
        val candidateTokens = normCandidate.split(" ").filter { it.length > 1 }.toSet()

        val sameCategory = existingGroups.filter { it.categoryId == categoryId && !it.missingFlag }
        // 1. Exact normalized match
        sameCategory.firstOrNull { it.normalizedName == normCandidate }?.let { return it }

        // 2. High token similarity or PIN + partial token overlap
        var bestMatch: EntityGroupDoc? = null
        var bestScore = 0.0
        for (group in sameCategory) {
            val groupTokens = group.normalizedName.split(" ").filter { it.length > 1 }.toSet()
            if (groupTokens.isEmpty() || candidateTokens.isEmpty()) continue
            val intersection = candidateTokens.intersect(groupTokens).size.toDouble()
            val union = candidateTokens.union(groupTokens).size.toDouble()
            var score = intersection / union
            val groupPin = extractPinCode(group.address)
            if (candidatePin != null && groupPin != null && candidatePin == groupPin) {
                score += 0.20
            }
            if (score > bestScore && score >= 0.72) {
                bestScore = score
                bestMatch = group
            }
        }
        return bestMatch
    }

    fun templeFieldPreset(): List<CategoryFieldDef> = listOf(
        CategoryFieldDef("temple_name", "Temple Name", "text", true, true, true, 1),
        CategoryFieldDef("temple_address", "Temple Address", "text", false, true, true, 2),
        CategoryFieldDef("receipt_number", "Receipt Number", "text", true, true, true, 3),
        CategoryFieldDef("receipt_date", "Receipt Date", "date", true, true, true, 4),
        CategoryFieldDef("donor_name", "Donor Name", "text", true, true, true, 5),
        CategoryFieldDef("donor_address", "Donor Address", "text", false, true, true, 6),
        CategoryFieldDef("seva_or_purpose", "Seva / Purpose", "text", false, true, true, 7),
        CategoryFieldDef("amount_in_words", "Amount in Words", "text", false, true, true, 8),
        CategoryFieldDef("amount_in_digits", "Amount in Digits", "currency", true, true, true, 9),
        CategoryFieldDef("secretary_name", "Secretary / Signatory", "text", false, true, true, 10)
    )

    fun donationFieldPreset(): List<CategoryFieldDef> = listOf(
        CategoryFieldDef("organization_name", "Organization Name", "text", true, true, true, 1),
        CategoryFieldDef("organization_address", "Organization Address", "text", false, true, true, 2),
        CategoryFieldDef("receipt_number", "Receipt Number", "text", true, true, true, 3),
        CategoryFieldDef("receipt_date", "Receipt Date", "date", true, true, true, 4),
        CategoryFieldDef("donor_name", "Donor Name", "text", true, true, true, 5),
        CategoryFieldDef("purpose", "Donation Purpose", "text", false, true, true, 6),
        CategoryFieldDef("amount_in_words", "Amount in Words", "text", false, true, true, 7),
        CategoryFieldDef("total_amount", "Total Amount", "currency", true, true, true, 8)
    )

    fun generalFieldPreset(): List<CategoryFieldDef> = listOf(
        CategoryFieldDef("merchant_name", "Merchant Name", "text", true, true, true, 1),
        CategoryFieldDef("merchant_address", "Merchant Address", "text", false, true, true, 2),
        CategoryFieldDef("receipt_number", "Invoice / Receipt No.", "text", false, true, true, 3),
        CategoryFieldDef("receipt_date", "Date", "date", true, true, true, 4),
        CategoryFieldDef("customer_name", "Customer / Payer", "text", false, true, true, 5),
        CategoryFieldDef("subtotal", "Subtotal", "currency", false, true, true, 6),
        CategoryFieldDef("tax_amount", "Tax / GST", "currency", false, true, true, 7),
        CategoryFieldDef("total_amount", "Total Amount", "currency", true, true, true, 8),
        CategoryFieldDef("payment_method", "Payment Method", "text", false, true, true, 9),
        CategoryFieldDef("transaction_reference", "UPI / Reference No.", "text", false, true, true, 10)
    )

    fun presetForCategoryName(name: String): List<CategoryFieldDef> {
        val lower = name.lowercase(Locale.ENGLISH)
        return when {
            lower.contains("temple") || lower.contains("ದೇವಸ್ಥಾನ") -> templeFieldPreset()
            lower.contains("donation") || lower.contains("trust") || lower.contains("charity") -> donationFieldPreset()
            else -> generalFieldPreset()
        }
    }

    fun defaultCategories(): List<CategoryDoc> = listOf(
        CategoryDoc(
            id = "cat_temple",
            name = "Temple",
            description = "Temple seva, archana, and donation receipts (Kannada & English)",
            color = "#C0A24A",
            fields = templeFieldPreset()
        ),
        CategoryDoc(
            id = "cat_donation",
            name = "Donation",
            description = "Charitable trusts, 80G receipts, and community donations",
            color = "#8C7350",
            fields = donationFieldPreset()
        ),
        CategoryDoc(
            id = "cat_shopping",
            name = "Shopping",
            description = "Retail stores, groceries, and household purchases",
            color = "#B07D4F",
            fields = generalFieldPreset()
        ),
        CategoryDoc(
            id = "cat_restaurant",
            name = "Restaurant",
            description = "Dining, cafes, catering, and food bills",
            color = "#A36243",
            fields = generalFieldPreset()
        ),
        CategoryDoc(
            id = "cat_medical",
            name = "Medical",
            description = "Pharmacy, clinic, hospital, and diagnostic receipts",
            color = "#5E7C6B",
            fields = generalFieldPreset()
        ),
        CategoryDoc(
            id = "cat_travel",
            name = "Travel",
            description = "Fuel, transit tickets, hotel stays, and tolls",
            color = "#5A6E82",
            fields = generalFieldPreset()
        ),
        CategoryDoc(
            id = "cat_added_transactions",
            name = ADDED_TRANSACTIONS_CATEGORY,
            description = "Manually recorded payments and standalone financial entries",
            color = "#6E5A3E",
            fields = generalFieldPreset()
        )
    )
}
