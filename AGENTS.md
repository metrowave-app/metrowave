# Repository Guidelines

## Project Structure

MetroWave is a Kotlin Multiplatform and Compose Multiplatform music client. SoundCloud is the default catalog. Keep provider actions scoped to the connected account.

- Put reusable logic and UI in `shared/src/commonMain/`, JVM networking in `shared/src/jvmSharedMain/`, and iOS integration in `shared/src/iosMain/`.
- Use `androidApp/` for Android playback and UI, `iosApp/` for the Swift host, and `desktopApp/src/jvmMain/kotlin/` for desktop code. Preserve desktop behavior when changing shared code.
- Store shared assets in `shared/src/commonMain/composeResources/`. Add English UI strings only to `values/strings.xml` there. Use `stringResource` and leave localized catalogs to Weblate.

## Build and Run

Follow the [development guide](docs/development.md) for setup. Run commands from the repository root.

- `./gradlew :androidApp:assembleDebug` builds the debug APK.
- `./gradlew :desktopApp:run` launches the desktop client.
- `bash scripts/build_ios.sh --ipa` builds an unsigned ARM64 IPA on macOS with Xcode. Preserve the iOS 14 deployment target.

## Kotlin Style

Use four spaces, PascalCase for classes and composables, and lowerCamelCase for functions and properties. Import types explicitly. Format changed files with `ktlint --format <file.kt>`. Reuse Material 3 Expressive components. Derive locale defaults from user settings or the system.

## Testing

Cover changed backend behavior with focused tests. Use `kotlin.test` in `shared/src/commonTest/` and name suites after the subject, such as `PlaylistSyncTest`. Put desktop-specific shared tests in `shared/src/desktopTest/`.

Run `./gradlew :shared:desktopTest` for shared JVM coverage and `./gradlew :androidApp:testDebugUnitTest :shared:testAndroidHostTest` for Android. On macOS, run `./gradlew :shared:iosSimulatorArm64Test`. Follow the [platform checks](docs/checks.md) for lint and manual UI verification. Keep live network tests opt-in. Do not add coded UI tests.

## Commits and Pull Requests

Check related issues, assignments, and open or closed PRs before starting. Keep each PR focused on one task. Name branches like `fix/queue-position`. Use Conventional Commits for commits and PR titles, such as `fix(player): preserve queue position`.

Build affected targets before review. Explain what changed and why in a few lines. Put `fixes: #123` or `related to: #123` in the PR body. Leave `appVersion` unchanged unless the maintainer explicitly requests a release bump.
