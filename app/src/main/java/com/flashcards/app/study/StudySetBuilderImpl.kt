package com.flashcards.app.study

import kotlin.math.max
import kotlin.math.roundToInt

private const val DAY = 86_400_000L
private const val DEFAULT_LIMIT = 500

/**
 * Production study-set builder.
 *
 * Ported from [com.flashcards.app.Session.build] in Session.kt.
 * Works purely on domain types (CardDao, Clock, StudyConfig, StudySettings)
 * — no Room, no Android — so it can be unit-tested directly.
 */
class StudySetBuilderImpl(
    private val cardDao: CardDao,
    private val clock: Clock,
    private val settings: StudySettings
) : StudySetBuilder {

    override suspend fun build(config: StudyConfig): List<Long> {
        val size = settings.sessionSize           // 0 = all
        val limit = if (size <= 0) DEFAULT_LIMIT else size
        val n = max(1, settings.streakN)
        val todayStart = startOfTodayMs()
        val now = clock.now()

        return when (config.mode) {
            StudyMode.Bookmarked -> cardDao.getBookmarkedCardIds(config.deckId, limit)
            StudyMode.Favorites -> cardDao.getFavoriteCardIds(config.deckId, limit)
            StudyMode.Weak -> cardDao.getWeakCardIds(config.deckId, n, limit)
            StudyMode.MissedToday -> cardDao.getMissedCardIds(config.deckId, todayStart, limit)
            // Quick read: every card once, in order, with no limits and no scheduling.
            StudyMode.QuickRead -> cardDao.getAllCardIdsInOrder(config.deckId)
            StudyMode.DueAndNew -> {
                // Daily cap on brand-new cards; due cards always come first.
                val perDay = settings.newPerDay
                val newTodayCount = cardDao.getNewTodayCount(config.deckId, todayStart)
                val newLimit = if (perDay == 0) DEFAULT_LIMIT else max(0, perDay - newTodayCount)
                val base = cardDao.getDueCardIds(config.deckId, now) +
                    cardDao.getNewCardIds(config.deckId, newLimit)

                if (settings.carryOver) {
                    // e.g. 20 cards with 25%: about 15 fresh cards + up to 5 older cards you struggled with
                    val effectiveSize = if (size > 0) size else limit
                    val wanted = max(1, (effectiveSize * settings.carryPercent / 100.0).roundToInt())
                    val weak = cardDao.getWeakCardIds(config.deckId, n, wanted * 3).take(wanted)
                    val weakSet = weak.toSet()
                    val regular = base.filter { it !in weakSet }
                        .take(max(0, effectiveSize - weak.size))
                    if (weak.isEmpty()) regular else (regular + weak).shuffled()
                } else base.take(limit)
            }
        }
    }

    /** Start (midnight) of the current day. */
    private fun startOfTodayMs(): Long {
        val now = clock.now()
        return now - (now % DAY)
    }
}
