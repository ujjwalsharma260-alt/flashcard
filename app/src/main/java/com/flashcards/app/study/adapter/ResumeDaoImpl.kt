package com.flashcards.app.study.adapter

import android.content.Context
import com.flashcards.app.Resume
import com.flashcards.app.study.ResumeDao
import com.flashcards.app.study.ResumeState
import com.flashcards.app.study.StudyMode

/**
 * Production [ResumeDao] backed by the existing [Resume] utility (SharedPreferences).
 */
class ResumeDaoImpl(private val context: Context) : ResumeDao {

    override suspend fun load(deckId: Long, mode: StudyMode): ResumeState? {
        val saved = Resume.load(context, deckId, mode.ordinal)
        return saved?.let { toState(it, deckId, mode) }
    }

    override suspend fun save(state: ResumeState) {
        Resume.save(context, state.deckId, state.mode.ordinal, toSavedSession(state))
    }

    override suspend fun clear(deckId: Long, mode: StudyMode) {
        Resume.clear(context, deckId, mode.ordinal)
    }

    private fun toState(saved: com.flashcards.app.Resume.SavedSession, deckId: Long, mode: StudyMode): ResumeState {
        return ResumeState(
            deckId = deckId,
            mode = mode,
            cardIndex = saved.pos,
            seenCardIds = saved.order,
            savedAt = System.currentTimeMillis()
        )
    }

    private fun toSavedSession(state: ResumeState): com.flashcards.app.Resume.SavedSession {
        return com.flashcards.app.Resume.SavedSession(
            order = state.seenCardIds,
            answered = state.seenCardIds.toSet(),
            pos = state.cardIndex,
            total = state.seenCardIds.size,
            missed = emptySet(),
            correct = 0,
            wrong = 0,
            streak = 0
        )
    }
}
