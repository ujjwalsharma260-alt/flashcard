# StudyController Port Design

**Goal**: Merge `Review.kt` (session state machine, ~800 lines) + `Session.kt` (study set builder, ~50 lines) into a single `StudyController` module with **1–3 entry points**, maximizing leverage per entry point.

---

## 1. Interface

### 1.1 Public Types

```kotlin
// Entry configuration — pure data, no behavior
data class StudyConfig(
    val deckId: Long,
    val mode: StudyMode = StudyMode.DueAndNew,      // 0=Due+New, 1=Bookmarked, 2=Favorites, 3=Weak, 4=MissedToday, 5=QuickRead
    val sessionSize: Int = 20,                       // 0 = all
    val newPerDay: Int = 20,                         // 0 = unlimited
    val retryMissed: Boolean = true,                 // repeat missed in same set
    val carryOver: Boolean = true,                   // recycle missed into next sets
    val carryPercent: Int = 25,                      // % of set reserved for recycled cards
    val streakBonus: Boolean = true,                 // streak multiplier on interval
    val streakN: Int = 3,                            // correct-in-a-row threshold
    val streakMult: Double = 1.5,                    // interval multiplier when streak hits
    val weakThreshold: Int = 3,                      // streak < N → "weak" (for mode=3)
    val resumeBehavior: ResumeBehavior = ResumeBehavior.Ask,  // Ask | Continue | Fresh
    val ratingStyle: RatingStyle = RatingStyle.Swipe,         // Swipe | Buttons
    val flipStyle: FlipStyle = FlipStyle.Flip3D,    // Flip3D | Fade | None
    val cardTheme: CardTheme = CardTheme.Black,      // Black | GreenBoard | Whiteboard | Paper | Lined
    val showBorder: Boolean = true,
    val speedSeconds: Int? = null,                   // non-null → speed game
    val browseDelay: Int? = null,                    // non-null → browse mode
    val shuffle: Boolean = false,
    val startAt: Int = 0,                            // card index to start at (for skip-to)
)

// One-line mode enum for callers
enum class StudyMode { DueAndNew, Bookmarked, Favorites, Weak, MissedToday, QuickRead }
enum class ResumeBehavior { Ask, Continue, Fresh }
enum class RatingStyle { Swipe, Buttons }
enum class FlipStyle { Flip3D, Fade, None }
enum class CardTheme { Black, GreenBoard, Whiteboard, Paper, Lined }

// Read-only snapshot for UI binding
data class StudySnapshot(
    val card: CardView?,                 // null = no current card (loading/empty/finished)
    val progress: StudyProgress,
    val stats: StudyStats,
    val isFinished: Boolean,
    val canUndo: Boolean,
    val canGoNext: Boolean,
    val canGoPrev: Boolean,
)

data class CardView(
    val id: Long,
    val faces: List<List<FaceItem>>,     // face → items (text, latex, image, audio, ink)
    val currentFace: Int,
    val isLastFace: Boolean,
    val bookmarked: Boolean,
    val favorite: Boolean,
)

data class FaceItem(
    val type: String,        // "TEXT" | "LATEX" | "IMAGE" | "AUDIO" | "INK"
    val data: String,
)

data class StudyProgress(
    val current: Int,        // 1-based index of current card in set
    val total: Int,          // total cards in this set
    val answered: Int,       // cards answered at least once
    val remaining: Int,      // total - answered
)

data class StudyStats(
    val correct: Int,
    val wrong: Int,
    val streak: Int,
    val accuracyPct: Int,    // 0-100
    val missedIds: Set<Long>,// cards answered wrong at least once
)

// Actions the caller can invoke
interface SessionHandle {
    // State observation (cold flow, emits on every change)
    val snapshot: StateFlow<StudySnapshot>

    // Core answering
    fun answer(rating: Rating)           // 0=Again, 1=Hard, 2=Good, 3=Easy
    fun flip()                           // advance to next face (or stay on last)
    fun goNext()                         // navigate to next unanswered card
    fun goPrev()                         // navigate to previous card (keeps rating)
    fun undo()                           // undo last answer or navigation
    fun skipTo(index: Int)               // 1-based, clamps to valid range

    // Session lifecycle
    fun finish()                         // mark set complete, persist resume for next set
    fun abandon()                        // discard progress, clear resume

    // Card actions
    fun toggleBookmark()
    fun toggleFavorite()

    // Mode switches (speed/browse)
    fun enterSpeedGame(seconds: Int, order: SpeedOrder = SpeedOrder.Random)
    fun enterBrowseMode(seconds: Int, order: BrowseOrder = BrowseOrder.Random)
    fun exitSpecialModes()

    // Settings that can change mid-session
    fun setRatingStyle(style: RatingStyle)
    fun setFlipStyle(style: FlipStyle)

    // Shuffle current set
    fun shuffle()
}

enum class Rating { Again, Hard, Good, Easy }
enum class SpeedOrder { Random, FromStart, Serial }
enum class BrowseOrder { Random, FromStart, Serial }

// Preview for "how many cards would this config give me?" — no side effects
data class StudyPreview(
    val cardCount: Int,
    val dueCount: Int,
    val newCount: Int,
    val weakCount: Int,
    val missedTodayCount: Int,
    val bookmarkedCount: Int,
    val favoritesCount: Int,
)

// Main entry point — the only thing callers import
interface StudyController {
    /** Start a new or resumed study session. Returns a handle that drives the session. */
    fun start(config: StudyConfig): SessionHandle

    /** Preview card counts without starting a session. Pure query, no side effects. */
    fun preview(config: StudyConfig): StudyPreview

    /** Delete all resume data for a deck (used by "Forget remembered resume choices"). */
    fun clearResume(deckId: Long)
}
```

