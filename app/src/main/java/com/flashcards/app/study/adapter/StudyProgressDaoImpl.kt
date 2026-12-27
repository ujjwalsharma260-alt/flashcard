package com.flashcards.app.study.adapter

import android.content.Context
import com.flashcards.app.study.DeckProgress
import com.flashcards.app.study.StudyProgressDao
import org.json.JSONArray
import org.json.JSONObject

/**
 * SharedPreferences-backed [StudyProgressDao].
 * Progress is saved automatically per deck.
 */
class StudyProgressDaoImpl(private val context: Context) : StudyProgressDao {

    private fun prefs() = context.getSharedPreferences("study_progress", 0)
    private fun key(deckId: Long) = "progress_$deckId"

    override suspend fun load(deckId: Long): DeckProgress {
        val str = prefs().getString(key(deckId), null) ?: return DeckProgress(deckId)
        return try {
            val o = JSONObject(str)
            fun longs(name: String): List<Long> {
                val a = o.optJSONArray(name) ?: return emptyList()
                return (0 until a.length()).map { a.getLong(it) }
            }
            DeckProgress(
                deckId = o.optLong("deckId", deckId),
                currentSet = o.optInt("currentSet", 0),
                activeSet = longs("activeSet"),
                position = o.optInt("position", 0),
                answeredIds = longs("answeredIds"),
                firstAttemptedIds = longs("firstAttemptedIds"),
                wrongInSetIds = longs("wrongInSetIds"),
                setComplete = o.optBoolean("setComplete", false),
                allIntroducedAfterSet = o.optBoolean("allIntroducedAfterSet", false),
                totalDeckCards = o.optInt("totalDeckCards", 0),
                wrongPoolRemaining = o.optInt("wrongPoolRemaining", 0),
                inReview = o.optBoolean("inReview", false),
                reviewCards = longs("reviewCards"),
                reviewPosition = o.optInt("reviewPosition", 0),
                reviewAnsweredIds = longs("reviewAnsweredIds"),
                reviewMissedIds = longs("reviewMissedIds")
            )
        } catch (e: Exception) {
            DeckProgress(deckId)
        }
    }

    override suspend fun save(progress: DeckProgress) {
        try {
            val o = JSONObject()
            o.put("deckId", progress.deckId)
            o.put("currentSet", progress.currentSet)
            o.put("activeSet", JSONArray(progress.activeSet))
            o.put("position", progress.position)
            o.put("answeredIds", JSONArray(progress.answeredIds))
            o.put("firstAttemptedIds", JSONArray(progress.firstAttemptedIds))
            o.put("wrongInSetIds", JSONArray(progress.wrongInSetIds))
            o.put("setComplete", progress.setComplete)
            o.put("allIntroducedAfterSet", progress.allIntroducedAfterSet)
            o.put("totalDeckCards", progress.totalDeckCards)
            o.put("wrongPoolRemaining", progress.wrongPoolRemaining)
            o.put("inReview", progress.inReview)
            o.put("reviewCards", JSONArray(progress.reviewCards))
            o.put("reviewPosition", progress.reviewPosition)
            o.put("reviewAnsweredIds", JSONArray(progress.reviewAnsweredIds))
            o.put("reviewMissedIds", JSONArray(progress.reviewMissedIds))
            prefs().edit().putString(key(progress.deckId), o.toString()).apply()
        } catch (e: Exception) { }
    }

    override suspend fun clear(deckId: Long) {
        prefs().edit().remove(key(deckId)).apply()
    }
}
