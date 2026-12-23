package com.flashcards.app.study

import kotlinx.coroutines.flow.Flow

/**
 * Main entry point for study sessions.
 *
 * The caller provides a [StudyConfig] describing what they want,
 * and gets back a [SessionHandle] to drive the session.
 */
interface StudyController {

    /**
     * Start a new study session (or resume a saved one).
     *
     * Returns a [SessionHandle] that the UI collects state from
     * and sends user actions to.
     */
    suspend fun start(config: StudyConfig): SessionHandle

    /**
     * Preview a session without starting it.
     *
     * Useful for showing "20 cards, 15 due, 5 new" badges
     * before the user commits.
     */
    suspend fun preview(config: StudyConfig): StudySnapshot

    /**
     * Clear any saved resume state for a deck/mode.
     *
     * Call when the user explicitly chooses "Fresh start"
     * from a resume dialog.
     */
    suspend fun clearResume(deckId: Long, mode: StudyMode)
}

/**
 * Read-only preview of what a session would contain.
 */
data class StudySnapshot(
    val cardCount: Int,
    val dueCount: Int,
    val newCount: Int,
    val weakCount: Int,
    val missedTodayCount: Int,
    val bookmarkedCount: Int,
    val favoritesCount: Int
)
