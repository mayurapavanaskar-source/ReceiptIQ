package com.example.ocr

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.CategoryDoc
import com.example.data.model.ExtractedFieldDoc
import com.example.data.model.ExtractedItemDoc
import com.example.domain.ReceiptDomainLogic
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class OcrExtractionResult(
    val ocrEngine: String,
    val extractionStatus: String,
    val rawText: String,
    val entityName: String?,
    val entityAddress: String?,
    val donorOrPayerName: String?,
    val receiptNumber: String?,
    val receiptDateMillis: Long?,
    val paymentMethod: String?,
    val totalAmount: Double?,
    val fields: List<ExtractedFieldDoc>,
    val items: List<ExtractedItemDoc>,
    val warnings: List<String>
)

/**
 * Bilingual Kannada + English Multimodal Receipt OCR & Structured Extraction Service
 * powered by Firebase AI Logic (`Firebase.ai`) with automatic failover:
 * - Primary: `gemini-4-hydrogen` (`ThinkingLevel.LOW`, 25s timeout)
 * - Fallback: `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`, 35s timeout)
 * - Streams structured JSON output (`responseSchema`, `maxOutputTokens = 8192`)
 * - Preserves exact Kannada Unicode characters, matras, ottaksharas, and handwritten amount boxes
 */
class GeminiReceiptOcrService {

    companion object {
        private const val TAG = "GeminiReceiptOcr"
        private const val PRIMARY_MODEL = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
    }

