package com.flashcards.app.study

/**
 * Builds one "study set": an ordered list of card IDs the user will study.
 *
 * Given a [StudyConfig] (what the user wants) and [StudySettings]
 * (app-wide preferences), decides which cards to include and in what order.
 */
interface StudySetBuilder {

    /** Build the ordered list of card IDs for this session. */
    suspend fun build(config: StudyConfig): List<Long>

    /**
     * Build the set for a deck at set number [setNo] (set-driven study).
     * Builders that do not support set-driven study fall back to [build].
     */
    suspend fun buildSet(deckId: Long, setNo: Int): SetBuildResult {
        val ids = build(StudyConfig(deckId = deckId, mode = StudyMode.DueAndNew))
        return SetBuildResult(cardIds = ids)
    }
}

/** Result of selecting the cards for one set-driven study set. */
data class SetBuildResult(
    val cardIds: List<Long>,
    /** True if the deck had no unintroduced cards before this set was picked. */
    val allIntroduced: Boolean = false,
    /** Unintroduced cards remaining after this set has been introduced. */
    val remainingNewAfterSet: Int = 0,
    val totalCards: Int = 0,
    val wrongPoolCount: Int = 0
)
