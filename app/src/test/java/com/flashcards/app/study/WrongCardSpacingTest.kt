package com.flashcards.app.study

import kotlin.test.Test
import kotlin.test.assertEquals

/** Tests for the editable slash-separated wrong-card spacing field. */
class WrongCardSpacingTest {

    @Test
    fun defaultSpacingIsThreeZeroWaitsAndClearsOnFourthCheck() {
        assertEquals(listOf(0, 0, 0), parseWrongCardSpacing("0/0/0"))
        assertEquals(4, StudySettings().clearChecks)
        assertEquals(listOf(0, 0, 0), StudySettings().spacingWaits)
    }

    @Test
    fun validExamplesParse() {
        assertEquals(listOf(1, 2, 4), parseWrongCardSpacing("1/2/4"))
        assertEquals(listOf(1, 3, 9), parseWrongCardSpacing("1/3/9"))
        assertEquals(listOf(1, 2, 3, 5), parseWrongCardSpacing("1/2/3/5"))
        assertEquals(listOf(0, 99, 5, 0), parseWrongCardSpacing("0/99/5/0"))
        assertEquals(listOf(0), parseWrongCardSpacing("0"))
        assertEquals(listOf(1, 2), parseWrongCardSpacing(" 1 / 2 "))
    }

    @Test
    fun clearsAfterNumberOfWaitsPlusOne() {
        assertEquals(2, StudySettings(wrongCardSpacing = "0").clearChecks)
        assertEquals(4, StudySettings(wrongCardSpacing = "1/2/4").clearChecks)
        assertEquals(5, StudySettings(wrongCardSpacing = "1/2/3/5").clearChecks)
    }

    @Test
    fun emptyInvalidOrOutOfRangeFallsBackToDefault() {
        val bad = listOf(
            "", " ", "abc", "1/a", "1//2", "1/2/", "/1/2",
            "1/2/3/4/5", "-1/2", "100/0", "1/-2", "1/2/3/4/5/6"
        )
        for (raw in bad) {
            assertEquals(listOf(0, 0, 0), parseWrongCardSpacing(raw), "input: '$raw'")
        }
    }

    @Test
    fun descriptionNamesTheCheckCount() {
        assertEquals("clears after 4 correct checks in a row", describeWrongCardSpacing("0/0/0"))
        assertEquals("clears after 2 correct checks in a row", describeWrongCardSpacing("0"))
        assertEquals("clears after 4 correct checks in a row", describeWrongCardSpacing("nonsense"))
    }
}
