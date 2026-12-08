# Vesper development roadmap

Updated: 2026-12-08

## Current direction

Keep Vesper lightweight, with a distinctive liquid glass interface and reliable playback. Preserve user-selected backgrounds and provider-supplied lyric timing. Avoid reintroducing the removed AI lyrics runtime.

## Next implementation sequence

- [x] **Mini-player customization:** Floating capsule, compact bar and expanded artwork styles.
- [x] **Android home-screen widgets:** One resizable widget following mini-player style, full-player layout and background preferences, with optional synchronized lyrics.
- [x] **Player gestures:** Swipe to change songs, swipe down to minimize, double-tap artwork to like, whole mini-player swipes (left/right change tracks, up expands, down stops playback and dismisses). Individual persistent toggles. Full-player rolling vinyl / sliding artwork exchanges and shared artwork/metadata collapse into the mini-player.
- [x] **Lyrics customization:** Font, size, alignment, blur intensity and highlight color, with live previews and persistent settings.

## Remaining features

| Feature | Status | Priority |
|---|---|---|
| Customizable mini-player | Implemented; device QA pending | High |
| Swipe gestures for player | Implemented; device touch QA pending | High |
| Lyrics font and size customization | Implemented; device and launcher QA pending | High |
| Android home-screen widgets | Implemented; launcher/device QA pending | High |
| True crossfade | Pending | High |
| Gapless playback verification | Partial | High |
| Sleep timer | Pending | High |
| Advanced offline library | Partial | High |
| Moods, genres and charts | Pending | Medium |
| Backup and restore | Pending | Medium |
| Animated album artwork | Pending | Medium |
| Android Auto | Pending | Medium |
| Chromecast | Pending | Medium |
| Last.fm / ListenBrainz | Pending | Medium |
| Listen Together | Pending | Low |
| Tablet and landscape layouts | Pending | Medium |

## Maintenance

Update statuses as features are implemented and verified. Keep build and unit-test checks separate from physical-device validation. This roadmap reflects known implementation status, not a complete device-level audit.
