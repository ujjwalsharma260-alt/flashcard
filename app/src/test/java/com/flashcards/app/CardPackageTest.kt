package com.flashcards.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardPackageTest {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
    private val m4a = byteArrayOf(0, 0, 0, 0x18, 0x66, 0x74, 0x79, 0x70, 0x4D, 0x34, 0x41)

    private fun zipBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, data) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) out[e.name] = z.readBytes()
                z.closeEntry()
            }
        }
        return out
    }

    @Test
    fun quotedCommaAndMultilineTextSurviveZipScanAndCsvBuild() {
        val csv = "front,back,front_image,back_image,front_audio,back_audio\r\n" +
            "\"2,4,6-Trinitrotoluene\",\"Line one\r\nLine two\",,aspirin.png,,\r\n"
        val zip = zipBytes(listOf(
            "cards.csv" to csv.toByteArray(Charsets.UTF_8),
            "media/aspirin.png" to png
        ))
        val scan = CardPackage.scanZip(ByteArrayInputStream(zip))
        assertNull(scan.error)
        assertEquals(1, scan.cards.size)
        assertEquals(0, scan.problems.size)
        assertEquals(0, scan.missing.size)
        val c = scan.cards[0].card
        assertEquals("2,4,6-Trinitrotoluene", c.front)
        assertEquals("Line one\nLine two", c.back)
        assertEquals("aspirin.png", c.backImage)

        val built = CardPackage.buildCsv(listOf(c))
        assertTrue(built.startsWith("front,back,front_image,back_image,front_audio,back_audio\r\n"))
        assertTrue(built.contains("\"2,4,6-Trinitrotoluene\""))
        assertTrue(built.contains("\"Line one\nLine two\""))

        val again = CardPackage.analyze(built, setOf("aspirin.png"))
        assertNull(again.error)
        assertEquals(c, again.cards.single().card)
    }

    @Test
    fun headerIsMatchedByNameInAnyOrderAndMissingMediaColumnsAreEmpty() {
        val csv = "extra,back,front\nignored,Answer,\"Question, with comma\"\n"
        val scan = CardPackage.analyze(csv, emptySet())
        assertNull(scan.error)
        assertEquals(1, scan.cards.size)
        val c = scan.cards[0].card
        assertEquals("Question, with comma", c.front)
        assertEquals("Answer", c.back)
        assertEquals("", c.frontImage)
        assertEquals("", c.backAudio)
    }

    @Test
    fun missingFileRowIsSkippedAndReportedWhileValidRowsContinue() {
        val csv = "front,back,front_image,back_image\n" +
            "Q1,A1,missing.png,\n" +
            "Q2,A2,,ok.png\n"
        val scan = CardPackage.analyze(csv, setOf("ok.png"))
        assertEquals(1, scan.cards.size)
        assertEquals("Q2", scan.cards[0].card.front)
        assertEquals(listOf("missing.png"), scan.missing)
        assertEquals(1, scan.problems.size)
        assertTrue(scan.problems[0].reason.contains("Missing media file: missing.png"))
    }

    @Test
    fun unsafePathsWrongTypesEmptySidesAndExtraColumnsAreRejected() {
        val media = setOf("pic.png", "sound.mp3")
        val csv = "front,back,front_image,back_image,front_audio,back_audio\n" +
            "Q,A,../pic.png,,,\n" +
            "Q,A,sub/pic.png,,,\n" +
            "Q,A,/pic.png,,,\n" +
            "Q,A,C:\\pic.png,,,\n" +
            "Q,A,pic.png,,,sound.wav\n" +
            "Q,A,..\\pic.png,,,\n" +
            "Q,,,alert.mp3,,\n" +
            ",A,,,\n" +
            "Q,A,pic.png,,,sound.mp3,extra\n"
        val scan = CardPackage.analyze(csv, media)
        assertEquals(0, scan.cards.size)
        assertEquals(9, scan.problems.size)
        assertTrue(scan.problems[0].reason.contains("must be only a name inside media/"))
        assertTrue(scan.problems[1].reason.contains("must be only a name inside media/"))
        assertTrue(scan.problems[2].reason.contains("must be only a name inside media/"))
        assertTrue(scan.problems[3].reason.contains("must be only a name inside media/"))
        assertTrue(scan.problems[4].reason.contains("unsupported file type"))
        assertTrue(scan.problems[5].reason.contains("must be only a name inside media/"))
        assertTrue(scan.problems[6].reason.contains("unsupported file type"))
        assertTrue(scan.problems[7].reason.contains("Front side has no text, image or audio"))
        assertTrue(scan.problems[8].reason.contains("more columns than the header"))
        assertTrue(scan.missing.isEmpty())
    }

    @Test
    fun zipEntriesOutsideMediaFolderCannotSatisfyCsvReferences() {
        val csv = "front,back,front_image\nQ,A,evil.png\n"
        val zip = zipBytes(listOf(
            "cards.csv" to csv.toByteArray(),
            "../evil.png" to png,
            "media/../evil.png" to png,
            "media/sub/evil.png" to png
        ))
        val scan = CardPackage.scanZip(ByteArrayInputStream(zip))
        assertNull(scan.error)
        assertEquals(0, scan.cards.size)
        assertEquals(1, scan.problems.size)
        assertEquals(listOf("evil.png"), scan.missing)
        assertFalse(CardPackage.isSafeFileName("../evil.png"))
        assertFalse(CardPackage.isSafeFileName("sub/evil.png"))
        assertNull(CardPackage.mediaFileName("media/../evil.png"))
        assertNull(CardPackage.mediaFileName("media/sub/evil.png"))
        assertNull(CardPackage.mediaFileName("images/evil.png"))
    }

    @Test
    fun missingCsvOrHeaderColumnsGiveClearErrors() {
        val noCsv = CardPackage.scanZip(ByteArrayInputStream(zipBytes(listOf("media/a.png" to png))))
        val noCsvError = noCsv.error
        assertNotNull(noCsvError)
        assertTrue(noCsvError.contains("cards.csv"))

        val noHeader = CardPackage.analyze("onlyonecolumn\nQ\n", emptySet())
        val noHeaderError = noHeader.error
        assertNotNull(noHeaderError)
        assertTrue(noHeaderError.contains("front and back"))

        val notZip = CardPackage.scanZip(ByteArrayInputStream("hello".toByteArray()))
        assertNotNull(notZip.error)
    }

    @Test
    fun itemsForBuildsTextImageAudioItemsOnBothFaces() {
        val card = CardPackage.PackageCard(
            front = "Question",
            back = "Answer",
            frontImage = "q.png",
            backImage = "a.png",
            frontAudio = "q.mp3",
            backAudio = "a.m4a"
        )
        val stored = mapOf("q.png" to "1.png", "a.png" to "2.png", "q.mp3" to "3.mp3", "a.m4a" to "4.m4a")
        val items = CardPackage.itemsFor(card, stored)!!
        assertEquals(
            listOf(
                CardPackage.NewItem(0, 0, "TEXT", "Question"),
                CardPackage.NewItem(0, 1, "IMAGE", "1.png"),
                CardPackage.NewItem(0, 2, "AUDIO", "3.mp3"),
                CardPackage.NewItem(1, 0, "TEXT", "Answer"),
                CardPackage.NewItem(1, 1, "IMAGE", "2.png"),
                CardPackage.NewItem(1, 2, "AUDIO", "4.m4a")
            ),
            items
        )
        assertNull(CardPackage.itemsFor(card, stored - "q.png"))

        val formula = CardPackage.itemsFor(
            CardPackage.PackageCard(front = "\$\$x^2\$\$", back = "b"),
            emptyMap()
        )!!
        assertEquals("LATEX", formula.first().type)
        assertEquals("x^2", formula.first().data)
    }

    @Test
    fun planExportMapsFacesAndCountsSkippedContent() {
        val cards = listOf(
            CardPackage.SourceCard(
                1,
                listOf(
                    CardPackage.SourceItem(0, 0, "TEXT", "Q"),
                    CardPackage.SourceItem(0, 1, "IMAGE", "one.png"),
                    CardPackage.SourceItem(0, 2, "IMAGE", "two.png"),
                    CardPackage.SourceItem(0, 3, "INK", "i1,100,100"),
                    CardPackage.SourceItem(1, 0, "LATEX", "x^2"),
                    CardPackage.SourceItem(1, 1, "AUDIO", "a.mp3"),
                    CardPackage.SourceItem(2, 0, "TEXT", "extra face")
                )
            ),
            CardPackage.SourceCard(2, listOf(CardPackage.SourceItem(0, 0, "TEXT", "only front"))),
            CardPackage.SourceCard(
                3,
                listOf(
                    CardPackage.SourceItem(0, 0, "TEXT", "Q3"),
                    CardPackage.SourceItem(1, 0, "IMAGE", "missing.png")
                )
            )
        )
        val plan = CardPackage.planExport(cards) { _, name -> name != "missing.png" }
        assertEquals(1, plan.cards.size)
        assertEquals(
            CardPackage.PackageCard("Q", "\$\$x^2\$\$", "one.png", "", "", "a.mp3"),
            plan.cards[0]
        )
        assertEquals(
            listOf(CardPackage.ExportMedia("IMAGE", "one.png"), CardPackage.ExportMedia("AUDIO", "a.mp3")),
            plan.media
        )
        assertEquals(2, plan.skippedCards)
        assertEquals(3, plan.skippedItems)
    }

    @Test
    fun sampleThreeCardPackageExportsAndReimports() {
        val inputCsv = "front,back,front_image,back_image,front_audio,back_audio\n" +
            "What is the structure?,,,structure.png,,\n" +
            "What does it sound like?,Play the clip,,,clip.m4a,\n" +
            "\"2,4,6-Trinitrotoluene\",An explosive compound,,,,\n"
        val inputZip = zipBytes(
            listOf(
                "cards.csv" to inputCsv.toByteArray(Charsets.UTF_8),
                "media/structure.png" to png,
                "media/clip.m4a" to m4a
            )
        )

        // 1. Import scan: all three rows valid, both media files found.
        val scan = CardPackage.scanZip(ByteArrayInputStream(inputZip))
        assertNull(scan.error)
        assertEquals(3, scan.cards.size)
        assertEquals(0, scan.problems.size)
        assertEquals(0, scan.missing.size)
        assertEquals("2,4,6-Trinitrotoluene", scan.cards[2].card.front)

        // 2. Simulate saving to app storage under new unique names and building Item rows.
        val storedMap = mapOf("structure.png" to "stored-image.png", "clip.m4a" to "stored-clip.m4a")
        val storedBytes = mapOf(
            "IMAGE/stored-image.png" to png,
            "AUDIO/stored-clip.m4a" to m4a
        )
        val sourceCards = scan.cards.mapIndexed { i, sc ->
            val newItems = CardPackage.itemsFor(sc.card, storedMap)!!
            CardPackage.SourceCard((i + 1).toLong(), newItems.map {
                CardPackage.SourceItem(it.face, it.pos, it.type, it.data)
            })
        }
        val firstItems = sourceCards[0].items
        assertEquals(listOf(0, 1), firstItems.map { it.face })
        assertEquals("IMAGE", firstItems.first { it.face == 1 }.type)
        assertEquals("stored-image.png", firstItems.first { it.face == 1 }.data)
        assertEquals("AUDIO", sourceCards[1].items.first { it.type == "AUDIO" }.type)

        // 3. Export plan + ZIP bytes, as the app does.
        val plan = CardPackage.planExport(sourceCards) { kind, name ->
            storedBytes.containsKey("$kind/$name")
        }
        assertEquals(3, plan.cards.size)
        assertEquals(0, plan.skippedCards)
        assertEquals(0, plan.skippedItems)
        val exportedCsv = CardPackage.buildCsv(plan.cards)
        assertTrue(exportedCsv.contains("\"2,4,6-Trinitrotoluene\""))
        assertTrue(exportedCsv.startsWith("front,back,front_image,back_image,front_audio,back_audio\r\n"))

        val out = ByteArrayOutputStream()
        val missing = CardPackage.writeZip(out, plan.cards, plan.media) { m ->
            storedBytes["${m.kind}/${m.name}"]?.let { ByteArrayInputStream(it) }
        }
        assertEquals(0, missing)
        val exportedZip = out.toByteArray()

        val entries = unzip(exportedZip)
        assertNotNull(entries["cards.csv"])
        assertTrue(entries.containsKey("media/stored-image.png"))
        assertTrue(entries.containsKey("media/stored-clip.m4a"))
        assertTrue(entries.getValue("media/stored-image.png").contentEquals(png))
        assertTrue(entries.getValue("media/stored-clip.m4a").contentEquals(m4a))

        // 4. Re-import the exported ZIP: no missing files, all three cards back.
        val again = CardPackage.scanZip(ByteArrayInputStream(exportedZip))
        assertNull(again.error)
        assertEquals(3, again.cards.size)
        assertEquals(0, again.problems.size)
        assertEquals(0, again.missing.size)
        val reimported = again.cards.map { it.card }
        val imageCard = reimported.first { it.front == "What is the structure?" }
        assertEquals("", imageCard.back)
        assertEquals("stored-image.png", imageCard.backImage)
        val audioCard = reimported.first { it.front == "What does it sound like?" }
        assertEquals("stored-clip.m4a", audioCard.frontAudio)
        val commaCard = reimported.first { it.front == "2,4,6-Trinitrotoluene" }
        assertEquals("An explosive compound", commaCard.back)

        val newStored = mapOf("stored-image.png" to "new-image.png", "stored-clip.m4a" to "new-clip.m4a")
        for (sc in again.cards) {
            assertNotNull(CardPackage.itemsFor(sc.card, newStored))
        }
    }
}
