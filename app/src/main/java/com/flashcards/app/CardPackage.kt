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
 * Pure Kotlin (no Android imports) so the whole format, validation and
 * round-trip can be unit tested on the JVM. File copying and Room saving live
 * in CardPackageStore.
 */
object CardPackage {
    const val CSV_NAME = "cards.csv"
    const val MEDIA_DIR = "media/"
    private const val MAX_CSV_BYTES = 20 * 1024 * 1024

    val HEADER = listOf("front", "back", "front_image", "back_image", "front_audio", "back_audio")
    val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp")
    val AUDIO_EXT = setOf("mp3", "m4a")

    /** One CSV row: front/back text and the (bare) media file names inside media/. */
    data class PackageCard(
        val front: String = "",
        val back: String = "",
        val frontImage: String = "",
        val backImage: String = "",
        val frontAudio: String = "",
        val backAudio: String = ""
    ) {
        fun mediaRefs(): List<MediaRef> = listOfNotNull(
            ref(0, "IMAGE", frontImage),
            ref(0, "AUDIO", frontAudio),
            ref(1, "IMAGE", backImage),
            ref(1, "AUDIO", backAudio)
        )

        private fun ref(side: Int, kind: String, name: String): MediaRef? =
            if (name.isBlank()) null else MediaRef(side, kind, name)
    }

    /** A media reference from a CSV row. side 0 = front, 1 = back. kind = IMAGE or AUDIO. */
    data class MediaRef(val side: Int, val kind: String, val fileName: String)

    data class ScannedCard(val line: Int, val card: PackageCard)

    /** A skipped CSV row, with the line number and the reason shown in the preview. */
    data class Problem(val line: Int, val reason: String, val preview: String = "")

    data class ScanResult(
        val cards: List<ScannedCard> = emptyList(),
        val problems: List<Problem> = emptyList(),
        val missing: List<String> = emptyList(),
        val error: String? = null,
        val totalRows: Int = 0
    )

    /** Item ready to save for one imported card. */
    data class NewItem(val face: Int, val pos: Int, val type: String, val data: String)

    /** Item loaded from the database for export. */
    data class SourceItem(val face: Int, val pos: Int, val type: String, val data: String)

    data class SourceCard(val id: Long, val items: List<SourceItem>)

    /** A stored media file that goes into media/ on export. */
    data class ExportMedia(val kind: String, val name: String)

    data class ExportPlan(
        val cards: List<PackageCard>,
        val media: List<ExportMedia>,
        val skippedCards: Int = 0,
        val skippedItems: Int = 0
    )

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

    /** Parse cards.csv and check rows against the media files found in the ZIP. */
    fun analyze(csvText: String, mediaEntries: Set<String>): ScanResult {
        val rows = Csv.parse(csvText, ',')
        if (rows.isEmpty()) return ScanResult(error = "cards.csv is empty.")
        val headerPos = rows.indexOfFirst { r -> r.cells.any { it.isNotBlank() } }
        if (headerPos < 0) return ScanResult(error = "cards.csv has no header row.")
        val header = rows[headerPos]
        val names = header.cells.map { it.trim().lowercase(Locale.ROOT) }
        val index = HashMap<String, Int>()
        for (i in names.indices) if (!index.containsKey(names[i])) index[names[i]] = i
        if (!index.containsKey("front") || !index.containsKey("back")) {
            return ScanResult(error = "cards.csv needs a header row with front and back columns.")
        }
        val cols = HashMap<String, Int>()
        for ((name, idx) in index) if (name in HEADER) cols[name] = idx

        val cards = ArrayList<ScannedCard>()
        val problems = ArrayList<Problem>()
        val missing = LinkedHashSet<String>()
        var total = 0

        for (ri in headerPos + 1 until rows.size) {
            val r = rows[ri]
            if (r.cells.all { it.isBlank() }) continue
            total++

            fun cell(name: String): String {
                val i = cols[name] ?: return ""
                return r.cells.getOrNull(i) ?: ""
            }

            val front = cell("front")
            val back = cell("back")
            val rawFrontImage = cell("front_image").trim()
            val rawBackImage = cell("back_image").trim()
            val rawFrontAudio = cell("front_audio").trim()
            val rawBackAudio = cell("back_audio").trim()

            val issues = ArrayList<String>()
            if (r.cells.size > header.cells.size) issues.add("Row has more columns than the header")
            if (front.isBlank() && rawFrontImage.isEmpty() && rawFrontAudio.isEmpty()) {
                issues.add("Front side has no text, image or audio")
            }
            if (back.isBlank() && rawBackImage.isEmpty() && rawBackAudio.isEmpty()) {
                issues.add("Back side has no text, image or audio")
            }

            val frontImage = checkMedia(rawFrontImage, "IMAGE", "front_image", mediaEntries, missing, issues)
            val backImage = checkMedia(rawBackImage, "IMAGE", "back_image", mediaEntries, missing, issues)
            val frontAudio = checkMedia(rawFrontAudio, "AUDIO", "front_audio", mediaEntries, missing, issues)
            val backAudio = checkMedia(rawBackAudio, "AUDIO", "back_audio", mediaEntries, missing, issues)

            if (issues.isEmpty()) {
                cards.add(ScannedCard(r.line, PackageCard(front, back, frontImage, backImage, frontAudio, backAudio)))
            } else {
                val snippet = listOf(front, back).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ")
                problems.add(Problem(r.line, issues.distinct().joinToString("; "), snippet.take(120)))
            }
        }
        return ScanResult(cards, problems, missing.toList().sorted(), totalRows = total)
    }

