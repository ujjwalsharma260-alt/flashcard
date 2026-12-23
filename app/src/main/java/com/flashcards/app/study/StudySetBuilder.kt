package com.flashcards.app.study

import kotlinx.coroutines.flow.Flow

/**
 * Builds one "study set": an ordered list of card IDs the user will study.
 *
 * Given a [StudyConfig] (what the user wants) and [StudySettings]
 * (app-wide preferences), decides which cards to include and in what order.
 */
interface StudySetBuilder {

    /** Build the ordered list of card IDs for this session. */
    suspend fun build(config: StudyConfig): List<Long>
}
