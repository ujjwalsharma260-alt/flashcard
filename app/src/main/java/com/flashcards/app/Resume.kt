package com.flashcards.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Persistent resume state stored in SharedPreferences.
 *
 * Extracted from the old [Review.kt] so it can live independently of the
 * study-screen UI. Used by [com.flashcards.app.study.adapter.ResumeDaoImpl]
 * and by [Settings.kt] (forgetChoices).
 */
class SavedSession(
    val order: List<Long>, val answered: Set<Int>, val pos: Int, val total: Int,
    val missed: Set<Long>, val correct: Int, val wrong: Int, val streak: Int
)

object Resume {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("resume", 0)
    private fun key(deck: Long, mode: Int) = "s_${deck}_$mode"

    fun save(ctx: Context, deck: Long, mode: Int, s: SavedSession) {
        try {
            val o = JSONObject()
            o.put("order", JSONArray(s.order))
            o.put("answered", JSONArray(s.answered.toList()))
            o.put("pos", s.pos)
            o.put("total", s.total)
            o.put("missed", JSONArray(s.missed.toList()))
            o.put("correct", s.correct)
            o.put("wrong", s.wrong)
            o.put("streak", s.streak)
            prefs(ctx).edit().putString(key(deck, mode), o.toString()).apply()
        } catch (e: Exception) { }
    }

    fun load(ctx: Context, deck: Long, mode: Int): SavedSession? {
        val str = prefs(ctx).getString(key(deck, mode), null) ?: return null
        return try {
            val o = JSONObject(str)
            fun longs(a: JSONArray): List<Long> = (0 until a.length()).map { a.getLong(it) }
            SavedSession(
                longs(o.getJSONArray("order")),
                (0 until o.getJSONArray("answered").length()).map { o.getJSONArray("answered").getInt(it) }.toSet(),
                o.getInt("pos"), o.getInt("total"),
                longs(o.getJSONArray("missed")).toSet(),
                o.getInt("correct"), o.getInt("wrong"), o.getInt("streak")
            )
        } catch (e: Exception) { null }
    }

    fun clear(ctx: Context, deck: Long, mode: Int) { prefs(ctx).edit().remove(key(deck, mode)).apply() }

    fun choice(ctx: Context, deck: Long): Int = prefs(ctx).getInt("c_$deck", 0)
    fun setChoice(ctx: Context, deck: Long, v: Int) { prefs(ctx).edit().putInt("c_$deck", v).apply() }
    fun forgetChoices(ctx: Context) {
        val e = prefs(ctx).edit()
        for (k in prefs(ctx).all.keys) if (k.startsWith("c_")) e.remove(k)
        e.apply()
    }
}

/** Start (midnight) of the current local day. Used by Browse.kt and StudySetBuilderImpl. */
fun startOfTodayMs(): Long {
    val c = Calendar.getInstance()
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}
