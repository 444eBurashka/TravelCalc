package com.example.travelcalc

import android.content.SharedPreferences
import androidx.room.withTransaction
import com.example.travelcalc.domain.*
import com.example.travelcalc.ui.Appearance
import com.example.travelcalc.ui.DisplayMode
import com.example.travelcalc.ui.Palette
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

internal class TripStore(
    private val db: TravelDatabase,
    private val preferences: SharedPreferences,
    private val legacyAppearance: SharedPreferences,
) {
    private val dao = db.dao()
    private val initialization = Mutex()
    private val ready = MutableStateFlow(false)

    val trips: Flow<List<Trip>> = flow {
        ready.first { it }
        emitAll(dao.observe().map { rows -> rows.map(TripRows::toDomain) })
    }.flowOn(Dispatchers.IO)

    private suspend fun initialize() {
        if (ready.value) return
        initialization.withLock {
            if (ready.value) return
            db.withTransaction {
                // Строка настроек отмечает законченный импорт даже после удаления последней поездки.
                if (dao.settings() == null) {
                    val old = TripRows.legacy(preferences.getString("trips", null), preferences.getString("trip", null))
                    val rows = old.mapIndexed { index, trip -> TripRows.fromDomain(trip, index) }
                    dao.saveTrips(rows.map { it.trip })
                    dao.saveExpenses(rows.flatMap { it.expenses })
                    dao.saveSettings(readAppearance().asRow())
                    check(dao.all().map(TripRows::toDomain) == old) { "Trip conversion failed" }
                    Timber.tag("TravelCalc").i("Room: verified %d imported trips", old.size)
                }
            }
            ready.value = true
        }
    }

    suspend fun load(): List<Trip> = withContext(Dispatchers.IO) {
        initialize()
        dao.all().map(TripRows::toDomain).also {
            Timber.tag("TravelCalc").i("Room: loaded %d trips", it.size)
        }
    }

    suspend fun get(id: TripId): Trip? = withContext(Dispatchers.IO) {
        initialize()
        dao.get(id.value)?.let(TripRows::toDomain)
    }

    suspend fun save(trips: List<Trip>, appearance: Appearance): List<Trip> {
        initialize()
        return db.withTransaction {
            val previous = dao.all().map(TripRows::toDomain)
            val keep = trips.map { it.id }.toSet()
            require(keep.size == trips.size)
            previous.filterNot { it.id in keep }.forEach { dao.delete(it.id.value) }
            trips.forEachIndexed { index, trip ->
                if (trip != previous.getOrNull(index)) writeTrip(trip, index)
            }
            dao.saveSettings(appearance.asRow())
            previous
        }
    }

    suspend fun upsert(trip: Trip) {
        initialize()
        db.withTransaction {
            writeTrip(trip, dao.get(trip.id.value)?.trip?.position ?: dao.nextPosition())
        }
    }

    private suspend fun writeTrip(trip: Trip, position: Int) {
        val row = TripRows.fromDomain(trip, position)
        val old = dao.get(row.trip.id)?.expenses.orEmpty().associateBy { it.id }
        dao.saveTrip(row.trip)
        val keep = row.expenses.map { it.id }.toSet()
        for (id in old.keys - keep) dao.deleteExpense(row.trip.id, id)
        dao.saveExpenses(row.expenses.filter { it != old[it.id] })
    }

    suspend fun delete(id: TripId) {
        initialize()
        dao.delete(id.value)
    }

    suspend fun appearance(): Appearance {
        initialize()
        val row = requireNotNull(dao.settings())
        return Appearance(Palette.valueOf(row.palette), DisplayMode.valueOf(row.mode), row.landscape)
    }

    private fun Appearance.asRow() = SettingsRow(1, palette.name, mode.name, landscape)

    private fun readAppearance(): Appearance {
        val prefs = if (preferences.contains("palette")) preferences else legacyAppearance
        return Appearance(
            Palette.entries.find { it.name == prefs.getString("palette", null) } ?: Palette.FOREST,
            DisplayMode.entries.find { it.name == prefs.getString("mode", null) } ?: DisplayMode.SYSTEM,
            prefs.getBoolean("landscape", true),
        )
    }
}
