package com.example.ocr

import android.net.Uri
import android.util.Log
import com.example.data.model.BatchProcessingState
import com.example.data.model.BatchReceiptItemState
import com.example.data.model.BatchStage
import com.example.data.model.CategoryDoc
import com.example.data.model.ReceiptDoc
import com.example.data.repository.ReceiptIqRepository
import com.example.domain.ReceiptDomainLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.UUID

data class QueuedReceiptInput(
    val uri: Uri,
    val displayName: String,
    val mimeType: String
)

/**
 * Controlled parallel multi-receipt OCR batch processor:
 * - Processes independent receipts concurrently with configurable worker limit (Semaphore 1..4)
 * - Tracks 8 explicit stages per receipt without premature 100% completion
 * - Deduplicates identical receipt files via SHA-256 hash cache
 * - Isolates single-receipt failures so the rest of the batch completes reliably
 * - Supports safe cancellation and one-tap retry of failed items
 */
class BatchOcrProcessor(
    private val preprocessor: ImagePreprocessor,
    private val ocrService: GeminiReceiptOcrService,
    private val repository: ReceiptIqRepository
) {
    companion object {
        private const val TAG = "BatchOcrProcessor"
    }

    private val _state = MutableStateFlow(BatchProcessingState())
    val state: StateFlow<BatchProcessingState> = _state.asStateFlow()

    private var activeBatchJob: Job? = null

    fun startBatch(
        scope: CoroutineScope,
        inputs: List<QueuedReceiptInput>,
        category: CategoryDoc?,
        languageMode: String,
        maxConcurrency: Int,
        existingReceipts: List<ReceiptDoc>,
        forceFreshOcr: Boolean = false
    ) {
        if (inputs.isEmpty()) return
        activeBatchJob?.cancel()

        val batchId = "batch_${UUID.randomUUID().toString().take(8)}"
        val now = System.currentTimeMillis()
        val initialItems = inputs.mapIndexed { idx, input ->
            BatchReceiptItemState(
                localId = "${batchId}_$idx",
                fileName = input.displayName,
                mimeType = input.mimeType,
                sourceUriString = input.uri.toString(),
                stage = BatchStage.UPLOADED
            )
        }

        _state.value = BatchProcessingState(
            batchId = batchId,
            running = true,
            cancelled = false,
            totalCount = initialItems.size,
            completedCount = 0,
            failedCount = 0,
            activeWorkers = 0,
            startedAtMillis = now,
            finishedAtMillis = null,
            items = initialItems
        )

        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 4))
        val hashLookup = existingReceipts
            .filter { !it.fileHash.isNullOrBlank() && it.processingStatus == "processed" && it.extractionStatus != "failed" }
            .associateBy { it.fileHash!! }

        activeBatchJob = scope.launch(Dispatchers.IO) {
            try {
                // Move all items to QUEUED
                _state.update { s ->
                    s.copy(items = s.items.map { it.copy(stage = BatchStage.QUEUED) })
                }

                val deferredJobs = inputs.mapIndexed { index, input ->
                    val localId = initialItems[index].localId
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            incrementActiveWorkers(1)
                            try {
                                processSingleItem(
                                    localId = localId,
                                    batchId = batchId,
                                    batchOrder = index + 1,
                                    input = input,
                                    category = category,
                                    languageMode = languageMode,
                                    hashLookup = if (forceFreshOcr) emptyMap() else hashLookup
                                )
                            } finally {
                                incrementActiveWorkers(-1)
                            }
                        }
                    }
                }
                deferredJobs.awaitAll()
            } catch (e: CancellationException) {
                _state.update { s ->
                    s.copy(
                        running = false,
                        cancelled = true,
                        finishedAtMillis = System.currentTimeMillis()
                    )
                }
                throw e
            } finally {
                _state.update { s ->
                    s.copy(
                        running = false,
                        finishedAtMillis = s.finishedAtMillis ?: System.currentTimeMillis()
                    )
                }
            }
        }
    }

    fun retryFailed(
        scope: CoroutineScope,
        category: CategoryDoc?,
        languageMode: String,
        maxConcurrency: Int
    ) {
        val current = _state.value
        val failedItems = current.items.filter { it.stage == BatchStage.FAILED }
        if (failedItems.isEmpty() || current.running) return

        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 4))
        _state.update { s ->
            s.copy(
                running = true,
                cancelled = false,
                failedCount = 0,
                finishedAtMillis = null,
                items = s.items.map { item ->
                    if (item.stage == BatchStage.FAILED) {
                        item.copy(stage = BatchStage.QUEUED, errorMessage = null)
                    } else item
                }
            )
        }

        activeBatchJob = scope.launch(Dispatchers.IO) {
            try {
                failedItems.mapIndexed { idx, item ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            incrementActiveWorkers(1)
                            try {
                                val input = QueuedReceiptInput(
                                    uri = Uri.parse(item.sourceUriString),
                                    displayName = item.fileName,
                                    mimeType = item.mimeType
                                )
                                processSingleItem(
                                    localId = item.localId,
                                    batchId = current.batchId.ifBlank { "retry_batch" },
                                    batchOrder = idx + 1,
                                    input = input,
                                    category = category,
                                    languageMode = languageMode,
                                    hashLookup = emptyMap(),
                                    existingArchivedPath = item.savedLocalPath
                                )
                            } finally {
                                incrementActiveWorkers(-1)
                            }
                        }
                    }
                }.awaitAll()
            } finally {
                _state.update { s ->
                    s.copy(running = false, finishedAtMillis = System.currentTimeMillis())
                }
            }
        }
    }

    fun cancelBatch() {
        activeBatchJob?.cancel()
        activeBatchJob = null
        _state.update { s ->
            s.copy(
                running = false,
                cancelled = true,
                activeWorkers = 0,
                finishedAtMillis = System.currentTimeMillis()
            )
        }
    }

    fun clearBatch() {
        if (!_state.value.running) {
            _state.value = BatchProcessingState()
        }
    }

    private suspend fun processSingleItem(
        localId: String,
        batchId: String,
        batchOrder: Int,
        input: QueuedReceiptInput,
        category: CategoryDoc?,
        languageMode: String,
        hashLookup: Map<String, ReceiptDoc>,
        existingArchivedPath: String? = null
    ) {
        val started = System.currentTimeMillis()
        var prepared: PreparedReceiptMedia? = null
        try {
            // Stage 3: Image Preprocessing
            updateItem(localId) { it.copy(stage = BatchStage.PREPROCESSING, errorMessage = null) }
            prepared = if (!existingArchivedPath.isNullOrBlank() && File(existingArchivedPath).exists()) {
                preprocessor.prepareFromArchivedFile(
                    file = File(existingArchivedPath),
                    originalFilename = input.displayName,
                    mimeType = input.mimeType
                )
            } else {
                preprocessor.archiveAndPrepare(input.uri, input.displayName)
            }

            updateItem(localId) {
                it.copy(
                    savedLocalPath = prepared.savedFile.absolutePath,
                    qualityNote = prepared.qualityNote
                )
            }

            // Fast SHA-256 cache check
            val cached = hashLookup[prepared.fileHash]
            val receiptDraft: ReceiptDoc
            var cacheHit = false

            if (cached != null) {
                cacheHit = true
                updateItem(localId) { it.copy(stage = BatchStage.VALIDATION, cachedHit = true) }
                val now = System.currentTimeMillis()
                val effectiveDate = cached.extractedDateMillis ?: now
                receiptDraft = cached.copy(
                    id = "",
                    originalFilename = prepared.originalFilename,
                    localFilePath = prepared.savedFile.absolutePath,
                    fileHash = prepared.fileHash,
                    mimeType = prepared.mimeType,
                    uploadDateMillis = now,
                    processingStatus = "processed",
                    batchId = batchId,
                    batchOrder = batchOrder,
                    categoryId = category?.id ?: cached.categoryId,
                    categoryName = category?.name ?: cached.categoryName,
                    financialYear = ReceiptDomainLogic.indianFinancialYearLabel(effectiveDate),
                    ocrEngine = "${cached.ocrEngine ?: "firebase-ai"} (cached)"
                )
            } else {
                // Stage 4: OCR Recognition
                updateItem(localId) { it.copy(stage = BatchStage.OCR_RECOGNITION) }

                val extraction = ocrService.extractReceipt(
                    pages = prepared.pages,
                    category = category,
                    languageMode = languageMode,
                    onOcrStageDone = {
                        // Stage 5: AI Extraction streaming structured JSON
                        updateItem(localId) { it.copy(stage = BatchStage.AI_EXTRACTION) }
                    }
                )

                // Stage 6: Validation
                updateItem(localId) { it.copy(stage = BatchStage.VALIDATION) }
                if (extraction.extractionStatus == "failed") {
                    throw IllegalStateException(
                        extraction.warnings.firstOrNull()
                            ?: "No readable receipt text or amounts could be extracted."
                    )
                }

                val now = System.currentTimeMillis()
                val effectiveDate = extraction.receiptDateMillis ?: now
                val fy = ReceiptDomainLogic.indianFinancialYearLabel(effectiveDate)
                val entityNameClean = extraction.entityName?.trim()?.ifBlank { null }

                receiptDraft = ReceiptDoc(
                    originalFilename = prepared.originalFilename,
                    localFilePath = prepared.savedFile.absolutePath,
                    fileHash = prepared.fileHash,
                    mimeType = prepared.mimeType,
                    uploadDateMillis = now,
                    processingStatus = "processed",
                    batchId = batchId,
                    batchOrder = batchOrder,
                    categoryId = category?.id,
                    categoryName = category?.name ?: "Uncategorized",
                    entityName = entityNameClean ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME,
                    entityMissing = entityNameClean == null,
                    financialYear = fy,
                    extractedAmount = extraction.totalAmount,
                    extractedDateMillis = extraction.receiptDateMillis,
                    extractedMerchant = entityNameClean,
                    extractedDonor = extraction.donorOrPayerName,
                    extractedReceiptNumber = extraction.receiptNumber,
                    extractedPaymentMethod = extraction.paymentMethod,
                    ocrEngine = extraction.ocrEngine,
                    extractionStatus = extraction.extractionStatus,
                    rawText = extraction.rawText,
                    fields = extraction.fields,
                    items = extraction.items,
                    warnings = extraction.warnings
                )
            }

            // Stage 7: Database Saving (NEVER complete until Firestore write succeeds)
            updateItem(localId) { it.copy(stage = BatchStage.SAVING) }
            val addressFromFields = receiptDraft.fields.firstOrNull {
                it.key.contains("address", ignoreCase = true) && !it.key.contains("donor", ignoreCase = true)
            }?.value

            val savedResult = repository.saveScannedReceiptAndSync(
                draft = receiptDraft,
                entityAddress = addressFromFields
            )
            val savedReceipt = savedResult.getOrThrow()

            val elapsed = System.currentTimeMillis() - started
            updateItem(localId) {
                it.copy(
                    stage = BatchStage.COMPLETED,
                    receiptId = savedReceipt.id,
                    receipt = savedReceipt,
                    cachedHit = cacheHit,
                    elapsedMs = elapsed,
                    errorMessage = null
                )
            }
            recomputeCounts()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed processing receipt ${input.displayName}", e)
            val elapsed = System.currentTimeMillis() - started
            updateItem(localId) {
                it.copy(
                    stage = BatchStage.FAILED,
                    elapsedMs = elapsed,
                    errorMessage = e.message ?: "OCR processing failed"
                )
            }
            recomputeCounts()
        } finally {
            prepared?.pages?.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    private fun updateItem(localId: String, transform: (BatchReceiptItemState) -> BatchReceiptItemState) {
        _state.update { s ->
            s.copy(items = s.items.map { if (it.localId == localId) transform(it) else it })
        }
    }

    private fun incrementActiveWorkers(delta: Int) {
        _state.update { s ->
            s.copy(activeWorkers = (s.activeWorkers + delta).coerceAtLeast(0))
        }
    }

    private fun recomputeCounts() {
        _state.update { s ->
            s.copy(
                completedCount = s.items.count { it.stage == BatchStage.COMPLETED },
                failedCount = s.items.count { it.stage == BatchStage.FAILED }
            )
        }
    }
}
