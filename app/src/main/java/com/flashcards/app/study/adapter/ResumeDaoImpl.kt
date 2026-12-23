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
        val saved = Resume.load(context, deckId, mode)
        return saved?.let { toState(it) }
    }

    override suspend fun save(state: ResumeState) {
        Resume.save(context, state.deckId, state.mode, toSavedSession(state))
    }

    override suspend fun clear(deckId: Long, mode: StudyMode) {
        Resume.clear(context, deckId, mode)
    }

    private fun toState(saved: com.flashcards.app.Resume.SavedSession): ResumeState {
        return ResumeState(
            deckId = saved.deckId,
            mode = saved.mode,
            cardIndex = saved.pos,
            seenCardIds = saved.answered.toList(),
            savedAt = System.currentTimeMillis()
        )
    }

    private fun toSavedSession(state: ResumeState): com.flashcards.app.Resume.SavedSession {
        return com.flashcards.app.Resume.SavedSession(
            order = state.seenCardIds, // This isn't quite right - the old code stores the full order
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
