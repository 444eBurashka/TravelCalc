package com.example.travelcalc

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelcalc.ui.PersonalizedTheme
import com.example.travelcalc.ui.TripsScreen
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class TripsScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun createArchiveAndRestoreThroughTheRealService() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = "test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(key, Context.MODE_PRIVATE)
        val db = TravelDatabase.open(context, key)
        val store = TripStore(db, prefs, prefs)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val repository = TripsRepository(store, DemoBackend(0), scope)
        val service = TripsService(repository, context.contentResolver, Dispatchers.IO)
        try {
            val controller = TripsController(scope, service::execute)
            compose.setContent {
                val state by controller.state.collectAsState()
                PersonalizedTheme(state.appearance) { TripsScreen(state, controller::dispatch) }
            }
            compose.waitUntil(5000) { controller.state.value.ready }
            compose.onNodeWithText("+  Новая поездка").performScrollTo().performClick()
            compose.onNodeWithText("Название").performTextInput("Урал")
            compose.onNodeWithText("Создать").performClick()
            compose.onNodeWithText("← Поездки").performClick()
            fun clickInList(label: String) {
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
                compose.onNodeWithText(label).performClick()
            }
            clickInList("В архив")
            compose.waitUntil(5000) { !controller.state.value.dirty }
            assertTrue(runBlocking { store.load().single().archived })
            clickInList("Архив")
            clickInList("Вернуть в активные")
            compose.waitUntil(5000) { !controller.state.value.dirty }
            val saved = runBlocking { TripStore(db, prefs, prefs).load().single() }
            assertEquals("Урал", saved.name)
            assertFalse(saved.archived)
        } finally {
            scope.cancel()
            db.close()
            context.deleteDatabase(key)
            context.deleteSharedPreferences(key)
        }
    }
}
