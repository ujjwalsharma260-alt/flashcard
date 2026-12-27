package com.flashcards.app

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** A notification tap that should open the listed cards in a study screen. */
data class ReminderTarget(val deckId: Long, val cardIds: List<Long>, val at: Long = 0L)

/** One reminder = a date/time attached to one or more cards of a deck. */
data class ReminderGroup(
    val deckId: Long,
    val deckName: String,
    val at: Long,
    val cardIds: List<Long>
) {
    fun isDue(now: Long = System.currentTimeMillis()): Boolean = at <= now
}

/** All reminders stored in the database, grouped by deck and time, oldest first. */
suspend fun loadReminderGroups(db: Db): List<ReminderGroup> {
    return try {
        val dao = db.dao()
        val cards = dao.allReminderCards()
        val deckNames = dao.allDecks().associate { it.id to it.name }
        cards.groupBy { it.deckId to it.reminderAt }
            .map { (key, list) ->
                ReminderGroup(
                    deckId = key.first,
                    deckName = deckNames[key.first] ?: "Deck",
                    at = key.second,
                    cardIds = list.map { it.id }
                )
            }
            .sortedWith(compareBy({ it.at }, { it.deckId }))
    } catch (e: Exception) {
        emptyList()
    }
}

/** True when the app may post notifications on this Android version. */
fun hasNotificationPermission(ctx: Context): Boolean {
    return Build.VERSION.SDK_INT < 33 ||
        ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

/** A built-in reminder tune bundled with the app (same on every phone). */
data class ReminderTune(val key: String, val label: String, val resId: Int)

object ReminderTunes {
    val all: List<ReminderTune> = listOf(
        ReminderTune("chime", "Chime", R.raw.tune_chime),
        ReminderTune("bell", "Bell", R.raw.tune_bell),
        ReminderTune("beep", "Beep", R.raw.tune_beep),
        ReminderTune("dingdong", "Ding-dong", R.raw.tune_dingdong),
        ReminderTune("alarm", "Alarm", R.raw.tune_alarm),
        ReminderTune("gong", "Soft gong", R.raw.tune_gong)
    )

    fun byKey(key: String): ReminderTune = all.firstOrNull { it.key == key } ?: all[0]
}

/** Play a short preview of a built-in tune using MediaPlayer. */
fun playReminderTunePreview(ctx: Context, key: String) {
    try {
        val mp = MediaPlayer.create(ctx, ReminderTunes.byKey(key).resId)
        mp?.setOnCompletionListener { it.release() }
        mp?.start()
    } catch (e: Exception) { }
}

/** Default reminder date/time: tomorrow at 8:00 PM. */
fun pickReminderDateTime(ctx: Context, onPicked: (Long) -> Unit) {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, 1)
    cal.set(Calendar.HOUR_OF_DAY, 20)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)

    DatePickerDialog(
        ctx,
        { _, year, month, day ->
            val chosen = cal.clone() as Calendar
            chosen.set(Calendar.YEAR, year)
            chosen.set(Calendar.MONTH, month)
            chosen.set(Calendar.DAY_OF_MONTH, day)
            TimePickerDialog(
                ctx,
                { _, hour, minute ->
                    chosen.set(Calendar.HOUR_OF_DAY, hour)
                    chosen.set(Calendar.MINUTE, minute)
                    chosen.set(Calendar.SECOND, 0)
                    chosen.set(Calendar.MILLISECOND, 0)
                    onPicked(chosen.timeInMillis)
                },
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
                false
            ).show()
        },
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH)
    ).show()
}

fun formatReminderTime(time: Long): String {
    return try {
        SimpleDateFormat("EEE, MMM d 'at' h:mm a", Locale.getDefault()).format(Date(time))
    } catch (e: Exception) { "" }
}

/** Schedules and persists card revision reminders. */
object ReminderScheduler {
    const val ACTION_REMIND = "com.flashcards.app.action.REMIND"
    const val EXTRA_DECK_ID = "extra_deck_id"
    const val EXTRA_AT = "extra_reminder_at"
    const val EXTRA_CARD_IDS = "extra_card_ids"

    private fun alarmIntent(ctx: Context, deckId: Long, at: Long): Intent =
        Intent(ctx, ReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra(EXTRA_DECK_ID, deckId)
            putExtra(EXTRA_AT, at)
        }

