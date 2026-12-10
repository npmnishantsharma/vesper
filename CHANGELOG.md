# Changelog

Notable user-facing changes to Vesper are recorded here. Versions follow the application's configured version name.

## [Unreleased]

## [0.1.1] — 2026-12-10

### Added
- True crossfade between tracks with 3–12 s overlap settings, equal-power fades and a readiness-aware player handoff.
- Sleep timer (15/30/60 minutes) in player options.
- Downloading: individual songs, whole albums, whole playlists, liked songs and smart picks based on listening history.
- Low, medium and high download quality that resolves to the exact available bitrates, shown per track in album, playlist, queue and search rows.
- Persistent download queue with bulk progress, notification progress, pause/resume from the exact downloaded byte, cancel, retry, reorder, duplicate prevention and a 500-task cap.
- Dedicated Downloads section: storage breakdown, queue control, quality, automation toggles, saved-copy list, integrity verification and damaged-file removal.
- Downloads also save cover artwork and synchronized lyrics, so artwork and lyrics work with no network.
- Integrity verification stores a SHA-256 and byte count per file; truncated or damaged copies are detected on launch and can be removed in one step.
- Offline-first playback and adaptive crossfade for downloaded audio, with a Wi-Fi-only gate and account-aware authorization for catalog downloads.
- HLS downloads: the audio playlist is parsed, AES-128 segments are decrypted and concatenated into one file, resuming at the last finished segment.
- SABR downloads: the provider's streaming session is assembled byte range by byte range into a single verified file.
- Downloads can try supported transport and quality alternatives; provider access and offline availability still apply.
- User-supplied download links accept HLS playlists as well as plain audio files, on any https host.

- Up to two simultaneous downloads, with aggregate notification progress.
- Actual reported audio format details, cached album-wide quality lookup, and compact quality details sheets.
- Adaptive banner button contrast and simplified album header controls.
- Per-device equalizer profiles and improved volume normalization.

### Changed
- Removed cover-art editing from generated mixes and album screens; editable Vesper playlists retain it.
- With crossfade off, playback uses native Media3 gapless transitions when the media and buffering permit.
- Crossfade handles pause, buffering, focus loss, short tracks, late readiness, queue edits and seek discontinuities with safe fallbacks; setting changes apply to subsequent overlaps.
- Audio-reactive visuals combine independent decoder observations using audible deck gains.

## [0.1.0] — Initial release

### Added
- Manual GitHub update checks with release notes and signed-release APK links.
- Native Android playback of imported audio and supported authorized online audio.
- Customizable Home, search, library, saved music, editable playlists and listening history.
- Liquid Glass-inspired controls and artwork-reactive backgrounds.
- Vinyl, Classic and Immersive player layouts, plus three mini-player styles.
- Player and mini-player gestures, animated disc exchanges and player collapse transitions.
- Liquid glass seek bars, including a circular vinyl seek control.
- Synchronized lyrics with provider-supplied timing and appearance customization.
- Adaptive home-screen widget with playback controls and optional synchronized lyrics.
- Playback quality controls, equalizer, balance, volume leveling, skip silence, speed and pitch.
- On-device listening insights and personalized local mixes.
- First-launch spotlight onboarding, contextual tips and a replay option.

### Changed
- Home song rows no longer show three-dot menus; hold a song to open its options.
- Clarified GPLv3 licensing and upstream contribution guidelines.

### Release notes
- Downloads and Sleep timer are hidden pending completion; previously imported audio remains available.
- Online services, account login and lyric availability depend on their providers.
- Widgets and older Android devices use simplified visual effects.
- True crossfade is not included.
