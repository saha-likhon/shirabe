<div align="center">

<img src="docs/readme/hero.png" width="100%" alt="Shirabe — Your melody, your way, free and open source" />

# Shirabe

**しらべ — "melody / tune"**

A free, open-source music player for Android.
Stream online, play the songs already on your phone, shape the sound —
in one fast app. No ads, no personal tracking. Anonymous usage stats can be turned off in Settings.

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-green.svg)](LICENSE)
[![Android 7.0–16](https://img.shields.io/badge/Android-7.0%20to%2016-brightgreen.svg)](#requirements)
[![Version 1.1.0](https://img.shields.io/badge/Version-1.1.0-blue.svg)](#download)
[![Build](https://github.com/saha-likhon/shirabe/actions/workflows/build.yml/badge.svg)](https://github.com/saha-likhon/shirabe/actions)
[![Website](https://img.shields.io/badge/Website-saha--likhon.github.io%2Fshirabe-d7fa77.svg)](https://saha-likhon.github.io/shirabe/)

### [🌐 Website](https://saha-likhon.github.io/shirabe/) · [⬇️ Download v1.1.0 APK](https://github.com/saha-likhon/shirabe/releases/download/v1.1.0/shirabe-v1.1.0.apk) · [📦 All releases](https://github.com/saha-likhon/shirabe/releases)

</div>

---

## Highlights

- 🎧 **Online + offline in one library** — stream from YouTube Music with
  Shirabe's own InnerTube client, or play songs stored on your phone
  (all audio, or just one folder you choose), no internet needed.
- 🎤 **Synced lyrics** with tap-to-seek, plain-lyrics fallback, an
  offline cache and shareable lyric cards.
- 🎛️ **Studio equalizer** — draggable band curve, built-in / device /
  saved presets, preamp, bass boost, virtualizer and loudness.
- 🌈 **Live visualizer** in the player, on the lock screen, and as an
  optional floating overlay.
- ⬇️ **Offline downloads** with a queue, progress, pause/resume/cancel
  and a Wi-Fi-only option — single songs, albums, playlists and
  pasted links.
- 🔒 **No ads, no personal tracking. Anonymous usage stats can be turned off in Settings.** Your library,
  playlists, likes and downloads stay on your device. Sign-in is
  optional; the app works fully signed-out.

![What's in Shirabe](docs/readme/features.png)

## Screenshots

![Listen your way](docs/readme/strip-listen.png)

![Make it yours](docs/readme/strip-yours.png)

| Online | Library | Equalizer |
|:---:|:---:|:---:|
| <img src="docs/screenshots/online.png" width="220" alt="Online home" /> | <img src="docs/screenshots/library.png" width="220" alt="Library" /> | <img src="docs/screenshots/equalizer.png" width="220" alt="Equalizer" /> |

| Settings | Appearance | About |
|:---:|:---:|:---:|
| <img src="docs/screenshots/settings.png" width="220" alt="Settings" /> | <img src="docs/screenshots/appearance.png" width="220" alt="Appearance" /> | <img src="docs/screenshots/about.png" width="220" alt="About" /> |

## Features

### Playback
- Streaming playback with queue, autoplay (related tracks), shuffle,
  repeat, seek, ±10s chips, speed (0.25×–2×), pitch (±12 semitones),
  sleep timer and a video mode
- Background playback with media notification, lock-screen player and
  artwork, queue persistence across process death
- Home-screen widget, Quick Settings tile and app shortcuts
- Android Auto browsing (liked, playlists, recently played) with
  playback resolution
- Open shared YouTube / YouTube Music links with Shirabe

### Library
- Search songs, albums and artists; home shelves; album and artist pages
- Likes, listening history, playlists with full editing and reordering,
  saved albums, followed artists
- Atelier workshop: smart playlists, folder browse, duplicate review,
  backup/restore, M3U8 and collection export, Rewind recap
- JSON backup / restore of your library, playlists and settings
  (sign-in cookie and API keys are never included)
- Offline device music: all-audio scan or a single chosen folder,
  changeable anytime in Settings
- First-launch Welcome/terms and music-source choice

### Sound & look
- Equalizer with presets (built-in, device, custom saved), export/import,
  preamp, bass, virtualizer, loudness — applied live
- FFT visualizer (in-app, lock screen, optional floating overlay)
- Olive-black + lime design in Light, Dark and AMOLED themes, accent
  theme packs, optional Material You dynamic color, three player
  designs, Plus Jakarta Sans + Inter typography, English UI

### Account & updates
- Optional YouTube Music sign-in for account library and like sync;
  cookies are kept only on your device and excluded from backups
- In-app update check against GitHub Releases (on by default, at most
  every 3 hours; turn it off in Settings > Updates)

## Download

**[⬇️ Download Shirabe v1.1.0 APK](https://github.com/saha-likhon/shirabe/releases/download/v1.1.0/shirabe-v1.1.0.apk)**
(Android 7.0–16) — or browse
[all releases](https://github.com/saha-likhon/shirabe/releases) and the
[website](https://saha-likhon.github.io/shirabe/).

Install: open the APK on your phone (allow installing from your
browser/files app if asked), then choose where your songs come from.
You can also build it yourself (below). Every push to `main` builds the
permanently signed release APK in GitHub Actions
(`shirabe-release-apk` artifact).

## Requirements

- **Android 7.0 (API 24) to Android 16 (API 36)**
- Package: `com.sahalikhon.shirabe`
- Version: **1.1.0**

## Build

Requirements: JDK 17 and the Android SDK (platform 37 to compile,
build-tools 36.1.0). The app itself runs on Android 7.0–16.

```bash
git clone https://github.com/saha-likhon/shirabe.git
cd shirabe
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Stack: Kotlin, Jetpack Compose, Material 3, Media3 (ExoPlayer +
MediaSession), MVVM, Room, DataStore.

See [PLAN.md](PLAN.md) for the feature plan and
[PROGRESS.md](PROGRESS.md) for development status.

## Permissions

| Permission | Why |
|---|---|
| Internet / network state | Streaming, search, lyrics, downloads, Wi-Fi-only check |
| Foreground service (media playback) | Background playback + notification |
| Foreground service (data sync) | Offline downloads keep running in the background |
| Notifications | Playback controls notification (asked after first-launch setup) |
| Wake lock | Keep playback running with the screen off |
| Music and audio *(runtime, optional)* | Find and play songs stored on your phone; folder mode needs no permission |
| Display over other apps *(optional)* | Only for the floating visualizer / floating mini player, if you turn them on |
| Modify audio settings | Equalizer, bass boost, virtualizer, loudness |
| Vibrate | Optional music haptics and small UI ticks |

## Privacy

Shirabe does not host or distribute any music. Streaming uses the
InnerTube protocol against YouTube Music. No ads, no personal tracking. Anonymous usage stats can be turned off in Settings.
Library data stays on your device, and the sign-in cookie, settings,
queue, database and crash log are excluded from Android backups.

Network contacts (no ads; anonymous stats disclosed below):

- **YouTube Music / InnerTube** — search, home, album/artist pages,
  streaming; a random visitor ID, and your sign-in cookie only if
  you sign in (it stays on your phone).
- **JioSaavn fallback** — song title and artist, only when a stream
  fails; can be turned off in Settings.
- **SponsorBlock** (`sponsor.ajay.app`) — the video ID, to skip
  sponsor/intro/outro segments; can be turned off in Settings.
- **LRCLIB and Lyrics.ovh** — song title and artist, for lyrics.
- **MusicBrainz and ListenBrainz** — title and artist, for similar
  songs; **Last.fm** only if you add your own API key.
- **GitHub Releases** — update check (at most once every 3 hours
  while the app is used; nothing downloads or installs itself).
- **Album-art image servers** — artwork thumbnails.
- **Shirabe anonymous stats server**
  (`shirabe-stats.sahalikhon-official.workers.dev`) — anonymous
  listening stats. Exactly what each play event sends: a random
  install ID (resettable in Settings), a random per-event ID,
  the song ID (YouTube video ID; device songs send only the
  word `local`), the song title and artist — including songs
  stored on your phone — the exact date and time playback
  started, and seconds listened. Each request also sends the
  app version, Android version, and country from your phone
  locale (never GPS). Never name, email, phone, file paths or
  hardware identifiers. On by default, disclosed in Settings,
  and can be turned off there anytime; turning it off removes
  unsent events from the upload queue (they stay only in Your
  Stats on the phone), and plays while it is off are never
  uploaded later.
- **Lyrics translation** (Google Translate unofficial endpoint,
  MyMemory fallback) — lyric lines, only when you turn
  translation/romanization on in the lyrics screen.
- **Concert search links** (Bandsintown / Songkick / Setlist.fm)
  — opened in your browser from artist pages; listings inside
  the app only if you add your own Bandsintown app ID in
  Settings.

## Disclaimer

Shirabe is not affiliated with YouTube or Google. Streaming availability
can change if the service changes. Use at your own responsibility.

Third-party: yt-dlp EJS solver (Unlicense) with meriyah (ISC) and
astring (MIT) for stream signature deciphering, bundled in
`assets/ytsolver` with license texts in `assets/licenses`.
Fonts (all SIL OFL-1.1, license texts in `assets/licenses`):
Plus Jakarta Sans and Inter for the UI, Hind Siliguri for
Bengali text and Bebas Neue for big English lyric lines on
share cards.

## Credits and license
Shirabe is licensed under GPL-3.0.
- Hibiki (GPL-3.0): player chain and
  Home parsing, adapted.
  github.com/paradox1905006/Hibiki
- Metrolist (GPL-3.0): InnerTube
  patterns, via Hibiki.
  github.com/MetrolistGroup/Metrolist
Modified for Shirabe, December 2026.
- InnerTubeX (GPL-3.0): InnerTube
  request/response shapes, adapted.
  github.com/MetrolistGroup/InnerTubeX
- yt-dlp (Unlicense): download/stream
  approach informed by yt-dlp; EJS
  solver bundled as noted above.
  github.com/yt-dlp/yt-dlp
