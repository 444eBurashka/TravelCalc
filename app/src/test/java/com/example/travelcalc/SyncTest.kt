package com.example.travelcalc

import com.example.travelcalc.domain.*
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.*

class SyncTest {
    private val rub = Currency.getInstance("RUB")
    private val who = ParticipantId("a")
    private val trip = Trip(TripId("one"), "Тест", listOf(Participant(who, "А")), rub,
        stops = listOf(Place("1", "Москва", "RU", 55.75, 37.61)))
    private fun expense(id: String) = Expense(ExpenseId(id), id, LocalDate.of(2026, 1, 1),
        Money(100.toBigDecimal(), rub), who, ExpenseSplit.Equal(setOf(who)))
    private val base = SharedTrips().edit(listOf(trip), 1)
    private fun response(code: Int, body: String = "{}") = MockResponse().setResponseCode(code).setBody(body)
    private val info = """{"private":true,"full_name":"$DATA_REPO"}"""

    @Test fun qrRoundTrip() {
        val token = "github_pat_" + "x".repeat(82)
        val bits = Pairing.matrix(token)
        val pixels = IntArray(bits.width * bits.height) {
            if (bits[it % bits.width, it / bits.width]) -16777216 else -1
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bits.width, bits.height, pixels)))
        assertEquals(token, Pairing.parse(QRCodeReader().decode(bitmap).text))
        assertNull(Pairing.parse("https://example.com/$token"))
    }

    @Test fun offlineEditsAndDeletion() {
        val a = expense("a")
        val b = expense("b")
        val left = base.edit(listOf(trip.copy(expenses = listOf(a))), 2)
        val right = base.edit(listOf(trip.copy(expenses = listOf(b))), 3)
        val both = SharedTrips.parse(left.json()).merge(right)
        assertEquals(setOf(a, b), both.trips.single().expenses.toSet())
        val newer = left.edit(listOf(trip.copy(expenses = listOf(a.copy(title = "новый")))), 5)
        val older = left.edit(listOf(trip.copy(expenses = listOf(a.copy(title = "старый")))), 4)
        assertEquals("новый", older.merge(newer).trips.single().expenses.single().title)
        assertEquals(trip, newer.merge(left.edit(listOf(trip), 6)).trips.single())
        assertTrue(left.merge(base.edit(emptyList(), 7)).trips.isEmpty())
    }

    @Test fun twoClientsAndConflict() = runBlocking {
        MockWebServer().use { http ->
            val first = GitHubSync("fake", http.url("/").toString())
            val second = GitHubSync("fake", http.url("/").toString())
            http.enqueue(response(200, info))
            http.enqueue(response(404))
            http.enqueue(response(201))
            assertEquals(base, first.exchange(base))
            assertEquals("Bearer fake", http.takeRequest().getHeader("Authorization"))
            assertEquals("GET", http.takeRequest().method)
            val write = http.takeRequest()
            assertEquals("PUT", write.method)
            val file = JSONObject(write.body.readUtf8()).put("encoding", "base64")
            fun fetch(sha: String) {
                http.enqueue(response(200, info))
                http.enqueue(response(200, file.put("sha", sha).toString()))
            }
            fetch("1")
            val copy = second.exchange(SharedTrips())
            assertEquals(base, copy)
            http.takeRequest()
            http.takeRequest()
            fetch("1")
            http.enqueue(response(409))
            fetch("2")
            http.enqueue(response(200))
            val archived = copy.edit(listOf(trip.copy(archived = true)), 9)
            assertEquals(archived, second.exchange(archived))
            repeat(5) { http.takeRequest() }
            assertEquals("2", JSONObject(http.takeRequest().body.readUtf8()).getString("sha"))
        }
    }

    @Test fun noWritesOnError() = runBlocking {
        MockWebServer().use { http ->
            val client = GitHubSync("fake", http.url("/").toString())
            for (reply in listOf(response(401), response(500), response(200, info.replace("true","false")))) {
                http.enqueue(reply)
                assertTrue(runCatching { client.exchange(base) }.exceptionOrNull() is SyncIssue)
                assertEquals("GET", http.takeRequest().method)
            }
            assertEquals(3, http.requestCount)
        }
    }
}
