package com.flashcards.app.study

/**
 * Source of the current time, so the scheduler and resume
 * logic can be tested without depending on the wall clock.
 */
interface Clock {

    /** Current time in milliseconds since the epoch. */
    fun now(): Long
}
