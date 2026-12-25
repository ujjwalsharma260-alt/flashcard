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
 * records ratings, updates the deck's wrong pool, and persists progress.
 *
 * Normal Study is set-driven when a [StudyProgressDao] and [StudySettings]
 * are supplied. Legacy/special modes keep their focused behavior.
 */
class StudyControllerImpl(
    private val cardDao: CardDao,
    private val resumeDao: ResumeDao?,
    private val studySetBuilder: StudySetBuilder,
    private val scheduler: Scheduler,
    private val clock: Clock,
    private val mediaDao: MediaDao?,
    private val kolbDao: KolbDao?,
    private val progressDao: StudyProgressDao? = null,
    private val settings: StudySettings = StudySettings()
) : StudyController {

    override suspend fun start(config: StudyConfig): SessionHandle {
        if (config.mode == StudyMode.DueAndNew && progressDao != null) {
            return startSetDriven(config)
        }
        if (config.mode == StudyMode.Reminder && progressDao != null) {
            return startReminder(config)
        }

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

    private suspend fun startSetDriven(config: StudyConfig): SessionHandle {
        if (config.resumeBehavior == ResumeBehavior.Fresh) {
            val existing = cardDao.getDeckCards(config.deckId)
            for (c in existing) {
                cardDao.saveCard(
                    c.copy(
                        state = 0, step = 0, dueAt = 0, interval = 0.0, ease = 2.5,
                        streak = 0, misses = 0, reps = 0, lastReview = 0, lapses = 0,
                        wrongEligibleSet = 0
                    )
                )
            }
            progressDao?.clear(config.deckId)
            resumeDao?.clear(config.deckId, config.mode)
        }

        val saved = progressDao?.load(config.deckId) ?: DeckProgress(config.deckId)
        if (saved.activeSet.isNotEmpty() && !saved.setComplete) {
            val cards = saved.activeSet.mapNotNull { cardDao.getCard(it) }.toMutableList()
            if (cards.isNotEmpty()) {
                val setNo = max(1, saved.currentSet)
                val pos = saved.position.coerceIn(0, cards.size)
                return SessionHandleImpl(
                    config = config,
                    cards = cards,
                    position = pos,
                    answered = saved.answeredIds.toMutableSet(),
                    cardDao = cardDao,
                    resumeDao = resumeDao,
                    scheduler = scheduler,
                    clock = clock,
                    setDriven = true,
                    persistProgress = true,
                    setNo = setNo,
                    allIntroducedAfterSet = saved.allIntroducedAfterSet,
                    totalDeckCards = saved.totalDeckCards,
                    wrongPoolRemaining = saved.wrongPoolRemaining,
                    initialFirstAttempted = saved.firstAttemptedIds.toSet(),
                    initialWrongInSet = saved.wrongInSetIds.toSet()
                )
            }
        }

        val nextSet = max(1, saved.currentSet + 1)
        val result = studySetBuilder.buildSet(config.deckId, nextSet)
        var ids = result.cardIds
        if (config.shuffle) ids = ids.shuffled()
        val cards = ids.mapNotNull { cardDao.getCard(it) }.toMutableList()
        val allIntroducedAfter = result.allIntroduced || result.remainingNewAfterSet <= 0
        val progress = DeckProgress(
            deckId = config.deckId,
            currentSet = nextSet,
            activeSet = ids,
            position = 0,
            setComplete = cards.isEmpty(),
            allIntroducedAfterSet = allIntroducedAfter,
            totalDeckCards = result.totalCards,
            wrongPoolRemaining = result.wrongPoolCount
        )
        progressDao?.save(progress)
        return SessionHandleImpl(
            config = config,
            cards = cards,
            position = 0,
            answered = mutableSetOf(),
            cardDao = cardDao,
            resumeDao = resumeDao,
            scheduler = scheduler,
            clock = clock,
            setDriven = true,
            persistProgress = true,
            setNo = nextSet,
            allIntroducedAfterSet = allIntroducedAfter,
            totalDeckCards = result.totalCards,
            wrongPoolRemaining = result.wrongPoolCount
        )
    }

    private suspend fun startReminder(config: StudyConfig): SessionHandle {
        val progress = progressDao?.load(config.deckId) ?: DeckProgress(config.deckId)
        val allCards = cardDao.getDeckCards(config.deckId)
        val cards = config.reminderCardIds.mapNotNull { cardDao.getCard(it) }.toMutableList()
        val setNo = max(1, progress.currentSet + 1)
        return SessionHandleImpl(
            config = config,
            cards = cards,
            position = 0,
            answered = mutableSetOf(),
            cardDao = cardDao,
            resumeDao = resumeDao,
            scheduler = scheduler,
            clock = clock,
            setDriven = true,
            persistProgress = false,
            setNo = setNo,
            allIntroducedAfterSet = false,
            totalDeckCards = allCards.size,
            wrongPoolRemaining = allCards.count { it.misses > 0 }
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
        private val clock: Clock,
        private val setDriven: Boolean = false,
        private val persistProgress: Boolean = true,
        private val setNo: Int = 1,
        private val allIntroducedAfterSet: Boolean = false,
        private val totalDeckCards: Int = 0,
        private var wrongPoolRemaining: Int = 0,
        initialFirstAttempted: Set<Long> = emptySet(),
        initialWrongInSet: Set<Long> = emptySet()
    ) : SessionHandle {

        private val ratings = mutableMapOf<Long, Rating>()
        private var faceIndex = 0
        private val firstAttempted = initialFirstAttempted.toMutableSet()
        private val wrongInSet = initialWrongInSet.toMutableSet()

        private val _state = MutableStateFlow(
            buildState(cards.getOrNull(position))
        )

        override val state: Flow<SessionState> = _state.asStateFlow()

        override suspend fun rate(rating: Rating) {
            if (setDriven) {
                rateSetDriven(rating)
                return
            }
            val current = cards.getOrNull(position) ?: return
            ratings[current.id] = rating
            answered.add(current.id)

            // Advance the legacy scheduler and persist the updated card.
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
            faceIndex = 0
            refreshState()
        }

        private suspend fun rateSetDriven(rating: Rating) {
            val current = cards.getOrNull(position) ?: return
            val firstAttempt = current.id !in firstAttempted
            ratings[current.id] = rating
            val now = clock.now()
            val isAgain = rating == Rating.Again
            val updated: Card

            if (isAgain) {
                val wasWrong = current.misses > 0
                updated = current.copy(
                    state = 2,
                    misses = current.misses + 1,
                    streak = 0,
                    wrongEligibleSet = setNo + 1,
                    reps = current.reps + 1,
                    lastReview = now,
                    dueAt = 0
                )
                if (!wasWrong) wrongPoolRemaining++
            } else {
                if (current.misses > 0) {
                    if (firstAttempt) {
                        val checks = current.streak + 1
                        if (checks >= settings.clearChecks) {
                            updated = current.copy(
                                state = 2,
                                misses = 0,
                                streak = 0,
                                wrongEligibleSet = 0,
                                reminderAt = 0,
                                reps = current.reps + 1,
                                lastReview = now,
                                dueAt = 0
                            )
                            wrongPoolRemaining = max(0, wrongPoolRemaining - 1)
                        } else {
                            // Wait 1 set after check 1, 2 sets after check 2, 4 after check 3...
                            val gap = 1 shl (checks - 1)
                            updated = current.copy(
                                state = 2,
                                streak = checks,
                                wrongEligibleSet = setNo + gap + 1,
                                reps = current.reps + 1,
                                lastReview = now,
                                dueAt = 0
                            )
                        }
                    } else {
                        // Same-set retry success: does not count toward clearing.
                        updated = current.copy(
                            state = 2,
                            reps = current.reps + 1,
                            lastReview = now
                        )
                    }
                } else {
                    updated = current.copy(
                        state = 2,
                        misses = 0,
                        streak = 0,
                        wrongEligibleSet = 0,
                        reps = current.reps + 1,
                        lastReview = now,
                        dueAt = 0
                    )
                }
            }

            cardDao.saveCard(updated)
            for (i in cards.indices) {
                if (cards[i].id == current.id) cards[i] = updated
            }
            firstAttempted.add(current.id)

            if (isAgain) {
                wrongInSet.add(current.id)
                if (settings.retryMissed) cards.add(updated)
            } else {
                answered.add(current.id)
            }

            position = nextUnanswered(position + 1)
            faceIndex = 0
            persistProgressState()
            refreshState()
        }

        override suspend fun toggleBookmark(cardId: Long) {
            val index = cards.indexOfFirst { it.id == cardId }
            if (index < 0) return
            val updated = cards[index].copy(bookmarked = !cards[index].bookmarked)
            for (i in cards.indices) {
                if (cards[i].id == cardId) cards[i] = updated
            }
            cardDao.saveCard(updated)
            refreshState()
        }

        override suspend fun flip(cardId: Long) {
            val current = cards.getOrNull(position) ?: return
            faceIndex = nextFaceIndex(faceIndex, current.studyFaces().size)
            refreshState()
        }

        override suspend fun next() {
            position = nextUnanswered(position + 1)
            faceIndex = 0
            if (setDriven) persistProgressState()
            refreshState()
        }

        override suspend fun previous() {
            position = max(0, position - 1)
            faceIndex = 0
            if (setDriven) persistProgressState()
            refreshState()
        }

        override suspend fun skipTo(position: Int) {
            this.position = position.coerceIn(0, cards.size - 1)
            faceIndex = 0
            if (setDriven) persistProgressState()
            refreshState()
        }

        override suspend fun finish() {
            if (setDriven) {
                persistProgressState()
                return
            }
            saveResume()
        }

        override suspend fun pause() {
            if (setDriven) {
                persistProgressState()
                return
            }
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

        private suspend fun persistProgressState() {
            if (!persistProgress) return
            progressDao?.save(
                DeckProgress(
                    deckId = config.deckId,
                    currentSet = setNo,
                    activeSet = cards.map { it.id },
                    position = position,
                    answeredIds = answered.toList(),
                    firstAttemptedIds = firstAttempted.toList(),
                    wrongInSetIds = wrongInSet.toList(),
                    setComplete = position >= cards.size,
                    allIntroducedAfterSet = allIntroducedAfterSet,
                    totalDeckCards = totalDeckCards,
                    wrongPoolRemaining = wrongPoolRemaining
                )
            )
        }

        private fun buildState(current: Card?): SessionState {
            val complete = position >= cards.size
            val faces = current?.studyFaces() ?: emptyList()
            val faceCount = faces.size
            val fi = if (faceCount <= 1) 0 else faceIndex.coerceIn(0, faceCount - 1)
            val setNotice: String? = if (setDriven && complete) {
                when {
                    totalDeckCards <= 0 -> null
                    allIntroducedAfterSet && wrongPoolRemaining <= 0 ->
                        "Deck complete 🎉 All $totalDeckCards cards have been introduced and mastered."
                    allIntroducedAfterSet && cards.isEmpty() ->
                        "All $totalDeckCards cards have been introduced. No wrong cards are due in this set — tap Next set to check them again."
                    allIntroducedAfterSet ->
                        "All $totalDeckCards cards have been introduced. Remaining sets contain only your wrong cards — no new cards."
                    else -> null
                }
            } else null
            return SessionState(
                card = current,
                rating = current?.id?.let { ratings[it] },
                isFlipped = fi > 0,
                progress = "$position of ${cards.size}",
                isComplete = complete,
                position = position,
                total = cards.size,
                canGoBack = position > 0,
                setNumber = if (setDriven) setNo else 1,
                wrongCardIds = if (setDriven) wrongInSet.toList() else emptyList(),
                notice = setNotice,
                deckComplete = setDriven && complete && allIntroducedAfterSet &&
                    wrongPoolRemaining <= 0 && totalDeckCards > 0,
                allIntroduced = setDriven && allIntroducedAfterSet,
                faceIndex = fi,
                faceCount = faceCount,
                isLastFace = isLastFace(fi, faceCount)
            )
        }

        private fun refreshState() {
            _state.value = buildState(cards.getOrNull(position))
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
