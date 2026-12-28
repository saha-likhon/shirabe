# Shirabe — Build Plan

**Shirabe** (しらべ, "melody / tune") is a free, open-source **online music app for Android**.

- Package: `com.sahalikhon.shirabe`
- Stack: Kotlin, Jetpack Compose, Material 3, Media3 (ExoPlayer + MediaSession), MVVM
- License: GPL-3.0 (see `LICENSE`)
- References/credits: [Hibiki](https://github.com/paradox1905006/Hibiki),
  Metrolist and InnerTubeX (all GPL-3.0) — player-chain, parsing and
  InnerTube patterns adapted under GPL-3.0 and credited in README;
  download/stream approach informed by yt-dlp (Unlicense).
- Principles: no account required, no ads, no personal tracking.
  Anonymous usage stats are on by default with full disclosure in
  onboarding/Settings and an off switch anytime (see README Privacy
  for the exact payload). Library, playlists, liked songs,
  downloads, settings, and listening history stay on the device.

Features are built **in the order below**.

**Status (2026-12-28):** v1.0.0 released 2026-12-27. v1.1.0 is a
test build (not released) adding lyrics/similar/SponsorBlock/
JioSaavn fallback, download persistence, crossfade/gapless and the
disclosed anonymous stats above, plus the QA fixes listed in
PROGRESS.md. Nothing is called "working" until the GitHub Actions
build passes and Saha tests on his phone.

---

## Step 1 — Project skeleton ✅ (this step)

- [x] `PLAN.md` with all features in build order
- [x] Empty app: launcher icon, Material 3 theme (mint + lavender, from the icon),
      one placeholder screen, MVVM skeleton (`MainViewModel`)
- [x] GitHub Actions workflow that builds a debug APK on every push / manual run
      and uploads it as the `shirabe-debug-apk` artifact
- [x] GPL-3.0 `LICENSE`

**Done when:** the workflow is green and the debug APK installs and opens on a phone.

## Step 2 — Music source: our own InnerTube client ✅ decided

Source decided by Saha (2026-12-27): **our own InnerTube client** for YouTube Music,
written for Shirabe, with request/response shapes adapted from
InnerTubeX (GPL-3.0, credited in README).

- InnerTube client: search, home/browse, album/artist pages, song metadata,
  stream URL resolution (player endpoint), related/autoplay queue
- Optional **sign-in** with the user's YouTube/Google account (WebView login,
  cookies kept only on-device) so **likes** and account playlists can sync;
  the app must work fully signed-out
- Data models: `Song`, `Album`, `Artist`, `Playlist` (source-agnostic)
- Networking layer (OkHttp + kotlinx.serialization), error/empty states

**Done when:** real search results and a playable stream come back from InnerTube.

## Step 3 — Search & browse — implemented in code, untested

- Search screen: songs / albums / artists tabs, search suggestions, recent searches
- Home screen: recently played, quick picks / recommendations from the source
- Album screen and artist screen (top songs, albums, singles)
- Artwork loading with caching (Coil), shimmer/loading and error states
- Bottom navigation: Home · Search · Library (Material 3 navigation bar)

**Done when:** any song can be found and its album/artist pages open correctly.

## Step 4 — Playback core (Media3) — implemented in code, untested

- Media3 ExoPlayer in a foreground `MediaSessionService` (background playback)
- Play / pause / next / previous, seek bar, buffering indicator
- Queue: play next, add to queue, reorder, clear; shuffle and repeat (off/all/one)
- Gapless playback where the source allows it; crossfade later if feasible
- Mini player bar above the bottom navigation
- Full-screen Now Playing: artwork, title/artist, controls, queue access
- Media notification with artwork and controls; **lock-screen controls**
  (media session + lock-screen artwork, like Hibiki)
- **Video mode**: watch the song's video in the player (ExoPlayer video surface),
  switch audio/video without losing position
- **Visualizer**: live audio visualizer in Now Playing, floating mini-player
  visualizer, and lock-screen artwork visualizer (bars/waveform from the
  playing audio session), toggleable
- Audio focus handling, pause on headphone unplug, resume on reconnect
- Playback speed control; sleep timer

**Done when:** music keeps playing with the screen off and from the notification.

## Step 5 — Library (local, Room) — implemented in code, untested

