package com.flashcards.app.study

import com.flashcards.app.study.fake.FakeCardDao
import com.flashcards.app.study.fake.FakeClock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertContains
import kotlin.test.assertNotContains

/**
 * Unit tests for [StudySetBuilderImpl] using fake DAOs and a controllable clock.
 *
 * No Room, no Android — everything runs on the JVM. Verifies the set-driven
 * study model: Set 1 is the first unintroduced cards; later sets mix the
 * eligible wrong-card share (rounded to nearest) with the next new cards;
 * after all cards are introduced sets contain only wrong cards.
 */
class StudySetBuilderTest {

    private val now = 1_700_000_000_000L // fixed "now"

    /** A new/unintroduced card (state=0). */
    private fun newCard(id: Long): Card = Card(
        id = id, deckId = 1, front = "New $id", back = "Back $id",
        state = 0, dueAt = 0, streak = 0, reps = 0, lastReview = 0
    )

    /** An introduced, non-wrong card (state=2). */
    private fun knownCard(id: Long): Card = Card(
        id = id, deckId = 1, front = "Known $id", back = "Back $id",
        state = 2, dueAt = 0, streak = 0, misses = 0, reps = 1
    )

    /** A wrong-pool card: state=2, misses>0. */
    private fun wrongCard(
        id: Long,
        eligibleSet: Int = 1,
        streak: Int = 0
    ): Card = Card(
        id = id, deckId = 1, front = "Wrong $id", back = "Back $id",
        state = 2, dueAt = 0, streak = streak, misses = 1, reps = 1,
        wrongEligibleSet = eligibleSet
    )

    private fun settings(
        sessionSize: Int = 10,
        carryOver: Boolean = true,
        carryPercent: Int = 25,
        newPerDay: Int = 20
    ) = StudySettings(
        sessionSize = sessionSize,
        newPerDay = newPerDay,
        carryOver = carryOver,
        carryPercent = carryPercent
    )

    private fun builderWith(
        cardDao: FakeCardDao,
        s: StudySettings = settings(),
        clock: FakeClock = FakeClock().apply { setTime(now) }
    ): StudySetBuilderImpl {
        return StudySetBuilderImpl(cardDao, clock, s)
    }

    // ── Set 1 ───────────────────────────────────────────────────────

