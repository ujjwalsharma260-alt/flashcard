package com.flashcards.app.study

/**
 * Persistent storage for Kolb learning-cycle reflections.
 */
interface KolbDao {

    /** Record a reflection for a card at a given Kolb stage. */
    suspend fun recordReflection(cardId: Long, stage: KolbStage, note: String)

    /** Get all reflections for a card. */
    suspend fun getReflections(cardId: Long): List<KolbReflection>
}

enum class KolbStage {
    ConcreteExperience,
    ReflectiveObservation,
    AbstractConceptualization,
    ActiveExperimentation
}

data class KolbReflection(
    val id: Long = 0,
    val cardId: Long,
    val stage: KolbStage,
    val note: String,
    val createdAt: Long = 0
)
