# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

@AGENTS.md

The import above covers module layout, style, test placement and commit rules. Below is what it doesn't.

## Setup

- JDK: Eclipse Temurin 25 (the build requires the `ADOPTIUM` vendor); bytecode targets 21. Android SDK path goes in the untracked `local.properties`.
- `git submodule update --init --recursive` (`metroproto` protocol definitions, `libopus`). Protobuf errors usually mean this was skipped.
- `./scripts/setup-hooks.sh` enables the hooks. `commit-msg` enforces Conventional Commits with no trailing period; `pre-commit` rejects `\'` and `%%` in Compose `strings.xml`.
- iOS targets and `iosTest` only build on macOS. On Linux they can't be verified, so say so when a change touches `commonMain` or `iosMain`.

## Commands

```bash
# Verify per platform (changes in common code need all of them)
./gradlew :desktopApp:build :shared:desktopTest :shared:ktlintCheck :listenTogetherProto:ktlintCheck
./gradlew :androidApp:assembleDebug :androidApp:lintDebug :androidApp:testDebugUnitTest :shared:testAndroidHostTest :androidApp:ktlintCheck
./gradlew :shared:iosSimulatorArm64Test

# Single test class or method
./gradlew :shared:desktopTest --tests 'com.metrolist.shared.playlist.PlaylistMutationsTest'
./gradlew :desktopApp:jvmTest --tests '*SomeTest.someMethod'
./gradlew :androidApp:testDebugUnitTest --tests '*SomeTest'

# Embedded-server suites are excluded from desktopTest's filter; select them here
./gradlew :shared:testServerWithoutReflection --tests '<suite>'
```

- `:desktopApp:build` does not run the shared tests.
- Don't mix release and debug tasks in one invocation: shared `BuildConfig.DEBUG` depends on the requested task names, and some tests expect debug logging.
- `commonTest` also runs on the desktop, Android host and iOS targets. `jvmSharedTest` is shared by desktop and Android host.
- Changing scripts, hooks, workflows or translations has its own test list under "Repository scripts" in `docs/checks.md`.
- If an expect/actual change breaks the build oddly, clean `:shared`.

## Architecture

The code is a fork of Metrolist, so packages (`com.metrolist.*`), the Gradle root name and many file and artifact names still say Metrolist while the product is MetroWave.

**Source set hierarchy** in `shared`: `commonMain` → `jvmSharedMain` (Android + desktop: casting, listen-together networking, NewPipe extractor) → `androidMain` / `desktopMain`; `iosMain` sits directly under common. Note the split: the desktop app's UI and state live in `desktopApp/src/jvmMain/`, while desktop `actual`s for shared code live in `shared/src/desktopMain/`.

**Data path:** screens → ViewModels in `shared/.../viewmodels/` (Android wraps several under `androidApp/.../viewmodels/`, so follow the screen's imports) → `api/YouTubeRepository.kt` for remote data and `db/MusicDatabase.kt` (Room 3) for local state.

**Catalogs:** despite its name, `YouTubeRepository` is the front for catalog access and is constructed with the SoundCloud catalog (`api/SoundCloudCatalog.kt`). `state/GlobalYouTube.kt` owns the singleton repository, HTTP client and InnerTube session; `GlobalYouTube.usesSoundCloud` distinguishes the two. Stream resolution is `youtube/playback/DefaultStreamResolver.kt`, backed by the external `innertubex` library (`-PuseLocalInnerTubeX` builds against `../innertubex`).

**DI:** Koin. Common registrations are in `shared/.../youtube/di/SharedModule.kt` and `GlobalYouTube.kt` (`coreModule`); platform modules are in each app's `di/`.

**Playback:** one interface, `shared/.../ui/playback/PlaybackController.kt`, with three implementations: `AndroidPlaybackController` (Media3, `MusicService`), `DesktopPlaybackController` (`desktopApp/.../state/playback/`, FFmpeg decoding in `shared/desktopMain`) and `IosPlaybackController` (AVPlayer). A behavior change in shared playback UI usually needs all three.

**Preferences:** define the key in `constants/PreferenceKeys.kt`, expose it through `settings/Settings.kt`, read it via `Settings.shared`. All platforms use one settings registry and shell.

**Database:** schema version is `DATABASE_VERSION` in `db/MusicDatabase.kt`. All platforms share one migration chain. Room exports in `shared/schemas/` generate migration test fixtures, so add new ones and never replace old ones.

**Build config:** `shared/build.gradle.kts` generates `BuildConfig` from Gradle properties, environment variables or `local.properties`. `LYPRIO_BASE_URL` and `LYPRIO_HMAC_KEY` must be set together or not at all.

## Where the detail is

`docs/development.md` records intended behavior for queue, playback, lyrics, library, imports, casting and persistence. Read the relevant section before changing behavior in those areas, and update it when the behavior changes. `docs/checks.md` has the matching manual checks and CI path selection; `docs/desktop.md`, `strings.md`, `releasing.md` and `innertube.md` cover their topics.
