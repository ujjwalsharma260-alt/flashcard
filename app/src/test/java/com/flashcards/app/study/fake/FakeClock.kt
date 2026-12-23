package com.flashcards.app.study.fake

import com.flashcards.app.study.Clock

/**
 * Controllable fake [Clock] for unit tests.
 *
 * Tests can advance time manually to verify scheduler behavior
 * without waiting or flaky timing.
 */
class FakeClock : Clock {

    private var current = 1_700_000_000_000L // ~Nov 2023

    override fun now(): Long = current

    /** Set the clock to a specific time (ms since epoch). */
    fun setTime(ms: Long) {
        current = ms
    }

    /** Advance the clock by [ms] milliseconds. */
    fun advance(ms: Long) {
        current += ms
    }

    /** Advance the clock by [days] whole days. */
    fun advanceDays(days: Long) {
        current += days * 86_400_000L
    }
}
