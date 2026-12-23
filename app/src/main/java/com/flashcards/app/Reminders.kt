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
data class ReminderTarget(val deckId: Long, val cardIds: List<Long>)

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

    fun schedule(ctx: Context, deckId: Long, at: Long) {
        if (at <= System.currentTimeMillis()) return
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(ctx, ReminderReceiver::class.java).apply {
                action = ACTION_REMIND
                putExtra(EXTRA_DECK_ID, deckId)
                putExtra(EXTRA_AT, at)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pi = PendingIntent.getBroadcast(ctx, (deckId.toString() + "_" + at).hashCode(), intent, flags)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (e: Exception) {
            try {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val intent = Intent(ctx, ReminderReceiver::class.java).apply {
                    action = ACTION_REMIND
                    putExtra(EXTRA_DECK_ID, deckId)
                    putExtra(EXTRA_AT, at)
                }
                val pi = PendingIntent.getBroadcast(
                    ctx, (deckId.toString() + "_" + at).hashCode(), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (e2: Exception) { }
        }
    }

    suspend fun setReminder(ctx: Context, db: Db, deckId: Long, cardIds: List<Long>, at: Long) {
        if (cardIds.isEmpty()) return
        db.dao().setReminder(cardIds, at)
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
                    ReminderNotifications.showReminder(context, deckId, deckName, ids)
                    dao.clearReminder(ids)
                }
            } catch (e: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}

object ReminderNotifications {
    fun showReminder(ctx: Context, deckId: Long, deckName: String, cardIds: List<Long>) {
        try {
            if (!AppSettings.reminderEnabled) return
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) return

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
                putExtra(ReminderScheduler.EXTRA_CARD_IDS, cardIds.toLongArray())
            }
            val pi = PendingIntent.getActivity(
                ctx, deckId.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val count = cardIds.size
            val builder = NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(
                    "Revise $count wrong card${if (count == 1) "" else "s"} from $deckName"
                )
                .setContentText("Tap to study these cards")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(pi)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                builder.setSound(soundUri)
                if (vibration) builder.setVibrate(pattern)
            }
            nm.notify((deckId.toString() + channelId).hashCode(), builder.build())
        } catch (e: Exception) { }
    }
}
