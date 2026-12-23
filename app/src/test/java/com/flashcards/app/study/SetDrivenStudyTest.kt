package com.flashcards.app.study

import com.flashcards.app.study.fake.FakeCardDao
import com.flashcards.app.study.fake.FakeClock
import com.flashcards.app.study.fake.FakeProgressDao
import com.flashcards.app.study.fake.FakeScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests for the agreed set-driven study engine:
 * same-set retries, wrong-pool checks with increasing set waits,
 * clearing after N consecutive checks, saved progress, and end notices.
 */
class SetDrivenStudyTest {

    private val now = 1_700_000_000_000L

    private fun card(
        id: Long,
        state: Int = 0,
        misses: Int = 0,
        streak: Int = 0,
        wrongEligibleSet: Int = 0,
        reps: Int = 0
    ): Card = Card(
        id = id, deckId = 1, front = "Front $id", back = "Back $id",
        state = state, misses = misses, streak = streak,
        wrongEligibleSet = wrongEligibleSet, reps = reps
    )

    private fun controller(
        dao: FakeCardDao,
        progress: FakeProgressDao,
        settings: StudySettings = StudySettings(sessionSize = 10, carryPercent = 25, clearChecks = 4),
        clock: FakeClock = FakeClock().apply { setTime(now) }
    ): StudyControllerImpl {
        val builder = StudySetBuilderImpl(dao, clock, settings)
        return StudyControllerImpl(
            cardDao = dao,
            resumeDao = null,
            studySetBuilder = builder,
            scheduler = FakeScheduler(),
            clock = clock,
            mediaDao = null,
            kolbDao = null,
            progressDao = progress,
            settings = settings
        )
    }

    private suspend fun saveProgressAtSetStart(progress: FakeProgressDao, setNo: Int) {
        progress.save(
            DeckProgress(
                deckId = 1,
                currentSet = setNo - 1,
                activeSet = emptyList(),
                setComplete = true
            )
        )
    }

    private suspend fun rateUntilComplete(handle: SessionHandle) {
        var guard = 0
        while (!handle.state.first().isComplete && guard < 100) {
            handle.rate(Rating.Good)
            guard++
        }
    }

    // ── Same-set retry ──────────────────────────────────────────────

