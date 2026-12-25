# Playback errors and timers

## Error policy

`Settings.autoSkipNextOnError` defaults to false. All players try bounded recovery first. A terminal failure pauses on the failed occurrence and keeps retry controls available, including for local or downloaded audio.

When enabled, automatic advance requires active playback intent, network availability and an eligible failure. Repeat-one, pause, offline state and network/timeout errors stop instead. `PlaybackFailureAutoSkip.kt` limits consecutive skips to three; 30 seconds of healthy media progress rearms the budget.

Room guests and Device Connect followers do not change the host queue after a local failure. Failed preloads and renewals preserve the current song. Android publishes a terminal media-session error only when playback stops so an allowed advance retains its notification.

Android and desktop begin bounded SABR recovery when the producer fails, while buffered audio can still play. Replacements warm up muted and follow the current position before handoff. A token-backed session that remains attestation pending after its first response fails early and excludes that profile through the same recovery policy.

On Android, a permanent audio focus loss leaves playback paused, with the screen on or off, until the listener presses Play. Another source took over, such as a car's radio or USB stick, and the app must not take the audio back. Transient losses such as navigation prompts and calls still resume through Media3.\n\nFor 10 seconds after a Bluetooth audio output or Android Auto connects, Android ignores a car's Play unless playback was still running when it was disconnected. A driver who left the car on radio keeps the radio; pressing Play later works as usual.

On Android, an offload AudioTrack that stops advancing its playback head after entering offload sleep is switched to PCM after two seconds. The 12-second playback watchdog remains the fallback for other output stalls.

In the mobile player, progress animates between local playback samples but stops advancing 1.5 seconds after the last sample until the playback clock advances again. This changes only the display, not seeks or stall recovery. Cast maintains its existing receiver-clock interpolation.

## Android track transitions

When crossfade is disabled, or same-album gapless is enabled for consecutive tracks on one album, Android adds the resolved next audio source to the active ExoPlayer playlist before the current track ends. ExoPlayer handles the boundary without replacing the player or its audio session. Per-stream metadata selects both normalization attenuation and boost for queued PCM. Player volume applies only user, sleep timer and crossfade gains. Offload requires gapless support and stays disabled when either queued track needs normalization.

After a native handover, Android removes finished playlist items before queue promotion. The active player holds only the current source and, while preloading, the next source.

Cancellation after a native handover commits the playing track's identity, resource, reporter and queue occurrence together. Both normal promotion and cancellation preserve current queue title and artist edits. If that occurrence is no longer the intended next item, Android restores the previous track.

Other crossfades keep separate players and their gain ramps. If the outgoing track starts buffering during an active crossfade, Android completes the handoff only if the incoming player is already rendering and playback is still requested. Pauses still suspend the fade. Same-album gapless transitions use the playlist path and do not ramp, even when crossfade is enabled. Video, live streams and tracks restored at a nonzero position keep the separate-player preload path. Queue edits, repeat-one and end-of-song sleep timers cancel the queued source. Turning on Repeat One during a fade also cancels the handoff so the current track can repeat.

An end-of-track advance or Next action waiting for another playlist page belongs to its original queue and playback request. A manual selection or replacement invalidates the pending advance; loaded tracks can remain in the same playlist without moving the new selection. If Play or Pause is pressed during a pending page load, that newer intent wins over the original Next action. Repeat carries the current intent when it wraps the queue. Automatic advance checks the latest repeat mode after the next page finishes loading: switching to Repeat One replays the current occurrence instead of moving to the newly loaded track. An explicit Next still advances.

On Android, `MusicService.seekTo` cancels an active crossfade and leaves an unstarted preload queued. A ready preload is discarded before EOF or crossfade handoff if its requested audio/video mode no longer matches the current settings.

A new shuffled playlist with more pages starts loading those pages even if the previous queue was shuffled too. The current occurrence and playback stay in place as later pages are mixed into the upcoming queue. Unshuffled playlists continue to load pages near the end of the queue. On Android, restoring the network also resumes eligible playlist pagination without changing the current track.

When two track rows are tapped on an artist page while the full shelf is still loading, only the latest tap may start playback. Closing the artist page cancels its pending selection. If the shelf cannot load, playback still uses the available rows.

## Seek diagnostics

Export the playback log immediately after a jump. Android's 500-event buffer records `Android seek requested.` separately from `Android native position discontinuity.`. Compare source, player ID, queue request and playback instance with preparation and recovery events.

Lyrics taps include line indices, timestamps and offsets. Media-session seeks identify the command. Warm replacements remain muted until the outgoing player releases, while intentional crossfades keep their gain ramps.

Android keeps silent preloads out of system audio-effect session registration. A secondary player uses its own session ID and registers when overlap starts or when it becomes the primary player, which then adopts that ID. Silent preparation and cancellation send no effect-session broadcasts.

Seek-bar release requires a changed value and the same song and duration as the gesture. Track/duration changes cancel pending gestures. Unknown-duration and live tracks cannot use the shared scrubber.

## SponsorBlock

The shared observer sends a four-character SHA-256 prefix to the [SponsorBlock API](https://wiki.sponsor.ajay.app/w/API_Docs#GET_/api/skipSegments/:sha256HashPrefix) and matches video IDs locally. Invalid ranges and non-skip actions are ignored. Network failure does not interrupt playback. [SponsorBlock data](https://sponsor.ajay.app/) uses [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/).

## Sleep timer

The shared dialog accepts one minute through 23 hours and 59 minutes. Saved defaults include duration, finish-current-song and fade. Reset uses those defaults or 15 minutes with both options off. Closing the dialog keeps an active timer running; canceling stops it and restores gain.

Finish current song arms an end-of-song stop when the countdown expires and cancels crossfade. Fade applies to the final song. Unknown duration keeps full gain until a duration or end event is available. Desktop uses a wall-clock countdown, including suspension time.

## Verification

Run affected [platform checks](checks.md#platform-checks). Check both error-setting values, repeat modes, pause, local audio, synchronized playback and retry. For timers, check cancellation, unknown duration, crossfade and background/suspend behavior on each affected platform.
