package com.flashcards.app.study

/**
 * App-wide settings that shape how a study set is built.
 *
 * These are read once from SharedPreferences (or wherever the app
 * stores settings) and passed into the study set builder.
 */
data class StudySettings(
    /** 0 = no limit (all cards), otherwise max cards per session. */
    val sessionSize: Int = 20,
    /** Max brand-new cards allowed per day. 0 = unlimited. */
    val newPerDay: Int = 20,
    /** Whether to mix older missed cards back into later sets. */
    val carryOver: Boolean = true,
    /** What % of the set can be older missed cards (when carryOver is on). */
    val carryPercent: Int = 25,
    /** Correct answers in a row needed to trigger a streak bonus. */
    val streakN: Int = 3
)
