# Changelog

Notable user-facing changes to Vesper are recorded here. Versions follow the application's configured version name.

## [Unreleased]

### Added
- True crossfade between tracks with 3–12 s overlap settings, equal-power fades and a readiness-aware player handoff.
- Offline downloads: save direct audio links, audio from the device, and catalog songs served as plain audio files; remove downloads from the song menu.
- Sleep timer (15/30/60 minutes) in player options.

### Changed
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
