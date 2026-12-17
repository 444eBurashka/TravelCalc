package com.example.travelcalc

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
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

class TripNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val payer = ParticipantId("payer")
    private val rub = Currency.getInstance("RUB")
    private val trip = Trip(TripId("test"), "Маршрут", listOf(Participant(payer, "Анна")), rub)

    private fun expense(id: String, title: String) = Expense(
        ExpenseId(id), title, LocalDate.of(2026, 12, 18), Money(BigDecimal.TEN, rub),
        payer, ExpenseSplit.Equal(setOf(payer)),
    )

    @Test
    fun draftSurvivesRecreationAndDoubleTapOpensOneEditor() {
        val restore = StateRestorationTester(compose)
        restore.setContent { TravelCalcTheme { TravelCalcScreen(trip, {}, {}) } }
        compose.onNodeWithText("+  Добавить расход").performScrollTo().performTouchInput { doubleClick() }
        compose.onNodeWithTag("expenseTitle").performTextInput("Ужин")
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("expenseTitle").assertTextContains("Ужин")
        compose.onNodeWithText("← К поездке").performScrollTo().performClick()
        compose.onNodeWithText("+  Добавить расход").assertExists()
    }

    @Test
    fun swipeRevealsActionAndOnlyConfirmedRowDisappears() {
        val middle = expense("b", "Один\nДва\nТри\nЧетыре\nПять")
        val plan = BudgetItem("plan", "Ужин", "", "", BigDecimal.TEN, BudgetOutcome.Paid(middle.id))
        val current = mutableStateOf(trip.copy(
            expenses = listOf(expense("a", "Автобус"), middle, expense("c", "Кофе")),
            budget = listOf(plan),
        ))
        compose.setContent { TravelCalcTheme { TravelCalcScreen(current.value, { current.value = it }, {}) } }
        fun row(id: String): SemanticsNodeInteraction {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("expense-$id"))
            return compose.onNodeWithTag("expense-$id")
        }
        val shortHeight = row("c").fetchSemanticsNode().size.height
        assertTrue(row("b").fetchSemanticsNode().size.height > shortHeight)
        fun swipe() {
            row("b").performTouchInput { swipeLeft() }
            compose.onNodeWithText("Удалить").assertIsDisplayed().performClick()
        }
        swipe()
        compose.onNodeWithText("Отмена").performClick()
        compose.runOnIdle { assertEquals(3, current.value.expenses.size) }
        swipe()
        compose.onNodeWithText("Да, удалить").performClick()
        compose.runOnIdle {
            assertEquals(listOf("a", "c"), current.value.expenses.map { it.id.value })
            assertEquals(BudgetOutcome.Planned, current.value.budget.single().outcome)
        }
        compose.onNodeWithText("Удалить").assertDoesNotExist()
        row("a").assertExists()
        row("c").assertExists()
    }
}
