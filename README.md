<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="packaging/logo/1-wave-premium-dark.svg"><img src="packaging/logo/1-wave-premium.svg" width="240" alt="1-wave Premium"></picture></p>
<h1 align="center">1-wave</h1>
<p align="center">All your music in one app, without ads and without an account.<br>Android phones and tablets • Android TV • Windows 10 and 11 • Linux</p>

## Download

Open the [latest release](https://github.com/xskysharma/1-wave/releases/latest) and choose the file for your device:

| Device | File |
| --- | --- |
| Android phone or tablet (Android 8 or newer) | `1-wave-…-Android.apk` |
| Android TV, Google TV, Fire TV | `1-wave-…-Android-TV.apk` |
| Windows 10 and 11 (Intel, AMD) | `1-wave-…-Windows-x64-Setup.exe` |
| Windows 11 on Snapdragon | `1-wave-…-Windows-ARM64-Setup.exe` |
| Ubuntu, Debian, Mint, Zorin | `1-wave-…-Linux-x86_64.deb` |
| Any other Linux | `1-wave-…-Linux-x86_64.AppImage` |

## What it does

**Music from everywhere**
- Songs, albums, artists, playlists, charts, new releases and moods from YouTube Music
- Lossless concerts in FLAC, many in 24-bit, from the Internet Archive
- 50,000 radio stations, some of them lossless
- Music files on your device, and your own Navidrome or Subsonic server
- Your own files in some 80 kinds, from FLAC, ALAC, DSD, APE, WavPack and TTA to WMA, DTS and AC3
- Playlists, albums and songs brought over by link from Spotify, Apple Music, Deezer, Tidal, JioSaavn and YouTube: the same songs are found again in the app's own sources

**Sound**
- Studio with a ten-band equaliser, a parametric one, bass, clarity, width, room and more
- Measured corrections for 8,800 headphones
- No gap between songs, or a crossfade of up to 12 seconds
- Even loudness, and an untouched path for lossless files
- On Android 14 or later, exact output to a USB DAC: lossless songs skip the phone's mixer and keep their own rate
- Slowed, sped up, higher or lower, 8D, and a sing-along mode

**Yours**
- One floating search for songs, pages and your own library, on every device
- 3D touch: buttons, cards and covers tilt under your touch
- A small face beside the greeting that laughs when you touch it
- Lyrics that follow the voice, with a search for every line
- Endless stations, sleep timer, downloads with cover and lyrics inside the file
- Your listening in numbers, counted on your device and seen by nobody else
- Android Auto, widget, small floating player, voice search
- Full-size covers, buttons, seek bar and the line being sung on the lock screen and in the media controls of Android and Windows; covers and controls on Linux
- Updates from inside the app, each checked before it is installed

## What to know

- YouTube Music itself is not lossless. 1-wave takes the best sound it offers, up to about 160 kbps Opus. Lossless sound comes from concerts, some radio stations, your files and your server.
- The app talks directly to the services it plays from. It has no server of its own, no advertising and no tracking.

## Build it yourself

JDK 21 and, for Android, the Android SDK.

```
./gradlew :android:assemblePhoneRelease :android:assembleTvRelease
./gradlew -Pdesktop :desktop:run
```

Licence: [GPL-3.0](LICENSE). The licences of the building blocks are in [licences/LICENCES.txt](licences/LICENCES.txt).

Made by **Aakash Sharma** · [@xskysharma on X](https://x.com/xskysharma)
