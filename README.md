<div align="center">

<br>

<img src="assets/metrowave-logo.png" width="144" alt="MetroWave">

# MetroWave

### SoundCloud, reimagined.

An open-source music player for SoundCloud, YouTube Music and Spotify libraries,<br>
with Material 3 Expressive design and optional add-on sources.

[![Download MetroWave](https://img.shields.io/badge/Download-MetroWave-9674F5?style=for-the-badge&logo=github&logoColor=white)](https://github.com/metrowave-app/metrowave/releases)

[![Android](https://img.shields.io/badge/Android-7%2B-222222?logo=android&logoColor=A8E6A3)](#download)
[![iOS](https://img.shields.io/badge/iOS-14%2B-222222?logo=apple&logoColor=white)](#download)
[![Desktop](https://img.shields.io/badge/Desktop-build%20from%20source-222222?logo=openjdk&logoColor=white)](#development)
[![License](https://img.shields.io/badge/License-GPL--3.0-222222)](LICENSE)

[Features](#features) · [Your libraries](#your-libraries) · [Add-ons](#add-ons) · [Download](#download) · [Development](#development)

<br>

</div>

---

## Features

| | |
| :--- | :--- |
| **SoundCloud first** | Search, play and open SoundCloud links. |
| **Downloads** | Keep tracks for offline listening. On Android you can also save a copy as an audio file. |
| **Blocked tracks** | When SoundCloud only offers a preview in your country, MetroWave looks for the same recording on YouTube Music. A match is not always available. |
| **Long mixes** | Tracks of 20 minutes or more resume where you stopped. |
| **Shuffle** | Avoids playing the same artist twice in a row while another artist is waiting. |
| **Home** | Personal Home and Speed Dial, with a SoundCloud, YouTube Music or Spotify source. |
| **Design** | Material 3 Expressive with a customizable player. |

Some features differ between Android, iOS and desktop.

## Your libraries

Sign in once and your liked songs and playlists appear in your library. They sync each time you open the app.

| Service | Where to sign in | Notes |
| :--- | :--- | :--- |
| YouTube Music | Settings → Integrations | |
| Spotify | Settings → Integrations | Matched recordings play from YouTube Music. |
| SoundCloud | Account menu (Android and iOS) | No desktop sign-in yet. |

- You can also paste a public playlist or album link into search to import it.
- Sync is one-way. MetroWave never changes your online library, and edits to a synced copy are replaced on the next sync.
- **Stop syncing** keeps the copy on your device.

Spotify matching is adapted from [Meld](https://github.com/JustNotesa/Meld).

## Add-ons

**More sources. One player.**

Add-ons are optional, manifest-based integrations that provide additional searchable music sources. MetroWave can use enabled add-ons as alternative playback sources or let you search them directly.

| Capability | How it works |
| :--- | :--- |
| Install | Enter an HTTPS add-on address or manifest URL. |
| Search | Discover tracks directly from the Addons search tab. |
| Playback priority | Enabled add-ons are tried in their configured order before SoundCloud. |
| Manage | Enable, disable, reorder or remove installed sources. |
| Audio quality | View quality information where the source provides it. |

### Getting started

1. Open **Settings → Integrations → Add-ons**.
2. Select **Add an addon**.
3. Enter a compatible HTTPS address or `manifest.json` URL.
4. Enable the source and arrange its playback priority.

> [!NOTE]
> Add-on capabilities vary by provider. Some sources are playback-only or require a verified lossless audio output. Sources restricted to another app or requiring unsupported authorization may not work. Only install add-ons from sources you trust.

## Download

[![Latest release](https://img.shields.io/github/v/release/metrowave-app/metrowave?include_prereleases&label=Latest%20release&color=9674F5)](https://github.com/metrowave-app/metrowave/releases)
[![Build status](https://img.shields.io/github/actions/workflow/status/metrowave-app/metrowave/release.yml?label=Release%20build)](https://github.com/metrowave-app/metrowave/actions/workflows/release.yml)

| Platform | File |
| :--- | :--- |
| Android 7+ | `MetroWave.apk` |
| iOS 14+ (experimental) | `MetroWave.ipa`, unsigned, needs sideloading |
| Windows, macOS, Linux | [Build from source](#development) |

Releases can be older than the features listed here.

**[Browse releases](https://github.com/metrowave-app/metrowave/releases)** · [Development builds](https://github.com/metrowave-app/metrowave/actions)

MetroWave is under active development. Pre-releases may contain incomplete features, bugs or platform-specific limitations.

## Development

Built with **Kotlin Multiplatform**, **Compose Multiplatform**, Gradle and Xcode.

Clone the repository:

```bash
git clone --recurse-submodules https://github.com/metrowave-app/metrowave.git
cd metrowave
```

<details>
<summary><b>Build for Android</b></summary>

```bash
./gradlew :androidApp:assembleDebug
```

Requires the Android SDK and Eclipse Temurin 25. For signed release builds in GitHub Actions, set `KEYSTORE_PATH` (base64 keystore) or `KEYSTORE`, plus `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

</details>

<details>
<summary><b>Run on desktop</b></summary>

```bash
./gradlew :desktopApp:run
```

Requires Eclipse Temurin 25. See the [desktop guide](docs/desktop.md).

</details>

<details>
<summary><b>Build for iOS</b></summary>

```bash
bash scripts/build_ios.sh --ipa
```

Requires macOS, Xcode and a compatible JDK. The script packages an unsigned IPA.

</details>

[Development guide](docs/development.md) · [Contributor documentation](docs/README.md) · [Report a bug](https://github.com/metrowave-app/metrowave/issues/new)

## Credits & License

> [!NOTE]
> MetroWave is a community fork of [Metrolist](https://github.com/MetrolistGroup/Metrolist), with SoundCloud extraction powered by [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor).
>
> Licensed under the [GNU General Public License v3.0](LICENSE). All upstream copyright notices and attribution remain with their respective owners.
>
> MetroWave is an independent, unofficial client and is not affiliated with or endorsed by SoundCloud, Spotify, Google or YouTube. Users are responsible for complying with applicable platform terms and copyright laws.
