package com.flashcards.app.study

import com.flashcards.app.study.fake.FakeCardDao
import com.flashcards.app.study.fake.FakeClock
import com.flashcards.app.study.fake.FakeResumeDao
import com.flashcards.app.study.fake.FakeScheduler
import com.flashcards.app.study.fake.StubStudySetBuilder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit tests for [StudyControllerImpl] using fake adapters.
 *
 * No Room, no Android — everything runs on the JVM. The fakes stand in
 * for the real DAOs and scheduler so we can verify the controller's
 * logic (position tracking, resume save/load, scheduler calls) in
 * isolation.
 */
class StudyControllerTest {

    /** Build a card with sensible defaults; override any field you need. */
    private fun card(
        id: Long,
        deckId: Long = 1,
        state: Int = 0,
        dueAt: Long = 0,
        interval: Double = 0.0,
        ease: Double = 2.5,
        streak: Int = 0,
        misses: Int = 0,
        reps: Int = 0,
        lastReview: Long = 0,
        bookmarked: Boolean = false,
        fav: Int = 0
    ): Card = Card(
        id = id,
        deckId = deckId,
        front = "Front $id",
        back = "Back $id",
        bookmarked = bookmarked,
        dueAt = dueAt,
        interval = interval,
        ease = ease,
        state = state,
        streak = streak,
        misses = misses,
        reps = reps,
        lastReview = lastReview,
        fav = fav
    )

    /** Build a controller with 3 cards (ids 1, 2, 3) and default fakes. */
    private suspend fun controllerWith3Cards(
        cardDao: FakeCardDao? = null,
        scheduler: FakeScheduler = FakeScheduler(),
        clock: FakeClock = FakeClock(),
        resumeDao: FakeResumeDao? = null,
        fixedIds: List<Long> = listOf(1L, 2L, 3L)
    ): StudyControllerImpl {
        val dao = cardDao ?: FakeCardDao().apply {
            saveCard(card(1))
            saveCard(card(2))
            saveCard(card(3))
        }
        val builder = StubStudySetBuilder(fixedIds)
        return StudyControllerImpl(dao, resumeDao, builder, scheduler, clock, null, null)
    }

    // ── start() ──────────────────────────────────────────────────────

    @Test
    fun startLoadsCardsAndReturnsHandle() = runTest {
        val controller = controllerWith3Cards()
        val handle = controller.start(StudyConfig(deckId = 1))

        val state = handle.state.first()
        assertEquals(3, state.total)
        assertEquals(1L, state.card?.id)
        assertEquals(0, state.position)
        assertFalse(state.isComplete)
        assertFalse(state.canGoBack)
    }

    @Test
    fun startEmptySetMarksComplete() = runTest {
        val controller = controllerWith3Cards(fixedIds = emptyList())
        val handle = controller.start(StudyConfig(deckId = 1))

        val state = handle.state.first()
        assertEquals(0, state.total)
        assertNull(state.card)
        assertTrue(state.isComplete)
    }

    // ── rate() ───────────────────────────────────────────────────────

    @Test
    fun rateAdvancesToNextCardAndPersists() = runTest {
        val cardDao = FakeCardDao().apply {
            saveCard(card(1))
            saveCard(card(2))
        }
        val clock = FakeClock().apply { setTime(1_700_000_000_000L) }
        val scheduler = FakeScheduler().apply {
            setResponse(1, Rating.Good, ScheduledCard(cardId = 1, dueAt = 1000, interval = 3, ease = 2.5f))
        }
        val builder = StubStudySetBuilder(listOf(1L, 2L))
        val controller = StudyControllerImpl(cardDao, null, builder, scheduler, clock, null, null)

        val handle = controller.start(StudyConfig(deckId = 1))
        handle.rate(Rating.Good)

        val state = handle.state.first()
        assertEquals(1, state.position)
        assertEquals(2L, state.card?.id)
        assertFalse(state.isComplete)

        // Card 1 was saved with updated due/interval/ease/reps/lastReview.
        val saved = assertNotNull(cardDao.getCard(1))
        assertEquals(1000L, saved.dueAt)
        assertEquals(3.0, saved.interval)
        assertEquals(2.5, saved.ease)
        assertEquals(1, saved.reps)
        assertEquals(1_700_000_000_000L, saved.lastReview)
    }

    @Test
    fun rateLastCardMarksComplete() = runTest {
        val cardDao = FakeCardDao().apply {
            saveCard(card(1))
        }
        val scheduler = FakeScheduler()
        val controller = controllerWith3Cards(cardDao = cardDao, scheduler = scheduler, fixedIds = listOf(1L))

        val handle = controller.start(StudyConfig(deckId = 1))
        handle.rate(Rating.Good)

        val state = handle.state.first()
        assertEquals(1, state.total)
        assertTrue(state.isComplete)
        assertNull(state.card)
    }

