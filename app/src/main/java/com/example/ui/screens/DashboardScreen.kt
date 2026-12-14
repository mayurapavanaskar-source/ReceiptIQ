package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CategoryDoc
import com.example.data.model.ReceiptDoc
import com.example.data.model.TransactionDoc
import com.example.domain.ReceiptDomainLogic
import com.example.ui.components.CategoryDistributionCard
import com.example.ui.components.MonthlyExpenseBarChartCard
import com.example.ui.components.OcrStatsRingCard
import com.example.ui.components.PaymentTrendsCard
import com.example.ui.theme.ReceiptGold
import com.example.ui.theme.SuccessOlive
import com.example.ui.theme.WarningAmber

@Composable
fun DashboardScreen(
    receipts: List<ReceiptDoc>,
    transactions: List<TransactionDoc>,
    categories: List<CategoryDoc>,
    onNavigateUpload: () -> Unit,
    onExportPdf: (List<ReceiptDoc>) -> Unit,
    onExportExcel: (List<ReceiptDoc>) -> Unit,
    onSaveTransaction: (TransactionDoc) -> Unit,
    onDeleteTransaction: (String) -> Unit
) {
    val financialYears = remember(receipts, transactions) {
        (receipts.map { it.financialYear } + transactions.map { it.financialYear })
            .filter { it.isNotBlank() }
            .distinct()
            .sortedDescending()
    }
    var selectedFy by remember { mutableStateOf("ALL") }
    var editingTx by remember { mutableStateOf<TransactionDoc?>(null) }
    var showAddTxDialog by remember { mutableStateOf(false) }

    val fyReceipts = remember(receipts, selectedFy) {
        if (selectedFy == "ALL") receipts else receipts.filter { it.financialYear == selectedFy }
    }
    val fyTransactions = remember(transactions, selectedFy) {
        if (selectedFy == "ALL") transactions else transactions.filter { it.financialYear == selectedFy }
    }

    val totalAmount = remember(fyTransactions, fyReceipts) {
        if (fyTransactions.isNotEmpty()) fyTransactions.sumOf { it.amount }
        else fyReceipts.sumOf { it.extractedAmount ?: 0.0 }
    }
    val successOcrCount = remember(fyReceipts) {
        fyReceipts.count { it.extractionStatus == "success" }
    }
    val pendingReviewCount = remember(fyReceipts) {
        fyReceipts.count { it.entityMissing || it.extractionStatus == "partial" || it.warnings.isNotEmpty() }
    }
    val ocrRate = if (fyReceipts.isEmpty()) 0 else (successOcrCount * 100) / fyReceipts.size

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("dashboard_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Financial Year strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedFy == "ALL",
                    onClick = { selectedFy = "ALL" },
                    label = { Text("All Financial Years") }
                )
                financialYears.forEach { fy ->
                    FilterChip(
                        selected = selectedFy == fy,
                        onClick = { selectedFy = fy },
                        label = { Text(fy) }
                    )
                }
            }
        }

        // 4 KPI Cards (2x2 grid)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiCard(
                        title = "Total Receipts",
                        value = fyReceipts.size.toString(),
                        subtitle = "${fyReceipts.mapNotNull { it.entityName }.distinct().size} entities",
                        icon = Icons.Filled.ReceiptLong,
                        accent = ReceiptGold,
                        modifier = Modifier.weight(1f)
                    )
                    KpiCard(
                        title = "Total Amount",
                        value = ReceiptDomainLogic.formatCurrencyInr(totalAmount),
                        subtitle = "${fyTransactions.size} transactions",
                        icon = Icons.Filled.CurrencyRupee,
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiCard(
                        title = "OCR Success",
                        value = "$successOcrCount ($ocrRate%)",
                        subtitle = "Kannada + English",
                        icon = Icons.Filled.CheckCircle,
                        accent = SuccessOlive,
                        modifier = Modifier.weight(1f)
                    )
                    KpiCard(
                        title = "Pending Review",
                        value = pendingReviewCount.toString(),
                        subtitle = "Warnings / Unknown",
                        icon = Icons.Filled.Warning,
                        accent = WarningAmber,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Quick Action Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onNavigateUpload,
                    modifier = Modifier.testTag("dashboard_scan_button")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Scan Receipts")
                }
                OutlinedButton(
                    onClick = { showAddTxDialog = true },
                    modifier = Modifier.testTag("add_manual_transaction_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Transaction")
                }
                OutlinedButton(
                    onClick = { onExportPdf(fyReceipts) },
                    enabled = fyReceipts.isNotEmpty(),
                    modifier = Modifier.testTag("dashboard_export_pdf")
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("PDF Report")
                }
                OutlinedButton(
                    onClick = { onExportExcel(fyReceipts) },
                    enabled = fyReceipts.isNotEmpty(),
                    modifier = Modifier.testTag("dashboard_export_excel")
                ) {
                    Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Excel .xlsx")
                }
            }
        }

        // 4 Analytics Charts
        item { MonthlyExpenseBarChartCard(transactions = fyTransactions) }
        item { OcrStatsRingCard(receipts = fyReceipts) }
        item { PaymentTrendsCard(transactions = fyTransactions) }
        item { CategoryDistributionCard(transactions = fyTransactions) }

        // Manual & Synced Transactions Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Recent Transactions",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Receipt-linked and manually added records",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { showAddTxDialog = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Manual Entry")
                }
            }
        }

        if (fyTransactions.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "No transactions in this period yet. Upload receipts or tap 'Manual Entry' to record payments.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(fyTransactions.take(25), key = { it.id }) { tx ->
                TransactionRowCard(
                    tx = tx,
                    onEdit = { editingTx = tx },
                    onDelete = { onDeleteTransaction(tx.id) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (showAddTxDialog || editingTx != null) {
        ManualTransactionDialog(
            initial = editingTx,
            categories = categories,
            onDismiss = {
                showAddTxDialog = false
                editingTx = null
            },
            onSave = { tx ->
                onSaveTransaction(tx)
                showAddTxDialog = false
                editingTx = null
            }
        )
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TransactionRowCard(
    tx: TransactionDoc,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = tx.payerName?.ifBlank { null } ?: tx.categoryName ?: "Payment",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (tx.duplicateFlag) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Duplicate?",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${ReceiptDomainLogic.formatDateDisplay(tx.transactionDateMillis)} • ${tx.paymentMethod} • ${tx.categoryName ?: ReceiptDomainLogic.ADDED_TRANSACTIONS_CATEGORY}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = ReceiptDomainLogic.formatCurrencyInr(tx.amount),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit transaction", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete transaction",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ManualTransactionDialog(
    initial: TransactionDoc?,
    categories: List<CategoryDoc>,
    onDismiss: () -> Unit,
    onSave: (TransactionDoc) -> Unit
) {
    val defaultAddedCat = categories.firstOrNull { it.name == ReceiptDomainLogic.ADDED_TRANSACTIONS_CATEGORY }
    var payerName by remember { mutableStateOf(initial?.payerName ?: "") }
    var amountText by remember { mutableStateOf(initial?.amount?.toString() ?: "") }
    var dateText by remember {
        mutableStateOf(
            ReceiptDomainLogic.formatIsoDate(initial?.transactionDateMillis ?: System.currentTimeMillis())
        )
    }
    var paymentMethod by remember { mutableStateOf(initial?.paymentMethod ?: "UPI") }
    var referenceNo by remember { mutableStateOf(initial?.referenceNumber ?: "") }
    var selectedCategory by remember {
        mutableStateOf(
            categories.firstOrNull { it.id == initial?.categoryId } ?: defaultAddedCat ?: categories.firstOrNull()
        )
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    val methods = listOf("UPI", "Cash", "Card", "Bank Transfer", "Cheque")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Manual Transaction" else "Edit Transaction") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = payerName,
                    onValueChange = { payerName = it },
                    label = { Text("Payer / Merchant / Donor") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    methods.forEach { method ->
                        FilterChip(
                            selected = paymentMethod == method,
                            onClick = { paymentMethod = method },
                            label = { Text(method) }
                        )
                    }
                }
                if (categories.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory?.id == cat.id,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat.name) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = referenceNo,
                    onValueChange = { referenceNo = it },
                    label = { Text("Reference / Transaction ID (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.trim().toDoubleOrNull()
                    if (amt == null || amt <= 0.0) {
                        validationError = "Please enter a valid positive amount."
                        return@Button
                    }
                    val parsedDate = ReceiptDomainLogic.parseDateToMillis(dateText)
                        ?: System.currentTimeMillis()
                    onSave(
                        (initial ?: TransactionDoc()).copy(
                            payerName = payerName.trim().ifBlank { null },
                            amount = amt,
                            transactionDateMillis = parsedDate,
                            financialYear = ReceiptDomainLogic.indianFinancialYearLabel(parsedDate),
                            paymentMethod = paymentMethod,
                            referenceNumber = referenceNo.trim().ifBlank { null },
                            transactionIdRef = referenceNo.trim().ifBlank { null },
                            categoryId = selectedCategory?.id,
                            categoryName = selectedCategory?.name ?: ReceiptDomainLogic.ADDED_TRANSACTIONS_CATEGORY
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
