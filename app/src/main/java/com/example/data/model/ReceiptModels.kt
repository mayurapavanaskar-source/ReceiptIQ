package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String, val cause: Throwable? = null) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val displayName: String = "",
    val email: String = "",
    val geminiOcrEnabled: Boolean = true,
    val preferredLanguage: String = "eng+kan",
    val ocrConcurrency: Int = 3,
    val backendBaseUrl: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> = buildMap {
        put("displayName", displayName.take(120))
        put("email", email.take(200))
        put("geminiOcrEnabled", geminiOcrEnabled)
        put("preferredLanguage", preferredLanguage.takeIf { it in listOf("eng+kan", "eng", "kan") } ?: "eng+kan")
        put("ocrConcurrency", ocrConcurrency.coerceIn(1, 6))
        backendBaseUrl?.takeIf { it.isNotBlank() }?.let { put("backendBaseUrl", it.take(300)) }
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }
}

@Keep
@IgnoreExtraProperties
data class CategoryFieldDef(
    val fieldKey: String = "",
    val fieldLabel: String = "",
    val fieldType: String = "text",
    val requiredFlag: Boolean = false,
    val ocrEnabled: Boolean = true,
    val editableFlag: Boolean = true,
    val displayOrder: Int = 0
) {
    fun toMap(): Map<String, Any> = mapOf(
        "fieldKey" to fieldKey.take(80),
        "fieldLabel" to fieldLabel.take(120),
        "fieldType" to fieldType.take(40),
        "requiredFlag" to requiredFlag,
        "ocrEnabled" to ocrEnabled,
        "editableFlag" to editableFlag,
        "displayOrder" to displayOrder
    )
}

