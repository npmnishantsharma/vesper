# Vesper

**Music, in your hands.**

Vesper is an open-source, native Android music player with an artwork-reactive Liquid Glass-inspired interface. Browse music, listen to your own audio files, organize your library and make the player feel like yours.

Current release candidate: **v0.1.0** · Android 8.0+ (API 26) · Kotlin / Jetpack Compose / AndroidX Media3.

## Features

- Artwork-reactive Liquid and Dark Liquid backgrounds, monochrome artwork themes, custom colors and gradients.
- Three full-player layouts: Vinyl, Classic and Immersive.
- Three mini-player styles, swipe gestures and animated track transitions.
- Synchronized lyrics when available, with customizable font, size, alignment, highlight and inactive-line blur.
- Native local-audio playback, background media controls, editable queues, shuffle, repeat and a sleep timer.
- True crossfade between tracks with an adjustable overlap, and fully gapless playback when crossfade is off.
- Offline downloads for songs, albums and playlists: low/medium/high quality, a persistent queue with notification progress, pause and resume from the exact byte, retries, automatic liked-song and smart downloads, artwork and synced lyrics saved with the audio, storage usage and integrity verification.
- Streaming quality settings, equalizer, stereo balance, playback speed and pitch, volume leveling and skip silence.
- Customizable Home shelves, saved music, playlists, listening history and on-device listening insights.
- Native playlist import and export, and an adaptive Android home-screen widget.
- Skippable first-launch spotlight introduction and contextual player tips.

## Getting started

1. Install the signed release APK from this repository's Releases page once a release is published.
2. Open Vesper and follow or skip the introduction.
3. Use Search to browse the online catalog, or choose **Library → Add to library → Upload music** to import a local audio file.
4. Open Settings to customize the player and appearance.

The package name is `in.nishantapps.vesper`. Updates must be signed with the same release key. This package does not automatically migrate data from the previous application package.

Vesper checks once at startup and downloads a newer stable release from [vespermusicapp/vesper](https://github.com/vespermusicapp/vesper/releases) into private app storage. It verifies the APK checksum, package, version and signing certificate before offering an Install update button. Android manages installation confirmation. Manual checks and release notes are available under **Settings → About**.

## Online music and lyrics

Vesper includes an independent, unofficial YouTube Music catalog integration. Account connection is optional. Google may reject embedded sign-in, and provider restrictions or changes may prevent playback. Online music and lyrics are supplied by third parties; availability is not guaranteed.

Vesper is not affiliated with or endorsed by YouTube, Google, Apple or any music service. Use it only with content and services you are authorized to access. Offline copies are stored from the audio stream the app already plays, using only the URLs and keys the provider returns to this device; Vesper does not override provider access restrictions, decrypt protected content, or unlock MPEG-DASH/copy-protected streams.

## Current limitations

- Crossfade falls back to a normal transition when the next track has not finished loading in time, for example on a slow connection.
- Saves resume at the finest checkpoint the transport allows: exact byte for plain files and SABR sessions, a segment boundary for HLS playlists.
- Any audio container is kept as-is (M4A/AAC, Opus/WebM, MP3, FLAC, WAV, Ogg, TS, AMR). Muxed video files are saved whole, not re-muxed.
- User-supplied links may point at a file or an `.m3u8` playlist; a link that turns out to serve a playlist is saved through the segment path automatically.
- The one refusal left is copy protection: SAMPLE-AES/Widevine protected tracks cannot be decrypted by an app, so the task stops with a clear message instead of writing a broken file.
- Download quality badges show the exact bitrates once a track has been resolved; before that, the three provider tiers are listed without invented numbers.
- Lyrics are saved with a download only when a provider returns timed lyrics for that track.
- Live glass refraction, blur and fluid effects depend on device capabilities. Older Android versions use simplified styling.
- Home-screen widgets use static backgrounds and line-level lyrics rather than the full in-app effects.
- Physical-device, launcher and online-provider testing is still required before the first public release.

## Build from source

Use JDK 21, Android SDK 37 and Android build tools 36.0.0. The repository includes the Gradle wrapper.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The development APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. Debug builds enable development diagnostics; they are not intended for public distribution.

For production builds and signing, see the [release checklist](docs/RELEASE_CHECKLIST.md) and [automated release setup](docs/RELEASING.md). For code organization and local diagnostics, see [development notes](docs/DEVELOPMENT.md).

## Project information

- [Changelog](CHANGELOG.md)
- [Privacy policy](PRIVACY.md)
- [Contributing](CONTRIBUTING.md)
- [Security policy](SECURITY.md)
- [Third-party credits](ACKNOWLEDGEMENTS.md)
- [Roadmap](docs/ROADMAP.md)

## License

Vesper's original project code is licensed under the [GNU General Public License, version 3](LICENSE) (GPL-3.0-only). Third-party components retain their respective licenses and notices.

You may use, study, modify and redistribute Vesper under the GPLv3. If you distribute a modified version, you must comply with the GPLv3, including licensing the covered work under GPLv3, preserving required notices, identifying changes and making the corresponding source code available to recipients as required by the license.

**Contribute improvements back:** We encourage developers to open pull requests so fixes and features can benefit the original Vesper project and its community. Private modifications and independently maintained GPL-compliant forks are permitted; upstream submission is encouraged, not a license condition.

The full, unmodified license text in LICENSE governs. See the credits and release checklist for dependency-license review.

Music, album artwork, lyrics and third-party trademarks remain the property of their respective rights holders. The software license does not grant rights to those materials.
