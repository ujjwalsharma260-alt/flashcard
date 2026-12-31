package com.flashcards.app

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

/** Android file + database glue for ZIP card packages. Format rules live in CardPackage. */
object CardPackageStore {

    data class ImportOutcome(
        val cards: Int = 0,
        val mediaCopied: Int = 0,
        val skipped: Int = 0,
        val error: String? = null
    )

    private fun audioDir(ctx: Context): File = File(ctx.filesDir, "audio").apply { mkdirs() }

    suspend fun preview(ctx: Context, uri: Uri): CardPackage.ScanResult = withContext(Dispatchers.IO) {
        try {
            val ins = ctx.contentResolver.openInputStream(uri)
                ?: return@withContext CardPackage.ScanResult(error = "Could not open that file.")
            ins.use { CardPackage.scanZip(it) }
        } catch (e: Exception) {
            CardPackage.ScanResult(error = "Could not read that file (${e.message ?: "error"}).")
        }
    }

    suspend fun importPackage(ctx: Context, db: Db, uri: Uri, deckId: Long): ImportOutcome = withContext(Dispatchers.IO) {
        try {
            val ins = ctx.contentResolver.openInputStream(uri)
                ?: return@withContext ImportOutcome(error = "Could not open that file.")
            val scan = ins.use { CardPackage.scanZip(it) }
            if (scan.error != null) return@withContext ImportOutcome(error = scan.error)
            if (scan.cards.isEmpty()) return@withContext ImportOutcome(cards = 0, skipped = scan.problems.size)

            // Choose a fresh, non-existing stored file name for every referenced media file.
            val targets = LinkedHashMap<String, File>()
            for (sc in scan.cards) {
                for (ref in sc.card.mediaRefs()) {
                    if (!targets.containsKey(ref.fileName)) {
                        val dir = if (ref.kind == "AUDIO") audioDir(ctx) else ImageStore.dir(ctx)
                        val ext = CardPackage.extensionOf(ref.fileName)
                        var f: File
                        do {
                            f = File(dir, UUID.randomUUID().toString() + (if (ext.isNotEmpty()) ".$ext" else ""))
                        } while (f.exists())
                        targets[ref.fileName] = f
                    }
                }
            }

            val created = ArrayList<File>()
            try {
                val copied = HashSet<String>()
                val zipIns = ctx.contentResolver.openInputStream(uri)
                    ?: return@withContext ImportOutcome(error = "Could not open that file.")
                zipIns.use { zi ->
                    ZipInputStream(zi.buffered()).use { zip ->
                        while (true) {
                            val e = zip.nextEntry ?: break
                            if (!e.isDirectory) {
                                val fn = CardPackage.mediaFileName(e.name)
                                if (fn != null && targets.containsKey(fn) && fn !in copied) {
                                    val target = targets.getValue(fn)
                                    created.add(target)
                                    target.outputStream().use { out -> zip.copyTo(out) }
                                    copied.add(fn)
                                }
                            }
                            zip.closeEntry()
                        }
                    }
                }

                val stored = copied.associateWith { targets.getValue(it).name }
                var n = 0
                db.withTransaction {
                    val dao = db.dao()
                    for (sc in scan.cards) {
                        val newItems = CardPackage.itemsFor(sc.card, stored) ?: continue
                        val cid = dao.insertCard(Flashcard(deckId = deckId, tags = sc.card.tags))
                        dao.insertItems(newItems.map {
                            Item(cardId = cid, face = it.face, pos = it.pos, type = it.type, data = it.data)
                        })
                        n++
                    }
                }
                if (n == 0) {
                    for (f in created) try { f.delete() } catch (_: Exception) { }
                }
                ImportOutcome(cards = n, mediaCopied = if (n == 0) 0 else copied.size, skipped = scan.problems.size)
            } catch (e: Exception) {
                for (f in created) try { f.delete() } catch (_: Exception) { }
                ImportOutcome(error = "Import failed: ${e.message ?: "unknown error"}")
            }
        } catch (e: Exception) {
            ImportOutcome(error = "Import failed: ${e.message ?: "unknown error"}")
        }
    }

    /**
     * Export the given cards as a lossless ZIP card package (cards.csv + media/).
     * Every item is written (all faces, text, formulas, pictures, recordings, handwriting)
     * plus the cards' tags. Media entries use the app's stored file names (unique UUID names).
     */
    suspend fun export(ctx: Context, db: Db, cardIds: List<Long>, uri: Uri): String = withContext(Dispatchers.IO) {
        val dao = db.dao()
        val ids = cardIds.distinct().sorted()
        val items = ids.chunked(500).flatMap { dao.itemsOf(it) }
        val byCard = items.groupBy { it.cardId }
        val tags = if (ids.isEmpty()) emptyMap() else dao.tagsOf(ids).associate { it.id to it.tags }
        val sources = ids.map { id ->
            CardPackage.SourceCard(
                id,
                (byCard[id] ?: emptyList()).map {
                    CardPackage.SourceItem(it.face, it.pos, it.type, it.data)
                },
                tags[id] ?: ""
            )
        }

        fun fileFor(kind: String, name: String): File =
            if (kind == "AUDIO") audioFile(ctx, name) else ImageStore.file(ctx, name)

        val plan = CardPackage.planExport(sources) { kind, name ->
            try {
                val f = fileFor(kind, name)
                f.exists() && f.isFile
            } catch (e: Exception) {
                false
            }
        }

        var writeMissing = 0
        val error = try {
            val out = ctx.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Cannot open file")
            out.use { o ->
                writeMissing = CardPackage.writeZip(o, plan.cards, plan.media) { m ->
                    val f = fileFor(m.kind, m.name)
                    if (f.exists() && f.isFile) f.inputStream() else null
                }
            }
            null
        } catch (e: Exception) {
            e.message ?: "could not write file"
        }
        if (error != null) return@withContext "Export failed: $error"

        val parts = ArrayList<String>()
        val n = plan.cards.size
        val itemCount = plan.cards.sumOf { c -> c.faces.sumOf { it.items.size } }
        val mediaCount = plan.media.size
        parts.add(
            "Exported $n card${if (n == 1) "" else "s"} as ZIP (cards.csv + media): " +
                "$itemCount item${if (itemCount == 1) "" else "s"}, $mediaCount media file${if (mediaCount == 1) "" else "s"}"
        )
        if (plan.skippedCards > 0) parts.add("${plan.skippedCards} empty card(s) skipped")
        if (plan.skippedItems > 0) parts.add("${plan.skippedItems} item(s) skipped (missing file or unknown type)")
        if (writeMissing > 0) parts.add("$writeMissing media file(s) missing")
        parts.joinToString(". ")
    }
}
