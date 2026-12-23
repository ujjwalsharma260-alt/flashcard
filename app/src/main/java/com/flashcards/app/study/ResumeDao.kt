package com.flashcards.app.study

/**
 * Persistent resume state: where the user left off in a session.
 */
interface ResumeDao {

    /** Load the saved resume state for a deck/mode, if any. */
    suspend fun load(deckId: Long, mode: StudyMode): ResumeState?

    /** Save (or overwrite) the resume state. */
    suspend fun save(state: ResumeState)

    /** Clear any saved resume state for a deck/mode. */
    suspend fun clear(deckId: Long, mode: StudyMode)
}

/**
 * Snapshot of where a user left off in a session.
 */
data class ResumeState(
    val deckId: Long,
    val mode: StudyMode,
    val cardIndex: Int,
    val seenCardIds: List<Long> = emptyList(),
    val savedAt: Long = 0
)
