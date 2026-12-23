package com.flashcards.app.study

/**
 * Everything the caller needs to describe a study session.
 *
 * All fields have sensible defaults so callers only set what
 * matters for the current screen.
 */
data class StudyConfig(
    val deckId: Long,
    val mode: StudyMode = StudyMode.DueAndNew,
    val ratingStyle: RatingStyle = RatingStyle.Swipe,
    val flipStyle: FlipStyle = FlipStyle.None,
    val cardTheme: CardTheme = CardTheme.Black,
    val resumeBehavior: ResumeBehavior = ResumeBehavior.Continue,
    val limit: Int = 0,
    val bookmarkedOnly: Boolean = false,
    val includeWeak: Boolean = false,
    val includeMissedToday: Boolean = false,
    val quickRead: Boolean = false,
    val shuffle: Boolean = false,
    val reminderCardIds: List<Long> = emptyList()
)

enum class StudyMode {
    DueAndNew,
    Bookmarked,
    Favorites,
    Weak,
    MissedToday,
    QuickRead,
    Reminder
}

enum class RatingStyle {
    Swipe,
    Buttons
}

enum class FlipStyle {
    Flip3D,
    Fade,
    None
}

enum class CardTheme {
    Black,
    GreenBoard,
    Whiteboard,
    Paper,
    Lined
}

enum class ResumeBehavior {
    Ask,
    Continue,
    Fresh
}
