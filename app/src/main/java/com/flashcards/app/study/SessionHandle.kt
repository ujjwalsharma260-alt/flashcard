package com.flashcards.app.study

import kotlinx.coroutines.flow.Flow

/**
 * A remote handle to drive an active study session.
 *
 * The UI observes [state] to render the screen, and calls the
 * suspending methods when the user takes an action.
 */
interface SessionHandle {

    /** Emits the current screen state for the session. */
    val state: Flow<SessionState>

    /** Toggle bookmark on a card and persist the change. */
    suspend fun toggleBookmark(cardId: Long)

    /** Record a rating for the current card and advance. */
    suspend fun rate(rating: Rating)

    /** Flip the current card over. */
    suspend fun flip(cardId: Long)

    /** Move to the next card. */
    suspend fun next()

    /** Move to the previous card. */
    suspend fun previous()

    /** Jump to a specific position (0-based) in the deck. */
    suspend fun skipTo(position: Int)

    /** End the session and persist any resume state. */
    suspend fun finish()

    /** Pause the session (e.g. user backgrounds the app). */
    suspend fun pause()
}

/**
 * Snapshot of the UI state for one study screen.
 */
data class SessionState(
    val card: Card?,
    val rating: Rating? = null,
    val isFlipped: Boolean = false,
    val progress: String = "",
    val isComplete: Boolean = false,
    /** Current position in the deck (0-based). */
    val position: Int = 0,
    /** Total number of cards in the deck. */
    val total: Int = 0,
    /** Whether there's a previous card to go back to. */
    val canGoBack: Boolean = false
)
