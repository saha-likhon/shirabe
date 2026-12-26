<p align="center"><img src="desktop/icons/256.png" width="112" alt="BBM-play"></p>
<h1 align="center">BBM-play</h1>
<p align="center">All your music in one app, without ads and without an account.<br>Android phones and tablets • Android TV • Windows 10 and 11 • Linux</p>

## Download

Open the [latest release](https://github.com/xskysharma/bbm-play/releases/latest) and choose the file for your device:

| Device | File |
| --- | --- |
| Android phone or tablet (Android 8 or newer) | `BBM-play-…-Android.apk` |
| Android TV, Google TV, Fire TV | `BBM-play-…-Android-TV.apk` |
| Windows 10 and 11 (Intel, AMD) | `BBM-play-…-Windows-x64-Setup.exe` |
| Windows 11 on Snapdragon | `BBM-play-…-Windows-ARM64-Setup.exe` |
| Ubuntu, Debian, Mint, Zorin | `BBM-play-…-Linux-x86_64.deb` |
| Any other Linux | `BBM-play-…-Linux-x86_64.AppImage` |

## What it does

**Music from everywhere**
- Songs, albums, artists, playlists, charts, new releases and moods from YouTube Music
- Lossless concerts in FLAC, many in 24-bit, from the Internet Archive
- 50,000 radio stations, some of them lossless
- Music files on your device, and your own Navidrome or Subsonic server
- Playlists brought over from Spotify and YouTube by link

**Sound**
- Studio with a ten-band equaliser, a parametric one, bass, clarity, width, room and more
- Measured corrections for 8,800 headphones
- No gap between songs, or a crossfade of up to 12 seconds
- Even loudness, and an untouched path for lossless files
- Slowed, sped up, higher or lower, 8D, and a sing-along mode

**Yours**
- Lyrics that follow the voice, with a search for every line
- Endless stations, sleep timer, downloads with cover and lyrics inside the file
- Your listening in numbers, counted on your device and seen by nobody else
- Android Auto, widget, media keys, small window, voice search
- Updates from inside the app, each checked before it is installed

## What to know

- YouTube Music itself is not lossless. BBM-play takes the best sound it offers, up to about 160 kbps Opus. Lossless sound comes from concerts, some radio stations, your files and your server.
- The app talks directly to the services it plays from. It has no server of its own, no advertising and no tracking.

## Build it yourself

JDK 21 and, for Android, the Android SDK.

```
./gradlew :android:assemblePhoneRelease :android:assembleTvRelease
./gradlew -Pdesktop :desktop:run
```

Licence: [GPL-3.0](LICENSE). The licences of the building blocks are in [licences/LICENCES.txt](licences/LICENCES.txt).
