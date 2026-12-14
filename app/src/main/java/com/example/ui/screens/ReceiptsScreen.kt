package com.example.ui.screens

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
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TempleHindu
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CategoryDoc
import com.example.data.model.EntityGroupDoc
import com.example.data.model.ReceiptDoc
import com.example.domain.ReceiptDomainLogic
import com.example.ui.theme.KannadaFontFamily
import com.example.ui.theme.WarningAmber

@Composable
fun ReceiptsScreen(
    receipts: List<ReceiptDoc>,
    categories: List<CategoryDoc>,
    entityGroups: List<EntityGroupDoc>,
    onOpenReview: (String) -> Unit,
    onEditEntityQuick: (ReceiptDoc, String, String?) -> Unit,
    onAssignCategory: (ReceiptDoc, CategoryDoc) -> Unit,
    onDeleteReceipt: (String) -> Unit,
    onExportPdf: (List<ReceiptDoc>, Boolean) -> Unit,
    onExportExcel: (List<ReceiptDoc>) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFy by remember { mutableStateOf("ALL") }
    var selectedCategoryName by remember { mutableStateOf("ALL") }
    var hierarchyView by remember { mutableStateOf(true) }
    val selectedIds = remember { mutableStateMapOf<String, Boolean>() }
    val collapsedKeys = remember { mutableStateMapOf<String, Boolean>() }

    var entityEditTarget by remember { mutableStateOf<ReceiptDoc?>(null) }
    var deleteTarget by remember { mutableStateOf<ReceiptDoc?>(null) }

    val availableFys = remember(receipts) {
        receipts.map { it.financialYear }.filter { it.isNotBlank() }.distinct().sortedDescending()
    }

    val filtered = remember(receipts, searchQuery, selectedFy, selectedCategoryName) {
        val q = searchQuery.trim().lowercase()
        receipts.filter { r ->
            (selectedFy == "ALL" || r.financialYear == selectedFy) &&
                (selectedCategoryName == "ALL" || (r.categoryName ?: "Uncategorized") == selectedCategoryName) &&
                (q.isEmpty() ||
                    r.originalFilename.lowercase().contains(q) ||
                    r.entityName.orEmpty().lowercase().contains(q) ||
                    r.extractedDonor.orEmpty().lowercase().contains(q) ||
                    r.extractedReceiptNumber.orEmpty().lowercase().contains(q) ||
                    r.rawText.orEmpty().lowercase().contains(q))
        }
    }

    val selectedReceipts = remember(filtered, selectedIds.toMap()) {
        val ids = selectedIds.filterValues { it }.keys
        if (ids.isEmpty()) filtered else filtered.filter { it.id in ids }
    }

    val entityLookup = remember(entityGroups) { entityGroups.associateBy { it.id } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("receipts_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Search + View Toggle
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search receipts...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("receipts_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = hierarchyView,
                        onClick = { hierarchyView = true },
                        leadingIcon = { Icon(Icons.Filled.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("FY Hierarchy") }
                    )
                    FilterChip(
                        selected = !hierarchyView,
                        onClick = { hierarchyView = false },
                        leadingIcon = { Icon(Icons.Filled.ViewList, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Flat List") }
                    )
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

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedCategoryName == "ALL",
                        onClick = { selectedCategoryName = "ALL" },
                        label = { Text("All Categories") }
                    )
                    categories
                        .filter { it.name != ReceiptDomainLogic.ADDED_TRANSACTIONS_CATEGORY }
                        .forEach { cat ->
                            FilterChip(
                                selected = selectedCategoryName == cat.name,
                                onClick = { selectedCategoryName = cat.name },
                                label = { Text(cat.name) }
                            )
                        }
                }
            }
        }

        // Batch Selection & Export Strip
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val checkedCount = selectedIds.count { it.value }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (checkedCount > 0) "$checkedCount selected • ${ReceiptDomainLogic.formatCurrencyInr(selectedReceipts.sumOf { it.extractedAmount ?: 0.0 })}"
                            else "${filtered.size} receipts • ${ReceiptDomainLogic.formatCurrencyInr(filtered.sumOf { it.extractedAmount ?: 0.0 })}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (checkedCount > 0) {
                            TextButton(onClick = { selectedIds.clear() }) { Text("Clear") }
                        } else if (filtered.isNotEmpty()) {
                            TextButton(onClick = { filtered.forEach { selectedIds[it.id] = true } }) { Text("Select All") }
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onExportPdf(selectedReceipts, false) },
                            enabled = selectedReceipts.isNotEmpty(),
                            modifier = Modifier.testTag("receipts_export_pdf")
                        ) {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Consolidated PDF")
                        }
                        OutlinedButton(
                            onClick = { onExportPdf(selectedReceipts, true) },
                            enabled = selectedReceipts.isNotEmpty()
                        ) {
                            Icon(Icons.Filled.TempleHindu, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Temple PDF")
                        }
                        OutlinedButton(
                            onClick = { onExportExcel(selectedReceipts) },
                            enabled = selectedReceipts.isNotEmpty(),
                            modifier = Modifier.testTag("receipts_export_excel")
                        ) {
                            Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Excel (.xlsx)")
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "No receipts match the active filters. Upload receipts from the Upload tab to get started.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else if (!hierarchyView) {
            items(filtered, key = { it.id }) { receipt ->
                ReceiptRowCard(
                    receipt = receipt,
                    checked = selectedIds[receipt.id] == true,
                    onToggleCheck = { selectedIds[receipt.id] = !(selectedIds[receipt.id] == true) },
                    onOpenReview = { onOpenReview(receipt.id) },
                    onEditEntity = { entityEditTarget = receipt },
                    onDelete = { deleteTarget = receipt }
                )
            }
        } else {
            // Hierarchical Organization: Financial Year -> Category -> Entity Group
            val byFy = filtered.groupBy { it.financialYear.ifBlank { ReceiptDomainLogic.currentFinancialYear() } }
                .toSortedMap(compareByDescending { it })

            byFy.forEach { (fy, fyList) ->
                val fyKey = "fy_$fy"
                val fyCollapsed = collapsedKeys[fyKey] == true
                item(key = fyKey) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { collapsedKeys[fyKey] = !fyCollapsed }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = fy,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "${fyList.size} receipts • ${ReceiptDomainLogic.formatCurrencyInr(fyList.sumOf { it.extractedAmount ?: 0.0 })}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Icon(
                                imageVector = if (fyCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                contentDescription = "Toggle FY section"
                            )
                        }
                    }
                }

                if (!fyCollapsed) {
                    val byCat = fyList.groupBy { it.categoryName ?: "Uncategorized" }.toSortedMap()
                    byCat.forEach { (catName, catList) ->
                        val catKey = "${fyKey}_$catName"
                        item(key = catKey) {
                            Text(
                                text = "$catName (${catList.size}) • ${ReceiptDomainLogic.formatCurrencyInr(catList.sumOf { it.extractedAmount ?: 0.0 })}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                            )
                        }

                        val byEntity = catList.groupBy { it.entityName ?: ReceiptDomainLogic.UNKNOWN_ENTITY_NAME }.toSortedMap()
                        byEntity.forEach { (entityName, entityList) ->
                            val isUnknown = entityList.any { it.entityMissing } || entityName == ReceiptDomainLogic.UNKNOWN_ENTITY_NAME
                            val entityKey = "${catKey}_$entityName"
                            val entCollapsed = collapsedKeys[entityKey] == true
                            val addr = entityList.firstNotNullOfOrNull { it.entityGroupId?.let { id -> entityLookup[id]?.address } }

                            item(key = entityKey) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isUnknown) WarningAmber else MaterialTheme.colorScheme.outline
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { collapsedKeys[entityKey] = !entCollapsed },
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    if (isUnknown) {
                                                        Icon(
                                                            Icons.Filled.Warning,
                                                            contentDescription = "Unknown Entity",
                                                            tint = WarningAmber,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = entityName,
                                                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = KannadaFontFamily),
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (!addr.isNullOrBlank()) {
                                                    Text(
                                                        text = addr,
                                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = KannadaFontFamily),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Text(
                                                    text = "${entityList.size} receipt${if (entityList.size > 1) "s" else ""} • ${ReceiptDomainLogic.formatCurrencyInr(entityList.sumOf { it.extractedAmount ?: 0.0 })}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.secondary
                                                )
                                            }
                                            Icon(
                                                imageVector = if (entCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                                contentDescription = "Toggle entity group"
                                            )
                                        }

                                        if (!entCollapsed) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                entityList.forEach { r ->
                                                    ReceiptRowCard(
                                                        receipt = r,
                                                        checked = selectedIds[r.id] == true,
                                                        onToggleCheck = { selectedIds[r.id] = !(selectedIds[r.id] == true) },
                                                        onOpenReview = { onOpenReview(r.id) },
                                                        onEditEntity = { entityEditTarget = r },
                                                        onDelete = { deleteTarget = r }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (entityEditTarget != null) {
        val target = entityEditTarget!!
        var nameInput by remember(target.id) {
            mutableStateOf(
                if (target.entityMissing) "" else target.entityName.orEmpty()
            )
        }
        var addrInput by remember(target.id) {
            mutableStateOf(target.entityGroupId?.let { entityLookup[it]?.address }.orEmpty())
        }
        AlertDialog(
            onDismissRequest = { entityEditTarget = null },
            title = { Text("Edit Entity Group") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Assign or correct the Temple, Merchant, or Organization name (supports Kannada & English).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Entity Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = addrInput,
                        onValueChange = { addrInput = it },
                        label = { Text("Address / PIN Code (Optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditEntityQuick(target, nameInput.trim(), addrInput.trim().ifBlank { null })
                        entityEditTarget = null
                    },
                    enabled = nameInput.isNotBlank()
                ) { Text("Save Entity") }
            },
            dismissButton = {
                TextButton(onClick = { entityEditTarget = null }) { Text("Cancel") }
            }
        )
    }

    if (deleteTarget != null) {
        val target = deleteTarget!!
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete Receipt?") },
            text = { Text("Delete \"${target.originalFilename}\" and its linked transaction? This cannot be undone.") },
            confirmButton = {
                Button(onClick = {
                    onDeleteReceipt(target.id)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ReceiptRowCard(
    receipt: ReceiptDoc,
    checked: Boolean,
    onToggleCheck: () -> Unit,
    onOpenReview: () -> Unit,
    onEditEntity: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenReview() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = checked, onCheckedChange = { onToggleCheck() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = receipt.extractedDonor?.ifBlank { null }
                        ?: receipt.extractedReceiptNumber?.let { "Receipt #$it" }
                        ?: receipt.originalFilename,
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = KannadaFontFamily),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${ReceiptDomainLogic.formatDateDisplay(receipt.extractedDateMillis ?: receipt.uploadDateMillis)} • ${receipt.extractedPaymentMethod ?: "Cash"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (receipt.warnings.isNotEmpty()) {
                    Text(
                        text = receipt.warnings.first(),
                        style = MaterialTheme.typography.labelSmall,
                        color = WarningAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = ReceiptDomainLogic.formatCurrencyInr(receipt.extractedAmount),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Row {
                    IconButton(onClick = onEditEntity, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit entity", modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete receipt",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}