    private fun pendingIntent(ctx: Context, deckId: Long, at: Long): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(
            ctx,
            ReminderNotifications.notificationId(deckId, at),
            alarmIntent(ctx, deckId, at),
            flags
        )
    }

    fun schedule(ctx: Context, deckId: Long, at: Long) {
        if (at <= System.currentTimeMillis()) return
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = pendingIntent(ctx, deckId, at)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (e: Exception) {
            try {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pendingIntent(ctx, deckId, at))
            } catch (e2: Exception) { }
        }
    }

    fun cancel(ctx: Context, deckId: Long, at: Long) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(pendingIntent(ctx, deckId, at))
        } catch (e: Exception) { }
    }

    private fun statePrefs(ctx: Context) = ctx.getSharedPreferences("reminder_state", 0)
    private fun postedKey(deckId: Long, at: Long): String = "posted_${deckId}_$at"

    /** True once this reminder's system notification has been posted and not dismissed. */
    fun isPosted(ctx: Context, deckId: Long, at: Long): Boolean =
        statePrefs(ctx).getBoolean(postedKey(deckId, at), false)

    fun markPosted(ctx: Context, deckId: Long, at: Long) {
        statePrefs(ctx).edit().putBoolean(postedKey(deckId, at), true).apply()
    }

    fun unmarkPosted(ctx: Context, deckId: Long, at: Long) {
        statePrefs(ctx).edit().remove(postedKey(deckId, at)).apply()
    }

    suspend fun setReminder(ctx: Context, db: Db, deckId: Long, cardIds: List<Long>, at: Long) {
        if (cardIds.isEmpty()) return
        val dao = db.dao()
        val oldAts = cardIds.mapNotNull { dao.card(it)?.reminderAt }.filter { it > 0 }.distinct()
        dao.setReminder(cardIds, at)
        for (old in oldAts) {
            if (old != at && dao.cardsWithReminderAt(deckId, old).isEmpty()) {
                ReminderNotifications.cancel(ctx, deckId, old)
                cancel(ctx, deckId, old)
                unmarkPosted(ctx, deckId, old)
            }
        }
        unmarkPosted(ctx, deckId, at)
        schedule(ctx, deckId, at)
    }

    suspend fun rescheduleAll(ctx: Context, db: Db) {
        try {
            val now = System.currentTimeMillis()
            val future = db.dao().futureReminders(now)
            future.groupBy { it.deckId to it.reminderAt }.forEach { (key, _) ->
                schedule(ctx, key.first, key.second)
            }
        } catch (e: Exception) { }
    }

    /** Cancel notifications/alarms for posted reminders whose cards no longer carry that reminder. */
    suspend fun reconcileStalePosted(ctx: Context, db: Db) {
        try {
            val dao = db.dao()
            val posted = statePrefs(ctx).all.keys.mapNotNull { key ->
                if (!key.startsWith("posted_")) return@mapNotNull null
                val rest = key.removePrefix("posted_")
                val sep = rest.indexOf('_')
                if (sep <= 0) return@mapNotNull null
                val deckId = rest.substring(0, sep).toLongOrNull() ?: return@mapNotNull null
                val at = rest.substring(sep + 1).toLongOrNull() ?: return@mapNotNull null
                deckId to at
            }
            for ((deckId, at) in posted) {
                if (dao.cardsWithReminderAt(deckId, at).isEmpty()) {
                    ReminderNotifications.cancel(ctx, deckId, at)
                    cancel(ctx, deckId, at)
                    unmarkPosted(ctx, deckId, at)
                }
            }
        } catch (e: Exception) { }
    }

    /** Post notifications for reminders whose time has already arrived. */
    suspend fun syncDueNotifications(ctx: Context, db: Db) {
        try {
            reconcileStalePosted(ctx, db)
            val now = System.currentTimeMillis()
            val groups = loadReminderGroups(db).filter { it.at <= now }
            for (g in groups) {
                ReminderNotifications.showReminder(ctx, g.deckId, g.deckName, g.at, g.cardIds)
            }
        } catch (e: Exception) { }
    }

    /**
     * Clear one active reminder (its cards' reminderAt and its notification/dot).
     * Used when the reminder's cards are finished or the reminder is dismissed.
     * Pass [at] (the reminder group's time) so its notification/alarm is also
     * cleared when studying already reset the last card's reminderAt.
     */
    suspend fun dismissReminder(
        ctx: Context,
        db: Db,
        deckId: Long,
        cardIds: List<Long>,
        at: Long = 0L
    ) {
        if (cardIds.isEmpty() && at <= 0L) return
        try {
            val dao = db.dao()
            val currentAts = cardIds.mapNotNull { dao.card(it)?.reminderAt }.filter { it > 0 }
            val ats = (currentAts + listOf(at).filter { it > 0 }).distinct()
            if (cardIds.isNotEmpty()) dao.clearReminder(cardIds)
            for (t in ats) {
                if (dao.cardsWithReminderAt(deckId, t).isEmpty()) {
                    ReminderNotifications.cancel(ctx, deckId, t)
                    cancel(ctx, deckId, t)
                    unmarkPosted(ctx, deckId, t)
                }
            }
        } catch (e: Exception) { }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { AppSettings.init(context) } catch (e: Exception) { }
        if (!AppSettings.reminderEnabled) return
        val deckId = intent.getLongExtra(ReminderScheduler.EXTRA_DECK_ID, 0L)
        val at = intent.getLongExtra(ReminderScheduler.EXTRA_AT, 0L)
        if (deckId <= 0L || at <= 0L) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = Db.get(context)
                val dao = db.dao()
                val cards = dao.cardsWithReminderAt(deckId, at)
                if (cards.isNotEmpty()) {
                    val deckName = dao.deck(deckId)?.name ?: "Deck"
                    val ids = cards.map { it.id }
                    // Keep reminderAt so the in-app reminder stays active until
                    // the cards are studied or the reminder is dismissed.
                    ReminderNotifications.showReminder(context, deckId, deckName, at, ids)
                }
            } catch (e: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}

