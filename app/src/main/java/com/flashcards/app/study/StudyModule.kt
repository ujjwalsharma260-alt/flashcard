package com.flashcards.app.study

import android.content.Context
import com.flashcards.app.AppDao
import com.flashcards.app.Db
import com.flashcards.app.study.adapter.CardDaoImpl
import com.flashcards.app.study.adapter.ClockImpl
import com.flashcards.app.study.adapter.KolbDaoImpl
import com.flashcards.app.study.adapter.MediaDaoImpl
import com.flashcards.app.study.adapter.ResumeDaoImpl
import com.flashcards.app.study.adapter.StudyProgressDaoImpl

/**
 * Factory for creating a production [StudyController] with all its dependencies.
 */
object StudyModule {

    /** Create a production [StudyController] with Room-backed adapters. */
    fun create(db: Db, context: Context): StudyController {
        val dao = db.dao()
        val cardDao = CardDaoImpl(dao)
        val clock = ClockImpl()
        val settings = studySettingsFromAppSettings()
        return StudyControllerImpl(
            cardDao = cardDao,
            resumeDao = ResumeDaoImpl(context),
            studySetBuilder = StudySetBuilderImpl(
                cardDao = cardDao,
                clock = clock,
                settings = settings
            ),
            scheduler = SchedulerImpl(clock),
            clock = clock,
            mediaDao = MediaDaoImpl(),
            kolbDao = KolbDaoImpl(),
            progressDao = StudyProgressDaoImpl(context),
            settings = settings
        )
    }

    /** Extract study-relevant settings from the global AppSettings. */
    private fun studySettingsFromAppSettings(): StudySettings {
        return StudySettings(
            sessionSize = com.flashcards.app.AppSettings.sessionSize,
            newPerDay = com.flashcards.app.AppSettings.newPerDay,
            carryOver = com.flashcards.app.AppSettings.carryOver,
            wrongCardCap = com.flashcards.app.AppSettings.wrongCardCap,
            wrongCardSpacing = com.flashcards.app.AppSettings.wrongCardSpacing,
            streakN = com.flashcards.app.AppSettings.streakN,
            reviewMissed = com.flashcards.app.AppSettings.reviewMissed
        )
    }
}