    private fun checkMedia(
        raw: String,
        kind: String,
        column: String,
        mediaEntries: Set<String>,
        missing: MutableSet<String>,
        issues: MutableList<String>
    ): String {
        if (raw.isEmpty()) return ""
        if (!isSafeFileName(raw)) {
            issues.add("$column: file name must be only a name inside media/ (got \"$raw\")")
            return ""
        }
        if (!isAllowedFor(kind, raw)) {
            val want = if (kind == "IMAGE") "png, jpg, jpeg or webp" else "mp3 or m4a"
            issues.add("$column: unsupported file type for \"$raw\" (use $want)")
            return ""
        }
        if (raw !in mediaEntries) {
            missing.add(raw)
            issues.add("Missing media file: $raw")
            return ""
        }
        return raw
    }

    /**
     * Items to save for one scanned card. [storedMedia] maps a package file name
     * (inside media/) to the app's saved file name. Returns null if a referenced
     * media file has no saved copy.
     */
    fun itemsFor(card: PackageCard, storedMedia: Map<String, String>): List<NewItem>? {
        val out = ArrayList<NewItem>()

        fun addFace(face: Int, text: String, image: String, audio: String): Boolean {
            var pos = 0
            if (text.isNotBlank()) {
                val e = Csv.cellToItem(text)
                out.add(NewItem(face, pos, e.type, e.data))
                pos++
            }
            if (image.isNotBlank()) {
                val stored = storedMedia[image] ?: return false
                out.add(NewItem(face, pos, "IMAGE", stored))
                pos++
            }
            if (audio.isNotBlank()) {
                val stored = storedMedia[audio] ?: return false
                out.add(NewItem(face, pos, "AUDIO", stored))
            }
            return true
        }

        if (!addFace(0, card.front, card.frontImage, card.frontAudio)) return null
        if (!addFace(1, card.back, card.backImage, card.backAudio)) return null
        return out
    }

    /** Escape one field per RFC 4180. */
    private fun esc(s: String): String = Csv.csvEsc(s)

    /** cards.csv text with the required header row and quoted commas/line breaks. */
    fun buildCsv(cards: List<PackageCard>): String {
        val sb = StringBuilder()
        sb.append(HEADER.joinToString(",")).append("\r\n")
        for (c in cards) {
            val fields = listOf(c.front, c.back, c.frontImage, c.backImage, c.frontAudio, c.backAudio)
            sb.append(fields.joinToString(",") { esc(it) }).append("\r\n")
        }
        return sb.toString()
    }

    /**
     * Map stored cards (faces as Item rows) to package rows:
     * face 1 -> front, face 2 -> back; text and formulas joined with a newline;
     * first existing image/audio per side. Anything the 6 columns cannot hold
     * (extra faces, extra media, handwriting, missing files) is counted in
     * skippedCards / skippedItems.
     */
    fun planExport(cards: List<SourceCard>, exists: (String, String) -> Boolean): ExportPlan {
        val outCards = ArrayList<PackageCard>()
        val media = LinkedHashSet<ExportMedia>()
        var skippedCards = 0
        var skippedItems = 0

        for (card in cards) {
            val items = card.items.filter { it.data.isNotBlank() }
            val byFace = items.groupBy { it.face }
            var localSkipped = items.count { it.face < 0 || it.face >= 2 }
            val localMedia = ArrayList<ExportMedia>()

            fun side(face: Int): Triple<String, String, String> {
                val list = (byFace[face] ?: emptyList()).sortedBy { it.pos }
                val texts = ArrayList<String>()
                for (it in list) {
                    when (it.type) {
                        "TEXT" -> texts.add(it.data)
                        "LATEX" -> texts.add("\$\$" + it.data + "\$\$")
                    }
                }
                fun mediaName(kind: String): String {
                    var chosen = ""
                    for (it in list) {
                        if (it.type != kind) continue
                        if (chosen.isEmpty() && isAllowedFor(kind, it.data) && exists(kind, it.data)) {
                            chosen = it.data
                        } else {
                            localSkipped++
                        }
                    }
                    if (chosen.isNotEmpty()) localMedia.add(ExportMedia(kind, chosen))
                    return chosen
                }
                val image = mediaName("IMAGE")
                val audio = mediaName("AUDIO")
                for (it in list) {
                    if (it.type != "TEXT" && it.type != "LATEX" && it.type != "IMAGE" && it.type != "AUDIO") {
                        localSkipped++
                    }
                }
                return Triple(texts.joinToString("\n"), image, audio)
            }

            val f = side(0)
            val b = side(1)
            val frontEmpty = f.first.isBlank() && f.second.isEmpty() && f.third.isEmpty()
            val backEmpty = b.first.isBlank() && b.second.isEmpty() && b.third.isEmpty()
            if (frontEmpty || backEmpty) {
                skippedCards++
            } else {
                outCards.add(PackageCard(f.first, b.first, f.second, b.second, f.third, b.third))
                skippedItems += localSkipped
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
