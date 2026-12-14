package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ReceiptDoc
import com.example.data.model.TransactionDoc
import com.example.domain.ReceiptDomainLogic
import com.example.ui.theme.ErrorTerracotta
import com.example.ui.theme.ReceiptGold
import com.example.ui.theme.SuccessOlive
import com.example.ui.theme.WarmBronze
import com.example.ui.theme.WarningAmber

private val ChartPalette = listOf(
    Color(0xFFC0A24A),
    Color(0xFF8C7350),
    Color(0xFF5E7C6B),
    Color(0xFFB07D4F),
    Color(0xFF5A6E82),
    Color(0xFFA36243),
    Color(0xFF6E5A3E)
)

@Composable
fun MonthlyExpenseBarChartCard(
    transactions: List<TransactionDoc>,
    modifier: Modifier = Modifier
) {
    val monthlyTotals = transactions
        .groupBy { ReceiptDomainLogic.formatMonthKey(it.transactionDateMillis) }
        .entries
        .map { it.key to it.value.sumOf { t -> t.amount } }
        .takeLast(6)

    AnalyticsCard(title = "Monthly Expenses", subtitle = "Last ${monthlyTotals.size.coerceAtLeast(1)} active months", modifier = modifier) {
        if (monthlyTotals.isEmpty()) {
            EmptyChartNote("Scan receipts or add transactions to see monthly trends.")
        } else {
            val maxVal = monthlyTotals.maxOf { it.second }.coerceAtLeast(1.0)
            val barColor = MaterialTheme.colorScheme.primary
            val trackColor = MaterialTheme.colorScheme.outlineVariant

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
            ) {
                val count = monthlyTotals.size
                val slotWidth = size.width / count
                val barWidth = (slotWidth * 0.52f).coerceAtMost(48f)
                val maxBarH = size.height - 16f

                monthlyTotals.forEachIndexed { idx, (_, amount) ->
                    val ratio = (amount / maxVal).toFloat().coerceIn(0.06f, 1f)
                    val barH = maxBarH * ratio
                    val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                    // Track
                    drawRoundRect(
                        color = trackColor.copy(alpha = 0.45f),
                        topLeft = Offset(left, 8f),
                        size = Size(barWidth, maxBarH),
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                    // Filled bar
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(left, size.height - barH - 4f),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                monthlyTotals.forEach { (month, amt) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = month,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "₹${amt.toLong()}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OcrStatsRingCard(
    receipts: List<ReceiptDoc>,
    modifier: Modifier = Modifier
) {
    val total = receipts.size
    val success = receipts.count { it.extractionStatus == "success" }
    val partial = receipts.count { it.extractionStatus == "partial" }
    val failed = receipts.count { it.extractionStatus == "failed" || it.processingStatus == "failed" }
    val rate = if (total == 0) 0 else ((success * 100) / total)

    AnalyticsCard(title = "OCR Processing Statistics", subtitle = "$total scanned documents", modifier = modifier) {
        if (total == 0) {
            EmptyChartNote("No scanned receipts yet.")
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(modifier = Modifier.size(110.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.size(104.dp)) {
                        val stroke = Stroke(width = 18f, cap = StrokeCap.Butt)
                        val slices = listOf(
                            success.toFloat() to SuccessOlive,
                            partial.toFloat() to WarningAmber,
                            failed.toFloat() to ErrorTerracotta
                        )
                        var startAngle = -90f
                        slices.forEach { (count, color) ->
                            if (count > 0f) {
                                val sweep = (count / total.toFloat()) * 360f
                                drawArc(
                                    color = color,
                                    startAngle = startAngle,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    style = stroke
                                )
                                startAngle += sweep
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "$rate%",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Clean",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LegendStatRow("Success", success, SuccessOlive)
                    LegendStatRow("Needs Review", partial, WarningAmber)
                    LegendStatRow("Failed", failed, ErrorTerracotta)
                }
            }
        }
    }
}

@Composable
fun PaymentTrendsCard(
    transactions: List<TransactionDoc>,
    modifier: Modifier = Modifier
) {
    val ordered = transactions.sortedBy { it.transactionDateMillis }.takeLast(12)
    val byMethod = transactions
        .groupBy { it.paymentMethod.ifBlank { "Cash" } }
        .mapValues { (_, list) -> list.sumOf { it.amount } }
        .entries
        .sortedByDescending { it.value }
        .take(4)
    val totalAmt = transactions.sumOf { it.amount }.coerceAtLeast(1.0)

    AnalyticsCard(title = "Payment Trends & Methods", subtitle = "${transactions.size} transactions", modifier = modifier) {
        if (ordered.isEmpty()) {
            EmptyChartNote("Payment line trends will appear after your first transaction.")
        } else {
            val lineColor = ReceiptGold
            val dotColor = WarmBronze
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
            ) {
                val maxAmt = ordered.maxOf { it.amount }.coerceAtLeast(1.0)
                val stepX = if (ordered.size > 1) size.width / (ordered.size - 1) else size.width / 2f
                val path = Path()
                ordered.forEachIndexed { idx, tx ->
                    val x = if (ordered.size > 1) idx * stepX else size.width / 2f
                    val y = size.height - ((tx.amount / maxAmt).toFloat() * (size.height - 20f)) - 10f
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = lineColor, style = Stroke(width = 5f, cap = StrokeCap.Round))
                ordered.forEachIndexed { idx, tx ->
                    val x = if (ordered.size > 1) idx * stepX else size.width / 2f
                    val y = size.height - ((tx.amount / maxAmt).toFloat() * (size.height - 20f)) - 10f
                    drawCircle(color = dotColor, radius = 6f, center = Offset(x, y))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            byMethod.forEach { (method, amt) ->
                val frac = (amt / totalAmt).toFloat().coerceIn(0f, 1f)
                Column(modifier = Modifier.padding(vertical = 3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(method, style = MaterialTheme.typography.labelMedium)
                        Text(
                            ReceiptDomainLogic.formatCurrencyInr(amt),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun CategoryDistributionCard(
    transactions: List<TransactionDoc>,
    modifier: Modifier = Modifier
) {
    val grouped = transactions
        .groupBy { it.categoryName?.ifBlank { "Uncategorized" } ?: "Uncategorized" }
        .mapValues { (_, list) -> list.sumOf { it.amount } }
        .entries
        .sortedByDescending { it.value }
        .take(6)
    val grandTotal = grouped.sumOf { it.value }.coerceAtLeast(1.0)

    AnalyticsCard(title = "Category Distribution", subtitle = "Spend share across categories", modifier = modifier) {
        if (grouped.isEmpty()) {
            EmptyChartNote("Categorize receipts to view spend distribution.")
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Canvas(modifier = Modifier.size(104.dp)) {
                    val stroke = Stroke(width = 20f, cap = StrokeCap.Butt)
                    var startAngle = -90f
                    grouped.forEachIndexed { idx, (_, amt) ->
                        val sweep = ((amt / grandTotal) * 360.0).toFloat()
                        drawArc(
                            color = ChartPalette[idx % ChartPalette.size],
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            style = stroke
                        )
                        startAngle += sweep
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    grouped.forEachIndexed { idx, (name, amt) ->
                        val pct = ((amt / grandTotal) * 100).toInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(ChartPalette[idx % ChartPalette.size])
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun LegendStatRow(label: String, count: Int, dotColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun EmptyChartNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp)
    )
}