    @Test
    fun set1TakesFirstUnintroducedCardsInDeckOrder() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..38L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10))

        val result = b.buildSet(1, 1)

        assertEquals((1L..10L).toList(), result.cardIds)
        assertFalse(result.allIntroduced)
        assertEquals(28, result.remainingNewAfterSet)
        assertEquals(38, result.totalCards)
        assertEquals(0, result.wrongPoolCount)
    }

    @Test
    fun buildDueAndNewUsesSetDrivenSelection() = runTest {
        val dao = FakeCardDao().apply {
            saveCard(knownCard(1)) // introduced, not wrong -> not picked
            saveCard(newCard(2))
            saveCard(newCard(3))
        }
        val b = builderWith(dao, settings(sessionSize = 10))

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        assertEquals(listOf(2L, 3L), ids)
    }

    // ── Later set composition ───────────────────────────────────────

    @Test
    fun set2UsesNearestRoundedWrongShareAndNextNewCards() = runTest {
        val dao = FakeCardDao()
        // First 10 cards already introduced; 3 of them are wrong and eligible.
        dao.saveCard(wrongCard(1, eligibleSet = 1))
        dao.saveCard(wrongCard(2, eligibleSet = 1))
        dao.saveCard(wrongCard(3, eligibleSet = 1))
        for (i in 4L..10L) dao.saveCard(knownCard(i))
        for (i in 11L..40L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, carryPercent = 25))

        val result = b.buildSet(1, 2)

        // 25% of 10 = 2.5 -> rounds to 3 wrong slots; 7 new cards follow.
        assertEquals(10, result.cardIds.size)
        assertEquals(listOf(1L, 2L, 3L), result.cardIds.take(3))
        assertEquals((11L..17L).toList(), result.cardIds.drop(3))
        assertEquals(23, result.remainingNewAfterSet)
    }

    @Test
    fun fortyPercentRoundsToFourWrongSlots() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..6L) dao.saveCard(wrongCard(i, eligibleSet = 1))
        for (i in 11L..30L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, carryPercent = 40))

        val result = b.buildSet(1, 2)

        assertEquals(4, result.cardIds.count { it in 1L..6L })
        assertEquals(10, result.cardIds.size)
    }

    @Test
    fun wrongPoolSmallerThanSlotsFillsRemainingSlotsWithNewCards() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(wrongCard(1, eligibleSet = 1))
        for (i in 11L..40L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, carryPercent = 25))

        val result = b.buildSet(1, 2)

        assertEquals(10, result.cardIds.size)
        assertEquals(1L, result.cardIds.first())
        assertEquals((11L..19L).toList(), result.cardIds.drop(1))
    }

    @Test
    fun wrongPoolBiggerThanSlotsPicksLongestWaitingFirst() = runTest {
        val dao = FakeCardDao()
        // ids 1..12 all eligible; lower eligibleSet = waited longer.
        for (i in 1L..12L) dao.saveCard(wrongCard(i, eligibleSet = i.toInt()))
        for (i in 101L..140L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, carryPercent = 25))

        val result = b.buildSet(1, 20)

        assertEquals(listOf(1L, 2L, 3L), result.cardIds.take(3))
        assertEquals(10, result.cardIds.size)
    }

    @Test
    fun wrongCardWaitingForLaterSetIsExcluded() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(wrongCard(1, eligibleSet = 5))
        for (i in 11L..30L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, carryPercent = 25))

        val result = b.buildSet(1, 2)

        assertNotContains(result.cardIds, 1L)
        assertEquals(10, result.cardIds.size)
    }

    @Test
    fun whenNoNewCardsRemainSetContainsOnlyWrongCards() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..12L) dao.saveCard(wrongCard(i, eligibleSet = 1))
        val b = builderWith(dao, settings(sessionSize = 10, carryPercent = 25))

        val result = b.buildSet(1, 3)

        assertTrue(result.allIntroduced)
        assertEquals(10, result.cardIds.size)
        assertEquals(12, result.wrongPoolCount)
        assertTrue(result.cardIds.all { it in 1L..12L })
    }

    @Test
    fun carryOverOffExcludesWrongCardsWhileNewCardsRemain() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(wrongCard(1, eligibleSet = 1))
        for (i in 11L..40L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, carryOver = false, carryPercent = 25))

        val result = b.buildSet(1, 2)

        assertNotContains(result.cardIds, 1L)
        assertEquals((11L..20L).toList(), result.cardIds)
    }

    @Test
    fun thereIsNoDailyNewCardCap() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..10L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, newPerDay = 2))

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        assertEquals((1L..10L).toList(), ids)
    }

    @Test
    fun emptyDeckReturnsEmpty() = runTest {
        val b = builderWith(FakeCardDao(), settings())

        val result = b.buildSet(1, 1)

        assertEquals(0, result.cardIds.size)
        assertEquals(0, result.totalCards)
    }

    // ── Special modes keep their purpose ────────────────────────────

    @Test
    fun bookmarkedModeReturnsOnlyBookmarked() = runTest {
        val dao = FakeCardDao().apply {
            saveCard(newCard(1).copy(bookmarked = true))
            saveCard(newCard(2).copy(bookmarked = false))
            saveCard(newCard(3).copy(bookmarked = true))
        }
        val b = builderWith(dao)

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.Bookmarked))

        assertEquals(2, ids.size)
        assertContains(ids, 1L)
        assertContains(ids, 3L)
        assertNotContains(ids, 2L)
    }

    @Test
    fun quickReadReturnsAllCardsInOrder() = runTest {
        val dao = FakeCardDao().apply {
            saveCard(newCard(3))
            saveCard(newCard(1))
            saveCard(newCard(2))
        }
        val b = builderWith(dao)

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.QuickRead))

        assertEquals(listOf(1L, 2L, 3L), ids)
    }
}
