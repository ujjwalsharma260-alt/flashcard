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
 * Tests for the set-driven study engine: fixed-size sets, the separate
 * between-set review round, first-attempt-only wrong-card checks, editable
 * slash spacing, saved progress, and end-of-set notices.
 */
class SetDrivenStudyTest {

    private val now = 1_700_000_000_000L

    private fun card(
        id: Long,
        state: Int = 0,
        misses: Int = 0,
        streak: Int = 0,
        wrongEligibleSet: Int = 0,
        reps: Int = 0,
        reminderAt: Long = 0L
    ): Card = Card(
        id = id, deckId = 1, front = "Front $id", back = "Back $id",
        state = state, misses = misses, streak = streak,
        wrongEligibleSet = wrongEligibleSet, reps = reps,
        reminderAt = reminderAt
    )

    private fun controller(
        dao: FakeCardDao,
        progress: FakeProgressDao,
        settings: StudySettings = StudySettings(sessionSize = 10),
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

    // ── Set count and between-set review ────────────────────────────

    @Test
    fun setFinishesAtItsCardCountThenReviewsMissedCardsSeparately() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..4L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 4))

        val h = c.start(StudyConfig(deckId = 1))
        assertEquals(4, h.state.first().total)
        assertEquals(SessionPhase.Set, h.state.first().phase)

        h.rate(Rating.Again) // card 1 missed in the first pass
        val afterAgain = h.state.first()
        assertEquals(SessionPhase.Set, afterAgain.phase)
        assertEquals(1, afterAgain.position)
        assertEquals(2L, afterAgain.card?.id)
        assertEquals(4, afterAgain.total)

        val dbAfterAgain = dao.getCard(1)!!
        assertEquals(1, dbAfterAgain.misses)
        assertEquals(0, dbAfterAgain.streak)
        assertEquals(2, dbAfterAgain.wrongEligibleSet)

        h.rate(Rating.Good) // 2
        h.rate(Rating.Good) // 3
        h.rate(Rating.Good) // 4

        // The set stays at 4 cards; card 1 starts a separate review round.
        val review = h.state.first()
        assertEquals(SessionPhase.Review, review.phase)
        assertEquals(1L, review.card?.id)
        assertEquals(1, review.total)
        assertFalse(review.isComplete)

        // First-attempt Good in the review counts as check #1.
        h.rate(Rating.Good)
        val done = h.state.first()
        assertEquals(SessionPhase.Set, done.phase)
        assertTrue(done.isComplete)
        assertEquals(4, done.total)
        assertEquals(listOf(1L), done.wrongCardIds)
        assertNotNull(done.notice)
        assertTrue(done.notice!!.contains("All 4 cards have been introduced"))

        val reviewed = dao.getCard(1)!!
        assertEquals(1, reviewed.misses)
        assertEquals(1, reviewed.streak)
        assertEquals(2, reviewed.wrongEligibleSet)
    }

    @Test
    fun reviewAgainRepeatsCardAndRetryGoodAddsNoCheck() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..2L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 2))

        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Again) // card 1
        h.rate(Rating.Good) // card 2 -> enter review of card 1

        val review = h.state.first()
        assertEquals(SessionPhase.Review, review.phase)
        assertEquals(1L, review.card?.id)
        assertEquals(1, review.total)

        // Again in review re-queues the card and resets its check count.
        h.rate(Rating.Again)
        val repeated = h.state.first()
        assertEquals(SessionPhase.Review, repeated.phase)
        assertEquals(1L, repeated.card?.id)
        assertEquals(2, repeated.total)
        assertEquals(1, repeated.position)
        var db = dao.getCard(1)!!
        assertEquals(2, db.misses)
        assertEquals(0, db.streak)
        assertEquals(2, db.wrongEligibleSet)

        // Good on the retry finishes the review but adds no correct check.
        h.rate(Rating.Good)
        val done = h.state.first()
        assertTrue(done.isComplete)
        assertEquals(SessionPhase.Set, done.phase)
        db = dao.getCard(1)!!
        assertEquals(2, db.misses)
        assertEquals(0, db.streak)
        assertEquals(2, db.wrongEligibleSet)
    }

    @Test
    fun reviewGoodUsesSlashSpacingAndSetWaits() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1))
        val progress = FakeProgressDao()
        val settings = StudySettings(sessionSize = 1, wrongCardSpacing = "1/2/4")
        val c = controller(dao, progress, settings)

        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Again) // missed in set 1 -> review
        assertEquals(SessionPhase.Review, h.state.first().phase)

        // Check 1 in the review waits 1 set, so the card returns in set 3.
        h.rate(Rating.Good)
        assertTrue(h.state.first().isComplete)
        var db = dao.getCard(1)!!
        assertEquals(1, db.streak)
        assertEquals(3, db.wrongEligibleSet)

        // Set 2 skips it.
        val h2 = c.start(StudyConfig(deckId = 1))
        val s2 = h2.state.first()
        assertEquals(2, s2.setNumber)
        assertTrue(s2.isComplete)
        assertNull(s2.card)

        // Set 3 includes it; check 2 waits 2 sets -> eligible set 6.
        val h3 = c.start(StudyConfig(deckId = 1))
        val s3 = h3.state.first()
        assertEquals(3, s3.setNumber)
        assertEquals(1L, s3.card?.id)
        h3.rate(Rating.Good)
        db = dao.getCard(1)!!
        assertEquals(2, db.streak)
        assertEquals(6, db.wrongEligibleSet)
    }

    @Test
    fun reviewMissedOffSkipsTheReviewRound() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1))
        dao.saveCard(card(2))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 2, reviewMissed = false))

        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Again) // card 1
        val afterAgain = h.state.first()
        assertEquals(SessionPhase.Set, afterAgain.phase)
        assertEquals(2L, afterAgain.card?.id)

        h.rate(Rating.Good) // card 2 -> set done, no review
        val done = h.state.first()
        assertEquals(SessionPhase.Set, done.phase)
        assertTrue(done.isComplete)
        assertEquals(2, done.total)
        assertEquals(listOf(1L), done.wrongCardIds)

        val db = dao.getCard(1)!!
        assertEquals(1, db.misses)
        assertEquals(0, db.streak)
        assertEquals(2, db.wrongEligibleSet)
    }

    // ── Consecutive first-attempt checks and clearing ───────────────

    @Test
    fun defaultSpacingClearsWrongCardAfterFourFirstAttemptChecks() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 2, misses = 1, streak = 0, wrongEligibleSet = 1, reminderAt = 12345L))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 1))

        saveProgressAtSetStart(progress, 1)
        val h1 = c.start(StudyConfig(deckId = 1))
        assertEquals(1, h1.state.first().setNumber)
        assertEquals(1L, h1.state.first().card?.id)
        h1.rate(Rating.Good)
        var db = dao.getCard(1)!!
        assertEquals(1, db.streak)
        assertEquals(1, db.misses)
        assertEquals(2, db.wrongEligibleSet)

        val h2 = c.start(StudyConfig(deckId = 1))
        assertEquals(2, h2.state.first().setNumber)
        assertEquals(1L, h2.state.first().card?.id)
        h2.rate(Rating.Good)
        db = dao.getCard(1)!!
        assertEquals(2, db.streak)
        assertEquals(3, db.wrongEligibleSet)

        val h3 = c.start(StudyConfig(deckId = 1))
        assertEquals(3, h3.state.first().setNumber)
        h3.rate(Rating.Good)
        db = dao.getCard(1)!!
        assertEquals(3, db.streak)
        assertEquals(4, db.wrongEligibleSet)

        val h4 = c.start(StudyConfig(deckId = 1))
        assertEquals(4, h4.state.first().setNumber)
        h4.rate(Rating.Good)
        db = dao.getCard(1)!!
        assertEquals(0, db.misses)
        assertEquals(0, db.streak)
        assertEquals(0, db.wrongEligibleSet)
        assertEquals(0L, db.reminderAt)
        val done = h4.state.first()
        assertTrue(done.isComplete)
        assertTrue(done.deckComplete)
    }

    @Test
    fun clearingThresholdFollowsNumberOfSpacingWaitsPlusOne() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 2, misses = 1, streak = 1, wrongEligibleSet = 2))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 1, wrongCardSpacing = "0"))

        saveProgressAtSetStart(progress, 2)
        val h = c.start(StudyConfig(deckId = 1))
        assertEquals(1L, h.state.first().card?.id)
        h.rate(Rating.Good) // checks = 1 + 1 = 2 = clear threshold

        val db = dao.getCard(1)!!
        assertEquals(0, db.misses)
        assertEquals(0, db.streak)
        assertEquals(0, db.wrongEligibleSet)
    }

    @Test
    fun anyMissResetsStreakAndMakesCardEligibleNextSet() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 2, misses = 1, streak = 2, wrongEligibleSet = 2))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 1))

        saveProgressAtSetStart(progress, 2)
        val h = c.start(StudyConfig(deckId = 1))
        h.rate(Rating.Again)

        var db = dao.getCard(1)!!
        assertEquals(2, db.misses)
        assertEquals(0, db.streak)
        assertEquals(3, db.wrongEligibleSet)

        // The set miss also starts the review round; retry Good adds no check.
        val review = h.state.first()
        assertEquals(SessionPhase.Review, review.phase)
        h.rate(Rating.Again)
        h.rate(Rating.Good) // retry Good
        db = dao.getCard(1)!!
        assertEquals(3, db.misses)
        assertEquals(0, db.streak)
        assertEquals(3, db.wrongEligibleSet)
        assertTrue(h.state.first().isComplete)
    }

    // ── Set composition ─────────────────────────────────────────────

    @Test
    fun nextSetPutsNewCardsFirstAndWrongCardsAtTheBack() = runTest {
        val dao = FakeCardDao()
        for (i in 1L..8L) dao.saveCard(card(i))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 4))

        val h1 = c.start(StudyConfig(deckId = 1))
        h1.rate(Rating.Again) // card 1
        h1.rate(Rating.Good) // 2
        h1.rate(Rating.Good) // 3
        h1.rate(Rating.Good) // 4 -> review card 1
        h1.rate(Rating.Good) // review check 1 -> eligible set 2 and finish

        val h2 = c.start(StudyConfig(deckId = 1))
        val s2 = h2.state.first()
        assertEquals(2, s2.setNumber)
        assertEquals(4, s2.total)
        assertEquals(5L, s2.card?.id)
        h2.next(); assertEquals(6L, h2.state.first().card?.id)
        h2.next(); assertEquals(7L, h2.state.first().card?.id)
        h2.next(); assertEquals(1L, h2.state.first().card?.id)
    }

    @Test
    fun allIntroducedWithWrongRemainingNextSetHasOnlyWrongCards() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1, state = 0))
        dao.saveCard(card(2, state = 2, misses = 1, wrongEligibleSet = 2))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 1, reviewMissed = false))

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
    fun newCardAnsweredAgainJoinsWrongPoolAndReturnsInNextSet() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1))
        val progress = FakeProgressDao()
        val c = controller(dao, progress, StudySettings(sessionSize = 1, reviewMissed = false))

        val h1 = c.start(StudyConfig(deckId = 1))
        h1.rate(Rating.Again)
        val db = dao.getCard(1)!!
        assertEquals(2, db.state)
        assertEquals(1, db.misses)
        assertEquals(0, db.streak)
        assertEquals(2, db.wrongEligibleSet)
        assertTrue(h1.state.first().isComplete)

        val h2 = c.start(StudyConfig(deckId = 1))
        assertEquals(2, h2.state.first().setNumber)
        assertEquals(1L, h2.state.first().card?.id)
    }

    // ── Saved progress and review resume ────────────────────────────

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

        while (!h2.state.first().isComplete) h2.rate(Rating.Good)
        val h3 = c2.start(StudyConfig(deckId = 1))
        val s3 = h3.state.first()
        assertEquals(2, s3.setNumber)
        assertEquals(2, s3.total) // cards 11 and 12 remain new
        assertEquals(11L, s3.card?.id)
    }

    @Test
    fun progressResumesMidReviewQueueAndRetryState() = runTest {
        val dao = FakeCardDao()
        dao.saveCard(card(1))
        dao.saveCard(card(2))
        val progress = FakeProgressDao()
        val settings = StudySettings(sessionSize = 2)
        val c1 = controller(dao, progress, settings)

        val h1 = c1.start(StudyConfig(deckId = 1))
        h1.rate(Rating.Again) // card 1 missed
        h1.rate(Rating.Again) // card 2 missed -> review queue [1, 2]
        val review = h1.state.first()
        assertEquals(SessionPhase.Review, review.phase)
        assertEquals(1L, review.card?.id)
        assertEquals(2, review.total)

        h1.rate(Rating.Again) // card 1 missed in review -> queue [1, 2, 1]
        val paused = h1.state.first()
        assertEquals(2L, paused.card?.id)
        assertEquals(1, paused.position)
        assertEquals(3, paused.total)

        // Simulate closing and reopening the app during the review.
        val c2 = controller(dao, progress, settings)
        val h2 = c2.start(StudyConfig(deckId = 1))
        val resumed = h2.state.first()
        assertEquals(SessionPhase.Review, resumed.phase)
        assertEquals(2L, resumed.card?.id)
        assertEquals(1, resumed.position)
        assertEquals(3, resumed.total)
        assertEquals(1, resumed.setNumber)

        // Card 2 was not missed in review: first-attempt Good adds check #1.
        h2.rate(Rating.Good)
        val afterCard2 = h2.state.first()
        assertEquals(SessionPhase.Review, afterCard2.phase)
        assertEquals(1L, afterCard2.card?.id)
        val db2 = dao.getCard(2)!!
        assertEquals(1, db2.misses)
        assertEquals(1, db2.streak)
        assertEquals(2, db2.wrongEligibleSet)

        // Card 1 already got Again in review: retry Good adds no check.
        h2.rate(Rating.Good)
        val done = h2.state.first()
        assertTrue(done.isComplete)
        assertEquals(SessionPhase.Set, done.phase)
        val db1 = dao.getCard(1)!!
        assertEquals(2, db1.misses)
        assertEquals(0, db1.streak)
        assertEquals(2, db1.wrongEligibleSet)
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
}
