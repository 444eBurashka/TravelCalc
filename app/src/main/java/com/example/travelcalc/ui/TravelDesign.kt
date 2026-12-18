package com.example.travelcalc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.*
import com.example.travelcalc.ui.theme.*
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

internal fun BigDecimal.formatted(code: String): String {
    val number = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
        maximumFractionDigits = scale().coerceIn(0, 12)
    }
    val unit = when (code) {
        "RUB" -> "₽"
        "EUR" -> "€"
        "USD" -> "$"
        else -> code
    }
    return "${number.format(this)} $unit"
}

@Composable
internal fun Panorama(title: String, subtitle: String) {
    val appearance = LocalAppearance.current
    val palette = appearance.palette
    Surface(shape = MaterialTheme.shapes.large, color = palette.sky, contentColor = Color.White) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 22.dp, top = 22.dp, end = 22.dp)) {
                Text(subtitle, style = MaterialTheme.typography.labelLarge, color = palette.soft)
                Text(title, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 5.dp))
            }
            if (!appearance.landscape) Spacer(Modifier.height(22.dp))
            else Canvas(Modifier.fillMaxWidth().height(100.dp)) {
                // Three ridgelines and a reflected sun, drawn in a 360 × 100 viewport.
                val width = size.width
                val height = size.height
                drawCircle(Apricot, 24.dp.toPx(), Offset(width * .76f, height * .38f))
                scale(width / 360f, height / 100f, Offset.Zero) {
                    fun ridge(color: Color, vararg points: Float) {
                        val path = Path().apply {
                            moveTo(0f, 100f)
                            for (i in points.indices step 2) lineTo(points[i], points[i + 1])
                            lineTo(360f, 100f)
                            close()
                        }
                        drawPath(path, color)
                    }
                    ridge(lerp(palette.strong, palette.soft, .4f), 0f,44f, 64f,12f, 98f,36f, 122f,26f, 176f,54f,
                        208f,32f, 224f,38f, 242f,28f, 280f,54f, 320f,25f, 360f,46f)
                    ridge(palette.strong, 0f,26f, 72f,56f, 115f,40f, 162f,62f, 226f,47f,
                        272f,65f, 322f,36f, 360f,22f)
                    drawRect(lerp(palette.strong, palette.soft, .7f), Offset(0f, 62f), androidx.compose.ui.geometry.Size(360f, 38f))
                    for (i in 0..5) {
                        val y = 65f + i * 5f
                        val half = 17f - i * 2f
                        drawLine(Apricot, Offset(274f - half, y), Offset(274f + half, y), 1.5f)
                    }
                    ridge(lerp(palette.strong, palette.sky, .55f), 0f,44f, 48f,58f, 80f,62f, 136f,80f, 40f,90f, 0f,100f)
                    drawPath(Path().apply {
                        moveTo(360f, 52f)
                        lineTo(335f, 59f)
                        lineTo(308f, 74f)
                        lineTo(360f, 79f)
                        close()
                    }, lerp(palette.strong, palette.sky, .55f))
                    drawPath(Path().apply {
                        moveTo(194f, 76f)
                        lineTo(207f, 53f)
                        lineTo(207f, 76f)
                        close()
                    }, Color.White)
                    drawLine(Ink, Offset(192f, 79f), Offset(213f, 79f), 3f, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
internal fun TravelIcon(page: String) {
    val tint = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            val stroke = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val path = Path()
            when (page) {
                "trip" -> {
                    drawRoundRect(tint, Offset(3f, 7f), androidx.compose.ui.geometry.Size(18f, 14f),
                        androidx.compose.ui.geometry.CornerRadius(3f), style = stroke)
                    path.moveTo(9f, 7f)
                    path.lineTo(9f, 3f)
                    path.lineTo(15f, 3f)
                    path.lineTo(15f, 7f)
                    for (x in listOf(8f, 16f)) {
                        path.moveTo(x, 11f)
                        path.lineTo(x, 17f)
                    }
                }
                "map" -> {
                    path.moveTo(2f, 6f)
                    path.lineTo(9f, 3f)
                    path.lineTo(15f, 6f)
                    path.lineTo(22f, 3f)
                    path.lineTo(22f, 18f)
                    path.lineTo(15f, 21f)
                    path.lineTo(9f, 18f)
                    path.lineTo(2f, 21f)
                    path.close()
                    path.moveTo(9f, 3f)
                    path.lineTo(9f, 18f)
                    path.moveTo(15f, 6f)
                    path.lineTo(15f, 21f)
                }
                "budget" -> {
                    for ((x, y) in listOf(5f to 14f, 12f to 5f, 19f to 9f)) {
                        drawLine(tint, Offset(x, y), Offset(x, 20f), 4f, StrokeCap.Round)
                    }
                }
                "balance" -> {
                    path.moveTo(3f, 8f)
                    path.lineTo(20f, 8f)
                    path.lineTo(16f, 4f)
                    path.moveTo(21f, 16f)
                    path.lineTo(4f, 16f)
                    path.lineTo(8f, 20f)
                }
            }
            drawPath(path, tint, style = stroke)
        }
    }
}

@Composable
internal fun Initial(name: String) {
    Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun LedgerRow(
    title: String,
    caption: String,
    amount: String,
    label: Color? = null,
    reviewed: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val body: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (label == null) Initial(title)
            else ExpenseSwatch(label, reviewed)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(caption, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                if (amount.length > 13) Text(amount, fontWeight = FontWeight.Bold)
            }
            if (amount.length <= 13) Text(amount, fontWeight = FontWeight.Bold)
        }
    }
    if (onClick == null) Surface(shape = MaterialTheme.shapes.medium, content = body)
    else Surface(
        onClick = onClick,
        color = if (reviewed) reviewedBackground() else MaterialTheme.colorScheme.surface,
        contentColor = if (reviewed) reviewedText() else MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
        content = body,
    )
}

@Composable
internal fun TripTile(trip: Trip, open: () -> Unit) {
    val total = remember(trip) { BudgetCalculator.totals(BudgetCalculator.rows(trip)) }
    val amount = if (total.missingRateCount > 0) "Нужен курс"
        else total.actual.formatted(trip.settlementCurrency.currencyCode)
    LedgerRow(trip.name.ifBlank { "Без названия" },
        "Участников: ${trip.participants.size} · Трат: ${trip.expenses.size}", amount, onClick = open)
}

@Preview(widthDp = 360)
@Composable
private fun PanoramaPreview() {
    TravelCalcTheme { Panorama("84 560 ₽", "Балканы · Потрачено") }
}
