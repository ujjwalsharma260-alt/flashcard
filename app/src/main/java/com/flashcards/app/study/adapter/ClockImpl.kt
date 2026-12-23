package com.flashcards.app.study.adapter

import com.flashcards.app.study.Clock

/** Production [Clock] backed by System.currentTimeMillis(). */
class ClockImpl : Clock {
    override fun now(): Long = System.currentTimeMillis()
}
