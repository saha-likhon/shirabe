# Shirabe vs Hibiki — honest feature audit

> **Historical (2026-12-27 screenshot round).** Counts and tokens
> below predate the Figma redesign, onboarding, offline device music
> and the playback rounds; kept for reference, not current status.


Audited 2026-12-27 against Hibiki source (55 Kotlin files, 31,812 lines;
Shirabe 5,747 lines). Every PLAN.md feature marked:

- **complete** — implemented at comparable depth
- **basic** — code exists but shallow, fragile, or missing pieces
- **missing** — no code, whatever PLAN.md claims

**Totals (79 features, 2026-12-27 screenshot round): complete ~19 · basic ~48 · missing ~12** (lock/floating visualizer, loudness, in-library search moved out of missing; still untested on device).
Nothing here is phone-tested yet; "complete" means code depth, not proven
behaviour. Where Hibiki also lacks a feature, that is said plainly.

## Data / InnerTube / library / lyrics / downloads

| Feature | Shirabe | Evidence | Hibiki does better |
|---|---|---|---|
| InnerTube search | basic (albums/artists phone-empty, fixed, untested) | 3 filtered calls now parallel; album/artist list rows (no videoId) parsed via parseListItemCard — dropping them emptied those tabs; unfiltered fill if a tab empty. Still no continuation/playlists/videos | `searchDetailed`: merged ranking, diagnosis |
| InnerTube home | basic | FEmusic_home + continuation + charts fallback; shelves cached on disk (HomeCache) for instant render + background refresh, skeleton first load | `homeDetailed`: continuation, tiles, visitorData refresh |
| Album page | basic | `InnerTube.album`: header + items; no continuation/description/related | `browseTracks/getPlaylist`: params-aware, continuation paging, unavailable-track flags |
| Artist page | basic | `InnerTube.artist`: undifferentiated walk; no singles split, subscribers, related | Subscribed-artist library with subscriber counts; no dedicated artist model either |
| Stream resolution | basic+ (phone-failed, reworked, untested) | Phone test: no song played with ANDROID_MUSIC/ANDROID/WEB_REMIX chain. Now Hibiki chain: VISIONOS 1.02/1.04/Safari (guest, fresh visitorData, LOGIN_REQUIRED refresh+retry) -> ANDROID 20.10.38 -> WEB_REMIX+sts; per-client UA on player AND stream (UaDataSource fragment / download header); per-client failure reasons in UI+log; cache/single-flight/failure memory kept; sequential (no parallel race), ciphered skipped | Parallel client race, failed-client exclusion |
| Related/autoplay | basic (lazy, untested) | Tapped song resolves+plays alone; related/list tracks resolve lazily in background and append (preceding inserted in front); new tap cancels old jobs; row spinner while resolving. Was >60s tap-to-play | No public related API in Hibiki either |
| Sign-in | basic | Cookie in plain DataStore, SAPISID-presence only, hardcoded account-name fallback | `OnlineAuth`: visitorData/dataSyncId/session index, verified vs rejected states, account name/email |
| Likes sync | basic | `Repo.toggleLike`→`setLiked` only; no dislike, no account library fetch, failures swallowed | Like/dislike/none + account playlists/liked albums/library fetch |
| Subscribe sync | missing | `followArtist` writes Room only; no subscribe endpoint | `subscribe` endpoint + persisted subscriptions + feed |
| Search suggestions | basic | Real endpoint, but launch per keystroke, no debounce/cancel | Hibiki has no suggestions API — Shirabe ahead |
| Recent searches | missing | No storage anywhere | Hibiki also has none |
| Library likes (local) | complete | `Repo.toggleLike`, `Db.liked()` Flow by likedAt | Adds dislike state |
| History | complete | `recordPlay` playCount+lastPlayedAt, history 100, mostPlayed 50 | Caps recents at 30 — Shirabe richer |
| Playlists edit | basic | Create/rename/delete/add/remove/reorder; no description/artwork edit, no account sync | Account playlist create/delete/add/remove; local store also lacks reorder/description |
| Follow artists (local) | complete | `followArtist`, Flow, export/import | Account subscriptions sync on top |
| Save albums (local) | complete | `saveAlbum`, Flow, export/import | Reads account-saved albums; no local save |
| Library sorting | missing | Fixed DAO orders, no sort setting | 6 persisted sort orders |
| In-library search | complete | Library search field filters title/artist; All/Favorites/Recent chips | Hibiki also has none in audit |
| Export/import | basic | JSON round-trip; no downloads/settings, re-import duplicates playlists | Hibiki has no export/import — Shirabe ahead |
| Lyrics line-sync | basic | LRCLIB exact-match only; no search fallback/title cleaning/YTM lyrics | `Lyrics.kt` (1,355L): YTM + LRCLIB get→search, cleaned titles, sidecar/embedded/imported |
| Lyrics word-sync | missing | `LyricLine(timeMs,text)` only | Hibiki also line-only |
| Lyrics tap-to-seek | complete | Line click seeks, auto-scroll/highlight | Parity |
| Lyrics cache | complete | Room cache before network | Saved-file store + sidecar/embedded/manual import |
| Download progress | basic | Percent only, UI shows raw songId | Byte progress + titles + notifications |
| Download pause/resume | basic | Pause/cancel + Range resume; no Resume UI, no 403 refresh | `.part` file, chunked Range, 403 → fresh URL retry |
| Download quality | missing | Always max bitrate, no setting | No audio quality either; selectable video quality + muxed save |
| Wi-Fi-only downloads | basic | Checked once at start, no auto-resume | Hibiki has no Wi-Fi gate — Shirabe ahead |
| Offline playback | basic+ (device music, untested) | Prefers downloadPath; artwork remote, opaque `.audio` file. Device songs: READ_MEDIA_AUDIO/READ_EXTERNAL_STORAGE(maxSdk 32) runtime flow in Library>Device, MediaStore scan (title/artist/album/duration/album-art), content:// playback bypassing InnerTube, search + All/Favorites/Recent, folder/source filter basic (SAF tree→relative path; SD volume by path only) | Public Downloads via MediaStore, stored thumbnail, offline video |

