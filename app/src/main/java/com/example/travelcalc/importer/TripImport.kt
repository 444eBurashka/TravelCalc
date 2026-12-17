package com.example.travelcalc.importer

import com.example.travelcalc.domain.*
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Currency
import java.util.UUID

internal data class ImportPreview(val trip: Trip, val warnings: List<String>, val year: Int)

internal fun importTrip(book: ExcelWorkbook, year: Int): ImportPreview {
    val settings = book.sheet("Настройки")
    val rows = book.sheet("Расходы")
    require(rows[1]?.get("E") == "Статья" && rows[1]?.get("H") == "Факт" &&
        rows[1]?.get("N") == "Кто платил") { "Нужен шаблон «План-факт» с колонками статьи, факта и плательщика." }
    val people = listOf(8, 9).map { row ->
        val name = settings[row]?.get("B") ?: error("Введите имя в Настройки!B$row.")
        Participant(ParticipantId(UUID.randomUUID().toString()), name)
    }
    require(!people.first().name.equals(people.last().name, true)) { "Имена участников совпадают." }
    val rub = Currency.getInstance("RUB")
    val rates = mutableMapOf<Currency, BigDecimal>()
    val warnings = mutableListOf<String>()
    for (index in 36..53) {
        val row = settings[index] ?: continue
        val code = row["A"]?.uppercase() ?: continue
        val currency = runCatching { Currency.getInstance(code) }.getOrNull() ?: continue
        if (currency == rub) continue
        val rate = when (code) {
            "EUR" -> settings[4]?.get("B") ?: row["D"]
            "RSD" -> settings[5]?.get("B") ?: row["D"]
            else -> row["D"]
        }?.decimal()
        if (rate != null && rate.signum() > 0) rates[currency] = rate
    }

    val expenses = mutableListOf<Expense>()
    val budget = mutableListOf<BudgetItem>()
    val everyone = ExpenseSplit.Equal(people.map { it.id }.toSet())
    for ((number, row) in rows) {
        if (number == 1 || row.keys.none { it in setOf("E", "G", "H") }) continue
        val title = row["E"] ?: "Расход $number"
        val plan = row["G"]?.decimal() ?: BigDecimal.ZERO
        if (plan.signum() < 0 || plan.stripTrailingZeros().scale() > 2) {
            warnings.add("Строка $number · проверь план в рублях. Строка пропущена.")
            continue
        }
        val raw = row["H"]
        var outcome: BudgetOutcome = BudgetOutcome.Planned
        if (raw != null) {
            try {
                val amount = raw.decimal()
                require(amount.signum() >= 0) { "отрицательная сумма" }
                if (amount.signum() == 0) {
                    outcome = BudgetOutcome.Free
                } else {
                    val payer = people.find { it.name.equals(row["N"], true) }
                        ?: error("плательщик «${row["N"].orEmpty()}» отсутствует среди участников")
                    val date = row["A"]?.let { parseDate(it, year) } ?: error("нет даты")
                    val currency = Currency.getInstance(row["F"]?.uppercase() ?: "RUB")
                    val expense = Expense(ExpenseId(UUID.randomUUID().toString()), title, date,
                        Money(amount, currency), payer.id, everyone)
                    expenses.add(expense)
                    outcome = BudgetOutcome.Paid(expense.id)
                }
            } catch (failure: Exception) {
                val reason = if (failure is IllegalStateException) failure.message else "проверь дату, сумму и валюту"
                warnings.add("Строка $number · $reason. Факт пропущен.")
                if ("G" !in row) continue
            }
        }
        budget.add(BudgetItem(UUID.randomUUID().toString(), title, row["D"].orEmpty(),
            row["C"].orEmpty(), plan, outcome))
    }
    require(budget.isNotEmpty()) { "Нет подходящих строк. ${warnings.firstOrNull().orEmpty()}" }
    val missing = expenses.map { it.cost.currency }.toSet() - rates.keys - rub
    if (missing.isNotEmpty()) warnings.add("После импорта добавь курсы: ${missing.joinToString()}.")
    val trip = Trip(TripId(UUID.randomUUID().toString()), "Поездка $year", people, rub, rates, expenses, budget)
    return ImportPreview(trip, warnings, year)
}

private fun String.decimal(): BigDecimal {
    val value = replace(',', '.').replace(" ", "").replace("\u00a0", "").toBigDecimal()
    require(value.scale() in -15..20 && value.precision() <= 30) { "Проверь формат чисел в книге." }
    return value
}

private fun parseDate(text: String, year: Int): LocalDate {
    val parts = text.trimEnd('.').split('.')
    if (parts.size in 2..3 && parts[0].length <= 2) {
        return LocalDate.of(parts.getOrNull(2)?.toInt() ?: year, parts[1].toInt(), parts[0].toInt())
    }
    val serial = text.toBigDecimalOrNull()
    if (serial != null) return LocalDate.of(1899, 12, 30).plusDays(serial.toLong())
    return LocalDate.parse(text)
}
