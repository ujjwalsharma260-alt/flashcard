@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.flashcards.app.study

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import com.flashcards.app.Db
import com.flashcards.app.Screen
import com.flashcards.app.FaceView
import com.flashcards.app.InkView
import com.flashcards.app.ImageThumb
import com.flashcards.app.AudioPlayButton
import com.flashcards.app.Player
import com.flashcards.app.ReminderScheduler
import com.flashcards.app.ZoomDialog
import com.flashcards.app.audioFile
import com.flashcards.app.pickReminderDateTime
import com.flashcards.app.rememberNotificationPermission
import com.flashcards.app.toast
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

private val swipeEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
private val flipInEase = CubicBezierEasing(0.34f, 1.2f, 0.64f, 1f)
private val grayText = Color(0xFF8A8A92)
private val tickGreen = Color(0xFF4CAF50)
private val crossRed = Color(0xFFEF5350)

/** Plays a recording and suspends until it finishes; stops the player if cancelled. */
private suspend fun playRecording(ctx: Context, name: String) {
    if (!audioFile(ctx, name).exists()) return
    suspendCancellableCoroutine<Unit> { cont ->
        Player.play(ctx, name) {
            if (cont.isActive) cont.resume(Unit)
        }
        cont.invokeOnCancellation { Player.stop() }
    }
}

/**
 * New study screen using [StudyController].
 *
 * Migrates all features from the old ReviewScreen: card flip animations,
 * swipe gestures, progress indicator, settings dialog, speed/browse modes,
 * undo, bookmark/favorite toggle, resume dialog.
 */
