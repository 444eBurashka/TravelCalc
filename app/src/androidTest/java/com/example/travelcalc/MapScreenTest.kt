package com.example.travelcalc

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.travelcalc.domain.*
import com.example.travelcalc.ui.TravelCalcScreen
import com.example.travelcalc.ui.theme.TravelCalcTheme
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Currency
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MapScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun routeSearchAndExpenseFromMap() {
        val rub = Currency.getInstance("RUB")
        val payer = ParticipantId("payer")
        val belgrade = Place("792680", "Belgrade", "RS", 44.80401, 20.46513)
        val expense = Expense(ExpenseId("meal"), "Обед", LocalDate.of(2026, 10, 7),
            Money(BigDecimal("1000"), Currency.getInstance("RSD")), payer,
            ExpenseSplit.Equal(setOf(payer)), place = belgrade)
        var trip by mutableStateOf(Trip(TripId("t"), "Балканы", listOf(Participant(payer, "Анна")), rub,
            rates = mapOf(expense.cost.currency to BigDecimal("0.8")), expenses = listOf(expense)))
        compose.setContent {
            TravelCalcTheme { TravelCalcScreen(trip, { trip = it }, {}) }
        }
        compose.onNodeWithText("Карта").performClick()
        compose.onNodeWithTag("routeMap").assertIsDisplayed().performTouchInput { click(center) }
        compose.onNodeWithText("Обед · 07.10.2026", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Закрыть").performClick()
        compose.onNodeWithText("+ Остановка").performScrollTo().performClick()
        compose.onNodeWithTag("citySearch").performTextInput("Будва")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Budva").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Budva").performClick()
        compose.runOnIdle {
            assertEquals(listOf("RS", "ME"), trip.stops.map { it.country })
            assertEquals("EUR", trip.stops.last().currency?.currencyCode)
        }
        fun scrollTo(matcher: SemanticsMatcher) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(matcher)
        }
        val firstStop = hasText("1. Belgrade", substring = true)
        scrollTo(firstStop)
        compose.onNode(firstStop).performClick()
        scrollTo(hasText("Обед"))
        compose.onNodeWithText("Обед").performClick()
        scrollTo(hasTestTag("expenseCity"))
        compose.onNodeWithTag("expenseCity").assertTextContains("Belgrade", substring = true)
        assertEquals("RSD", belgrade.currency?.currencyCode)
    }
}
