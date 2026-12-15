package com.docverse.app.core.viewer

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure JVM parser for CSV, DOCX (word/document.xml), and XLSX (sharedStrings + sheet1).
 * Works cleanly offline with zero external Office libraries.
 */
object OfficeAndMediaParser {

    fun parseCsvRows(text: String, maxRows: Int = 250): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        text.lineSequence().take(maxRows).forEach { line ->
            if (line.isBlank()) return@forEach
            val cells = mutableListOf<String>()
            val cur = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                        cur.append('"')
                        i++
                    }
                    ch == '"' -> inQuotes = !inQuotes
                    ch == ',' && !inQuotes -> {
                        cells.add(cur.toString().trim())
                        cur.clear()
                    }
                    else -> cur.append(ch)
                }
                i++
            }
            cells.add(cur.toString().trim())
            rows.add(cells)
        }
        return rows
    }

    fun extractDocxParagraphs(docxStream: InputStream): List<String> {
        val xmlBytes = readZipEntryBytes(docxStream, "word/document.xml") ?: return emptyList()
        val doc = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
        }.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))

        val paragraphs = mutableListOf<String>()
        val pNodes = doc.getElementsByTagName("w:p")
        for (i in 0 until pNodes.length) {
            val pEl = pNodes.item(i) as? Element ?: continue
            val tNodes = pEl.getElementsByTagName("w:t")
            val sb = StringBuilder()
            for (j in 0 until tNodes.length) {
                sb.append(tNodes.item(j).textContent.orEmpty())
            }
            val line = sb.toString().trim()
            if (line.isNotEmpty()) paragraphs.add(line)
        }
        return paragraphs
    }

    fun extractXlsxRows(xlsxStream: InputStream, maxRows: Int = 200): List<List<String>> {
        val entries = readZipEntries(xlsxStream, setOf("xl/sharedStrings.xml", "xl/worksheets/sheet1.xml"))
        val sharedStrings = mutableListOf<String>()

        entries["xl/sharedStrings.xml"]?.let { ssBytes ->
            val ssDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(ByteArrayInputStream(ssBytes))
            val siNodes = ssDoc.getElementsByTagName("si")
            for (i in 0 until siNodes.length) {
                val el = siNodes.item(i) as? Element ?: continue
                val tNodes = el.getElementsByTagName("t")
                val sb = StringBuilder()
                for (j in 0 until tNodes.length) {
                    sb.append(tNodes.item(j).textContent.orEmpty())
                }
                sharedStrings.add(sb.toString())
            }
        }

        val sheetBytes = entries["xl/worksheets/sheet1.xml"] ?: return emptyList()
        val sheetDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(ByteArrayInputStream(sheetBytes))
        val rowNodes = sheetDoc.getElementsByTagName("row")
        val outRows = mutableListOf<List<String>>()
        val limit = minOf(rowNodes.length, maxRows)
        for (r in 0 until limit) {
            val rowEl = rowNodes.item(r) as? Element ?: continue
            val cellNodes = rowEl.getElementsByTagName("c")
            val rowCells = mutableListOf<String>()
            for (c in 0 until cellNodes.length) {
                val cellEl = cellNodes.item(c) as? Element ?: continue
                val type = cellEl.getAttribute("t")
                val vList = cellEl.getElementsByTagName("v")
                val rawVal = if (vList.length > 0) vList.item(0).textContent.orEmpty() else ""
                val resolved = when (type) {
                    "s" -> rawVal.toIntOrNull()?.let { idx -> sharedStrings.getOrElse(idx) { rawVal } } ?: rawVal
                    "inlineStr" -> {
                        val tList = cellEl.getElementsByTagName("t")
                        if (tList.length > 0) tList.item(0).textContent.orEmpty() else rawVal
                    }
                    else -> rawVal
                }
                rowCells.add(resolved)
            }
            if (rowCells.any { it.isNotBlank() }) outRows.add(rowCells)
        }
        return outRows
    }

    private fun readZipEntryBytes(input: InputStream, targetName: String): ByteArray? =
        readZipEntries(input, setOf(targetName))[targetName]

    private fun readZipEntries(input: InputStream, targets: Set<String>): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.name in targets) {
                    out[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
            }
        }
        return out
    }
}
