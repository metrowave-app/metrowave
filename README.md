<div align="center">

<br>

<img src="assets/metrowave-logo.png" width="144" alt="MetroWave">

# MetroWave

### SoundCloud, reimagined.

A modern, open-source music client with a SoundCloud-first experience,<br>
expressive design and music sources you can extend with add-ons.

[![Download MetroWave](https://img.shields.io/badge/Download-MetroWave-9674F5?style=for-the-badge&logo=github&logoColor=white)](https://github.com/metrowave-app/metrowave/releases)

[![Android](https://img.shields.io/badge/Android-APK-222222?logo=android&logoColor=A8E6A3)](#download)
[![iOS](https://img.shields.io/badge/iOS-14%2B-222222?logo=apple&logoColor=white)](#download)
[![Kotlin](https://img.shields.io/badge/Kotlin-Multiplatform-222222?logo=kotlin)](#development)
[![License](https://img.shields.io/badge/License-GPL--3.0-222222)](LICENSE)

[Features](#features) · [Add-ons](#add-ons) · [Download](#download) · [Development](#development)

<br>

</div>

---

## Features

MetroWave is built around SoundCloud, with a familiar music player experience and optional extensions.

- **SoundCloud built in** — search tracks and open supported SoundCloud links. Sign in from the account menu on mobile and your likes and playlists sync to your library.
- **Material 3 Expressive** — a modern interface with a customizable player experience.
- **Spotify integration** — choose Spotify in the Android or iOS provider menu to find tracks or paste a Spotify track link. Connect your account from Integrations to sync your playlists and see your liked songs and top tracks on Home. MetroWave plays matched recordings from YouTube Music using title, artist and duration, adapted from [Meld](https://github.com/JustNotesa/Meld).
- **Personal Home and Speed Dial** — switch between SoundCloud, YouTube Music and Spotify from the top bar. Home and Speed Dial use personal content from the selected provider. Sign in to YouTube Music in Integrations to sync your library, or paste a playlist link into search.
- **Audio files on Android** — use **Save audio file…** on a downloaded track to save a copy in a folder you choose.
- **Listening history** — revisit recently played music.
- **Extensible playback** — connect additional music sources through optional add-ons.
- **Multiplatform** — built with Kotlin and Compose Multiplatform for Android and experimental iOS support.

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

| Platform | File | Availability |
| :--- | :--- | :--- |
| Android | `MetroWave.apk` | CI build verified |
| iOS 14+ | `MetroWave.ipa` | Experimental — build validation pending |

**[Browse releases](https://github.com/metrowave-app/metrowave/releases)** · [Development builds](https://github.com/metrowave-app/metrowave/actions)

Android release builds use the configured signing key. Set `KEYSTORE_PATH` (base64 keystore) or `KEYSTORE`, plus `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` in GitHub Actions. Last.fm and Lyprio credentials are optional for Android builds. iOS builds are intended to be unsigned and require compatible signing or sideloading. The iOS 14 deployment target does not guarantee runtime compatibility until tested.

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

Requires a configured Android SDK and compatible JDK.

</details>

<details>
<summary><b>Build for iOS</b></summary>

```bash
bash scripts/build_ios.sh --ipa
```

Requires macOS, Xcode and a compatible JDK. The script packages an unsigned IPA.

</details>

[Development guide](docs/development.md) · [Contributor documentation](docs/README.md) · [Report a bug](https://github.com/metrowave-app/metrowave/issues/new)

## **Credits & License**

> [!NOTE]
> MetroWave is a community fork of [Metrolist](https://github.com/MetrolistGroup/Metrolist), with SoundCloud extraction powered by [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor).
>
> Licensed under the [GNU General Public License v3.0](LICENSE). All upstream copyright notices and attribution remain with their respective owners.
>
> MetroWave is an independent, unofficial client and is not affiliated with or endorsed by SoundCloud. Users are responsible for complying with applicable platform terms and copyright laws.
