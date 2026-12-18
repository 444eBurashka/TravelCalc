package com.example.travelcalc.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.travelcalc.ImportState
import com.example.travelcalc.TripAction
import com.example.travelcalc.domain.BudgetCalculator
import java.time.LocalDate

@Composable
internal fun ExcelImport(state: ImportState?, dispatch: (TripAction) -> Unit) {
    val busy = state?.busy == true
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) dispatch(TripAction.ReadBook(uri.toString(), LocalDate.now().year))
    }
    OutlinedButton(
        onClick = { picker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = !busy,
    ) { Text(if (busy) "Читаю книгу…" else "Импорт из Excel") }

    val result = state?.preview
    if (result != null) {
        val title = state.title
        val year = state.year
        val trip = result.trip
        val totals = remember(trip) { BudgetCalculator.totals(BudgetCalculator.rows(trip)) }
        val yearChanged = year.toIntOrNull() != result.year
        fun close() {
            dispatch(TripAction.CancelImport)
        }
        AlertDialog(
            onDismissRequest = { if (!busy) close() },
            title = { Text("Импорт поездки") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(title, { dispatch(TripAction.ImportTitle(it)) }, "Название поездки")
                    Field(year, { if (!busy) dispatch(TripAction.ImportYear(it)) }, "Год для дат без года")
                    if (yearChanged) {
                        TextButton(
                            onClick = { dispatch(TripAction.ReadBook(state.uri, year.toInt())) },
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
                    onClick = { dispatch(TripAction.ConfirmImport) },
                    enabled = !busy && !yearChanged && title.isNotBlank(),
                ) { Text("Создать поездку") }
            },
            dismissButton = { TextButton({ close() }, enabled = !busy) { Text("Отмена") } },
        )
    }
}
