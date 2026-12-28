# AI Context — Flashcard app

This file is the **session context** for any AI agent working on the Flashcard app repo.
Read it first. It summarizes what was built, how to build/release the APK through GitHub
(CI) without installing anything locally, and how the codebase is organized.

## 1. Project overview (in one paragraph)

Flashcard app: an Android study app written in Kotlin + Jetpack Compose with Room persistence.
Users study decks in set-driven mode: a fixed-size set of cards per round, wrong cards are
reviewed in a separate between-set review round, wrong cards re-enter sets at the back with
configurable spacing/clearing, and reminders notify users to study specific cards. Cards can be
imported/exported as ZIP packages with media, and study pictures support long-press-to-zoom.

## 2. How to build the APK through GitHub (no local install)

**Do NOT install the Android SDK, Android Studio, or anything else on the local machine.**
The local laptop has JDK 21 + Gradle 8.10.2 but no Android SDK, so `gradle test`/`assembleDebug`
fail locally with `SDK location not found`. CI is the build and test runner.

### The CI pipeline (`.github/workflows/build.yml`)

Triggered on every `push` to `main` and on `workflow_dispatch`. It runs on `ubuntu-latest`:

1. `actions/checkout@v4` — clones the repo.
2. `make_ai_bundle.sh` — builds `AI_FULL_CONTEXT.md` from `AI_CONTEXT.md` + all source.
3. `actions/setup-java@v4` — Temurin JDK 17.
4. `gradle/actions/setup-gradle@v3` — Gradle 8.7, caches dependencies.
5. `gradle test --no-daemon` — runs unit tests (retries once on failure).
6. `gradle assembleDebug --no-daemon` — builds the **debug APK**.
7. `gradle assembleRelease --no-daemon` — builds the release APK (`continue-on-error: true`).
8. `actions/upload-artifact@v4` — uploads:
   - `flashcards-apk`: all `app/build/outputs/apk/*/*.apk` (debug + release)
   - `ai-context`: `AI_FULL_CONTEXT.md` (always)
   - `test-output-log`: `test-output.log` (on failure)

### How to get the APK

1. Commit and push your changes to `main` (or fork and push to your branch).
2. Go to the GitHub repo → **Actions** → **Build APK** → latest run.
3. Download the **flashcards-apk** artifact (contains the `.apk` files).
4. On failure, download **test-output-log** and check `::error` annotations.

### Local verification (no Android SDK)

You can still sanity-check the pure-Kotlin study engine locally with `kotlinc` (already cached
in `C:\Users\HP\AppData\Local\Temp\opencode\kotlinc\kotlinc\bin\kotlinc.bat`) plus the stub test
harness under `C:\Users\HP\AppData\Local\Temp\opencode\ktstub`. Do **not** add files there to the
repo; they are scratch only. The real test command is `gradle test`, which runs in CI.

## 3. Architecture & module map

All production code lives under `app/src/main/java/com/flashcards/app/`.

### Study module (`.../study/`)

| File | Role |
|------|------|
| `SessionHandle.kt` | Remote handle interface + `SessionState` + `SessionPhase` (Set / Review) |
| `StudyController.kt` | Controller port interface + `StudySnapshot` |
| `StudyControllerImpl.kt` | Production implementation: set-driven review phase, first-attempt tracking, streak/spacing/clear logic, persistence |
| `StudySetBuilder.kt` | Study set builder interface |
| `StudySetBuilderImpl.kt` | Production builder: new cards first, wrong cards at back, cap, longest-waiting first, carry-over |
| `StudyConfig.kt` | Session configuration + `StudyMode`/`ResumeBehavior` enums |
| `StudySettings.kt` | App-wide study settings: `wrongCardCap`, `wrongCardSpacing`, `reviewMissed`, parser/describer |
| `StudyScreen.kt` | Compose study screen UI |
| `CardDao.kt` | Card persistence interface + `Card` domain model |
| `Scheduler.kt` | SM-2 scheduler interface + `Rating`/`ScheduledCard` |
| `StudyProgress.kt` | Persisted deck/session progress (JSON) |
| `StudyModule.kt` | Dependency wiring, `StudySettings` extraction |

