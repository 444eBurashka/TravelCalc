package com.example.travelcalc.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.travelcalc.ui.theme.TravelCalcTheme

private fun spectrum(value: Float) = Brush.horizontalGradient(
    (0..6).map { Color.hsv(it * 60f, 1f, value) }
)

private val presets = listOf(
    Color.White to "Белый", Color(0xFF66DAB2) to "Мятный",
    Color(0xFF79B6FF) to "Голубой", Color(0xFFFFB36B) to "Оранжевый",
    Color(0xFFDB9CF2) to "Сиреневый",
)

@Composable
internal fun ExpenseSwatch(color: Color?, checked: Boolean) {
    val shape = RoundedCornerShape(6.dp)
    val fill = if (color == null) Modifier.background(spectrum(1f), shape)
        else Modifier.background(color, shape)
    Box(Modifier.size(34.dp).then(fill).border(1.dp, Color.Black, shape), contentAlignment = Alignment.Center) {
        if (checked) {
            val ink = if (color != null && color.luminance() < .18f) Color.White else Color.Black
            Canvas(Modifier.size(20.dp)) {
                val joint = Offset(size.width * .38f, size.height * .76f)
                drawLine(ink, Offset(size.width * .1f, size.height * .48f), joint, 2.5.dp.toPx(), StrokeCap.Round)
                drawLine(ink, joint, Offset(size.width * .9f, size.height * .22f), 2.5.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun ExpenseColors(selected: Int, custom: Int?, choose: (Int) -> Unit, confirmCustom: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Text("Цветовая метка", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        val customSelected = selected == custom && presets.none { it.first.toArgb() == selected }
        presets.forEach { (color, name) ->
            val active = selected == color.toArgb()
            Box(
                Modifier.size(48.dp).semantics {
                    contentDescription = name
                    this.selected = active
                }.clickable { choose(color.toArgb()) },
                contentAlignment = Alignment.Center,
            ) { ExpenseSwatch(color, active) }
        }
        Box(
            Modifier.size(48.dp).semantics {
                contentDescription = "Свой цвет"
                this.selected = customSelected
            }.combinedClickable(
                onClick = { if (custom == null) open = true else choose(custom) },
                onLongClickLabel = "Открыть палитру",
                onLongClick = { open = true },
            ),
            contentAlignment = Alignment.Center,
        ) { ExpenseSwatch(custom?.let { Color(it) }, customSelected) }
    }
    Text("Удерживайте последний квадрат, чтобы настроить цвет.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (open) {
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                    ColorPicker(Color(custom ?: selected), onConfirm = {
                        confirmCustom(it.toArgb())
                        open = false
                    }, onCancel = { open = false })
                }
            }
        }
    }
}

@Composable
internal fun ColorPicker(color: Color, onConfirm: (Color) -> Unit, onCancel: () -> Unit) {
    val initial = remember(color) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }
    }
    var hue by rememberSaveable(color.toArgb()) { mutableFloatStateOf(initial[0]) }
    var saturation by rememberSaveable(color.toArgb()) { mutableFloatStateOf(initial[1]) }
    var brightness by rememberSaveable(color.toArgb()) { mutableFloatStateOf(initial[2]) }
    val current = Color.hsv(hue, saturation, brightness)
    val hex = "#%06X".format(current.toArgb() and 0xFFFFFF)
    Column(
        Modifier.widthIn(max = 540.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).background(current, RoundedCornerShape(14.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)))
            Column {
                Heading("Свой цвет")
                Text(hex)
            }
        }
        Text("Яркость · ${(brightness * 100).toInt()} %")
        Slider(value = brightness, onValueChange = { brightness = it })
        Canvas(
            Modifier.fillMaxWidth().heightIn(max = 340.dp).aspectRatio(1.25f)
                .semantics { contentDescription = "Палитра"; stateDescription = hex }
                .pointerInput(Unit) {
                    fun pick(point: Offset) {
                        hue = (point.x / size.width).coerceIn(0f, 1f) * 360f
                        saturation = (point.y / size.height).coerceIn(0f, 1f)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        pick(down.position)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            pick(change.position)
                            change.consume()
                        }
                    }
                },
        ) {
            drawRect(spectrum(brightness))
            val gray = Color.hsv(0f, 0f, brightness)
            drawRect(Brush.verticalGradient(listOf(gray, gray.copy(alpha = 0f))))
            val target = Offset(size.width * hue / 360f, size.height * saturation)
            drawCircle(Color.Black, 13.dp.toPx(), target)
            drawCircle(Color.White, 11.dp.toPx(), target)
            drawCircle(current, 8.dp.toPx(), target)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onCancel) { Text("Отмена") }
            Button(onClick = { onConfirm(current) }) { Text("Готово") }
        }
    }
}

@Preview(widthDp = 360, showBackground = true)
@Composable
private fun ColorPickerPreview() {
    TravelCalcTheme { ColorPicker(Color(0xFF0BA28C), {}, {}) }
}
