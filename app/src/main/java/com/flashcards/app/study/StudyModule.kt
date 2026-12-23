package com.flashcards.app.study

import android.content.Context
import com.flashcards.app.AppDao
import com.flashcards.app.Db
import com.flashcards.app.study.adapter.CardDaoImpl
import com.flashcards.app.study.adapter.ClockImpl
import com.flashcards.app.study.adapter.KolbDaoImpl
import com.flashcards.app.study.adapter.MediaDaoImpl
import com.flashcards.app.study.adapter.ResumeDaoImpl

/**
 * Factory for creating a production [StudyController] with all its dependencies.
 *
 * Usage:
 * ```kotlin
 * val controller = StudyModule.create(db, context)
 * val handle = controller.start(StudyConfig(deckId = 123))
 * ```
 */
object StudyModule {

    /**
     * Create a production [StudyController] with Room-backed adapters.
     */
    fun create(db: Db, context: Context): StudyController {
        val dao = db.dao()
        return StudyControllerImpl(
            cardDao = CardDaoImpl(dao),
            resumeDao = ResumeDaoImpl(context),
            studySetBuilder = StudySetBuilderImpl(
                cardDao = CardDaoImpl(dao),
                clock = ClockImpl(),
                settings = studySettingsFromAppSettings()
            ),
            scheduler = SchedulerImpl(ClockImpl()),
            clock = ClockImpl(),
            mediaDao = MediaDaoImpl(),
            kolbDao = KolbDaoImpl()
        )
    }

    /** Extract study-relevant settings from the global AppSettings. */
    private fun studySettingsFromAppSettings(): StudySettings {
        return StudySettings(
            sessionSize = com.flashcards.app.AppSettings.sessionSize,
            newPerDay = com.flashcards.app.AppSettings.newPerDay,
            carryOver = com.flashcards.app.AppSettings.carryOver,
            carryPercent = com.flashcards.app.AppSettings.carryPercent,
            streakN = com.flashcards.app.AppSettings.streakN
        )
    }
}
