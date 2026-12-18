package com.example.travelcalc

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelcalc.domain.*
import com.example.travelcalc.ui.Palette
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.time.LocalDate
import java.util.UUID

class TravelDatabaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "travel-test-${UUID.randomUUID()}"
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun createVersionOne() {
        val path = "${TravelDatabase::class.java.name}/1.json"
        val schema = instrumentation.context.assets.open(path).bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("database")
        }
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            val tables = schema.getJSONArray("entities")
            for (index in 0 until tables.length()) {
                val table = tables.getJSONObject(index)
                db.execSQL(table.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName")))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) db.execSQL(setup.getString(index))
            db.version = schema.getInt("version")
        }
    }

    @After
    fun cleanup() {
        context.deleteDatabase(name)
        context.deleteSharedPreferences(name)
    }

    @Test
    fun upgradePreservesDatesAmountsAndCascade() = runBlocking {
        val dates = listOf("2024-02-29", "2026-01-01", "1969-12-31")
        createVersionOne()
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            assertEquals(1, old.version)
            old.execSQL("INSERT INTO settings VALUES (1, 'SEA', 'DARK', 1)")
            old.execSQL("""INSERT INTO trips VALUES ('t', 0, 'Урал', 'RUB', 1, '[{"id":"a","name":"Аня"}]', '{}', '[]')""")
            dates.forEachIndexed { index, date ->
                old.execSQL("""INSERT INTO expenses VALUES ('t', ?, ?, ?, 'Обед', '123.45', 'RUB', 'a',
                    '{"shares":[{"id":"a"}],"equal":true}')""", arrayOf<Any>("e$index", index, date))
            }
        }
        val db = TravelDatabase.open(context, name)
        try {
            val store = TripStore(db, prefs, prefs)
            val trip = store.load().single()
            assertEquals(3, db.openHelper.readableDatabase.version)
            assertTrue(trip.stops.isEmpty())
            assertTrue(trip.archived)
            assertEquals(Palette.SEA, store.appearance().palette)
            assertEquals(dates, trip.expenses.map { it.date.toString() })
            assertEquals("123.45", trip.expenses.first().cost.amount.toPlainString())
            assertEquals(-1L, db.dao().expense("t", "e2")?.epochDay)
            store.delete(trip.id)
            assertNull(db.dao().expense("t", "e0"))
        } finally {
            db.close()
        }
    }

    @Test
    fun importsOnceAndPersistsEditsAcrossReopen() = runBlocking {
        val json = JSONObject("""{"id":"t","name":"Балканы","currency":"RUB","archived":false,
          "people":[{"id":"a","name":"Аня"},{"id":"b","name":"Борис"}],"rates":{"EUR":"95.125"},
          "expenses":[{"id":"e","date":"2026-10-07","title":"Музей","amount":"10.20","currency":"EUR",
          "payer":"a","equal":false,"shares":[{"id":"a","amount":"6.20"},{"id":"b","amount":"4.00"}],
          "reviewed":true,"paymentMethod":"CARD","customArgb":-123,"labelArgb":-123}],
          "budget":[{"id":"p","title":"Вход","category":"Досуг","stage":"Сербия","planned":"1000",
          "status":"paid","expenseId":"e"}]}""")
        val original = JSONArray().put(json).toString()
        prefs.edit().putString("trips", original).commit()
        val expected = TripRows.legacy(original, null).single()
        val city = Place("1", "Белград", "RS", 44.8, 20.45)
        val modified = expected.copy(stops = listOf(city), expenses = listOf(
            expected.expenses.single().copy(date = LocalDate.of(2026, 10, 8), place = city)))
        val db = TravelDatabase.open(context, name)
        try {
            val store = TripStore(db, prefs, prefs)
            assertEquals(expected, store.load().single())
            store.upsert(modified)
            assertEquals(modified, store.trips.first().single())
        } finally {
            db.close()
        }
        val reopened = TravelDatabase.open(context, name)
        try {
            val store = TripStore(reopened, prefs, prefs)
            assertEquals(modified, store.get(expected.id))
            store.delete(expected.id)
            assertTrue(TripStore(reopened, prefs, prefs).load().isEmpty())
        } finally {
            reopened.close()
        }
    }
}
