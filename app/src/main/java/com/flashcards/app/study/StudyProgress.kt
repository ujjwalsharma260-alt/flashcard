package com.flashcards.app.study

/**
 * Per-deck progress for set-driven study.
 *
 * The active set (including an in-progress between-set review) and its
 * position are persisted so closing and reopening the app continues the
 * same card. After a set and its review complete, the next start builds the
 * following set from the deck's cards and wrong pool.
 */
data class DeckProgress(
    val deckId: Long,
    val currentSet: Int = 0,
    val activeSet: List<Long> = emptyList(),
    val position: Int = 0,
    val answeredIds: List<Long> = emptyList(),
    val firstAttemptedIds: List<Long> = emptyList(),
    val wrongInSetIds: List<Long> = emptyList(),
    val setComplete: Boolean = false,
    val allIntroducedAfterSet: Boolean = false,
    val totalDeckCards: Int = 0,
    val wrongPoolRemaining: Int = 0,
    /** True while the between-set review round is active. */
    val inReview: Boolean = false,
    /** Review queue card IDs (may repeat the same card after an Again). */
    val reviewCards: List<Long> = emptyList(),
    /** Current position in [reviewCards]. */
    val reviewPosition: Int = 0,
    /** Cards already answered Good in the current review round. */
    val reviewAnsweredIds: List<Long> = emptyList(),
    /** Cards that got Again during the current review round (no check for them). */
    val reviewMissedIds: List<Long> = emptyList()
)

/** Persistent store for per-deck set progress. */
interface StudyProgressDao {
    suspend fun load(deckId: Long): DeckProgress
    suspend fun save(progress: DeckProgress)
    suspend fun clear(deckId: Long)
}
