package com.flashcards.app.study

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.min

/**
 * Production implementation of [StudyController].
 *
 * Owns one active study session: builds the card list, tracks position,
 * records ratings, advances the scheduler, and persists resume state.
 *
 * All cards are loaded into memory when the session starts, so the
 * UI gets instant state updates without hitting the database on every
 * card change. Only writes (ratings, resume state) go to the DAOs.
 */
class StudyControllerImpl(
    private val cardDao: CardDao,
    private val resumeDao: ResumeDao?,
    private val studySetBuilder: StudySetBuilder,
    private val scheduler: Scheduler,
    private val clock: Clock,
    private val mediaDao: MediaDao?,
    private val kolbDao: KolbDao?
) : StudyController {

    override suspend fun start(config: StudyConfig): SessionHandle {
        var cardIds = studySetBuilder.build(config)

        // Shuffle if requested.
        if (config.shuffle) {
            cardIds = cardIds.shuffled()
        }

        // Load all cards upfront so the UI gets instant state updates.
        val cards = cardIds.mapNotNull { cardDao.getCard(it) }

        // Resume from saved state if requested.
        var startPosition = 0
        val answered = mutableSetOf<Long>()
        if (config.resumeBehavior == ResumeBehavior.Continue) {
            resumeDao?.load(config.deckId, config.mode)?.let { saved ->
                if (cards.isNotEmpty()) {
                    startPosition = min(saved.cardIndex.coerceIn(0, cards.size - 1), cards.size - 1)
                    answered.addAll(saved.seenCardIds)
                }
            }
        }

        return SessionHandleImpl(
            config = config,
            cards = cards.toMutableList(),
            position = startPosition,
            answered = answered,
            cardDao = cardDao,
            resumeDao = resumeDao,
            scheduler = scheduler,
            clock = clock
        )
    }

    override suspend fun preview(config: StudyConfig): StudySnapshot {
        val cardIds = studySetBuilder.build(config)
        val cards = cardIds.mapNotNull { cardDao.getCard(it) }
        val now = clock.now()
        val todayStart = now - (now % 86_400_000L)

        return StudySnapshot(
            cardCount = cards.size,
            dueCount = cards.count { c -> c.state == 0 || c.dueAt <= now },
            newCount = cards.count { c -> c.state == 0 },
            weakCount = cards.count { c -> c.misses > 0 && c.streak < 3 },
            missedTodayCount = cards.count { c -> c.lastReview >= todayStart },
            bookmarkedCount = cards.count { c -> c.bookmarked },
            favoritesCount = cards.count { c -> c.fav == 1 }
        )
    }

    override suspend fun clearResume(deckId: Long, mode: StudyMode) {
        resumeDao?.clear(deckId, mode)
    }

    /**
     * The live handle returned to the UI. Holds all session state in memory
     * and exposes it as a [Flow] for the Compose UI to collect.
     */
    private inner class SessionHandleImpl(
        private val config: StudyConfig,
        private val cards: MutableList<Card>,
        private var position: Int,
        private val answered: MutableSet<Long>,
        private val cardDao: CardDao,
        private val resumeDao: ResumeDao?,
        private val scheduler: Scheduler,
        private val clock: Clock
    ) : SessionHandle {

        private val ratings = mutableMapOf<Long, Rating>()
        private var isFlipped = false

        private val _state = MutableStateFlow(SessionState(
            card = cards.getOrNull(position),
            isFlipped = false,
            progress = "$position of ${cards.size}",
            isComplete = cards.isEmpty() || position >= cards.size,
            position = position,
            total = cards.size,
            canGoBack = position > 0
        ))

        override val state: Flow<SessionState> = _state.asStateFlow()

        override suspend fun rate(rating: Rating) {
            val current = cards.getOrNull(position) ?: return
            ratings[current.id] = rating
            answered.add(current.id)

            // Advance the scheduler and persist the updated card.
            val scheduled = scheduler.nextDue(current, rating)
            val updated = current.copy(
                dueAt = scheduled.dueAt,
                interval = scheduled.interval.toDouble(),
                ease = scheduled.ease.toDouble(),
                reps = current.reps + 1,
                lastReview = clock.now()
            )
            cardDao.saveCard(updated)
            val index = cards.indexOfFirst { it.id == current.id }
            if (index >= 0) cards[index] = updated

            // Advance to the next unanswered card.
            position = nextUnanswered(position + 1)
            isFlipped = false
            refreshState()
        }

        override suspend fun toggleBookmark(cardId: Long) {
            val index = cards.indexOfFirst { it.id == cardId }
            if (index < 0) return
            val updated = cards[index].copy(bookmarked = !cards[index].bookmarked)
            cards[index] = updated
            cardDao.saveCard(updated)
            refreshState()
        }

        override suspend fun flip(cardId: Long) {
            isFlipped = !isFlipped
            refreshState()
        }

        override suspend fun next() {
            position = nextUnanswered(position + 1)
            isFlipped = false
            refreshState()
        }

        override suspend fun previous() {
            position = max(0, position - 1)
            isFlipped = false
            refreshState()
        }

        override suspend fun skipTo(position: Int) {
            this.position = position.coerceIn(0, cards.size - 1)
            isFlipped = false
            refreshState()
        }

        override suspend fun finish() {
            saveResume()
        }

        override suspend fun pause() {
            saveResume()
        }

        /** Skip past any cards already answered. */
        private fun nextUnanswered(from: Int): Int {
            var p = from
            while (p < cards.size && answered.contains(cards[p].id)) {
                p++
            }
            return min(p, cards.size)
        }

        private fun refreshState() {
            val current = cards.getOrNull(position)
            _state.value = SessionState(
                card = current,
                rating = current?.id?.let { ratings[it] },
                isFlipped = isFlipped,
                progress = "$position of ${cards.size}",
                isComplete = position >= cards.size,
                position = position,
                total = cards.size,
                canGoBack = position > 0
            )
        }

        private suspend fun saveResume() {
            resumeDao?.save(
                ResumeState(
                    deckId = config.deckId,
                    mode = config.mode,
                    cardIndex = position,
                    seenCardIds = answered.toList(),
                    savedAt = clock.now()
                )
            )
        }
    }
}
