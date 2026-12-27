package com.flashcards.app.study

import com.flashcards.app.study.fake.FakeCardDao
import com.flashcards.app.study.fake.FakeClock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertContains

/**
 * Unit tests for [StudySetBuilderImpl] using fake DAOs and a controllable clock.
 *
 * Verifies the set-driven study model: Set 1 is the first unintroduced cards;
 * later sets put new cards first and eligible wrong cards at the back, up to
 * the configured cap and the set size. Overflow wrong cards wait for the next
 * set (longest-waiting first). After all cards are introduced sets contain
 * only wrong cards.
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
        wrongCardCap: Int = 0,
        newPerDay: Int = 20
    ) = StudySettings(
        sessionSize = sessionSize,
        newPerDay = newPerDay,
        carryOver = carryOver,
        wrongCardCap = wrongCardCap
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
    fun set2PutsNextNewCardsFirstThenWrongCardsAtBack() = runTest {
        val dao = FakeCardDao()
        // First 10 cards already introduced; 3 of them are wrong and eligible.
        dao.saveCard(wrongCard(1, eligibleSet = 1))
        dao.saveCard(wrongCard(2, eligibleSet = 1))
        dao.saveCard(wrongCard(3, eligibleSet = 1))
        for (i in 4L..10L) dao.saveCard(knownCard(i))
        for (i in 11L..40L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10))

        val result = b.buildSet(1, 2)

        // Default cap is All: 3 wrong cards take the back slots, 7 new fill the front.
        assertEquals(10, result.cardIds.size)
        assertEquals((11L..17L).toList(), result.cardIds.take(7))
        assertEquals(listOf(1L, 2L, 3L), result.cardIds.drop(7))
        assertEquals(23, result.remainingNewAfterSet)
    }

    @Test
    fun wrongCardCapLimitsWrongCardsAtBack() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..3L) dao.saveCard(wrongCard(i, eligibleSet = 1))
        for (i in 11L..40L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, wrongCardCap = 2))

        val result = b.buildSet(1, 2)

        // At most 2 wrong cards at the back; 8 new cards fill the front.
        assertEquals(10, result.cardIds.size)
        assertEquals((11L..18L).toList(), result.cardIds.take(8))
        assertEquals(listOf(1L, 2L), result.cardIds.drop(8))
        assertEquals(22, result.remainingNewAfterSet)
    }

    @Test
    fun wrongPoolSmallerThanSlotsFillsRemainingSlotsWithNewCards() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(wrongCard(1, eligibleSet = 1))
        for (i in 11L..40L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10))

        val result = b.buildSet(1, 2)

        assertEquals(10, result.cardIds.size)
        assertEquals((11L..19L).toList(), result.cardIds.take(9))
        assertEquals(1L, result.cardIds.last())
    }

    @Test
    fun wrongCardsOverflowSetSizeWaitsForNextSet() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..12L) dao.saveCard(wrongCard(i, eligibleSet = 1))
        val b = builderWith(dao, settings(sessionSize = 10))

        val result = b.buildSet(1, 2)

        assertContains(result.cardIds, 1L)
        assertContains(result.cardIds, 10L)
        assertFalse(result.cardIds.contains(11L))
        assertFalse(result.cardIds.contains(12L))
        assertEquals(10, result.cardIds.size)
        assertEquals(12, result.wrongPoolCount)
    }

    @Test
    fun longestWaitingWrongCardsArePickedFirst() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(wrongCard(1, eligibleSet = 3))
        dao.saveCard(wrongCard(2, eligibleSet = 1))
        dao.saveCard(wrongCard(3, eligibleSet = 2))
        val b = builderWith(dao, settings(sessionSize = 2))

        val result = b.buildSet(1, 3)

        // Lower wrongEligibleSet = waited longer (2 since set 1, 3 since set 2).
        assertEquals(listOf(2L, 3L), result.cardIds)
    }

    @Test
    fun wrongCardWaitingForLaterSetIsExcluded() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(wrongCard(1, eligibleSet = 5))
        for (i in 11L..30L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10))

        val result = b.buildSet(1, 2)

        assertFalse(result.cardIds.contains(1L))
        assertEquals((11L..20L).toList(), result.cardIds)
    }

    @Test
    fun whenNoNewCardsRemainSetContainsOnlyWrongCards() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..12L) dao.saveCard(wrongCard(i, eligibleSet = 1))
        val b = builderWith(dao, settings(sessionSize = 10))

        val result = b.buildSet(1, 3)

        assertEquals(true, result.allIntroduced)
        assertEquals(10, result.cardIds.size)
        assertEquals(12, result.wrongPoolCount)
        assertEquals((1L..10L).toList(), result.cardIds)
    }

    @Test
    fun carryOverOffExcludesWrongCardsWhileNewCardsRemain() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(wrongCard(1, eligibleSet = 1))
        for (i in 11L..40L) dao.saveCard(newCard(i))
        val b = builderWith(dao, settings(sessionSize = 10, carryOver = false))

        val result = b.buildSet(1, 2)

        assertFalse(result.cardIds.contains(1L))
        assertEquals((11L..20L).toList(), result.cardIds)
    }

    @Test
    fun carryOverOffShowsOnlyWrongCardsOnceNoNewCardsRemain() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(wrongCard(1, eligibleSet = 1))
        val b = builderWith(dao, settings(sessionSize = 10, carryOver = false))

        val result = b.buildSet(1, 2)

        assertEquals(true, result.allIntroduced)
        assertEquals(listOf(1L), result.cardIds)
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
        assertFalse(ids.contains(2L))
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
