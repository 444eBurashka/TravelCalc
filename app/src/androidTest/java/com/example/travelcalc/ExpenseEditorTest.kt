package com.example.travelcalc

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

class ExpenseEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun reviewAndCustomColorSurviveEditing() {
        val currency = Currency.getInstance("RUB")
        val id = ParticipantId("test")
        val trip = Trip(TripId("test"), "Test", listOf(Participant(id, "Аня")), currency)
        val expense = Expense(ExpenseId("test"), "Чек", LocalDate.of(2026, 12, 18),
            Money(BigDecimal.TEN, currency), id, ExpenseSplit.Equal(setOf(id)))
        var saved: Expense? = null
        compose.setContent {
            TravelCalcTheme {
                TravelCalcScreen(trip.copy(expenses = listOf(expense)), { saved = it.expenses.single() }, {})
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("expense-test"))
        compose.onNodeWithText("Чек").performClick()
        val title = compose.onNodeWithTag("expenseTitle")
        val originalHeight = title.fetchSemanticsNode().size.height
        val text = "Билеты\nна автобус\nи экскурсия\nдля группы"
        title.performClick().performTextReplacement(text)
        compose.waitForIdle()
        assertTrue(title.fetchSemanticsNode().size.height > originalHeight)
        compose.onNodeWithText("Расход проверен").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Мятный").performScrollTo().performClick().assertIsSelected()
        fun openPicker() {
            compose.onNodeWithContentDescription("Свой цвет").performScrollTo()
                .performTouchInput { longClick() }
        }
        openPicker()
        compose.onNodeWithContentDescription("Палитра").performScrollTo().performTouchInput {
            swipe(topLeft + center * 0.3f, center)
        }
        val hex = compose.onNodeWithText("#", substring = true).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text
        assertNotEquals("#66DAB2", hex)
        compose.onNodeWithText("Готово").performScrollTo().performClick()
        openPicker()
        compose.onNodeWithText(hex).assertExists()
        compose.onNodeWithText("Отмена").performScrollTo().performClick()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("Карта"))
        compose.onNodeWithText("Карта").performClick()
        list.performScrollToNode(hasText("Сохранить расход"))
        compose.onNodeWithText("Сохранить расход").performClick()
        compose.runOnIdle {
            val result = requireNotNull(saved)
            assertEquals(text, result.title)
            assertTrue(result.reviewed)
            assertEquals(PaymentMethod.CARD, result.paymentMethod)
            assertEquals(hex, "#%06X".format(result.labelArgb and 0xFFFFFF))
            assertEquals(result.labelArgb, result.customArgb)
            assertEquals(expense.cost, result.cost)
        }
    }
}
