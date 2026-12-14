package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.BatchProcessingState
import com.example.data.model.BatchReceiptItemState
import com.example.data.model.BatchStage
import com.example.data.model.CategoryDoc
import com.example.data.model.ReceiptDoc
import com.example.domain.ReceiptDomainLogic
import com.example.ocr.QueuedReceiptInput
import com.example.ui.components.MultiCaptureCameraOverlay
import com.example.ui.theme.ErrorTerracotta
import com.example.ui.theme.SuccessOlive
import com.example.ui.theme.WarningAmber

@Composable
fun UploadScreen(
    categories: List<CategoryDoc>,
    batchState: BatchProcessingState,
    defaultLanguage: String,
    onStartBatch: (List<QueuedReceiptInput>, CategoryDoc?, String) -> Unit,
    onRetryFailed: (CategoryDoc?, String) -> Unit,
    onCancelBatch: () -> Unit,
    onClearBatch: () -> Unit,
    onOpenReview: (String) -> Unit,
    onExportBatchPdf: (List<ReceiptDoc>) -> Unit,
    onExportBatchExcel: (List<ReceiptDoc>) -> Unit
) {
    val context = LocalContext.current
    val stagedFiles = remember { mutableStateListOf<QueuedReceiptInput>() }

    var selectedCategory by remember(categories) {
        mutableStateOf(
            categories.firstOrNull { it.name.equals("Temple", ignoreCase = true) }
                ?: categories.firstOrNull { it.name != ReceiptDomainLogic.ADDED_TRANSACTIONS_CATEGORY }
        )
    }
    var selectedLanguage by remember(defaultLanguage) { mutableStateOf(defaultLanguage) }
    var showMultiCamera by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    fun queryName(uri: Uri, fallback: String): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else fallback
            } ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    fun submitInputs(inputs: List<QueuedReceiptInput>) {
        if (inputs.isEmpty()) return
        statusNotice = null
        if (!batchState.running) {
            val combined = stagedFiles.toList() + inputs
            stagedFiles.clear()
            onStartBatch(combined, selectedCategory, selectedLanguage)
        } else {
            stagedFiles.addAll(inputs)
            statusNotice = "${inputs.size} added to queue."
        }
    }

    // Multi-image Photo Picker
    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val inputs = uris.mapIndexed { idx, uri ->
            val name = queryName(uri, "gallery_receipt_${System.currentTimeMillis()}_$idx.jpg")
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            QueuedReceiptInput(uri, name, mime)
        }
        submitInputs(inputs)
    }

    // Multi-PDF Picker
    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val inputs = uris.mapIndexed { idx, uri ->
            val name = queryName(uri, "receipt_doc_${System.currentTimeMillis()}_$idx.pdf")
            QueuedReceiptInput(uri, name, "application/pdf")
        }
        submitInputs(inputs)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            statusNotice = null
            showMultiCamera = true
        } else {
            statusNotice = "Camera permission required."
        }
    }

    val completedReceipts = remember(batchState.items) {
        batchState.items.mapNotNull { it.receipt }
    }

    if (showMultiCamera) {
        MultiCaptureCameraOverlay(
            onDismiss = { showMultiCamera = false },
            onDone = { capturedInputs ->
                showMultiCamera = false
                submitInputs(capturedInputs)
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("upload_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Upload source tiles
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Upload Receipts",
                        style = MaterialTheme.typography.titleLarge
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UploadSourceTile(
                            label = "Camera",
                            icon = Icons.Filled.CameraAlt,
                            primaryStyle = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("capture_camera_button"),
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    statusNotice = null
                                    showMultiCamera = true
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                        )
                        UploadSourceTile(
                            label = "Gallery",
                            icon = Icons.Filled.PhotoLibrary,
                            primaryStyle = false,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_gallery_button"),
                            onClick = {
                                galleryPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        )
                        UploadSourceTile(
                            label = "PDF",
                            icon = Icons.Filled.PictureAsPdf,
                            primaryStyle = false,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_pdf_button"),
                            onClick = { pdfPicker.launch(arrayOf("application/pdf")) }
                        )
                    }

                    if (statusNotice != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = statusNotice!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Compact Category & Language selector
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Category",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        categories
                            .filter { it.name != ReceiptDomainLogic.ADDED_TRANSACTIONS_CATEGORY }
                            .forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory?.id == cat.id,
                                    onClick = { selectedCategory = cat },
                                    label = { Text(cat.name, maxLines = 1, softWrap = false) }
                                )
                            }
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = "Language",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "eng+kan" to "Kan + Eng",
                            "kan" to "Kannada",
                            "eng" to "English"
                        ).forEach { (code, label) ->
                            FilterChip(
                                selected = selectedLanguage == code,
                                onClick = { selectedLanguage = code },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                }
            }
        }

        // Queued files (only if added while another batch is already running)
        if (stagedFiles.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Queued (${stagedFiles.size})",
                                style = MaterialTheme.typography.titleMedium
                            )
                            TextButton(onClick = { stagedFiles.clear() }) { Text("Clear") }
                        }

                        stagedFiles.forEachIndexed { idx, file ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${idx + 1}. ${file.displayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { stagedFiles.removeAt(idx) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove file", modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val batch = stagedFiles.toList()
                                stagedFiles.clear()
                                statusNotice = null
                                onStartBatch(batch, selectedCategory, selectedLanguage)
                            },
                            enabled = !batchState.running,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("start_parallel_ocr_button")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan ${stagedFiles.size} Receipt${if (stagedFiles.size > 1) "s" else ""}")
                        }
                    }
                }
            }
        }

        // Batch Progress & Consolidated Report Download
        if (batchState.items.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (batchState.running) "Processing Receipts" else "Done",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                val summaryText = buildString {
                                    append("${batchState.completedCount} / ${batchState.totalCount} completed")
                                    if (batchState.failedCount > 0) append(" · ${batchState.failedCount} failed")
                                }
                                Text(
                                    text = summaryText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (batchState.running) {
                                TextButton(onClick = onCancelBatch) {
                                    Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Cancel")
                                }
                            } else {
                                TextButton(onClick = onClearBatch) { Text("Clear") }
                            }
                        }

                        LinearProgressIndicator(
                            progress = { batchState.overallProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )

                        if (!batchState.running && completedReceipts.isNotEmpty()) {
                            Button(
                                onClick = { onExportBatchPdf(completedReceipts) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("download_batch_pdf_button")
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Download Consolidated PDF (${completedReceipts.size})")
                            }
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!batchState.running && batchState.failedCount > 0) {
                                OutlinedButton(
                                    onClick = { onRetryFailed(selectedCategory, selectedLanguage) }
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Retry (${batchState.failedCount})")
                                }
                            }
                            if (!batchState.running && completedReceipts.isNotEmpty()) {
                                OutlinedButton(onClick = { onExportBatchExcel(completedReceipts) }) {
                                    Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Download Excel")
                                }
                            }
                        }
                    }
                }
            }

            items(batchState.items, key = { it.localId }) { item ->
                BatchReceiptProgressCard(
                    item = item,
                    onOpenReview = { item.receiptId?.let(onOpenReview) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun UploadSourceTile(
    label: String,
    icon: ImageVector,
    primaryStyle: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val containerColor = if (primaryStyle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val contentColor = if (primaryStyle) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val border = if (primaryStyle) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline)

    Surface(
        modifier = modifier
            .height(76.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BatchReceiptProgressCard(
    item: BatchReceiptItemState,
    onOpenReview: () -> Unit
) {
    val stageColor = when (item.stage) {
        BatchStage.COMPLETED -> SuccessOlive
        BatchStage.FAILED -> ErrorTerracotta
        else -> WarningAmber
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = stageColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (item.stage == BatchStage.COMPLETED) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = stageColor, modifier = Modifier.size(14.dp))
                        } else if (item.stage == BatchStage.FAILED) {
                            Icon(Icons.Filled.Error, contentDescription = null, tint = stageColor, modifier = Modifier.size(14.dp))
                        }
                        Text(
                            text = item.stage.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = stageColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { item.stage.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = stageColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            if (item.receipt != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.receipt.entityName ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${ReceiptDomainLogic.formatCurrencyInr(item.receipt.extractedAmount)} · ${item.receipt.financialYear}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onOpenReview) {
                        Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Review")
                    }
                }
            }

            if (!item.errorMessage.isNullOrBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
