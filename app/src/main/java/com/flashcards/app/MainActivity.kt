package com.flashcards.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val reminderTarget = mutableStateOf<ReminderTarget?>(null)

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                val db = Db.get(this)
                CoroutineScope(Dispatchers.IO).launch {
                    ReminderScheduler.syncDueNotifications(this@MainActivity, db)
                }
            }
        }

    @Suppress("DEPRECATION")
    private fun requestHighRefreshRate() {
        try {
            val d = windowManager.defaultDisplay
            val cur = d.mode
            val best = d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate }
            if (best != null) {
                val lp = window.attributes
                lp.preferredDisplayModeId = best.modeId
                window.attributes = lp
            }
        } catch (e: Exception) { }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val deckId = intent.getLongExtra(ReminderScheduler.EXTRA_DECK_ID, 0L)
        val ids = intent.getLongArrayExtra(ReminderScheduler.EXTRA_CARD_IDS)?.toList().orEmpty()
        if (deckId > 0L && ids.isNotEmpty()) {
            val at = intent.getLongExtra(ReminderScheduler.EXTRA_AT, 0L)
            reminderTarget.value = ReminderTarget(deckId, ids, at)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        try {
            val db = Db.get(this)
            CoroutineScope(Dispatchers.IO).launch {
                ReminderScheduler.syncDueNotifications(this@MainActivity, db)
            }
        } catch (e: Exception) { }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppSettings.init(this)
        handleIntent(intent)
        requestHighRefreshRate()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            try { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) } catch (e: Exception) { }
        }
        val db = Db.get(this)
        CoroutineScope(Dispatchers.IO).launch {
            ReminderScheduler.rescheduleAll(this@MainActivity, db)
            ReminderScheduler.syncDueNotifications(this@MainActivity, db)
        }
        setContent {
            val base = AppSettings.base
            val style = AppSettings.style
            val intensity = AppSettings.intensity
            val accent = AppSettings.accent
            val dark = base == 0
            val spec = remember(base, style, intensity, accent) { themeSpec(base, style, intensity, accent) }
            CompositionLocalProvider(LocalTheme provides spec) {
                MaterialTheme(colorScheme = spec.scheme, shapes = spec.shapes) {
                    Surface(Modifier.fillMaxSize()) {
                        AppRoot(
                            db, dark, 0,
                            reminderTarget = reminderTarget.value,
                            onReminderConsumed = { reminderTarget.value = null }
                        ) { /* legacy onTheme unused */ }
                    }
                }
            }
        }
    }
}