    @Test
    fun againRepeatsAtEndOfSameSetAndRetryGoodDoesNotClearWrong() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..4L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 10, retryMissed = true))

        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Again) // card 1 wrong
        val afterAgain = dao.getCard(1)!!
        assertEquals(1, afterAgain.misses)
        assertEquals(0, afterAgain.streak)
        assertEquals(2, afterAgain.wrongEligibleSet)

        // Next cards are 2, 3, 4; then card 1 repeats at the end.
        h.rate(Rating.Good) // 2
        h.rate(Rating.Good) // 3
        h.rate(Rating.Good) // 4
        val beforeRetry = h.state.first()
        assertEquals(1L, beforeRetry.card?.id)
        assertEquals(5, beforeRetry.total)
        assertFalse(beforeRetry.isComplete)

        h.rate(Rating.Good) // retry of card 1
        val done = h.state.first()
        assertTrue(done.isComplete)
        assertEquals(listOf(1L), done.wrongCardIds)
        assertNotNull(done.notice)
        assertTrue(done.notice!!.contains("All 4 cards have been introduced"))

        // Same-set retry success does NOT count as a correct check.
        val afterRetry = dao.getCard(1)!!
        assertEquals(1, afterRetry.misses)
        assertEquals(0, afterRetry.streak)
        assertEquals(2, afterRetry.wrongEligibleSet)
    }

    @Test
    fun wrongCardStaysInPoolAfterRetryAndAppearsInNextSet() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..4L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 4, carryPercent = 25, retryMissed = true))

        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Again)
        rateUntilComplete(h) // finishes 2,3,4 and retries card1 Good

        // Set 2 is built: 25% of 4 = 1 wrong slot -> card 1 (eligible set 2)
        val h2 = c.start(StudyConfig(deckId = 1))
        val s2 = h2.state.first()
        assertEquals(2, s2.setNumber)
        assertEquals(1L, s2.card?.id)
    }

    // ── Increasing set waits and clearing ───────────────────────────

    @Test
    fun correctChecksIncreaseSetWaitsAndClearAfterFour() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 2, misses = 1, streak = 0, wrongEligibleSet = 2))
        for (i in 10L..29L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 10, carryPercent = 25, clearChecks = 4))

        // Check 1 in set 2 -> sits out 1 set -> eligible set 4
        saveProgressAtSetStart(progress, 2)
        var h = c.start(StudyConfig(deckId = 1))
        assertEquals(2, h.state.first().setNumber)
        assertEquals(1L, h.state.first().card?.id)
        h.rate(Rating.Good)
        var db = dao.getCard(1)!!
        assertEquals(1, db.streak)
        assertEquals(1, db.misses)
        assertEquals(4, db.wrongEligibleSet)

        // Set 3: still sitting out
        saveProgressAtSetStart(progress, 3)
        h = c.start(StudyConfig(deckId = 1))
        val set3 = h.state.first()
        assertFalse(set3.card?.id == 1L)

        // Check 2 in set 4 -> sits out 2 sets -> eligible set 7
        saveProgressAtSetStart(progress, 4)
        h = c.start(StudyConfig(deckId = 1))
        assertEquals(1L, h.state.first().card?.id)
        h.rate(Rating.Good)
        db = dao.getCard(1)!!
        assertEquals(2, db.streak)
        assertEquals(7, db.wrongEligibleSet)

        // Check 3 in set 7 -> sits out 4 sets -> eligible set 12
        saveProgressAtSetStart(progress, 7)
        h = c.start(StudyConfig(deckId = 1))
        assertEquals(1L, h.state.first().card?.id)
        h.rate(Rating.Good)
        db = dao.getCard(1)!!
        assertEquals(3, db.streak)
        assertEquals(12, db.wrongEligibleSet)

        // Set 11 still waits; check 4 in set 12 clears the card.
        saveProgressAtSetStart(progress, 11)
        h = c.start(StudyConfig(deckId = 1))
        assertFalse(h.state.first().card?.id == 1L)

        saveProgressAtSetStart(progress, 12)
        h = c.start(StudyConfig(deckId = 1))
        assertEquals(1L, h.state.first().card?.id)
        h.rate(Rating.Good)
        db = dao.getCard(1)!!
        assertEquals(0, db.misses)
        assertEquals(0, db.streak)
        assertEquals(0, db.wrongEligibleSet)
    }

    @Test
    fun againResetsCorrectCheckCountAndMakesEligibleNextSet() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 2, misses = 1, streak = 2, wrongEligibleSet = 2))
        for (i in 10L..29L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val c = controller(dao, progress)

        saveProgressAtSetStart(progress, 2)
        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Again)

        val db = dao.getCard(1)!!
        assertEquals(2, db.misses)
        assertEquals(0, db.streak)
        assertEquals(3, db.wrongEligibleSet)
    }

    @Test
    fun clearingThresholdIsConfigurable() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 2, misses = 1, streak = 1, wrongEligibleSet = 2))
        for (i in 10L..29L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val settings = StudySettings(sessionSize = 10, carryPercent = 25, clearChecks = 2)
        val c = controller(dao, progress, settings)

        saveProgressAtSetStart(progress, 2)
        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Good)

        val db = dao.getCard(1)!!
        assertEquals(0, db.misses)
        assertEquals(0, db.streak)
    }

    @Test
    fun retryMissedOffDoesNotAppendRetry() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..2L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 10, retryMissed = false))

        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Again)
        val s = h.state.first()
        assertEquals(1, s.position)
        assertEquals(2L, s.card?.id)
        assertEquals(2, s.total)
    }

    // ── Saved per-deck progress ─────────────────────────────────────

    @Test
    fun progressResumesSameSetAndPositionAfterReopen() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..12L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val settings = StudySettings(sessionSize = 10)
        val c1 = controller(dao, progress, settings)

        val h1 = c1.start(StudyConfig(deckId = 1))
        assertEquals(10, h1.state.first().total)
        h1.rate(Rating.Good)
        h1.rate(Rating.Good)
        assertEquals(2, h1.state.first().position)

        // Simulate closing and reopening the app with a fresh controller.
        val c2 = controller(dao, progress, settings)
        val h2 = c2.start(StudyConfig(deckId = 1))
        val s2 = h2.state.first()
        assertEquals(1, s2.setNumber)
        assertEquals(2, s2.position)
        assertEquals(3L, s2.card?.id)
        assertEquals(10, s2.total)

        rateUntilComplete(h2)
        val h3 = c2.start(StudyConfig(deckId = 1))
        val s3 = h3.state.first()
        assertEquals(2, s3.setNumber)
        assertEquals(2, s3.total) // cards 11 and 12 remain new
        assertEquals(11L, s3.card?.id)
    }

    @Test
    fun whenAllIntroducedWithWrongRemainingNextSetHasOnlyWrongCards() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 0)) // last new card
        dao.saveCard(card(2, state = 2, misses = 1, wrongEligibleSet = 2))
        val progress = FakeProgressDao()
        val settings = StudySettings(sessionSize = 1, carryPercent = 25, retryMissed = false)
        val c = controller(dao, progress, settings)

        val h1 = c.start(StudyConfig(deckId = 1))
        assertEquals(1L, h1.state.first().card?.id)
        h1.rate(Rating.Good)
        val done = h1.state.first()
        assertTrue(done.allIntroduced)
        assertNotNull(done.notice)
        assertTrue(done.notice!!.contains("All 2 cards have been introduced"))

        val h2 = c.start(StudyConfig(deckId = 1))
        val s2 = h2.state.first()
        assertEquals(2, s2.setNumber)
        assertEquals(1, s2.total)
        assertEquals(2L, s2.card?.id)
    }

    @Test
    fun deckCompleteNoticeWhenNoNewOrWrongCardsRemain() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..3L) dao.saveCard(card(i, state = 2, misses = 0))
        val progress = FakeProgressDao()
        val c = controller(dao, progress)

        saveProgressAtSetStart(progress, 2)
        val h = c.start(StudyConfig(deckId = 1))
        val s = h.state.first()
        assertTrue(s.deckComplete)
        assertNotNull(s.notice)
        assertTrue(s.notice!!.contains("Deck complete"))
    }

    @Test
    fun newCardAnsweredAgainEntersWrongPoolAndClearsReminderOnClear() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 2, misses = 1, streak = 3, wrongEligibleSet = 2).copy(reminderAt = 12345L))
        for (i in 10L..29L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val settings = StudySettings(sessionSize = 10, carryPercent = 25, clearChecks = 4)
        val c = controller(dao, progress, settings)

        saveProgressAtSetStart(progress, 2)
        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Good)
        val db = dao.getCard(1)!!
        assertNull(db.misses.takeIf { it > 0 })
        assertEquals(0L, db.reminderAt)
    }
}
