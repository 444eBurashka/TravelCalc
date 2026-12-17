package com.example.travelcalc.ui

import android.content.Intent
import androidx.compose.ui.graphics.Color
import com.example.travelcalc.travelDate
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.*
import java.math.BigDecimal
import java.time.LocalDate
import java.util.ArrayList
import java.util.Currency
import java.util.Locale
import java.util.UUID

private const val NewExpense = "new"

@Composable
internal fun TripsScreen(loadedTrips: Result<List<Trip>>, save: (List<Trip>) -> Unit, change: (Appearance) -> Unit) {
    val initial = loadedTrips.getOrNull()
    if (initial == null) {
        Scaffold { padding ->
            Text("Не удалось прочитать список поездок.", Modifier.padding(padding).padding(24.dp))
        }
        return
    }

    var trips by remember { mutableStateOf(initial) }
    var archive by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var currencyCode by rememberSaveable { mutableStateOf("RUB") }
    val selected = trips.find { it.id.value == selectedId }

    fun update(next: List<Trip>) {
        save(next)
        trips = next
    }

    if (selected != null) {
        key(selected.id) {
            TravelCalcScreen(
                trip = selected,
                update = { changed -> update(trips.map { if (it.id == changed.id) changed else it }) },
                openTrips = { selectedId = null },
            )
        }
        return
    }

    Scaffold { padding ->
        FormList(Modifier.fillMaxSize().padding(padding)) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { AppearanceButton(change) }
                Panorama(if (archive) "Архив" else "Мои поездки", "TravelCalc")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!archive, { archive = false }, { Text("Активные") })
                    FilterChip(archive, { archive = true }, { Text("Архив") })
                }
                if (archive && trips.none { it.archived }) Text("Здесь появятся завершённые поездки.")
                Spacer(Modifier.height(16.dp))
                Button({
                    name = ""
                    currencyCode = "RUB"
                    creating = true
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("+  Новая поездка") }
                ExcelImport { imported ->
                    archive = false
                    update(trips + imported)
                    selectedId = imported.id.value
                }
                if (trips.isEmpty()) Text("Создайте поездку или выберите книгу Excel.")
            }
            items(trips.asReversed().filter { it.archived == archive }, key = { it.id.value }) { trip ->
                TripTile(trip) { selectedId = trip.id.value }
                TextButton({
                    update(trips.map { if (it.id == trip.id) it.copy(archived = !archive) else it })
                }) { Text(if (archive) "Вернуть в активные" else "В архив") }
            }
        }
    }

    if (creating) {
        val currency = parseCurrency(currencyCode)
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("Новая поездка") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(name, { name = it }, "Название")
                    Field(currencyCode, { currencyCode = it.uppercase(Locale.ROOT) }, "Код валюты расчёта")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (currency != null) {
                            val trip = Trip(TripId(UUID.randomUUID().toString()), name.trim(), emptyList(), currency)
                            archive = false
                            update(trips + trip)
                            selectedId = trip.id.value
                            creating = false
                        }
                    },
                    enabled = name.isNotBlank() && currency != null,
                ) { Text("Создать") }
            },
            dismissButton = { TextButton({ creating = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun TravelCalcScreen(trip: Trip, update: (Trip) -> Unit, openTrips: () -> Unit) {
    var page by rememberSaveable { mutableStateOf("trip") }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val result = remember(trip) { SettlementCalculator.calculate(trip) }
    val editor = editingId

    BackHandler {
        when {
            editor != null -> editingId = null
            page != "trip" -> page = "trip"
            else -> openTrips()
        }
    }

    Scaffold(
        bottomBar = {
            if (editor == null && page != "settings") {
                NavigationBar {
                    NavigationBarItem(page == "trip", { page = "trip" }, { TravelIcon("trip") }, label = { Text("Поездка") })
                    NavigationBarItem(page == "budget", { page = "budget" }, { TravelIcon("budget") }, label = { Text("Бюджет") })
                    NavigationBarItem(page == "balance", { page = "balance" }, { TravelIcon("balance") }, label = { Text("Расчёт") })
                }
            }
        },
    ) { padding ->
        val content = Modifier.fillMaxSize().padding(padding)
        when {
            editor != null -> key(editor) {
                val expense = trip.expenses.find { it.id.value == editor }
                ExpenseEditor(
                    content, trip, expense,
                    close = { editingId = null },
                    save = { saved ->
                        val expenses = if (expense == null) trip.expenses + saved
                            else trip.expenses.map { if (it.id == saved.id) saved else it }
                        update(trip.copy(expenses = expenses))
                        editingId = null
                    },
                    delete = {
                        update(trip.copy(
                            expenses = trip.expenses.filterNot { it.id == expense?.id },
                            budget = trip.budget.map { item ->
                                if (expense != null && item.outcome == BudgetOutcome.Paid(expense.id)) {
                                    item.copy(outcome = BudgetOutcome.Planned)
                                } else item
                            },
                        ))
                        editingId = null
                    },
                )
            }
            page == "budget" -> BudgetScreen(content, trip, update)
            page == "balance" -> BalanceScreen(content, trip, result) { page = "settings" }
            page == "settings" -> TripSettings(content, trip, update) { page = "trip" }
            page == "analytics" -> Analytics(content, trip) { page = "trip" }
            else -> TripScreen(content, trip, openTrips, { page = "settings" }, { page = "analytics" },
                add = { expense -> update(trip.copy(expenses = trip.expenses + expense)) },
                edit = { editingId = it })
        }
    }
}

@Composable
private fun TripScreen(
    modifier: Modifier,
    trip: Trip,
    openTrips: () -> Unit,
    settings: () -> Unit,
    analytics: () -> Unit,
    add: (Expense) -> Unit,
    edit: (String) -> Unit,
) {
    val totals = remember(trip) { BudgetCalculator.totals(BudgetCalculator.rows(trip)) }
    val names = trip.participants.associate { it.id to it.name }
    val days = remember(trip.expenses) {
        trip.expenses.asReversed().sortedByDescending { it.date }.groupBy { it.date }
    }
    FormList(modifier) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(openTrips) { Text("← Поездки") }
                TextButton(settings) { Text("Настройки") }
            }
            Heading(trip.name.ifBlank { "Без названия" })
            Spacer(Modifier.height(12.dp))
            Panorama(totals.actual.formatted(trip.settlementCurrency.currencyCode),
                if (totals.missingRateCount > 0) "Учтено по известным курсам" else "Всего потрачено")
            if (totals.missingRateCount > 0) {
                TextButton(settings) { Text("Добавить недостающие курсы") }
            }
            Spacer(Modifier.height(12.dp))
            val empty = trip.participants.isEmpty()
            Button(
                onClick = { if (empty) settings() else edit(NewExpense) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text(if (empty) "Добавить участников" else "+  Добавить расход") }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (names.isNotEmpty()) QuickExpense(trip, add)
                TextButton(analytics) { Text("Аналитика и Excel") }
            }
        }
        if (names.isNotEmpty()) item {
            TextButton(settings) { Text(names.values.joinToString(" · ")) }
        }
        if (days.isEmpty() && names.isNotEmpty()) item {
            Text("Здесь появятся расходы по дням.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        days.forEach { (day, expenses) ->
            item { Text(day.format(travelDate), style = MaterialTheme.typography.titleMedium) }
            items(expenses, key = { it.id.value }) { expense ->
                val caption = listOfNotNull(
                    names.getValue(expense.paidBy),
                    expense.paymentMethod.takeUnless { it == PaymentMethod.UNSPECIFIED }?.displayName,
                    if (expense.reviewed) "Проверен" else null,
                ).joinToString(" · ")
                LedgerRow(expense.title, caption, expense.cost.label(), Color(expense.labelArgb), expense.reviewed) {
                    edit(expense.id.value)
                }
            }
        }
    }
}

@Composable
private fun TripSettings(modifier: Modifier, trip: Trip, update: (Trip) -> Unit, close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(trip.name) }
    var participant by rememberSaveable { mutableStateOf("") }
    var currencyCode by rememberSaveable { mutableStateOf("") }
    var rateText by rememberSaveable { mutableStateOf("") }
    var tripCurrencyCode by rememberSaveable { mutableStateOf(trip.settlementCurrency.currencyCode) }
    val currency = parseCurrency(currencyCode)
    val rate = parseAmount(rateText)
    val baseCurrency = parseCurrency(tripCurrencyCode)
    FormList(modifier) {
        item {
            TextButton(close) { Text("← К поездке") }
            Heading("Настройки поездки")
        }
        item {
            Field(name, { name = it }, "Название поездки")
            if (name.trim() != trip.name) {
                TextButton({ update(trip.copy(name = name.trim())) }, enabled = name.isNotBlank()) {
                    Text("Сохранить название")
                }
            }
        }
        item {
            Heading("Участники")
            if (trip.participants.isNotEmpty()) Text(trip.participants.joinToString { it.name })
            Field(participant, { participant = it }, "Имя участника")
            val validName = participant.isNotBlank() &&
                trip.participants.none { it.name.equals(participant.trim(), ignoreCase = true) }
            TextButton(
                onClick = {
                    update(trip.copy(participants = trip.participants + Participant(
                        ParticipantId(UUID.randomUUID().toString()), participant.trim(),
                    )))
                    participant = ""
                },
                enabled = validName,
            ) { Text("Добавить участника") }
        }
        item {
            Heading("Курсы поездки")
            BankRates(trip, update)
            Text("Валюта расчёта · ${trip.settlementCurrency.currencyCode}")
            if (trip.rates.isEmpty() && trip.expenses.isEmpty() && trip.budget.isEmpty()) {
                Field(tripCurrencyCode, { tripCurrencyCode = it.uppercase(Locale.ROOT) }, "Код валюты расчёта")
                if (baseCurrency != null && baseCurrency != trip.settlementCurrency) {
                    TextButton({ update(trip.copy(settlementCurrency = baseCurrency)) }) {
                        Text("Сменить валюту расчёта")
                    }
                }
            }
            trip.rates.forEach { (code, value) ->
                TextButton({
                    currencyCode = code.currencyCode
                    rateText = value.toPlainString()
                }) { Text("1 $code = ${value.toPlainString()} ${trip.settlementCurrency} · Изменить") }
            }
            Field(currencyCode, { currencyCode = it.uppercase(Locale.ROOT) }, "Код валюты, например EUR")
            Field(rateText, { rateText = it }, "${trip.settlementCurrency} за 1 единицу", decimal = true)
            TextButton(
                onClick = {
                    if (currency != null && rate != null) {
                        update(trip.copy(rates = trip.rates + (currency to rate)))
                        currencyCode = ""
                        rateText = ""
                    }
                },
                enabled = currency != null && currency != trip.settlementCurrency && rate?.signum() == 1,
            ) { Text("Сохранить курс") }
        }
    }
}

