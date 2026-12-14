package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CategoryDoc
import com.example.data.model.EntityGroupDoc
import com.example.data.model.ExtractedFieldDoc
import com.example.data.model.ExtractedItemDoc
import com.example.data.model.ReceiptDoc
import com.example.domain.ReceiptDomainLogic
import com.example.ui.theme.KannadaFontFamily
import com.example.ui.theme.ReceiptGold
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer

@Composable
fun ReviewScreen(
    receipts: List<ReceiptDoc>,
    selectedReceiptId: String?,
    categories: List<CategoryDoc>,
    entityGroups: List<EntityGroupDoc>,
    onSelectReceipt: (String) -> Unit,
    onLoadPreview: suspend (ReceiptDoc) -> Bitmap?,
    onLoadThumbnail: suspend (ReceiptDoc) -> Bitmap?,
    onReRunOcr: (ReceiptDoc, String) -> Unit,
    onSaveChanges: (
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
    ) -> Unit,
    onExportPdf: (ReceiptDoc) -> Unit,
    onExportExcel: (ReceiptDoc) -> Unit
) {
    val recentReceipts = remember(receipts) {
        receipts.sortedByDescending { it.uploadDateMillis }
    }

    val activeReceipt = remember(recentReceipts, selectedReceiptId) {
        recentReceipts.firstOrNull { it.id == selectedReceiptId } ?: recentReceipts.firstOrNull()
    }

    if (activeReceipt == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No receipts yet.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val entityLookup = remember(entityGroups) { entityGroups.associateBy { it.id } }

    // Editable local draft state keyed by activeReceipt.id + updatedAt
    val draftKey = "${activeReceipt.id}_${activeReceipt.updatedAt?.seconds ?: 0L}"
    var entityName by remember(draftKey) {
        mutableStateOf(if (activeReceipt.entityMissing) "" else activeReceipt.entityName.orEmpty())
    }
    var entityAddress by remember(draftKey) {
        mutableStateOf(
            activeReceipt.entityGroupId?.let { entityLookup[it]?.address }
                ?: activeReceipt.fields.firstOrNull {
                    it.key.contains("address", ignoreCase = true) && !it.key.contains("donor", ignoreCase = true)
                }?.value.orEmpty()
        )
    }
    var selectedCategory by remember(draftKey, categories) {
        mutableStateOf(categories.firstOrNull { it.id == activeReceipt.categoryId })
    }
    var receiptNumber by remember(draftKey) { mutableStateOf(activeReceipt.extractedReceiptNumber.orEmpty()) }
    var donorName by remember(draftKey) { mutableStateOf(activeReceipt.extractedDonor.orEmpty()) }
    var paymentMethod by remember(draftKey) { mutableStateOf(activeReceipt.extractedPaymentMethod ?: "Cash") }
    var amountText by remember(draftKey) { mutableStateOf(activeReceipt.extractedAmount?.toString().orEmpty()) }
    var dateText by remember(draftKey) {
        mutableStateOf(ReceiptDomainLogic.formatIsoDate(activeReceipt.extractedDateMillis ?: activeReceipt.uploadDateMillis))
    }

    val editableFields = remember(draftKey) {
        mutableStateListOf<ExtractedFieldDoc>().apply { addAll(activeReceipt.fields) }
    }
    val editableItems = remember(draftKey) {
        mutableStateListOf<ExtractedItemDoc>().apply { addAll(activeReceipt.items) }
    }

    var previewBitmap by remember(activeReceipt.id) { mutableStateOf<Bitmap?>(null) }
    var previewLoading by remember(activeReceipt.id) { mutableStateOf(true) }
    var zoomScale by remember(activeReceipt.id) { mutableFloatStateOf(1f) }
    var rotationDeg by remember(activeReceipt.id) { mutableFloatStateOf(0f) }
    var reOcrLang by remember { mutableStateOf("eng+kan") }
    var showRawText by remember { mutableStateOf(false) }
    var showAddFieldDialog by remember { mutableStateOf(false) }
    var showAddItemDialog by remember { mutableStateOf(false) }
    var showReceiptPickerDialog by remember { mutableStateOf(false) }

    LaunchedEffect(activeReceipt.id, activeReceipt.localFilePath) {
        previewLoading = true
        previewBitmap = onLoadPreview(activeReceipt)
        previewLoading = false
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("review_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Recently Uploaded Receipts Visual Selector
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recent Receipts",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { showReceiptPickerDialog = true },
                            modifier = Modifier.testTag("browse_all_receipts_button")
                        ) {
                            Text("All (${recentReceipts.size})", maxLines = 1, softWrap = false)
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(recentReceipts, key = { it.id }) { receipt ->
                            RecentReceiptThumbnailCard(
                                receipt = receipt,
                                selected = receipt.id == activeReceipt.id,
                                onLoadThumbnail = onLoadThumbnail,
                                onClick = { onSelectReceipt(receipt.id) }
                            )
                        }
                    }
                }
            }
        }

        // Document Image / PDF Preview with Zoom & Rotate
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeReceipt.originalFilename,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${activeReceipt.financialYear} • Uploaded ${ReceiptDomainLogic.formatDateDisplay(activeReceipt.uploadDateMillis)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row {
                            IconButton(onClick = { zoomScale = (zoomScale - 0.5f).coerceAtLeast(1f) }) {
                                Icon(Icons.Filled.ZoomOut, contentDescription = "Zoom out")
                            }
                            IconButton(onClick = { zoomScale = (zoomScale + 0.5f).coerceAtMost(3f) }) {
                                Icon(Icons.Filled.ZoomIn, contentDescription = "Zoom in")
                            }
                            IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate 90 degrees")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = previewBitmap
                        when {
                            previewLoading -> CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            bmp != null && !bmp.isRecycled -> {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Receipt preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer(
                                            scaleX = zoomScale,
                                            scaleY = zoomScale,
                                            rotationZ = rotationDeg
                                        )
                                )
                            }
                            else -> {
                                Text(
                                    text = "Image preview unavailable on this device (extracted fields are synced below)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf("eng+kan" to "Kan+Eng", "kan" to "Kannada", "eng" to "English").forEach { (code, lbl) ->
                            FilterChip(
                                selected = reOcrLang == code,
                                onClick = { reOcrLang = code },
                                label = { Text(lbl, maxLines = 1, softWrap = false) }
                            )
                        }
                        OutlinedButton(
                            onClick = { onReRunOcr(activeReceipt, reOcrLang) },
                            modifier = Modifier.testTag("rerun_ocr_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Re-run OCR")
                        }
                    }
                }
            }
        }

        // Warnings Banner
        if (activeReceipt.warnings.isNotEmpty() || activeReceipt.entityMissing) {
            item {
                Surface(
                    color = WarningAmberContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, WarningAmber),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Review Attention Needed",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (activeReceipt.entityMissing) {
                            Text("• Entity / Temple / Merchant name was not detected — please enter it below.", style = MaterialTheme.typography.bodySmall)
                        }
                        activeReceipt.warnings.forEach { w ->
                            Text("• $w", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // Core Metadata Editor Card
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
                    Text("Core Receipt Summary", style = MaterialTheme.typography.titleMedium)

                    OutlinedTextField(
                        value = entityName,
                        onValueChange = { entityName = it },
                        label = { Text("Temple / Merchant / Entity Name (Kannada or English)") },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = KannadaFontFamily),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = entityAddress,
                        onValueChange = { entityAddress = it },
                        label = { Text("Entity Address & PIN Code") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = KannadaFontFamily),
                        modifier = Modifier.fillMaxWidth()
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
                                    label = { Text(cat.name) }
                                )
                            }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { amountText = it },
                            label = { Text("Total Amount (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = dateText,
                            onValueChange = { dateText = it },
                            label = { Text("Date (YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = receiptNumber,
                            onValueChange = { receiptNumber = it },
                            label = { Text("Receipt No.") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = paymentMethod,
                            onValueChange = { paymentMethod = it },
                            label = { Text("Payment Method") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = donorName,
                        onValueChange = { donorName = it },
                        label = { Text("Donor / Customer / Payer Name") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = KannadaFontFamily),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // 5-Section Structured Extracted Fields Editor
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Structured Extracted Fields", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { showAddFieldDialog = true }) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Field")
                        }
                    }

                    ReceiptDomainLogic.EXTRACTION_SECTIONS.forEach { (secKey, secTitle) ->
                        val secIndices = editableFields.indices.filter { editableFields[it].section == secKey }
                        if (secIndices.isNotEmpty()) {
                            Text(
                                text = secTitle,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            secIndices.forEach { idx ->
                                val field = editableFields[idx]
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedTextField(
                                        value = field.value,
                                        onValueChange = { newVal ->
                                            editableFields[idx] = field.copy(value = newVal)
                                        },
                                        label = { Text("${field.label} (${(field.confidence * 100).toInt()}%)") },
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = KannadaFontFamily),
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { editableFields.removeAt(idx) }) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "Remove field",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Line Items Editor Card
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
                        Text("Line Items / Sevas (${editableItems.size})", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { showAddItemDialog = true }) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Item")
                        }
                    }

                    if (editableItems.isEmpty()) {
                        Text(
                            text = "No individual line items extracted. Tap 'Add Item' to record itemized rows.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        editableItems.forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = KannadaFontFamily),
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Qty ${item.quantity} • Total ${ReceiptDomainLogic.formatCurrencyInr(item.totalPrice ?: item.unitPrice)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { editableItems.removeAt(idx) }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Delete line item",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Expandable Raw OCR Text
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Raw OCR Text (Kannada & English)", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { showRawText = !showRawText }) {
                            Text(if (showRawText) "Hide" else "Show")
                        }
                    }
                    if (showRawText) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = activeReceipt.rawText?.ifBlank { "No raw OCR text captured." } ?: "No raw OCR text captured.",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = KannadaFontFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Save & Direct Download Actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val parsedAmount = ReceiptDomainLogic.parseNumericAmount(amountText)
                        val parsedDate = ReceiptDomainLogic.parseDateToMillis(dateText)
                            ?: activeReceipt.extractedDateMillis
                        onSaveChanges(
                            activeReceipt,
                            editableFields.toList(),
                            editableItems.toList(),
                            entityName.trim().ifBlank { null },
                            entityAddress.trim().ifBlank { null },
                            parsedAmount,
                            parsedDate,
                            selectedCategory?.id,
                            selectedCategory?.name,
                            paymentMethod.trim().ifBlank { "Cash" },
                            receiptNumber.trim().ifBlank { null },
                            donorName.trim().ifBlank { null },
                            activeReceipt.warnings
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("save_review_changes_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Changes & Sync Analytics")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onExportPdf(activeReceipt) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download PDF", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { onExportExcel(activeReceipt) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download Excel", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    // Searchable Modal Picker for Selecting ANY Uploaded Receipt
    if (showReceiptPickerDialog) {
        ReceiptPickerDialog(
            receipts = recentReceipts,
            selectedId = activeReceipt.id,
            onLoadThumbnail = onLoadThumbnail,
            onSelect = { id ->
                onSelectReceipt(id)
                showReceiptPickerDialog = false
            },
            onDismiss = { showReceiptPickerDialog = false }
        )
    }

    if (showAddFieldDialog) {
        var labelInput by remember { mutableStateOf("") }
        var valueInput by remember { mutableStateOf("") }
        var sectionInput by remember { mutableStateOf("additional_information") }
        AlertDialog(
            onDismissRequest = { showAddFieldDialog = false },
            title = { Text("Add Custom Field") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        label = { Text("Field Label (e.g. Gotra / GSTIN)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = valueInput,
                        onValueChange = { valueInput = it },
                        label = { Text("Value") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReceiptDomainLogic.EXTRACTION_SECTIONS.forEach { (secKey, secTitle) ->
                            FilterChip(
                                selected = sectionInput == secKey,
                                onClick = { sectionInput = secKey },
                                label = { Text(secTitle.substringBefore(" ")) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val key = labelInput.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").ifBlank { "custom_field" }
                        editableFields.add(
                            ExtractedFieldDoc(
                                section = sectionInput,
                                key = key,
                                label = labelInput.trim(),
                                value = valueInput.trim(),
                                confidence = 1.0
                            )
                        )
                        showAddFieldDialog = false
                    },
                    enabled = labelInput.isNotBlank() && valueInput.isNotBlank()
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddFieldDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddItemDialog) {
        var nameIn by remember { mutableStateOf("") }
        var qtyIn by remember { mutableStateOf("1") }
        var priceIn by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddItemDialog = false },
            title = { Text("Add Line Item / Seva") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nameIn,
                        onValueChange = { nameIn = it },
                        label = { Text("Item or Seva Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = qtyIn,
                        onValueChange = { qtyIn = it },
                        label = { Text("Quantity") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = priceIn,
                        onValueChange = { priceIn = it },
                        label = { Text("Total Price (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val qty = qtyIn.toDoubleOrNull() ?: 1.0
                        val total = priceIn.toDoubleOrNull()
                        editableItems.add(
                            ExtractedItemDoc(
                                name = nameIn.trim(),
                                quantity = qty,
                                unitPrice = total?.let { if (qty > 0) it / qty else it },
                                totalPrice = total
                            )
                        )
                        showAddItemDialog = false
                    },
                    enabled = nameIn.isNotBlank()
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddItemDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RecentReceiptThumbnailCard(
    receipt: ReceiptDoc,
    selected: Boolean,
    onLoadThumbnail: suspend (ReceiptDoc) -> Bitmap?,
    onClick: () -> Unit
) {
    var thumb by remember(receipt.id, receipt.localFilePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(receipt.id, receipt.localFilePath) {
        thumb = onLoadThumbnail(receipt)
    }

    val borderStroke = if (selected) {
        BorderStroke(2.dp, ReceiptGold)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    }

    Card(
        modifier = Modifier
            .width(126.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        border = borderStroke,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumb
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = receipt.originalFilename,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (receipt.mimeType.contains("pdf", ignoreCase = true)) Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Selected",
                        tint = ReceiptGold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(18.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = receipt.entityName?.ifBlank { null } ?: receipt.originalFilename,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = KannadaFontFamily),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = ReceiptDomainLogic.formatCurrencyInr(receipt.extractedAmount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                text = ReceiptDomainLogic.formatDateDisplay(receipt.uploadDateMillis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ReceiptPickerDialog(
    receipts: List<ReceiptDoc>,
    selectedId: String,
    onLoadThumbnail: suspend (ReceiptDoc) -> Bitmap?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(receipts, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) receipts
        else receipts.filter { r ->
            r.originalFilename.lowercase().contains(q) ||
                r.entityName.orEmpty().lowercase().contains(q) ||
                r.extractedDonor.orEmpty().lowercase().contains(q) ||
                r.categoryName.orEmpty().lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Uploaded Receipt") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search filename, temple, merchant...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { receipt ->
                        var thumb by remember(receipt.id, receipt.localFilePath) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(receipt.id, receipt.localFilePath) {
                            thumb = onLoadThumbnail(receipt)
                        }
                        val isSelected = receipt.id == selectedId
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) ReceiptGold else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(receipt.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val bmp = thumb
                                    if (bmp != null && !bmp.isRecycled) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = receipt.originalFilename,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (receipt.mimeType.contains("pdf", ignoreCase = true)) Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = receipt.entityName?.ifBlank { null } ?: receipt.originalFilename,
                                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = KannadaFontFamily),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${receipt.originalFilename} • ${ReceiptDomainLogic.formatDateDisplay(receipt.uploadDateMillis)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = ReceiptDomainLogic.formatCurrencyInr(receipt.extractedAmount),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
