<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="packaging/logo/1-wave-premium-dark.svg"><img src="packaging/logo/1-wave-premium.svg" width="260" alt="1-wave Premium"></picture></p>

<p align="center"><strong>All your music in one app, without ads and without an account.</strong><br>
Android phones and tablets · Android TV · Windows 10 and 11 · Linux<br>
Version 1.0.6 · Developed by Aakash Sharma</p>

## Download 1-wave

Open **[the newest release](https://github.com/xskysharma/1-wave/releases/latest)** and take the file for your device under **Assets**:

| Device | The file that ends in |
| --- | --- |
| Android phone or tablet (Android 8 or newer) | [Android.apk](https://github.com/xskysharma/1-wave/releases/latest) |
| Android TV, Google TV, Fire TV | [Android-TV.apk](https://github.com/xskysharma/1-wave/releases/latest) |
| Windows 10 and 11 (Intel, AMD) | [Windows-x64-Setup.exe](https://github.com/xskysharma/1-wave/releases/latest) |
| Windows 11 on Snapdragon | [Windows-ARM64-Setup.exe](https://github.com/xskysharma/1-wave/releases/latest) |
| Ubuntu, Debian, Mint, Zorin | [Linux-x86_64.deb](https://github.com/xskysharma/1-wave/releases/latest) |
| Any other Linux | [Linux-x86_64.AppImage](https://github.com/xskysharma/1-wave/releases/latest) |

Already have 1-wave? It offers the new version by itself.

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

## What's new in 1.0.6

- **Fixed:** the crash of the Windows and Linux app when the equaliser was open, the flashing between pages, and downloads on Windows that never finished.
- **Smaller downloads:** the Android app went from 101 MB to 44 MB.
- **Hinglish lyrics** for Punjabi, Hindi and Urdu songs: their own letters, Hinglish, or both together.
- **A floating glass bar** at the bottom of every app. It shrinks while you scroll, with search as its own round button.
- **A new player:** frosted 3D buttons, a switch between player, lyrics and queue, and Like within reach of your thumb.
- **It learns what you love**, on your device only, for your station and "New for you".
- **A new download manager** with speed, time left, pause, order and a folder of your choice.
- **A new Studio** and a true black look.
- **New settings** with glass icons, a page for each subject and a sidebar on large screens. Everything takes the right size for the screen by itself.
- **Swipe between sections** on phones: pages, the parts of the Studio, and your library.
- **A new search, a glass gear for the settings, and a small player on phones** in three shapes that opens the full player.
- **Android Auto** with your library, search, queue and a sound of its own for the car.
- **Sharp from small flip screens to 4K and 8K**, at the highest refresh rate your screen offers.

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
- Lyrics that follow the voice, in Hinglish too for Punjabi, Hindi and Urdu songs
- Endless stations, sleep timer, downloads with cover and lyrics inside the file
- Android Auto, widget, small floating player, voice search
- Updates that download in the background, each checked before it is installed, with a floating card to install them on phone, TV and computer
- A full-screen player on the lock screen of Android phones and tablets, with the cover as a wallpaper (needs "Display over other apps")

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
