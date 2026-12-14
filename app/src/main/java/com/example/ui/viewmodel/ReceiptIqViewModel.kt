package com.example.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.BatchProcessingState
import com.example.data.model.CategoryDoc
import com.example.data.model.EntityGroupDoc
import com.example.data.model.ExtractedFieldDoc
import com.example.data.model.ExtractedItemDoc
import com.example.data.model.ReceiptDoc
import com.example.data.model.TransactionDoc
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.remote.BackendHealthResult
import com.example.data.remote.BackendSyncClient
import com.example.data.repository.ReceiptIqRepository
import com.example.domain.ReceiptDomainLogic
import com.example.export.ConsolidatedExcelExporter
import com.example.export.ConsolidatedPdfExporter
import com.example.ocr.BatchOcrProcessor
import com.example.ocr.GeminiReceiptOcrService
import com.example.ocr.ImagePreprocessor
import com.example.ocr.QueuedReceiptInput
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ReceiptIqViewModel(
    private val uid: String,
    private val repository: ReceiptIqRepository,
    private val preprocessor: ImagePreprocessor,
    private val ocrService: GeminiReceiptOcrService,
    private val batchProcessor: BatchOcrProcessor,
    private val pdfExporter: ConsolidatedPdfExporter,
    private val excelExporter: ConsolidatedExcelExporter,
    private val backendSyncClient: BackendSyncClient
) : ViewModel() {

    val userProfile: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(uid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val categories: StateFlow<UiState<List<CategoryDoc>>> = repository.observeCategories(uid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val entityGroups: StateFlow<UiState<List<EntityGroupDoc>>> = repository.observeEntityGroups(uid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val receipts: StateFlow<UiState<List<ReceiptDoc>>> = repository.observeReceipts(uid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val transactions: StateFlow<UiState<List<TransactionDoc>>> = repository.observeTransactions(uid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val batchState: StateFlow<BatchProcessingState> = batchProcessor.state

    private val _selectedReceiptId = MutableStateFlow<String?>(null)
    val selectedReceiptId: StateFlow<String?> = _selectedReceiptId.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _busyMessage = MutableStateFlow<String?>(null)
    val busyMessage: StateFlow<String?> = _busyMessage.asStateFlow()

    private val _backendHealth = MutableStateFlow<BackendHealthResult?>(null)
    val backendHealth: StateFlow<BackendHealthResult?> = _backendHealth.asStateFlow()

    fun ensureInitialized(user: FirebaseUser) {
        viewModelScope.launch {
            repository.ensureUserInitialized(user)
                .onFailure { showMessage("Sync setup notice: ${it.message}") }
        }
    }

    fun selectReceipt(receiptId: String?) {
        _selectedReceiptId.value = receiptId
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun clearMessage() {
        _snackbarMessage.value = null
    }

    private fun computeAutoConcurrency(itemCount: Int): Int = itemCount.coerceIn(1, 4)

    fun startBatchOcr(
        inputs: List<QueuedReceiptInput>,
        category: CategoryDoc?,
        languageMode: String
    ) {
        if (inputs.isEmpty()) return
        val existing = (receipts.value as? UiState.Success)?.data ?: emptyList()
        batchProcessor.startBatch(
            scope = viewModelScope,
            inputs = inputs,
            category = category,
            languageMode = languageMode,
            maxConcurrency = computeAutoConcurrency(inputs.size),
            existingReceipts = existing
        )
    }

    fun retryFailedBatch(category: CategoryDoc?, languageMode: String) {
        val failedCount = batchState.value.failedCount.coerceAtLeast(1)
        batchProcessor.retryFailed(
            scope = viewModelScope,
            category = category,
            languageMode = languageMode,
            maxConcurrency = computeAutoConcurrency(failedCount)
        )
    }

    fun cancelBatch() {
        batchProcessor.cancelBatch()
        showMessage("Batch OCR cancelled.")
    }

    fun clearBatch() {
        batchProcessor.clearBatch()
    }

    fun reRunOcr(receipt: ReceiptDoc, languageMode: String) {
        val localPath = receipt.localFilePath
        if (localPath.isNullOrBlank() || !File(localPath).exists()) {
            showMessage("Original file is not stored on this device. Re-upload to run OCR again.")
            return
        }
        viewModelScope.launch {
            _busyMessage.value = "Re-running bilingual OCR ($languageMode)..."
            try {
                val catList = (categories.value as? UiState.Success)?.data ?: emptyList()
                val category = catList.firstOrNull { it.id == receipt.categoryId }
                val prepared = withContext(Dispatchers.IO) {
                    preprocessor.prepareFromArchivedFile(
                        file = File(localPath),
                        originalFilename = receipt.originalFilename,
                        mimeType = receipt.mimeType
                    )
                }
                val extraction = try {
                    withContext(Dispatchers.IO) {
                        ocrService.extractReceipt(
                            pages = prepared.pages,
                            category = category,
                            languageMode = languageMode
                        )
                    }
                } finally {
                    prepared.pages.forEach { if (!it.isRecycled) it.recycle() }
                }

                val updated = repository.updateReceiptReviewAndSync(
                    receipt = receipt.copy(
                        ocrEngine = extraction.ocrEngine,
                        rawText = extraction.rawText
                    ),
                    updatedFields = extraction.fields,
                    updatedItems = extraction.items,
                    updatedEntityName = extraction.entityName,
                    updatedEntityAddress = extraction.entityAddress,
                    updatedAmount = extraction.totalAmount,
                    updatedDateMillis = extraction.receiptDateMillis,
                    updatedCategoryId = receipt.categoryId,
                    updatedCategoryName = receipt.categoryName,
                    updatedPaymentMethod = extraction.paymentMethod,
                    updatedReceiptNumber = extraction.receiptNumber,
                    updatedDonor = extraction.donorOrPayerName,
                    updatedWarnings = extraction.warnings
                )
                updated.onSuccess {
                    showMessage("OCR refreshed successfully (${extraction.ocrEngine}).")
                }.onFailure {
                    showMessage("Failed to save re-OCR result: ${it.message}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage("Re-OCR failed: ${e.message}")
            } finally {
                _busyMessage.value = null
            }
        }
    }

    fun saveReceiptReview(
        receipt: ReceiptDoc,
        fields: List<ExtractedFieldDoc>,
        items: List<ExtractedItemDoc>,
        entityName: String?,
        entityAddress: String?,
        amount: Double?,
        dateMillis: Long?,
        categoryId: String?,
        categoryName: String?,
        paymentMethod: String?,
        receiptNumber: String?,
        donor: String?,
        warnings: List<String>
    ) {
        viewModelScope.launch {
            _busyMessage.value = "Saving receipt changes..."
            val reconciled = ReceiptDomainLogic.reconcileAmountFields(
                extractedAmount = amount,
                fields = fields,
                existingWarnings = warnings.filterNot { it.startsWith("Amount mismatch") }
            )
            val result = repository.updateReceiptReviewAndSync(
                receipt = receipt,
                updatedFields = fields,
                updatedItems = items,
                updatedEntityName = entityName,
                updatedEntityAddress = entityAddress,
                updatedAmount = reconciled.finalAmount,
                updatedDateMillis = dateMillis,
                updatedCategoryId = categoryId,
                updatedCategoryName = categoryName,
                updatedPaymentMethod = paymentMethod,
                updatedReceiptNumber = receiptNumber,
                updatedDonor = donor,
                updatedWarnings = reconciled.warnings
            )
            _busyMessage.value = null
            result.onSuccess {
                showMessage("Receipt saved & synced to analytics.")
            }.onFailure {
                showMessage("Save failed: ${it.message}")
            }
        }
    }

    fun updateReceiptEntityQuick(receipt: ReceiptDoc, newEntityName: String, newAddress: String?) {
        if (newEntityName.isBlank()) {
            showMessage("Entity name cannot be empty.")
            return
        }
        viewModelScope.launch {
            repository.updateReceiptEntityQuick(receipt, newEntityName, newAddress)
                .onSuccess { showMessage("Updated entity to \"$newEntityName\".") }
                .onFailure { showMessage("Could not update entity: ${it.message}") }
        }
    }

    fun assignReceiptCategory(receipt: ReceiptDoc, category: CategoryDoc) {
        viewModelScope.launch {
            repository.assignReceiptCategory(receipt, category)
                .onSuccess { showMessage("Moved receipt to ${category.name}.") }
                .onFailure { showMessage("Category update failed: ${it.message}") }
        }
    }

    fun deleteReceipt(receiptId: String) {
        viewModelScope.launch {
            repository.deleteReceipt(receiptId)
                .onSuccess {
                    if (_selectedReceiptId.value == receiptId) _selectedReceiptId.value = null
                    showMessage("Receipt deleted.")
                }
                .onFailure { showMessage("Delete failed: ${it.message}") }
        }
    }

    fun saveCategory(category: CategoryDoc) {
        viewModelScope.launch {
            repository.saveCategory(category)
                .onSuccess { showMessage("Category \"${category.name}\" saved.") }
                .onFailure { showMessage("Category save failed: ${it.message}") }
        }
    }

    fun deleteCategory(categoryId: String) {
        viewModelScope.launch {
            repository.deleteCategory(categoryId)
                .onSuccess { showMessage("Category deleted.") }
                .onFailure { showMessage("Category delete failed: ${it.message}") }
        }
    }

    fun saveManualTransaction(tx: TransactionDoc) {
        viewModelScope.launch {
            val existing = (transactions.value as? UiState.Success)?.data ?: emptyList()
            repository.saveTransaction(tx, existing)
                .onSuccess { saved ->
                    val note = if (saved.duplicateFlag) " (Possible duplicate flagged)" else ""
                    showMessage("Transaction saved$note.")
                }
                .onFailure { showMessage("Transaction save failed: ${it.message}") }
        }
    }

    fun deleteTransaction(transactionId: String) {
        viewModelScope.launch {
            repository.deleteTransaction(transactionId)
                .onSuccess { showMessage("Transaction deleted.") }
                .onFailure { showMessage("Delete failed: ${it.message}") }
        }
    }

    fun updatePreferences(
        preferredLanguage: String? = null,
        ocrConcurrency: Int? = null,
        backendBaseUrl: String? = null
    ) {
        viewModelScope.launch {
            repository.updateUserPreferences(
                preferredLanguage = preferredLanguage,
                ocrConcurrency = ocrConcurrency,
                backendBaseUrl = backendBaseUrl
            ).onSuccess {
                showMessage("Settings updated.")
            }.onFailure {
                showMessage("Could not save settings: ${it.message}")
            }
        }
    }

    fun testBackendHealth(url: String) {
        viewModelScope.launch {
            _busyMessage.value = "Checking backend health..."
            val result = backendSyncClient.checkHealth(url)
            _backendHealth.value = result
            _busyMessage.value = null
            showMessage(result.message)
        }
    }

    fun exportConsolidatedPdf(
        targetReceipts: List<ReceiptDoc>,
        title: String = "Consolidated Receipt Report",
        templeGroupedMode: Boolean = false
    ) {
        if (targetReceipts.isEmpty()) {
            showMessage("No receipts selected to download.")
            return
        }
        viewModelScope.launch {
            _busyMessage.value = "Downloading Consolidated PDF..."
            try {
                val groups = (entityGroups.value as? UiState.Success)?.data ?: emptyList()
                val saved = withContext(Dispatchers.IO) {
                    val tempPdf = pdfExporter.generateConsolidatedPdf(
                        receipts = targetReceipts,
                        entityGroups = groups,
                        reportTitle = title,
                        templeGroupedMode = templeGroupedMode
                    )
                    pdfExporter.saveToDeviceDownloads(tempPdf, "application/pdf")
                }
                showMessage("Saved PDF to ${saved.displayLocation}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage("PDF download failed: ${e.message}")
            } finally {
                _busyMessage.value = null
            }
        }
    }

    fun exportConsolidatedExcel(targetReceipts: List<ReceiptDoc>) {
        if (targetReceipts.isEmpty()) {
            showMessage("No receipts selected to download.")
            return
        }
        viewModelScope.launch {
            _busyMessage.value = "Downloading Consolidated Excel (.xlsx)..."
            try {
                val groups = (entityGroups.value as? UiState.Success)?.data ?: emptyList()
                val saved = withContext(Dispatchers.IO) {
                    val tempXlsx = excelExporter.generateConsolidatedExcel(targetReceipts, groups)
                    pdfExporter.saveToDeviceDownloads(
                        tempXlsx,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    )
                }
                showMessage("Saved Excel to ${saved.displayLocation}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage("Excel download failed: ${e.message}")
            } finally {
                _busyMessage.value = null
            }
        }
    }

    suspend fun loadPreviewBitmap(receipt: ReceiptDoc): Bitmap? = withContext(Dispatchers.IO) {
        preprocessor.renderPreviewBitmap(receipt.localFilePath, receipt.mimeType)
    }

    suspend fun loadThumbnailBitmap(receipt: ReceiptDoc): Bitmap? = withContext(Dispatchers.IO) {
        preprocessor.renderThumbnailBitmap(receipt.localFilePath, receipt.mimeType)
    }

    override fun onCleared() {
        super.onCleared()
        batchProcessor.cancelBatch()
    }

    companion object {
        fun factory(context: Context, uid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appCtx = context.applicationContext
                    val repo = ReceiptIqRepository(appCtx)
                    val pre = ImagePreprocessor(appCtx)
                    val ocr = GeminiReceiptOcrService()
                    val batch = BatchOcrProcessor(pre, ocr, repo)
                    val pdf = ConsolidatedPdfExporter(appCtx)
                    val excel = ConsolidatedExcelExporter(appCtx)
                    val remote = BackendSyncClient()
                    return ReceiptIqViewModel(uid, repo, pre, ocr, batch, pdf, excel, remote) as T
                }
            }
    }
}
