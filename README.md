# Afterglow — Record Room

Native Android recreation of `html-demos/Afterglow-Album-Handoff.html`.
Kotlin, Jetpack Compose, Material 3 and AndroidX Media3. No WebView or bundled web UI.

## Build

Open the repository root in Android Studio. Use JDK 17 or 21 and Android SDK
35 (build tools 35.0.0). With Gradle 8.9:

```sh
gradle wrapper --gradle-version 8.9 --distribution-type bin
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
- Native YouTube Music provider in the existing app package: public client bootstrap, visitor context, home, album/artist/playlist details, filtered search, continuation pages and remote thumbnails. The internal API is undocumented and availability can change. Playback resolves provider-returned direct audio URLs inside Media3, without external app handoff. Tracks without a supported direct stream report a playback error; live availability is not guaranteed. Spotify remains sample data.
- Import music from the phone in Your shelf: embedded cover extraction, custom
  artwork, persisted file access, actual Media3 playback, background media session,
  and a cover-derived fluid atmosphere affected by decoded PCM bass/energy.
- The glass finish uses native Compose gradients and specular edges, not the web
  SVG backdrop displacement renderer. The original HTML remains unchanged.

## Connect a YouTube Music account

Your shelf → YouTube Music account → Sign in with Google. The app opens Google's
own sign-in page, then verifies the account through the Music account menu.
Once connected, the app-private WebView session authenticates all Music-origin InnerTube requests, including browsing and playback;
there is no password form, cookie import, external credential server, or credential
backup. Disconnect clears this app's session. Google may block embedded sign-in
or still decline direct audio streams; this integration does not bypass challenges.

Minimum Android version: 8.0 (API 26).
