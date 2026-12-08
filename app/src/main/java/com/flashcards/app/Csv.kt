package com.flashcards.app

import java.nio.charset.Charsets
import java.util.Locale

object Csv {
    data class Row(val line: Int, val cells: List<String>)

    /** A row that was not imported, with the text it had, so the screen can show it back. */
    data class BadRow(val line: Int, val why: String, val cells: List<String>)

    data class Analysis(
        val cards: List<List<String>>,
        val bad: List<BadRow>,
        val maxCols: Int,
        /** Formatting lines (code fences, markdown table rules) that were dropped silently. */
        val ignored: Int = 0
    )

    /**
     * Detect delimiter from file extension.
     * .csv -> comma, .tsv/.txt -> tab.
     * For pasted text, count commas and tabs outside quotes and use the more frequent one.
     */
    fun detectDelimiter(ext: String, text: String): Char {
        val lower = ext.toLowerCase(Locale.getDefault())
        if (lower.endsWith(".csv")) return ','
        if (lower.endsWith(".tsv") || lower.endsWith(".txt")) return '\t'

        // Pasted text: count commas and tabs outside quotes
        val commaCount = countOutsideQuotes(text, ',')
        val tabCount = countOutsideQuotes(text, '\t')
        return if (commaCount >= tabCount) ',' else '\t'
    }

    /** Count occurrences of a char outside of double-quoted fields. */
    private fun countOutsideQuotes(text: String, ch: Char): Int {
        var inQ = false
        var count = 0
        for (c in text.codePoints()) {
            val ch2 = codePointToChar(c)
            if (ch2 == '"') inQ = !inQ
            else if (!inQ && ch2 == ch) count++
        }
        return count
    }

    private fun codePointToChar(c: Int): Char {
        // Simplified: assume BMP characters only
        return if (c < 0x10000) toChar(c) else '?'
    }

