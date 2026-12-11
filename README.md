<div align="center">

<img src="docs/images/vesper-banner.svg" alt="Vesper — Music, in your hands." width="100%">

**Your music. Your atmosphere. Your way.**

[![Download Vesper](https://img.shields.io/badge/Download-Android_APK-D98DA5?style=for-the-badge&logo=android&logoColor=white)](https://github.com/vespermusicapp/vesper/releases/latest)
[![Latest release](https://img.shields.io/github/v/release/vespermusicapp/vesper?style=for-the-badge&color=8C73B1&label=Release)](https://github.com/vespermusicapp/vesper/releases)
[![License](https://img.shields.io/badge/License-GPL--3.0-755A91?style=for-the-badge)](LICENSE)

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://github.com/vespermusicapp/vesper/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-Native-7F52FF?logo=kotlin&logoColor=white)](docs/DEVELOPMENT.md)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)](docs/DEVELOPMENT.md)
[![Open source](https://img.shields.io/badge/Open_source-GPLv3-CE8D9D)](LICENSE)

[Explore features](#a-player-that-feels-like-yours) · [Get Vesper](#get-vesper) · [What's new](CHANGELOG.md) · [Privacy](PRIVACY.md)

</div>

---

Vesper is a native, open-source Android music player designed around the feeling of listening to music. From album-art colors flowing across the screen to a spinning vinyl player and beautifully timed lyrics, it makes every listening session a little more personal.

Discover music through the integrated online catalog, bring your own audio files, save favorites for offline listening, and shape the experience around what you love.

## A player that feels like yours

<table>
<tr>
<td width="33%" align="center"><img src="docs/images/listening.svg" alt="Illustration of vinyl playback and floating glass controls" width="100%"></td>
<td width="33%" align="center"><img src="docs/images/lyrics.svg" alt="Illustration of synchronized lyrics and progress" width="100%"></td>
<td width="33%" align="center"><img src="docs/images/offline.svg" alt="Illustration of offline downloads" width="100%"></td>
</tr>
<tr>
<td valign="top"><strong>Designed to feel alive</strong><br>Artwork-inspired liquid colors, floating glass controls and expressive player layouts.</td>
<td valign="top"><strong>Follow every line</strong><br>Synchronized lyrics with customizable typography, highlighting and alignment.</td>
<td valign="top"><strong>Music wherever you go</strong><br>Save supported tracks, albums and playlists, with artwork and available timed lyrics.</td>
</tr>
</table>

<sub>Original feature illustrations inspired by Vesper's interface, not screenshots.</sub>

## Make every moment yours

| Experience | What you can do |
| --- | --- |
| 🎨 **Liquid atmosphere** | Watch cover colors flow out of black, mix as tracks change, and dissolve back into darkness. Choose Liquid, Dark Liquid, monochrome, custom gradients or solid colors. |
| 💿 **Your player, your style** | Switch between Vinyl, Classic and Immersive layouts. Choose a mini-player style, swipe between songs and make the controls feel natural to you. |
| 🎧 **Seamless listening** | Enjoy adjustable crossfade, adaptive overlap and native gapless transitions where supported. Keep your music playing in the background, and set a sleep timer for the end of the day. |
| 🎛️ **Sound your way** | Fine-tune equalizer bands, balance, speed, pitch and volume normalization. Save separate EQ profiles for different audio outputs. |
| 📥 **Offline collection** | Download supported songs, albums and playlists in your preferred quality. Manage progress, pause, resume, reorder and check saved files from one place. |
| 📝 **Lyrics with personality** | Follow timed lyrics when available. Adjust font, size, alignment, highlights and inactive-line blur. |
| 🏠 **A Home built around you** | Reorder shelves, choose layouts, pin favorites to Speed Dial and rediscover recently played music. |
| 🌙 **Music for the moment** | Explore daily mixes and mood sessions tailored to your listening history and preferences. |
| 📚 **Your library** | Import local audio, organize playlists, manage your queue, revisit listening history and export playlists. |
| 📱 **Flexible layouts** | A responsive interface adapts to compact screens, landscape and larger Android displays. |
| ✨ **Share the moment** | Share song links at a specific playback position or create music-story clips with player visuals and available lyrics. |
| 🔄 **Keep up to date** | Newer stable updates can be downloaded privately inside Vesper, with an install prompt and a readable changelog after updating. |

## Get Vesper

<div align="center">

<a href="https://github.com/vespermusicapp/vesper/releases/latest"><img src="https://img.shields.io/badge/Get_Vesper-Latest_APK-D98DA5?style=for-the-badge&logo=android&logoColor=white" alt="Get the latest Vesper APK"></a>

**Android 8.0 or newer**

</div>

1. Open [Releases](https://github.com/vespermusicapp/vesper/releases) and download the signed APK from the latest available stable release.
2. Open the APK and follow Android's installation confirmation.
3. Launch Vesper. Browse music in Search or import your own tracks through **Library → Add to library → Upload music**.
4. Personalize your player and background in Settings.

Updates use the same signing key and package identity. Vesper verifies the downloaded APK before offering installation; Android handles the final confirmation.

[All releases](https://github.com/vespermusicapp/vesper/releases) · [Full changelog](CHANGELOG.md)

## Built for music lovers

- **No Vesper account required.** Use your local music collection or optionally connect the supported online catalog.
- **Personal by design.** Listening insights and personalized local mixes are calculated on-device.
- **Made for your daily routine.** Background playback, a home-screen widget, editable queues and a sleep timer keep music close at hand.
- **Open to everyone.** Vesper's source code is available under GPLv3, and community contributions are welcome.

## Community & project

Enjoy Vesper? Give the repository a star, share it with someone who loves music, or send your ideas through [GitHub Issues](https://github.com/vespermusicapp/vesper/issues).

[![Stars](https://img.shields.io/github/stars/vespermusicapp/vesper?style=flat&color=D98DA5)](https://github.com/vespermusicapp/vesper/stargazers)
[![Issues](https://img.shields.io/github/issues/vespermusicapp/vesper?style=flat&color=8C73B1)](https://github.com/vespermusicapp/vesper/issues)

[Changelog](CHANGELOG.md) · [Privacy policy](PRIVACY.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [Credits](ACKNOWLEDGEMENTS.md) · [Development](docs/DEVELOPMENT.md) · [Roadmap](docs/ROADMAP.md)

<details>
<summary>For developers</summary>

Vesper uses Kotlin, Jetpack Compose and AndroidX Media3. See the [development guide](docs/DEVELOPMENT.md) and [release checklist](docs/RELEASE_CHECKLIST.md) for build and signing information.

</details>

<details>
<summary>Service availability and license</summary>

Vesper is an independent application with an unofficial YouTube Music catalog integration, not affiliated with or endorsed by YouTube, Google, Apple or any music service. Online playback, downloads, lyrics, sharing and particular audio effects depend on compatible sources, permissions, formats and devices. Use only content you are authorized to access. Artwork, lyrics and trademarks belong to their respective rights holders.

Vesper's original project code is licensed under [GPL-3.0-only](LICENSE). Third-party components retain their licenses; see [credits](ACKNOWLEDGEMENTS.md). The full license governs redistribution and corresponding-source obligations.

</details>

---

<div align="center">
<img src="docs/images/vesper-logo.svg" width="78" alt="Vesper crescent logo">

**Vesper · Music, in your hands.**

Made for the moments you spend with music.

</div>
