package com.example.travelcalc.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.example.travelcalc.domain.Participant
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.*
import java.io.File
import java.math.BigDecimal

private data class ReceiptLine(val name: String, val price: String, val people: Set<String>)
private data class Scan(val text: String, val total: String, val lines: List<ReceiptLine>)

private suspend fun scanReceipt(context: Context, uri: Uri, everyone: Set<String>): Scan =
    withContext(Dispatchers.IO) { recognize(context, uri, everyone) }

private fun recognize(context: Context, uri: Uri, everyone: Set<String>): Scan {
    val resolver = context.contentResolver
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth > 0 && options.outHeight > 0)
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 3000) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    options.inJustDecodeBounds = false
    val source = requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
    val degrees = resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
    val bitmap = if (degrees == 0) source else Bitmap.createBitmap(source, 0, 0, source.width, source.height,
        Matrix().apply { postRotate(degrees.toFloat()) }, true)
    val folder = File(context.filesDir, "ocr/tessdata").apply { mkdirs() }
    for (language in listOf("rus", "eng")) {
        val model = File(folder, "$language.traineddata")
        if (!model.exists()) {
            val temp = File.createTempFile(language, ".tmp", folder)
            try {
                context.assets.open("tessdata/${model.name}").use { input ->
                    temp.outputStream().use { input.copyTo(it) }
                }
                check(temp.renameTo(model) || model.exists())
            } finally {
                temp.delete()
            }
        }
    }
    val api = TessBaseAPI()
    val text = try {
        check(api.init(folder.parentFile!!.absolutePath, "rus+eng"))
        api.setImage(bitmap)
        api.getUTF8Text().orEmpty().trim()
    } finally {
        api.recycle()
        bitmap.recycle()
        if (source !== bitmap) source.recycle()
    }
    check(text.isNotEmpty())
    val price = Regex("""(\d+(?:[ \u00a0]\d{3})*[.,]\d{2})\s*(?:₽|€|руб\.?|RUB|USD|EUR)?\s*$""", RegexOption.IGNORE_CASE)
    val totalPattern = Regex("""^(?:итог[о]?|всего|к оплате|total|grand total)\b""", RegexOption.IGNORE_CASE)
    val ignored = Regex("""^(?:ндс|налич|сдача|карта|безнал|оплата|subtotal|tax|cash|change|visa)""", RegexOption.IGNORE_CASE)
    var total = ""
    val lines = mutableListOf<ReceiptLine>()
    for (line in text.lines()) {
        val match = price.find(line) ?: continue
        val name = line.take(match.range.first).trim()
        val value = match.groupValues[1].replace(" ", "").replace("\u00a0", "").replace(',', '.')
        if (totalPattern.containsMatchIn(name)) total = value
        else if (total.isEmpty() && name.any { it.isLetter() } && !ignored.containsMatchIn(name)) {
            lines.add(ReceiptLine(name, value, everyone))
        }
    }
    return Scan(text, total, lines)
}

@Composable
internal fun ReceiptScan(people: List<Participant>, digits: Int, onResult: (String, Map<String, BigDecimal>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    var scan by remember { mutableStateOf<Scan?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun read(uri: Uri, camera: Boolean) {
        busy = true
        error = false
        scope.launch {
            try {
                scan = scanReceipt(context, uri, people.map { it.id.value }.toSet())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            } finally {
                busy = false
                if (camera) runCatching { context.contentResolver.delete(uri, null, null) }
            }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) read(uri, false)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        cameraUri?.let {
            val uri = Uri.parse(it)
            if (success) read(uri, true) else runCatching { context.contentResolver.delete(uri, null, null) }
        }
        cameraUri = null
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({
            runCatching {
                val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
                val file = File.createTempFile("photo", ".jpg", dir)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.receipts", file)
                cameraUri = uri.toString()
                camera.launch(uri)
            }.onFailure { error = true }
        }, enabled = !busy) { Text("Снять чек") }
        TextButton({ gallery.launch("image/*") }, enabled = !busy) { Text("Из галереи") }
    }
    if (busy) Text("Читаю чек…")
    if (error) Text("Не удалось прочитать чек. Попробуйте другое фото.", color = MaterialTheme.colorScheme.error)
    scan?.let { receipt ->
        var total by remember(receipt) { mutableStateOf(receipt.total) }
        var lines by remember(receipt) { mutableStateOf(receipt.lines) }
        var raw by remember { mutableStateOf(false) }
        val sum = parseAmount(total)
        val valid = sum != null && sum.signum() > 0 && sum.stripTrailingZeros().scale() <= digits
        val shares = mutableMapOf<String, BigDecimal>()
        var complete = lines.isNotEmpty()
        for (line in lines) {
            val amount = parseAmount(line.price)
            if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > digits || line.people.isEmpty()) {
                complete = false
                continue
            }
            val units = amount.movePointRight(digits)
            val (base, extra) = units.divideAndRemainder(line.people.size.toBigDecimal())
            line.people.sorted().forEachIndexed { index, id ->
                val portion = if (index < extra.toInt()) base + BigDecimal.ONE else base
                if (portion.signum() > 0) shares[id] = (shares[id] ?: BigDecimal.ZERO) + portion.movePointLeft(digits)
            }
        }
        val calculated = shares.values.sumOf { it }
        AlertDialog(
            onDismissRequest = { scan = null },
            title = { Text("Проверить чек") },
            text = {
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    item {
                        Field(total, { total = it }, "Итого по чеку", true)
                        TextButton({ raw = !raw }) { Text(if (raw) "Скрыть текст" else "Распознанный текст") }
                        if (raw) Text(receipt.text)
                        Text("Сумма позиций · ${calculated.toPlainString()}")
                    }
                    itemsIndexed(lines) { index, line ->
                        Text(line.name)
                        Field(line.price, { value ->
                            lines = lines.toMutableList().apply { set(index, line.copy(price = value)) }
                        }, "Стоимость", true)
                        people.forEach { person ->
                            val id = person.id.value
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(id in line.people, { enabled ->
                                    val ids = if (enabled) line.people + id else line.people - id
                                    lines = lines.toMutableList().apply { set(index, line.copy(people = ids)) }
                                })
                                Text(person.name)
                            }
                        }
                        TextButton({ lines = lines.toMutableList().apply { removeAt(index) } }) { Text("Убрать позицию") }
                    }
                    item {
                        TextButton({ lines = lines + ReceiptLine("Позиция ${lines.size + 1}", "",
                            people.map { it.id.value }.toSet()) }) { Text("Добавить позицию") }
                        TextButton({ onResult(total, emptyMap())
                            scan = null }, enabled = valid) { Text("Взять только итог") }
                    }
                }
            },
            confirmButton = {
                TextButton({ onResult(total, shares)
                    scan = null },
                    enabled = valid && complete && calculated.compareTo(sum) == 0) { Text("Взять доли") }
            },
            dismissButton = { TextButton({ scan = null }) { Text("Отмена") } },
        )
    }
}
