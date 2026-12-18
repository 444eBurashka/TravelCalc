package com.example.travelcalc

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelcalc.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.Currency
import java.util.UUID

class RepositoryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun offlineEditSurvivesRecreationWithoutRepeatingSnackbar() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = "test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(key, Context.MODE_PRIVATE)
        val db = TravelDatabase.open(context, key)
        val store = TripStore(db, prefs, prefs)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val repository = TripsRepository(store, DemoBackend(failEvery = 2), scope)
        val service = TripsService(repository, context.contentResolver, Dispatchers.IO)
        val controller = TripsController(scope, service::execute)
        val factory = viewModelFactory { initializer { TripsViewModel(controller, repository) } }
        val scenario = compose.activityRule.scenario
        fun attach() {
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity, factory)[TripsViewModel::class.java]
                activity.setContent { TripsContent(model) }
            }
        }
        try {
            attach()
            compose.waitUntil(5000) { controller.state.value.ready }
            val trip = Trip(TripId("demo"), "Тестовая поездка", emptyList(), Currency.getInstance("RUB"))
            runBlocking { repository.save(trip) }
            compose.waitUntil(5000) { controller.state.value.trips == listOf(trip) }
            compose.onNodeWithText(trip.name).performScrollTo().assertIsDisplayed()
            val updated = trip.copy(name = "Обновлённая поездка")
            runBlocking { repository.save(updated) }
            val warning = hasText("Учебный сервер недоступен", substring = true)
            compose.waitUntil(5000) { compose.onAllNodes(warning).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(warning).assertIsDisplayed()
            compose.onNodeWithText(updated.name).assertExists()
            assertEquals(updated, runBlocking { TripStore(db, prefs, prefs).get(trip.id) })
            scenario.recreate()
            attach()
            compose.waitForIdle()
            compose.onNodeWithText(updated.name).performScrollTo().assertIsDisplayed()
            compose.onNode(warning).assertDoesNotExist()
            runBlocking {
                repository.delete(trip.id)
                assertNull(repository.get(trip.id))
                assertTrue(repository.trips.first().isEmpty())
            }
            compose.waitUntil(5000) { controller.state.value.trips.isEmpty() }
            compose.onNodeWithText(updated.name).assertDoesNotExist()
        } finally {
            scope.cancel()
            db.close()
            context.deleteDatabase(key)
            context.deleteSharedPreferences(key)
        }
    }
}
