package com.example.travelcalc.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.util.Currency
import org.junit.Assert.assertEquals
import org.junit.Test

class BudgetCalculatorTest {
    private val rub = Currency.getInstance("RUB")
    private val eur = Currency.getInstance("EUR")
    private val person = Participant(ParticipantId("a"), "A")
    private val expense = Expense(
        ExpenseId("e"), "Hotel", LocalDate.of(2026, 10, 7),
        Money(BigDecimal("10"), eur), person.id, ExpenseSplit.Equal(setOf(person.id)),
    )
    private val trip = Trip(
        TripId("t"), "Trip", listOf(person), rub, expenses = listOf(expense),
        budget = listOf(
            BudgetItem("1", "Museum", "Tickets", "Day 1", BigDecimal("1200"), BudgetOutcome.Free),
            BudgetItem("2", "Hotel", "Lodging", "Day 1", BigDecimal("1000"), BudgetOutcome.Paid(expense.id)),
            BudgetItem("3", "Bus", "Transport", "Day 2", BigDecimal("500")),
        ),
    )

    @Test
    fun freeAndPendingAreDistinctAndLinkedPaymentIsCountedOnce() {
        val rows = BudgetCalculator.rows(trip.copy(rates = mapOf(eur to BigDecimal("95"))))
        val totals = BudgetCalculator.totals(rows)
        assertEquals(3, rows.size)
        assertEquals(BigDecimal("2700"), totals.planned)
        assertEquals(BigDecimal("950.00"), totals.actual)
        assertEquals(BigDecimal("-1250.00"), totals.variance)
        assertEquals(1, totals.pendingCount)
    }

    @Test
    fun missingRateDoesNotTurnPaymentIntoFreeExpense() {
        val totals = BudgetCalculator.totals(BudgetCalculator.rows(trip))
        assertEquals(1, totals.missingRateCount)
        assertEquals(1, totals.pendingCount)
        assertEquals(BigDecimal("-1200"), totals.variance)
    }
}
