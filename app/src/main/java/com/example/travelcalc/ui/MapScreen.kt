package com.example.travelcalc.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.*
import com.example.travelcalc.travelDate
import java.math.BigDecimal
import java.math.RoundingMode

private fun Trip.amountLabel(expenses: List<Expense>): String {
    val total = expenses.fold(BigDecimal.ZERO) { sum, expense ->
        val rate = if (expense.cost.currency == settlementCurrency) BigDecimal.ONE
            else rates[expense.cost.currency] ?: return "Нужен курс"
        sum + (expense.cost.amount * rate).setScale(settlementCurrency.defaultFractionDigits, RoundingMode.HALF_UP)
    }
    return total.formatted(settlementCurrency.currencyCode)
}

@Composable
internal fun MapScreen(modifier: Modifier, trip: Trip, update: (Trip) -> Unit, edit: (String) -> Unit) {
    var details by rememberSaveable { mutableStateOf<Place?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Place?>(null) }
    var unplaced by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val route = remember(trip) { trip.visits() }
    val categories = trip.budget.mapNotNull { item ->
        (item.outcome as? BudgetOutcome.Paid)?.let { it.expenseId to item.category }
    }.toMap()
    fun group(expense: Expense) = categories[expense.id].orEmpty().ifBlank { expense.category }.ifBlank { "Без категории" }
    val dates = trip.expenses.map { it.date }.distinct().sorted().map { it.format(travelDate) }
    val groups = trip.expenses.map { group(it) }.distinct().sorted()
    val filtered = trip.expenses.filter {
        (day !in dates || it.date.format(travelDate) == day) && (category !in groups || group(it) == category)
    }
    val byCity = filtered.filter { it.place != null }.groupBy { requireNotNull(it.place) }
    val amounts = byCity.mapValues { trip.amountLabel(it.value) }
    val shown = filtered.filter {
        when {
            unplaced -> it.place == null
            selected != null -> it.place?.id == selected?.id
            else -> true
        }
    }.sortedByDescending { it.date }
    fun focus(place: Place?) {
        selected = place
        unplaced = false
    }
    fun move(index: Int, delta: Int) {
        val reordered = route.toMutableList()
        reordered.add(index + delta, reordered.removeAt(index))
        update(trip.copy(stops = reordered))
    }

    FormList(modifier) {
        item {
            Heading("Маршрут")
            Spacer(Modifier.height(10.dp))
            RouteMap(route, amounts, selected) { city ->
                focus(city)
                details = city
            }
            Text("Границы · Natural Earth   Города · GeoNames CC BY 4.0", style = MaterialTheme.typography.bodySmall)
            if (route.isEmpty()) Text("Добавьте остановку или укажите город в расходе.")
            Row {
                TextButton({ picking = true }) { Text("+ Остановка") }
                if (trip.stops.isNotEmpty()) TextButton({
                    update(trip.copy(stops = emptyList()))
                    focus(null)
                }) { Text("По расходам") }
            }
        }
        items(route.indices.toList()) { index ->
            val city = route[index]
            Surface(shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    TextButton({ focus(city) }) { Text("${index + 1}. ${city.city} · ${city.countryName}") }
                    val entries = byCity[city].orEmpty()
                    if (entries.isNotEmpty()) {
                        val days = entries.map { it.date }.distinct().sorted()
                        Text("${days.joinToString { it.format(travelDate) }} · ${amounts[city]}")
                    }
                    Row {
                        TextButton({ move(index, -1) }, enabled = index > 0) { Text("Выше") }
                        TextButton({ move(index, 1) }, enabled = index < route.lastIndex) { Text("Ниже") }
                        if (trip.stops.isNotEmpty()) TextButton({
                            update(trip.copy(stops = route.filterIndexed { i, _ -> i != index }))
                            focus(null)
                        }) { Text("Убрать") }
                    }
                }
            }
        }
        item {
            Heading(selected?.city ?: if (unplaced) "Без места" else "Расходы")
            Row {
                FilterChip(!unplaced && selected == null, { focus(null) }, { Text("Все места") })
                Spacer(Modifier.width(8.dp))
                FilterChip(unplaced, { selected = null; unplaced = true }, { Text("Без места") })
            }
            Row {
                MapFilter("Все дни", dates, day) { day = it }
                MapFilter("Категории", groups, category) { category = it }
            }
            Text("Итого · ${trip.amountLabel(shown)}", style = MaterialTheme.typography.titleMedium)
        }
        items(shown, key = { it.id.value }) { expense ->
            LedgerRow(expense.title,
                "${expense.date.format(travelDate)} · ${expense.place?.city ?: "Без места"}",
                expense.cost.amount.formatted(expense.cost.currency.currencyCode)) { edit(expense.id.value) }
        }
    }
    details?.let { city ->
        val expenses = byCity[city].orEmpty()
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text("${city.city} · ${city.countryName}") },
            text = {
                Column {
                    Text("Итого · ${trip.amountLabel(expenses)}", style = MaterialTheme.typography.titleMedium)
                    if (expenses.isEmpty()) Text("Нет расходов по выбранным фильтрам.")
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(expenses.sortedByDescending { it.date }, key = { it.id.value }) { expense ->
                            TextButton({
                                details = null
                                edit(expense.id.value)
                            }) {
                                Text("${expense.title} · ${expense.date.format(travelDate)} · " +
                                    expense.cost.amount.formatted(expense.cost.currency.currencyCode))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ details = null }) { Text("Закрыть") } },
        )
    }
    if (picking) CityPicker(trip, { picking = false }) { place ->
        update(trip.copy(stops = route + place))
        focus(place)
        picking = false
    }
}

@Composable
private fun MapFilter(label: String, options: List<String>, current: String?, change: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton({ expanded = true }) { Text(current?.takeIf { it in options } ?: label) }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem({ Text(label) }, { change(null); expanded = false })
            options.forEach { option ->
                DropdownMenuItem({ Text(option) }, { change(option); expanded = false })
            }
        }
    }
}
