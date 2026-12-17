package com.example.travelcalc.importer

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipInputStream

internal typealias Sheet = Map<Int, Map<String, String>>

// Читаем только данные ячеек. Формулы Excel не исполняются.
internal class ExcelWorkbook(input: InputStream) {
    private val files = mutableMapOf<String, ByteArray>()
    private val paths = mutableMapOf<String, String>()
    private val strings = mutableListOf<String>()

    init {
        ZipInputStream(input.buffered()).use { zip ->
            var remaining = 16 * 1024 * 1024
            var entries = 0
            val buffer = ByteArray(8192)
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= 1000) { "Слишком много частей в книге." }
                val name = entry.name
                val keep = name in setOf("xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/sharedStrings.xml") ||
                    name.startsWith("xl/worksheets/") && name.endsWith(".xml")
                val bytes = java.io.ByteArrayOutputStream()
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    remaining -= count
                    require(remaining >= 0) { "Книга превышает 16 МБ после распаковки." }
                    if (keep) bytes.write(buffer, 0, count)
                }
                if (keep) files[name] = bytes.toByteArray()
            }
        }

        val links = mutableMapOf<String, String>()
        parse("xl/_rels/workbook.xml.rels") { xml ->
            if (xml.name == "Relationship") {
                val target = xml.attr("Target")
                links[xml.attr("Id")] = if (target.startsWith("/")) target.drop(1) else "xl/$target"
            }
        }
        parse("xl/workbook.xml") { xml ->
            if (xml.name == "sheet") {
                links[xml.attr("id")]?.let { paths[xml.attr("name")] = it }
            }
        }
        if ("xl/sharedStrings.xml" in files) {
            parse("xl/sharedStrings.xml") { xml ->
                if (xml.name == "si") strings.add(xml.readTextRuns("si"))
            }
        }
    }

    fun sheet(name: String): Sheet {
        val rows = sortedMapOf<Int, MutableMap<String, String>>()
        parse(paths[name] ?: error("В книге отсутствует лист «$name».")) { xml ->
            if (xml.name == "c") {
                val ref = xml.attr("r")
                val column = ref.takeWhile { it.isLetter() }
                val row = ref.drop(column.length).toInt()
                val type = xml.attr("t")
                val raw = xml.readTextRuns("c").trim()
                val value = if (type == "s" && raw.isNotEmpty()) strings[raw.toInt()] else raw
                if (value.isNotBlank()) rows.getOrPut(row) { mutableMapOf() }[column] = value.trim()
            }
        }
        return rows
    }

    private fun parse(path: String, visit: (XmlPullParser) -> Unit) {
        val xml = Xml.newPullParser()
        xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        xml.setInput((files[path] ?: error("Неполная книга Excel.")).inputStream(), null)
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.START_TAG) visit(xml)
        }
    }

    private fun XmlPullParser.attr(key: String): String {
        for (index in 0 until attributeCount) {
            if (getAttributeName(index) == key) return getAttributeValue(index)
        }
        return ""
    }

    private fun XmlPullParser.readTextRuns(end: String): String {
        val text = StringBuilder()
        while (next() != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.END_TAG && name == end) break
            if (eventType == XmlPullParser.START_TAG && (name == "t" || name == "v")) {
                text.append(nextText())
            }
        }
        return text.toString()
    }
}
