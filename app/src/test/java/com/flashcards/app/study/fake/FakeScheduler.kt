package com.flashcards.app.study.fake

import com.flashcards.app.study.Card
import com.flashcards.app.study.Rating
import com.flashcards.app.study.ScheduledCard
import com.flashcards.app.study.Scheduler

/**
 * Configurable fake [Scheduler] for unit tests.
 *
 * Lets tests define exactly what the scheduler returns for each rating,
 * so you can verify the controller calls it correctly without depending
 * on the SM-2 algorithm.
 */
class FakeScheduler : Scheduler {

    private val responses = mutableMapOf<Pair<Long, Rating>, ScheduledCard>()
    var defaultResponse: ScheduledCard? = null

    /** Set a canned response for a specific card+rating. */
    fun setResponse(cardId: Long, rating: Rating, response: ScheduledCard) {
        responses[cardId to rating] = response
    }

    override fun nextDue(card: Card, rating: Rating): ScheduledCard {
        return responses[card.id to rating] ?:
            defaultResponse ?:
            ScheduledCard(cardId = card.id, dueAt = card.dueAt + 86_400_000L, interval = 1, ease = 2.5f)
    }

    fun clear() {
        responses.clear()
        defaultResponse = null
    }
}
