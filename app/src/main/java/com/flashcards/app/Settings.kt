@file:OptIn(ExperimentalMaterial3Api::class)

package com.flashcards.app

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

object AppSettings {
    // legacy fields kept for compatibility with older code paths
    var theme by mutableStateOf(0)

    // new appearance system
    var base by mutableStateOf(0)        // 0 Dark, 1 Light
    var style by mutableStateOf(0)       // 0 Plain, 1 Colorful, 2 Liquid, 3 Clay, 4 Neumorph
    var intensity by mutableStateOf(70)  // 0..100
    var accent by mutableStateOf(0L)     // 0L = auto; else ARGB

    var sessionSize by mutableStateOf(20)
    var newPerDay by mutableStateOf(20)
    var reviewMissed by mutableStateOf(true)
    var carryOver by mutableStateOf(true)
    /** Max wrong cards at the back of a later set; 0 = All. */
    var wrongCardCap by mutableStateOf(0)
    var streakBonus by mutableStateOf(true)
    var streakN by mutableStateOf(3)
    var streakMult by mutableStateOf(1.5f)
    /** Slash-separated sets to skip after each correct check, e.g. 0/0/0. */
    var wrongCardSpacing by mutableStateOf("0/0/0")
    var reminderEnabled by mutableStateOf(true)
    var reminderSound by mutableStateOf("chime")
    var reminderVibration by mutableStateOf(true)
    var flipStyle by mutableStateOf(1)
    var ratingStyle by mutableStateOf(0)
    var showBorder by mutableStateOf(true)
    var cardTheme by mutableStateOf(0)
    var hintSeen by mutableStateOf(false)
    private var loaded = false

    fun init(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = ctx.getSharedPreferences("settings", 0)
        theme = ctx.getSharedPreferences("p", 0).getInt("theme", 0)
        base = p.getInt("base", 0)
        style = p.getInt("style", 0)
        intensity = p.getInt("intensity", 70)
        accent = p.getLong("accent", 0L)
        sessionSize = p.getInt("sessionSize", 20)
        newPerDay = p.getInt("newPerDay", 20)
        reviewMissed = p.getBoolean("reviewMissed", p.getBoolean("retryMissed", true))
        carryOver = p.getBoolean("carryOver", true)
        wrongCardCap = p.getInt("wrongCardCap", 0).coerceAtLeast(0)
        streakBonus = p.getBoolean("streakBonus", true)
        streakN = p.getInt("streakN", 3)
        streakMult = p.getFloat("streakMult", 1.5f)
        wrongCardSpacing = p.getString("wrongCardSpacing", "0/0/0") ?: "0/0/0"
        reminderEnabled = p.getBoolean("reminderEnabled", true)
        reminderSound = p.getString("reminderSound", "chime") ?: "chime"
        reminderVibration = p.getBoolean("reminderVibration", true)
        flipStyle = p.getInt("flipStyle", 1)
        ratingStyle = p.getInt("ratingStyle", 0)
        showBorder = p.getBoolean("showBorder", true)
        cardTheme = p.getInt("cardTheme", 0)
        hintSeen = p.getBoolean("hintSeen", false)
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences("settings", 0).edit()
            .putInt("base", base).putInt("style", style)
            .putInt("intensity", intensity).putLong("accent", accent)
            .putInt("sessionSize", sessionSize).putBoolean("reviewMissed", reviewMissed)
            .putInt("newPerDay", newPerDay)
            .putBoolean("carryOver", carryOver).putInt("wrongCardCap", wrongCardCap)
            .putBoolean("streakBonus", streakBonus).putInt("streakN", streakN)
            .putFloat("streakMult", streakMult)
            .putString("wrongCardSpacing", wrongCardSpacing)
            .putBoolean("reminderEnabled", reminderEnabled)
            .putString("reminderSound", reminderSound)
            .putBoolean("reminderVibration", reminderVibration)
            .putInt("flipStyle", flipStyle)
            .putInt("ratingStyle", ratingStyle).putBoolean("showBorder", showBorder)
            .putInt("cardTheme", cardTheme)
            .putBoolean("hintSeen", hintSeen).apply()
    }