    @Test
    fun rateCallsSchedulerWithCorrectCardAndRating() = runTest {
        val cardDao = FakeCardDao().apply {
            saveCard(card(1, state = 2, interval = 10.0, ease = 2.5))
            saveCard(card(2))
        }
        val scheduler = FakeScheduler().apply {
            setResponse(1, Rating.Again, ScheduledCard(cardId = 1, dueAt = 5000, interval = 1, ease = 1.25f))
        }
        val controller = controllerWith3Cards(cardDao = cardDao, scheduler = scheduler, fixedIds = listOf(1L, 2L))

        val handle = controller.start(StudyConfig(deckId = 1))
        handle.rate(Rating.Again)

        val saved = assertNotNull(cardDao.getCard(1))
        assertEquals(5000L, saved.dueAt)
        assertEquals(1.0, saved.interval)
        assertEquals(1.25, saved.ease)
    }

    @Test
    fun rateSkipsAlreadyAnsweredCards() = runTest {
        val cardDao = FakeCardDao().apply {
            saveCard(card(1))
            saveCard(card(2))
            saveCard(card(3))
        }
        // Card 2 was already answered in a previous session; card 1 is next.
        val resumeDao = FakeResumeDao().apply {
            save(
                ResumeState(
                    deckId = 1,
                    mode = StudyMode.DueAndNew,
                    cardIndex = 0,
                    seenCardIds = listOf(2L),
                    savedAt = 999
                )
            )
        }
        val scheduler = FakeScheduler()
        val controller = controllerWith3Cards(
            cardDao = cardDao, resumeDao = resumeDao, scheduler = scheduler,
            fixedIds = listOf(1L, 2L, 3L)
        )

        val handle = controller.start(StudyConfig(deckId = 1))

        // Rate card 1 → skip over already-answered card 2 → land on card 3.
        handle.rate(Rating.Good)
        val state = handle.state.first()
        assertEquals(2, state.position)
        assertEquals(3L, state.card?.id)
        assertFalse(state.isComplete)
    }

    // ── flip() / faces ──────────────────────────────────────────────

    @Test
    fun flipAdvancesFaceThroughAllFacesAndStaysOnLast() = runTest {
        val faceCard = card(1).copy(
            faces = listOf(
                CardFace(listOf(CardItem("TEXT", "Question"))),
                CardFace(listOf(CardItem("INK", "inkdata"))),
                CardFace(listOf(CardItem("IMAGE", "pic.jpg")))
            )
        )
        val cardDao = FakeCardDao().apply { saveCard(faceCard) }
        val controller = controllerWith3Cards(cardDao = cardDao, fixedIds = listOf(1L))
        val handle = controller.start(StudyConfig(deckId = 1))

        val first = handle.state.first()
        assertEquals(0, first.faceIndex)
        assertEquals(3, first.faceCount)
        assertFalse(first.isLastFace)
        assertFalse(first.isFlipped)

        handle.flip(1L)
        val second = handle.state.first()
        assertEquals(1, second.faceIndex)
        assertEquals(3, second.faceCount)
        assertFalse(second.isLastFace)
        assertTrue(second.isFlipped)

        handle.flip(1L)
        val last = handle.state.first()
        assertEquals(2, last.faceIndex)
        assertTrue(last.isLastFace)
        assertTrue(last.isFlipped)

        // Tapping on the last face stays there.
        handle.flip(1L)
        val stillLast = handle.state.first()
        assertEquals(2, stillLast.faceIndex)
        assertEquals(3, stillLast.faceCount)
        assertTrue(stillLast.isLastFace)
    }

    @Test
    fun singleFaceCardStaysOnItsOnlyFace() = runTest {
        val oneFace = card(1).copy(faces = listOf(CardFace(listOf(CardItem("INK", "inkdata")))))
        val cardDao = FakeCardDao().apply { saveCard(oneFace) }
        val controller = controllerWith3Cards(cardDao = cardDao, fixedIds = listOf(1L))
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.flip(1L)

        val state = handle.state.first()
        assertEquals(0, state.faceIndex)
        assertEquals(1, state.faceCount)
        assertTrue(state.isLastFace)
        assertFalse(state.isFlipped)
    }

