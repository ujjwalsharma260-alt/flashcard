package com.flashcards.app.study

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pure-Kotlin tests for the face model and face navigation rules:
 * - items are grouped into ordered faces (all content kinds kept)
 * - every face is shown in order; the last face is the answer/rating face
 * - Browse mode walks every face before advancing to the next card
 */
class FacesTest {

    @Test
    fun facesFromRowsGroupsByFaceAndOrdersByPosKeepingAllContentKinds() {
        val rows = listOf(
            CardItemRow(face = 1, pos = 2, type = "AUDIO", data = "a.m4a"),
            CardItemRow(face = 0, pos = 1, type = "IMAGE", data = "pic.jpg"),
            CardItemRow(face = 0, pos = 0, type = "TEXT", data = "Q"),
            CardItemRow(face = 1, pos = 0, type = "INK", data = "i1,1000,750"),
            CardItemRow(face = 0, pos = 2, type = "LATEX", data = "x^2"),
            CardItemRow(face = 2, pos = 0, type = "TEXT", data = "   ")
        )

        val faces = facesFromRows(rows)

        assertEquals(2, faces.size)
        assertEquals(
            listOf(CardItem("TEXT", "Q"), CardItem("IMAGE", "pic.jpg"), CardItem("LATEX", "x^2")),
            faces[0].items
        )
        assertEquals(
            listOf(CardItem("INK", "i1,1000,750"), CardItem("AUDIO", "a.m4a")),
            faces[1].items
        )
    }

    @Test
    fun facesFromRowsDropsBlankFacesAndKeepsSavedOrder() {
        val faces = facesFromRows(
            listOf(
                CardItemRow(face = 0, pos = 0, type = "IMAGE", data = "one.jpg"),
                CardItemRow(face = 0, pos = 1, type = "AUDIO", data = "two.m4a"),
                CardItemRow(face = 0, pos = 2, type = "INK", data = "ink"),
                CardItemRow(face = 1, pos = 0, type = "TEXT", data = "")
            )
        )

        assertEquals(1, faces.size)
        assertEquals(listOf("IMAGE", "AUDIO", "INK"), faces[0].items.map { it.type })
    }

    @Test
    fun cardStudyFacesUsesLoadedFacesWhenPresent() {
        val loaded = listOf(
            CardFace(listOf(CardItem("TEXT", "Question"))),
            CardFace(listOf(CardItem("INK", "inkdata"))),
            CardFace(listOf(CardItem("AUDIO", "answer.m4a")))
        )
        val card = Card(id = 1, deckId = 1, front = "old front", back = "old back", faces = loaded)

        assertEquals(loaded, card.studyFaces())
    }

    @Test
    fun cardStudyFacesFallsBackToFrontAndBackText() {
        val card = Card(id = 1, deckId = 1, front = "Line 1\nLine 2", back = "Answer")

        val faces = card.studyFaces()

        assertEquals(2, faces.size)
        assertEquals(listOf(CardItem("TEXT", "Line 1"), CardItem("TEXT", "Line 2")), faces[0].items)
        assertEquals(listOf(CardItem("TEXT", "Answer")), faces[1].items)
        assertEquals(0, Card(id = 1, deckId = 1, front = "", back = "").studyFaces().size)
    }

    @Test
    fun faceBlocksPreserveSavedOrderAndGroupNeighbouringText() {
        val face = CardFace(
            listOf(
                CardItem("TEXT", "words"),
                CardItem("LATEX", "x^2"),
                CardItem("IMAGE", "pic.jpg"),
                CardItem("INK", "inkdata"),
                CardItem("AUDIO", "one.m4a"),
                CardItem("AUDIO", "two.m4a")
            )
        )

        val blocks = face.blocks()

        assertEquals(listOf("TEXT", "IMAGE", "INK", "AUDIO", "AUDIO"), blocks.map { it.kind })
        assertEquals(listOf(CardItem("TEXT", "words"), CardItem("LATEX", "x^2")), blocks[0].items)
    }

    @Test
    fun audioItemsOnAFaceKeepSavedOrder() {
        val face = CardFace(
            listOf(
                CardItem("AUDIO", "first.m4a"),
                CardItem("TEXT", "between"),
                CardItem("AUDIO", "second.m4a"),
                CardItem("IMAGE", "pic.jpg")
            )
        )

        assertEquals(listOf("first.m4a", "second.m4a"), face.audioItems().map { it.data })
    }

    @Test
    fun nextFaceIndexStopsOnLastFace() {
        assertEquals(1, nextFaceIndex(0, 3))
        assertEquals(2, nextFaceIndex(1, 3))
        assertEquals(2, nextFaceIndex(2, 3))
        assertEquals(0, nextFaceIndex(0, 1))
        assertEquals(0, nextFaceIndex(0, 0))
    }

    @Test
    fun isLastFaceTrueOnlyOnFinalFace() {
        assertFalse(isLastFace(0, 3))
        assertFalse(isLastFace(1, 3))
        assertTrue(isLastFace(2, 3))
        assertTrue(isLastFace(0, 1))
        assertTrue(isLastFace(0, 0))
    }

    @Test
    fun browseStepWalksEveryFaceThenAdvancesCard() {
        assertEquals(BrowseStep(nextFaceIndex = 1, nextCard = false), browseStep(0, 3))
        assertEquals(BrowseStep(nextFaceIndex = 2, nextCard = false), browseStep(1, 3))
        assertEquals(BrowseStep(nextFaceIndex = 0, nextCard = true), browseStep(2, 3))
        assertEquals(BrowseStep(nextFaceIndex = 0, nextCard = true), browseStep(0, 1))
        assertEquals(BrowseStep(nextFaceIndex = 0, nextCard = true), browseStep(0, 0))
    }

    @Test
    fun missingMediaLabelsExplainMissingFiles() {
        assertEquals("Image missing", missingMediaLabel("IMAGE"))
        assertEquals("Recording missing", missingMediaLabel("AUDIO"))
        assertNull(missingMediaLabel("TEXT"))
        assertNull(missingMediaLabel("INK"))
    }
}
