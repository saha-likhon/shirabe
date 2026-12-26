<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="packaging/logo/1-wave-premium-dark.svg"><img src="packaging/logo/1-wave-premium.svg" width="260" alt="1-wave Premium"></picture></p>

<p align="center"><strong>All your music in one app, without ads and without an account.</strong><br>
Android phones and tablets · Android TV · Windows 10 and 11 · Linux<br>
Version 1.0.5 · Developed by Aakash Sharma</p>

## Download 1-wave 1.0.5

| Device | File |
| --- | --- |
| Android phone or tablet (Android 8 or newer) | [1-wave-1.0.5-Android.apk](https://github.com/xskysharma/1-wave/releases/download/v1.0.5/1-wave-1.0.5-Android.apk) |
| Android TV, Google TV, Fire TV | [1-wave-1.0.5-Android-TV.apk](https://github.com/xskysharma/1-wave/releases/download/v1.0.5/1-wave-1.0.5-Android-TV.apk) |
| Windows 10 and 11 (Intel, AMD) | [1-wave-1.0.5-Windows-x64-Setup.exe](https://github.com/xskysharma/1-wave/releases/download/v1.0.5/1-wave-1.0.5-Windows-x64-Setup.exe) |
| Windows 11 on Snapdragon | [1-wave-1.0.5-Windows-ARM64-Setup.exe](https://github.com/xskysharma/1-wave/releases/download/v1.0.5/1-wave-1.0.5-Windows-ARM64-Setup.exe) |
| Ubuntu, Debian, Mint, Zorin | [1-wave-1.0.5-Linux-x86_64.deb](https://github.com/xskysharma/1-wave/releases/download/v1.0.5/1-wave-1.0.5-Linux-x86_64.deb) |
| Any other Linux | [1-wave-1.0.5-Linux-x86_64.AppImage](https://github.com/xskysharma/1-wave/releases/download/v1.0.5/1-wave-1.0.5-Linux-x86_64.AppImage) |

All releases: https://github.com/xskysharma/1-wave/releases

## The interface

Frosted glass, soft colour that follows your music, and one calm design on every screen.

<table>
<tr>
<td width="50%" valign="top" align="center"><strong>Home</strong><br><br><img src="docs/images/android-home.jpg" width="100%" alt="1-wave Android Home with greeting, My station, Liked songs and Downloads"></td>
<td width="50%" valign="top" align="center"><strong>Settings</strong><br><br><img src="docs/images/android-settings.jpg" width="100%" alt="1-wave Android Settings with theme and colour choices"></td>
</tr>
<tr>
<td width="50%" valign="top" align="center"><strong>Floating search</strong><br><br><img src="docs/images/android-search.jpg" width="100%" alt="1-wave floating search with top hits and your library"></td>
<td width="50%" valign="top" align="center"><strong>About</strong><br><br><img src="docs/images/android-about.jpg" width="100%" alt="1-wave Premium About page, designed and developed by Aakash Sharma"></td>
</tr>
</table>

## What's new in 1.0.5

One design for every screen: phones of any shape, flips, folds, tablets, Android TV, Windows and Linux.

- **New name and logo: 1-wave Premium**, sharp at every size, set into an engraved capsule in the app itself.
- **New About page** in frosted glass, at the top of Settings.
- **Floating search** over the page on phones, Android TV, Windows and Linux: songs, pages, your library and links in one field.
- **3D touch**: buttons, cards and covers tilt under your touch and catch the light.
- **A wave of sound** moves behind the player and lies still when the music rests.
- **Your own files of some 80 file types**, including FLAC, ALAC, WavPack, DSD, MP3, AAC, Opus, WMA, AC3 and DTS.
- **Exact sound to a USB DAC** on Android 14 or later, without root.
- **Bring your music over** from Spotify, Apple Music, Deezer, Tidal and JioSaavn with a public link.
- **Downloads carry on by themselves** once you are back on Wi-Fi, and after the app was closed.
- **Floating player** on Android, Windows and Linux, plus lock screen and notification controls with full-size cover.

## Music from everywhere

- Songs, albums, artists, playlists, charts, new releases and moods from YouTube Music
- Lossless concerts in FLAC, many in 24-bit, from the Internet Archive
- 50,000 radio stations, some of them lossless
- Music files on your device, and your own Navidrome or Subsonic server
- Playlists brought over by link from Spotify, Apple Music, Deezer, Tidal, JioSaavn and YouTube

## Sound

- Studio with a ten-band equaliser, a parametric one, bass, clarity, width and room
- Measured corrections for 8,800 headphones
- No gap between songs, or a crossfade of up to 12 seconds
- Even loudness, and an untouched path for lossless files
- Exact USB DAC output on Android 14 or later
- Slowed, sped up, higher or lower, 8D, and a sing-along mode

## Yours

- One floating search for songs, pages and your own library, on every device
- Lyrics that follow the voice, with a search for every line
- Endless stations, sleep timer, downloads with cover and lyrics inside the file
- Android Auto, widget, small floating player, voice search
- Updates from inside the app, each checked before it is installed

## What to know

- YouTube Music itself is not lossless, up to about 160 kbps. True lossless comes from your own files, your own server, the FLAC concerts and FLAC radio stations.
- The app talks directly to the services it plays from. It has no server of its own, no advertising and no tracking.
- This is the app that was called BBM-play. It installs over the old version, and your library stays.

## Build it yourself

JDK 21 and, for Android, the Android SDK.

```
./gradlew :android:assemblePhoneRelease :android:assembleTvRelease
./gradlew -Pdesktop :desktop:run
```

Licence: [GPL-3.0](LICENSE). The licences of the building blocks are in [licences/LICENCES.txt](licences/LICENCES.txt).

Made by **Aakash Sharma** · [@xskysharma on X](https://x.com/xskysharma)
