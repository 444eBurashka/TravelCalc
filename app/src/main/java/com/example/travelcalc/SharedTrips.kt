package com.example.travelcalc

import com.example.travelcalc.domain.*
import org.json.JSONArray
import org.json.JSONObject

// Метки удалённых записей сохраняются, чтобы старый телефон не восстановил их.
internal data class SharedTrips(
    val trips: List<Trip> = emptyList(),
    val times: Map<String, Long> = emptyMap(),
) {
    private fun records(list: List<Trip>) = buildMap<String, Any> {
        for (t in list) {
            val k = t.id.value
            put("trip/$k", t.copy(expenses = emptyList(), budget = emptyList(), participants = emptyList()))
            t.expenses.forEach { put("expense/$k/${it.id.value}", it) }
            t.participants.forEach { put("person/$k/${it.id.value}", it) }
            t.budget.forEach { put("budget/$k/${it.id}", it) }
        }
    }

    fun edit(next: List<Trip>, now: Long): SharedTrips {
        val old = records(trips)
        val current = records(next)
        val stamps = times.toMutableMap()
        for (key in old.keys + current.keys) {
            if (old[key] != current[key]) stamps[key] = maxOf(now, (times[key] ?: 0L) + 1)
        }
        return SharedTrips(next, stamps)
    }

    fun merge(server: SharedTrips): SharedTrips {
        val local = records(trips)
        val remote = records(server.trips)
        val stamps = (server.times.keys + times.keys).associateWith {
            maxOf(times[it] ?: 0L, server.times[it] ?: 0L)
        }
        val values = (remote.keys + local.keys).associateWith {
            if ((times[it] ?: 0L) > (server.times[it] ?: 0L)) local[it] else remote[it]
        }
        val result = values.values.filterIsInstance<Trip>().map { t ->
            val k = t.id.value
            fun children(prefix: String) = values.filterKeys { it.startsWith("$prefix/$k/") }.values
            val expenses = children("expense").filterIsInstance<Expense>()
            val people = children("person").filterIsInstance<Participant>()
            val ids = people.map { it.id }.toSet()
            for (e in expenses) {
                val shares = when (val split = e.split) {
                    is ExpenseSplit.Equal -> split.participants
                    is ExpenseSplit.Exact -> split.amounts.keys
                }
                check(e.paidBy in ids && ids.containsAll(shares))
            }
            t.copy(participants = people, expenses = expenses,
                budget = children("budget").filterIsInstance<BudgetItem>())
        }
        return SharedTrips(result, stamps)
    }

    fun json() = JSONObject().put("version", 1).put("times", JSONObject(times))
        .put("trips", JSONArray(trips.map(TripRows::encode))).toString()

    companion object {
        fun parse(raw: String): SharedTrips {
            val root = JSONObject(raw)
            require(root.getInt("version") == 1)
            val items = root.getJSONArray("trips")
            val times = root.getJSONObject("times")
            val data = SharedTrips(List(items.length()) { TripRows.decode(items.getJSONObject(it)) },
                times.keys().asSequence().associateWith { times.getLong(it) })
            require(data.trips.distinctBy { it.id }.size == data.trips.size)
            require(data.records(data.trips).keys.all { (data.times[it] ?: 0) > 0 })
            return data
        }
    }
}
