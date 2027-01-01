# Changelog

All notable changes to Shirabe are documented here.
Download builds from [GitHub Releases](https://github.com/saha-likhon/shirabe/releases)
or the [website](https://getshirabe.asf.run).

## v1.3.2 — 2027-01-01

A big update: YouTube Music sign-in, radio back in Discover,
better lyrics, and a lot of fixes.

- Sign in to YouTube Music from Settings → Account, with sign out
- Radio is back, now in Discover
- Studio (Optional): a simple equalizer, off by default
- Explore is now Discover
- Lyrics match Bangla songs filed in Banglish, with poster
  preview in all styles and Bengali lyrics in Hind Siliguri
- Playlist import matches harder and keeps unmatched songs
- Playback retries with a different stream and resumes in place
- Earbuds cannot wake a closed app unless you allow it in Settings
- A playing song keeps playing when you swipe the app away
- Settings → Logs you can copy and share
- Library Newest sort and download resume

## v1.3.1 — 2026-12-31

- Library now has an **All songs** list: songs on your device,
  songs downloaded by Shirabe, and online songs you have played
  or liked, together in one playable list.
- Settings now has an **Add widget** option, and the home-screen
  widget loading is fixed.
- Fixed back navigation: Library → Settings → Back now returns
  to Library instead of Home, and Library no longer reopens
  Settings by itself.

## v1.2.1 — 2026-12-30

- Visualizer stays above navigation buttons, off by default.
- Lock-screen visualizer shows only when visualizer is on.
- Lock/notification seek resumes sound quickly.
- Audio under 1 minute excluded from library scans.
- Download no-stream/403/stuck-queue fixes.
- Smaller widget, clearer add guidance; vibration fixed.
- Reduced idle battery use — please report remaining drain.

## v1.2.0 — 2026-12-30

- Home cleaned up: Featured Mix, Year end bangers, one
  Bangladeshi Music album and normal suggestions; Trending,
  Because you listen to, More like and Video charts removed,
  non-music junk filtered.
- Symmetric visualizer: vocal/pitch beams in the centre, higher
  tones moving outward, bass pulsing at both far edges — an
  eye-like wave instead of random bars, in-app and floating.
- Cold start: branded splash + loading state instead of a blank
  white screen; first frame no longer waits on a blocking read.
- Home scrolling: fixed ghosting/overlap of rows over the header
  and featured card (opaque clipped surfaces, fade-only screen
  transitions).
- Album/artist pages: real title immediately, one spinner.
- Chart playlists such as Daily Top Music Videos now load their
  tracks (browse params + playlist fallback).

- Frosted glass blur: Liquid Glass surfaces blur the content
  behind them for real (Settings > Appearance).
- Cover colour: optional tinting of the whole app from the
  current album cover, off by default.
- Font choice: Inter, Plus Jakarta Sans, Hind Siliguri, system,
  serif or monospace across the app.
- Settings search with jump-to-option highlighting.
- Home now-playing card with elapsed/total time and seek slider.
- Animated heart burst when liking a song.
- Full-screen visualizer: bars now draw over the whole app
  screen, anchored to the bottom edge and rising over the
  content — no strip, no card, zero reserved layout space (the
  old strip left a blank gap above the mini-player while
  paused). Low alpha so text/controls stay readable, touches
  pass straight through, pause fades out, size setting is the
  max bar height. Frame-driven 60 fps animation with
  attack/release smoothing; the floating over-other-apps wave
  got the same smooth frame animation and pause fade, and only
  one visualizer ever draws at a time (in-app in foreground,
  floating in background).
- Sound Lab (Equalizer + Atelier > Sound): car mode EQ with
  Android Auto / car Bluetooth detection, manual toggle and a
  separate preset that restores normal tuning on disconnect;
  AutoEq headphone correction (bundled index of ~2,800
  oratory1990/crinacle models, 22 popular profiles offline,
  the rest fetched once from the free AutoEq repo and cached);
  draggable 5-band parametric EQ with saved presets; bass,
  clarity, stereo width and room controls.
- Listening modes: slowed + reverb, sped up, 8D panning and
  sing-along vocal reduction; night listening volume down to
  1% in 1% steps.
- Playlist import (Atelier > Discover > Import): paste a public
  Spotify, Apple Music, Deezer, Tidal or JioSaavn playlist/album
  link, or import a CSV file (title,artist columns). Tracks are
  matched into Shirabe with progress and a matched/not-found
  report, then played or saved as a local playlist.
- Movie soundtrack (Atelier > Discover > Movie, plus a Home
  chip): search a film name, get its soundtrack songs to play,
  queue or save as a playlist.
- Navidrome/Subsonic server (Atelier > Discover > Server):
  connect your own server with salted-token login, test the
  connection, search, browse newest albums and play or download
  your collection. The password stays on the phone; an https://
  server address is required.
- FLAC live concerts (Atelier > Discover > Concerts): search and
  browse free live recordings from the Internet Archive Live
  Music collection, stream FLAC tracks or download them.
- Downloads now embed cover art and lyrics into the file where
  the format allows (MP3 ID3 APIC/USLT, FLAC picture/comment);
  other formats get .lrc lyrics and cover sidecar files next to
  the download. Toggle in Settings > Playback.
- Queue list polish: Now Playing queue shows the count, marks
  the current song, auto-scrolls to it, and can clear upcoming
  songs in one tap (tap-to-jump, reorder and remove as before).
- Encrypted DNS (Settings > Playback, off by default): route app
  lookups through Cloudflare (1.1.1.1) or Google (8.8.8.8)
  DNS-over-HTTPS, with automatic fallback to system DNS if the
  encrypted resolver is unreachable.
- Home search pill now stays fixed under the header instead of
  clipping while scrolling.
- Feature ideas in this batch were inspired by the 1-wave
  player; all code is Shirabe's own implementation.
- Master preset (all effects off, restore on toggle off),
  lossless untouched path, Library Lossless/FLAC filter,
  bit depth / sample rate for local files, and USB DAC exact
  output with Android 14+ bit-perfect mixer attributes where
  the phone exposes them.

- Library sorting (artist, song, filename, time added, play
  count, sound quality), notification/lock-screen seek,
  AutoEq Bangladeshi-popular earbuds first incl. Hoco EQ34 Plus,
  visualizer opacity slider and real-audio rhythm sync.
- Online favorites stay in Online, offline favorites in Library.

## v1.1.0 — 2026-12-29

- Library shows the songs on your phone under All songs, Favorites,
  Recent, Device and Downloads, and remembers your selected tab and
  the song that was playing.
- Atelier tab gathers all tools in organized sections.
- 11 theme packs, accent colours, three player designs and a
  floating mini player.
- Lyrics share cards in 12 styles with Bengali and English
  typography; lyrics translation and romanization.
- Album, playlist and pasted-link downloads with queue, pause,
  resume and cancel.
- Smart playlists, folder browse, duplicate review, backup/restore,
  M3U8 and collection export, Rewind recap and listening stats.
- Waveform seek bar, resume position for long songs, playing
  indicator, A-B repeat, bookmarks and queue history.
- Android 7.0 support (Android 7.0–16).
- Transparent beat-reactive visualizer that no longer glitches on
  pause or seek, and a floating mini player/visualizer that never
  duplicates inside the app.
- Voice search from Home and Search using the system recognizer.
- Liquid Glass animation, clearer switch colours, and lyrics-card
  Share/Text buttons that always stay visible.
- In-app Logcat viewer (Settings > About) for bug reports.
- CI now runs unit tests and lint on every push.
- Separate Android TV build (Shirabe TV v1.0.0) with its own APK
  on the website and Releases page.

## v1.0.0 — 2026-12-28

- First stable release with permanent signing.
- Online streaming and offline device music in one library.
- Synced karaoke lyrics, SponsorBlock skip and stream fallback.
- Studio equalizer, live visualizer and home-screen widget.
- Offline downloads with resume, crossfade and More like this.
