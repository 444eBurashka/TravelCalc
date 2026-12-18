package com.example.travelcalc

import android.util.Xml
import com.example.travelcalc.domain.*
import java.io.OutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private typealias Rows = List<List<Any?>>

internal suspend fun exportTrip(trip: Trip, resolver: android.content.ContentResolver, uri: android.net.Uri) =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        requireNotNull(resolver.openOutputStream(uri, "wt")).use { exportTrip(trip, it) }
    }

private fun exportTrip(trip: Trip, output: OutputStream) {
    val names = trip.participants.associate { it.id to it.name }
    val plans = trip.budget.associateBy { (it.outcome as? BudgetOutcome.Paid)?.expenseId }
    val currency = trip.settlementCurrency.currencyCode
    val rows = BudgetCalculator.rows(trip)
    val totals = BudgetCalculator.totals(rows)
    val settlement = SettlementCalculator.calculate(trip)
    val sheets = linkedMapOf<String, Rows>()
    sheets["Сводка"] = listOf(
        listOf("Поездка", trip.name), listOf("Валюта", currency),
        listOf("План", totals.planned), listOf("Учтённый факт", totals.actual),
        listOf("Отклонение по внесённому факту", totals.variance),
        listOf("Ожидают факта", totals.pendingCount), listOf("Нет курса", totals.missingRateCount),
    )
    sheets["Расходы"] = listOf<List<Any?>>(listOf("Дата", "Статья", "Сумма", "Валюта", "Плательщик",
        "Категория", "Этап", "Доли в валюте платежа")) + trip.expenses.map { expense ->
        val plan = plans[expense.id]
        val split = when (val split = expense.split) {
            is ExpenseSplit.Equal -> "Поровну · " + split.participants.joinToString { names.getValue(it) }
            is ExpenseSplit.Exact -> split.amounts.entries.joinToString { "${names.getValue(it.key)} · ${it.value.toPlainString()}" }
        }
        listOf(expense.date.format(travelDate), expense.title, expense.cost.amount, expense.cost.currency.currencyCode,
            names[expense.paidBy], plan?.category.orEmpty().ifBlank { expense.category },
            plan?.stage.orEmpty().ifBlank { expense.stage }, split)
    }
    sheets["Бюджет"] = listOf<List<Any?>>(listOf("Статья", "Категория", "Этап", "План $currency", "Факт $currency", "Статус")) +
        rows.map {
            val status = when {
                it.missingRate -> "Нет курса"
                it.actual == null -> "Запланировано"
                it.actual.signum() == 0 -> "Бесплатно"
                else -> "Оплачено"
            }
            listOf(it.title, it.category, it.stage, it.planned, it.actual, status)
        }
    sheets["Курсы"] = listOf<List<Any?>>(listOf("Валюта", "$currency за единицу")) +
        trip.rates.map { listOf(it.key.currencyCode, it.value) }
    when (settlement) {
        is Settlement.MissingRates -> sheets["Переводы"] = listOf(listOf("Нужны курсы", settlement.currencies.joinToString()))
        is Settlement.Calculated -> {
            sheets["Переводы"] = listOf<List<Any?>>(listOf("Кто", "Кому", "Сумма $currency")) +
                settlement.transfers.map { listOf(names[it.from], names[it.to], it.amount.amount) }
            sheets["Балансы"] = listOf<List<Any?>>(listOf("Имя", "Оплачено", "Доля", "Баланс $currency")) +
                settlement.balances.map { listOf(it.participant.name, it.paid.amount, it.share.amount, it.net.amount) }
        }
    }
    writeBook(sheets, output)
}

private fun writeBook(sheets: Map<String, Rows>, output: OutputStream) {
    val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    val packageRel = "http://schemas.openxmlformats.org/package/2006/relationships"
    val type = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    val ids = 1..sheets.size
    ZipOutputStream(output).use { zip ->
        fun part(path: String, xml: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(xml.toByteArray())
            zip.closeEntry()
        }
        val overrides = ids.joinToString("") {
            """<Override PartName="/xl/worksheets/sheet$it.xml" ContentType="$type.worksheet+xml"/>"""
        }
        part("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
            <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
            <Override PartName="/xl/workbook.xml" ContentType="$type.sheet.main+xml"/>$overrides</Types>""")
        part("_rels/.rels", """<Relationships xmlns="$packageRel"><Relationship Id="rId1" Type="$rel/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        val links = ids.joinToString("") {
            """<Relationship Id="rId$it" Type="$rel/worksheet" Target="worksheets/sheet$it.xml"/>"""
        }
        part("xl/_rels/workbook.xml.rels", """<Relationships xmlns="$packageRel">$links</Relationships>""")
        val tabs = sheets.keys.mapIndexed { index, name ->
            """<sheet name="$name" sheetId="${index + 1}" r:id="rId${index + 1}"/>"""
        }.joinToString("")
        part("xl/workbook.xml", """<workbook xmlns="$main" xmlns:r="$rel"><sheets>$tabs</sheets></workbook>""")
        sheets.values.forEachIndexed { index, rows ->
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet${index + 1}.xml"))
            val xml = Xml.newSerializer()
            xml.setOutput(zip, "UTF-8")
            xml.setPrefix("", main)
            xml.startTag(main, "worksheet")
            xml.startTag(main, "cols")
            rows.first().indices.forEach { col ->
                val position = (col + 1).toString()
                val width = rows.maxOf { it[col].toString().length }.plus(4).coerceIn(16, 60)
                xml.startTag(main, "col").attribute(null, "min", position).attribute(null, "max", position)
                    .attribute(null, "width", width.toString()).attribute(null, "customWidth", "1").endTag(main, "col")
            }
            xml.endTag(main, "cols").startTag(main, "sheetData")
            rows.forEachIndexed { rowIndex, row ->
                xml.startTag(main, "row").attribute(null, "r", (rowIndex + 1).toString())
                row.forEachIndexed { col, value ->
                    if (value != null) {
                        xml.startTag(main, "c").attribute(null, "r", "${'A' + col}${rowIndex + 1}")
                        if (value is Number) {
                            val number = if (value is BigDecimal) value.toPlainString() else value.toString()
                            xml.startTag(main, "v").text(number).endTag(main, "v")
                        } else {
                            val text = value.toString().filter { it >= ' ' || it == '\n' || it == '\t' }
                            xml.attribute(null, "t", "inlineStr").startTag(main, "is")
                                .startTag(main, "t").text(text).endTag(main, "t").endTag(main, "is")
                        }
                        xml.endTag(main, "c")
                    }
                }
                xml.endTag(main, "row")
            }
            xml.endTag(main, "sheetData").endTag(main, "worksheet")
            xml.flush()
            zip.closeEntry()
        }
    }
}
