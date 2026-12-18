package com.example.travelcalc.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.util.Currency

@JvmInline
value class ParticipantId(val value: String)

@JvmInline
value class ExpenseId(val value: String)

@JvmInline
value class TripId(val value: String)

data class Participant(val id: ParticipantId, val name: String)

data class Money(val amount: BigDecimal, val currency: Currency) {
    init {
        require(currency.defaultFractionDigits >= 0) { "Unsupported currency: $currency" }
        require(amount.stripTrailingZeros().scale() <= currency.defaultFractionDigits) {
            "Too many decimal places for $currency"
        }
    }
}

sealed interface ExpenseSplit {
    data class Equal(val participants: Set<ParticipantId>) : ExpenseSplit
    data class Exact(val amounts: Map<ParticipantId, BigDecimal>) : ExpenseSplit
}

enum class PaymentMethod { UNSPECIFIED, CARD, CASH }

data class Expense(
    val id: ExpenseId,
    val title: String,
    val date: LocalDate,
    val cost: Money,
    val paidBy: ParticipantId,
    val split: ExpenseSplit,
    val category: String = "",
    val stage: String = "",
    val reviewed: Boolean = false,
    val paymentMethod: PaymentMethod = PaymentMethod.UNSPECIFIED,
    val labelArgb: Int = -1,
    val customArgb: Int? = null,
    val place: Place? = null,
) {
    init {
        require(cost.amount.signum() > 0) { "A paid expense must have a positive amount" }
    }
}

data class Trip(
    val id: TripId,
    val name: String,
    val participants: List<Participant>,
    val settlementCurrency: Currency,
    // Each rate expresses the value of one foreign currency unit in the settlement currency.
    val rates: Map<Currency, BigDecimal> = emptyMap(),
    val expenses: List<Expense> = emptyList(),
    val budget: List<BudgetItem> = emptyList(),
    val archived: Boolean = false,
    val stops: List<Place> = emptyList(),
) {
    init {
        require(settlementCurrency.defaultFractionDigits >= 0)
        require(participants.map { it.id }.toSet().size == participants.size) {
            "Duplicate participant ID"
        }
        require(expenses.map { it.id }.toSet().size == expenses.size) {
            "Duplicate expense ID"
        }
        require(rates.values.all { it.signum() > 0 }) { "Rates must be positive" }
    }
}