    /** RFC 4180 CSV parser: comma delimiter, quoted fields, "" = escaped quote. */
    fun parse(input: String): List<Row> {
        // Strip BOM
        val text = if (input.startsWith("\uFEFF")) input.removePrefix("\uFEFF") else input

        val rows = ArrayList<Row>()
        var cells = ArrayList<String>()
        val sb = StringBuilder()
        var inQ = false
        var line = 1
        var rowLine = 1

        fun endField() {
            cells.add(sb.toString())
            sb.setLength(0)
        }
        fun endRow() {
            endField()
            rows.add(Row(rowLine, cells))
            cells = ArrayList()
            rowLine = line
        }

        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQ) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQ = false
                    }
                } else {
                    // Preserve line breaks and commas inside quoted fields
                    if (c == '\n') line++
                    if (c == '\r') {
                        // ignore CR, but count line
                    } else {
                        sb.append(c)
                    }
                }
            } else if (c == '"' && sb.isEmpty()) {
                // Starting a quoted field
                inQ = true
            } else if (c == ',') {
                endField()
            } else if (c == '\n') {
                line++
                endRow()
            } else if (c == '\r') {
                // ignore
            } else {
                sb.append(c)
            }
            i++
        }
        if (sb.isNotEmpty() || cells.isNotEmpty()) endRow()
        return rows

        val rows = ArrayList<Row>()
        var cells = ArrayList<String>()
        val sb = StringBuilder()
        var inQ = false
        var line = 1
        var rowLine = 1

        fun endField() {
            cells.add(sb.toString())
            sb.setLength(0)
        }
        fun endRow() {
            endField()
            rows.add(Row(rowLine, cells))
            cells = ArrayList()
            rowLine = line
        }

        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQ) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQ = false
                    }
                } else {
                    // Preserve line breaks and commas inside quoted fields
                    if (c == '\n') line++
                    if (c == '\r') {
                        // ignore CR, but count line
                    } else {
                        sb.append(c)
                    }
                }
            } else if (c == '"' && sb.isEmpty()) {
                // Starting a quoted field
                inQ = true
            } else if (c == ',') {
                endField()
            } else if (c == '\n') {
                line++
                endRow()
            } else if (c == '\r') {
                // ignore
            } else {
                sb.append(c)
            }
            i++
        }
        if (sb.isNotEmpty() || cells.isNotEmpty()) endRow()
        return rows
    }

    /** Replace Tab+ext{ with \text{ and Tab+imes with \times (only if Tab+imes appears in text) */
    fun replaceSpecialTabs(text: String): String {
        // Check if Tab+imes pattern appears anywhere in the text
        var tabImesAppears = false
        var i = 0
        while (i < text.length - 1) {
            if (text[i] == '\t' && text.substring(i + 1, min(i + 5, text.length)) == "imes") {
                tabImesAppears = true
                break
            }
            i++
        }

        // Build result, checking for Tab followed by ext{ or imes
        val result = StringBuilder()
        i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\t' && i + 1 < text.length) {
                val next = text[i + 1]
                if (next == 'e' && i + 4 < text.length && text.substring(i + 1, i + 5) == "ext{") {
                    // Tab immediately followed by "ext{" -> replace with \text{
                    result.append("\\text{")
                    i += 5 // skip "ext{"
                    continue
                } else if (next == 'i' && tabImesAppears && i + 4 < text.length && text.substring(i + 1, i + 5) == "imes") {
                    // Tab immediately followed by "imes" -> replace with \times (only if Tab+imes appears in text)
                    result.append("\\times")
                    i += 5 // skip "imes"
                    continue
                }
            }
            result.append(c)
            i++
        }
        return result.toString()
    }

    /** Analyze rows: skip header (default off for CSV), skip empty rows, validate column count 2-5. */
    fun analyze(rows: List<Row>, skipHeader: Boolean = false): Analysis {
        val cards = ArrayList<List<String>>()
        val bad = ArrayList<BadRow>()
        var maxCols = 2
        var ignored = 0
        var headerPending = skipHeader

        rows.forEach { r ->
            val cells = r.cells.map { it.trim() }
            // Skip fully empty rows
            if (cells.all { it.isEmpty() }) return@forEach
            // Skip noise (code fences, table rules)
            val filled = cells.map { it.trim() }.filter { it.isNotEmpty() }
            if (filled.isEmpty()) return@forEach
            // Check if first row looks like header (only if skipHeader is true)
            if (headerPending) {
                headerPending = false
                return@forEach
            }
            var n = cells.size
            while (n > 0 && cells[n - 1].isEmpty()) n--
            if (n < 2) {
                bad.add(BadRow(r.line, "Only ${n} column(s) (a card needs 2 to 5 columns separated by comma or Tab)", cells))
            } else if (n > 5) {
                bad.add(BadRow(r.line, "More than 5 columns", cells))
            } else {
                cards.add(cells.take(5))
                maxCols = maxOf(maxCols, minOf(n, 5))
            }
        }
        return Analysis(cards, bad, maxCols, ignored)
    }

    /** A cell that is entirely $$...$$ becomes an editable formula item; anything else is kept exactly as text. */
    fun cellToItem(cell: String): EItem {
        val t = cell.trim()
        val d = "\$\$"
        if (t.length > 4 && t.startsWith(d) && t.endsWith(d)) {
            val inner = t.substring(2, t.length - 2).trim()
            if (inner.isNotEmpty() && !inner.contains(d)) return EItem("LATEX", inner)
        }
        return EItem("TEXT", cell)
    }

    private fun esc(s: String): String =
        if (s.any { it == '\t' || it == '\n' || it == '\r' || it == '"' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun build(cards: List<List<String>>): String {
        val n = (cards.maxOfOrNull { it.size } ?: 2).coerceIn(2, 5)
        val sb = StringBuilder()
        sb.append((1..n).joinToString("\t") { "Face$it" }).append("\n")
        for (c in cards) {
            sb.append((0 until n).joinToString("\t") { esc(c.getOrElse(it) { "" }) }).append("\n")
        }
        return sb.toString()
    }

    const val TEMPLATE = "Face1\tFace2\tFace3\tFace4\tFace5"

    suspend fun deckTsv(dao: AppDao, deckId: Long): String = fromItems(dao.deckItems(deckId))

    suspend fun idsTsv(dao: AppDao, ids: List<Long>): String {
        val items = ids.sorted().chunked(500).flatMap { dao.itemsOf(it) }
        return fromItems(items)
    }

    fun fromItems(items: List<Item>): String {
        val byCard = items.groupBy { it.cardId }
        val cards = byCard.values.map { list ->
            list.groupBy { it.face }.toSortedMap().values.take(5).map { faceItems ->
                faceItems.mapNotNull { x ->
                    when (x.type) {
                        "TEXT" -> x.data
                        "LATEX" -> "\$\$" + x.data + "\$\$"
                        else -> null
                    }
                }.joinToString("\n")
            }
        }
        return build(cards)
    }
}