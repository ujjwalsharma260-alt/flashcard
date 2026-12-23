package com.flashcards.app.study.fake

import com.flashcards.app.study.KolbDao
import com.flashcards.app.study.KolbReflection
import com.flashcards.app.study.KolbStage

/**
 * In-memory fake [KolbDao] for unit tests.
 */
class FakeKolbDao : KolbDao {

    private val reflections = mutableMapOf<Long, MutableList<KolbReflection>>()
    private var nextId = 1L

    override suspend fun recordReflection(cardId: Long, stage: KolbStage, note: String) {
        val list = reflections.getOrPut(cardId) { mutableListOf() }
        list.add(KolbReflection(
            id = nextId++,
            cardId = cardId,
            stage = stage,
            note = note,
            createdAt = System.currentTimeMillis()
        ))
    }

    override suspend fun getReflections(cardId: Long): List<KolbReflection> {
        return reflections[cardId]?.toList() ?: emptyList()
    }

    fun clear() {
        reflections.clear()
        nextId = 1L
    }
}
