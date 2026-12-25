package com.flashcards.app.study.adapter

import com.flashcards.app.AppDao
import com.flashcards.app.study.Card
import com.flashcards.app.study.CardDao
import com.flashcards.app.study.CardItemRow
import com.flashcards.app.study.facesFromRows
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Production [CardDao] backed by Room's [AppDao].
 *
 * Translates between Room entities (Flashcard, Item) and the
 * domain [Card] model used by the study controller.
 */
class CardDaoImpl(private val dao: AppDao) : CardDao {

    override fun getCards(deckId: Long): Flow<List<Card>> = flow {
        // Room doesn't have a direct query for all cards with full scheduling fields,
        // so we observe the deck's Flashcards and map them.
        val flashcards = dao.cardsOfDeck(deckId)
        val cards = mutableListOf<Card>()
        for (fc in flashcards) {
            cards.add(toCard(fc))
        }
        emit(cards)
    }

    override suspend fun getCard(id: Long): Card? {
        val fc = dao.card(id)
        return fc?.let { toCard(it) }
    }

    override suspend fun getDeckCards(deckId: Long): List<Card> {
        val result = mutableListOf<Card>()
        for (fc in dao.cardsOfDeck(deckId)) result.add(toCard(fc))
        return result
    }

    override suspend fun saveCard(card: Card) {
        // Convert domain Card back to Flashcard for Room
        val fc = toFlashcard(card)
        dao.updateCard(fc)
    }

    override suspend fun deleteCard(id: Long) {
        dao.deleteCard(id)
    }

    override suspend fun getDueCardIds(deckId: Long, now: Long): List<Long> {
        return dao.dueQueue(deckId, now)
    }

    override suspend fun getNewCardIds(deckId: Long, limit: Int): List<Long> {
        return dao.newQueue(deckId, limit)
    }

    override suspend fun getNewTodayCount(deckId: Long, since: Long): Int {
        return dao.newToday(deckId, since)
    }

    override suspend fun getBookmarkedCardIds(deckId: Long, limit: Int): List<Long> {
        return dao.bookmarkedIds(deckId, limit)
    }

    override suspend fun getFavoriteCardIds(deckId: Long, limit: Int): List<Long> {
        return dao.favoriteIds(deckId, limit)
    }

    override suspend fun getWeakCardIds(deckId: Long, streakN: Int, limit: Int): List<Long> {
        return dao.weakIds(deckId, streakN, limit)
    }

    override suspend fun getMissedCardIds(deckId: Long, since: Long, limit: Int): List<Long> {
        return dao.missedIds(deckId, since, limit)
    }

    override suspend fun getAllCardIdsInOrder(deckId: Long): List<Long> {
        return dao.allIdsInOrder(deckId)
    }

    /** Convert Room Flashcard → domain Card. */
    private suspend fun toCard(fc: com.flashcards.app.Flashcard): Card {
        val rows = dao.items(fc.id).map {
            CardItemRow(face = it.face, pos = it.pos, type = it.type, data = it.data)
        }
        val faces = facesFromRows(rows)
        val frontText = rows.filter { it.face == 0 && it.type in listOf("TEXT", "LATEX") }
        val backText = rows.filter { it.face == 1 && it.type in listOf("TEXT", "LATEX") }
        return Card(
            id = fc.id,
            deckId = fc.deckId,
            front = frontText.map { it.data }.joinToString("\n"),
            back = backText.map { it.data }.joinToString("\n"),
            bookmarked = fc.bookmark == 1,
            dueAt = fc.due,
            interval = fc.interval,
            ease = fc.ease,
            state = fc.state,
            step = fc.step,
            streak = fc.streak,
            misses = fc.misses,
            reps = fc.reps,
            lastReview = fc.lastReview,
            lapses = fc.lapses,
            tags = fc.tags,
            suspended = fc.suspended,
            fav = fc.fav,
            wrongEligibleSet = fc.wrongEligibleSet,
            reminderAt = fc.reminderAt,
            faces = faces
        )
    }

    /** Convert domain Card → Room Flashcard. */
    private fun toFlashcard(c: Card): com.flashcards.app.Flashcard {
        return com.flashcards.app.Flashcard(
            id = c.id,
            deckId = c.deckId,
            tags = c.tags,
            due = c.dueAt.toLong(),
            interval = c.interval,
            ease = c.ease,
            reps = c.reps,
            lapses = c.lapses,
            lastReview = c.lastReview,
            state = c.state,
            step = c.step,
            fav = c.fav,
            suspended = c.suspended,
            created = System.currentTimeMillis(),
            bookmark = if (c.bookmarked) 1 else 0,
            streak = c.streak,
            misses = c.misses,
            wrongEligibleSet = c.wrongEligibleSet,
            reminderAt = c.reminderAt
        )
    }
}
