<div align="center">

<img src="docs/metrowave-logo.svg" width="128" alt="MetroWave logo">

# MetroWave

**Your music. Your rhythm. Your way.**

An open-source music client built on Metrolist, powered by SoundCloud, with extensible add-ons.

[![Download](https://img.shields.io/badge/Download-Releases-a78bfa?style=for-the-badge)](https://github.com/szponciciel00/metrowave/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/szponciciel00/metrowave/release.yml?style=for-the-badge&label=Build)](https://github.com/szponciciel00/metrowave/actions/workflows/release.yml)
[![License](https://img.shields.io/badge/License-GPL--3.0-8b5cf6?style=for-the-badge)](LICENSE)

[Features](#features) · [Download](#download) · [Development](#development) · [Credits](#credits)

</div>

## Features

| | |
| --- | --- |
| **SoundCloud** | Discover, search, browse and play supported tracks. |
| **Material 3 Expressive** | Android design direction with expressive player controls. |
| **Add-ons** | Extend MetroWave with compatible manifest-based audio integrations. |
| **Cross-platform** | Kotlin Multiplatform foundation for Android and iOS. |

MetroWave is an evolving community fork. Feature availability may differ between platforms and beta builds.

## Add-ons

Add-ons extend MetroWave beyond its built-in SoundCloud experience. They are optional integrations defined by a `manifest.json` file, which describes their capabilities and configurable settings.

- Install compatible add-ons from a manifest source.
- Manage installed integrations and their available settings.
- Extend the app with additional capabilities supported by each add-on.

Find add-ons in **Settings → Integrations → Add-ons**. Available functionality depends on the individual add-on and platform. SoundCloud remains the built-in music playback service.

## Download

| Platform | Package | Status |
| --- | --- | --- |
| Android | APK | CI build verified |
| iOS 14+ | IPA | Experimental; build validation pending |

Get published builds from [GitHub Releases](https://github.com/szponciciel00/metrowave/releases). Development artifacts may also be available in [GitHub Actions](https://github.com/szponciciel00/metrowave/actions).

Android CI packages are debug-signed. iOS packages are intended to be unsigned and require a compatible signing or sideloading method.

## Development

MetroWave uses Kotlin Multiplatform and Compose, with an Xcode project for iOS.

- [Development guide](docs/development.md)
- [Contributor documentation](docs/README.md)
- [Report an issue](https://github.com/szponciciel00/metrowave/issues)

Build Android:

```bash
./gradlew :androidApp:assembleDebug
```

Build an unsigned iOS IPA on macOS with Xcode:

```bash
bash scripts/build_ios.sh --ipa
```

## Credits

MetroWave is based on [Metrolist](https://github.com/MetrolistGroup/Metrolist). SoundCloud extraction uses [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor). Thanks to the upstream developers and open-source contributors.

## License

Licensed under the [GNU General Public License v3.0](LICENSE). Upstream copyright and attribution remain with their respective owners.

> [!NOTE]
> MetroWave is an independent, unofficial client and is not affiliated with or endorsed by SoundCloud. Use of third-party clients may conflict with platform terms. Users are responsible for complying with applicable terms and copyright laws.

<div align="center">

**Made for the love of music.**

</div>
