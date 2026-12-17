package com.example.travelcalc.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

data class ExpenseShare(
    val participant: ParticipantId,
    val originalAmount: Money,
    val convertedAmount: Money,
)

data class ExpenseBreakdown(
    val expense: Expense,
    val rate: BigDecimal,
    val convertedTotal: Money,
    val shares: List<ExpenseShare>,
)

data class ParticipantBalance(val participant: Participant, val paid: Money, val share: Money) {
    val net: Money get() = Money(paid.amount - share.amount, paid.currency)
}

data class Transfer(val from: ParticipantId, val to: ParticipantId, val amount: Money)

sealed interface Settlement {
    data class MissingRates(val currencies: Set<Currency>) : Settlement

    data class Calculated(
        val expenses: List<ExpenseBreakdown>,
        val balances: List<ParticipantBalance>,
        val transfers: List<Transfer>,
    ) : Settlement
}

object SettlementCalculator {
    fun calculate(trip: Trip): Settlement {
        val currency = trip.settlementCurrency
        val missing = trip.expenses.map { it.cost.currency }
            .filter { it != currency && it !in trip.rates }
            .toSet()
        if (missing.isNotEmpty()) return Settlement.MissingRates(missing)

        val paid = trip.participants.associate { it.id to BigDecimal.ZERO }.toMutableMap()
        val shares = paid.toMutableMap()
        val breakdowns = trip.expenses.map { expense ->
            require(expense.paidBy in paid) { "Payer must belong to the trip" }
            val portions = split(expense)
            require(portions.keys.all { it in shares }) { "Everyone in the split must belong to the trip" }
            val rate = if (expense.cost.currency == currency) BigDecimal.ONE
                else trip.rates.getValue(expense.cost.currency)
            val convertedTotal = convert(expense.cost.amount, rate, currency)
            paid[expense.paidBy] = paid.getValue(expense.paidBy) + convertedTotal.amount

            // Round cumulative amounts so that the converted shares add up to the converted total.
            var originalSubtotal = BigDecimal.ZERO
            var convertedSubtotal = BigDecimal.ZERO
            val details = portions.map { (id, amount) ->
                originalSubtotal += amount
                val nextSubtotal = convert(originalSubtotal, rate, currency).amount
                val convertedShare = nextSubtotal - convertedSubtotal
                convertedSubtotal = nextSubtotal
                shares[id] = shares.getValue(id) + convertedShare
                ExpenseShare(id, Money(amount, expense.cost.currency), Money(convertedShare, currency))
            }
            ExpenseBreakdown(expense, rate, convertedTotal, details)
        }
        val balances = trip.participants.map { person ->
            ParticipantBalance(
                person,
                Money(paid.getValue(person.id), currency),
                Money(shares.getValue(person.id), currency),
            )
        }
        return Settlement.Calculated(breakdowns, balances, transfers(balances, currency))
    }

    private fun split(expense: Expense): Map<ParticipantId, BigDecimal> {
        val cost = expense.cost
        return when (val split = expense.split) {
            is ExpenseSplit.Equal -> {
                require(split.participants.isNotEmpty()) { "Choose at least one participant" }
                val digits = cost.currency.defaultFractionDigits
                val units = cost.amount.movePointRight(digits)
                val count = BigDecimal.valueOf(split.participants.size.toLong())
                val (base, remainder) = units.divideAndRemainder(count)
                split.participants.sortedBy { it.value }.mapIndexed { index, id ->
                    val extra = if (index < remainder.intValueExact()) BigDecimal.ONE else BigDecimal.ZERO
                    id to (base + extra).movePointLeft(digits)
                }.toMap()
            }
            is ExpenseSplit.Exact -> {
                require(split.amounts.isNotEmpty() && split.amounts.values.all { it.signum() > 0 }) {
                    "Enter positive shares"
                }
                split.amounts.values.forEach { Money(it, cost.currency) }
                require(split.amounts.values.fold(BigDecimal.ZERO, BigDecimal::add).compareTo(cost.amount) == 0) {
                    "Shares must sum to the expense total"
                }
                split.amounts.toSortedMap(compareBy { it.value })
            }
        }
    }

    private fun convert(amount: BigDecimal, rate: BigDecimal, currency: Currency): Money =
        Money((amount * rate).setScale(currency.defaultFractionDigits, RoundingMode.HALF_UP), currency)

    private data class Outstanding(val id: ParticipantId, var amount: BigDecimal)

    private fun transfers(balances: List<ParticipantBalance>, currency: Currency): List<Transfer> {
        val debtors = balances.filter { it.net.amount.signum() < 0 }
            .map { Outstanding(it.participant.id, it.net.amount.abs()) }
        val creditors = balances.filter { it.net.amount.signum() > 0 }
            .map { Outstanding(it.participant.id, it.net.amount) }

        return buildList {
            var debtorIndex = 0
            var creditorIndex = 0
            while (debtorIndex < debtors.size && creditorIndex < creditors.size) {
                val debtor = debtors[debtorIndex]
                val creditor = creditors[creditorIndex]
                val amount = debtor.amount.min(creditor.amount)
                add(Transfer(debtor.id, creditor.id, Money(amount, currency)))
                debtor.amount -= amount
                creditor.amount -= amount
                if (debtor.amount.signum() == 0) debtorIndex++
                if (creditor.amount.signum() == 0) creditorIndex++
            }
        }
    }
}
