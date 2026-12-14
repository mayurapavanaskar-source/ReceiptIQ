package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CategoryDoc
import com.example.data.model.CategoryFieldDef
import com.example.data.model.ReceiptDoc
import com.example.data.model.TransactionDoc
import com.example.domain.ReceiptDomainLogic
import com.example.ui.theme.KannadaFontFamily

private val CategoryColorHexes = listOf(
    "#C0A24A", "#8C7350", "#B07D4F", "#A36243", "#5E7C6B", "#5A6E82", "#7C5E82"
)

private fun parseColorOrDefault(hex: String): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) {
    Color(0xFFC0A24A)
}

@Composable
fun CategoriesScreen(
    categories: List<CategoryDoc>,
    receipts: List<ReceiptDoc>,
    transactions: List<TransactionDoc>,
    onSaveCategory: (CategoryDoc) -> Unit,
    onDeleteCategory: (String) -> Unit,
    onOpenReview: (String) -> Unit,
    onExportPdf: (List<ReceiptDoc>, String) -> Unit,
    onExportExcel: (List<ReceiptDoc>) -> Unit
) {
    var selectedFy by remember { mutableStateOf("ALL") }
    var openFolderCategory by remember { mutableStateOf<CategoryDoc?>(null) }
    var editFieldsCategory by remember { mutableStateOf<CategoryDoc?>(null) }
    var editMetaCategory by remember { mutableStateOf<CategoryDoc?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val availableFys = remember(receipts, transactions) {
        (receipts.map { it.financialYear } + transactions.map { it.financialYear })
            .filter { it.isNotBlank() }
            .distinct()
            .sortedDescending()
    }

    // BackHandler for folder or fields sub-screen
    if (openFolderCategory != null) {
        BackHandler { openFolderCategory = null }
        CategoryFolderView(
            category = openFolderCategory!!,
            selectedFy = selectedFy,
            receipts = receipts,
            transactions = transactions,
            onBack = { openFolderCategory = null },
            onOpenReview = onOpenReview,
            onExportPdf = { list -> onExportPdf(list, "${openFolderCategory!!.name} — Consolidated Report") },
            onExportExcel = onExportExcel
        )
        return
    }

    if (editFieldsCategory != null) {
        BackHandler { editFieldsCategory = null }
        CategoryFieldsEditorView(
            category = editFieldsCategory!!,
            onBack = { editFieldsCategory = null },
            onSave = { updated ->
                onSaveCategory(updated)
                editFieldsCategory = null
            }
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("categories_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Categories",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("new_category_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedFy == "ALL",
                    onClick = { selectedFy = "ALL" },
                    label = { Text("All FY") }
                )
                availableFys.forEach { fy ->
                    FilterChip(
                        selected = selectedFy == fy,
                        onClick = { selectedFy = fy },
                        label = { Text(fy) }
                    )
                }
            }
        }

        items(categories, key = { it.id }) { cat ->
            val isAddedTx = cat.name == ReceiptDomainLogic.ADDED_TRANSACTIONS_CATEGORY
            val catReceipts = receipts.filter {
                (it.categoryId == cat.id || it.categoryName.equals(cat.name, ignoreCase = true)) &&
                    (selectedFy == "ALL" || it.financialYear == selectedFy)
            }
            val manualTxCount = if (isAddedTx) {
                transactions.count { it.receiptId == null && (selectedFy == "ALL" || it.financialYear == selectedFy) }
            } else 0
            val totalAmt = if (isAddedTx) {
                transactions.filter { it.receiptId == null && (selectedFy == "ALL" || it.financialYear == selectedFy) }
                    .sumOf { it.amount }
            } else {
                catReceipts.sumOf { it.extractedAmount ?: 0.0 }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(parseColorOrDefault(cat.color))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (!cat.description.isNullOrBlank()) {
                                Text(
                                    text = cat.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = ReceiptDomainLogic.formatCurrencyInr(totalAmt),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = if (isAddedTx) "$manualTxCount manual transactions"
                        else "${catReceipts.size} receipts • ${cat.fields.size} schema fields",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = { openFolderCategory = cat }) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Folder")
                        }
                        if (!isAddedTx) {
                            OutlinedButton(onClick = { editFieldsCategory = cat }) {
                                Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Fields (${cat.fields.size})")
                            }
                            IconButton(onClick = { editMetaCategory = cat }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit category")
                            }
                            IconButton(onClick = { onDeleteCategory(cat.id) }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Delete category",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (showCreateDialog || editMetaCategory != null) {
        CategoryEditDialog(
            initial = editMetaCategory,
            onDismiss = {
                showCreateDialog = false
                editMetaCategory = null
            },
            onSave = { cat ->
                onSaveCategory(cat)
                showCreateDialog = false
                editMetaCategory = null
            }
        )
    }
}

@Composable
private fun CategoryFolderView(
    category: CategoryDoc,
    selectedFy: String,
    receipts: List<ReceiptDoc>,
    transactions: List<TransactionDoc>,
    onBack: () -> Unit,
    onOpenReview: (String) -> Unit,
    onExportPdf: (List<ReceiptDoc>) -> Unit,
    onExportExcel: (List<ReceiptDoc>) -> Unit
) {
    val isAddedTx = category.name == ReceiptDomainLogic.ADDED_TRANSACTIONS_CATEGORY
    val catReceipts = remember(receipts, category, selectedFy) {
        receipts.filter {
            (it.categoryId == category.id || it.categoryName.equals(category.name, ignoreCase = true)) &&
                (selectedFy == "ALL" || it.financialYear == selectedFy)
        }
    }
    val manualTxs = remember(transactions, selectedFy) {
        transactions.filter { it.receiptId == null && (selectedFy == "ALL" || it.financialYear == selectedFy) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to categories")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(category.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (selectedFy == "ALL") "All Financial Years" else selectedFy,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (!isAddedTx && catReceipts.isNotEmpty()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onExportPdf(catReceipts) }) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Folder PDF")
                    }
                    OutlinedButton(onClick = { onExportExcel(catReceipts) }) {
                        Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Folder Excel")
                    }
                }
            }
        }

        if (isAddedTx) {
            if (manualTxs.isEmpty()) {
                item { Text("No manually added transactions in this Financial Year.", style = MaterialTheme.typography.bodyMedium) }
            } else {
                items(manualTxs, key = { it.id }) { tx ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tx.payerName ?: "Manual Payment", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${ReceiptDomainLogic.formatDateDisplay(tx.transactionDateMillis)} • ${tx.paymentMethod} • ${tx.financialYear}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                ReceiptDomainLogic.formatCurrencyInr(tx.amount),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        } else if (catReceipts.isEmpty()) {
            item { Text("No receipts in ${category.name} yet.", style = MaterialTheme.typography.bodyMedium) }
        } else {
            val byEntity = catReceipts.groupBy { it.entityName ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME }.toSortedMap()
            byEntity.forEach { (entityName, list) ->
                item(key = "folder_ent_$entityName") {
                    Text(
                        text = "$entityName (${list.size}) • ${ReceiptDomainLogic.formatCurrencyInr(list.sumOf { it.extractedAmount ?: 0.0 })}",
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = KannadaFontFamily),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                items(list, key = { it.id }) { r ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenReview(r.id) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    r.extractedDonor?.ifBlank { null } ?: r.originalFilename,
                                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = KannadaFontFamily)
                                )
                                Text(
                                    "${ReceiptDomainLogic.formatDateDisplay(r.extractedDateMillis ?: r.uploadDateMillis)} • ${r.financialYear}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                ReceiptDomainLogic.formatCurrencyInr(r.extractedAmount),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFieldsEditorView(
    category: CategoryDoc,
    onBack: () -> Unit,
    onSave: (CategoryDoc) -> Unit
) {
    val fields = remember(category.id) {
        mutableStateListOf<CategoryFieldDef>().apply {
            addAll(category.fields.sortedBy { it.displayOrder })
        }
    }
    var showAddField by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("${category.name} Fields", style = MaterialTheme.typography.titleLarge)
                    Text("Customize fields extracted by OCR", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = {
                    fields.clear()
                    fields.addAll(ReceiptDomainLogic.templeFieldPreset())
                }) { Text("Temple Preset") }
                OutlinedButton(onClick = {
                    fields.clear()
                    fields.addAll(ReceiptDomainLogic.donationFieldPreset())
                }) { Text("Donation Preset") }
                OutlinedButton(onClick = {
                    fields.clear()
                    fields.addAll(ReceiptDomainLogic.generalFieldPreset())
                }) { Text("General Preset") }
                Button(onClick = { showAddField = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Field")
                }
            }
        }

        items(fields.indices.toList(), key = { idx -> "${fields[idx].fieldKey}_$idx" }) { idx ->
            val f = fields[idx]
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.fieldLabel, style = MaterialTheme.typography.titleSmall)
                            Text("key: ${f.fieldKey} • type: ${f.fieldType}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row {
                            IconButton(
                                onClick = {
                                    if (idx > 0) {
                                        val moved = fields.removeAt(idx)
                                        fields.add(idx - 1, moved)
                                    }
                                },
                                enabled = idx > 0
                            ) { Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(18.dp)) }
                            IconButton(
                                onClick = {
                                    if (idx < fields.lastIndex) {
                                        val moved = fields.removeAt(idx)
                                        fields.add(idx + 1, moved)
                                    }
                                },
                                enabled = idx < fields.lastIndex
                            ) { Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(18.dp)) }
                            IconButton(onClick = { fields.removeAt(idx) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete field", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = f.requiredFlag,
                            onCheckedChange = { fields[idx] = f.copy(requiredFlag = it) }
                        )
                        Text("Required", style = MaterialTheme.typography.labelSmall)
                        Spacer(modifier = Modifier.width(8.dp))
                        Checkbox(
                            checked = f.ocrEnabled,
                            onCheckedChange = { fields[idx] = f.copy(ocrEnabled = it) }
                        )
                        Text("OCR Extract", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        item {
            Button(
                onClick = {
                    val ordered = fields.mapIndexed { idx, f -> f.copy(displayOrder = idx + 1) }
                    onSave(category.copy(fields = ordered))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Save Schema (${fields.size} fields)")
            }
        }
    }

    if (showAddField) {
        var label by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("text") }
        AlertDialog(
            onDismissRequest = { showAddField = false },
            title = { Text("Add Schema Field") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Field Label (e.g. Nakshatra / 80G PAN)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("text", "currency", "date", "number").forEach { t ->
                            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val key = label.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").ifBlank { "field_${fields.size + 1}" }
                        fields.add(
                            CategoryFieldDef(
                                fieldKey = key,
                                fieldLabel = label.trim(),
                                fieldType = type,
                                requiredFlag = false,
                                ocrEnabled = true,
                                editableFlag = true,
                                displayOrder = fields.size + 1
                            )
                        )
                        showAddField = false
                    },
                    enabled = label.isNotBlank()
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddField = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun CategoryEditDialog(
    initial: CategoryDoc?,
    onDismiss: () -> Unit,
    onSave: (CategoryDoc) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var desc by remember { mutableStateOf(initial?.description ?: "") }
    var colorHex by remember { mutableStateOf(initial?.color ?: CategoryColorHexes.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New Category" else "Edit Category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Category Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Description (Optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryColorHexes.forEach { hex ->
                        Surface(
                            modifier = Modifier
                                .size(30.dp)
                                .clickable { colorHex = hex },
                            shape = CircleShape,
                            color = parseColorOrDefault(hex),
                            border = if (colorHex == hex) BorderStroke(2.5.dp, MaterialTheme.colorScheme.onSurface) else null
                        ) {}
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    val presetFields = initial?.fields?.takeIf { it.isNotEmpty() }
                        ?: ReceiptDomainLogic.presetForCategoryName(trimmed)
                    onSave(
                        (initial ?: CategoryDoc()).copy(
                            name = trimmed,
                            description = desc.trim().ifBlank { null },
                            color = colorHex,
                            fields = presetFields
                        )
                    )
                },
                enabled = name.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
