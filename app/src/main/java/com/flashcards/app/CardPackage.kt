package com.flashcards.app

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Reader, writer and validation for a Card package (ZIP):
 * cards.csv at the top level + pictures/recordings inside media/.
 *
 * Three table shapes are accepted on import:
 *  - lossless (written by export): one row per item, columns card,face,pos,type,data,tags
 *  - simple five-face table (for AI-made cards): face1_text,face1_image,face1_audio ... face5_audio
 *  - old two-face table: front,back,front_image,back_image,front_audio,back_audio
 *
 * Pure Kotlin (no Android imports) so the whole format, validation and
 * round-trip can be unit tested on the JVM. File copying and Room saving live
 * in CardPackageStore.
 */
object CardPackage {
    const val CSV_NAME = "cards.csv"
    const val MEDIA_DIR = "media/"
    private const val MAX_CSV_BYTES = 20 * 1024 * 1024

    /** Lossless export table: one row per item; tags sit on the card's first row. */
    val LOSSLESS_HEADER = listOf("card", "face", "pos", "type", "data", "tags")

    /** Simple five-face table for AI-made cards: one row per card, Face 1 to Face 5. */
    val SIMPLE_HEADER = (1..5).flatMap { n -> listOf("face${n}_text", "face${n}_image", "face${n}_audio") }

    /** Old two-face table: still accepted on import. */
    val LEGACY_HEADER = listOf("front", "back", "front_image", "back_image", "front_audio", "back_audio")

    val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp")
    val AUDIO_EXT = setOf("mp3", "m4a")

    private val LOSSLESS_REQUIRED = listOf("card", "face", "type", "data")
    private val LOSSLESS_TYPES = setOf("TEXT", "LATEX", "IMAGE", "AUDIO", "INK")
    private val SIMPLE_KINDS = listOf("text", "image", "audio")

    enum class Format { LOSSLESS, SIMPLE, LEGACY }

    /** One piece of face content in a package. type: TEXT, LATEX, IMAGE, AUDIO or INK. */
    data class PackageItem(val type: String, val data: String)

    /** One face of a package card. [number] is 1..5. Items are in saved order. */
    data class PackageFace(val number: Int, val items: List<PackageItem>)

    /** One card in a package: faces in ascending order and optional tags. */
    data class PackageCard(val faces: List<PackageFace> = emptyList(), val tags: String = "") {
        fun mediaRefs(): List<MediaRef> = faces.flatMap { f ->
            f.items.mapNotNull { item ->
                when (item.type) {
                    "IMAGE" -> if (item.data.isBlank()) null else MediaRef(f.number, "IMAGE", item.data)
                    "AUDIO" -> if (item.data.isBlank()) null else MediaRef(f.number, "AUDIO", item.data)
                    else -> null
                }
            }
        }
    }

    /** A media reference from a package item. face is 1..5. kind = IMAGE or AUDIO. */
    data class MediaRef(val face: Int, val kind: String, val fileName: String)

    data class ScannedCard(val line: Int, val card: PackageCard)

    /** A skipped card or row, with its first line number and the reason shown in the preview. */
    data class Problem(val line: Int, val reason: String, val preview: String = "")

    data class ScanResult(
        val cards: List<ScannedCard> = emptyList(),
        val problems: List<Problem> = emptyList(),
        val missing: List<String> = emptyList(),
        val error: String? = null,
        val totalCards: Int = 0,
        val format: Format? = null
    )

    /** Item ready to save for one imported card. face is 0-based in storage. */
    data class NewItem(val face: Int, val pos: Int, val type: String, val data: String)

    /** Item loaded from the database for export. */
    data class SourceItem(val face: Int, val pos: Int, val type: String, val data: String)

    data class SourceCard(val id: Long, val items: List<SourceItem>, val tags: String = "")

    /** A stored media file that goes into media/ on export. */
    data class ExportMedia(val kind: String, val name: String)

    data class ExportPlan(
        val cards: List<PackageCard>,
        val media: List<ExportMedia>,
        val skippedCards: Int = 0,
        val skippedItems: Int = 0
    )

    private data class LosslessItem(val face: Int, val pos: Int, val order: Int, val type: String, val data: String)

    /** True when [name] is a plain file name that cannot point outside a folder. */
    fun isSafeFileName(name: String): Boolean {
        if (name.isBlank() || name == "." || name == "..") return false
        if (name.trim() != name) return false
        if (name.any { it == '/' || it == '\\' || it == ':' || it == '\u0000' }) return false
        return name.none { it.code < 0x20 }
    }

