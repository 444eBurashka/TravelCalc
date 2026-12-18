package com.example.travelcalc.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.*
import com.example.travelcalc.exportTrip
import com.example.travelcalc.travelDate
import kotlinx.coroutines.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID
import java.util.Currency

@Composable
internal fun ExportButton(trip: Trip) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val create = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    exportTrip(trip, context.contentResolver, uri)
                    message = "Отчёт сохранён"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    message = "Ошибка записи. Выберите другую папку."
                } finally {
                    busy = false
                }
            }
        }
    }
    OutlinedButton({ create.launch("TravelCalc-${LocalDate.now().format(travelDate)}.xlsx") }, enabled = !busy) {
        Text(if (busy) "Создаю отчёт…" else "Экспорт в Excel")
    }
    if (message.isNotBlank()) Text(message)
}

@Composable
internal fun Analytics(modifier: Modifier, trip: Trip, close: () -> Unit) {
    val code = trip.settlementCurrency.currencyCode
    val rows = remember(trip) { BudgetCalculator.rows(trip) }
    val totals = BudgetCalculator.totals(rows)
    var group by rememberSaveable { mutableStateOf(0) }
    val labels = listOf("Категории", "Этапы", "Дни", "Плательщики")
    val data = remember(trip, group) {
        if (group < 2) {
            rows.filter { it.actual != null }.groupBy {
                if (group == 0) it.category.ifBlank { "Без категории" } else it.stage.ifBlank { "Без этапа" }
            }.mapValues { (_, entries) -> entries.sumOf { requireNotNull(it.actual) } }
        } else {
            val names = trip.participants.associate { it.id to it.name }
            trip.expenses.mapNotNull { expense ->
                val rate = if (expense.cost.currency == trip.settlementCurrency) BigDecimal.ONE
                    else trip.rates[expense.cost.currency] ?: return@mapNotNull null
                val key = if (group == 2) expense.date.toString() else names.getValue(expense.paidBy)
                key to (expense.cost.amount * rate).setScale(trip.settlementCurrency.defaultFractionDigits, RoundingMode.HALF_UP)
            }.groupBy { it.first }.mapValues { (_, entries) -> entries.sumOf { it.second } }
        }
    }
    val ordered = if (group == 2) data.toList().sortedBy { it.first } else data.toList().sortedByDescending { it.second }
    FormList(modifier) {
        item {
            TextButton(close) { Text("← К поездке") }
            Heading("Аналитика")
            Panorama(totals.actual.formatted(code), "Учтённые расходы")
            if (totals.missingRateCount > 0) Text("Пропущено расходов без курса: ${totals.missingRateCount}")
            ExportButton(trip)
        }
        item {
            labels.chunked(2).forEachIndexed { index, pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEachIndexed { position, label ->
                        val id = index * 2 + position
                        FilterChip(group == id, { group = id }, { Text(label) })
                    }
                }
            }
        }
        if (ordered.isEmpty()) item { Text("Добавьте расходы и курсы для аналитики.") }
        items(ordered) { (label, amount) ->
            val ratio = if (totals.actual.signum() == 0) BigDecimal.ZERO
                else amount.divide(totals.actual, 6, RoundingMode.HALF_UP)
            Surface(shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (group == 2) LocalDate.parse(label).format(travelDate) else label, style = MaterialTheme.typography.titleMedium)
                    Text("${amount.formatted(code)} · ${ratio.movePointRight(2).setScale(1, RoundingMode.HALF_UP)}%")
                    LinearProgressIndicator(progress = { ratio.toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp))
                }
            }
        }
    }
}

@Composable
internal fun QuickExpense(trip: Trip, add: (Expense) -> Unit) {
    var visible by rememberSaveable { mutableStateOf(false) }
    TextButton({ visible = true }) { Text("Быстрый ввод") }
    if (!visible) return
    val last = trip.expenses.lastOrNull()
    var payer by rememberSaveable { mutableStateOf(last?.paidBy?.value ?: trip.participants.first().id.value) }
    var amount by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var place by rememberSaveable { mutableStateOf(last?.place) }
    val currencies = (listOfNotNull(trip.settlementCurrency, place?.currency, last?.cost?.currency) +
        trip.rates.keys).distinct()
    var code by rememberSaveable { mutableStateOf(place?.currency?.currencyCode ?: last?.cost?.currency?.currencyCode
        ?: trip.settlementCurrency.currencyCode) }
    val currency = Currency.getInstance(code)
    val value = parseAmount(amount)
    AlertDialog(
        onDismissRequest = { visible = false },
        title = { Text("Поровну на всех") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field(amount, { amount = it }, "Сумма · $code", true)
                Field(title, { title = it }, "Название, если нужно")
                ExpenseLocation(trip, place) { next ->
                    place = next
                    code = (next?.currency ?: trip.settlementCurrency).currencyCode
                }
                if (currencies.size > 1) {
                    currencies.forEach { unit ->
                        Choice(unit.currencyCode, currency == unit) { code = unit.currencyCode }
                    }
                }
                Text("Кто заплатил")
                trip.participants.forEach { person ->
                    Choice(person.name, payer == person.id.value) { payer = person.id.value }
                }
            }
        },
        confirmButton = {
            TextButton({
                if (value != null && visible) {
                    visible = false
                    add(Expense(ExpenseId(UUID.randomUUID().toString()), title.trim().ifBlank { "Расход" },
                        LocalDate.now(), Money(value, currency), ParticipantId(payer),
                        ExpenseSplit.Equal(trip.participants.map { it.id }.toSet()), place = place))
                }
            }, enabled = value != null && value.signum() > 0 && value.stripTrailingZeros().scale() <= currency.defaultFractionDigits) {
                Text("Сохранить")
            }
        },
        dismissButton = { TextButton({ visible = false }) { Text("Отмена") } },
    )
}
