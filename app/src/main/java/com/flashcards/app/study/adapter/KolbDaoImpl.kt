package com.flashcards.app.study.adapter

import com.flashcards.app.study.KolbDao
import com.flashcards.app.study.KolbReflection
import com.flashcards.app.study.KolbStage

/**
 * Production [KolbDao] - placeholder implementation.
 *
 * The current codebase doesn't have Kolb reflection storage.
 * This is a stub that would need a Room entity/table to work.
 */
class KolbDaoImpl : KolbDao {

    override suspend fun recordReflection(cardId: Long, stage: KolbStage, note: String) {
        // TODO: implement when Kolb reflections table is added
    }

    override suspend fun getReflections(cardId: Long): List<KolbReflection> {
        return emptyList()
    }
}
