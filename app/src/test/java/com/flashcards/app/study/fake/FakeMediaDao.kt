package com.flashcards.app.study.fake

import com.flashcards.app.study.MediaDao

/**
 * In-memory fake [MediaDao] for unit tests.
 */
class FakeMediaDao : MediaDao {

    private val audio = mutableMapOf<Long, String>()
    private val images = mutableMapOf<Long, String>()

    override suspend fun getAudio(cardId: Long): String? = audio[cardId]

    override suspend fun saveAudio(cardId: Long, path: String) {
        audio[cardId] = path
    }

    override suspend fun getImage(cardId: Long): String? = images[cardId]

    override suspend fun saveImage(cardId: Long, path: String) {
        images[cardId] = path
    }

    fun clear() {
        audio.clear()
        images.clear()
    }
}
