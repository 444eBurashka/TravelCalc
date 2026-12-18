package com.example.travelcalc

import com.example.travelcalc.domain.Trip
import com.example.travelcalc.domain.TripId
import com.example.travelcalc.ui.Appearance
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Currency

class TripsReducerTest {
    private val trip = Trip(TripId("1"), "Казахстан", emptyList(), Currency.getInstance("RUB"))
    private val initial = TripsState(ready = true, trips = listOf(trip))

    @Test
    fun archiveChangesOnlyTheRequestedTripAndSendsASnapshot() {
        val other = trip.copy(id = TripId("2"))
        val before = initial.copy(trips = listOf(trip, other))
        val next = reduceTrips(before, TripAction.ToggleArchive(trip.id))
        assertEquals(listOf(trip.copy(archived = true), other), next.state.trips)
        assertFalse(before.trips.first().archived)
        assertEquals(TripCommand.Write(1, next.state.trips, initial.appearance), next.command)
    }

    @Test
    fun creationRequiresValidDraftAndIgnoresDoubleSubmit() {
        val invalid = initial.copy(draft = TripDraft("  ", "RUB"))
        val action = TripAction.Create(TripId("new"))
        assertNull(reduceTrips(invalid, action).command)
        val state = reduceTrips(initial.copy(draft = TripDraft("  Алтай  ")), action).state
        assertEquals("Алтай", state.trips.last().name)
        assertEquals(action.id, state.selected)
        assertNull(reduceTrips(state, action).command)
    }

    @Test
    fun lateReadCannotUndoNewerResponseOrLocalEdits() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val replies = mutableListOf<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = TripsController(scope) { request ->
                val read = request as TripCommand.Read
                val name = if (read.generation == 1L) {
                    first.await()
                    "Старые данные"
                } else {
                    second.await()
                    "Новые данные"
                }
                replies.add(name)
                TripAction.Loaded(read.generation, listOf(trip.copy(name = name)), Appearance())
            }
            controller.dispatch(TripAction.Load)
            second.complete(Unit)
            assertEquals("Новые данные", controller.state.value.trips.single().name)
            first.complete(Unit)
            // Без проверки номера последний пришедший ответ затёр бы новый список.
            assertEquals(listOf("Новые данные", "Старые данные"), replies)
            assertEquals("Новые данные", controller.state.value.trips.single().name)
            val loading = reduceTrips(initial, TripAction.Load).state
            val edited = reduceTrips(loading, TripAction.ToggleArchive(trip.id)).state
            assertEquals(edited, reduceTrips(edited, TripAction.LoadFailed(loading.generation)).state)
            assertEquals(edited, reduceTrips(edited, TripAction.Loaded(loading.generation, emptyList(), Appearance())).state)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun writeFailureKeepsLatestSnapshotForRetry() {
        val first = reduceTrips(initial, TripAction.ToggleArchive(trip.id)).state
        val second = reduceTrips(first, TripAction.ToggleArchive(trip.id)).state
        assertEquals(second, reduceTrips(second, TripAction.Saved(first.revision)).state)
        val failed = reduceTrips(second, TripAction.SaveFailed(second.revision)).state
        assertTrue(failed.saveFailed)
        val retry = reduceTrips(failed, TripAction.RetrySave)
        assertEquals(second.trips, (retry.command as TripCommand.Write).trips)
        assertFalse(reduceTrips(retry.state, TripAction.Saved(retry.state.revision)).state.dirty)
    }
}
