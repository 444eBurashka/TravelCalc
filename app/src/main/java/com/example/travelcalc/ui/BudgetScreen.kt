package com.example.travelcalc.ui

import androidx.activity.compose.BackHandler
import com.example.travelcalc.travelDate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.*
import java.math.BigDecimal
import java.util.UUID

@Composable
internal fun BudgetScreen(modifier: Modifier, trip: Trip, update: (Trip) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val current = editing
    val item = trip.budget.find { it.id == current }
    if (current != null) {
        BackHandler { editing = null }
        key(current) {
            BudgetEditor(modifier, trip, item, close = { editing = null }, store = { saved ->
                val budget = if (item == null) trip.budget + saved
                    else trip.budget.map { if (it.id == saved.id) saved else it }
                update(trip.copy(budget = budget))
                editing = null
            }, remove = {
                update(trip.copy(budget = trip.budget.filterNot { it.id == item?.id }))
                editing = null
            })
        }
        return
    }

    val rows = remember(trip) { BudgetCalculator.rows(trip) }
    val totals = remember(rows) { BudgetCalculator.totals(rows) }
    val currency = trip.settlementCurrency.currencyCode
    var section by rememberSaveable { mutableStateOf(0) }
    FormList(modifier) {
        item {
            Heading("Бюджет")
            Spacer(Modifier.height(12.dp))
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (totals.missingRateCount > 0) "Учтено по известным курсам" else "Потрачено")
                    Text(totals.actual.label(currency), style = MaterialTheme.typography.headlineLarge)
                    if (totals.planned.signum() > 0) {
                        val fraction = totals.actual.divide(totals.planned, 4, java.math.RoundingMode.HALF_UP)
                        LinearProgressIndicator(
                            progress = { fraction.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .14f),
                        )
                    }
                    Text("План · ${totals.planned.label(currency)}")
                    Variance(totals, currency)
                }
            }
            Spacer(Modifier.height(12.dp))
            Button({ editing = "new" }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text("+  Добавить строку плана")
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("План", "Категории", "Этапы").forEachIndexed { index, label ->
                    FilterChip(selected = section == index, onClick = { section = index }, label = { Text(label) })
                }
            }
        }
        if (section == 0 && trip.budget.isEmpty()) item {
            Text("Плановых расходов пока нет.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (section == 0) {
            items(trip.budget.zip(rows.take(trip.budget.size)), key = { (entry, _) -> entry.id }) { (entry, row) ->
                OutlinedCard(onClick = { editing = entry.id }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium)
                        Text(listOf(entry.category, entry.stage).filter { it.isNotBlank() }.joinToString(" · ")
                            .ifBlank { "Без категории и этапа" })
                        val fact = when {
                            row.missingRate -> "Нужен курс"
                            entry.outcome == BudgetOutcome.Free -> "Бесплатно"
                            row.actual == null -> "Факт не указан"
                            else -> row.actual.label(currency)
                        }
                        Text("План ${row.planned.label(currency)} · $fact")
                    }
                }
            }
        } else {
            val groups = rows.groupBy {
                if (section == 1) it.category.ifBlank { "Без категории" }
                else it.stage.ifBlank { "Без этапа" }
            }
            if (groups.isEmpty()) item { Text("Здесь появится разбивка расходов.") }
            items(groups.toList()) { (name, group) ->
                val summary = BudgetCalculator.totals(group)
                Surface(shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text("План · ${summary.planned.label(currency)}")
                        Text("Учтено · ${summary.actual.label(currency)}")
                        Variance(summary, currency)
                    }
                }
            }
        }
    }
}

@Composable
private fun Variance(totals: BudgetTotals, currency: String) {
    val delta = totals.variance
    if (delta.signum() != 0) {
        val label = if (delta.signum() > 0) "Перерасход" else "Экономия"
        Text("$label по закрытым строкам · ${delta.abs().label(currency)}")
    }
    if (totals.pendingCount > 0) Text("Ожидают факта · ${totals.pendingCount}")
    if (totals.missingRateCount > 0) Text("Нужен курс · ${totals.missingRateCount}")
}

@Composable
private fun BudgetEditor(
    modifier: Modifier,
    trip: Trip,
    item: BudgetItem?,
    close: () -> Unit,
    store: (BudgetItem) -> Unit,
    remove: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(item?.title.orEmpty()) }
    var category by rememberSaveable { mutableStateOf(item?.category.orEmpty()) }
    var stage by rememberSaveable { mutableStateOf(item?.stage.orEmpty()) }
    var plan by rememberSaveable { mutableStateOf(item?.plannedAmount?.toPlainString().orEmpty()) }
    var status by rememberSaveable {
        mutableStateOf(when (item?.outcome) {
            BudgetOutcome.Free -> "free"
            is BudgetOutcome.Paid -> "paid"
            else -> "planned"
        })
    }
    var payment by rememberSaveable { mutableStateOf((item?.outcome as? BudgetOutcome.Paid)?.expenseId?.value) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val used = trip.budget.filter { it.id != item?.id }
        .mapNotNull { (it.outcome as? BudgetOutcome.Paid)?.expenseId }.toSet()
    val available = trip.expenses.filterNot { it.id in used }
    val chosen = available.find { it.id.value == payment }
    val amount = parseAmount(plan)
    val valid = title.isNotBlank() && amount != null &&
        amount.stripTrailingZeros().scale() <= trip.settlementCurrency.defaultFractionDigits &&
        (status != "paid" || chosen != null)

    FormList(modifier) {
        item {
            TextButton(close) { Text("← К бюджету") }
            Heading(if (item == null) "Новая строка плана" else "Изменить строку плана")
            Field(title, { title = it }, "Название")
            Field(category, { category = it }, "Категория")
            Field(stage, { stage = it }, "Этап поездки")
            Field(plan, { plan = it }, "План · ${trip.settlementCurrency}", decimal = true)
        }
        item {
            Choice("Запланировано", status == "planned") { status = "planned" }
            Choice("Бесплатно", status == "free") { status = "free" }
            Choice("Оплачено", status == "paid") { status = "paid" }
            if (status == "paid") {
                Text(if (available.isEmpty()) "Сначала добавьте расход на вкладке «Поездка»."
                    else "Выберите расход, который подтверждает оплату.")
            }
        }
        if (status == "paid") {
            items(available, key = { it.id.value }) { expense ->
                Choice("${expense.title} · ${expense.date.format(travelDate)} · ${expense.cost.amount.label(expense.cost.currency.currencyCode)}",
                    payment == expense.id.value) { payment = expense.id.value }
            }
        }
        item {
            Button(
                onClick = {
                    if (amount != null) {
                        val outcome = when (status) {
                            "free" -> BudgetOutcome.Free
                            "paid" -> BudgetOutcome.Paid(requireNotNull(chosen).id)
                            else -> BudgetOutcome.Planned
                        }
                        store(BudgetItem(item?.id ?: UUID.randomUUID().toString(),
                            title.trim(), category.trim(), stage.trim(), amount, outcome))
                    }
                },
                enabled = valid,
            ) { Text("Сохранить") }
            if (item != null) TextButton({ confirmDelete = true }) { Text("Удалить строку плана") }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Удалить строку плана?") },
        text = { Text("Связанный расход останется в поездке.") },
        confirmButton = { TextButton(remove) { Text("Удалить") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Отмена") } },
    )
}

private fun BigDecimal.label(currency: String): String = formatted(currency)