/** Restores reminder alarms after reboot or package update and posts overdue ones. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { AppSettings.init(context) } catch (e: Exception) { }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = Db.get(context)
                ReminderScheduler.rescheduleAll(context, db)
                ReminderScheduler.syncDueNotifications(context, db)
            } catch (e: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}

object ReminderNotifications {
    /** Stable notification/alarm ID for one reminder (deck + time). */
    fun notificationId(deckId: Long, at: Long): Int =
        (deckId.toString() + "_" + at).hashCode()

    /** Returns true only when the notification was actually posted (now or earlier). */
    @Synchronized
    fun showReminder(
        ctx: Context,
        deckId: Long,
        deckName: String,
        at: Long,
        cardIds: List<Long>
    ): Boolean {
        try {
            if (!AppSettings.reminderEnabled) return false
            if (!hasNotificationPermission(ctx)) return false
            if (cardIds.isEmpty()) return false
            if (ReminderScheduler.isPosted(ctx, deckId, at)) return true

            val tune = ReminderTunes.byKey(AppSettings.reminderSound)
            val vibration = AppSettings.reminderVibration
            val channelId = "revision_${tune.key}_${if (vibration) "v" else "nv"}"
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val soundUri = Uri.parse("android.resource://${ctx.packageName}/${tune.resId}")
            val pattern = longArrayOf(0, 400, 200, 400)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId, "Revision reminders", NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Reminders for wrong cards"
                    setShowBadge(true)
                    setSound(
                        soundUri,
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
                    )
                    enableVibration(vibration)
                    if (vibration) vibrationPattern = pattern
                }
                nm.createNotificationChannel(channel)
            }

            val intent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(ReminderScheduler.EXTRA_DECK_ID, deckId)
                putExtra(ReminderScheduler.EXTRA_AT, at)
                putExtra(ReminderScheduler.EXTRA_CARD_IDS, cardIds.toLongArray())
            }
            val id = notificationId(deckId, at)
            val pi = PendingIntent.getActivity(
                ctx, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val count = cardIds.size
            val builder = NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_stat_flashcards)
                .setContentTitle(
                    "Revise $count wrong card${if (count == 1) "" else "s"} from $deckName"
                )
                .setContentText("Tap to study these cards")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setNumber(count)
                .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
                .setContentIntent(pi)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                builder.setSound(soundUri)
                if (vibration) builder.setVibrate(pattern)
            }
            nm.notify(id, builder.build())
            ReminderScheduler.markPosted(ctx, deckId, at)
            return true
        } catch (e: Exception) {
            return false
        }
    }

    fun cancel(ctx: Context, deckId: Long, at: Long) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(notificationId(deckId, at))
        } catch (e: Exception) { }
    }
}
