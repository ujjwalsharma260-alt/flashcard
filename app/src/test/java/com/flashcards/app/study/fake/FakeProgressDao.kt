package com.flashcards.app.study.fake

import com.flashcards.app.study.DeckProgress
import com.flashcards.app.study.StudyProgressDao

/**
 * In-memory fake [StudyProgressDao] for unit tests.
 */
class FakeProgressDao : StudyProgressDao {

    private val saved = mutableMapOf<Long, DeckProgress>()

    override suspend fun load(deckId: Long): DeckProgress =
        saved[deckId] ?: DeckProgress(deckId)

    override suspend fun save(progress: DeckProgress) {
        saved[progress.deckId] = progress
    }

    override suspend fun clear(deckId: Long) {
        saved.remove(deckId)
    }
}
