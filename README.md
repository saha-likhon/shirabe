<div align="center">

<img src="docs/readme/hero.png" width="100%" alt="Shirabe — Your melody, your way, free and open source" />

# Shirabe

**しらべ — "melody / tune"**

A free, open-source music player for Android.
Stream online, play the songs already on your phone, shape the sound —
in one fast app. No ads, no subscription.

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-green.svg)](LICENSE)
[![Android 7.0–16](https://img.shields.io/badge/Android-7.0%20to%2016-brightgreen.svg)](#requirements)
[![Version 1.1.0](https://img.shields.io/badge/Version-1.1.0-blue.svg)](#download)
[![Build](https://github.com/saha-likhon/shirabe/actions/workflows/build.yml/badge.svg)](https://github.com/saha-likhon/shirabe/actions)
[![Website](https://img.shields.io/badge/Website-getshirabe.asf.run-d7fa77.svg)](https://getshirabe.asf.run)

### [🌐 Website](https://getshirabe.asf.run) · [⬇️ Download v1.1.0 APK](https://github.com/saha-likhon/shirabe/releases/download/v1.1.0/shirabe-v1.1.0.apk) · [📦 All releases](https://github.com/saha-likhon/shirabe/releases) · [💬 Report a bug](https://github.com/saha-likhon/shirabe/issues/new/choose)

</div>

---

## Screenshots

![Listen your way](docs/readme/strip-listen.png)

![Make it yours](docs/readme/strip-yours.png)

---

## Features

| **Online + offline player**<br>Stream from YouTube Music with Shirabe's own InnerTube client, or play the songs already on your phone — all audio, or just one folder you choose. Queue, autoplay, shuffle, repeat, speed and pitch control, sleep timer with fade, waveform seek bar, cover swipe and a floating mini player. | **Synced lyrics**<br>Karaoke-style line-by-line lyrics with tap-to-seek, translation and romanization, plain-lyrics fallback and an offline cache. Turn any line into a shareable lyrics card in 12 styles, with proper Bengali and English typography. |
|---|---|
| **Downloads**<br>Save single songs, whole albums, playlists or a pasted link for offline listening. Queue with progress, pause, resume and cancel, plus a Wi-Fi-only option. | **Equalizer and visualizer**<br>Studio equalizer with a draggable band curve, built-in, device and saved presets, preamp, bass boost, virtualizer and loudness — applied live. FFT visualizer in the player, on the lock screen, or as a floating overlay. |
| **Your library, organized**<br>All songs, Favorites, Recent, Device and Downloads in one place. Playlists with full editing, smart playlists, folder browse, duplicate review, backup/restore, M3U8 and collection export — all tools gathered in the Atelier tab. | **Make it yours**<br>11 theme packs, Light, Dark and AMOLED modes, accent colours, optional Material You dynamic color and three player designs. Home-screen widget, Quick Settings tile and app shortcuts included. |
| **Listening stats and Rewind**<br>Your plays and listening time, top songs and artists, and a Rewind recap — on your device. Anonymous usage stats can be turned off in Settings. | **Free and open source**<br>No ads, no subscription, no personal tracking. Sign-in is optional and the app works fully signed-out. Android 7.0 to 16, GPL-3.0. |

![What's in Shirabe](docs/readme/features.png)

---

## Download

**[⬇️ Download Shirabe v1.1.0 APK](https://github.com/saha-likhon/shirabe/releases/download/v1.1.0/shirabe-v1.1.0.apk)**
(Android 7.0–16) — or get it from the [website](https://getshirabe.asf.run)
and browse [all releases](https://github.com/saha-likhon/shirabe/releases).

Install: open the APK on your phone (allow installing from your
browser/files app if asked), then choose where your songs come from.
You can also build it yourself (see [Development](#development)).
Every push to `main` builds the permanently signed release APK in
GitHub Actions (`shirabe-release-apk` artifact).

## Requirements

- **Android 7.0 (API 24) to Android 16 (API 36)**
- Package: `com.sahalikhon.shirabe`
- Version: **1.1.0**

---

## Development

Shirabe is a native Android app: Kotlin, Jetpack Compose, Material 3,
Media3 (ExoPlayer + MediaSession), MVVM, Room and DataStore.

Requirements: JDK 17 and the Android SDK (platform 37 to compile,
build-tools 36.1.0). The app itself runs on Android 7.0–16.

```bash
git clone https://github.com/saha-likhon/shirabe.git
cd shirabe
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

See the [Contributing Guide](CONTRIBUTING.md) for setup and pull
request guidelines, [CHANGELOG.md](CHANGELOG.md) for release history,
[PLAN.md](PLAN.md) for the feature plan and
[PROGRESS.md](PROGRESS.md) for development status.

---

## FAQ

**Playing music**

#### Can I play music I already have on my phone?

Yes. On first launch, choose all audio on the phone or just one
folder. Your songs appear in the Library under All songs and Device,
next to Favorites, Recent and Downloads. You can change the source
anytime in Settings > Library.

#### Do I need to sign in?

No. Search, streaming, lyrics and downloads work signed-out.
Optional YouTube Music sign-in adds your account library and like
sync; the cookie stays only on your phone and is excluded from
backups.

#### Why did a song fail to play?

Streaming depends on the service, so an occasional track can fail.
Shirabe retries with other stream formats and can fall back to
another source (turn it off in Settings if you prefer). If it keeps
happening, please [open an issue](https://github.com/saha-likhon/shirabe/issues/new/choose)
with the song name and your Android version.

**Downloads and library**

#### Can I download whole albums and playlists?

Yes — albums, playlists and pasted YouTube / YouTube Music links.
Downloads run in a queue with progress, pause, resume and cancel,
and can be limited to Wi-Fi.

#### Where are my playlists and settings stored?

On your device. You can export a JSON backup of your library,
playlists and settings from the Atelier tab and restore it later;
sign-in cookies and API keys are never included.

**Lyrics and sound**

#### Where do the lyrics come from?

From LRCLIB and Lyrics.ovh, tried in order, with an offline cache.
Translation and romanization are optional and only run when you turn
them on in the lyrics screen.

#### Does the equalizer apply live?

Yes. Bands, presets, preamp, bass boost, virtualizer and loudness
are applied while the song plays.

**Installing and safety**

#### Is this app safe?

Shirabe is open source, so its code and build workflows can be
inspected directly in this repository. No ads, no personal tracking.
Anonymous usage stats can be turned off in Settings.

#### Which Android versions are supported?

Android 7.0 to Android 16. Newer phones run it too; the app targets
Android 16.

#### How do I check that an APK comes from here?

Every official APK shares the same package name and signing
certificate SHA-256 fingerprint:

```
com.sahalikhon.shirabe
24:1D:62:4F:26:D0:37:60:F4:45:40:AA:57:28:0C:0E:5C:3F:06:3A:F4:8F:C2:1B:D9:7B:2E:31:D5:04:4E:CE
```

On a computer, with the Android SDK Build Tools:

```bash
aapt2 dump packagename shirabe-v1.1.0.apk
apksigner verify --print-certs shirabe-v1.1.0.apk
```

Compare the package name and certificate SHA-256 digest with the two
lines above. If either differs, do not install the APK.

---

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
InnerTube protocol against YouTube Music. No ads, no personal
tracking. Anonymous usage stats can be turned off in Settings.
Library data stays on your device, and the sign-in cookie, settings,
queue, database and crash log are excluded from Android backups.

Network contacts:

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
- **Lyrics translation** (Google Translate unofficial endpoint,
  MyMemory fallback) — lyric lines, only when you turn
  translation/romanization on in the lyrics screen.
- **Concert search links** (Bandsintown / Songkick / Setlist.fm)
  — opened in your browser from artist pages; listings inside
  the app only if you add your own Bandsintown app ID in
  Settings.

---

## Contributors

Thank you to everyone who reports bugs, suggests features and spreads
the word. To help, start with the [Contributing Guide](CONTRIBUTING.md).

Developer: **Rakesh Saha Likhon** ·
[Telegram](https://t.me/saha807) · sahalikhon.official@gmail.com

## API Credits

Shirabe uses [LRCLIB](https://lrclib.net), [Lyrics.ovh](https://lyrics.ovh),
[SponsorBlock](https://sponsor.ajay.app), [MusicBrainz](https://musicbrainz.org),
[ListenBrainz](https://listenbrainz.org) and, with your own key,
[Last.fm](https://www.last.fm). Thank you to these projects.

---

## Disclaimer

Shirabe is not affiliated with YouTube or Google. Streaming
availability can change if the service changes. This repository and
its contents are provided for educational and research purposes. The
software is provided "as-is" without warranty of any kind, express or
implied, as stated in the license. Use at your own responsibility.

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
