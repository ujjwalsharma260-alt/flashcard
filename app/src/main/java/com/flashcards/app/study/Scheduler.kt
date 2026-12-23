package com.flashcards.app.study

/**
 * Spaced-repetition scheduler (SM-2).
 *
 * Given a card and the user's rating, returns when the card
 * should next be due and its new interval/ease.
 */
interface Scheduler {

    /** Compute the next schedule for a card after a rating. */
    fun nextDue(card: Card, rating: Rating): ScheduledCard
}

enum class Rating {
    Again,
    Hard,
    Good,
    Easy
}

data class ScheduledCard(
    val cardId: Long,
    val dueAt: Long,
    val interval: Int,
    val ease: Float
)
