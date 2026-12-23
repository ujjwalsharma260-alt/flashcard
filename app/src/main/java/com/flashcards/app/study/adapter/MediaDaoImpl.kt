package com.flashcards.app.study.adapter

import com.flashcards.app.study.MediaDao
import kotlinx.coroutines.tasks.await

/**
 * Production [MediaDao] - placeholder implementation.
 *
 * The current codebase doesn't have a clear media storage pattern,
 * so this is a stub. In a real app, this would point to a
 * file directory, MediaStore, or cloud storage.
 */
class MediaDaoImpl : MediaDao {

    override suspend fun getAudio(cardId: Long): String? = null

    override suspend fun saveAudio(cardId: Long, path: String) {
        // TODO: implement when media support is added
    }

    override suspend fun getImage(cardId: Long): String? = null

    override suspend fun saveImage(cardId: Long, path: String) {
        // TODO: implement when media support is added
    }
}