### Study module Room adapter (`.../study/adapter/`)

- `CardDaoImpl.kt` — Room-backed `CardDao`
- `StudyProgressDaoImpl.kt` — persists review state (`DeckProgress` JSON fields)
- `ResumeDaoImpl.kt`, `MediaDaoImpl.kt`, `KolbDaoImpl.kt`, `ClockImpl.kt`

### App shell (`.../app/`)

| File | Role |
|------|------|
| `App.kt` | Compose app, `Screen` routes incl. `Screen.Reminder`/`Screen.Reminders`, threads reminder `at` |
| `Browse.kt` | deck options menu, study entry points, Home bell/banner/reminder actions, passes `at` |
| `ReminderScreen.kt` | Reminders screen: Due now then Upcoming; tapping opens cards immediately |
| `Reminders.kt` | `ReminderTarget` with `at`; posted-marker tracking; `dismissReminder` with explicit `at`; `syncDueNotifications`; boot receiver; app-owned icon; badge config |
| `NotificationPermission.kt` | runtime notification permission request when setting a reminder |
| `MainActivity.kt` | notification intent handling, `EXTRA_AT`, resume sync via `syncDueNotifications` |
| `Data.kt` | Room `AppDao` queries incl. `allReminderCards()` |
| `Settings.kt` | settings UI + persistence: spacing text field, wrong-card cap (All/1–10), review toggle, carry-over toggle |
| `Help.kt` | help sections for between-set review, wrong cards at back/cap, spacing, reminders |
| `Resume.kt` | `SavedSession`, `Resume` object, load/save/clear |
| `Backup.kt`, `CardPackage.kt`, `CardPackageStore.kt`, `PackageImportScreen.kt`, `ImportScreen.kt` | ZIP backup and card-package import/export with media |
| `Search.kt`, `Bulk.kt`, `Draft.kt`, `Ink.kt`, `Audio.kt`, `Media.kt`, `Tsv.kt`, `Csv.kt`, `kolb.kt`, `FaceView.kt`, `Theme.kt` | supporting features |

### Test fakes (`.../study/fake/`)

`FakeCardDao`, `FakeResumeDao`, `FakeScheduler`, `FakeClock`, `FakeProgressDao`, `FakeMediaDao`,
`FakeKolbDao`, `FakeStudySetBuilder` (real builder with fakes), `StubStudySetBuilder` (fixed ids).

### Test files (`.../study/`)

- `SetDrivenStudyTest.kt` — review round, first-attempt-only checks, retry Good no-check/reset, slash spacing/clearing, cap/overflow, review resume/persistence
- `StudySetBuilderTest.kt` — builder: new-first/wrong-back/cap/carry-over
- `WrongCardSpacingTest.kt` — spacing parser tests
- `StudyControllerTest.kt` — controller unit tests (position, resume, bookmark, rate, flip, preview)
- `FacesTest.kt`, `CardPackageTest.kt`

### Build files

- `build.gradle.kts` — root plugins (AGP 8.5.2, Kotlin 1.9.24, KSP 1.9.24-1.0.20)
- `app/build.gradle.kts` — app config: compileSdk 34, minSdk 26, targetSdk 34, Compose, Room, KSP, test deps (JUnit 4.13.2, kotlin-test, coroutines-test 1.8.0)
- `settings.gradle.kts` — repositories + `:app` module
- `gradle.properties` — memory capped for 8 GB laptop (`-Xmx1024m`, daemon off, parallel off, workers=1)
- `app/src/main/AndroidManifest.xml` — boot receiver + permissions for reminders
- `app/src/main/res/drawable/ic_stat_flashcards.xml` — app-owned notification small icon

