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

    /** Turn the current card to its next face; tapping on the last face stays there. */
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

/** Which phase of a set-driven session is currently shown. */
enum class SessionPhase {
    /** Normal first pass through the set's cards. */
    Set,
    /** Separate review round for cards missed during the set. */
    Review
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
    /** Current position in the session list (0-based). */
    val position: Int = 0,
    /** Total number of cards in the session list. */
    val total: Int = 0,
    /** Whether there's a previous card to go back to. */
    val canGoBack: Boolean = false,
    /** Current set number in set-driven study. */
    val setNumber: Int = 1,
    /** Set first pass or the separate between-set review round. */
    val phase: SessionPhase = SessionPhase.Set,
    /** Cards the user got wrong during this set (for the end-of-set reminder). */
    val wrongCardIds: List<Long> = emptyList(),
    /** End-of-set / deck message (e.g. all cards introduced or deck complete). */
    val notice: String? = null,
    /** True only once all cards introduced AND the wrong pool is empty. */
    val deckComplete: Boolean = false,
    /** True once every card in the deck has been introduced. */
    val allIntroduced: Boolean = false,
    /** Zero-based index of the face currently shown (Face 1 = 0). */
    val faceIndex: Int = 0,
    /** Number of faces on the current card (0 if the card has no content). */
    val faceCount: Int = 0,
    /** True when showing the last face — the only face where the card is rated. */
    val isLastFace: Boolean = true
)
