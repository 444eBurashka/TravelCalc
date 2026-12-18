package com.example.travelcalc.ui

import android.util.Xml
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.travelcalc.domain.Trip
import kotlinx.coroutines.*
import org.xmlpull.v1.XmlPullParser
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL
import java.util.Currency

private data class Bulletin(val date: String, val rates: Map<Currency, BigDecimal>)

private suspend fun loadRates(base: Currency): Bulletin = withContext(Dispatchers.IO) {
    fetchRates(base)
}

private fun fetchRates(base: Currency): Bulletin {
    val connection = URL("https://www.cbr.ru/scripts/XML_daily.asp").openConnection() as HttpURLConnection
    connection.connectTimeout = 10000
    connection.readTimeout = 15000
    val rubles = mutableMapOf(Currency.getInstance("RUB") to BigDecimal.ONE)
    var date = ""
    try {
        check(connection.responseCode == 200)
        connection.inputStream.bufferedReader(charset("windows-1251")).use { reader ->
            val xml = Xml.newPullParser()
            xml.setInput(reader)
            var code = ""
            var nominal = BigDecimal.ONE
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG) continue
                when (xml.name) {
                    "ValCurs" -> date = xml.getAttributeValue(null, "Date").orEmpty()
                    "CharCode" -> code = xml.nextText().trim()
                    "Nominal" -> nominal = xml.nextText().trim().toBigDecimal()
                    "Value" -> {
                        val value = xml.nextText().trim().replace(',', '.').toBigDecimal()
                        val currency = runCatching { Currency.getInstance(code) }.getOrNull() ?: continue
                        if (nominal.signum() > 0 && value.signum() > 0) {
                            rubles[currency] = value.divide(nominal, 16, RoundingMode.HALF_UP)
                        }
                    }
                }
            }
        }
    } finally {
        connection.disconnect()
    }
    check(date.isNotEmpty() && rubles.size > 1)
    val unit = rubles[base] ?: throw IllegalArgumentException("Для $base нет курса ЦБ. Введите курс вручную.")
    return Bulletin(date, rubles.filterKeys { it != base }.mapValues {
        it.value.divide(unit, 12, RoundingMode.HALF_UP).stripTrailingZeros()
    }.filterValues { it.signum() > 0 })
}

@Composable
internal fun BankRates(trip: Trip, update: (Trip) -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember(trip.settlementCurrency) { mutableStateOf(false) }
    var bulletin by remember(trip.settlementCurrency) { mutableStateOf<Bulletin?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    OutlinedButton(onClick = {
        loading = true
        error = null
        scope.launch {
            try {
                bulletin = loadRates(trip.settlementCurrency)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = if (failure is IllegalArgumentException && failure.message?.startsWith("Для ") == true)
                    failure.message else "Не удалось получить курсы ЦБ. Проверьте сеть или введите курс вручную."
            } finally {
                loading = false
            }
        }
    }, enabled = !loading) { Text(if (loading) "Получаю курсы…" else "Загрузить курсы ЦБ РФ") }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    bulletin?.let { data ->
        val used = trip.expenses.map { it.cost.currency }.toSet() - trip.settlementCurrency
        var selected by remember(data) { mutableStateOf(used.intersect(data.rates.keys) - trip.rates.keys) }
        val ordered = data.rates.keys.sortedWith(compareBy<Currency> { it !in used }.thenBy { it.currencyCode })
        AlertDialog(
            onDismissRequest = { bulletin = null },
            title = { Text("ЦБ РФ · ${data.date}") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item {
                        Text("Выбранные курсы заменят прежние для всей поездки. Цены указаны в ${trip.settlementCurrency} за единицу.")
                        val missing = used - data.rates.keys
                        if (missing.isNotEmpty()) Text("Вручную: ${missing.joinToString()}")
                    }
                    items(ordered) { currency ->
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(currency in selected, { checked ->
                                selected = if (checked) selected + currency else selected - currency
                            })
                            Column {
                                Text("$currency · ${data.rates.getValue(currency).toPlainString()}")
                                trip.rates[currency]?.let { Text("Сейчас ${it.toPlainString()}", style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    update(trip.copy(rates = trip.rates + data.rates.filterKeys { it in selected }))
                    bulletin = null
                }, enabled = selected.isNotEmpty()) { Text("Применить") }
            },
            dismissButton = { TextButton({ bulletin = null }) { Text("Отмена") } },
        )
    }
}
