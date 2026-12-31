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
    fun losslessRoundTripKeepsAllFacesItemsMediaAndTags() {
        val ink = "i1,1000,750|0,42,100,200,500,10,150,300,200"
        val cards = listOf(
            CardPackage.SourceCard(
                1,
                listOf(
                    CardPackage.SourceItem(0, 0, "TEXT", "Line one\nLine two, with \"quotes\""),
                    CardPackage.SourceItem(0, 1, "IMAGE", "diagram.png"),
                    CardPackage.SourceItem(0, 2, "IMAGE", "diagram2.png"),
                    CardPackage.SourceItem(0, 3, "INK", ink),
                    CardPackage.SourceItem(0, 4, "AUDIO", "voice.mp3"),
                    CardPackage.SourceItem(1, 0, "LATEX", "x^2 + y^2"),
                    CardPackage.SourceItem(2, 0, "TEXT", "Extra face text"),
                    CardPackage.SourceItem(3, 0, "AUDIO", "a.m4a")
                ),
                "#biology,#cell"
            ),
            CardPackage.SourceCard(
                2,
                listOf(
                    CardPackage.SourceItem(0, 0, "TEXT", "Q2"),
                    CardPackage.SourceItem(1, 0, "TEXT", "A2")
                )
            )
        )
        val storedBytes = mapOf(
            "IMAGE/diagram.png" to png,
            "IMAGE/diagram2.png" to png,
            "AUDIO/voice.mp3" to m4a,
            "AUDIO/a.m4a" to m4a
        )
        val plan = CardPackage.planExport(cards) { kind, name -> storedBytes.containsKey("$kind/$name") }
        assertEquals(2, plan.cards.size)
        assertEquals(0, plan.skippedCards)
        assertEquals(0, plan.skippedItems)
        assertEquals("#biology,#cell", plan.cards[0].tags)
        assertEquals(listOf(1, 2, 3, 4), plan.cards[0].faces.map { it.number })
        assertEquals(listOf(5, 1, 1, 1), plan.cards[0].faces.map { it.items.size })
        assertEquals(
            listOf(
                CardPackage.ExportMedia("IMAGE", "diagram.png"),
                CardPackage.ExportMedia("IMAGE", "diagram2.png"),
                CardPackage.ExportMedia("AUDIO", "voice.mp3"),
                CardPackage.ExportMedia("AUDIO", "a.m4a")
            ),
            plan.media
        )

        val csv = CardPackage.buildCsv(plan.cards)
        assertTrue(csv.startsWith("card,face,pos,type,data,tags\r\n"))
        assertTrue(csv.contains("\"Line one\nLine two, with \"\"quotes\"\"\""))

        val out = ByteArrayOutputStream()
        val missing = CardPackage.writeZip(out, plan.cards, plan.media) { m ->
            storedBytes["${m.kind}/${m.name}"]?.let { ByteArrayInputStream(it) }
        }
        assertEquals(0, missing)
        val exportedZip = out.toByteArray()
        val entries = unzip(exportedZip)
        assertNotNull(entries["cards.csv"])
        assertTrue(entries.containsKey("media/diagram.png"))
        assertTrue(entries.containsKey("media/diagram2.png"))
        assertTrue(entries.containsKey("media/voice.mp3"))
        assertTrue(entries.containsKey("media/a.m4a"))

        val again = CardPackage.scanZip(ByteArrayInputStream(exportedZip))
        assertNull(again.error)
        assertEquals(CardPackage.Format.LOSSLESS, again.format)
        assertEquals(2, again.cards.size)
        assertEquals(0, again.problems.size)
        assertEquals(0, again.missing.size)
        assertEquals(plan.cards[0], again.cards[0].card)
        assertEquals(plan.cards[1], again.cards[1].card)

        val stored = mapOf(
            "diagram.png" to "stored-1.png",
            "diagram2.png" to "stored-2.png",
            "voice.mp3" to "stored-3.mp3",
            "a.m4a" to "stored-4.m4a"
        )
        val first = CardPackage.itemsFor(again.cards[0].card, stored)!!
        assertEquals(
            listOf(
                CardPackage.NewItem(0, 0, "TEXT", "Line one\nLine two, with \"quotes\""),
                CardPackage.NewItem(0, 1, "IMAGE", "stored-1.png"),
                CardPackage.NewItem(0, 2, "IMAGE", "stored-2.png"),
                CardPackage.NewItem(0, 3, "INK", ink),
                CardPackage.NewItem(0, 4, "AUDIO", "stored-3.mp3"),
                CardPackage.NewItem(1, 0, "LATEX", "x^2 + y^2"),
                CardPackage.NewItem(2, 0, "TEXT", "Extra face text"),
                CardPackage.NewItem(3, 0, "AUDIO", "stored-4.m4a")
            ),
            first
        )
        assertNull(CardPackage.itemsFor(again.cards[0].card, stored - "diagram2.png"))
    }

    @Test
    fun legacyTwoFacePackageStillImports() {
        val csv = "front,back,front_image,back_image,front_audio,back_audio\r\n" +
            "\"2,4,6-Trinitrotoluene\",\"Line one\r\nLine two\",,aspirin.png,,\r\n" +
            "Q2,A2,,,clip.mp3,\r\n"
        val scan = CardPackage.analyze(csv, setOf("aspirin.png", "clip.mp3"))
        assertNull(scan.error)
        assertEquals(CardPackage.Format.LEGACY, scan.format)
        assertEquals(2, scan.cards.size)
        assertEquals(0, scan.problems.size)
        assertEquals(0, scan.missing.size)

        val first = scan.cards[0].card
        assertEquals("", first.tags)
        assertEquals(listOf(1, 2), first.faces.map { it.number })
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "2,4,6-Trinitrotoluene")), first.faces[0].items)
        assertEquals(
            listOf(
                CardPackage.PackageItem("TEXT", "Line one\nLine two"),
                CardPackage.PackageItem("IMAGE", "aspirin.png")
            ),
            first.faces[1].items
        )

        val second = scan.cards[1].card
        assertEquals(
            listOf(CardPackage.PackageItem("TEXT", "Q2"), CardPackage.PackageItem("AUDIO", "clip.mp3")),
            second.faces[0].items
        )
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "A2")), second.faces[1].items)

        val items = CardPackage.itemsFor(first, mapOf("aspirin.png" to "stored-aspirin.png"))!!
        assertEquals(
            listOf(
                CardPackage.NewItem(0, 0, "TEXT", "2,4,6-Trinitrotoluene"),
                CardPackage.NewItem(1, 0, "TEXT", "Line one\nLine two"),
                CardPackage.NewItem(1, 1, "IMAGE", "stored-aspirin.png")
            ),
            items
        )
        assertNull(CardPackage.itemsFor(first, emptyMap()))
    }

    @Test
    fun legacyHeaderIsMatchedByNameInAnyOrder() {
        val scan = CardPackage.analyze("extra,back,front\nignored,Answer,\"Question, with comma\"\n", emptySet())
        assertNull(scan.error)
        assertEquals(CardPackage.Format.LEGACY, scan.format)
        assertEquals(1, scan.cards.size)
        val faces = scan.cards[0].card.faces
        assertEquals(listOf(1, 2), faces.map { it.number })
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "Question, with comma")), faces[0].items)
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "Answer")), faces[1].items)
    }

    @Test
    fun simpleFiveFaceTableBuildsAllFacesWithTextImagesAudioAndFormula() {
        val header = "face1_text,face2_text,face2_image,face3_text,face3_image,face3_audio,face4_text,face5_text"
        val csv = "$header\n" +
            "\"Q1\",\"A1\",pic.png,\"Why?\",why.png,why.mp3,\"Example\",\"Hook\"\n" +
            "\"\$\$x^2\$\$\",\"Answer\",,,,,,\n"
        val scan = CardPackage.analyze(csv, setOf("pic.png", "why.png", "why.mp3"))
        assertNull(scan.error)
        assertEquals(CardPackage.Format.SIMPLE, scan.format)
        assertEquals(2, scan.cards.size)
        assertEquals(0, scan.problems.size)
        assertEquals(0, scan.missing.size)

        val first = scan.cards[0].card
        assertEquals("", first.tags)
        assertEquals(listOf(1, 2, 3, 4, 5), first.faces.map { it.number })
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "Q1")), first.faces[0].items)
        assertEquals(
            listOf(CardPackage.PackageItem("TEXT", "A1"), CardPackage.PackageItem("IMAGE", "pic.png")),
            first.faces[1].items
        )
        assertEquals(
            listOf(
                CardPackage.PackageItem("TEXT", "Why?"),
                CardPackage.PackageItem("IMAGE", "why.png"),
                CardPackage.PackageItem("AUDIO", "why.mp3")
            ),
            first.faces[2].items
        )
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "Example")), first.faces[3].items)
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "Hook")), first.faces[4].items)

        val stored = mapOf("pic.png" to "s-pic.png", "why.png" to "s-why.png", "why.mp3" to "s-why.mp3")
        val items = CardPackage.itemsFor(first, stored)!!
        assertEquals(
            listOf(
                CardPackage.NewItem(0, 0, "TEXT", "Q1"),
                CardPackage.NewItem(1, 0, "TEXT", "A1"),
                CardPackage.NewItem(1, 1, "IMAGE", "s-pic.png"),
                CardPackage.NewItem(2, 0, "TEXT", "Why?"),
                CardPackage.NewItem(2, 1, "IMAGE", "s-why.png"),
                CardPackage.NewItem(2, 2, "AUDIO", "s-why.mp3"),
                CardPackage.NewItem(3, 0, "TEXT", "Example"),
                CardPackage.NewItem(4, 0, "TEXT", "Hook")
            ),
            items
        )

        val formula = scan.cards[1].card
        assertEquals(listOf(1, 2), formula.faces.map { it.number })
        assertEquals(listOf(CardPackage.PackageItem("LATEX", "x^2")), formula.faces[0].items)
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "Answer")), formula.faces[1].items)
    }

    @Test
    fun simpleTableRejectsGapsAndFewerThanTwoFaces() {
        val csv = "face1_text,face2_text,face3_text,face4_text\n" +
            "Q1,,Why?,\n" +
            "Only,,,\n" +
            "Q3,A3,,\n"
        val scan = CardPackage.analyze(csv, emptySet())
        assertNull(scan.error)
        assertEquals(CardPackage.Format.SIMPLE, scan.format)
        assertEquals(1, scan.cards.size)
        assertEquals("Q3", scan.cards[0].card.faces[0].items[0].data)
        assertEquals(2, scan.problems.size)
        assertEquals(3, scan.totalCards)
        assertTrue(scan.problems[0].reason.contains("no gaps"))
        assertTrue(scan.problems[1].reason.contains("at least 2 faces"))
    }

    @Test
    fun losslessProblemsDropWholeCardAndFollowFaceRules() {
        val csv = "card,face,pos,type,data,tags\n" +
            "1,1,1,TEXT,Q,tag-first\n" +
            "1,2,1,TEXT,A,tag-second\n" +
            "2,1,1,TEXT,ok,\n" +
            "2,2,1,IMAGE,missing.png,\n" +
            "3,1,1,TEXT,Q,\n" +
            "3,2,1,FOO,bar,\n" +
            "4,1,1,TEXT,Q,\n" +
            "4,1,2,IMAGE,../evil.png,\n" +
            "5,1,1,TEXT,Q,\n" +
            "5,6,1,TEXT,too high,\n" +
            "6,2,1,TEXT,on face two,\n" +
            "7,1,1,TEXT,gap one,\n" +
            "7,3,1,TEXT,gap three,\n" +
            "8,1,1,TEXT,with image,\n" +
            "8,1,2,IMAGE,ok.png,\n"
        val scan = CardPackage.analyze(csv, setOf("ok.png"))
        assertNull(scan.error)
        assertEquals(CardPackage.Format.LOSSLESS, scan.format)
        assertEquals(8, scan.totalCards)
        assertEquals(4, scan.cards.size)
        assertEquals(4, scan.problems.size)
        assertEquals(listOf("missing.png"), scan.missing)

        // Card 2: one missing media item drops the whole card.
        assertTrue(scan.problems[0].reason.contains("Missing media file: missing.png"))
        // Card 3: unknown type drops the whole card.
        assertTrue(scan.problems[1].reason.contains("unknown type \"FOO\""))
        // Card 4: unsafe path drops the whole card.
        assertTrue(scan.problems[2].reason.contains("must be only a name inside media/"))
        // Card 5: face outside 1..5 drops the whole card.
        assertTrue(scan.problems[3].reason.contains("face must be 1 to 5"))

        // Tags come from the first row only.
        val card1 = scan.cards[0].card
        assertEquals("tag-first", card1.tags)
        assertEquals(listOf(1, 2), card1.faces.map { it.number })

        // A single face is accepted in the lossless table.
        val card6 = scan.cards[1].card
        assertEquals(listOf(2), card6.faces.map { it.number })
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "on face two")), card6.faces[0].items)

        // A gap (faces 1 and 3) is accepted in the lossless table.
        val card7 = scan.cards[2].card
        assertEquals(listOf(1, 3), card7.faces.map { it.number })

        // Multiple items on one face keep their order and media stays referenced.
        val card8 = scan.cards[3].card
        assertEquals(
            listOf(
                CardPackage.PackageItem("TEXT", "with image"),
                CardPackage.PackageItem("IMAGE", "ok.png")
            ),
            card8.faces[0].items
        )

        val items6 = CardPackage.itemsFor(card6, emptyMap())!!
        assertEquals(listOf(CardPackage.NewItem(1, 0, "TEXT", "on face two")), items6)
    }

    @Test
    fun losslessPosOrdersItemsAndBadPosDropsCard() {
        val csv = "card,face,pos,type,data\n" +
            "1,1,2,TEXT,second\n" +
            "1,1,1,TEXT,first\n" +
            "2,1,1,TEXT,ok\n" +
            "2,1,x,TEXT,bad\n"
        val scan = CardPackage.analyze(csv, emptySet())
        assertNull(scan.error)
        assertEquals(1, scan.cards.size)
        assertEquals(
            listOf(CardPackage.PackageItem("TEXT", "first"), CardPackage.PackageItem("TEXT", "second")),
            scan.cards[0].card.faces[0].items
        )
        assertEquals(1, scan.problems.size)
        assertTrue(scan.problems[0].reason.contains("pos must be a number"))
    }

    @Test
    fun missingFileRowIsSkippedAndReportedWhileValidRowsContinue() {
        val csv = "front,back,front_image,back_image\n" +
            "Q1,A1,missing.png,\n" +
            "Q2,A2,,ok.png\n"
        val scan = CardPackage.analyze(csv, setOf("ok.png"))
        assertNull(scan.error)
        assertEquals(1, scan.cards.size)
        assertEquals(listOf(CardPackage.PackageItem("TEXT", "Q2")), scan.cards[0].card.faces[0].items)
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
        assertTrue(scan.problems[7].reason.contains("Both Face 1 and Face 2 need text, image or audio"))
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
    fun missingCsvOrBadHeadersGiveClearErrors() {
        val noCsv = CardPackage.scanZip(ByteArrayInputStream(zipBytes(listOf("media/a.png" to png))))
        assertNotNull(noCsv.error)
        assertTrue(noCsv.error!!.contains("cards.csv"))

        val noHeader = CardPackage.analyze("onlyonecolumn\nQ\n", emptySet())
        assertNotNull(noHeader.error)
        assertTrue(noHeader.error!!.contains("header"))

        val losslessMissing = CardPackage.analyze("card,face,type\n1,1,TEXT\n", emptySet())
        assertNotNull(losslessMissing.error)
        assertTrue(losslessMissing.error!!.contains("card, face, type and data"))

        val simpleOneFace = CardPackage.analyze("face1_text\nQ\n", emptySet())
        assertNotNull(simpleOneFace.error)
        assertTrue(simpleOneFace.error!!.contains("at least two face columns"))

        val notZip = CardPackage.scanZip(ByteArrayInputStream("hello".toByteArray()))
        assertNotNull(notZip.error)
    }

    @Test
    fun planExportCarriesEverythingAndCountsOnlyMissingOrUnknownItems() {
        val cards = listOf(
            CardPackage.SourceCard(
                1,
                listOf(
                    CardPackage.SourceItem(0, 0, "TEXT", "Q"),
                    CardPackage.SourceItem(0, 1, "IMAGE", "one.png"),
                    CardPackage.SourceItem(0, 2, "IMAGE", "two.png"),
                    CardPackage.SourceItem(0, 3, "INK", "i1,1000,750|0,42,1,2,3"),
                    CardPackage.SourceItem(1, 0, "LATEX", "x^2"),
                    CardPackage.SourceItem(1, 1, "AUDIO", "a.mp3"),
                    CardPackage.SourceItem(5, 0, "TEXT", "face out of range")
                )
            ),
            CardPackage.SourceCard(2, listOf(CardPackage.SourceItem(0, 0, "TEXT", "only one face"))),
            CardPackage.SourceCard(
                3,
                listOf(
                    CardPackage.SourceItem(0, 0, "TEXT", "Q3"),
                    CardPackage.SourceItem(1, 0, "IMAGE", "missing.png")
                )
            ),
            CardPackage.SourceCard(4, listOf(CardPackage.SourceItem(0, 0, "IMAGE", "missing.png")))
        )
        val plan = CardPackage.planExport(cards) { _, name -> name != "missing.png" }
        assertEquals(3, plan.cards.size)
        assertEquals(
            listOf(
                CardPackage.PackageFace(
                    1,
                    listOf(
                        CardPackage.PackageItem("TEXT", "Q"),
                        CardPackage.PackageItem("IMAGE", "one.png"),
                        CardPackage.PackageItem("IMAGE", "two.png"),
                        CardPackage.PackageItem("INK", "i1,1000,750|0,42,1,2,3")
                    )
                ),
                CardPackage.PackageFace(
                    2,
                    listOf(
                        CardPackage.PackageItem("LATEX", "x^2"),
                        CardPackage.PackageItem("AUDIO", "a.mp3")
                    )
                )
            ),
            plan.cards[0].faces
        )
        assertEquals(
            listOf(CardPackage.PackageFace(1, listOf(CardPackage.PackageItem("TEXT", "only one face")))),
            plan.cards[1].faces
        )
        assertEquals(
            listOf(CardPackage.PackageFace(1, listOf(CardPackage.PackageItem("TEXT", "Q3")))),
            plan.cards[2].faces
        )
        assertEquals(
            listOf(
                CardPackage.ExportMedia("IMAGE", "one.png"),
                CardPackage.ExportMedia("IMAGE", "two.png"),
                CardPackage.ExportMedia("AUDIO", "a.mp3")
            ),
            plan.media
        )
        assertEquals(1, plan.skippedCards)
        assertEquals(3, plan.skippedItems)
    }
}
