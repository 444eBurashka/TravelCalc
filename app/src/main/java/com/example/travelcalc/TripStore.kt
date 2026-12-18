package com.example.travelcalc

import android.content.SharedPreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.*
import com.example.travelcalc.ui.Appearance
import com.example.travelcalc.ui.DisplayMode
import com.example.travelcalc.ui.Palette
import timber.log.Timber
import com.example.travelcalc.domain.*
import java.time.LocalDate
import java.util.Currency
import org.json.JSONArray
import org.json.JSONObject

internal class TripStore(
    private val preferences: SharedPreferences,
    private val legacyAppearance: SharedPreferences,
) {
    private val lock = Mutex()
    private val snapshots = MutableStateFlow<List<Trip>?>(null)
    val trips: Flow<List<Trip>> = snapshots.filterNotNull()

    suspend fun load(): List<Trip> = withContext(Dispatchers.IO) {
        lock.withLock { cached() }
    }

    private fun cached(): List<Trip> = snapshots.value ?: readTrips().also { snapshots.value = it }

    suspend fun get(id: TripId): Trip? = load().find { it.id == id }

    suspend fun save(trips: List<Trip>, appearance: Appearance): List<Trip> =
        change(appearance) { trips.toList() }

    suspend fun upsert(trip: Trip): List<Trip> = change(null) { before ->
        if (before.any { it.id == trip.id }) before.map { if (it.id == trip.id) trip else it }
        else before + trip
    }

    suspend fun delete(id: TripId): List<Trip> = change(null) { before -> before.filterNot { it.id == id } }

    private suspend fun change(
        appearance: Appearance?,
        transform: (List<Trip>) -> List<Trip>,
    ): List<Trip> = withContext(Dispatchers.IO) {
        lock.withLock {
            val previous = cached()
            val next = transform(previous)
            writeTrips(next, appearance ?: readAppearance())
            snapshots.value = next
            previous
        }
    }

    suspend fun appearance(): Appearance = withContext(Dispatchers.IO) { readAppearance() }

    private fun readAppearance(): Appearance {
        val prefs = if (preferences.contains("palette")) preferences else legacyAppearance
        return Appearance(
            Palette.entries.find { it.name == prefs.getString("palette", null) } ?: Palette.FOREST,
            DisplayMode.entries.find { it.name == prefs.getString("mode", null) } ?: DisplayMode.SYSTEM,
            prefs.getBoolean("landscape", true),
        )
    }

    private fun readTrips(): List<Trip> {
        Timber.tag("TravelCalc").d("TripStore: loading")
        try {
            val collection = preferences.getString("trips", null)
            val legacy = preferences.getString("trip", null)
            val trips = when {
                collection != null -> JSONArray(collection).objects().map(::decode)
                legacy != null -> listOf(decode(JSONObject(legacy)))
                else -> emptyList()
            }
            Timber.tag("TravelCalc").i("TripStore: loaded %d trips", trips.size)
            return trips
        } catch (failure: Exception) {
            Timber.tag("TravelCalc").e("TripStore: load failed (%s)", failure.javaClass.simpleName)
            throw failure
        }
    }

    private fun writeTrips(trips: List<Trip>, appearance: Appearance) {
        Timber.tag("TravelCalc").d("TripStore: saving %d trips", trips.size)
        try {
            val json = JSONArray(trips.map(::encode))
            val written = preferences.edit().putString("trips", json.toString()).remove("trip")
                .putString("palette", appearance.palette.name).putString("mode", appearance.mode.name)
                .putBoolean("landscape", appearance.landscape).commit()
            check(written) { "TripStore write failed" }
            Timber.tag("TravelCalc").i("TripStore: saved %d trips", trips.size)
        } catch (failure: Exception) {
            Timber.tag("TravelCalc").e("TripStore: save failed (%s)", failure.javaClass.simpleName)
            throw failure
        }
    }

    private fun decode(json: JSONObject): Trip {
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
        )
    }

    private fun encode(trip: Trip): JSONObject {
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
            .put("people", people).put("rates", rates).put("expenses", expenses).put("budget", budget)
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)
}