### 1.2 Invariants & Ordering

| Invariant | Enforced By |
|-----------|-------------|
| `answer()` only on current card; ignored if `isFinished` | `SessionHandle` |
| `flip()` advances face; on last face, does nothing (caller must `answer()`) | `SessionHandle` |
| `goNext()` skips answered cards; wraps only in QuickRead | `SessionHandle` |
| `undo()` depth ≤ 200 (last 200 actions) | `SessionHandle` |
| `retryMissed=true` → wrong cards append to set end (unless suspended) | `StudyController.start()` |
| `carryOver=true` → next `start()` includes recycled weak cards | `StudyController.start()` |
| `streakBonus` applies only on `Good`/`Easy` in Review state | `Scheduler` (hidden) |
| Leech detection: 8+ lapses → `suspended=1`, tag `#leech` added | `Scheduler` (hidden) |
| Resume persisted after every mutation; cleared on `finish()`/`abandon()` | `SessionHandle` |

### 1.3 Error Modes

| Situation | Behavior |
|-----------|----------|
| Deck has 0 eligible cards | `start()` returns handle with `isFinished=true`, `card=null`, `progress.total=0` |
| Card deleted mid-session | Skipped automatically; `goNext()` advances |
| DB write fails (disk full, etc.) | Exception propagated; snapshot unchanged; caller shows toast |
| `answer()` called on finished session | No-op |
| `undo()` with empty history | No-op |
| Invalid `skipTo` index | Clamped to `[1, total]` |

---

## 2. Usage Example (App.kt)

