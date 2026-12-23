# Qobuz lossless (experimental)

Enable Settings → Integrations → Experimental → Qobuz. There is no quality or
resolver choice: the best quality is requested first (24-bit, then CD), and the
resolver that answered last is asked first. The country comes from
Content settings or the system locale. Jumo is skipped outside its supported
regions rather than substituting another country.

Enabled add-ons keep priority. Qobuz is attempted before the normal online
source; local audio keeps priority. Resolver failures fall back to the existing
source. Changes apply on the next track load, without restarting the app.
Downloads retain the existing source; this integration is streaming-only.

The shared Ktor client uses Monokenny, Jumo and Squid protocols adapted from
[Meld QobuzAudioProvider](https://github.com/ufoptg/Meld/blob/9fda18c06ca99fbd3f8a8b7823e6f54d7275ad6a/app/src/main/kotlin/com/metrolist/music/qobuz/QobuzAudioProvider.kt),
licensed GPL-3.0. No new dependencies are required. These community services
may be unavailable or change their APIs.

Matches require matching title/version and performer plus duration within five
seconds. The current SongItem model has no ISRC field; this patch does not add
ISRC matching. Match caching is bounded and in-memory. URLs are short-lived.
Preview responses and non-HTTPS URLs are rejected. A bounded FLAC STREAMINFO
probe checks the container and full duration and obtains the actual sample rate.
This verifies the source format, not bit-perfect output at the audio device.

Patch base: MetroWave 50789f81382e85c0df913badcce2a7f581615c7d, cloned from an
existing local checkout because network Git cloning was unavailable. The
current GitHub main branch was not fetched. Build and live playback remain
unverified. Gradle could not start because local sockets are restricted.

Checks to run in an unrestricted checkout:

```sh
./gradlew :shared:desktopTest --tests '*QobuzClientTest'
./gradlew :androidApp:assembleDebug
./gradlew :shared:iosSimulatorArm64Test
```

Manually compare an available FLAC track, an unavailable recording, a preview,
and resolver failure. Verify seek, skip, cancellation and source fallback on
each target platform. Backend tests cover matching, preview/container rejection,
unsafe URLs, fallback, cooldown, cancellation and unsupported inputs.