## Player / audio / system

| Feature | Shirabe | Evidence | Hibiki does better |
|---|---|---|---|
| Background playback | complete | Foreground `MediaLibraryService`, wake mode, START_STICKY, persisted queue+position restore (Group 2, CI pending), expired-URL re-resolve once | Error skip to next track |
| Notification | complete | DefaultMediaNotification + metadata artwork; play restores persisted queue after process death (Group 2, CI pending) | Session alive while paused |
| Lock-screen controls/artwork | basic+ (screenshot round, untested) | LockScreenActivity: art/title/seek/transport/visualizer over keyguard, launched on screen-off while playing if enabled; OEM background-launch may block | Hibiki: + lyrics, theme |
| Queue play-next / add | complete | `playNext()`/`addToQueue()` | Pending-action queue before controller connects; expired-URL re-resolve |
| Queue reorder | basic | Up/down buttons, no drag | Hibiki has none — Shirabe ahead |
| Queue clear | missing | No function/UI | Hibiki also lacks it |
| Shuffle / repeat | complete | Controller flags synced + persisted/restored with queue (Group 2, CI pending) | Parity |
| Gapless | basic | One playlist; streams pre-resolved sequentially, no refresh | Ranged fetching, tuned LoadControl, retry instead of stall |
| Crossfade | missing | No code (PLAN: later) | Hibiki also has none |
| Mini player | basic+ | Art/title/artist, prev/play/next, progress bar, optional translucency, bottom FFT wave above it; Stitch dark/light tokens | Glass card, survives restore |
| Now Playing | complete- (untested) | Art, seek, chip row Up Next/±10s/Speed/Pitch±/Reverse(basic scrub), shuffle/repeat, like, lyrics/EQ/sleep/video, bottom visualizer | Art modes, dislike, true DSP reverse |
| Video mode | basic | Audio↔video swap keeping position; fixed 16:9, no quality/fullscreen/PiP, next track reverts | Merged video+audio streams, quality picker, fullscreen, gestures, audio fallback |
| Visualizer in-app | basic+ | PCM FFT, Beam/Box styles, static/Auto-RGB, size/speed settings, bottom wave on all main screens + Now Playing, preview in Settings | Post-EQ tap |
| Visualizer floating | basic (untested) | Overlay service, touch-through bottom wave over other apps while playing, permission flow in Settings | Parity-ish |
| Visualizer lock-screen | basic (untested) | BottomVisualizer inside LockScreenActivity, master switch gates it | Full-screen-intent launch |
| Audio focus | complete | `handleAudioFocus=true` | Parity |
| Headphone unplug | basic | Pauses on noisy; no resume-on-reconnect | Parity (also no reconnect-resume) |
| Speed | basic+ | 0.25–2x + pitch ±12 semitones (PlaybackParameters, persisted), reverse = basic seek-back scrub, not DSP | 0.25–4x, true reverse |
| Sleep timer | basic | Preset minutes, dies with ViewModel, no end-of-song | Service-owned persisted timer, custom up to 24h, end-of-song, countdown |
| EQ presets | basic+ | Built-in curves + device presets + saved custom presets, export/import JSON, save/reset, draggable curve | Quick bar, per-preset effects |
| EQ custom bands | basic+ | Draggable curve dots + sliders, named custom presets, preamp | Limiter |
| Bass boost / virtualizer | basic+ (Group 2, CI pending) | Sliders live-apply to attached effects + persist | Live DSP application + stereo widening |
| Loudness | basic | LoudnessEnhancer gain folded with preamp, live + persisted | DSP loudness in presets |
| Per-output EQ memory | missing | Single global prefs | Hibiki also has none |
| Android Auto | basic | Browse tree exists but items unresolved — Auto playback won't start; no search | No browse tree — Shirabe ahead on browsing |
| Bluetooth/media buttons | basic+ (Group 2, CI pending) | Receiver+session; service restores persisted queue on start/toggle (BT resumption untested on device) | Resumption rebuilds persisted queue for BT/system play |
| Share/open links | basic | Opens YTM/YT links, plays as "Shared song" no metadata; no share-out | Handles more link hosts; also no share-out |
| Scrobbling | missing | No code | Hibiki also has none |
| QS tile | basic+ (Group 2, CI pending) | Toggle restores persisted queue after process death; still optimistic flip, no long-press | Live controller tile, long-press |
| Widgets | basic | 1 widget; play restores persisted queue (Group 2), render state still in-memory, no progress/favorite | 4 widgets, progress/favorite/up-next/opacity, persisted render |

