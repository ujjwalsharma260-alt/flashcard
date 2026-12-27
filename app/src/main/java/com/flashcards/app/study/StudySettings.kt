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
    /** Max wrong cards allowed at the back of a later set (0 = all). */
    val wrongCardCap: Int = 0,
    /**
     * How many sets a wrong card sits out after each correct check,
     * written slash-separated, e.g. "0/0/0" or "1/2/4".
     * The next correct check after the last number clears the card.
     */
    val wrongCardSpacing: String = DEFAULT_WRONG_CARD_SPACING,
    /** Legacy threshold used by the Weak study mode. */
    val streakN: Int = 3,
    /** Review missed cards in a separate round between sets. */
    val reviewMissed: Boolean = true
) {
    /** Parsed valid spacing waits (always 1..4 values, each 0..99). */
    val spacingWaits: List<Int> get() = parseWrongCardSpacing(wrongCardSpacing)

    /** Consecutive first-attempt correct checks needed to clear a wrong card. */
    val clearChecks: Int get() = spacingWaits.size + 1
}

const val DEFAULT_WRONG_CARD_SPACING = "0/0/0"

/**
 * Parse the editable wrong-card spacing field.
 *
 * Expects 1–4 slash-separated integers from 0 to 99. Any empty, malformed,
 * out-of-range, or too-long input falls back to "0/0/0".
 */
fun parseWrongCardSpacing(raw: String): List<Int> {
    val fallback = listOf(0, 0, 0)
    val parts = raw.trim().split("/")
    if (parts.isEmpty() || parts.size > 4) return fallback
    val nums = parts.map { it.trim().toIntOrNull() ?: return fallback }
    if (nums.any { it < 0 || it > 99 }) return fallback
    return nums
}

/** Short human summary of what a spacing field means, e.g. "clears after 4 correct checks". */
fun describeWrongCardSpacing(raw: String): String {
    val waits = parseWrongCardSpacing(raw)
    val checks = waits.size + 1
    return "clears after $checks correct check${if (checks == 1) "" else "s"} in a row"
}