```kotlin
// AppRoot.kt — only 3 lines to launch a study session
@Composable
fun AppRoot(db: Db, studyController: StudyController, ...) {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    // ...
    val cur = stack.last()
    holder.SaveableStateProvider(keyOf(stack.lastIndex, cur)) {
        when (cur) {
            is Screen.Review -> ReviewScreen(
                controller = studyController,
                config = StudyConfig(deckId = cur.deckId, mode = cur.mode),
                onExit = { pop() },
                onOpenDeck = { pop(); stack.add(Screen.DeckS(cur.deckId)) }
            )
            // ...
        }
    }
}

// ReviewScreen.kt — thin Compose binding, ~150 lines (was ~800)
@Composable
fun ReviewScreen(
    controller: StudyController,
    config: StudyConfig,
    onExit: () -> Unit,
    onOpenDeck: () -> Unit,
) {
    val handle = remember { controller.start(config) }
    val snapshot by handle.snapshot.collectAsStateWithLifecycle()

    // Back handling
    BackHandler(enabled = !snapshot.isFinished) { onExit() }

    // Render
    when {
        snapshot.card == null && !snapshot.isFinished -> LoadingSpinner()
        snapshot.card == null && snapshot.isFinished -> FinishedScreen(
            stats = snapshot.stats,
            missedIds = snapshot.stats.missedIds,
            onRedoMissed = { 
                handle.abandon()
                // Re-launch with missed-only config
            },
            onNextSet = { /* increment setNo, re-start */ },
            onFinish = { handle.finish(); onExit() },
        )
        else -> CardView(
            card = snapshot.card!!,
            progress = snapshot.progress,
            stats = snapshot.stats,
            canUndo = snapshot.canUndo,
            canGoNext = snapshot.canGoNext,
            canGoPrev = snapshot.canGoPrev,
            onAnswer = { rating -> handle.answer(rating) },
            onFlip = { handle.flip() },
            onGoNext = { handle.goNext() },
            onGoPrev = { handle.goPrev() },
            onUndo = { handle.undo() },
            onSkipTo = { handle.skipTo(it) },
            onToggleBookmark = { handle.toggleBookmark() },
            onToggleFavorite = { handle.toggleFavorite() },
            onSpeedGame = { sec, order -> handle.enterSpeedGame(sec, order) },
            onBrowseMode = { sec, order -> handle.enterBrowseMode(sec, order) },
            onExitSpecial = { handle.exitSpecialModes() },
            onShuffle = { handle.shuffle() },
            ratingStyle = config.ratingStyle,
            flipStyle = config.flipStyle,
            cardTheme = config.cardTheme,
            showBorder = config.showBorder,
        )
    }
}

// SettingsScreen.kt — passes settings into config
@Composable
fun SettingsScreen(...) {
    // ...
    Section("How you answer") {
        Choices(listOf("Swipe" to RatingStyle.Swipe, "Buttons" to RatingStyle.Buttons), AppSettings.ratingStyle) {
            AppSettings.ratingStyle = it; AppSettings.save(ctx)
        }
    }
    // ...
}
```

**Caller knows**: `StudyConfig`, `StudySnapshot`, `SessionHandle`  
**Caller does NOT know**: Scheduler, DAO, Room, SharedPreferences, gesture logic, animation logic, undo stack, leech detection, carry-over math, streak math.

---

## 3. What the Implementation Hides (The Seam)

| Hidden Module | What It Encapsulates | Why It's Deep |
|---------------|---------------------|---------------|
| **StudySetBuilder** | `Session.build()` logic: due queue + new queue + carry-over weak sampling + mode filters (bookmarked/fav/weak/missed) + quick-read all-ids | Policy: *which cards, in what order*. Changes when scheduling policy changes. |
| **Scheduler (SM-2)** | `Scheduler.next()`, `statsOnly()`, leech detection, streak bonus, ease bounds, day-aligned due dates | Pure computation. Extracted from `Data.kt`. Zero I/O. |
| **SessionStateMachine** | All mutable state: `order`, `answered`, `pos`, `face`, `missed`, `correct/wrong`, `streak`, `history` (undo), `setNo`, `speedActive`, `browseActive`, `quick` | Mechanism: *how the session evolves*. 300+ lines of state transitions. |
| **GestureInterpreter** | Drag → direction → rating/navigation mapping, threshold logic, `ratingStyle` (swipe vs buttons), `quick` mode shortcuts | UI policy. Changes when UX changes. |
| **AnimationEngine** | `rot`, `fade`, `offX`, `offY`, `iconAlpha`, `iconScale`, spring/tween params, `flipStyle` dispatch | Pure visual mechanism. No domain logic. |
| **ResumeStore** | SharedPreferences JSON serialization, `choice` (Ask/Continue/Fresh), per-deck-per-mode keys | Local-substitutable persistence. |
| **CardCache** | `cache: Map<Long, Pair<Flashcard, List<List<Item>>>>`, pre-fetch window (current + 3 ahead), `gone` tracking | Locality optimization. Hides DAO shape. |
| **MediaPlayerBridge** | `Player.play()`, `Player.stop()`, audio auto-play in browse mode | True external (MediaStore). Hidden behind `CardView.audioItems`. |

**Seam boundary**: `StudyController` interface.  
**Implementation package**: `com.flashcards.app.study` (new module).

---

## 4. Dependency Strategy & Adapters

