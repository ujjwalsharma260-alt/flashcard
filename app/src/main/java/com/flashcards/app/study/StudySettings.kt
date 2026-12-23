package com.flashcards.app.study

/**
 * App-wide settings that shape how a study set is built.
 *
 * These are read once from SharedPreferences (or wherever the app
 * stores settings) and passed into the study set builder.
 */
data class StudySettings(
    /** 0 = no limit (all cards), otherwise max cards per set. */
    val sessionSize: Int = 20,
    /** Legacy field kept for compatibility; set-driven study has no daily cap. */
    val newPerDay: Int = 20,
    /** Whether to mix older wrong cards back into later sets. */
    val carryOver: Boolean = true,
    /** What % of the set can be older wrong cards (when carryOver is on). */
    val carryPercent: Int = 25,
    /** Correct checks in a row needed to clear a wrong card. */
    val clearChecks: Int = 4,
    /** Legacy threshold used by the Weak study mode. */
    val streakN: Int = 3,
    /** Repeat missed cards at the end of the same set until answered Good. */
    val retryMissed: Boolean = true
)