    fun reset() {
        base = 0; style = 0; intensity = 70; accent = 0L
        sessionSize = 20; newPerDay = 20; reviewMissed = true; carryOver = true; wrongCardCap = 0
        streakBonus = true; streakN = 3; streakMult = 1.5f; wrongCardSpacing = "0/0/0"
        reminderEnabled = true; reminderSound = "chime"; reminderVibration = true
        flipStyle = 1; ratingStyle = 0; showBorder = true
        cardTheme = 0
    }
}

@Composable
private fun Section(title: String, desc: String, content: @Composable ColumnScope.() -> Unit) {
    AppCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(desc, style = MaterialTheme.typography.bodyMedium)
            content()
        }
    }
}

@Composable
private fun <T> Choices(options: List<Pair<String, T>>, current: T, onPick: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (label, v) -> FilterChip(selected = current == v, onClick = { onPick(v) }, label = { Text(label) }) }
    }
}

@Composable
private fun OnOff(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(10.dp))
        Text(if (checked) "On" else "Off")
    }
}

@Composable
fun SettingsContent() {
    val ctx = LocalContext.current
    val s = AppSettings
    fun changed(block: () -> Unit) { block(); AppSettings.save(ctx) }

    Column {
        Section(
            "Base",
            "Dark puts everything on a deep background. Light uses a bright background. This affects every screen."
        ) {
            Choices(baseNames.mapIndexed { i, n -> n to i }, s.base) { v -> changed { s.base = v } }
        }

        Section(
            "Style",
            "Plain: flat, calm surfaces — the cleanest option.\n" +
                "Colorful: each deck tile gets its own vivid gradient, and the background has soft glowing blobs.\n" +
                "Liquid: frosted glass panels over a soft blurred background — modern and calm.\n" +
                "Clay: soft pastel panels, very round corners and a gentle 3D edge — playful and tactile. Works on every Android version.\n" +
                "Neumorph: soft grey-blue buttons that look pressed out of the page. Best with the Light base; the Dark base gives a soft charcoal version. Works on every Android version."
        ) {
            Choices(styleNames.mapIndexed { i, n -> n to i }, s.style) { v -> changed { s.style = v } }
            Text(
                "Engine: tokens v4 — active theme: " + themeSpec(s.base, s.style, s.intensity, s.accent).name,
                style = MaterialTheme.typography.labelSmall
            )
        }

        Section(
            "Intensity",
            "How strong the colours, glow, and transparency are. 30% is subtle, 70% is balanced, 100% is vivid."
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = s.intensity.toFloat(),
                    onValueChange = { v -> changed { s.intensity = v.toInt() } },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                Text("${s.intensity}%")
            }
        }

        Section(
            "Accent colour",
            "The tint used for buttons, the highlight in the title, and (when a deck has no colour of its own) deck tiles. Auto picks a soft purple."
        ) {
            Choices(accentPalette.map { it.first to it.second }, s.accent) { v -> changed { s.accent = v } }
        }

        Section(
            "Card background",
            "How the study card looks while you are answering. Black and Green board show light text; the others show dark text."
        ) {
            Choices(
                listOf(
                    "Black" to 0,
                    "Green board" to 1,
                    "Whiteboard" to 2,
                    "Paper" to 3,
                    "Lined" to 4
                ),
                s.cardTheme
            ) { v -> changed { s.cardTheme = v } }
        }

        Section(
            "Cards per study set",
            "How many cards you study before a short break screen."
        ) {
            Choices(listOf("10" to 10, "20" to 20, "30" to 30, "50" to 50, "All" to 0), s.sessionSize) { v -> changed { s.sessionSize = v } }
        }

        Section(
            "How you answer",
            "Swipe: UP = Good (single tick), LEFT = Good too, DOWN = Again (cross), RIGHT = go back one card.\n" +
                "Buttons: four buttons appear on the last face: Again, Hard, Good, Easy."
        ) {
            Choices(listOf("Swipe" to 0, "Buttons" to 1), s.ratingStyle) { v -> changed { s.ratingStyle = v } }
        }

        Section(
            "Review missed cards between sets",
            "ON: after you finish a set, the cards you got wrong come back in a separate review round until you answer them Good. The set itself always stays at its card count. OFF: missed cards only return in later sets."
        ) { OnOff(s.reviewMissed) { v -> changed { s.reviewMissed = v } } }

        Section(
            "Bring missed cards back in later sets",
            "ON: cards you got wrong appear at the back of later sets after the new cards. OFF: wrong cards wait until all new cards have been introduced, then sets contain only wrong cards."
        ) {
            OnOff(s.carryOver) { v -> changed { s.carryOver = v } }
            if (s.carryOver) {
                Text("Wrong cards at end of set (new cards always come first):")
                Choices(listOf("All" to 0) + (1..10).map { it.toString() to it }, s.wrongCardCap) { v -> changed { s.wrongCardCap = v } }
                Text(
                    if (s.wrongCardCap == 0) "All eligible wrong cards take the back slots, up to the set size. Overflow waits for the next set."
                    else "At most ${s.wrongCardCap} wrong card${if (s.wrongCardCap == 1) "" else "s"} at the back; longest-waiting first, the rest wait for the next set.",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        Section(
            "Wrong-card spacing",
            "How many sets a wrong card sits out after each correct check, written with slashes (1–4 numbers, 0–99). Default 0/0/0 means it appears in the next 4 consecutive sets and clears on the 4th correct check in a row. Example: 1/2/4 waits 1 set, then 2 sets, then 4 sets and clears on check 4. Empty or invalid input falls back to 0/0/0. Any miss resets the count. Only Good on the first attempt in a set or review counts."
        ) {
            OutlinedTextField(
                value = s.wrongCardSpacing,
                onValueChange = { v ->
                    val cleaned = v.filter { it.isDigit() || it == '/' }.take(16)
                    changed { s.wrongCardSpacing = cleaned }
                },
                label = { Text("Spacing (e.g. 0/0/0 or 1/2/4)") },
                singleLine = true,
                shape = fieldShape(),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().neumorphField()
            )
            Text(
                "Current: ${s.wrongCardSpacing.ifBlank { "0/0/0" }} — " +
                    com.flashcards.app.study.describeWrongCardSpacing(s.wrongCardSpacing),
                style = MaterialTheme.typography.labelSmall
            )
        }

        Section(
            "Reminders & notification sound",
            "Reminders alert you at the date and time you set on wrong cards. The sound is built into the app and works the same on every phone."
        ) {
            Text("Master switch")
            OnOff(s.reminderEnabled) { v -> changed { s.reminderEnabled = v } }
            Text("Reminder sound")
            Choices(ReminderTunes.all.map { it.label to it.key }, s.reminderSound) { v ->
                changed { s.reminderSound = v }
                playReminderTunePreview(ctx, v)
            }
            OutlinedButton(onClick = { playReminderTunePreview(ctx, s.reminderSound) }) { Text("▶ Preview sound") }
            Text("Vibration")
            OnOff(s.reminderVibration) { v -> changed { s.reminderVibration = v } }
        }

        Section(
            "Card turn animation",
            "3D flip turns the card like a real card. Smooth fade is lighter. None changes faces instantly."
        ) {
            Choices(listOf("3D flip" to 1, "Smooth fade" to 0, "None" to 2), s.flipStyle) { v -> changed { s.flipStyle = v } }
        }

        Section("Card border", "Shows a thin rounded outline around the study card.") {
            OnOff(s.showBorder) { v -> changed { s.showBorder = v } }
        }

        Section("Other", "Reset helpers.") {
            OutlinedButton(onClick = { changed { s.hintSeen = false } }) { Text("Show the swipe hint again") }
            OutlinedButton(onClick = { Resume.forgetChoices(ctx) }) { Text("Forget remembered resume choices") }
            OutlinedButton(onClick = { changed { s.reset() } }) { Text("Reset all settings") }
        }
    }
}

@Composable
fun SettingsScreen(back: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackIcon(back) }) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 14.dp).verticalScroll(rememberScrollState())) {
            SettingsContent()
            Spacer(Modifier.height(30.dp))
        }
    }
}
