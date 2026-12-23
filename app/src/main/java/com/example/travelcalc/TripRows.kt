package com.example.travelcalc

import com.example.travelcalc.domain.*
import java.time.LocalDate
import java.util.Currency
import org.json.JSONArray
import org.json.JSONObject

internal object TripRows {
    private fun Place.json() = JSONObject().put("id", id).put("city", city)
        .put("country", country).put("lat", latitude).put("lon", longitude)

    private fun JSONObject.place() = Place(getString("id"), getString("city"),
        getString("country"), getDouble("lat"), getDouble("lon"))

    fun fromDomain(value: Trip, position: Int): TripWithExpenses {
        val json = encode(value)
        val trip = TripRow(value.id.value, position, value.name, value.settlementCurrency.currencyCode,
            value.archived, json.getString("people"), json.getString("rates"), json.getString("budget"),
            JSONArray(value.stops.map { it.json() }).toString())
        val entries = json.getJSONArray("expenses")
        val expenses = value.expenses.mapIndexed { index, expense ->
            val details = entries.getJSONObject(index)
            for (key in listOf("id", "date", "title", "amount", "currency", "payer")) details.remove(key)
            ExpenseRow(trip.id, expense.id.value, index, expense.date.toEpochDay(), expense.title,
                expense.cost.amount.toPlainString(), expense.cost.currency.currencyCode,
                expense.paidBy.value, details.toString())
        }
        return TripWithExpenses(trip, expenses)
    }

    fun toDomain(row: TripWithExpenses): Trip {
        val trip = row.trip
        val expenses = JSONArray(row.expenses.sortedBy { it.position }.map {
            JSONObject(it.details).put("id", it.id).put("title", it.title)
                .put("date", LocalDate.ofEpochDay(it.epochDay).toString())
                .put("amount", it.amount).put("currency", it.currency).put("payer", it.payer)
        })
        return decode(JSONObject().put("id", trip.id).put("name", trip.name)
            .put("currency", trip.currency).put("archived", trip.archived)
            .put("people", JSONArray(trip.people)).put("rates", JSONObject(trip.rates))
            .put("budget", JSONArray(trip.budget)).put("expenses", expenses))
            .copy(stops = JSONArray(trip.stops).objects().map { it.place() })
    }

    fun legacy(collection: String?, single: String?): List<Trip> = when {
        collection != null -> JSONArray(collection).objects().map(::decode)
        single != null -> listOf(decode(JSONObject(single)))
        else -> emptyList()
    }

    fun decode(json: JSONObject): Trip {
        val rates = json.getJSONObject("rates")
        return Trip(
            TripId(json.optString("id", "local")),
            json.getString("name"),
            json.getJSONArray("people").objects().map {
                Participant(ParticipantId(it.getString("id")), it.getString("name"))
            },
            Currency.getInstance(json.getString("currency")),
            rates.keys().asSequence().associate {
                Currency.getInstance(it) to rates.getString(it).toBigDecimal()
            },
            json.getJSONArray("expenses").objects().map { entry ->
                val shares = entry.getJSONArray("shares").objects()
                val split = if (entry.getBoolean("equal")) {
                    ExpenseSplit.Equal(shares.map { ParticipantId(it.getString("id")) }.toSet())
                } else {
                    ExpenseSplit.Exact(shares.associate {
                        ParticipantId(it.getString("id")) to it.getString("amount").toBigDecimal()
                    })
                }
                Expense(
                    ExpenseId(entry.getString("id")),
                    entry.getString("title"),
                    LocalDate.parse(entry.getString("date")),
                    Money(entry.getString("amount").toBigDecimal(), Currency.getInstance(entry.getString("currency"))),
                    ParticipantId(entry.getString("payer")),
                    split,
                    entry.optString("category"), entry.optString("stage"),
                    place = entry.optJSONObject("place")?.place(),
                    reviewed = entry.optBoolean("reviewed"),
                    paymentMethod = PaymentMethod.entries.find { it.name == entry.optString("paymentMethod") }
                        ?: PaymentMethod.UNSPECIFIED,
                    labelArgb = entry.optInt("labelArgb", -1),
                    customArgb = if (entry.isNull("customArgb")) null else entry.getInt("customArgb"),
                )
            },
            json.optJSONArray("budget")?.objects().orEmpty().map { entry ->
                val outcome = when (entry.getString("status")) {
                    "planned" -> BudgetOutcome.Planned
                    "free" -> BudgetOutcome.Free
                    "paid" -> BudgetOutcome.Paid(ExpenseId(entry.getString("expenseId")))
                    else -> error("Unknown budget status")
                }
                BudgetItem(entry.getString("id"), entry.getString("title"), entry.getString("category"),
                    entry.getString("stage"), entry.getString("planned").toBigDecimal(), outcome)
            },
            json.optBoolean("archived"),
            json.optJSONArray("stops")?.objects().orEmpty().map { it.place() },
        )
    }

    fun encode(trip: Trip): JSONObject {
        val rates = JSONObject()
        trip.rates.forEach { (currency, rate) -> rates.put(currency.currencyCode, rate.toPlainString()) }
        val people = JSONArray(trip.participants.map {
            JSONObject().put("id", it.id.value).put("name", it.name)
        })
        val expenses = JSONArray(trip.expenses.map { expense ->
            val shares = when (val split = expense.split) {
                is ExpenseSplit.Equal ->
                    split.participants.map { JSONObject().put("id", it.value) }
                is ExpenseSplit.Exact ->
                    split.amounts.map { (id, amount) ->
                        JSONObject().put("id", id.value).put("amount", amount.toPlainString())
                    }
            }
            JSONObject()
                .put("id", expense.id.value)
                .put("title", expense.title)
                .put("category", expense.category).put("stage", expense.stage)
                .put("date", expense.date.toString())
                .put("amount", expense.cost.amount.toPlainString())
                .put("currency", expense.cost.currency.currencyCode)
                .put("place", expense.place?.json())
                .put("reviewed", expense.reviewed)
                .put("paymentMethod", expense.paymentMethod.name)
                .put("labelArgb", expense.labelArgb)
                .put("customArgb", expense.customArgb)
                .put("payer", expense.paidBy.value)
                .put("equal", expense.split is ExpenseSplit.Equal)
                .put("shares", JSONArray(shares))
        })
        val budget = JSONArray(trip.budget.map { item ->
            val entry = JSONObject().put("id", item.id).put("title", item.title)
                .put("category", item.category).put("stage", item.stage)
                .put("planned", item.plannedAmount.toPlainString())
            when (val outcome = item.outcome) {
                BudgetOutcome.Planned -> entry.put("status", "planned")
                BudgetOutcome.Free -> entry.put("status", "free")
                is BudgetOutcome.Paid -> entry.put("status", "paid").put("expenseId", outcome.expenseId.value)
            }
        })
        return JSONObject().put("id", trip.id.value).put("archived", trip.archived).put("name", trip.name).put("currency", trip.settlementCurrency.currencyCode)
            .put("stops", JSONArray(trip.stops.map { it.json() }))
            .put("people", people).put("rates", rates).put("expenses", expenses).put("budget", budget)
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)
}
