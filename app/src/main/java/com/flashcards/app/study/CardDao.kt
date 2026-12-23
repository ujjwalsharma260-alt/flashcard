package com.flashcards.app.study

import kotlinx.coroutines.flow.Flow

/**
 * Read/write access to flashcards.
 *
 * This is a pure-Kotlin interface; Room or any other
 * persistence technology implements it behind the adapter.
 */
interface CardDao {

    /** Observe all cards in a deck, ordered by due date. */
    fun getCards(deckId: Long): Flow<List<Card>>

    /** Get a single card by id. */
    suspend fun getCard(id: Long): Card?

    /** Insert or update a card. */
    suspend fun saveCard(card: Card)

    /** Delete a card by id. */
    suspend fun deleteCard(id: Long)

    /** Card IDs that are due now, ordered by due date. */
    suspend fun getDueCardIds(deckId: Long, now: Long): List<Long>

    /** Card IDs that are brand-new (never reviewed), ordered by creation. */
    suspend fun getNewCardIds(deckId: Long, limit: Int): List<Long>

    /** Count of cards first reviewed on or after [since] (new today). */
    suspend fun getNewTodayCount(deckId: Long, since: Long): Int

    /** Bookmarked card IDs, in random order. */
    suspend fun getBookmarkedCardIds(deckId: Long, limit: Int): List<Long>

    /** Favorite card IDs, in random order. */
    suspend fun getFavoriteCardIds(deckId: Long, limit: Int): List<Long>

    /** Weak card IDs (misses>0, streak below threshold), in random order. */
    suspend fun getWeakCardIds(deckId: Long, streakN: Int, limit: Int): List<Long>

    /** Card IDs first missed today, in random order. */
    suspend fun getMissedCardIds(deckId: Long, since: Long, limit: Int): List<Long>

    /** Every card ID in the deck, in creation order (used by quick read). */
    suspend fun getAllCardIdsInOrder(deckId: Long): List<Long>
}

/**
 * Domain model for a flashcard.
 *
 * Carries both the display fields (front/back) and the SM-2
 * scheduling fields (interval, ease, state, etc.) so the
 * scheduler can work on it without touching Room entities.
 */
data class Card(
    val id: Long = 0,
    val deckId: Long,
    val front: String,
    val back: String,
    val bookmarked: Boolean = false,
    val dueAt: Long = 0,
    /** Days until the card is due again (0 = new/learning). */
    val interval: Double = 0.0,
    /** Ease factor: higher = card appears less often. */
    val ease: Double = 2.5,
    /** 0 New, 1 Learning, 2 Review, 3 Relearning */
    val state: Int = 0,
    /** Which learning step the card is on. */
    val step: Int = 0,
    /** Current correct-answer streak. */
    val streak: Int = 0,
    /** Number of times rated "Again". */
    val misses: Int = 0,
    /** Number of times reviewed. */
    val reps: Int = 0,
    /** Timestamp of last review (ms since epoch). */
    val lastReview: Long = 0,
    /** Number of lapses (failed reviews). */
    val lapses: Int = 0,
    /** Comma-separated tags (e.g. "#leech"). */
    val tags: String = "",
    /** 1 if suspended/leech. */
    val suspended: Int = 0,
    /** 1 if marked as favorite. */
    val fav: Int = 0
)
