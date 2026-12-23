package com.flashcards.app.study

/**
 * Per-deck progress for set-driven study.
 *
 * The active set plus its session position are persisted so closing and
 * reopening the app continues the same set. After a set completes, the
 * next start builds the following set from the deck's cards and wrong pool.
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
    val wrongPoolRemaining: Int = 0
)

/** Persistent store for per-deck set progress. */
interface StudyProgressDao {
    suspend fun load(deckId: Long): DeckProgress
    suspend fun save(progress: DeckProgress)
    suspend fun clear(deckId: Long)
}