    fun extensionOf(name: String): String =
        name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    fun isAllowedFor(kind: String, name: String): Boolean {
        if (!isSafeFileName(name)) return false
        val ext = extensionOf(name)
        return if (kind == "IMAGE") ext in IMAGE_EXT else ext in AUDIO_EXT
    }

    /** The bare file name for a ZIP entry strictly inside media/, or null. */
    fun mediaFileName(entryName: String): String? {
        if (!entryName.startsWith(MEDIA_DIR)) return null
        val rest = entryName.substring(MEDIA_DIR.length)
        if (rest.isEmpty() || !isSafeFileName(rest)) return null
        return rest
    }

    fun mediaEntry(fileName: String): String = MEDIA_DIR + fileName

    private fun readLimited(input: InputStream, max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Scan a ZIP stream: read cards.csv, collect media/ names, validate every row. */
    fun scanZip(input: InputStream): ScanResult {
        try {
            var csv: ByteArray? = null
            var csvTooBig = false
            val media = HashSet<String>()
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (!e.isDirectory) {
                        if (e.name == CSV_NAME) {
                            if (csv == null && !csvTooBig) {
                                val bytes = readLimited(zip, MAX_CSV_BYTES)
                                if (bytes == null) csvTooBig = true else csv = bytes
                            }
                        } else {
                            val fn = mediaFileName(e.name)
                            if (fn != null) media.add(fn)
                        }
                    }
                    zip.closeEntry()
                }
            }
            if (csvTooBig) return ScanResult(error = "cards.csv is too large (over 20 MB).")
            val bytes = csv ?: return ScanResult(error = "This ZIP has no cards.csv at the top level.")
            return analyze(bytes.toString(Charsets.UTF_8), media)
        } catch (e: Exception) {
            return ScanResult(error = "Not a valid ZIP file (${e.message ?: "could not read it"}).")
        }
    }

    /** Parse cards.csv and check its cards against the media files found in the ZIP. */
    fun analyze(csvText: String, mediaEntries: Set<String>): ScanResult {
        val rows = Csv.parse(csvText, ',')
        if (rows.isEmpty()) return ScanResult(error = "cards.csv is empty.")
        val headerPos = rows.indexOfFirst { r -> r.cells.any { it.isNotBlank() } }
        if (headerPos < 0) return ScanResult(error = "cards.csv has no header row.")
        val header = rows[headerPos]
        val names = header.cells.map { it.trim().lowercase(Locale.ROOT) }
        val index = HashMap<String, Int>()
        for (i in names.indices) if (!index.containsKey(names[i])) index[names[i]] = i

        val dataRows = rows.subList(headerPos + 1, rows.size).filter { r -> r.cells.any { it.isNotBlank() } }

        val hasAllLossless = LOSSLESS_REQUIRED.all { it in index }
        val hasSomeLossless = LOSSLESS_REQUIRED.any { it in index }
        val hasLegacy = "front" in index && "back" in index
        val simpleFaces = (1..5).filter { n ->
            SIMPLE_KINDS.any { kind -> "face${n}_$kind" in index }
        }

        return when {
            hasAllLossless -> analyzeLossless(header, index, dataRows, mediaEntries)
            hasSomeLossless && !hasLegacy && simpleFaces.isEmpty() ->
                ScanResult(error = "Lossless cards.csv needs card, face, type and data columns.")
            hasLegacy -> analyzeSimple(header, index, dataRows, mediaEntries, Format.LEGACY)
            simpleFaces.isNotEmpty() -> {
                if (simpleFaces.size < 2) {
                    ScanResult(error = "The five-face cards.csv needs at least two face columns (for example face1_text and face2_text).")
                } else {
                    analyzeSimple(header, index, dataRows, mediaEntries, Format.SIMPLE)
                }
            }
            else -> ScanResult(
                error = "cards.csv needs a header row. Use the exported card table (card,face,pos,type,data,tags), " +
                    "the five-face table (face1_text ... face5_audio), or the old front/back columns."
            )
        }
    }

    private fun rowSnippet(r: Csv.Row): String =
        r.cells.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ").take(120)

    /** Returns [name] when it is safe, allowed and present; otherwise records the issue and returns null. */
    private fun validateMedia(
        name: String,
        kind: String,
        mediaEntries: Set<String>,
        missing: MutableSet<String>,
        issues: MutableList<String>,
        prefix: String
    ): String? {
        if (!isSafeFileName(name)) {
            issues.add("$prefix: file name must be only a name inside media/ (got \"$name\")")
            return null
        }
        if (!isAllowedFor(kind, name)) {
            val want = if (kind == "IMAGE") "png, jpg, jpeg or webp" else "mp3 or m4a"
            issues.add("$prefix: unsupported file type for \"$name\" (use $want)")
            return null
        }
        if (name !in mediaEntries) {
            missing.add(name)
            issues.add("$prefix: Missing media file: $name")
            return null
        }
        return name
    }

    /** Lossless row-per-item table: card,face,pos,type,data,tags. One bad item drops the whole card. */
    private fun analyzeLossless(
        header: Csv.Row,
        index: Map<String, Int>,
        rows: List<Csv.Row>,
        mediaEntries: Set<String>
    ): ScanResult {
        val colCard = index.getValue("card")
        val colFace = index.getValue("face")
        val colType = index.getValue("type")
        val colData = index.getValue("data")
        val colPos = index["pos"]
        val colTags = index["tags"]

        fun cell(r: Csv.Row, col: Int?): String = if (col == null) "" else (r.cells.getOrNull(col) ?: "")

        val cards = ArrayList<ScannedCard>()
        val problems = ArrayList<Problem>()
        val missing = LinkedHashSet<String>()

        // Rows without a usable card number cannot belong to a card.
        val groups = LinkedHashMap<String, MutableList<Csv.Row>>()
        var loose = 0
        for (r in rows) {
            val cardId = cell(r, colCard).trim()
            if (cardId.isEmpty()) {
                loose++
                problems.add(Problem(r.line, "Missing card number", rowSnippet(r)))
            } else {
                groups.getOrPut(cardId) { ArrayList() }.add(r)
            }
        }

        for ((_, cardRows) in groups) {
            val issues = ArrayList<String>()
            val cardMissing = LinkedHashSet<String>()
            val parsed = ArrayList<LosslessItem>()
            var tags = ""
            for ((idx, r) in cardRows.withIndex()) {
                if (idx == 0) tags = cell(r, colTags).trim()
                if (r.cells.size > header.cells.size) {
                    issues.add("Row ${r.line}: more columns than the header")
                    continue
                }
                val faceText = cell(r, colFace).trim()
                val face = faceText.toIntOrNull()
                if (face == null || face !in 1..5) {
                    issues.add("Row ${r.line}: face must be 1 to 5 (got \"$faceText\")")
                    continue
                }
                val typeText = cell(r, colType).trim()
                val type = typeText.uppercase(Locale.ROOT)
                if (type !in LOSSLESS_TYPES) {
                    issues.add("Row ${r.line}: unknown type \"$typeText\"")
                    continue
                }
                val rawData = cell(r, colData)
                if (rawData.isBlank()) continue
                val data: String = if (type == "IMAGE" || type == "AUDIO") {
                    val name = rawData.trim()
                    if (validateMedia(name, type, mediaEntries, cardMissing, issues, "Row ${r.line}") == null) continue
                    name
                } else {
                    rawData
                }
                val posText = cell(r, colPos).trim()
                val pos: Int
                if (colPos != null && posText.isNotEmpty()) {
                    val p = posText.toIntOrNull()
                    if (p == null) {
                        issues.add("Row ${r.line}: pos must be a number (got \"$posText\")")
                        continue
                    }
                    pos = p
                } else {
                    pos = parsed.size + 1
                }
                parsed.add(LosslessItem(face, pos, parsed.size, type, data))
            }
            missing.addAll(cardMissing)

            if (issues.isEmpty() && parsed.isEmpty()) issues.add("Card has no items")

            if (issues.isNotEmpty()) {
                problems.add(Problem(cardRows.first().line, issues.distinct().joinToString("; "), rowSnippet(cardRows.first())))
            } else {
                val faces = parsed.groupBy { it.face }.toSortedMap().map { (number, list) ->
                    val items = list.sortedWith(compareBy<LosslessItem> { it.pos }.thenBy { it.order })
                        .map { PackageItem(it.type, it.data) }
                    PackageFace(number, items)
                }
                cards.add(ScannedCard(cardRows.first().line, PackageCard(faces, tags)))
            }
        }

        return ScanResult(
            cards = cards,
            problems = problems,
            missing = missing.toList().sorted(),
            totalCards = groups.size + loose,
            format = Format.LOSSLESS
        )
    }

    private fun buildFace(
        number: Int,
        text: String,
        image: String,
        imageLabel: String,
        audio: String,
        audioLabel: String,
        mediaEntries: Set<String>,
        missing: MutableSet<String>,
        issues: MutableList<String>
    ): PackageFace? {
        val items = ArrayList<PackageItem>()
        if (text.isNotBlank()) {
            val e = Csv.cellToItem(text)
            items.add(PackageItem(e.type, e.data))
        }
        if (image.isNotEmpty()) {
            if (validateMedia(image, "IMAGE", mediaEntries, missing, issues, imageLabel) != null) {
                items.add(PackageItem("IMAGE", image))
            }
        }
        if (audio.isNotEmpty()) {
            if (validateMedia(audio, "AUDIO", mediaEntries, missing, issues, audioLabel) != null) {
                items.add(PackageItem("AUDIO", audio))
            }
        }
        return if (items.isEmpty()) null else PackageFace(number, items)
    }

    /** Simple five-face table and old two-face table: one row per card, validated row by row. */
    private fun analyzeSimple(
        header: Csv.Row,
        index: Map<String, Int>,
        rows: List<Csv.Row>,
        mediaEntries: Set<String>,
        format: Format
    ): ScanResult {
        val cards = ArrayList<ScannedCard>()
        val problems = ArrayList<Problem>()
        val missing = LinkedHashSet<String>()
        val faceCount = if (format == Format.LEGACY) 2 else 5

        for (r in rows) {
            val issues = ArrayList<String>()
            fun cell(label: String): String {
                val i = index[label] ?: return ""
                return r.cells.getOrNull(i) ?: ""
            }
            if (r.cells.size > header.cells.size) issues.add("Row has more columns than the header")

            val presentFaces = ArrayList<PackageFace>()
            for (n in 1..faceCount) {
                val legacy = format == Format.LEGACY
                val text = cell(if (legacy) (if (n == 1) "front" else "back") else "face${n}_text")
                val imageLabel = if (legacy) (if (n == 1) "front_image" else "back_image") else "face${n}_image"
                val audioLabel = if (legacy) (if (n == 1) "front_audio" else "back_audio") else "face${n}_audio"
                val face = buildFace(
                    n, text, cell(imageLabel).trim(), imageLabel, cell(audioLabel).trim(), audioLabel,
                    mediaEntries, missing, issues
                )
                if (face != null) presentFaces.add(face)
            }

            if (presentFaces.isEmpty()) {
                issues.add("Card has no content on any face")
            } else if (format == Format.LEGACY) {
                if (presentFaces.size < 2 || presentFaces[0].number != 1) {
                    issues.add("Both Face 1 and Face 2 need text, image or audio")
                }
            } else {
                val numbers = presentFaces.map { it.number }
                if (numbers != (1..numbers.size).toList()) {
                    val firstMissing = (1..5).first { it !in numbers }
                    val hasAfter = numbers.any { it > firstMissing }
                    if (firstMissing == 1 || hasAfter) {
                        issues.add("Faces must be filled in order from Face 1 with no gaps (Face $firstMissing is empty)")
                    } else {
                        issues.add("Card needs at least 2 faces")
                    }
                }
            }

            if (issues.isEmpty()) {
                cards.add(ScannedCard(r.line, PackageCard(presentFaces.sortedBy { it.number }, "")))
            } else {
                problems.add(Problem(r.line, issues.distinct().joinToString("; "), rowSnippet(r)))
            }
        }

        return ScanResult(
            cards = cards,
            problems = problems,
            missing = missing.toList().sorted(),
            totalCards = rows.size,
            format = format
        )
    }

    /**
     * Items to save for one scanned card. [storedMedia] maps a package file name
     * (inside media/) to the app's saved file name. Returns null if a referenced
     * media file has no saved copy. Faces keep their numbers (minus 1 for storage),
     * so a lossless card's face order is preserved.
     */
    fun itemsFor(card: PackageCard, storedMedia: Map<String, String>): List<NewItem>? {
        val out = ArrayList<NewItem>()
        for (face in card.faces.sortedBy { it.number }) {
            var pos = 0
            for (item in face.items) {
                if (item.data.isBlank()) continue
                val data = when (item.type) {
                    "TEXT", "LATEX", "INK" -> item.data
                    "IMAGE", "AUDIO" -> storedMedia[item.data] ?: return null
                    else -> return null
                }
                out.add(NewItem(face.number - 1, pos, item.type, data))
                pos++
            }
        }
        return out
    }

    /** Escape one field per RFC 4180. */
    private fun esc(s: String): String = Csv.csvEsc(s)

    /**
     * Lossless cards.csv text: one row per item, with the card's tags on its first row.
     * Header: card,face,pos,type,data,tags.
     */
    fun buildCsv(cards: List<PackageCard>): String {
        val sb = StringBuilder()
        sb.append(LOSSLESS_HEADER.joinToString(",")).append("\r\n")
        cards.forEachIndexed { ci, card ->
            var first = true
            for (face in card.faces.sortedBy { it.number }) {
                var pos = 0
                for (item in face.items) {
                    if (item.data.isBlank()) continue
                    pos++
                    val fields = listOf(
                        (ci + 1).toString(),
                        face.number.toString(),
                        pos.toString(),
                        item.type,
                        item.data,
                        if (first) card.tags else ""
                    )
                    first = false
                    sb.append(fields.joinToString(",") { esc(it) }).append("\r\n")
                }
            }
        }
        return sb.toString()
    }

    /**
     * Map stored cards (items as SourceItem rows) to a lossless export plan.
     * Every item is carried: text, formulas, pictures, recordings and handwriting,
     * in saved order on every face, plus the card's tags. Only missing/unknown
     * items are left out and counted.
     */
    fun planExport(cards: List<SourceCard>, exists: (String, String) -> Boolean): ExportPlan {
        val outCards = ArrayList<PackageCard>()
        val media = LinkedHashSet<ExportMedia>()
        var skippedCards = 0
        var skippedItems = 0

        for (card in cards) {
            val items = card.items.filter { it.data.isNotBlank() }
            val faces = ArrayList<PackageFace>()
            val localMedia = ArrayList<ExportMedia>()
            val byFace = items.groupBy { it.face }
            for (faceIndex in byFace.keys.sorted()) {
                val faceItems = byFace.getValue(faceIndex).sortedBy { it.pos }
                if (faceIndex < 0 || faceIndex > 4) {
                    skippedItems += faceItems.size
                    continue
                }
                val outItems = ArrayList<PackageItem>()
                for (it in faceItems) {
                    when (it.type) {
                        "TEXT", "LATEX", "INK" -> outItems.add(PackageItem(it.type, it.data))
                        "IMAGE", "AUDIO" -> {
                            if (isAllowedFor(it.type, it.data) && exists(it.type, it.data)) {
                                outItems.add(PackageItem(it.type, it.data))
                                localMedia.add(ExportMedia(it.type, it.data))
                            } else {
                                skippedItems++
                            }
                        }
                        else -> skippedItems++
                    }
                }
                if (outItems.isNotEmpty()) faces.add(PackageFace(faceIndex + 1, outItems))
            }
            if (faces.isEmpty()) {
                skippedCards++
            } else {
                outCards.add(PackageCard(faces, card.tags))
                media.addAll(localMedia)
            }
        }
        return ExportPlan(outCards, media.toList(), skippedCards, skippedItems)
    }

    /**
     * Write cards.csv and the referenced media into a ZIP. [openMedia] returns
     * a fresh stream for each file to include, or null if it is missing.
     * Returns the number of media files that could not be opened.
     */
    fun writeZip(
        out: OutputStream,
        cards: List<PackageCard>,
        media: List<ExportMedia>,
        openMedia: (ExportMedia) -> InputStream?
    ): Int {
        var missing = 0
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(CSV_NAME))
            zip.write(buildCsv(cards).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            val seen = HashSet<String>()
            for (m in media) {
                if (!isSafeFileName(m.name) || !seen.add(mediaEntry(m.name))) {
                    if (m.name.isBlank() || !isSafeFileName(m.name)) missing++
                    continue
                }
                val input = openMedia(m)
                if (input == null) {
                    missing++
                    continue
                }
                input.use { ins ->
                    zip.putNextEntry(ZipEntry(mediaEntry(m.name)))
                    ins.copyTo(zip)
                    zip.closeEntry()
                }
            }
        }
        return missing
    }
}