```
┌─────────────────────────────────────────────────────────────────┐
│                      App Module (Compose UI)                    │
│  ReviewScreen, SettingsScreen, AppRoot                          │
│  Depends on: StudyController (interface only)                   │
└─────────────────────────────┬───────────────────────────────────┘
                              │ implements
┌─────────────────────────────▼───────────────────────────────────┐
│                  StudyControllerImpl                            │
│  ┌─────────────┐ ┌─────────────┐ ┌─────────────┐ ┌───────────┐ │
│  │StudySetBuilder│ │Scheduler   │ │SessionState │ │ResumeStore│ │
│  │              │ │(SM-2)      │ │Machine      │ │           │ │
│  └──────┬──────┘ └──────┬──────┘ └──────┬──────┘ └─────┬────┘ │
│         │               │               │             │      │
│         ▼               ▼               ▼             ▼      │
│  ┌─────────────────────────────────────────────────────────┐  │
│  │                    Adapters (seam)                       │  │
│  │  DaoAdapter ← AppDao (Room)                              │  │
│  │  PrefsAdapter ← SharedPreferences (resume, settings)     │  │
│  │  MediaAdapter ← MediaStore / FileSystem (images/audio)   │  │
│  │  KolbAdapter ← KolbStore (SharedPreferences)             │  │
│  └─────────────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────────────┘
```

### Adapter Contracts

```kotlin
// Local-substitutable: in-memory fake for tests
interface CardDao {
    suspend fun dueQueue(deckId: Long, now: Long): List<Long>
    suspend fun newQueue(deckId: Long, limit: Int): List<Long>
    suspend fun allIdsInOrder(deckId: Long): List<Long>
    suspend fun bookmarkedIds(deckId: Long, limit: Int): List<Long>
    suspend fun favoriteIds(deckId: Long, limit: Int): List<Long>
    suspend fun weakIds(deckId: Long, streakThreshold: Int, limit: Int): List<Long>
    suspend fun missedIds(deckId: Long, since: Long, limit: Int): List<Long>
    suspend fun newToday(deckId: Long, since: Long): Int
    suspend fun card(id: Long): Flashcard?
    suspend fun items(cardId: Long): List<Item>
    suspend fun updateCard(card: Flashcard)
    suspend fun log(review: ReviewLog): Long
    suspend fun deleteLog(id: Long)
    fun studyCounts(deckId: Long, streakThreshold: Int, since: Long): Flow<StudyCounts>
}

// Local-substitutable: SharedPreferences → in-memory Map for tests
interface ResumeDao {
    fun save(deckId: Long, mode: Int, session: SavedSession)
    fun load(deckId: Long, mode: Int): SavedSession?
    fun clear(deckId: Long, mode: Int)
    fun getChoice(deckId: Long): Int
    fun setChoice(deckId: Long, choice: Int)
    fun forgetAllChoices()
}

// True external: Android MediaStore / FileSystem
interface MediaDao {
    suspend fun loadImage(name: String): Bitmap?
    suspend fun loadAudio(name: String): Uri?
    suspend fun saveImage(uri: Uri): String?  // returns stored filename
    suspend fun saveAudio(uri: Uri): String?
    suspend fun delete(name: String)
}

// Local-substitutable: KolbStore → in-memory for tests
interface KolbDao {
    suspend fun getWeakCardIds(deckId: Long, threshold: Int, limit: Int): List<Long>
}
```

**Production wiring** (App.kt / Hilt / manual):

```kotlin
class StudyControllerImpl @Inject constructor(
    private val cardDao: CardDao,           // RoomDaoAdapter(db.dao())
    private val resumeDao: ResumeDao,       // SharedPrefsResumeDao(ctx)
    private val mediaDao: MediaDao,         // MediaStoreAdapter(ctx)
    private val kolbDao: KolbDao,           // KolbStoreAdapter(ctx)
    private val clock: Clock = Clock.System,// for now()
    private val scheduler: Scheduler = Scheduler, // pure object
) : StudyController { ... }
```

**Test wiring**:

```kotlin
val controller = StudyControllerImpl(
    cardDao = FakeCardDao(cards = testCards),
    resumeDao = FakeResumeDao(),
    mediaDao = FakeMediaDao(),
    kolbDao = FakeKolbDao(),
    clock = TestClock(fixed = 1_000_000_000_000L),
)
// Deterministic, fast, no Android deps
```

---

## 5. Trade-offs: Leverage Analysis

