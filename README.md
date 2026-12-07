# Vesper

A native Android music player built with Kotlin, Jetpack Compose, Material 3 and AndroidX Media3. The UI is native; WebView is used only for Google sign-in.

## Build

Open the repository root in Android Studio. Use JDK 21 and Android SDK
37.0 (build tools 36.0.0). The checked-in wrapper uses Gradle 9.8.2:

```sh
./gradlew :app:assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

Application ID and base namespace: `in.nishantapps.vesper`.
Android treats this as a new app rather than an update to the former package.
Existing private preferences, account sessions, imported audio permissions, and
history in the previous installation are not automatically migrated.

## Source organization

Production Kotlin sources live under
`app/src/main/java/in/nishantapps/vesper/`. Unit tests under
`app/src/test/java/in/nishantapps/vesper/` mirror feature packages.

| Folder | Responsibility |
| --- | --- |
| `core/model` | Music records, tracks and navigation models |
| `core/state` | Shared ViewModel and app state |
| `core/diagnostics` | Sanitized debug error reports |
| `data/account` | YouTube Music account/session management |
| `data/artwork` | Artwork fetch and cache |
| `data/catalog` | Remote catalog client and cache |
| `data/home` | Home snapshots and viewport persistence |
| `playback` | Media3 service, transport and playback persistence |
| `playback/history`, `playback/lyrics` | Listening history and synchronized lyrics |
| `ui/home`, `ui/search`, `ui/library` | Main collection screens |
| `ui/album`, `ui/player` | Album and player screens |
| `ui/account`, `ui/settings` | Sign-in and preferences |
| `ui/theme` | Artwork colors, background modes and fluid simulation |
| `ui/components`, `ui/navigation` | Reusable glass UI and floating navigation |

The root package contains `MainActivity.kt` and `VesperApplication.kt`.
Kotlin escapes the keyword `in` with backticks in package declarations and imports;
the Android package itself is still exactly `in.nishantapps.vesper`.

## What works

- Cache-first customizable Home, search suggestions and filters, and a Library with
  dated history, imported downloads, saved music and layout preferences.
- Native Media3 playback, queue, shuffle/repeat, vinyl seek wheel, background
  media session, and synchronized lyrics when available.
- Five background modes: Liquid, Dark Liquid, artwork monochrome, custom solid,
  and custom gradients. Artwork-adaptive accents and sensor-reactive fluid motion.
- Reusable glass controls, dialogs and bottom sheets, with GPU backdrop refraction
  on supported Android versions and a frosted fallback.
- YouTube Music browsing through a Kotlin catalog client and playback through
  the existing InnerTubeX dependency. Playback availability depends on provider
  authorization; account cookies are not forwarded to the anonymous extractor.
  Temporary streaming buffers are not persistent downloads. The Downloads
  collection supports importing existing audio files.

## Connect a YouTube Music account

Settings → Account → Sign in. The app opens Google's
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

Use Settings → About → Send test report, or reproduce an error.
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

Vesper uses Media3 for local audio and directly usable authorized audio
streams. No embedded YouTube player is included. If a provider returns
metadata without a playable audio URL, the native player shows the error
and offers retry or another track. Provider access and age restrictions
are not overridden.

Native playback settings include persistent speed and pitch controls and
a 15, 30 or 60 minute sleep timer. The timer runs in the app process.

The native playback path retains provider authorization checks and URL redaction.

### Playback debugging

Run `adb logcat -s VesperPlayback:D ExoPlayerImplInternal:E` while selecting a public track. The debug APK emits fixed stage names such as `resolve_start`, `player_status_OK`, `resolved_sabr`, `transport_prepared_sabr`, `state_ready`, and `is_playing_true`. A non-OK provider status is reported as a sanitized category, not bypassed. No signed URLs or cookies are logged by VesperPlayback.