@Composable
fun StudyScreen(
    db: Db,
    deckId: Long,
    mode: Int,
    resumeBehavior: ResumeBehavior = ResumeBehavior.Ask,
    openDeck: () -> Unit,
    back: () -> Unit,
    reminderIds: List<Long> = emptyList(),
    reminderAt: Long = 0L
) {
    val ctx = LocalContext.current
    val dens = LocalDensity.current
    val config = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val screenW = with(dens) { config.screenWidthDp.dp.toPx() }
    val screenH = with(dens) { config.screenHeightDp.dp.toPx() }
    val thr = with(dens) { 56.dp.toPx() }
    val anim = true
    val quick = mode == 5

    // Convert old mode int to StudyMode enum
    val studyMode = when (mode) {
        1 -> StudyMode.Bookmarked
        2 -> StudyMode.Favorites
        3 -> StudyMode.Weak
        4 -> StudyMode.MissedToday
        5 -> StudyMode.QuickRead
        6 -> StudyMode.Reminder
        else -> StudyMode.DueAndNew
    }

    val studyConfig = StudyConfig(
        deckId = deckId,
        mode = studyMode,
        ratingStyle = if (com.flashcards.app.AppSettings.ratingStyle == 0) RatingStyle.Swipe else RatingStyle.Buttons,
        flipStyle = when (com.flashcards.app.AppSettings.flipStyle) {
            0 -> FlipStyle.Fade
            1 -> FlipStyle.Flip3D
            else -> FlipStyle.None
        },
        cardTheme = when (com.flashcards.app.AppSettings.cardTheme) {
            1 -> CardTheme.GreenBoard
            2 -> CardTheme.Whiteboard
            3 -> CardTheme.Paper
            4 -> CardTheme.Lined
            else -> CardTheme.Black
        },
        resumeBehavior = resumeBehavior,
        reminderCardIds = reminderIds
    )

    val controller = remember { StudyModule.create(db, ctx) }
    val requestNotificationPermission = rememberNotificationPermission()
    var handle by remember { mutableStateOf<SessionHandle?>(null) }
    val state by (handle?.state ?: emptyFlow<SessionState>()).collectAsState(SessionState(card = null))

    // Start the session once the controller is ready.
    LaunchedEffect(studyConfig) {
        val h = controller.start(studyConfig)
        handle = h
    }

    val rot = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(state.card?.id, state.faceIndex) {
        when (studyConfig.flipStyle) {
            FlipStyle.Flip3D -> {
                val target = if (state.faceIndex % 2 == 1) 180f else 0f
                rot.animateTo(target, tween(if (anim) 250 else 0))
            }
            FlipStyle.Fade -> {
                coroutineScope {
                    launch { fade.animateTo(0f, tween(if (anim) 125 else 0)) }
                    delay(if (anim) 125 else 0)
                    launch { fade.animateTo(1f, tween(if (anim) 125 else 0)) }
                }
            }
            else -> { }
        }
    }
    DisposableEffect(Unit) { onDispose { Player.stop() } }
    DisposableEffect(state.card?.id, state.faceIndex) { onDispose { Player.stop() } }
    var setNo by remember { mutableStateOf(1) }
    var showSettings by remember { mutableStateOf(false) }
    var showCardMenu by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf<String?>(null) }
    var resumeAsk by remember { mutableStateOf<SessionState?>(null) }
    var rememberChoice by remember { mutableStateOf(false) }

    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSkipDialog by remember { mutableStateOf(false) }
    var showBrowseDialog by remember { mutableStateOf(false) }
    var skipText by remember { mutableStateOf("") }

    var speedActive by remember { mutableStateOf(false) }
    var speedMode by remember { mutableStateOf(0) }
    var speedSeconds by remember { mutableStateOf(10) }
    var speedRemaining by remember { mutableStateOf(0) }
    var speedCorrect by remember { mutableStateOf(0) }
    var speedWrong by remember { mutableStateOf(0) }

    var browseActive by remember { mutableStateOf(false) }
    var browseMode by remember { mutableStateOf(0) }
    var browseDelay by remember { mutableStateOf(6) }
    var browseRemaining by remember { mutableStateOf(0) }

    var scrollMode by remember { mutableStateOf(false) }
    LaunchedEffect(state.position, state.faceIndex) { scrollMode = false }
    BackHandler(enabled = scrollMode) { scrollMode = false }

    val offX = remember { Animatable(0f) }
    val offY = remember { Animatable(0f) }

    var iconType by remember { mutableStateOf(0) }
    var iconTrigger by remember { mutableStateOf(0) }
    val iconAlpha = remember { Animatable(0f) }
    val iconScale = remember { Animatable(0.5f) }

    LaunchedEffect(iconTrigger) {
        if (iconTrigger == 0) return@LaunchedEffect
        iconScale.snapTo(0.5f)
        iconAlpha.snapTo(0f)
        coroutineScope {
            launch { iconScale.animateTo(1f, tween(if (anim) 220 else 0, easing = flipInEase)) }
            launch { iconAlpha.animateTo(1f, tween(if (anim) 150 else 0)) }
        }
        delay(380L)
        coroutineScope {
            launch { iconAlpha.animateTo(0f, tween(if (anim) 180 else 0)) }
            launch { iconScale.animateTo(1.15f, tween(if (anim) 180 else 0)) }
        }
        iconType = 0
    }

    fun cardBgOf(t: CardTheme): Color = when (t) {
        CardTheme.GreenBoard -> Color(0xFF1E3D2A)
        CardTheme.Whiteboard -> Color(0xFFF4F4F4)
        CardTheme.Paper -> Color(0xFFF5EBD8)
        CardTheme.Lined -> Color(0xFFFCF6E3)
        else -> Color.Black
    }
    fun cardFgOf(t: CardTheme): Color = if (t == CardTheme.GreenBoard || t == CardTheme.Black) Color.White else Color(0xFF1A1A1A)

    val cardTheme = studyConfig.cardTheme
    val cardBg = cardBgOf(cardTheme)
    val cardFg = cardFgOf(cardTheme)
    val faceDark = cardTheme == CardTheme.GreenBoard || cardTheme == CardTheme.Black

    val card = state.card
    val cardId = card?.id
    val total = state.total
    val position = state.position

    // --- Lifecycle effects ---

    LaunchedEffect(state.position, state.isComplete) {
        if (state.isComplete) {
            // Session finished: clear resume state
            scope.launch { handle?.finish() }
        }
    }

    // Finishing a reminder study session clears its active reminder entry.
    LaunchedEffect(state.isComplete, studyMode) {
        if (studyMode == StudyMode.Reminder && state.isComplete && (reminderIds.isNotEmpty() || reminderAt > 0L)) {
            try {
                ReminderScheduler.dismissReminder(ctx, db, deckId, reminderIds, reminderAt)
            } catch (e: Exception) { }
        }
    }

    LaunchedEffect(speedActive) {
        if (!speedActive) return@LaunchedEffect
        speedRemaining = speedSeconds
        var remaining = speedSeconds
        while (remaining > 0) {
            delay(1000L)
            remaining -= 1
            speedRemaining = remaining
        }
    }

    LaunchedEffect(browseActive, state.card?.id, state.faceIndex, browseDelay, state.isComplete) {
        if (!browseActive || state.isComplete) return@LaunchedEffect
        val cd = state.card ?: return@LaunchedEffect
        browseRemaining = browseDelay
        var remaining = browseDelay
        while (remaining > 0 && browseActive) {
            delay(1000L)
            remaining -= 1
            browseRemaining = remaining
        }
        if (browseActive && remaining <= 0) {
            val step = browseStep(state.faceIndex, cd.studyFaces().size)
            if (step.nextCard) scope.launch { handle?.next() }
            else scope.launch { handle?.flip(cd.id) }
        }
    }

    LaunchedEffect(browseActive, state.card?.id, state.faceIndex) {
        if (!browseActive) return@LaunchedEffect
        val face = state.card?.studyFaces()?.getOrNull(state.faceIndex) ?: return@LaunchedEffect
        for (item in face.audioItems()) {
            playRecording(ctx, item.data)
        }
    }

    // --- Navigation helpers ---

    fun stopSpeedAndBrowse() {
        speedActive = false
        browseActive = false
    }

    fun finishSession() {
        stopSpeedAndBrowse()
        scope.launch { handle?.finish() }
        back()
    }

    fun restartSession() {
        stopSpeedAndBrowse()
        // NOTE: setNo is managed by the caller — "Next set" increments it,
        // "Read again" resets it to 1. Do NOT reset here.
        scope.launch {
            handle = controller.start(studyConfig)
        }
    }

    fun startNextSet() {
        stopSpeedAndBrowse()
        // After a set completes, progress is already saved. Continue keeps the
        // saved deck progress (and never triggers the "Start over" reset).
        val cfg = if (studyMode == StudyMode.DueAndNew) {
            studyConfig.copy(resumeBehavior = ResumeBehavior.Continue)
        } else studyConfig
        scope.launch {
            handle = controller.start(cfg)
        }
    }

    fun advanceFace() {
        val c = card ?: return
        scope.launch { handle?.flip(c.id) }
    }

    fun rateAndFly(dir: Int, rating: Rating, icon: Int) {
        scope.launch {
            if (cardId == null) return@launch
            val dur = 150 // faster fly-off
            val tx = if (dir == 2) -screenW else 0f
            val ty = when (dir) {
                0 -> -screenH
                1 -> screenH
                else -> 0f
            }
            // Show feedback icon instantly, start fly-off at the same time
            iconType = icon
            iconTrigger += 1
            coroutineScope {
                launch { offX.animateTo(tx, tween(dur, easing = swipeEase)) }
                launch { offY.animateTo(ty, tween(dur, easing = swipeEase)) }
                launch { fade.animateTo(0f, tween(dur)) }
            }
            // Wait just long enough for the fly-off to look complete, then advance
            delay(dur.toLong() + 50)
            handle?.rate(rating)
            offX.snapTo(0f)
            offY.snapTo(0f)
            fade.animateTo(1f, tween(100))
            iconType = 0
        }
    }

    fun navAnim(forward: Boolean) {
        scope.launch {
            // Snap card back to center first so the user sees it return
            offX.snapTo(0f)
            offY.snapTo(0f)
            fade.animateTo(1f, tween(100))
            // Then load the next/previous card
            if (forward) {
                scope.launch { handle?.next() }
            } else {
                scope.launch { handle?.previous() }
            }
        }
    }

    fun springBack() {
        scope.launch {
            coroutineScope {
                launch { offX.animateTo(0f, spring()) }
                launch { offY.animateTo(0f, spring()) }
            }
        }
    }

    fun release(dx: Float, dy: Float) {
        val cd = card
        val faceCount = cd?.studyFaces()?.size ?: 0
        val isLast = isLastFace(state.faceIndex, faceCount)
        val vertical = abs(dy) > abs(dx)

        if (speedActive || browseActive) {
            if (quick && abs(dy) <= abs(dx) && abs(dx) > thr) {
                if (!isLast) { springBack(); advanceFace() }
                else if (dx < 0) rateAndFly(2, Rating.Good, 0) else springBack()
            } else if (abs(dy) > abs(dx) && abs(dy) > thr) {
                if (!isLast) { springBack(); advanceFace() }
                else if (quick) {
                    if (dy < 0) rateAndFly(0, Rating.Good, 0) else { springBack(); scope.launch { handle?.previous() } }
                } else if (dy < 0) rateAndFly(0, Rating.Good, 2) else rateAndFly(1, Rating.Again, 3)
            } else {
                springBack()
            }
            return
        }

        val ratingSwipe = com.flashcards.app.AppSettings.ratingStyle == 0
        if ((ratingSwipe || quick) && vertical && abs(dy) > thr) {
            if (!isLast) { springBack(); advanceFace() }
            else if (quick) {
                if (dy < 0) rateAndFly(0, Rating.Good, 0) else { springBack(); scope.launch { handle?.previous() } }
            } else if (dy < 0) rateAndFly(0, Rating.Good, 2) else rateAndFly(1, Rating.Again, 3)
        } else if (!vertical && abs(dx) > thr) {
            if (dx > 0) {
                navAnim(false) // previous
            } else {
                if (quick) {
                    if (!isLast) { springBack(); advanceFace() } else rateAndFly(2, Rating.Good, 0)
                } else if (ratingSwipe) {
                    if (!isLast) { springBack(); advanceFace() } else rateAndFly(2, Rating.Good, 1)
                } else {
                    navAnim(true) // next
                }
            }
        } else {
            springBack()
        }
    }

    fun withCardTouch(
        base: Modifier = Modifier,
        onLongPress: (Offset) -> Unit = { scrollMode = true }
    ): Modifier = base
        .pointerInput(state.card?.id, state.position, state.faceIndex) {
            detectTapGestures(
                onTap = { scope.launch { handle?.flip(card?.id ?: 0L) } },
                onLongPress = { pos -> onLongPress(pos) }
            )
        }
        .pointerInput(state.card?.id, state.position, state.faceIndex) {
            var dx = 0f
            var dy = 0f
            var locked = 0
            detectDragGestures(
                onDragStart = { dx = offX.value; dy = offY.value; locked = 0 },
                onDrag = { change, amt ->
                    if (locked == 0) {
                        change.consume()
                        if (abs(amt.x) > 2f || abs(amt.y) > 2f) {
                            locked = if (abs(amt.x) > abs(amt.y)) 1 else 2
                        }
                    }
                    if (locked == 1) {
                        dx += amt.x
                        scope.launch { offX.snapTo(dx) }
                    } else if (locked == 2) {
                        dy += amt.y
                        scope.launch { offY.snapTo(dy) }
                    }
                },
                onDragEnd = { release(dx, dy) },
                onDragCancel = { springBack() }
            )
        }

    fun shuffleSet() {
        stopSpeedAndBrowse()
        scope.launch {
            val newConfig = studyConfig.copy(shuffle = !studyConfig.shuffle)
            val newHandle = controller.start(newConfig)
            handle = newHandle
        }
        toast(ctx, if (studyConfig.shuffle) "Shuffle off" else "Shuffle on")
    }

    fun startSpeedGame() {
        speedCorrect = 0
        speedWrong = 0
        speedRemaining = speedSeconds
        speedActive = true
        browseActive = false
    }

    fun startBrowseMode() {
        browseRemaining = browseDelay
        browseActive = true
        speedActive = false
    }

    fun toggleBookmark() {
        val c = card ?: return
        scope.launch { handle?.toggleBookmark(c.id) }
        toast(ctx, if (c.bookmarked) "Bookmark removed" else "Bookmarked")
    }

    fun toggleFavorite() {
        val c = card ?: return
        toast(ctx, if (c.fav == 1) "Favorite removed" else "Favorited")
    }

    fun setReminderFor(ids: List<Long>) {
        if (ids.isEmpty()) return
        pickReminderDateTime(ctx) { at ->
            requestNotificationPermission {
                scope.launch {
                    try {
                        ReminderScheduler.setReminder(ctx, db, deckId, ids, at)
                        toast(ctx, "Reminder set")
                    } catch (e: Exception) {
                        toast(ctx, "Could not set reminder")
                    }
                }
            }
        }
    }

    // ============================
    // UI layout
    // ============================

    val titleText = when (mode) {
        1 -> "Bookmarked"
        2 -> "Favorites"
        3 -> "Weak cards"
        4 -> "Missed today"
        5 -> "Quick read"
        6 -> "Revision reminder"
        else -> if (state.phase == SessionPhase.Review) "Review missed · ${state.position + 1} of ${max(state.total, 1)}" else ""
    }

    val totalNonZero = max(total, 1)
    val answeredShown = min(state.position + 1, totalNonZero)
    val pct = if (speedActive) 0 else 100

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            // ---- Top bar ----
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    stopSpeedAndBrowse()
                    back()
                }) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = grayText) }
                Text(
                    titleText,
                    color = grayText,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )
                IconButton(onClick = { showSettings = true }) { Text("⚙", color = grayText, fontSize = 24.sp) }
            }

            // ---- Progress bar ----
            LinearProgressIndicator(
                progress = (answeredShown.toFloat() / totalNonZero.toFloat()).coerceIn(0f, 1f),
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = Color(0xFF6E6E78),
                trackColor = Color.Transparent
            )

            // ---- Content ----
            when {
                handle == null || (card == null && total == 0 && !state.isComplete) -> Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) { Text("Loading...", color = grayText) }

                total == 0 -> Column(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        state.notice ?: "Nothing to study right now 🎉",
                        color = Color.White,
                        fontSize = if (state.notice != null) 18.sp else 22.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                    Spacer(Modifier.height(18.dp))
                    if (state.notice != null && !state.deckComplete) {
                        Button(onClick = { startNextSet() }) { Text("Next set") }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (!quick) {
                        Button(onClick = openDeck) { Text("Browse cards") }
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedButton(onClick = back) { Text("Back") }
                }

                state.isComplete -> {
                    Column(
                        Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (speedActive) {
                            Text("Speed game complete! 🎉", color = Color.White, fontSize = 24.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("Correct: $speedCorrect", color = tickGreen, fontSize = 22.sp)
                            Text("Wrong: $speedWrong", color = crossRed, fontSize = 22.sp)
                            Spacer(Modifier.height(20.dp))
                            Button(onClick = { stopSpeedAndBrowse() }) { Text("Finish") }
                        } else if (quick) {
                            Text("You read all $total cards 🎉", color = Color.White, fontSize = 24.sp)
                            Spacer(Modifier.height(20.dp))
                            Button(onClick = { setNo = 1; restartSession() }) { Text("Read again from card 1") }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = back) { Text("Finish") }
                        } else {
                            Text("Set ${state.setNumber} complete! 🎉", color = Color.White, fontSize = 24.sp)
                            Spacer(Modifier.height(8.dp))
                            Text("You studied $total cards.", color = grayText)
                            state.notice?.let { msg ->
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    msg,
                                    color = Color(0xFFD0D0D6),
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )
                            }
                            Spacer(Modifier.height(20.dp))
                            if (state.wrongCardIds.isNotEmpty()) {
                                OutlinedButton(onClick = { setReminderFor(state.wrongCardIds) }) {
                                    val n = state.wrongCardIds.size
                                    Text("⏰ Remind me to revise $n wrong card${if (n == 1) "" else "s"}")
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            if (!state.deckComplete) {
                                Button(onClick = { startNextSet() }) { Text("Next set") }
                                Spacer(Modifier.height(8.dp))
                            }
                            OutlinedButton(onClick = back) { Text("Finish") }
                        }
                    }
                }

                else -> {
                    val c = card
                    val faces = c?.studyFaces() ?: emptyList()
                    val faceCount = faces.size
                    val fi = if (faceCount == 0) 0 else state.faceIndex.coerceIn(0, faceCount - 1)
                    val isLast = isLastFace(fi, faceCount)
                    val currentFace = faces.getOrNull(fi)
                    val blocks = currentFace?.blocks() ?: emptyList()
                    val inkDefault = if (faceDark) Color.White else Color(0xFF1A1A1A)
                    val faceScroll = rememberScrollState()
                    val showBorder = com.flashcards.app.AppSettings.showBorder
                    val borderCol = if (cardTheme == CardTheme.GreenBoard || cardTheme == CardTheme.Black)
                        Color(0xFF2E2E34) else Color(0x33000000)
                    val cardCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
                    val faceKey = "${state.card?.id}-${state.position}-${state.faceIndex}"
                    val imageTargets = remember(faceKey) {
                        mutableMapOf<Int, Pair<LayoutCoordinates, String>>()
                    }

                    fun onCardLongPress(pos: Offset) {
                        val singleImage = blocks.singleOrNull()
                            ?.takeIf { it.kind == "IMAGE" }
                            ?.items?.firstOrNull()?.data
                        if (singleImage != null) {
                            zoom = singleImage
                            return
                        }
                        val cc = cardCoords[0]
                        if (cc != null && cc.isAttached) {
                            val origin = cc.positionInRoot()
                            for ((_, target) in imageTargets) {
                                val coords = target.first
                                if (!coords.isAttached) continue
                                val rel = coords.positionInRoot() - origin
                                if (pos.x >= rel.x && pos.x <= rel.x + coords.size.width &&
                                    pos.y >= rel.y && pos.y <= rel.y + coords.size.height
                                ) {
                                    zoom = target.second
                                    return
                                }
                            }
                        }
                        scrollMode = true
                    }

                    Box(
                        Modifier
                            .weight(1f).fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .graphicsLayer {
                                translationX = offX.value
                                translationY = offY.value
                                rotationZ = offX.value / 60f
                                val r = rot.value
                                rotationY = r
                                // When the card is past 90° the back face is toward the viewer,
                                // which mirrors the content. Counter-mirror so text reads correctly.
                                val sx = if (r > 90f && r < 270f) -1f else 1f
                                alpha = fade.value
                                cameraDistance = 12f * dens.density
                                scaleX = sx * (0.97f + 0.03f * fade.value)
                                scaleY = 0.97f + 0.03f * fade.value
                            }
                            .clip(RoundedCornerShape(28.dp))
                            .background(cardBg)
                            .then(if (showBorder) Modifier.border(1.5.dp, borderCol, RoundedCornerShape(28.dp)) else Modifier)
                            .onGloballyPositioned { cardCoords[0] = it }
                    ) {
                        if (!scrollMode && zoom == null) {
                            Box(
                                Modifier.matchParentSize().then(
                                    withCardTouch(onLongPress = { pos -> onCardLongPress(pos) })
                                )
                            )
                        }
                        // Lined paper background
                        if (cardTheme == CardTheme.Lined) {
                            Canvas(Modifier.matchParentSize()) {
                                val gap = 42.dp.toPx()
                                var y = gap.toFloat()
                                val lc = Color(0x222A2A2A)
                                while (y < size.height) {
                                    drawLine(lc, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.4f)
                                    y += gap
                                }
                            }
                        }
                        if (blocks.size == 1) {
                            val block = blocks[0]
                            when (block.kind) {
                                "TEXT" -> {
                                    Box(Modifier.fillMaxSize()) {
                                        FaceView(
                                            block.items.map { it.type to it.data },
                                            faceDark,
                                            scrollable = scrollMode,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        if (!scrollMode && zoom == null) Box(Modifier.matchParentSize().then(withCardTouch()))
                                    }
                                }
                                "INK" -> {
                                    val item = block.items[0]
                                    Box(
                                        Modifier.fillMaxSize().then(if (!scrollMode && zoom == null) withCardTouch() else Modifier),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        InkView(
                                            item.data,
                                            Modifier.fillMaxSize().padding(8.dp),
                                            placeholder = false,
                                            fit = true,
                                            color = inkDefault
                                        )
                                    }
                                }
                                "IMAGE" -> {
                                    val item = block.items[0]
                                    ImageThumb(
                                        item.data,
                                        Modifier.fillMaxSize().padding(6.dp),
                                        maxSide = 1400
                                    )
                                }
                                "AUDIO" -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        AudioPlayButton(block.items[0].data)
                                    }
                                }
                                else -> {
                                    Text(
                                        missingMediaLabel(block.kind) ?: block.items.firstOrNull()?.data.orEmpty(),
                                        color = cardFg,
                                        fontSize = 16.sp
                                    )
                                }
                            }
                        } else if (blocks.size > 1) {
                            Box(Modifier.fillMaxSize()) {
                            Column(
                                Modifier.fillMaxSize()
                                    .then(if (scrollMode) Modifier.verticalScroll(faceScroll) else Modifier)
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                blocks.forEachIndexed { blockIndex, block ->
                                    when (block.kind) {
                                        "TEXT" -> {
                                            val lines = block.items.sumOf { item ->
                                                item.data.split("\n").sumOf { seg -> max(1, (seg.length + 33) / 34) }
                                            }
                                            val h = (lines * 28 + 24).coerceIn(120, 1400).dp
                                            Box(Modifier.fillMaxWidth().height(h)) {
                                                FaceView(
                                                    block.items.map { it.type to it.data },
                                                    faceDark,
                                                    scrollable = false,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                if (!scrollMode && zoom == null) Box(Modifier.matchParentSize().then(withCardTouch()))
                                            }
                                        }
                                        "INK" -> {
                                            val item = block.items[0]
                                            Box(
                                                Modifier.fillMaxWidth().height(220.dp)
                                                    .then(if (!scrollMode && zoom == null) withCardTouch() else Modifier),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                InkView(item.data, Modifier.fillMaxSize(), fit = true, color = inkDefault)
                                            }
                                        }
                                        "IMAGE" -> {
                                            val item = block.items[0]
                                            ImageThumb(
                                                item.data,
                                                Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 80.dp, max = 240.dp)
                                                    .onGloballyPositioned { coords ->
                                                        imageTargets[blockIndex] = coords to item.data
                                                    }
                                            )
                                        }
                                        "AUDIO" -> AudioPlayButton(block.items[0].data)
                                        else -> Text(
                                            missingMediaLabel(block.kind) ?: "",
                                            color = cardFg,
                                            fontSize = 16.sp
                                        )
                                    }
                                }
                            }
                            if (scrollMode) {
                                Box(
                                    Modifier.matchParentSize().pointerInput(faceScroll) {
                                        detectDragGestures { change, amt ->
                                            change.consume()
                                            scope.launch { faceScroll.scrollBy(-amt.y) }
                                        }
                                    }
                                )
                            }
                            }
                        }
                        // Swipe tint
                        Box(Modifier.matchParentSize().drawBehind {
                            val up = -offY.value
                            val left = -offX.value
                            val down = offY.value
                            val gAmt = (maxOf(up, left) / thr).coerceIn(0f, 1f) * 0.25f
                            val rAmt = (maxOf(down, 0f) / thr).coerceIn(0f, 1f) * 0.25f
                            if (gAmt > 0f) drawRect(Color(0xFF4CAF50).copy(alpha = gAmt), size = size)
                            if (rAmt > 0f) drawRect(Color(0xFFEF5350).copy(alpha = rAmt), size = size)
                        })
                        if (scrollMode) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(10.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(cardFg.copy(alpha = 0.15f))
                                    .clickable { scrollMode = false }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) { Text("Done", color = cardFg, fontSize = 14.sp) }
                        }
                    }

                    if (!isLast && faceCount > 1) {
                        Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.Center) {
                            OutlinedButton(
                                onClick = { scope.launch { handle?.flip(c?.id ?: 0L) } },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("Show next face · Face ${fi + 1} of $faceCount", fontSize = 13.sp)
                            }
                        }
                    }

                    // Bottom info row
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Column(
                            Modifier.align(Alignment.CenterStart).clickable { toggleBookmark() }.padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "🔖",
                                fontSize = 22.sp,
                                modifier = Modifier.alpha(if (c?.bookmarked == true) 1f else 0.4f)
                            )
                            Text("$answeredShown of $totalNonZero", color = Color(0xFFD0D0D6), fontSize = 14.sp)
                        }
                        Column(
                            Modifier.align(Alignment.Center).clickable { showCardMenu = true }.padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(width = 34.dp, height = 24.dp).border(2.dp, grayText, RoundedCornerShape(5.dp))
                            )
                        }
                        if (!quick) {
                            Column(
                                Modifier.align(Alignment.CenterEnd).padding(6.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                Text("Correct: $pct%", color = Color(0xFFD0D0D6), fontSize = 14.sp)
                            }
                        }
                    }

                    // Rating buttons (buttons style, last face)
                    if (com.flashcards.app.AppSettings.ratingStyle == 1 && isLast) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (quick) {
                                OutlinedButton(onClick = { scope.launch { handle?.previous() } }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) { Text("‹ Previous") }
                                Button(onClick = { scope.launch { handle?.rate(Rating.Good) } }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) { Text("Next ›") }
                            } else {
                                listOf("Again", "Hard", "Good", "Easy").forEachIndexed { i, l ->
                                    Button(
                                        onClick = {
                                            when (i) {
                                                0 -> rateAndFly(1, Rating.Again, 3)
                                                1 -> rateAndFly(1, Rating.Hard, 3)
                                                2 -> rateAndFly(2, Rating.Good, 1)
                                                else -> rateAndFly(0, Rating.Easy, 2)
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(2.dp)
                                    ) { Text(l) }
                                }
                            }
                        }
                    }

                    // Speed / browse indicators
                    if (speedActive) {
                        LinearProgressIndicator(
                            progress = speedRemaining.toFloat() / max(speedSeconds, 1).toFloat(),
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                            color = tickGreen,
                            trackColor = Color(0xFF333333)
                        )
                        Text("${speedRemaining}s", color = grayText, fontSize = 12.sp)
                    }
                    if (browseActive) {
                        LinearProgressIndicator(
                            progress = browseRemaining.toFloat() / max(browseDelay, 1).toFloat(),
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                            color = Color(0xFF64B5F6),
                            trackColor = Color(0xFF333333)
                        )
                        Text("${browseRemaining}s", color = grayText, fontSize = 12.sp)
                    }
                }
            }
        }

        // Icon overlay (tick/cross after rating)
        if (iconType != 0) {
            Box(
                Modifier.align(Alignment.Center).graphicsLayer {
                    alpha = iconAlpha.value
                    scaleX = iconScale.value
                    scaleY = iconScale.value
                }
            ) {
                Text(
                    text = when (iconType) {
                        1 -> "✓"
                        2 -> "✓✓"
                        else -> "✗"
                    },
                    color = if (iconType == 3) crossRed else tickGreen,
                    fontSize = 34.sp
                )
            }
        }

        // Hint overlay
        if (card != null && total > 0 && !state.isComplete && !com.flashcards.app.AppSettings.hintSeen) {
            Box(
                Modifier.fillMaxSize().background(Color(0xE8000000)).clickable { },
                contentAlignment = Alignment.Center
            ) {
                Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("How to study", color = Color.White, fontSize = 26.sp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Tap the card to turn it.\n\n⬆  Swipe UP: Good  ✓\n⬅  Swipe LEFT: Good  ✓\n⬇  Swipe DOWN: Again  ✗\n➡  Swipe RIGHT: go back\n\n" +
                            "Long text? Hold your finger on the text, then scroll. Tap Done when finished.\n" +
                            "Picture? Long press the picture to zoom it. Tap and swipe on pictures work like the rest of the card.\n\n" +
                            "On a card with several faces, swipe up or left only turns it until you reach the last face.",
                        color = Color(0xFFD8D8DE), fontSize = 17.sp, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(22.dp))
                    Button(onClick = { com.flashcards.app.AppSettings.hintSeen = true; com.flashcards.app.AppSettings.save(ctx) }) { Text("Got it") }
                }
            }
        }

        zoom?.let { ZoomDialog(it) { zoom = null } }

        // Card options dialog
        if (showCardMenu) {
            AlertDialog(
                onDismissRequest = { showCardMenu = false },
                title = { Text("Card options") },
                text = {
                    Column {
                        if (!quick) {
                            TextButton(onClick = { showCardMenu = false; showSpeedDialog = true }) {
                                Text("⏱  Speed game", fontSize = 18.sp)
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        TextButton(onClick = { showCardMenu = false; shuffleSet() }) {
                            Text("🔀  Shuffle cards", fontSize = 18.sp)
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { showCardMenu = false; skipText = ""; showSkipDialog = true }) {
                            Text("↪  Skip to card", fontSize = 18.sp)
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { showCardMenu = false; showBrowseDialog = true }) {
                            Text("🎧  Browse mode", fontSize = 18.sp)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showCardMenu = false }) { Text("Cancel") } }
            )
        }

        // Speed game dialog
        if (showSpeedDialog) {
            AlertDialog(
                onDismissRequest = { showSpeedDialog = false },
                title = { Text("Speed game") },
                text = {
                    Column {
                        Text("Order:", color = grayText, fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Random", "From start", "Serial").forEachIndexed { i, l ->
                                FilterChip(selected = speedMode == i, onClick = { speedMode = i }, label = { Text(l) })
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("Seconds per card:", color = grayText, fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(5, 10, 15, 20, 30).forEach { s ->
                                FilterChip(selected = speedSeconds == s, onClick = { speedSeconds = s }, label = { Text("${s}s") })
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSpeedDialog = false; startSpeedGame() }) { Text("Start") }
                },
                dismissButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Cancel") } }
            )
        }

        // Skip to card dialog
        if (showSkipDialog) {
            AlertDialog(
                onDismissRequest = { showSkipDialog = false; skipText = "" },
                title = { Text("Skip to card") },
                text = {
                    Column {
                        Text("Enter a card number (1 to $totalNonZero)", color = grayText, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = skipText,
                            onValueChange = { v -> skipText = v.filter { it.isDigit() }.take(6) },
                            singleLine = true,
                            label = { Text("Card number") },
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val n = skipText.toIntOrNull()
                        if (n != null && n in 1..totalNonZero) {
                            scope.launch { handle?.skipTo(n - 1) }
                        }
                        showSkipDialog = false
                        skipText = ""
                    }) { Text("Go") }
                },
                dismissButton = { TextButton(onClick = { showSkipDialog = false; skipText = "" }) { Text("Cancel") } }
            )
        }

        // Browse mode dialog
        if (showBrowseDialog) {
            AlertDialog(
                onDismissRequest = { showBrowseDialog = false },
                title = { Text("Browse mode") },
                text = {
                    Column {
                        Text("Order:", color = grayText, fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Random", "From start", "Serial").forEachIndexed { i, l ->
                                FilterChip(selected = browseMode == i, onClick = { browseMode = i }, label = { Text(l) })
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("Seconds per phase (question / answer):", color = grayText, fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(3, 5, 8, 12, 20).forEach { s ->
                                FilterChip(selected = browseDelay == s, onClick = { browseDelay = s }, label = { Text("${s}s") })
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Cards will auto-reveal the answer and auto-advance. Any audio on each face will play automatically.", color = grayText, fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showBrowseDialog = false; startBrowseMode() }) { Text("Start") }
                },
                dismissButton = { TextButton(onClick = { showBrowseDialog = false }) { Text("Cancel") } }
            )
        }

        // Settings dialog
        if (showSettings) {
            Dialog(
                onDismissRequest = { showSettings = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.padding(12.dp).fillMaxWidth().fillMaxHeight(0.9f)
                ) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Settings", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            IconButton(onClick = { showSettings = false }) {
                                Icon(Icons.Default.Close, contentDescription = "Close")
                            }
                        }
                        Column(
                            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)
                        ) {
                            com.flashcards.app.SettingsContent()
                            Spacer(Modifier.height(20.dp))
                        }
                    }
                }
            }
        }
    }
}