@Keep
@IgnoreExtraProperties
data class CategoryDoc(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String? = null,
    val color: String = "#C0A24A",
    val fields: List<CategoryFieldDef> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> = buildMap {
        put("name", name.trim().ifBlank { "General" }.take(100))
        description?.takeIf { it.isNotBlank() }?.let { put("description", it.take(300)) }
        put("color", color.take(20).ifBlank { "#C0A24A" })
        put("fields", fields.take(60).map { it.toMap() })
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun toUpdateMap(): Map<String, Any> = buildMap {
        put("name", name.trim().ifBlank { "General" }.take(100))
        description?.takeIf { it.isNotBlank() }?.let { put("description", it.take(300)) }
        put("color", color.take(20).ifBlank { "#C0A24A" })
        put("fields", fields.take(60).map { it.toMap() })
        put("updatedAt", FieldValue.serverTimestamp())
    }
}

@Keep
@IgnoreExtraProperties
data class EntityGroupDoc(
    @DocumentId val id: String = "",
    val categoryId: String = "",
    val name: String = "",
    val normalizedName: String = "",
    val address: String? = null,
    val missingFlag: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> = buildMap {
        put("categoryId", categoryId.take(128))
        put("name", name.trim().ifBlank { "Unknown Entity" }.take(200))
        put("normalizedName", normalizedName.trim().ifBlank { "unknown entity" }.take(200))
        address?.takeIf { it.isNotBlank() }?.let { put("address", it.take(500)) }
        put("missingFlag", missingFlag)
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun toUpdateMap(): Map<String, Any> = buildMap {
        put("categoryId", categoryId.take(128))
        put("name", name.trim().ifBlank { "Unknown Entity" }.take(200))
        put("normalizedName", normalizedName.trim().ifBlank { "unknown entity" }.take(200))
        address?.takeIf { it.isNotBlank() }?.let { put("address", it.take(500)) }
        put("missingFlag", missingFlag)
        put("updatedAt", FieldValue.serverTimestamp())
    }
}

@Keep
@IgnoreExtraProperties
data class ExtractedFieldDoc(
    val section: String = "other_extracted_information",
    val key: String = "",
    val label: String = "",
    val value: String = "",
    val confidence: Double = 0.9
) {
    fun toMap(): Map<String, Any> = mapOf(
        "section" to section.take(60),
        "key" to key.take(80),
        "label" to label.take(120),
        "value" to value.take(1000),
        "confidence" to confidence.coerceIn(0.0, 1.0)
    )
}

@Keep
@IgnoreExtraProperties
data class ExtractedItemDoc(
    val name: String = "",
    val quantity: Double = 1.0,
    val unitPrice: Double? = null,
    val totalPrice: Double? = null
) {
    fun toMap(): Map<String, Any> = buildMap {
        put("name", name.take(200))
        put("quantity", quantity.coerceAtLeast(0.0))
        unitPrice?.let { put("unitPrice", it.coerceAtLeast(0.0)) }
        totalPrice?.let { put("totalPrice", it.coerceAtLeast(0.0)) }
    }
}

@Keep
@IgnoreExtraProperties
data class ReceiptDoc(
    @DocumentId val id: String = "",
    val originalFilename: String = "",
    val localFilePath: String? = null,
    val fileHash: String? = null,
    val mimeType: String = "image/jpeg",
    val uploadDateMillis: Long = 0L,
    val processingStatus: String = "processed",
    val batchId: String? = null,
    val batchOrder: Int = 0,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val entityGroupId: String? = null,
    val entityName: String? = null,
    val entityMissing: Boolean = false,
    val financialYear: String = "FY 2026/27",
    val extractedAmount: Double? = null,
    val extractedDateMillis: Long? = null,
    val extractedMerchant: String? = null,
    val extractedDonor: String? = null,
    val extractedReceiptNumber: String? = null,
    val extractedPaymentMethod: String? = null,
    val ocrEngine: String? = null,
    val extractionStatus: String = "success",
    val rawText: String? = null,
    val fields: List<ExtractedFieldDoc> = emptyList(),
    val items: List<ExtractedItemDoc> = emptyList(),
    val warnings: List<String> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> = buildMap {
        put("originalFilename", originalFilename.ifBlank { "receipt.jpg" }.take(260))
        localFilePath?.takeIf { it.isNotBlank() }?.let { put("localFilePath", it.take(500)) }
        fileHash?.takeIf { it.isNotBlank() }?.let { put("fileHash", it.take(128)) }
        put("mimeType", mimeType.ifBlank { "image/jpeg" }.take(100))
        put("uploadDateMillis", uploadDateMillis.coerceAtLeast(0L))
        put("processingStatus", sanitizeProcessingStatus(processingStatus))
        batchId?.takeIf { it.isNotBlank() }?.let { put("batchId", it.take(128)) }
        put("batchOrder", batchOrder.coerceIn(0, 10000))
        categoryId?.takeIf { it.isNotBlank() }?.let { put("categoryId", it.take(128)) }
        categoryName?.takeIf { it.isNotBlank() }?.let { put("categoryName", it.take(100)) }
        entityGroupId?.takeIf { it.isNotBlank() }?.let { put("entityGroupId", it.take(128)) }
        entityName?.takeIf { it.isNotBlank() }?.let { put("entityName", it.take(200)) }
        put("entityMissing", entityMissing)
        put("financialYear", financialYear.ifBlank { "FY 2026/27" }.take(24))
        extractedAmount?.let { put("extractedAmount", it.coerceIn(0.0, 1_000_000_000.0)) }
        extractedDateMillis?.let { put("extractedDateMillis", it.coerceAtLeast(0L)) }
        extractedMerchant?.takeIf { it.isNotBlank() }?.let { put("extractedMerchant", it.take(200)) }
        extractedDonor?.takeIf { it.isNotBlank() }?.let { put("extractedDonor", it.take(200)) }
        extractedReceiptNumber?.takeIf { it.isNotBlank() }?.let { put("extractedReceiptNumber", it.take(120)) }
        extractedPaymentMethod?.takeIf { it.isNotBlank() }?.let { put("extractedPaymentMethod", it.take(80)) }
        ocrEngine?.takeIf { it.isNotBlank() }?.let { put("ocrEngine", it.take(80)) }
        put("extractionStatus", sanitizeExtractionStatus(extractionStatus))
        rawText?.takeIf { it.isNotBlank() }?.let { put("rawText", it.take(30000)) }
        put("fields", fields.take(80).map { it.toMap() })
        put("items", items.take(200).map { it.toMap() })
        put("warnings", warnings.take(30).map { it.take(300) })
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun toUpdateMap(): Map<String, Any> = toCreateMap()
        .filterKeys { it != "createdAt" }

    companion object {
        private val VALID_PROCESSING = setOf(
            "uploaded", "queued", "preprocessing", "ocr_recognition",
            "ai_extraction", "validation", "saving", "processed", "failed"
        )
        private val VALID_EXTRACTION = setOf("success", "partial", "failed", "pending")

        fun sanitizeProcessingStatus(status: String): String =
            status.lowercase().takeIf { it in VALID_PROCESSING } ?: "processed"

        fun sanitizeExtractionStatus(status: String): String =
            status.lowercase().takeIf { it in VALID_EXTRACTION } ?: "pending"
    }
}

@Keep
@IgnoreExtraProperties
data class TransactionDoc(
    @DocumentId val id: String = "",
    val receiptId: String? = null,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val payerName: String? = null,
    val transactionIdRef: String? = null,
    val amount: Double = 0.0,
    val transactionDateMillis: Long = 0L,
    val financialYear: String = "FY 2026/27",
    val paymentMethod: String = "Cash",
    val referenceNumber: String? = null,
    val duplicateFlag: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> = buildMap {
        receiptId?.takeIf { it.isNotBlank() }?.let { put("receiptId", it.take(128)) }
        categoryId?.takeIf { it.isNotBlank() }?.let { put("categoryId", it.take(128)) }
        categoryName?.takeIf { it.isNotBlank() }?.let { put("categoryName", it.take(100)) }
        payerName?.takeIf { it.isNotBlank() }?.let { put("payerName", it.take(200)) }
        transactionIdRef?.takeIf { it.isNotBlank() }?.let { put("transactionIdRef", it.take(128)) }
        put("amount", amount.coerceIn(0.0, 1_000_000_000.0))
        put("transactionDateMillis", transactionDateMillis.coerceAtLeast(0L))
        put("financialYear", financialYear.ifBlank { "FY 2026/27" }.take(24))
        put("paymentMethod", paymentMethod.ifBlank { "Cash" }.take(80))
        referenceNumber?.takeIf { it.isNotBlank() }?.let { put("referenceNumber", it.take(160)) }
        put("duplicateFlag", duplicateFlag)
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun toUpdateMap(): Map<String, Any> = toCreateMap()
        .filterKeys { it != "createdAt" }
}

enum class BatchStage(val label: String, val stepIndex: Int, val totalSteps: Int = 7) {
    UPLOADED("Uploaded", 1),
    QUEUED("Queued", 2),
    PREPROCESSING("Image Preprocessing", 3),
    OCR_RECOGNITION("OCR Recognition", 4),
    AI_EXTRACTION("AI Extraction", 5),
    VALIDATION("Validation", 6),
    SAVING("Database Saving", 7),
    COMPLETED("Completed", 7),
    FAILED("Failed", 7);

    val progressFraction: Float
        get() = when (this) {
            UPLOADED -> 0.12f
            QUEUED -> 0.22f
            PREPROCESSING -> 0.36f
            OCR_RECOGNITION -> 0.56f
            AI_EXTRACTION -> 0.74f
            VALIDATION -> 0.86f
            SAVING -> 0.94f
            COMPLETED -> 1.0f
            FAILED -> 1.0f
        }
}

data class BatchReceiptItemState(
    val localId: String,
    val fileName: String,
    val mimeType: String,
    val sourceUriString: String,
    val savedLocalPath: String? = null,
    val stage: BatchStage = BatchStage.UPLOADED,
    val receiptId: String? = null,
    val receipt: ReceiptDoc? = null,
    val errorMessage: String? = null,
    val cachedHit: Boolean = false,
    val elapsedMs: Long = 0L,
    val qualityNote: String? = null
)

data class BatchProcessingState(
    val batchId: String = "",
    val running: Boolean = false,
    val cancelled: Boolean = false,
    val totalCount: Int = 0,
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val activeWorkers: Int = 0,
    val startedAtMillis: Long = 0L,
    val finishedAtMillis: Long? = null,
    val items: List<BatchReceiptItemState> = emptyList()
) {
    val pendingCount: Int
        get() = (totalCount - completedCount - failedCount).coerceAtLeast(0)

    val overallProgress: Float
        get() = if (items.isEmpty()) 0f
        else items.map { it.stage.progressFraction }.average().toFloat().coerceIn(0f, 1f)
}