    private val receiptResponseSchema: Schema = Schema.obj(
        properties = mapOf(
            "raw_text" to Schema.string("Complete verbatim OCR transcription preserving Kannada Unicode and English text."),
            "entity_name" to Schema.string("Merchant, temple, trust, or organization name.", nullable = true),
            "entity_address" to Schema.string("Full merchant/temple address including village, taluk, district, and PIN code.", nullable = true),
            "donor_or_payer_name" to Schema.string("Donor, customer, or payer name.", nullable = true),
            "receipt_number" to Schema.string("Receipt, bill, or invoice number.", nullable = true),
            "receipt_date" to Schema.string("Receipt date in YYYY-MM-DD format if detectable.", nullable = true),
            "payment_method" to Schema.string("Cash, UPI, Card, Cheque, Bank Transfer, or Unknown.", nullable = true),
            "total_amount" to Schema.double("Final total amount as a positive number (INR).", nullable = true),
            "amount_in_words" to Schema.string("Exact amount in words in Kannada or English if printed/handwritten.", nullable = true),
            "fields" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "section" to Schema.string("One of: merchant_information, transaction_information, financial_summary, additional_information, other_extracted_information"),
                        "key" to Schema.string("snake_case field key"),
                        "label" to Schema.string("Human readable label"),
                        "value" to Schema.string("Extracted value preserving original Kannada/English script"),
                        "confidence" to Schema.double("Confidence between 0.0 and 1.0")
                    )
                )
            ),
            "items" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string("Item, seva, or donation line item name"),
                        "quantity" to Schema.double("Quantity, default 1.0"),
                        "unit_price" to Schema.double("Unit price", nullable = true),
                        "total_price" to Schema.double("Line total price", nullable = true)
                    )
                )
            ),
            "warnings" to Schema.array(Schema.string("Any legibility issues, missing fields, or handwritten ambiguities."))
        )
    )

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                temperature = 0.1f
                maxOutputTokens = 8192
                responseMimeType = "application/json"
                responseSchema = receiptResponseSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                temperature = 0.1f
                maxOutputTokens = 8192
                responseMimeType = "application/json"
                responseSchema = receiptResponseSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    suspend fun extractReceipt(
        pages: List<Bitmap>,
        category: CategoryDoc?,
        languageMode: String = "eng+kan",
        onOcrStageDone: suspend () -> Unit = {}
    ): OcrExtractionResult {
        val prompt = buildExtractionPrompt(category, languageMode)
        val inputContent = content {
            pages.forEach { bmp -> image(bmp) }
            text(prompt)
        }

        val (rawJson, usedEngine) = executeWithFailover(inputContent, onOcrStageDone)
        return parseAndValidate(rawJson, usedEngine, category)
    }

    private suspend fun executeWithFailover(
        inputContent: com.google.firebase.ai.type.Content,
        onFirstChunk: suspend () -> Unit
    ): Pair<String, String> {
        return try {
            val text = withTimeout(PRIMARY_TIMEOUT_MS) {
                streamModelResponse(primaryModel, inputContent, onFirstChunk)
            }
            text to "firebase-ai:$PRIMARY_MODEL"
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to $FALLBACK_MODEL", e)
            val text = withTimeout(FALLBACK_TIMEOUT_MS) {
                streamModelResponse(fallbackModel, inputContent, onFirstChunk)
            }
            text to "firebase-ai:$FALLBACK_MODEL"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isTransientAvailabilityError(e)) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary model transient failure (${e.message}); failing over to $FALLBACK_MODEL")
                val text = withTimeout(FALLBACK_TIMEOUT_MS) {
                    streamModelResponse(fallbackModel, inputContent, onFirstChunk)
                }
                text to "firebase-ai:$FALLBACK_MODEL"
            } else {
                Log.e(TAG, "Non-transient Firebase AI OCR error", e)
                throw e
            }
        }
    }

    private suspend fun streamModelResponse(
        model: GenerativeModel,
        inputContent: com.google.firebase.ai.type.Content,
        onFirstChunk: suspend () -> Unit
    ): String {
        val sb = StringBuilder()
        var notified = false
        model.generateContentStream(inputContent).collect { chunk ->
            val piece = chunk.text
            if (!piece.isNullOrEmpty()) {
                if (!notified) {
                    notified = true
                    onFirstChunk()
                }
                sb.append(piece)
            }
        }
        val finalJson = sb.toString().trim()
        if (finalJson.isEmpty()) {
            throw IllegalStateException("OCR model returned an empty response.")
        }
        return finalJson
    }

    private fun isTransientAvailabilityError(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty()
            return msg.contains("429") || msg.contains("503") || msg.contains("504") ||
                msg.contains("overloaded", ignoreCase = true) ||
                msg.contains("quota", ignoreCase = true) ||
                msg.contains("unavailable", ignoreCase = true)
        }
        return false
    }

    private fun buildExtractionPrompt(category: CategoryDoc?, languageMode: String): String {
        val langHint = when (languageMode) {
            "kan" -> "Primary script is KANNADA (ಕನ್ನಡ). Preserve every Kannada Unicode vowel sign (matra) and conjunct (ottakshara) accurately."
            "eng" -> "Primary script is ENGLISH. Transcribe all printed and handwritten English text verbatim."
            else -> "Mixed KANNADA (ಕನ್ನಡ) and ENGLISH receipt. Preserve both Kannada Unicode script and English text exactly without transliterating Kannada into English."
        }
        val categoryName = category?.name ?: "General"
        val schemaFields = (category?.fields ?: ReceiptDomainLogic.presetForCategoryName(categoryName))
            .filter { it.ocrEnabled }
            .sortedBy { it.displayOrder }
            .joinToString("\n") { f ->
                "- key='${f.fieldKey}' (label='${f.fieldLabel}', type=${f.fieldType}, required=${f.requiredFlag})"
            }

        return """
You are ReceiptIQ's high-precision Indian multilingual receipt OCR and structured extraction engine.

LANGUAGE MODE:
$langHint

TARGET CATEGORY: $categoryName
EXPECTED CATEGORY FIELDS TO EXTRACT (include these keys in `fields` whenever visible):
$schemaFields

CRITICAL ACCURACY RULES:
1. Read BOTH printed text AND handwritten entries carefully (including Kannada handwriting, receipt numbers, dates, donor names, village/taluk/PIN addresses, and handwritten total amounts inside rectangular boxes like "₹ ____" or "ರೂ. ____").
2. Preserve Kannada script natively in UTF-8 Unicode (e.g., "ಶ್ರೀ ಸುಬ್ರಹ್ಮಣ್ಯ ಸ್ವಾಮಿ ದೇವಸ್ಥಾನ", "ಐನೂರು ಒಂದು ರೂಪಾಯಿ ಮಾತ್ರ"). Do NOT drop Kannada diacritics or replace Kannada with broken ASCII.
3. Extract `amount_in_words` verbatim if present in Kannada or English, and cross-check it with `total_amount` digits. If digits and words disagree, report the discrepancy in `warnings`.
4. Normalize `receipt_date` to `YYYY-MM-DD` (convert Kannada digits ೦-೯ and DD/MM/YYYY Indian date order properly).
5. Place every extracted field into one of the 5 exact sections:
   - `merchant_information` (temple/merchant/organization name, address, phone, GSTIN, registration)
   - `transaction_information` (receipt number, receipt date, donor/customer name, donor address, payment method, UPI/transaction reference)
   - `financial_summary` (subtotal, tax, discount, amount_in_words, amount_in_digits, total_amount)
   - `additional_information` (seva/purpose, secretary/signatory, notes, gotra/nakshatra if temple receipt)
   - `other_extracted_information` (any other meaningful printed/handwritten key-value details)
6. Extract every itemized purchase or seva row into `items`.
7. Never fabricate values that are not present on the receipt; leave missing fields null or omit them and note critical gaps in `warnings`.
        """.trimIndent()
    }

    private fun parseAndValidate(
        rawJson: String,
        ocrEngine: String,
        category: CategoryDoc?
    ): OcrExtractionResult {
        val root = JSONObject(rawJson)

        val rawText = root.optString("raw_text", "").trim()
        val entityName = root.optString("entity_name", "").trim().ifBlank { null }
        val entityAddress = root.optString("entity_address", "").trim().ifBlank { null }
        val donorName = root.optString("donor_or_payer_name", "").trim().ifBlank { null }
        val receiptNumber = root.optString("receipt_number", "").trim().ifBlank { null }
        val receiptDateStr = root.optString("receipt_date", "").trim().ifBlank { null }
        val paymentMethod = root.optString("payment_method", "").trim().ifBlank { null }
        val amountInWords = root.optString("amount_in_words", "").trim().ifBlank { null }
        val rawTotal = if (root.has("total_amount") && !root.isNull("total_amount")) {
            root.optDouble("total_amount", Double.NaN).takeIf { !it.isNaN() && it >= 0.0 }
        } else null

        val fieldsList = mutableListOf<ExtractedFieldDoc>()
        val fieldsArray = root.optJSONArray("fields")
        val validSections = ReceiptDomainLogic.EXTRACTION_SECTIONS.map { it.first }.toSet()
        if (fieldsArray != null) {
            for (i in 0 until fieldsArray.length()) {
                val obj = fieldsArray.optJSONObject(i) ?: continue
                val key = obj.optString("key", "").trim()
                val value = obj.optString("value", "").trim()
                if (key.isBlank() || value.isBlank()) continue
                val sec = obj.optString("section", "other_extracted_information").trim()
                    .takeIf { it in validSections } ?: "other_extracted_information"
                val label = obj.optString("label", key.replace('_', ' ')).trim()
                val conf = obj.optDouble("confidence", 0.88).coerceIn(0.0, 1.0)
                fieldsList.add(
                    ExtractedFieldDoc(
                        section = sec,
                        key = key,
                        label = label,
                        value = value,
                        confidence = conf
                    )
                )
            }
        }

        // Ensure core top-level values are reflected in structured fields if missing
        fun ensureField(section: String, key: String, label: String, value: String?) {
            if (value.isNullOrBlank()) return
            if (fieldsList.none { it.key.equals(key, ignoreCase = true) }) {
                fieldsList.add(ExtractedFieldDoc(section, key, label, value, 0.90))
            }
        }

        val isTemple = category?.name?.contains("temple", ignoreCase = true) == true
        ensureField("merchant_information", if (isTemple) "temple_name" else "merchant_name", if (isTemple) "Temple Name" else "Merchant Name", entityName)
        ensureField("merchant_information", if (isTemple) "temple_address" else "merchant_address", if (isTemple) "Temple Address" else "Address", entityAddress)
        ensureField("transaction_information", "receipt_number", "Receipt Number", receiptNumber)
        ensureField("transaction_information", "receipt_date", "Receipt Date", receiptDateStr)
        ensureField("transaction_information", if (isTemple) "donor_name" else "customer_name", if (isTemple) "Donor Name" else "Payer / Customer", donorName)
        ensureField("transaction_information", "payment_method", "Payment Method", paymentMethod)
        ensureField("financial_summary", "amount_in_words", "Amount in Words", amountInWords)
        rawTotal?.let {
            ensureField("financial_summary", if (isTemple) "amount_in_digits" else "total_amount", "Total Amount", "%.2f".format(it))
        }

        val itemsList = mutableListOf<ExtractedItemDoc>()
        val itemsArray = root.optJSONArray("items")
        if (itemsArray != null) {
            for (i in 0 until itemsArray.length()) {
                val obj = itemsArray.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                if (name.isBlank()) continue
                val qty = obj.optDouble("quantity", 1.0).takeIf { !it.isNaN() && it > 0.0 } ?: 1.0
                val unit = if (obj.has("unit_price") && !obj.isNull("unit_price")) {
                    obj.optDouble("unit_price", Double.NaN).takeIf { !it.isNaN() && it >= 0.0 }
                } else null
                val total = if (obj.has("total_price") && !obj.isNull("total_price")) {
                    obj.optDouble("total_price", Double.NaN).takeIf { !it.isNaN() && it >= 0.0 }
                } else unit?.let { it * qty }
                itemsList.add(ExtractedItemDoc(name, qty, unit, total))
            }
        }

        val modelWarnings = mutableListOf<String>()
        val warnArray = root.optJSONArray("warnings")
        if (warnArray != null) {
            for (i in 0 until warnArray.length()) {
                val w = warnArray.optString(i, "").trim()
                if (w.isNotBlank()) modelWarnings.add(w)
            }
        }

        // Cross-check amount digits vs Kannada/English amount-in-words
        val reconciled = ReceiptDomainLogic.reconcileAmountFields(
            extractedAmount = rawTotal,
            fields = fieldsList,
            existingWarnings = modelWarnings
        )

        val resolvedDateMillis = ReceiptDomainLogic.parseDateToMillis(receiptDateStr)
            ?: fieldsList.firstOrNull { it.key.contains("date", ignoreCase = true) }
                ?.value?.let { ReceiptDomainLogic.parseDateToMillis(it) }

        val resolvedEntity = entityName
            ?: fieldsList.firstOrNull {
                it.key in setOf("temple_name", "merchant_name", "organization_name")
            }?.value

        val extractionStatus = when {
            rawText.isBlank() && fieldsList.isEmpty() && reconciled.finalAmount == null -> "failed"
            reconciled.finalAmount == null || resolvedEntity.isNullOrBlank() || reconciled.warnings.isNotEmpty() -> "partial"
            else -> "success"
        }

        return OcrExtractionResult(
            ocrEngine = ocrEngine,
            extractionStatus = extractionStatus,
            rawText = rawText,
            entityName = resolvedEntity,
            entityAddress = entityAddress,
            donorOrPayerName = donorName,
            receiptNumber = receiptNumber,
            receiptDateMillis = resolvedDateMillis,
            paymentMethod = paymentMethod ?: "Cash",
            totalAmount = reconciled.finalAmount,
            fields = fieldsList,
            items = itemsList,
            warnings = reconciled.warnings
        )
    }
}
