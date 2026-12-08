package com.flashcards.app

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
     * Picks the column separator.
     * A .csv file always uses a comma; .tsv / .txt use a tab.
     * For pasted text, count commas and tabs outside quotes and use the more frequent one.
     */
    fun detectDelimiter(ext: String, text: String): Char {
        val lower = ext.lowercase(Locale.ROOT)
        if (lower.endsWith(".csv")) return ','
        if (lower.endsWith(".tsv") || lower.endsWith(".txt")) return '\t'

        val commaCount = countOutsideQuotes(text, ',')
        val tabCount = countOutsideQuotes(text, '\t')
        return if (commaCount >= tabCount) ',' else '\t'
    }

    /** Count occurrences of a char outside of double-quoted fields. */
    private fun countOutsideQuotes(text: String, ch: Char): Int {
        var inQ = false
        var count = 0
        for (c in text) {
            if (c == '"') inQ = !inQ
            else if (!inQ && c == ch) count++
        }
        return count
    }

    /**
     * RFC 4180 CSV parser: comma delimiter, quoted fields, "" = escaped quote.
     * Field separator is [delim] (comma for CSV, tab for TSV). Line breaks and
     * commas inside quoted fields are preserved. A leading BOM is stripped.
     */
    fun parse(input: String, delim: Char = ','): List<Row> {
        val text = input.removePrefix("\uFEFF")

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
                    if (c != '\r') sb.append(c)
                }
            } else if (c == '"' && sb.isEmpty()) {
                inQ = true
            } else if (c == delim) {
                endField()
            } else if (c == '\n') {
                line++
                endRow()
            } else if (c == '\r') {
                // ignore CR
            } else {
                sb.append(c)
            }
            i++
        }
        if (sb.isNotEmpty() || cells.isNotEmpty()) endRow()
        return rows
    }

    /** Replace Tab + "ext{" with "\text{" and Tab + "imes" with "\times" (only if Tab + "imes" appears). */
    fun replaceSpecialTabs(text: String): String {
        // Check whether the Tab + "imes" pattern appears anywhere.
        var tabImesAppears = false
        var i = 0
        while (i < text.length - 1) {
            if (text[i] == '\t' && text.substring(i + 1, minOf(i + 5, text.length)) == "imes") {
                tabImesAppears = true
                break
            }
            i++
        }

        val result = StringBuilder()
        i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\t' && i + 1 < text.length) {
                if (text.substring(i + 1, minOf(i + 5, text.length)) == "ext{") {
                    result.append("\\text{")
                    i += 5
                    continue
                } else if (tabImesAppears && text.substring(i + 1, minOf(i + 5, text.length)) == "imes") {
                    result.append("\\times")
                    i += 5
                    continue
                }
            }
            result.append(c)
            i++
        }
        return result.toString()
    }

    private val headerWords = Regex(
        "^(face\\s*\\d|side\\s*\\d|question|answer|front|back|hint|explanation|example|formula|term|definition|notes?|diagram|q|a|prompt|response|topic|concept|meaning)$",
        RegexOption.IGNORE_CASE
    )

    fun looksLikeHeader(r: Row): Boolean {
        val filled = r.cells.filter { it.isNotBlank() }
        return filled.isNotEmpty() && filled.all { headerWords.matches(it.trim()) }
    }

    /** Header test that skips empty/format noise rows above the header. */
    fun looksLikeHeader(rows: List<Row>): Boolean =
        rows.firstOrNull { row -> row.cells.any { it.isNotBlank() } }?.let { looksLikeHeader(it) } ?: false

    /**
     * Analyze rows: skip fully empty rows, validate 2 to 5 columns.
     * For CSV the header is not imported unless [skipHeader] is true.
     */
    fun analyze(rows: List<Row>, skipHeader: Boolean = false): Analysis {
        val cards = ArrayList<List<String>>()
        val bad = ArrayList<BadRow>()
        var maxCols = 2
        var headerPending = skipHeader

        rows.forEach { r ->
            val cells = r.cells.map { it.trim() }
            // Skip fully empty rows.
            if (cells.all { it.isEmpty() }) return@forEach
            if (headerPending) {
                headerPending = false
                return@forEach
            }
            var n = cells.size
            while (n > 0 && cells[n - 1].isEmpty()) n--
            if (n < 2) {
                bad.add(BadRow(r.line, "Only $n column(s) (a card needs 2 to 5 columns)", cells))
            } else if (n > 5) {
                bad.add(BadRow(r.line, "More than 5 columns", cells))
            } else {
                cards.add(cells.take(5))
                maxCols = maxOf(maxCols, minOf(n, 5))
            }
        }
        return Analysis(cards, bad, maxCols, ignored = 0)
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

    /** Escape one CSV field (RFC 4180): quote if it contains comma, quote, CR or LF; "" = quote. */
    private fun csvEsc(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** Build RFC 4180 CSV text (comma separated). No header row, so it round-trips with the CSV import. */
    fun buildCsv(cards: List<List<String>>): String {
        val n = (cards.maxOfOrNull { it.size } ?: 2).coerceIn(2, 5)
        val sb = StringBuilder()
        for (c in cards) {
            sb.append((0 until n).joinToString(",") { csvEsc(c.getOrElse(it) { "" }) }).append("\r\n")
        }
        return sb.toString()
    }

    suspend fun deckCsv(dao: AppDao, deckId: Long): String = fromItemsCsv(dao.deckItems(deckId))

    suspend fun idsCsv(dao: AppDao, ids: List<Long>): String {
        val items = ids.sorted().chunked(500).flatMap { dao.itemsOf(it) }
        return fromItemsCsv(items)
    }

    fun fromItemsCsv(items: List<Item>): String {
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
        return buildCsv(cards)
    }

    const val CSV_TEMPLATE = "Face1,Face2,Face3,Face4,Face5"
}
