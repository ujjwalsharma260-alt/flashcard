package com.flashcards.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Ask for notification permission when a reminder is being set so the
 * reminder can actually appear in the pull-down notification shade.
 *
 * Runs [action] whether permission is granted or denied (the reminder still
 * lives in the in-app Reminders screen), and shows a toast when it is blocked.
 */
@Composable
fun rememberNotificationPermission(): (() -> Unit) -> Unit {
    val ctx = LocalContext.current
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingAction
        pendingAction = null
        if (!granted) {
            toast(
                ctx,
                "Notifications are blocked for Flashcards. Open Android Settings → Apps → Flashcards → Notifications to allow them."
            )
        }
        action?.invoke()
    }
    return { action ->
        if (hasNotificationPermission(ctx)) {
            action()
        } else {
            pendingAction = action
            try {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } catch (e: Exception) {
                pendingAction = null
                action()
            }
        }
    }
}

/** Open this app's Android notification settings page. */
fun openAppNotificationSettings(ctx: Context) {
    try {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.parse("package:${ctx.packageName}"))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    } catch (e: Exception) {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(android.net.Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e2: Exception) { }
    }
}
