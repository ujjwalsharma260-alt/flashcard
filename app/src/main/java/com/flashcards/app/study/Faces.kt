package com.flashcards.app.study

/**
 * One piece of content on a face.
 * type: TEXT, LATEX, IMAGE, AUDIO or INK.
 * data: words/formula, or the saved file name / ink data.
 */
data class CardItem(val type: String, val data: String)

/** One face of a card: items in the order the user saved them. */
data class CardFace(val items: List<CardItem>) {

    /** Recordings on this face, in saved order. */
    fun audioItems(): List<CardItem> =
        items.filter { it.type == "AUDIO" && it.data.isNotBlank() }

    /**
     * Content blocks in saved order. Neighbouring text/formula items are
     * grouped into one TEXT block so the math renderer can lay them out
     * together; every other item gets its own block.
     */
    fun blocks(): List<FaceBlock> {
        val out = mutableListOf<FaceBlock>()
        val text = mutableListOf<CardItem>()
        fun flushText() {
            if (text.isNotEmpty()) {
                out.add(FaceBlock("TEXT", text.toList()))
                text.clear()
            }
        }
        for (item in items) {
            if (item.data.isBlank()) continue
            if (item.type == "TEXT" || item.type == "LATEX") {
                text.add(item)
            } else {
                flushText()
                out.add(FaceBlock(item.type, listOf(item)))
            }
        }
        flushText()
        return out
    }
}

/** A rendered chunk of a face: either a group of text/formula items or one media item. */
data class FaceBlock(val kind: String, val items: List<CardItem>)

/** Raw item row before grouping into faces (mirrors stored Item fields). */
data class CardItemRow(val face: Int, val pos: Int, val type: String, val data: String)

/** Group stored item rows into faces, keeping face order, item order and every content kind. */
fun facesFromRows(rows: List<CardItemRow>): List<CardFace> {
    return rows.asSequence()
        .filter { it.data.isNotBlank() }
        .sortedWith(compareBy<CardItemRow> { it.face }.thenBy { it.pos })
        .groupBy { it.face }
        .toSortedMap()
        .values
        .map { list -> CardFace(list.map { CardItem(it.type, it.data) }) }
}

/**
 * Faces to show during Study.
 * Cards loaded through the Room adapter carry their real faces; older/fake
 * cards fall back to their front and back text.
 */
fun Card.studyFaces(): List<CardFace> {
    if (faces.isNotEmpty()) return faces
    return listOf(front, back)
        .filter { it.isNotEmpty() }
        .map { text ->
            CardFace(text.split("\n").filter { it.isNotEmpty() }.map { CardItem("TEXT", it) })
        }
}

/** Next face when turning a card; stays on the last face. */
fun nextFaceIndex(index: Int, faceCount: Int): Int {
    if (faceCount <= 1) return 0
    val current = index.coerceAtLeast(0)
    return (current + 1).coerceAtMost(faceCount - 1)
}

/** True when [index] is the last face (the answer side where the card is rated). */
fun isLastFace(index: Int, faceCount: Int): Boolean =
    faceCount <= 1 || index >= faceCount - 1

/** Where Browse mode goes after the current face's time is up. */
data class BrowseStep(val nextFaceIndex: Int, val nextCard: Boolean)

/** Browse mode walks every face in order and moves to the next card after the last face. */
fun browseStep(faceIndex: Int, faceCount: Int): BrowseStep =
    if (faceIndex < faceCount - 1) BrowseStep(faceIndex + 1, nextCard = false)
    else BrowseStep(nextFaceIndex = 0, nextCard = true)

/** Short visible note shown when a face points at a picture/recording that is missing. */
fun missingMediaLabel(type: String): String? = when (type) {
    "IMAGE" -> "Image missing"
    "AUDIO" -> "Recording missing"
    else -> null
}
