package com.example.travelcalc.ui

import android.content.res.AssetManager
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.Place
import kotlinx.coroutines.*
import java.io.DataInputStream
import kotlin.math.*

private fun projectedY(latitude: Double): Float {
    val angle = Math.toRadians(latitude.coerceIn(-85.0, 85.0))
    return -Math.toDegrees(ln(tan(PI / 4 + angle / 2))).toFloat()
}

private suspend fun outlines(assets: AssetManager): List<Path> = withContext(Dispatchers.Default) {
    DataInputStream(assets.open("geo/world.bin").buffered()).use { input ->
        List(input.readInt()) {
            Path().apply {
                repeat(input.readInt()) { index ->
                    val x = input.readFloat()
                    val y = projectedY(input.readFloat().toDouble())
                    if (index == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
        }
    }
}

private data class Pin(val city: Place, val point: Offset, val text: String)

@Composable
internal fun RouteMap(
    route: List<Place>,
    amounts: Map<Place, String>,
    selected: Place?,
    select: (Place) -> Unit,
) {
    val assets = LocalContext.current.assets
    val paths by produceState(emptyList<Path>(), assets) { value = outlines(assets) }
    val cities = (route + amounts.keys).distinctBy { it.id }
    val points = remember(cities) {
        val longitudes = cities.map { it.longitude.toFloat() }.sorted()
        val west = longitudes.indices.maxByOrNull { i ->
            (longitudes.getOrNull(i + 1) ?: (longitudes.first() + 360f)) - longitudes[i]
        }?.let { longitudes[(it + 1) % longitudes.size] } ?: -180f
        cities.associate { city ->
            val x = city.longitude.toFloat()
            city.id to Offset(if (x < west) x + 360f else x, projectedY(city.latitude))
        }
    }
    val land = MaterialTheme.colorScheme.secondaryContainer
    val sea = MaterialTheme.colorScheme.surface
    val border = MaterialTheme.colorScheme.outline
    val ink = MaterialTheme.colorScheme.primary
    val onInk = MaterialTheme.colorScheme.onPrimary
    var zoom by remember(points) { mutableFloatStateOf(1f) }
    var pan by remember(points) { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(300.dp).clip(MaterialTheme.shapes.large).background(sea)) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val minX = points.values.minOfOrNull { it.x } ?: -180f
        val maxX = points.values.maxOfOrNull { it.x } ?: 180f
        val minY = points.values.minOfOrNull { it.y } ?: -75f
        val maxY = points.values.maxOfOrNull { it.y } ?: 75f
        val factor = min(width * .67f / max(4f, maxX - minX), height * .60f / max(4f, maxY - minY)) * zoom
        val center = Offset(width / 2, height / 2)
        val origin = center + pan - Offset((minX + maxX) / 2, (minY + maxY) / 2) * factor
        fun project(city: Place) = origin + points.getValue(city.id) * factor
        val pins = cities.map { city ->
            Pin(city, project(city), listOfNotNull(city.city, amounts[city]).joinToString(" · "))
        }.sortedBy { it.city.id == selected?.id }
        val visible = remember { mutableListOf<Pair<Place, androidx.compose.ui.geometry.Rect>>() }
        Canvas(Modifier.fillMaxSize().testTag("routeMap")
            .pointerInput(points) {
                detectTransformGestures { focus, shift, scale, _ ->
                    val next = (zoom * scale).coerceIn(.6f, 60f)
                    pan = (pan + center - focus) * (next / zoom) + focus - center + shift
                    zoom = next
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    visible.lastOrNull { it.second.contains(tap) }?.let { select(it.first) }
                }
            }) {
            for (copy in -1..1) {
                val dx = origin.x + copy * 360f * factor
                if (dx - 180 * factor > width || dx + 180 * factor < 0f) continue
                withTransform({
                    translate(dx, origin.y)
                    scale(factor, factor, Offset.Zero)
                }) {
                    paths.forEach { path ->
                        val bounds = path.getBounds()
                        if (dx + bounds.right * factor >= 0 && dx + bounds.left * factor <= width &&
                            origin.y + bounds.bottom * factor >= 0 && origin.y + bounds.top * factor <= height) {
                            drawPath(path, land)
                            drawPath(path, border, style = androidx.compose.ui.graphics.drawscope.Stroke(.7.dp.toPx() / factor))
                        }
                    }
                }
            }
            route.zipWithNext().forEach { (start, end) ->
                drawLine(ink, project(start), project(end), 2.5.dp.toPx(), StrokeCap.Round)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 12.dp.toPx()
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }
            visible.clear()
            for ((city, point, text) in pins) {
                val active = city.id == selected?.id
                val fill = if (active) Color(0xFFFFB784) else ink
                drawCircle(sea, 8.dp.toPx(), point)
                drawCircle(fill, 6.dp.toPx(), point)
                val half = paint.measureText(text) / 2 + 8.dp.toPx()
                val x = point.x.coerceIn(min(half, width / 2), max(width - half, width / 2))
                val y = point.y - 23.dp.toPx()
                val box = androidx.compose.ui.geometry.Rect(x - half, y - 12.dp.toPx(), x + half, y + 12.dp.toPx())
                if (point.x !in 0f..width || point.y !in 0f..height) continue
                if (active || visible.none { it.second.overlaps(box) }) {
                    drawRoundRect(fill, box.topLeft, box.size, androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
                    paint.color = if (active) android.graphics.Color.BLACK else onInk.toArgb()
                    drawContext.canvas.nativeCanvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint)
                    visible.add(city to box)
                }
                visible.add(city to androidx.compose.ui.geometry.Rect(point, 11.dp.toPx()))
            }
        }
        Surface(Modifier.align(Alignment.BottomEnd).padding(6.dp), shape = MaterialTheme.shapes.medium) {
            Row {
                TextButton({ zoom = (zoom / 1.6f).coerceAtLeast(.6f); pan /= 1.6f }) { Text("−") }
                TextButton({ zoom = 1f; pan = Offset.Zero }) { Text("Весь путь") }
                TextButton({ zoom = (zoom * 1.6f).coerceAtMost(60f); pan *= 1.6f }) { Text("+") }
            }
        }
    }
}