    @Test
    fun changingCardResetsToFirstFace() = runTest {
        val card1 = card(1).copy(
            faces = listOf(
                CardFace(listOf(CardItem("TEXT", "1A"))),
                CardFace(listOf(CardItem("TEXT", "1B"))),
                CardFace(listOf(CardItem("TEXT", "1C")))
            )
        )
        val card2 = card(2).copy(
            faces = listOf(
                CardFace(listOf(CardItem("TEXT", "2A"))),
                CardFace(listOf(CardItem("TEXT", "2B")))
            )
        )
        val cardDao = FakeCardDao().apply {
            saveCard(card1)
            saveCard(card2)
        }
        val controller = controllerWith3Cards(cardDao = cardDao, fixedIds = listOf(1L, 2L))
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.flip(1L)
        handle.flip(1L)
        assertEquals(2, handle.state.first().faceIndex)

        handle.next()
        val nextState = handle.state.first()
        assertEquals(2L, nextState.card?.id)
        assertEquals(0, nextState.faceIndex)
        assertEquals(2, nextState.faceCount)
        assertFalse(nextState.isFlipped)

        handle.flip(2L)
        assertEquals(1, handle.state.first().faceIndex)
        handle.previous()
        assertEquals(0, handle.state.first().faceIndex)

        handle.flip(1L)
        handle.skipTo(1)
        assertEquals(0, handle.state.first().faceIndex)
    }

    @Test
    fun rateResetsNextCardToFirstFace() = runTest {
        val card1 = card(1).copy(
            faces = listOf(
                CardFace(listOf(CardItem("TEXT", "1A"))),
                CardFace(listOf(CardItem("TEXT", "1B")))
            )
        )
        val cardDao = FakeCardDao().apply {
            saveCard(card1)
            saveCard(card(2))
        }
        val controller = controllerWith3Cards(cardDao = cardDao, fixedIds = listOf(1L, 2L))
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.flip(1L)
        assertEquals(1, handle.state.first().faceIndex)
        handle.rate(Rating.Good)

        val state = handle.state.first()
        assertEquals(2L, state.card?.id)
        assertEquals(0, state.faceIndex)
        assertFalse(state.isFlipped)
    }

    // ── next() / previous() ──────────────────────────────────────────

    @Test
    fun nextAdvancesToNextCard() = runTest {
        val controller = controllerWith3Cards()
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.next()
        assertEquals(1, handle.state.first().position)
        assertEquals(2L, handle.state.first().card?.id)
        assertTrue(handle.state.first().canGoBack)
    }

    @Test
    fun previousGoesBackOnePosition() = runTest {
        val controller = controllerWith3Cards()
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.next() // position 1
        handle.next() // position 2
        handle.previous() // back to position 1
        assertEquals(1, handle.state.first().position)
        assertEquals(2L, handle.state.first().card?.id)
    }

    @Test
    fun previousAtStartStaysAtZero() = runTest {
        val controller = controllerWith3Cards()
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.previous()
        assertEquals(0, handle.state.first().position)
        assertFalse(handle.state.first().canGoBack)
    }

    // ── finish() / pause() → resume ──────────────────────────────────

    @Test
    fun finishSavesResumeState() = runTest {
        val resumeDao = FakeResumeDao()
        val controller = controllerWith3Cards(resumeDao = resumeDao)
        val handle = controller.start(StudyConfig(deckId = 1, mode = StudyMode.DueAndNew))

        handle.rate(Rating.Good) // card 1 answered, position 1
        handle.next() // position 2

        handle.finish()

        val saved = assertNotNull(resumeDao.load(1, StudyMode.DueAndNew))
        assertEquals(2, saved.cardIndex)
        assertTrue(saved.seenCardIds.contains(1L))
    }

    @Test
    fun pauseSavesResumeState() = runTest {
        val resumeDao = FakeResumeDao()
        val controller = controllerWith3Cards(resumeDao = resumeDao)
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.next()
        handle.pause()

        val saved = assertNotNull(resumeDao.load(1, StudyMode.DueAndNew))
        assertEquals(1, saved.cardIndex)
    }

    @Test
    fun defaultResumeBehaviorContinueLoadsSavedPosition() = runTest {
        val resumeDao = FakeResumeDao().apply {
            save(
                ResumeState(
                    deckId = 1,
                    mode = StudyMode.DueAndNew,
                    cardIndex = 2,
                    seenCardIds = listOf(1L, 2L),
                    savedAt = 999
                )
            )
        }
        val cardDao = FakeCardDao().apply {
            saveCard(card(1))
            saveCard(card(2))
            saveCard(card(3))
        }
        val controller = controllerWith3Cards(cardDao = cardDao, resumeDao = resumeDao)

        // No resumeBehavior passed → default must be Continue so saved position restores.
        val handle = controller.start(StudyConfig(deckId = 1))

        val state = handle.state.first()
        assertEquals(2, state.position)
        assertEquals(3L, state.card?.id)
    }

    // ── bookmark ─────────────────────────────────────────────────────

    @Test
    fun toggleBookmarkSavesBookmarkedState() = runTest {
        val cardDao = FakeCardDao().apply {
            saveCard(card(1, bookmarked = false))
            saveCard(card(2))
        }
        val controller = controllerWith3Cards(cardDao = cardDao, fixedIds = listOf(1L, 2L))
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.toggleBookmark(1L)

        val saved = assertNotNull(cardDao.getCard(1))
        assertTrue(saved.bookmarked)
    }

