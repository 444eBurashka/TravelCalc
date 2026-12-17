package com.example.travelcalc.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.util.Currency
import org.junit.Assert.assertEquals
import org.junit.Test

class SettlementCalculatorTest {
    private val rub = Currency.getInstance("RUB")
    private val eur = Currency.getInstance("EUR")
    private val people = listOf("A", "B", "V", "G", "D").map {
        Participant(ParticipantId(it), it)
    }
    private val a = ParticipantId("A")
    private val b = ParticipantId("B")
    private val v = ParticipantId("V")
    private val g = ParticipantId("G")
    private val d = ParticipantId("D")

    @Test
    fun calculatesGroupTripAndExplainsShares() {
        val expenses = listOf(
            expense("1", "10000", a, ExpenseSplit.Equal(setOf(b, v, g, d))),
            expense("2", "5000", d, ExpenseSplit.Equal(setOf(v, g))),
            expense("3", "2000", v, ExpenseSplit.Exact(mapOf(a to BigDecimal("1000"), d to BigDecimal("1000")))),
            expense("4", "900", g, ExpenseSplit.Equal(setOf(g))),
        )
        val result = SettlementCalculator.calculate(trip(expenses)) as Settlement.Calculated

        assertEquals(listOf("9000.00", "-2500.00", "-3000.00", "-5000.00", "1500.00"),
            result.balances.map { it.net.amount.toPlainString() })
        assertEquals(listOf("2500.00", "3000.00", "3500.00", "1500.00"),
            result.transfers.map { it.amount.amount.toPlainString() })
        assertEquals(listOf(a, a, a, d), result.transfers.map { it.to })
        assertEquals(BigDecimal("2500.00"),
            result.expenses.first().shares.first().convertedAmount.amount)
    }

    @Test
    fun changingTripRateRecalculatesOldExpensesAndBalances() {
        val trip = trip(listOf(expense("1", "100", a, ExpenseSplit.Equal(setOf(b)), eur)))
        assertEquals(Settlement.MissingRates(setOf(eur)), SettlementCalculator.calculate(trip))

        val original = SettlementCalculator.calculate(trip.copy(rates = mapOf(eur to BigDecimal("91"))))
            as Settlement.Calculated
        val updated = SettlementCalculator.calculate(trip.copy(rates = mapOf(eur to BigDecimal("95"))))
            as Settlement.Calculated
        assertEquals(BigDecimal("9100.00"), original.transfers.single().amount.amount)
        assertEquals(BigDecimal("9500.00"), updated.transfers.single().amount.amount)
        assertEquals(BigDecimal("100"), updated.expenses.single().expense.cost.amount)
    }

    @Test
    fun roundedSharesSumToTheConvertedExpense() {
        val expense = expense("1", "1.00", a, ExpenseSplit.Equal(setOf(a, b, v)), eur)
        val trip = trip(listOf(expense)).copy(rates = mapOf(eur to BigDecimal("91.123")))
        val result = SettlementCalculator.calculate(trip) as Settlement.Calculated
        val breakdown = result.expenses.single()

        assertEquals(BigDecimal("91.12"), breakdown.convertedTotal.amount)
        assertEquals(breakdown.convertedTotal.amount, breakdown.shares.sumOf { it.convertedAmount.amount })
        assertEquals(BigDecimal("0.00"), result.balances.sumOf { it.net.amount })
    }

    private fun trip(expenses: List<Expense>) =
        Trip(TripId("trip"), "Trip", people, rub, expenses = expenses)

    private fun expense(
        id: String,
        amount: String,
        payer: ParticipantId,
        split: ExpenseSplit,
        currency: Currency = rub,
    ) = Expense(ExpenseId(id), "Expense $id", LocalDate.of(2026, 10, 7),
        Money(BigDecimal(amount), currency), payer, split)
}
