package com.example.travelcalc.domain

import java.io.Serializable
import java.util.Currency
import java.util.Locale

data class Place(
    val id: String,
    val city: String,
    val country: String,
    val latitude: Double,
    val longitude: Double,
) : Serializable {
    private val locale get() = Locale.forLanguageTag("und-$country")
    val countryName: String get() = locale.getDisplayCountry(Locale.forLanguageTag("ru")).ifBlank { country }
    val currency: Currency? get() = when (country) {
        "XK", "ME" -> Currency.getInstance("EUR")
        else -> runCatching { Currency.getInstance(locale) }.getOrNull()
    }
}

fun Trip.visits(): List<Place> {
    if (stops.isNotEmpty()) return stops
    val route = mutableListOf<Place>()
    for (expense in expenses.sortedBy { it.date }) {
        val place = expense.place ?: continue
        if (route.lastOrNull()?.id != place.id) route.add(place)
    }
    return route
}