## UI / look / release

| Feature | Shirabe | Evidence | Hibiki does better |
|---|---|---|---|
| Skeleton/CI/APK artifact | basic | Debug APK workflow only; CI/phone test pending per PLAN | Shipped maturity: v0.5.59, fastlane changelogs (no CI in snapshot either) |
| Search tabs/suggestions | basic | Tabs+suggestions; no recents, hardcoded labels | Debounce, cached results restored, subscriber counts |
| Home recommendations | basic (untested) | Signed-out cards kept + charts fallback; disk cache renders instantly, skeleton while first load, empty-state never during loading | Hero card, greeting, shelf de-duplication |
| Album/artist screens | basic | Art/play-all/save/follow; no singles/description/subscribers/related | Generic browse tiles + persisted subscribe state |
| Artwork/shimmer/error | basic | Coil defaults; no placeholder/shimmer | Gradient placeholder, companion fallback, anti-flash (also no shimmer) |
| Bottom nav | complete | Online/Library/Equalizer like reference, settings gear, mini-player + bottom visualizer | Drawer destinations |
| Material You | complete | Approved Stitch tokens (dark #0F1115/#1A1D24, light #FAFAFA/white, teal accent, 12dp); dynamic color opt-in | Character recolor |
| Light/dark/AMOLED | complete | SYSTEM/LIGHT/DARK/AMOLED | No SYSTEM; deeper AMOLED blackening |
| Player styles/blur | missing | Fixed square artwork, no blur | 3 art modes, lyrics blur, visualizer styles |
| Language | English-only | Bengali (bn) removed by Saha's decision 2026-12-27: values-bn, language setting and locale wrapper deleted; Settings strings in resources (English) | English-only |
| Companion themes | removed | Removed entirely 2026-12-27 by Saha's decision: no Companion settings, accent variants, background artwork or launcher-icon picker; single teal accent #2D9D8F, default icon | 11 characters × expressions/greetings |
| App shortcuts | basic | 3 static, same icon; liked opens Library only | None — Shirabe ahead |
| Modules/extensions | missing | No manager/loader/sandbox despite PLAN step 11 | Hibiki also has none |
| Update check | basic+ | Auto-check pref (3h), last-checked shown, version compare message, manual check | Notification+snooze |
| Release signing/R8/per-ABI | basic | R8 on; no signingConfig, no ABI splits | Keystore/env signing V1+V2+V3 (also no per-ABI) |
| README/privacy | basic | 69 lines, no screenshots/privacy page | 421 lines, screenshots, release instructions, known limits |
| F-Droid metadata | missing | No fastlane/ | Full fastlane metadata + changelogs |
| Crash-free/rotation/process death | basic (untested) | Settings crashed on phone: createConfigurationContext lost Activity for rememberLauncherForActivityResult; now LocalizedContextWrapper keeps Activity chain. ScreenSmokeTest opens every screen (androidTest; CI assembleDebug does not run/compile it — assembleDebugAndroidTest compiles, connectedDebugAndroidTest runs). No crash reporter | Crash report on next launch, configChanges |

## Top gaps worth fixing first (impact vs effort)

1. **Stream resolution robustness** — cache, single-flight, real sts,
   failure memory, typed errors. Everything else sits on this.
2. **Queue persistence + playback resumption** — survives process death;
   fixes notification/BT/widget/tile dead-ends in one move.
3. **Visualizer via own PCM (FFT audio processor)** — drops RECORD_AUDIO,
   fixes session-0 tap, unlocks floating/lock-screen visualizers.
4. **Lock-screen activity** — art/transport/lyrics/visualizer; headline
   Hibiki feature, moderate effort once FFT exists.
5. **EQ live-apply bug + preset/band conflict** — small fix, audible win;
   then loudness.
6. **Sign-in depth + subscribe sync + account library** — visitorData,
   verified state, subscribe endpoint, liked/library fetch.
7. **Downloads: Resume UI, 403 refresh, byte progress + notification,
   artwork saved offline** — mostly wiring existing code.
8. **Android Auto item resolution** — browse tree already exists; resolving
   mediaIds makes it actually play.

## Priority order (Saha, 2026-12-27)

1. Green build, and songs actually play.
2. Stream resolution, queue persistence, EQ live-apply, FFT visualizer.
3. Lock screen, floating visualizer, sign-in + subscribe sync, downloads.
4. All other basic/missing Hibiki features.
Later: Android Auto, modules, F-Droid.
After each group: push, keep CI green, update this file.

## v1.1.0 additions (2026-12-28, static only)
Lyrics multi-source + karaoke, SponsorBlock skip, JioSaavn fallback,
download FGS + pending resume + no-splice meta, crossfade (fade
dip, default off), More like this (Last.fm user key / ListenBrainz).
Radio explicitly rejected by owner - not added.