@Composable
internal fun ExpenseEditor(
    modifier: Modifier,
    trip: Trip,
    expense: Expense?,
    close: () -> Unit,
    save: (Expense) -> Unit,
    delete: () -> Unit,
) {
    var reviewed by rememberSaveable { mutableStateOf(expense?.reviewed ?: false) }
    var method by rememberSaveable { mutableStateOf(expense?.paymentMethod ?: PaymentMethod.UNSPECIFIED) }
    var label by rememberSaveable { mutableIntStateOf(expense?.labelArgb ?: -1) }
    var custom by rememberSaveable { mutableStateOf(expense?.customArgb) }
    val previousSplit = expense?.split
    val plan = trip.budget.find { (it.outcome as? BudgetOutcome.Paid)?.expenseId == expense?.id && expense != null }
    var category by rememberSaveable { mutableStateOf(expense?.category.orEmpty()) }
    var stage by rememberSaveable { mutableStateOf(expense?.stage.orEmpty()) }
    var title by rememberSaveable { mutableStateOf(expense?.title.orEmpty()) }
    var day by rememberSaveable { mutableStateOf((expense?.date ?: LocalDate.now()).format(travelDate)) }
    var amountText by rememberSaveable { mutableStateOf(expense?.cost?.amount?.toPlainString().orEmpty()) }
    var currencyCode by rememberSaveable {
        mutableStateOf((expense?.cost?.currency ?: trip.settlementCurrency).currencyCode)
    }
    var payer by rememberSaveable { mutableStateOf(expense?.paidBy?.value ?: trip.participants.first().id.value) }
    var exact by rememberSaveable { mutableStateOf(previousSplit is ExpenseSplit.Exact) }
    var selected by rememberSaveable {
        mutableStateOf(ArrayList(when (previousSplit) {
            is ExpenseSplit.Equal -> previousSplit.participants.map { it.value }
            is ExpenseSplit.Exact -> previousSplit.amounts.keys.map { it.value }
            null -> trip.participants.map { it.id.value }
        }))
    }
    var shareTexts by rememberSaveable {
        mutableStateOf(ArrayList(trip.participants.map {
            (previousSplit as? ExpenseSplit.Exact)?.amounts?.get(it.id)?.toPlainString().orEmpty()
        }))
    }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    fun submit() {
        val currency = parseCurrency(currencyCode)
        val amount = parseAmount(amountText)
        val date = runCatching { LocalDate.parse(day.trim(), travelDate) }.getOrNull()
        error = when {
            title.isBlank() -> "Введите название расхода."
            date == null -> "Введите дату в формате ДД.ММ.ГГГГ."
            currency == null -> "Введите действительный код валюты."
            amount == null || !validMoney(amount, currency) -> "Введите положительную сумму с допустимой точностью."
            selected.isEmpty() -> "Выберите, за кого заплатили."
            else -> null
        }
        if (error != null || date == null || currency == null || amount == null) return

        val split = if (exact) {
            val portions = mutableMapOf<ParticipantId, BigDecimal>()
            for ((index, person) in trip.participants.withIndex()) {
                if (person.id.value !in selected) continue
                val share = parseAmount(shareTexts[index])
                if (share == null || !validMoney(share, currency)) {
                    error = "Введите корректную долю для участника «${person.name}»."
                    return
                }
                portions[person.id] = share
            }
            if (portions.values.sumOf { it }.compareTo(amount) != 0) {
                error = "Сумма долей должна совпадать с суммой расхода."
                return
            }
            ExpenseSplit.Exact(portions)
        } else {
            ExpenseSplit.Equal(selected.map(::ParticipantId).toSet())
        }
        save(Expense(expense?.id ?: ExpenseId(UUID.randomUUID().toString()), title.trim(), date,
            Money(amount, currency), ParticipantId(payer), split, category.trim(), stage.trim(),
            reviewed = reviewed, paymentMethod = method, labelArgb = label, customArgb = custom))
    }

    Box(modifier, contentAlignment = Alignment.TopCenter) {
        FormList(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            item {
                TextButton(close) { Text("← К поездке") }
                Heading(if (expense == null) "Новый расход" else "Изменить расход")
            }
            item { ExpenseTitle(title, { title = it }, reviewed) { reviewed = it } }
            item {
                ExpenseColors(label, custom, { label = it }) {
                    custom = it
                    label = it
                }
            }
            item { PaymentChoices(method) { method = it } }
            item {
                if (plan?.category.isNullOrBlank()) Field(category, { category = it }, "Категория")
                else Text("Категория из бюджета · ${plan?.category}")
                if (plan?.stage.isNullOrBlank()) Field(stage, { stage = it }, "Этап поездки")
                else Text("Этап из бюджета · ${plan?.stage}")
            }
            item { ExpenseDate(day) { day = it } }
            item {
                Field(amountText, { amountText = it }, "Сумма", decimal = true)
                Field(currencyCode, { currencyCode = it.uppercase(Locale.ROOT) }, "Код валюты")
                val currency = parseCurrency(currencyCode)
                if (currency != null) {
                    ReceiptScan(trip.participants, currency.defaultFractionDigits) { total, shares ->
                        amountText = total
                        if (title.isBlank()) title = "Чек"
                        if (shares.isNotEmpty()) {
                            exact = true
                            selected = ArrayList(shares.keys)
                            shareTexts = ArrayList(trip.participants.map { shares[it.id.value]?.toPlainString().orEmpty() })
                        }
                        error = null
                    }
                }
                if (currency != null && currency != trip.settlementCurrency && currency !in trip.rates) {
                    Text("Курс можно добавить в настройках поездки после сохранения расхода.")
                }
            }
            item { Heading("Кто заплатил") }
            items(trip.participants, key = { "payer-${it.id.value}" }) { person ->
                Choice(person.name, payer == person.id.value) { payer = person.id.value }
            }
            item {
                Heading("За кого заплатили")
                TextButton({ selected = ArrayList(trip.participants.map { it.id.value }) }) { Text("Выбрать всех") }
                Choice("Поровну", !exact) { exact = false }
                Choice("Точными суммами", exact) { exact = true }
            }
            items(trip.participants.indices.toList(), key = { "share-$it" }) { index ->
                val person = trip.participants[index]
                val id = person.id.value
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(id in selected, { checked ->
                        selected = ArrayList(if (checked) selected + id else selected - id)
                    })
                    Text(person.name)
                }
                if (exact && id in selected) {
                    Field(shareTexts[index], { value ->
                        shareTexts = ArrayList(shareTexts).apply { set(index, value) }
                    }, "Доля · ${person.name}", decimal = true)
                }
            }
            item {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(::submit, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Сохранить расход") }
                if (expense != null) TextButton({ confirmDelete = true }) { Text("Удалить расход") }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить расход?") },
            text = { Text(expense?.title.orEmpty()) },
            confirmButton = { TextButton(delete) { Text("Удалить") } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun BalanceScreen(modifier: Modifier, trip: Trip, result: Settlement, openTrip: () -> Unit) {
    val context = LocalContext.current
    var details by rememberSaveable { mutableStateOf(false) }
    val names = trip.participants.associate { it.id to it.name }
    FormList(modifier) {
        item { Heading("Взаиморасчёт") }
        when (result) {
            is Settlement.MissingRates -> item {
                Text("Добавьте курс для: ${result.currencies.joinToString()}.")
                TextButton(openTrip) { Text("К курсам поездки") }
            }
            is Settlement.Calculated -> {
                val lines = result.transfers.map {
                    "${names.getValue(it.from)} → ${names.getValue(it.to)} · ${it.amount.label()}"
                }
                item {
                    if (trip.expenses.isEmpty()) Text("Добавьте расход, чтобы увидеть расчёт.")
                    else if (lines.isEmpty()) Text("По расходам поездки переводов нет.")
                }
                if (lines.isNotEmpty()) {
                    item {
                        Panorama(result.transfers.sumOf { it.amount.amount }.formatted(trip.settlementCurrency.currencyCode),
                            "Всего к переводу")
                    }
                    items(result.transfers) { transfer ->
                        LedgerRow(names.getValue(transfer.from), "Кому · ${names.getValue(transfer.to)}",
                            transfer.amount.label())
                    }
                }
                if (trip.expenses.isNotEmpty()) {
                    item {
                        Button({
                            val summary = (listOf(trip.name.ifBlank { "TravelCalc" }) +
                                lines.ifEmpty { listOf("По расходам поездки переводов нет.") }).joinToString("\n")
                            val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, summary)
                            context.startActivity(Intent.createChooser(intent, null))
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Поделиться расчётом") }
                        TextButton({ details = !details }) {
                            Text(if (details) "Скрыть подробности" else "Как посчитано")
                        }
                    }
                }
                if (details) {
                    item {
                        Heading("Балансы участников")
                        Text("Баланс = оплачено − доля. Итоговые переводы закрывают отрицательные балансы.")
                    }
                    items(result.balances, key = { it.participant.id.value }) { balance ->
                        Text(balance.participant.name, style = MaterialTheme.typography.titleMedium)
                        Text("Оплачено ${balance.paid.label()} · Доля ${balance.share.label()}")
                        Text("Баланс ${balance.net.label()}")
                    }
                    item { Heading("По расходам") }
                    items(result.expenses, key = { it.expense.id.value }) { entry ->
                        Text("${entry.expense.title} · ${names.getValue(entry.expense.paidBy)}",
                            style = MaterialTheme.typography.titleMedium)
                        Text("${entry.expense.cost.label()} → ${entry.convertedTotal.label()} · курс ${entry.rate.toPlainString()}")
                        entry.shares.forEach {
                            Text("${names.getValue(it.participant)} · ${it.originalAmount.label()} → ${it.convertedAmount.label()}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FormList(modifier: Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(
        modifier.imePadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun Heading(value: String) {
    Text(value, style = MaterialTheme.typography.headlineSmall)
}

@Composable
internal fun Field(value: String, onChange: (String) -> Unit, title: String, decimal: Boolean = false) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = MaterialTheme.shapes.small,
        label = { Text(title) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Text),
    )
}

@Composable
internal fun Choice(label: String, selected: Boolean, choose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, choose)
        TextButton(choose) { Text(label) }
    }
}

private fun parseCurrency(text: String): Currency? =
    runCatching { Currency.getInstance(text.trim()) }.getOrNull()?.takeIf { it.defaultFractionDigits >= 0 }

internal fun parseAmount(text: String): BigDecimal? =
    text.trim().replace(',', '.').takeIf { it.matches(Regex("[0-9]{1,14}(\\.[0-9]{1,12})?")) }?.toBigDecimalOrNull()

private fun validMoney(amount: BigDecimal, currency: Currency): Boolean =
    amount.signum() > 0 && amount.stripTrailingZeros().scale() <= currency.defaultFractionDigits

private fun Money.label(): String = amount.formatted(currency.currencyCode)