    @Test
    fun toggleBookmarkRemovesBookmarkedState() = runTest {
        val cardDao = FakeCardDao().apply {
            saveCard(card(1, bookmarked = true))
            saveCard(card(2))
        }
        val controller = controllerWith3Cards(cardDao = cardDao, fixedIds = listOf(1L, 2L))
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.toggleBookmark(1L)

        val saved = assertNotNull(cardDao.getCard(1))
        assertFalse(saved.bookmarked)
    }

    @Test
    fun toggleBookmarkTwiceUpdatesLiveStateAndRestoresState() = runTest {
        val cardDao = FakeCardDao().apply {
            saveCard(card(1, bookmarked = false))
            saveCard(card(2))
        }
        val controller = controllerWith3Cards(cardDao = cardDao, fixedIds = listOf(1L, 2L))
        val handle = controller.start(StudyConfig(deckId = 1))

        handle.toggleBookmark(1L)
        assertTrue(handle.state.first().card?.bookmarked == true)
        assertTrue(assertNotNull(cardDao.getCard(1)).bookmarked)

        handle.toggleBookmark(1L)
        assertFalse(handle.state.first().card?.bookmarked == true)
        assertFalse(assertNotNull(cardDao.getCard(1)).bookmarked)
    }

    @Test
    fun resumeBehaviorAskDoesNotRestorePosition() = runTest {
        val resumeDao = FakeResumeDao().apply {
            save(
                ResumeState(
                    deckId = 1,
                    mode = StudyMode.DueAndNew,
                    cardIndex = 2,
                    seenCardIds = listOf(1L, 2L),
                    savedAt = 999
                )
            )
        }
        val cardDao = FakeCardDao().apply {
            saveCard(card(1))
            saveCard(card(2))
            saveCard(card(3))
        }
        val controller = controllerWith3Cards(cardDao = cardDao, resumeDao = resumeDao)

        // Ask means the UI will prompt; the controller must not auto-restore.
        val handle = controller.start(
            StudyConfig(deckId = 1, resumeBehavior = ResumeBehavior.Ask)
        )

        val state = handle.state.first()
        assertEquals(0, state.position)
        assertEquals(1L, state.card?.id)
    }

    @Test
    fun resumeBehaviorFreshStartsAtZero() = runTest {
        val resumeDao = FakeResumeDao().apply {
            save(
                ResumeState(
                    deckId = 1,
                    mode = StudyMode.DueAndNew,
                    cardIndex = 2,
                    seenCardIds = listOf(1L, 2L),
                    savedAt = 999
                )
            )
        }
        val cardDao = FakeCardDao().apply {
            saveCard(card(1))
            saveCard(card(2))
            saveCard(card(3))
        }
        val controller = controllerWith3Cards(cardDao = cardDao, resumeDao = resumeDao)

        val handle = controller.start(
            StudyConfig(deckId = 1, resumeBehavior = ResumeBehavior.Fresh)
        )

        val state = handle.state.first()
        assertEquals(0, state.position)
        assertEquals(1L, state.card?.id)
    }

    // ── clearResume() ────────────────────────────────────────────────

    @Test
    fun clearResumeRemovesSavedState() = runTest {
        val resumeDao = FakeResumeDao().apply {
            save(
                ResumeState(
                    deckId = 1,
                    mode = StudyMode.DueAndNew,
                    cardIndex = 5,
                    seenCardIds = listOf(1L, 2L, 3L),
                    savedAt = 123
                )
            )
        }
        val controller = controllerWith3Cards(resumeDao = resumeDao)

        controller.clearResume(1, StudyMode.DueAndNew)
        assertNull(resumeDao.load(1, StudyMode.DueAndNew))
    }

    // ── preview() ────────────────────────────────────────────────────

    @Test
    fun previewReturnsSnapshotCounts() = runTest {
        val cardDao = FakeCardDao().apply {
            saveCard(card(1, state = 0, dueAt = 0, bookmarked = true))
            saveCard(card(2, state = 2, dueAt = 1, misses = 1))
            saveCard(card(3, state = 0, dueAt = 0, fav = 1))
        }
        val clock = FakeClock().apply { setTime(1_700_000_000_000L) }
        val controller = StudyControllerImpl(
            cardDao, null, StubStudySetBuilder(listOf(1L, 2L, 3L)),
            FakeScheduler(), clock, null, null
        )

        val snapshot = controller.preview(StudyConfig(deckId = 1))

        assertEquals(3, snapshot.cardCount)
        assertEquals(2, snapshot.newCount)        // cards 1 and 3 are state 0
        assertEquals(1, snapshot.bookmarkedCount) // card 1
        assertEquals(1, snapshot.favoritesCount)  // card 3
    }
}
