package com.flashcards.app.study.fake

import com.flashcards.app.study.Card
import com.flashcards.app.study.CardDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * In-memory fake [CardDao] for unit tests and quick dev iteration.
 *
 * Holds cards in a mutable map. All operations are synchronous
 * (no suspend needed) but kept as suspend for interface compliance.
 */
class FakeCardDao : CardDao {

    private val cards = mutableMapOf<Long, Card>()
    private var nextId = 1L

    private val _cardsFlow = MutableStateFlow(emptyList<Card>())
    override fun getCards(deckId: Long): Flow<List<Card>> =
        _cardsFlow.map { it.filter { it.deckId == deckId }.sortedBy { it.dueAt } }

    override suspend fun getCard(id: Long): Card? = cards[id]

    override suspend fun getDeckCards(deckId: Long): List<Card> =
        cards.values.filter { it.deckId == deckId }.sortedBy { it.id }

    override suspend fun saveCard(card: Card) {
        val withId = if (card.id == 0L) card.copy(id = nextId++) else card
        cards[withId.id] = withId
        _cardsFlow.value = cards.values.toList()
    }

    override suspend fun deleteCard(id: Long) {
        cards.remove(id)
        _cardsFlow.value = cards.values.toList()
    }

    override suspend fun getDueCardIds(deckId: Long, now: Long): List<Long> {
        return cards.values
            .filter { it.deckId == deckId && it.state != 0 && it.dueAt <= now }
            .sortedBy { it.dueAt }
            .map { it.id }
    }

    override suspend fun getNewCardIds(deckId: Long, limit: Int): List<Long> {
        return cards.values
            .filter { it.deckId == deckId && it.state == 0 }
            .sortedBy { it.id }
            .take(limit)
            .map { it.id }
    }

    override suspend fun getNewTodayCount(deckId: Long, since: Long): Int {
        return cards.values.count { it.deckId == deckId && it.lastReview >= since && it.reps > 0 }
    }

    override suspend fun getBookmarkedCardIds(deckId: Long, limit: Int): List<Long> {
        return cards.values
            .filter { it.deckId == deckId && it.bookmarked }
            .take(limit)
            .map { it.id }
    }

    override suspend fun getFavoriteCardIds(deckId: Long, limit: Int): List<Long> {
        return cards.values
            .filter { it.deckId == deckId && it.fav == 1 }
            .take(limit)
            .map { it.id }
    }

    override suspend fun getWeakCardIds(deckId: Long, streakN: Int, limit: Int): List<Long> {
        return cards.values
            .filter { it.deckId == deckId && it.misses > 0 && it.streak < streakN }
            .take(limit)
            .map { it.id }
    }

    override suspend fun getMissedCardIds(deckId: Long, since: Long, limit: Int): List<Long> {
        return cards.values
            .filter { it.deckId == deckId && it.lastReview >= since && it.misses > 0 }
            .take(limit)
            .map { it.id }
    }

    override suspend fun getAllCardIdsInOrder(deckId: Long): List<Long> {
        return cards.values
            .filter { it.deckId == deckId }
            .sortedBy { it.id }
            .map { it.id }
    }

    /** Test helper: add a card directly. */
    fun addCard(card: Card) {
        val withId = if (card.id == 0L) card.copy(id = nextId++) else card
        cards[withId.id] = withId
        _cardsFlow.value = cards.values.toList()
    }

    /** Test helper: clear all cards. */
    fun clear() {
        cards.clear()
        nextId = 1L
        _cardsFlow.value = emptyList()
    }
}
