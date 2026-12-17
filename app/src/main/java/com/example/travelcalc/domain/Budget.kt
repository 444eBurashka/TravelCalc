package com.example.travelcalc.domain

import java.math.BigDecimal
import java.math.RoundingMode

sealed interface BudgetOutcome {
    data object Planned : BudgetOutcome
    data object Free : BudgetOutcome
    data class Paid(val expenseId: ExpenseId) : BudgetOutcome
}

data class BudgetItem(
    val id: String,
    val title: String,
    val category: String,
    val stage: String,
    val plannedAmount: BigDecimal,
    val outcome: BudgetOutcome = BudgetOutcome.Planned,
)

data class BudgetRow(
    val title: String,
    val category: String,
    val stage: String,
    val planned: BigDecimal,
    val actual: BigDecimal?,
    val missingRate: Boolean = false,
)

data class BudgetTotals(
    val planned: BigDecimal,
    val actual: BigDecimal,
    val variance: BigDecimal,
    val pendingCount: Int,
    val missingRateCount: Int,
)

object BudgetCalculator {
    fun rows(trip: Trip): List<BudgetRow> {
        val expenses = trip.expenses.associateBy { it.id }
        val linkedExpenses = trip.budget.mapNotNull { (it.outcome as? BudgetOutcome.Paid)?.expenseId }.toSet()

        fun actual(expense: Expense): BigDecimal? {
            val rate = if (expense.cost.currency == trip.settlementCurrency) BigDecimal.ONE
                else trip.rates[expense.cost.currency] ?: return null
            return (expense.cost.amount * rate)
                .setScale(trip.settlementCurrency.defaultFractionDigits, RoundingMode.HALF_UP)
        }

        val planned = trip.budget.map { item ->
            val expense = (item.outcome as? BudgetOutcome.Paid)?.let { expenses[it.expenseId] }
            val amount = when {
                item.outcome == BudgetOutcome.Free -> BigDecimal.ZERO
                expense != null -> actual(expense)
                else -> null
            }
            BudgetRow(item.title, item.category.ifBlank { expense?.category.orEmpty() }, item.stage.ifBlank { expense?.stage.orEmpty() }, item.plannedAmount, amount,
                missingRate = expense != null && amount == null)
        }
        val unplanned = trip.expenses.filterNot { it.id in linkedExpenses }.map { expense ->
            val amount = actual(expense)
            BudgetRow(expense.title, expense.category, expense.stage, BigDecimal.ZERO, amount, missingRate = amount == null)
        }
        return planned + unplanned
    }

    fun totals(rows: List<BudgetRow>): BudgetTotals {
        val actual = rows.mapNotNull { it.actual }.sumOf { it }
        val recordedPlan = rows.filter { it.actual != null }.sumOf { it.planned }
        return BudgetTotals(
            planned = rows.sumOf { it.planned },
            actual = actual,
            variance = actual - recordedPlan,
            pendingCount = rows.count { it.actual == null && !it.missingRate },
            missingRateCount = rows.count { it.missingRate },
        )
    }
}
