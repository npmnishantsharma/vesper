# Adaptive device layout branch

This branch is an experimental foundation, not a device-certified release.
The normal phone interface and all its sheets remain unchanged for standard
windows. Expanded windows place that interface beside a shared now-playing
and queue pane. Short windows use a scrollable layout instead of clipping
the full phone player. Wear and TV detection takes precedence over size.

| Target | Layout |
| --- | --- |
| 192–319 dp / round watch | Compact scrollable music browser and player, rotary scrolling |
| 320–839 dp, at least 520 dp high | Existing full application |
| 840+ dp, at least 520 dp high | Existing app + persistent player and queue |
| Wide landscape / split windows below 520 dp high | Side-by-side browse and playback |
| Android TV / Google TV | Focus-visible buttons, D-pad navigation, two-pane layout |

Shared RoomModel, existing MediaSession, cover cache, source catalog, lyrics,
favorites, playlists and queue. No second playback service. Layout changes
do not replace the ViewModel. Wear and TV use a calmer artwork-derived
background and explicit controls rather than relying on swipes.

## Validation before release

- Build and run `./gradlew :app:assembleDebug :app:testDebugUnitTest`.
- Inspect 192×192 and 240×240 round and rectangular Wear OS emulators;
  verify rotary, round-edge clipping, touch, audio routing, and lifecycle.
- Inspect 360×800, 280×700, 780×360, 768×1024 and 1200×800 windows;
  rotate, resize, fold/unfold, open keyboard and use 200% text scale.
- On Android TV: launcher banner, remote-only cold start, focus visibility,
  list navigation, search keyboard, slider and Back key.
- Ensure playback persists through configuration changes, active queue
  navigation, background/foreground, lyrics and account session transitions.
- Validate account and audio import on each platform.
- Confirm safe insets, large text, reduced animation and accessibility.

## Remaining platform work

The compact/TV shell exposes essential browsing, searching, library, playback,
favorites, queue and lyrics. Advanced account setup, playlist editing, downloads
management, sharing, custom home editing and advanced audio settings still use
the original full interface; they need dedicated non-touch and watch layouts.
The queue preview is bounded. The common APK declares optional TV/watch
features; separate Wear OS distribution, native Wear design validation,
TV launcher image/store certification, and platform-specific instrumentation
are still needed. Minimum Android API remains 26. This is Android only,
not watchOS, tvOS, or non-Android televisions. No signed APK is published here.
