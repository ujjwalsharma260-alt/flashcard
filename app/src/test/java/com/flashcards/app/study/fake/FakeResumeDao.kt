package com.flashcards.app.study.fake

import com.flashcards.app.study.ResumeDao
import com.flashcards.app.study.ResumeState
import com.flashcards.app.study.StudyMode

/**
 * In-memory fake [ResumeDao] for unit tests.
 */
class FakeResumeDao : ResumeDao {

    private val states = mutableMapOf<Pair<Long, StudyMode>, ResumeState>()

    override suspend fun load(deckId: Long, mode: StudyMode): ResumeState? {
        return states[deckId to mode]
    }

    override suspend fun save(state: ResumeState) {
        states[state.deckId to state.mode] = state
    }

    override suspend fun clear(deckId: Long, mode: StudyMode) {
        states.remove(deckId to mode)
    }

    /** Test helper: clear all resume state. */
    fun clearAll() {
        states.clear()
    }
}