## 4. Key features implemented (committed)

Commit `6f1c2c7` "Add between-set review, wrong-card spacing, and in-app reminders" (plus earlier
`b317afc` ZIP import/export and `c061c32` long-press zoom).

### Between-set review
- A set finishes at its configured card count (e.g. 10-card set stays 10).
- After the set's first pass, an automatic **Review missed · n** round reviews only the cards
  answered `Again` in that set.
- `Again` repeats the card within the review until `Good`; only first-attempt `Good` in set or
  review counts as a correct check; retry `Good` adds no check and resets consecutive count to 0.
- Wrong card leaves the pool only after configured consecutive first-attempt correct checks
  (default 4 = number of spacing waits + 1); any miss resets count and card re-enters review.
- Zero misses → go directly to `Set complete` with **Next set** button.

### Wrong-card spacing & cap
- Replaced old percentage share (10%/25%/40%) and clear-checks dropdown with **Wrong-card spacing**
  (slash-separated waits, default `0/0/0`; 1–4 waits, values 0–99; invalid/empty → `0/0/0`)
  and **Wrong cards at end of set** (`All` default, or max 1–10).
- Unintroduced cards fill first; longest-waiting wrong cards first at the back; overflow waits;
  set size fixed.
- `0/0/0` clears after 4 consecutive checks; `1/2/4` waits 1/2/4 sets after checks 1/2/3,
  check 4 clears.
- `Bring missed cards back in later sets` ON/OFF kept; OFF delays wrong cards until new cards exhausted.

### Reminders (in-app + notification)
- Manual date/time reminders kept.
- Due reminder → system notification in shade + persistent Home reminder banner until studied/dismissed + launcher dot/badge while active.
- Reminders screen: **Due now** then **Upcoming**; tapping opens cards immediately (upcoming can be opened early).
- In-app entry stays until all cards finished or **Dismiss** tapped; backing out after opening leaves it.
- Swiping system notification removes launcher dot but keeps in-app entry; dismissing in-app cancels notification/dot too.
- Hardened: request permission when setting reminder; don't clear saved card reminder if posting failed; restore alarms after reboot; app-owned small icon `ic_stat_flashcards`; enable badges explicitly; posted-state marker `reminder_state` key `posted_<deckId>_<at>` prevents re-posting after swipe; cleared on dismissal/new reminder.

## 5. Navigation hints for agents

`AGENTS.md` (root) is the sparse navigation pointer — keep it sparse, update only file locations.
`GLOSSARY.md` holds canonical study vocabulary (between-set review, wrong pool, correct check,
spacing, clearing, deck complete, reminder, card package, backup).
`Help.kt` documents the user-facing feature sections.

If you need to touch the study engine, start with `StudyControllerImpl.kt` + `StudySetBuilderImpl.kt`.
If you need reminders, start with `Reminders.kt` + `ReminderScreen.kt` + `MainActivity.kt` + `App.kt`.

## 6. Git workflow (what was done)

1. Stage only intentional changes (exclude untracked `notes/` and `test.txt`).
2. `git commit -F <temp-message-file>` (avoids Windows cmd quoting issues).
3. `git push` to trigger CI → builds APK + runs tests → artifacts available in Actions.

Untracked `notes/` and `test.txt` must never be committed or deleted.

## 7. Constraints to remember

- **No Android SDK locally** → CI builds/tests; local `gradle` commands fail.
- **8 GB RAM laptop** → gradle.properties memory caps; don't raise heap/parallelism.
- **Kotlin 1.9.24**, **AGP 8.5.2**, **JDK 17** for `compileOptions`/`jvmTarget`.
- **minSdk 26** → reminder APIs used must be compatible (notification channels, boot receiver).
- Tests are JUnit 4 + kotlin-test + coroutines-test 1.8.0; run via `gradle test` in CI only.
