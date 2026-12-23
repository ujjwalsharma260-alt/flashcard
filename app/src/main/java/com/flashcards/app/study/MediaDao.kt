package com.flashcards.app.study

/**
 * Access to media assets attached to cards (audio, images).
 */
interface MediaDao {

    /** Get the local file path for a card's audio, if any. */
    suspend fun getAudio(cardId: Long): String?

    /** Store the local file path for a card's audio. */
    suspend fun saveAudio(cardId: Long, path: String)

    /** Get the local file path for a card's image, if any. */
    suspend fun getImage(cardId: Long): String?

    /** Store the local file path for a card's image. */
    suspend fun saveImage(cardId: Long, path: String)
}
