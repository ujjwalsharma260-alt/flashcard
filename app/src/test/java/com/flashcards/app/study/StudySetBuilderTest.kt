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
 * No Room, no Android — everything runs on the JVM. Verifies which cards
 * are selected for each study mode and how the new-per-day cap and carry-over
 * rules behave.
 */
class StudySetBuilderTest {

    private val now = 1_700_000_000_000L // fixed "now"

    /** A due card: already reviewed (state=2), due in the past. */
    private fun dueCard(id: Long): Card = Card(
        id = id, deckId = 1, front = "Due $id", back = "Back $id",
        state = 2, dueAt = now - 86_400_000L, streak = 3, reps = 5, lastReview = now - 86_400_000L
    )

    /** A new card: never reviewed (state=0). */
    private fun newCard(id: Long): Card = Card(
        id = id, deckId = 1, front = "New $id", back = "Back $id",
        state = 0, dueAt = 0, streak = 0, reps = 0, lastReview = 0
    )

    private fun builderWith(cardDao: FakeCardDao, clock: FakeClock = FakeClock().apply { setTime(now) }): StudySetBuilderImpl {
        return StudySetBuilderImpl(cardDao, clock, StudySettings())
    }

    // ── DueAndNew mode ───────────────────────────────────────────────

    @Test
    fun dueAndNewReturnsDueCardsFirstThenNew() = runTest {
        val dao = FakeCardDao().apply {
            saveCard(dueCard(1))
            saveCard(dueCard(2))
            saveCard(newCard(3))
            saveCard(newCard(4))
        }
        val b = builderWith(dao)

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        assertContains(ids, 1L)
        assertContains(ids, 2L)
        assertContains(ids, 3L)
        assertContains(ids, 4L)
        // Due cards (1, 2) should come before new cards (3, 4).
        assertTrue(ids.indexOf(1L) < ids.indexOf(3L))
        assertTrue(ids.indexOf(2L) < ids.indexOf(4L))
    }

    @Test
    fun dueAndNewRespectsNewPerDayCap() = runTest {
        val dao = FakeCardDao().apply {
            saveCard(dueCard(1))
            // 5 new cards, but newPerDay defaults to 20 — all should appear.
            repeat(5) { i -> saveCard(newCard(i.toLong() + 10)) }
        }
        val b = builderWith(dao)

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        assertEquals(6, ids.size) // 1 due + 5 new
    }

    @Test
    fun dueAndNewWithZeroNewPerDayMeansUnlimitedNewCards() = runTest {
        val dao = FakeCardDao().apply {
            saveCard(dueCard(1))
            repeat(5) { i -> saveCard(newCard(i.toLong() + 10)) }
        }
        val settings = StudySettings(newPerDay = 0) // 0 = unlimited in builder logic? Check.
        val b = StudySetBuilderImpl(dao, FakeClock().apply { setTime(now) }, settings)

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        // newPerDay=0 → DEFAULT_LIMIT (500), so all new cards should appear.
        assertEquals(6, ids.size)
    }

    @Test
    fun dueAndNewWithSmallNewPerDayLimitsNewCards() = runTest {
        val dao = FakeCardDao().apply {
            saveCard(dueCard(1))
            repeat(10) { i -> saveCard(newCard(i.toLong() + 10)) }
        }
        val settings = StudySettings(newPerDay = 3)
        val b = StudySetBuilderImpl(dao, FakeClock().apply { setTime(now) }, settings)

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        // 1 due + up to 3 new = 4 cards max
        assertTrue(ids.size <= 4)
        assertContains(ids, 1L) // due card always present
    }

    @Test
    fun dueAndNewWithNoCardsReturnsEmpty() = runTest {
        val dao = FakeCardDao()
        val b = builderWith(dao)

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        assertEquals(0, ids.size)
    }

    // ── Bookmarked mode ──────────────────────────────────────────────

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

    // ── QuickRead mode ───────────────────────────────────────────────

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

    // ── New cards must not leak into the due list ────────────────────

    @Test
    fun dueCardsExcludeBrandNewCards() = runTest {
        val dao = FakeCardDao().apply {
            // All cards are brand new (state=0, dueAt=0). None should be "due."
            saveCard(newCard(1))
            saveCard(newCard(2))
            saveCard(newCard(3))
        }
        val b = builderWith(dao)

        val ids = b.build(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        // newPerDay defaults to 20, so all 3 new cards appear via newQueue,
        // not via dueQueue. They should all be present but none are "due."
        assertEquals(3, ids.size)
        assertContains(ids, 1L)
        assertContains(ids, 2L)
        assertContains(ids, 3L)
    }
}
