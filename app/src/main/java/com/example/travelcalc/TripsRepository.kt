package com.example.travelcalc

import com.example.travelcalc.domain.Trip
import com.example.travelcalc.domain.TripId
import com.example.travelcalc.ui.Appearance
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.io.IOException

internal interface TripsBackend {
    suspend fun load(): List<Trip>
    suspend fun save(trip: Trip)
    suspend fun delete(id: TripId)
}

// Учебный сервер живёт в памяти процесса. Тестовые сбои затрагивают только его копию.
internal class DemoBackend(private val failEvery: Int) : TripsBackend {
    private val trips = linkedMapOf<TripId, Trip>()
    private var writes = 0

    override suspend fun load(): List<Trip> {
        Timber.tag("TravelCalc").d("DemoBackend.load()")
        delay(150)
        return trips.values.toList()
    }

    override suspend fun save(trip: Trip) {
        Timber.tag("TravelCalc").d("DemoBackend.save(id=%s)", trip.id.value)
        delay(150)
        writes++
        if (failEvery > 0 && writes % failEvery == 0) throw IOException("Demo backend unavailable")
        trips[trip.id] = trip
    }

    override suspend fun delete(id: TripId) {
        Timber.tag("TravelCalc").d("DemoBackend.delete(id=%s)", id.value)
        delay(150)
        trips.remove(id)
    }
}

internal sealed interface TripsEvent {
    data object SyncFailed : TripsEvent
}

internal class TripsRepository(
    private val cache: TripStore,
    private val backend: TripsBackend?,
    scope: CoroutineScope,
    private val sync: SyncManager? = null,
) {
    private val changes = Mutex()
    private val notifications = Channel<TripsEvent>(Channel.UNLIMITED)
    val events = notifications.receiveAsFlow()
    val trips: Flow<List<Trip>> = cache.trips

    // Сеть получает полные снимки по порядку. Следующий снимок повторит
    // неотправленные изменения, даже если пользователь редактировал другую поездку.
    private val pending = Channel<List<Trip>>(Channel.CONFLATED)

    init {
        if (backend != null) scope.launch {
            var remote: MutableMap<TripId, Trip>? = null
            for (snapshot in pending) {
                try {
                    val known = remote ?: backend.load().associateBy { it.id }.toMutableMap().also { remote = it }
                    val local = snapshot.associateBy { it.id }
                    for (id in known.keys - local.keys) {
                        backend.delete(id)
                        known.remove(id)
                    }
                    for (trip in snapshot) {
                        if (known[trip.id] == trip) continue
                        backend.save(trip)
                        known[trip.id] = trip
                    }
                } catch (failure: IOException) {
                    Timber.tag("TravelCalc").w(failure, "Demo sync failed")
                    notifications.send(TripsEvent.SyncFailed)
                }
            }
        }
    }

    private fun changed(trips: List<Trip>) {
        if (sync == null) pending.trySend(trips) else {
            runCatching { requireNotNull(sync).current(trips) }.onFailure { notifications.trySend(TripsEvent.SyncFailed) }
            sync.automatic()
        }
    }

    suspend fun snapshot() = changes.withLock { requireNotNull(sync).current(cache.load()) }

    suspend fun applyRemote(before: SharedTrips, result: SharedTrips) = changes.withLock {
        val manager = requireNotNull(sync)
        if (cache.load() != before.trips) {
            manager.request()
        } else {
            if (result.trips != before.trips) cache.save(result.trips, cache.appearance())
            manager.record(result)
        }
    }

    suspend fun load(): List<Trip> = cache.load()

    suspend fun appearance() = cache.appearance()
    suspend fun get(id: TripId) = cache.get(id)

    suspend fun saveAll(trips: List<Trip>, appearance: Appearance) {
        changes.withLock {
            val previous = cache.save(trips, appearance)
            if (previous != trips) changed(trips)
        }
    }

    suspend fun save(trip: Trip) {
        changes.withLock {
            cache.upsert(trip)
            changed(cache.load())
        }
    }

    suspend fun delete(id: TripId) {
        changes.withLock {
            cache.delete(id)
            changed(cache.load())
        }
    }
}