- **Subscribe**: subscribe/follow artists (local list, account sync when
  signed in).
- **Likes**: like/unlike songs (local always; synced to the account when signed in)
- Listening history, recently played
- Playlists: create, rename, delete, **playlist edit** (add/remove/reorder songs,
  edit title/description/artwork), playlist artwork
- Follow artists / save albums
- Library screen with sorting (recent, name, most played) and in-library search
- Backup/export and import of library data (JSON file)

**Done when:** liked songs and playlists survive an app restart and an export/import round-trip.

## Step 6 — Synced lyrics — implemented in code, untested

- Fetch lyrics for the playing song; line-by-line sync with highlight and auto-scroll
- Word-by-word highlighting when the lyrics source provides word timings
- Tap a line to seek to it; plain (unsynced) lyrics fallback
- Lyrics cache so a song's lyrics work offline after first fetch

**Done when:** lyrics follow the song on time and tapping a line seeks correctly.

## Step 7 — Offline downloads — implemented in code, untested

- Download songs for offline playback (Media3 DownloadManager or own downloader)
- Downloads screen: progress, pause/resume/cancel, storage used, delete
- Download quality setting; Wi-Fi-only option
- Downloaded songs playable with no connection, including lyrics/artwork

**Done when:** a downloaded song plays fully in airplane mode.

## Step 8 — Equalizer & audio effects — implemented in code, untested

- Multi-band equalizer with presets (flat, bass boost, vocal, treble, …) and custom bands
- Bass boost / virtualizer / loudness where the device supports them
- Per-output memory (speaker vs. headphones) if feasible
- Settings persist across restarts

**Done when:** presets audibly change the sound and survive a restart.

## Step 9 — Look & feel — implemented in code, untested

- Material You dynamic color toggle; brand theme (mint/lavender) as default
- Light / dark / system theme; pure-black AMOLED option
- Player styles (artwork size/shape, background blur from artwork)
- English UI strings only (Bengali removed 2026-12-27 by Saha's decision)
- **Widgets**: home-screen widgets (mini player with controls, liked songs shortcut)
- **Quick Settings tile**: play/pause + now-playing tile in the QS panel
- **Original companion themes**: Shirabe's own mascot companion themes
  (mint/lavender companion artwork and matching color schemes, drawn for Shirabe —
  not copied from Hibiki), selectable in settings
- App shortcuts (search, liked songs, downloads)

**Done when:** theme/language changes apply instantly without restart.

## Step 10 — Android Auto & system integration — implemented in code, untested

- Android Auto browsing (library, playlists, search) via Media3 session
- Bluetooth / headset button handling, media-button resume
- Share a song link into Shirabe; open supported music links with Shirabe
- Scrobbling (Last.fm / ListenBrainz) as an optional, off-by-default integration

**Done when:** playback can be browsed and controlled from Android Auto.

## Step 11 — Modules / extensions (only if still wanted) — implemented in code, untested

- Optional installable modules that add extra sources or capabilities
- Module manager screen: install, enable/disable, remove, version check
- Strict sandboxing and permission model decided before any code

**Done when:** a sample module adds a source without changing the core app.

## Step 12 — Release readiness — implemented in code, untested

- In-app update check against GitHub Releases (optional, user-triggered)
- Release signing setup, R8/minify, per-ABI APKs (arm64 + universal)
- README with screenshots, feature list, build instructions; privacy policy page
- F-Droid metadata (fastlane) and submission
- Crash-free pass: rotation, process death, low-memory, Android 8–16 devices

**Done when:** a signed release APK is published on GitHub Releases.

---

## Out of scope (for now)

- Cloud sync beyond optional YouTube sign-in (Step 2), social features
- Ads, analytics, tracking of any kind
- Hosting or distributing music files — Shirabe only streams from the chosen source
- iOS / desktop versions

## Working rules

- One step at a time; stop and report after each step.
- Every step is verified by a real build (GitHub Actions) and, where behaviour is
  phone-only (background playback, notification, Android Auto), a phone test —
  a passing build alone is never called "working".
- Nothing is published or uploaded anywhere without Saha's approval.
- Inside this repo, do whatever is needed to finish each step without asking
  for permission or causing delay. Never touch anything outside this repo.
  (Saha's standing instruction for Shirabe, 2026-12-27.)
