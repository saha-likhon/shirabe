# Shirabe 🎧

**Shirabe** (しらべ, "melody / tune") is a free, open-source **online music app for Android** —
streaming playback, synced lyrics, a studio equalizer, a live visualizer, offline downloads,
widgets and a quick-settings tile, in one fast, private app.

- Package: `com.sahalikhon.shirabe`
- Stack: Kotlin, Jetpack Compose, Material 3, Media3 (ExoPlayer + MediaSession), MVVM, Room
- License: [GPL-3.0](LICENSE)
- Music source: Shirabe's **own InnerTube client** for YouTube Music, written from scratch.
  Shirabe does not host or distribute any music.
- Privacy: no ads, no analytics, no tracking. Library, playlists, likes, downloads, settings
  and listening history stay on your device. Sign-in is optional; cookies are kept only
  on-device and the app works fully signed-out.

## Features

- Search songs / albums / artists, home shelves, album & artist pages, autoplay queue
- Streaming playback with queue, shuffle/repeat, seek, speed, sleep timer
- Background playback, media notification, **lock-screen controls** and artwork
- **Video mode** in the player, **live visualizer** (optional, asks permission only if enabled)
- **Synced lyrics** (LRCLIB) with tap-to-seek, plain fallback, offline cache
- Library: **likes**, history, playlists with full **playlist edit**, saved albums,
  followed artists, JSON export/import
- **Offline downloads** with progress/pause/cancel, Wi-Fi-only option
- **Equalizer** with presets, custom bands, bass boost and virtualizer
- Material You dynamic color, light/dark/AMOLED, **original Shirabe companion themes**,
  English + Bengali UI
- **Home-screen widget**, **Quick Settings tile**, app shortcuts
- **Android Auto** browsing (liked, playlists, recently played)
- Open shared YouTube Music links with Shirabe
- Optional in-app update check against GitHub Releases (only when you tap it)

See [PLAN.md](PLAN.md) for the full build plan and step status.

## Permissions

| Permission | Why |
|---|---|
| Internet / network state | Streaming, search, lyrics, downloads, Wi-Fi-only check |
| Foreground service (media playback) | Background playback + notification |
| Notifications | Playback controls notification |
| Wake lock | Keep playback running with the screen off |
| Record audio | **Only** for the visualizer, requested at runtime if you enable it |

## Build

```bash
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Or use GitHub Actions: every push to `main` builds a debug APK and uploads it as the
`shirabe-debug-apk` artifact (Actions tab → latest run → Artifacts).

Requirements: JDK 17, Android SDK platform 36.

## Disclaimer

Shirabe is not affiliated with YouTube or Google. Streaming uses the InnerTube protocol;
availability can change if the service changes. Use at your own responsibility.

## Credits

Shirabe is GPL-3.0. Where code is reused from
[Hibiki](https://github.com/paradox1905006/Hibiki) or
[Metrolist](https://github.com/mostafaalagamy/Metrolist), their license
headers are kept and they are credited here. The player client chain
(VISIONOS -> ANDROID -> WEB_REMIX, visitorData, per-client User-Agent)
and the signed-out Home parsing lessons are ported/adapted from Hibiki. Shirabe's name, icon and
companion characters are its own.
