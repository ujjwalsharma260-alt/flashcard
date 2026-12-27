package com.flashcards.app.study

import kotlin.math.max
import kotlin.math.min

private const val DAY = 86_400_000L
private const val DEFAULT_LIMIT = 500

/**
 * Production study-set builder.
 *
 * Normal Study ([StudyMode.DueAndNew]) follows the agreed set-driven model:
 * Set 1 is the first unintroduced cards in deck order; later sets put the
 * next unintroduced cards first and eligible wrong cards at the back, up to
 * the configured cap and the set size. Wrong cards that do not fit wait for
 * the next set (longest-waiting first). There is no daily cap and no calendar
 * due scheduling in this mode. Special modes keep their focused behavior.
 */
class StudySetBuilderImpl(
    private val cardDao: CardDao,
    private val clock: Clock,
    private val settings: StudySettings
) : StudySetBuilder {

    override suspend fun build(config: StudyConfig): List<Long> {
        val size = settings.sessionSize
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
            // Revision reminder opens exactly the cards the reminder carried.
            StudyMode.Reminder -> config.reminderCardIds
            StudyMode.DueAndNew -> buildSet(config.deckId, 1).cardIds
        }
    }

    override suspend fun buildSet(deckId: Long, setNo: Int): SetBuildResult {
        val all = cardDao.getDeckCards(deckId)
            .filter { it.suspended == 0 }
            .sortedBy { it.id }
        val total = all.size
        val unintroduced = all.filter { it.state == 0 }
        val wrongPool = all.filter { it.misses > 0 }
        val eligibleWrong = wrongPool
            .filter { it.wrongEligibleSet <= setNo }
            .sortedWith(compareBy({ it.wrongEligibleSet }, { it.id }))

        val configuredSize = settings.sessionSize
        val setSize = if (configuredSize <= 0) total else configuredSize
        if (setSize <= 0) {
            return SetBuildResult(
                cardIds = emptyList(),
                allIntroduced = unintroduced.isEmpty(),
                remainingNewAfterSet = 0,
                totalCards = total,
                wrongPoolCount = wrongPool.size
            )
        }

        val maxWrong = if (settings.wrongCardCap > 0) settings.wrongCardCap else Int.MAX_VALUE
        val pickedWrong: List<Card>
        val pickedNew: List<Card>
        if (unintroduced.isEmpty()) {
            // Once every card has been introduced, sets contain only wrong cards.
            pickedWrong = eligibleWrong.take(min(setSize, maxWrong))
            pickedNew = emptyList()
        } else if (settings.carryOver) {
            pickedWrong = eligibleWrong.take(min(setSize, maxWrong))
            val newSlots = (setSize - pickedWrong.size).coerceAtLeast(0)
            pickedNew = unintroduced.take(newSlots)
        } else {
            pickedWrong = emptyList()
            pickedNew = unintroduced.take(setSize)
        }

        // New cards always come first; wrong cards take the back slots.
        val cardIds = (pickedNew + pickedWrong).map { it.id }
        return SetBuildResult(
            cardIds = cardIds,
            allIntroduced = unintroduced.isEmpty(),
            remainingNewAfterSet = (unintroduced.size - pickedNew.size).coerceAtLeast(0),
            totalCards = total,
            wrongPoolCount = wrongPool.size
        )
    }

    /** Start (midnight) of the current day. */
    private fun startOfTodayMs(): Long {
        val now = clock.now()
        return now - (now % DAY)
    }
}
