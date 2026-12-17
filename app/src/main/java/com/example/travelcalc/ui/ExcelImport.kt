package com.example.travelcalc.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.*
import com.example.travelcalc.importer.*
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ExcelImport(onImport: (Trip) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var book by remember { mutableStateOf<ExcelWorkbook?>(null) }
    var year by remember { mutableStateOf(LocalDate.now().year.toString()) }
    var title by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun read(open: () -> ExcelWorkbook) {
        busy = true
        errorMessage = null
        scope.launch {
            try {
                val (source, result) = withContext(Dispatchers.IO) {
                    val source = open()
                    source to importTrip(source, year.toInt())
                }
                book = source
                preview = result
                if (title.isBlank()) title = result.trip.name
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                errorMessage = when (failure) {
                    is IllegalStateException, is IllegalArgumentException -> failure.message
                    else -> null
                } ?: "Не удалось открыть файл. Выбери книгу .xlsx по шаблону «План-факт»."
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            year = LocalDate.now().year.toString()
            title = ""
            read { resolver.openInputStream(uri)?.use { ExcelWorkbook(it) } ?: error("Файл недоступен.") }
        }
    }
    OutlinedButton(
        onClick = { picker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = !busy,
    ) { Text(if (busy) "Читаю книгу…" else "Импорт из Excel") }

    val result = preview
    if (result != null) {
        val trip = result.trip
        val totals = remember(trip) { BudgetCalculator.totals(BudgetCalculator.rows(trip)) }
        val yearChanged = year.toIntOrNull() != result.year
        fun close() {
            preview = null
            book = null
        }
        AlertDialog(
            onDismissRequest = { if (!busy) close() },
            title = { Text("Импорт поездки") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(title, { title = it }, "Название поездки")
                    Field(year, { if (!busy) year = it.filter(Char::isDigit).take(4) }, "Год для дат без года")
                    if (yearChanged) {
                        TextButton(
                            onClick = { book?.let { source -> read { source } } },
                            enabled = !busy && (year.toIntOrNull() ?: 0) in 1900..9999,
                        ) { Text("Обновить предпросмотр") }
                    }
                    Text("Все оплаты делятся поровну между участниками: ${trip.participants.joinToString { it.name }}.")
                    Text("Строк бюджета · ${trip.budget.size}   Оплат · ${trip.expenses.size}")
                    Text("План · ${totals.planned.toPlainString()} ₽")
                    Text("Учтённый факт · ${totals.actual.toPlainString()} ₽")
                    if (result.warnings.isNotEmpty()) {
                        Text("Замечания · ${result.warnings.size}", color = MaterialTheme.colorScheme.error)
                        result.warnings.forEach { Text(it) }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        close()
                        onImport(trip.copy(name = title.trim()))
                    },
                    enabled = !busy && !yearChanged && title.isNotBlank(),
                ) { Text("Создать поездку") }
            },
            dismissButton = { TextButton({ close() }, enabled = !busy) { Text("Отмена") } },
        )
    }
    errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("Ошибка импорта") },
            text = { Text(message) },
            confirmButton = { TextButton({ errorMessage = null }) { Text("Закрыть") } },
        )
    }
}
