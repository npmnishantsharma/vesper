# Afterglow — Record Room

Native Android recreation of `html-demos/Afterglow-Album-Handoff.html`.
Kotlin, Jetpack Compose, Material 3 and AndroidX Media3. No WebView or bundled web UI.

## Build

Open the repository root in Android Studio. Use JDK 21 and Android SDK
37.0 (build tools 36.0.0). The checked-in wrapper uses Gradle 9.8.2:

```sh
./gradlew :app:assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. The
`extractPrototypeArtwork` task decodes the six original PNG album covers
directly from the unchanged HTML demo into generated native Android resources.
No network is required to acquire the artwork.

## What works

- Listening room, record crate, your shelf, open sleeve, loading and now-spinning screens.
- Monochrome provider switch only on Home and Search; a source badge on album/player.
- Spring glass selection lenses, pressed-button motion, native shared artwork handoff.
- Search and filtering, fixed album controls and a scrolling track list, saved albums, queue, radial seeking, shuffle/repeat.
- Native YouTube Music provider in the existing app package: public client bootstrap, visitor context, home, album/artist/playlist details, filtered search, continuation pages and remote thumbnails. The internal API is undocumented and availability can change. Playback now uses the hosted [InnerTubeX](https://github.com/MetrolistGroup/innertubex) v0.13.2 GPL-3.0 dependency to check public playability and resolve audio for Media3. The player routes direct, HLS, bounded HTTP range, and experimental SABR streams. SABR uses a private temporary contiguous byte buffer (64 MiB per source), not a persistent offline download; sparse seeks, attestation tokens, automatic transport recovery, and authenticated extraction are not implemented. Signed-in catalog access decisions are still respected; account cookies are not forwarded to the anonymous extractor. Direct/ranged media URLs can be refreshed; HLS/SABR failures may require retry. Live availability is not guaranteed. Spotify remains sample data.
- Import music from the phone in Your shelf: embedded cover extraction, custom
  artwork, persisted file access, actual Media3 playback, background media session,
  and a cover-derived fluid atmosphere affected by decoded PCM bass/energy.
- The glass finish uses native Compose gradients and specular edges, not the web
  SVG backdrop displacement renderer. The original HTML remains unchanged.

## Connect a YouTube Music account

Your shelf → YouTube Music account → Sign in with Google. The app opens Google's
own sign-in page, then verifies the account through the Music account menu.
Once connected, the app-private WebView session authenticates Music-origin catalog requests and the account playability check; the separate InnerTubeX extractor remains anonymous;
there is no password form, cookie import, external credential server, or credential
backup. Disconnect clears this app's session. Google may block embedded sign-in
or still decline direct audio streams; this integration does not bypass challenges.

Minimum Android version: 8.0 (API 26).


## Local development error reporting

The debug APK automatically queues sanitized reports for playback, artwork,
catalog, account, library and uncaught app failures. Release builds do not
enable the reporter. No music titles, queries, user identifiers, exception
messages, cookies, URLs, request bodies, or authorization headers are included.
Reports contain only a random event ID, component, operation, exception type,
optional numeric error code, project-only stack frames, Android SDK and app
version. The device retains at most 64 pending reports in its private no-backup
directory; duplicate failures are throttled for 60 seconds. Failed deliveries
retry while the process is running; an uncaught crash is saved for the next
launch. The server retains the latest 5,000 unique reports.

On the computer running ADB, from a local copy of this repository:

```sh
python3 diagnostics/server.py
```

In a separate terminal on the same computer, with your Android phone connected:

```sh
adb reverse tcp:8765 tcp:8765
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Use the Spotlight card's About menu → Send test report, or reproduce an error.
The server prints reports as they arrive and stores them in
`diagnostics/errors.sqlite3`. To read the latest reports:

```sh
python3 diagnostics/server.py --recent 20
```

Stop the server with Ctrl+C, remove the forwarding with
`adb reverse --remove tcp:8765`, or install a release build to disable
reporting. This is a loopback-only developer service, not a public telemetry
endpoint. For a remote workspace, run the Python script on the ADB host or use
a private tunnel; do not publicly expose the unauthenticated endpoint.
Test the receiver with `cd diagnostics && python3 -m unittest -v`.


### Diagnostics dashboard in GitHub Codespaces

Start the receiver and dashboard together from the Codespaces terminal:

```sh
python3 diagnostics/server.py
```

Open the **Ports** panel in VS Code, forward port **8765** if it is not
already listed, keep its visibility **Private**, and open the forwarded
address in your browser. The dashboard at / provides received-report totals,
playback/artwork/crash counts, a time chart, component breakdown, recurring
operations, searchable and paginated reports, and inspectable stack frames.
It refreshes every five seconds and supports pausing updates.

The Android app still uses the existing /v1/errors receiver and ADB reverse
plus private Codespaces forwarding; the dashboard does not require an APK
rebuild. For a USB-connected Android phone, forward the Codespace port to
the ADB host using `gh codespace ports forward 8765:8765`, then use
`adb reverse tcp:8765 tcp:8765` on that host. Keep both connections active.
No public port or external analytics service is needed.


## Native audio playback

Afterglow uses Media3 for local audio and directly usable authorized audio
streams. No embedded YouTube player is included. If a provider returns
metadata without a playable audio URL, the native player shows the error
and offers retry or another track. Provider access and age restrictions
are not overridden.

Native playback settings include persistent speed and pitch controls and
a 15, 30 or 60 minute sleep timer. The timer runs in the app process.

See [Playback access, sessions, and diagnostics](docs/playback-security-and-diagnostics.md)
for the account, denial, protected-media, URL-redaction, and retry boundaries
used by the native playback path.

### Playback debugging

Run `adb logcat -s AfterglowPlayback:D ExoPlayerImplInternal:E` while selecting a public track. The debug APK emits fixed stage names such as `resolve_start`, `player_status_OK`, `resolved_sabr`, `transport_prepared_sabr`, `state_ready`, and `is_playing_true`. A non-OK provider status is reported as a sanitized category, not bypassed. No signed URLs or cookies are logged by AfterglowPlayback.