| Area | Leverage | Why |
|------|----------|-----|
| **StudyConfig → SessionHandle** | **Very High** | Single entry point drives entire session. Callers (UI, tests, future CLI/Widget) get full control via 1 object. |
| **StudyPreview** | **High** | Enables "Study (20 cards)" button badges, deck list counts, settings previews — all without side effects. |
| **Scheduler (SM-2) extracted** | **High** | Pure function, 100% testable, reusable for Anki import, stats export, simulation. |
| **StudySetBuilder extracted** | **High** | Policy isolated. Can swap to FSRS, add "cram mode", "exam mode" without touching UI. |
| **SessionStateMachine** | **Medium** | Complex but localized. Undo, carry-over, speed/browse modes all in one place. Hard to split further without leaking state. |
| **GestureInterpreter** | **Medium** | Coupled to `RatingStyle` setting. Could be a separate `InputPolicy` interface if we add keyboard/gamepad. |
| **AnimationEngine** | **Low** | Purely visual. No domain leverage. Kept inside impl to avoid leaking `Animatable` to interface. |
| **ResumeStore** | **Low** | Thin wrapper over SharedPreferences. Exists only for test substitutability. |
| **CardCache** | **Low** | Performance optimization. Hidden; callers see `CardView` snapshots. |

### Where Leverage Is Thin

1. **AnimationEngine** — 150 lines of Compose `Animatable` choreography. No reuse outside this session. Could be deleted if UI rewrites to Canvas/Skia.
2. **MediaDao** — Only used for `IMAGE`/`AUDIO`/`INK` items on cards. If media moves to cloud, adapter changes but interface doesn't.
3. **KolbDao** — Only used for `mode=Weak` (streak < N). KOLBS is a separate feature; coupling is via one query.

### Where Leverage Is High (Keep These Stable)

1. **StudyConfig / StudySnapshot / SessionHandle** — Public contract. Changes here ripple to all callers.
2. **Scheduler.next()** — Algorithm changes = scheduling changes. Test heavily.
3. **StudySetBuilder.build()** — Policy changes = what users study. Test with property-based tests.

---

## 6. Migration Path

| Step | Action |
|------|--------|
| 1 | Create `study/` package with interfaces (`StudyController`, `SessionHandle`, `CardDao`, `ResumeDao`, `MediaDao`, `KolbDao`, `Scheduler`) |
| 2 | Extract `Scheduler` object from `Data.kt` → `study/Scheduler.kt` (no changes) |
| 3 | Extract `StudySetBuilder` from `Session.kt` → `study/StudySetBuilder.kt` |
| 4 | Write `StudyControllerImpl` with `SessionStateMachine`, `GestureInterpreter`, `AnimationEngine`, `CardCache`, `ResumeStore` as private classes |
| 5 | Implement adapters: `RoomCardDao`, `SharedPrefsResumeDao`, `MediaStoreMediaDao`, `KolbStoreKolbDao` |
| 6 | Update `AppRoot` to provide `StudyControllerImpl` (manual DI or Hilt) |
| 7 | Rewrite `ReviewScreen` to use `controller.start(config)` + `snapshot` binding (~150 lines) |
| 8 | Delete `Review.kt`, `Session.kt`, `Resume` object from `Review.kt` |
| 9 | Add unit tests for `StudyControllerImpl` with fakes (session flow, carry-over, leech, streak, undo) |

---

## 7. Summary

| Metric | Before | After |
|--------|--------|-------|
| Entry points (public) | `ReviewScreen` (composable), `Session.build()` (function) | `StudyController.start()`, `StudyController.preview()`, `StudyController.clearResume()` |
| Lines in UI layer | ~950 (Review.kt + Session.kt) | ~150 (ReviewScreen) + ~50 (config mapping) |
| Testable units | 0 (UI + DB + prefs + scheduler tangled) | 5+ (Scheduler, StudySetBuilder, SessionStateMachine, ResumeStore, MediaDao) |
| Dependency depth | UI → Room → Scheduler → SharedPrefs → MediaStore | UI → **StudyController interface** → Adapters → (Room / Prefs / MediaStore) |
| Leverage per entry point | Low (composable couples everything) | **High** (config → handle → full session control) |

**The seam**: `StudyController` interface.  
**The leverage**: One `start(config)` call replaces 950 lines of Compose state machine with a testable, substitutable, policy-driven session engine.