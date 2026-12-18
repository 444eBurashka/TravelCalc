package com.example.travelcalc.ui

import android.content.res.AssetManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.*
import kotlinx.coroutines.*

private data class CityEntry(val place: Place, val key: String, val aliases: String)
private var catalog: List<CityEntry>? = null

private fun String.searchKey() = lowercase().replace('ё', 'е')

private suspend fun cities(assets: AssetManager, input: String): List<Place> = withContext(Dispatchers.Default) {
    val entries = catalog ?: assets.open("geo/cities.tsv").bufferedReader().useLines { lines ->
        lines.map { line ->
            val parts = line.split('\t')
            val city = Place(parts[0], parts[1], parts[2], parts[3].toDouble(), parts[4].toDouble())
            CityEntry(city, city.city.searchKey(), " " + parts[5].searchKey())
        }.toList()
    }.also { catalog = it }
    val query = input.trim().searchKey()
    val matches = entries.asSequence().filter { it.key.startsWith(query) || it.aliases.contains(" $query") }
    matches.take(40).sortedBy { it.key != query && !(it.aliases + " ").contains(" $query ") }
        .take(20).map { it.place }.toList()
}

@Composable
internal fun CityPicker(trip: Trip, cancel: () -> Unit, select: (Place) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val assets = LocalContext.current.assets
    val recent = remember(trip) {
        (trip.stops + trip.expenses.asReversed().mapNotNull { it.place }).distinctBy { it.id }
    }
    val results by produceState<List<Place>?>(null, query, recent) {
        value = null
        if (query.trim().length < 2) value = recent
        else {
            delay(180)
            value = cities(assets, query)
        }
    }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("Выбрать город") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("citySearch"),
                    label = { Text("Город на русском или латыни") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                when {
                    results == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    query.trim().length < 2 -> Text(if (recent.isEmpty()) "Введите хотя бы две буквы" else "В этой поездке")
                    results.isNullOrEmpty() -> Text("Город не найден. Попробуйте другое написание.")
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(results.orEmpty(), key = { it.id }) { place ->
                        Surface(onClick = { select(place) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(vertical = 10.dp)) {
                                Text(place.city, style = MaterialTheme.typography.titleMedium)
                                Text(listOfNotNull(place.countryName, place.currency?.currencyCode).joinToString(" · "))
                            }
                        }
                    }
                }
                Text("GeoNames · CC BY 4.0", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(cancel) { Text("Закрыть") } },
    )
}

@Composable
internal fun ExpenseLocation(trip: Trip, place: Place?, change: (Place?) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    OutlinedButton({ picking = true }, Modifier.fillMaxWidth().testTag("expenseCity")) {
        Text(place?.let { "${it.city} · ${it.countryName}" } ?: "Указать город")
    }
    if (place != null) TextButton({ change(null) }) { Text("Убрать место") }
    if (picking) CityPicker(trip, { picking = false }) {
        change(it)
        picking = false
    }
}
