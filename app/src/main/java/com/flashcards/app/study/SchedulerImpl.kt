package com.flashcards.app.study

import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Production SM-2 spaced-repetition scheduler.
 *
 * Extracted from [com.flashcards.app.Scheduler] in Data.kt.
 * Works purely on the domain [Card] — no Room or Android types —
 * so it can be unit-tested without a database or device.
 */
class SchedulerImpl(private val clock: Clock) : Scheduler {

    companion object {
        private const val DAY = 86_400_000L
        private const val MAX_INTERVAL_DAYS = 180.0
        private const val MAX_EASE = 3.0
        private const val MIN_EASE = 1.3
        private const val MIN = 60_000L
        private val steps = longArrayOf(1 * MIN, 10 * MIN)
    }

    override fun nextDue(card: Card, rating: Rating): ScheduledCard {
        val now = clock.now()
        val updated = next(card, ratingToInt(rating), now)
        return ScheduledCard(
            cardId = card.id,
            dueAt = updated.dueAt,
            interval = updated.interval.roundToInt(),
            ease = updated.ease.toFloat()
        )
    }

    private fun ratingToInt(r: Rating): Int = when (r) {
        Rating.Again -> 0
        Rating.Hard -> 1
        Rating.Good -> 2
        Rating.Easy -> 3
    }

    private fun newStreak(c: Card, rating: Int): Int = when (rating) {
        0 -> 0
        1 -> c.streak
        else -> c.streak + 1
    }

    /** Only updates the statistics (used when a card is studied outside its schedule). */
    private fun statsOnly(c: Card, rating: Int, now: Long): Card =
        c.copy(
            streak = newStreak(c, rating),
            misses = c.misses + (if (rating == 0) 1 else 0),
            reps = c.reps + 1,
            lastReview = now
        )

    /** Adds #leech tag once, keeping tags space separated. */
    private fun addLeechTag(tags: String): String =
        if (tags.trim().split(" ").contains("#leech")) tags else (tags.trim() + " #leech").trim()

    /**
     * Core SM-2 step: given a card and a rating, compute the next schedule.
     * Returns an updated [Card] with new due date, interval, ease, state, etc.
     */
    private fun next(
        c: Card,
        rating: Int,
        now: Long,
        streakN: Int = 0,
        bonus: Double = 1.0
    ): Card {
        val streak = newStreak(c, rating)
        val useBonus = streakN > 0 && streak == streakN
        var state = c.state
        var step = c.step
        var iv = c.interval
        var ease = c.ease.coerceIn(MIN_EASE, MAX_EASE)
        var lapses = c.lapses
        var suspended = c.suspended
        var tags = c.tags
        var due = now

        // Day-based (Review) due date: spread it a little, cap it, then land on the
        // start of the local day, so a card is due in the morning, not at 11pm.
        fun dayDue(): Long {
            if (iv > 2.0) iv *= Random.nextDouble(0.95, 1.05)
            iv = minOf(iv, MAX_INTERVAL_DAYS)
            return startOfDayMs(iv.roundToInt().coerceAtLeast(1))
        }

        when (state) {
            0, 1 -> when (rating) {
                0 -> { state = 1; step = 0; due = now + steps[0] }
                1 -> { state = 1; due = now + steps[minOf(step, steps.lastIndex)] }
                2 -> {
                    if (step + 1 < steps.size) {
                        state = 1
                        step += 1
                        due = now + steps[step]
                    } else {
                        state = 2
                        step = 0
                        iv = 1.0
                        due = dayDue()
                    }
                }
                else -> { state = 2; step = 0; iv = 4.0; due = dayDue() }
            }
            2 -> when (rating) {
                0 -> {
                    lapses++
                    ease = (ease - 0.2).coerceIn(MIN_EASE, MAX_EASE)
                    iv = minOf(maxOf(1.0, iv * 0.25), MAX_INTERVAL_DAYS)
                    state = 3
                    step = 0
                    due = now + 10 * MIN
                    if (lapses >= 8) {
                        suspended = 1
                        tags = addLeechTag(tags)
                    }
                }
                1 -> {
                    ease = (ease - 0.15).coerceIn(MIN_EASE, MAX_EASE)
                    iv = maxOf(1.0, iv * 1.2)
                    due = dayDue()
                }
                2 -> {
                    iv = maxOf(1.0, iv * ease)
                    if (useBonus) iv *= bonus
                    due = dayDue()
                }
                else -> {
                    ease = (ease + 0.15).coerceIn(MIN_EASE, MAX_EASE)
                    iv = maxOf(1.0, iv * ease * 1.3)
                    if (useBonus) iv *= bonus
                    due = dayDue()
                }
            }
            else -> when (rating) {
                0 -> { due = now + 10 * MIN }
                1, 2 -> { state = 2; iv = maxOf(1.0, iv); due = dayDue() }
                else -> {
                    state = 2
                    iv = maxOf(1.0, iv * 1.3)
                    due = dayDue()
                }
            }
        }

        return c.copy(
            dueAt = due,
            interval = iv,
            ease = ease,
            reps = c.reps + 1,
            lapses = lapses,
            lastReview = now,
            state = state,
            step = step,
            streak = streak,
            misses = c.misses + (if (rating == 0) 1 else 0),
            suspended = suspended,
            tags = tags
        )
    }

    /** Start of the current UTC day plus [daysFromNow] whole days. */
    private fun startOfDayMs(daysFromNow: Int): Long {
        val now = clock.now()
        val todayStart = now - (now % DAY)
        return todayStart + daysFromNow.toLong() * DAY
    }
}
