package com.flashcards.app.study.fake

import com.flashcards.app.study.CardDao
import com.flashcards.app.study.Clock
import com.flashcards.app.study.StudyConfig
import com.flashcards.app.study.StudySetBuilder
import com.flashcards.app.study.StudySettings

/**
 * Test-friendly [StudySetBuilder] that uses the real logic with fake DAOs.
 *
 * For most tests, you just inject a FakeCardDao and FakeClock into the
 * real StudySetBuilderImpl. This class exists as a convenience if you
 * want to override specific behaviors (e.g., always return a fixed list).
 */
class FakeStudySetBuilder(
    cardDao: CardDao,
    clock: Clock,
    settings: StudySettings = StudySettings()
) : StudySetBuilder {

    private val delegate = com.flashcards.app.study.StudySetBuilderImpl(cardDao, clock, settings)

    override suspend fun build(config: StudyConfig): List<Long> = delegate.build(config)
}

/**
 * Stub builder that always returns a fixed list of card IDs.
 * Useful when you want to test the controller without the builder logic.
 */
class StubStudySetBuilder(private val fixedIds: List<Long> = emptyList()) : StudySetBuilder {
    override suspend fun build(config: StudyConfig): List<Long> = fixedIds
}
