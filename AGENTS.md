# Flashcard app — navigation pointers

This file is intentionally sparse. It exists only to help agents find
the right files quickly. It does not contain coding standards or rules.

## Study module (production)

`app/src/main/java/com/flashcards/app/study/`

- `SessionHandle.kt` — remote handle interface + SessionState data class
- `StudyController.kt` — controller port interface + StudySnapshot
- `StudyControllerImpl.kt` — production implementation (position, ratings, resume, bookmark)
- `StudySetBuilder.kt` — study set builder interface
- `StudySetBuilderImpl.kt` — production builder (due/new/carry-over logic)
- `StudyConfig.kt` — session configuration + StudyMode/ResumeBehavior enums
- `StudySettings.kt` — app-wide study settings (sessionSize, newPerDay, etc.)
- `StudyScreen.kt` — Compose study screen UI
- `CardDao.kt` — card persistence interface + Card domain model
- `Scheduler.kt` — SM-2 scheduler interface + Rating/ScheduledCard

## Study module (Room adapter)

`app/src/main/java/com/flashcards/app/study/adapter/`

- `CardDaoImpl.kt` — Room-backed CardDao implementation

## Other study-related files

`app/src/main/java/com/flashcards/app/`

- `App.kt` — App composable, Screen.Review data class, StudyScreen call sites
- `Browse.kt` — deck options menu, study entry points with ResumeBehavior
- `Resume.kt` — SavedSession, Resume object, load/save/clear
- `Data.kt` — Room AppDao queries (dueQueue, newQueue, weakIds, missedIds)
- `AppDao.kt` — Room DAO interface
- `StudyModule.kt` — dependency wiring, StudySettings extraction

## Test fakes

`app/src/test/java/com/flashcards/app/study/fake/`

- `FakeCardDao.kt` — in-memory CardDao for tests
- `FakeResumeDao.kt` — in-memory ResumeDao for tests
- `FakeScheduler.kt` — configurable Scheduler for tests
- `FakeClock.kt` — controllable Clock for tests
- `FakeStudySetBuilder.kt` — real builder with fake DAOs + StubStudySetBuilder

## Test files

`app/src/test/java/com/flashcards/app/study/`

- `StudyControllerTest.kt` — controller unit tests (position, resume, bookmark, rate, flip, preview)
- `StudySetBuilderTest.kt` — study set builder unit tests (due/new/carry-over modes)

## Build

- `app/build.gradle.kts` — Gradle build config (KSP, Room, Compose, test deps)
- `build.gradle.kts` — root Gradle plugins (Android Gradle Plugin 8.5.2, Kotlin 1.9.24)
- `gradle.properties` — memory capped for an 8 GB laptop (daemon off, 1 GB heap)

## CI (hidden `.github` folder — search it with hidden files enabled)

- `.github/workflows/build.yml` — the CI: runs `gradle test`, builds debug APK, uploads APK
- Local machine has JDK 21 + Gradle 8.10.2 but **no Android SDK**, so
  local `gradle test` fails (`SDK location not found`). CI is the test runner;
  do not install Android SDK / Android Studio on this low-end laptop.
- `.git/hooks/pre-commit` runs `gradle test` when a Kotlin file is staged,
  but silently skips when the Android SDK is absent.
