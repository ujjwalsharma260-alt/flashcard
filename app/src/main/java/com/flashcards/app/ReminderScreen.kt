@file:OptIn(ExperimentalMaterial3Api::class)

package com.flashcards.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * In-app Reminders screen: reminders due now come first, then upcoming ones.
 * Tapping any reminder opens its cards right away; Dismiss clears the
 * reminder, its notification and the launcher icon dot.
 */
@Composable
fun RemindersScreen(
    db: Db,
    back: () -> Unit,
    onStudy: (Long, List<Long>, Long) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf<List<ReminderGroup>>(emptyList()) }
    var refresh by remember { mutableStateOf(0) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val requestNotificationPermission = rememberNotificationPermission()

    LaunchedEffect(refresh) {
        while (true) {
            try { ReminderScheduler.syncDueNotifications(ctx, db) } catch (e: Exception) { }
            groups = loadReminderGroups(db)
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(15_000L)
        }
    }

    val due = groups.filter { it.at <= now }
    val upcoming = groups.filter { it.at > now }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reminders") },
                navigationIcon = { BackIcon(back) }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            if (!hasNotificationPermission(ctx)) {
                AppCard(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Notifications are blocked", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Reminders still appear here inside the app, but they cannot show in the pull-down notification shade or the app icon dot. Allow notifications in Android Settings → Apps → Flashcards → Notifications.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                requestNotificationPermission { refresh += 1 }
                            }) { Text("Allow notifications") }
                            OutlinedButton(onClick = { openAppNotificationSettings(ctx) }) {
                                Text("Open settings")
                            }
                        }
                    }
                }
            }

            if (groups.isEmpty()) {
                Text(
                    "No reminders yet. Set a reminder on wrong cards and they will appear here, so you can open them even if you missed the notification.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            }

            if (due.isNotEmpty()) {
                Text(
                    "Due now",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                )
                due.forEach { g ->
                    ReminderRow(
                        g = g,
                        due = true,
                        onStudy = { onStudy(g.deckId, g.cardIds, g.at) },
                        onDismiss = {
                            scope.launch {
                                ReminderScheduler.dismissReminder(ctx, db, g.deckId, g.cardIds, g.at)
                                refresh += 1
                            }
                        }
                    )
                }
            }

            if (upcoming.isNotEmpty()) {
                Text(
                    "Upcoming",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)
                )
                upcoming.forEach { g ->
                    ReminderRow(
                        g = g,
                        due = false,
                        onStudy = { onStudy(g.deckId, g.cardIds, g.at) },
                        onDismiss = {
                            scope.launch {
                                ReminderScheduler.dismissReminder(ctx, db, g.deckId, g.cardIds, g.at)
                                refresh += 1
                            }
                        }
                    )
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun ReminderRow(
    g: ReminderGroup,
    due: Boolean,
    onStudy: () -> Unit,
    onDismiss: () -> Unit
) {
    AppCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                Modifier.weight(1f).clickable { onStudy() }
            ) {
                Text(
                    "${if (due) "⏰" else "🔔"} ${g.deckName}",
                    style = MaterialTheme.typography.titleMedium
                )
                val n = g.cardIds.size
                Text(
                    "$n wrong card${if (n == 1) "" else "s"} · " +
                        if (due) "Due now" else formatReminderTime(g.at),
                    style = MaterialTheme.typography.bodySmall
                )
                if (due) {
                    Text(
                        "Set for ${formatReminderTime(g.at)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "Tap to study these cards now",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}
