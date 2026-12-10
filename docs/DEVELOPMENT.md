# Development notes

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
| `data/downloads` | Download queue, worker service, files, quality catalog, integrity and lyrics extras |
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

## Downloads

The download subsystem is deliberately split so every rule can be tested without
Android:

| File | Responsibility |
| --- | --- |
| `DownloadQuality.kt` | Quality tiers, available-bitrate profiles and the format picker |
| `DownloadModels.kt` | Task/progress models, persisted queue codec, resume plans, integrity verdicts, smart-download ranking, storage math |
| `DownloadFiles.kt` | On-disk layout, saved-file validation, SHA-256, storage measurement |
| `StreamDownloads.kt` | HLS playlist parsing, AES-128 decryption, segment resume state, SABR byte assembly, container sniffing |
| `AudioDownloads.kt` | HTTP transfer with redirects, byte-exact resume, tag extraction, cover download, full verification |
| `DownloadLyrics.kt` | Saves timed lyrics with the same keys the player reads |
| `QualityCatalog.kt` | Bounded cache of the real audio formats seen per track |
| `DownloadQueue.kt` | Persisted queue mutations, dedupe, pause/resume/cancel/retry, library registration |
| `DownloadService.kt` | Foreground worker, notification progress, Wi-Fi gate, completion summary |

Rules worth keeping:

- The queue file is written before a mutation becomes visible; a process death
  never loses queued, paused or failed work.
- The partial file is named after the task (`local-<task id>.part`) and is kept on
  pause and on transport failures. `resumePlan` and `resumeDecision` make the
  restart byte-exact, and `If-Range` restarts instead of appending a stale file.
- A finished copy records its byte count and SHA-256 in `<id>.meta.json`. A cheap
  size audit runs on launch; `Verify` re-hashes the file and decodes it.
- Catalog downloads store the account scope that authorized them. A changed
  account fails the task with a clear message; retry re-authorizes explicitly.
- Downloads also save artwork and timed lyrics. Lyrics use
  `LyricLineKey(playbackScope, trackId, seconds)` so offline playback finds them.
- Quality badges never invent numbers: verified bitrates come from the formats
  the provider returned, and only unresolved catalog tracks show the tier ladder.
- Transports are saved three ways: a plain file (`fetch`), an HLS playlist
  (`fetchHls`) and a SABR session (`fetchSabr`). All three share one wrapper, so
  size, SHA-256, tags, cover extraction and the integrity record are identical.
- HLS resume is a segment boundary recorded in `<id>.hlsstate`; the state is
  discarded when the playlist shape or the last segment changed, and a SABR
  attempt never appends to an HLS partial file.
- A concatenated assembly may be readable by ExoPlayer but not by
  `MediaMetadataRetriever`. When the reader fails, the container header (fMP4,
  MPEG-TS, WebM, Ogg, ADTS) decides, so a valid save is not reported as damaged.

## Local development error reporting

Debug builds automatically queue sanitized reports for playback, artwork,
catalog, account, library and uncaught app failures. Release builds do not
enable the reporter. No music titles, queries, user identifiers, exception
messages, cookies, URLs, request bodies, or authorization headers are included.
Reports contain only a random event ID, component, operation, exception type,
optional numeric error code, project-only stack frames, Android SDK and app
version. The device retains at most 64 pending reports in its private no-backup
directory; duplicate failures are throttled for 60 seconds. Failed deliveries
retry while the process is running; an uncaught crash is saved for the next
launch. The server retains the latest 5,000 unique reports.

For a privately configured local receiver, from a local copy of this repository:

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
reporting. The Python receiver binds to loopback. The current debug client is configured
with a development HTTPS endpoint in ErrorReporter.kt; ADB reverse alone does
not redirect that endpoint. For local testing, configure your own authorized
development endpoint first. Do not distribute the debug APK publicly. For a remote workspace, run the Python script on the ADB host or use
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

Configure the debug client to reach your authorized receiver at /v1/errors; the dashboard does not require an APK
rebuild. For a USB-connected Android phone, forward the Codespace port to
the ADB host using `gh codespace ports forward 8765:8765`, then use
`adb reverse tcp:8765 tcp:8765` on that host. Keep both connections active.
No public port or external analytics service is needed.


## Playback debugging

Use `adb logcat -s VesperPlayback:D ExoPlayerImplInternal:E` on a test device. Never share raw logs containing credentials, signed URLs, account identifiers or personal data.
