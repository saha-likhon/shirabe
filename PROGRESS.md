# Shirabe progress

## v1.1.0 re-test fixes (2026-12-28, version 1.1.0 / code 10, NOT released)
Counted 19/19 re-test items addressed in code; static/CI only,
NOT phone-verified, no release published.
- [x] 1. Concert: honest "Find concerts" links, no false
  "No concert listings found" when unconfigured; Bandsintown
  app ID field in Settings > Playback & downloads, stored in
  settings and passed to ConcertRepo.
- [x] 2. Tablet: AdaptiveTwoPane wired at expanded width
  (>=840dp): current screen + embedded Now Playing detail pane,
  mini-player hidden in two-pane.
- [x] 3. Backup: export/import the 9 new settings
  (normalization, target dB, sleep fade, headphone x2, autoplay,
  haptics x2, resume-long); safe JsonPrimitive casts on import.
- [x] 4. Translation: stale translation cleared/gated on song
  change, CancellationException rethrown, gtx romanization read
  at index 2 or 3, MyMemory fallback receives detected source
  language (gtx probe).
- [x] 5. Collection export: playlist path uses the created SAF
  document's actual display name, null/wildcard mime falls back
  to extension mime, downloaded extension sniffed from actual
  format magic bytes (not always .m4a).
- [x] 6. Lyrics providers: Refresh button in Lyrics screen
  (force-refresh) and provider reorder refetches current song.
- [x] 7. Dynamic color: single DataStore store, SharedPreferences
  override removed, so backup restore works.
- [x] 8. M3 Expressive: heroShape on Now Playing artwork,
  pillShape on chips/transport, springSpec play-button scale.
- [x] 9. Onboarding network card + README network list name the
  anonymous stats server honestly; "Nothing else/no trackers"
  claim removed (stats disclosed, Settings toggle, no onboarding
  toggle).
- [x] 10. Downloads: unknown-length (no Content-Length) streams
  are no longer marked complete unless a known total was fully
  written; truncated partials stay for resume/retry.
- [x] 11. Widget respects the Dynamic color toggle (same
  DataStore pref; repaint on toggle).
- [x] 12. Headphone resume depends on unplug-pause: resume
  toggle disabled with explanation when pause is off, and
  turning pause off turns resume off.
- [x] 13. Sleep fade reads its toggle every tick; turning it
  off mid-fade restores volume immediately.
- [x] 14. Duplicate finder: permission message instead of a
  false "no duplicates", grouping runs on IO thread.
- [x] 15. Folder browse passes vm.deviceSongs as extraSongs
  (reloads when they change) and expanded songs are lazy items.
- [x] 16. Lyrics share card: font shrinks for long/wrapped
  lines and card height grows to fit, no footer overlap.
- [x] 17. Metadata edit: album-artist field hidden below
  Android 11 (API 30), where it cannot be saved.
- [x] 18. M3U export: empty library gives an honest message
  and creates no file.
- [x] 19. Normalization target slider (-23..-8 LUFS) in
  Settings when normalization is on.

## v1.1.0 test build (2026-12-28, versionCode 9, NOT released)
Owner approved plan Dec 28: free/unofficial APIs OK, NO radio.
- Lyrics: LRCLIB get -> LRCLIB search (scored) -> Lyrics.ovh plain;
  title/artist cleaning; karaoke word highlight in LyricsScreen.
- SponsorBlock auto-skip (sponsor/intro/outro/selfpromo/music_offtopic),
  Settings toggle default ON; outro-to-end seeks next.
- JioSaavn fallback stream (saavn.sumit.co primary, jiosaavn.com
  DES-decrypt secondary; strict title/duration match) when InnerTube
  fails: app resolve, queue restore, Android Auto, downloads.
  Settings toggle default ON.
- Download persistence: dataSync foreground service + notification,
  pending_downloads.json resumed on next launch, sidecar total-bytes
  meta prevents format splice on resume.
- Crossfade 0-12s setting, default OFF. Honest label: best-effort
  fade-out/fade-in volume dip (single Media3 player, no true overlap).
  Gapless queue playback is ExoPlayer default.
- More like this: Last.fm track.getSimilar with user-entered API key
  (Settings > Playback & downloads, no key hardcoded); keyless
  MusicBrainz -> ListenBrainz Labs similar as fallback. Results mapped
  through InnerTube search, shown in Now Playing.
- API live checks Dec 28 (curl): LRCLIB, Lyrics.ovh, SponsorBlock,
  saavn.sumit.co, jiosaavn.com api.php all responded; MusicBrainz was
  busy (graceful empty), ListenBrainz Labs endpoint exists.
- Static/CI only, NOT phone-verified. Release only after owner test.

### v1.1.0 features 1-27 wiring checklist (2026-12-28)
Counted 27/27 entries. UI wiring done in this pass; player/theme
features were already wired in PlaybackService/Theme. Static only,
NOT phone-verified, NOT pushed/released by this pass.
- [x] 1. Volume normalization / ReplayGain — Settings > Playback
  toggle (PlaybackService applies the gain).
- [x] 2. Lyrics share card — Lyrics screen "Share lyrics" button
  opens LyricsShareDialog; FileProvider + res/xml/file_paths.xml
  declared for cacheDir/shared_cards.
- [x] 3. Backup / restore (JSON v2) — Tools hub export/import via
  SAF (ShirabeBackup), merge-on-import with summary.
- [x] 4. Duplicate finder — Tools hub scan button +
  DuplicateReviewList (review only, deletes nothing).
- [x] 5. Local metadata edit — Tools hub device-song picker ->
  MetadataEditDialog, Android consent (IntentSender) retry.
- [x] 6. Sleep timer fade-out — Settings > Playback toggle.
- [x] 7. Smart playlists — Tools hub SmartPlaylistsSection,
  tap plays the playlist.
- [x] 8. Folder browse — Tools hub FolderBrowseList, play folder
  or single song.
- [x] 9. Headphone unplug pause / plug resume — Settings >
  Playback toggles (both).
- [x] 10. Dynamic color (Material You, opt-in) — Settings >
  Appearance DynamicColorToggle, mirrored to DataStore
  setDynamicColor; olive-lime stays default.
- [x] 11. M3U8 import/export — Tools hub SAF export of library +
  device songs, import as a new playlist with match counts.
- [x] 12. Widget dynamic/wallpaper colors — ShirabeWidgetProvider
  applyPalette, API 31+ system colors, olive-lime fallback.
- [x] 13. Rewind recap — Tools hub RewindRecapSection
  (month/year, share card).
- [x] 14. Lyrics translation + romanization — Lyrics screen
  controls; translated/romanized lines under synced karaoke and
  plain lyrics.
- [x] 15. Lyrics provider priority — Tools hub
  LyricsProviderPrioritySection (reorder persisted, applies to
  next fetch).
- [x] 16. Personalized autoplay — Settings > Playback toggle
  (on-device suggestions in PlaybackService).
- [x] 17. Concert info — Artist page ConcertInfoSection with
  fallback search links (no concert API key bundled, so links
  show until a key is configured).
- [x] 18. Music haptics — Settings > Playback toggle + intensity
  slider (0-100%).
- [x] 19. Tablet / large-screen adaptive layout — root content
  wrapped in AdaptiveContent (840dp cap, centred).
- [x] 20. Material 3 Expressive touches — ShirabeExpressive
  shapes already applied in Theme.
- [x] 21. Collection export — Tools hub OpenDocumentTree export
  to Artist/Album folders + M3U8, copied/skipped/failed counts.
- [x] 22. Paste-a-link download — PasteLinkBar in Tools hub and
  Search; album page "Download album" button
  (LinkDownloads.downloadAlbum).
- [x] 23. Android 7 support — minSdk 24, API 26+ calls guarded
  (pin widget, notification builder, vibration, dynamic color).
- [x] 24. Waveform seek bar — features/WaveformFeatures.kt:
  MediaExtractor/MediaCodec peak extraction for device/downloaded
  songs only (one decode at a time, 25 s deadline, strided PCM
  sampling, 120 bars), peaks cached in filesDir/waveforms by song
  id+size+duration; WaveformSeekBar in Now Playing (tap/drag,
  seek-on-release kept, olive-lime played bars), plain slider
  fallback for online songs / while peaks load.
- [x] 25. Resume position — features/ResumeFeatures.kt (JSON in
  SharedPreferences, max 200 songs): songs over 10 minutes save
  position every ~10 s while playing and on pause/track change,
  restore on explicit play (tap or queue jump); near-start/end
  clears the entry, finished songs cleared on auto-advance.
  Settings > Playback "Resume long songs" toggle, default ON.
- [x] 26. Playing indicator — features/PlayingIndicator.kt
  animated equalizer bars (still/muted when paused) overlaid on
  the current song's cover in App.kt SongRow (all lists) and in
  the Now Playing queue; current title bold olive-lime.
- [x] 27. Performance — ShirabeApp Coil ImageLoader (memory cache
  20% heap, 128 MB disk cache, cache headers not respected, no
  crossfade change); AppViewModel prefetches current+next queue
  covers (512px, deduped, https only) on play and track change;
  SongRow liked/resolving/current/playing are derivedStateOf
  booleans so rows recompose only when their own state flips,
  supporting text remembered; list keys were already stable
  (index+id). No behaviour change intended.
- Tools hub itself: Library > Tools chip -> Screen.Tools ->
  ToolsScreen (all sections above reachable from there).

## v1.0.0 release (2026-12-27, versionCode 8)
- Owner phone-tested run #115: online songs play (VISIONOS 0.1 +
  visitor rotation), Figma olive-lime UI, icon option 5, onboarding,
  offline device music. One visible bug: red "Search failed:
  StandaloneCoroutine was cancelled" over good results.
- Final A-Z round fixes: CancellationException never surfaces as an
  error (search/suggestions/album/artist/lyrics/home/playback/
  downloads; stale-result guards); Android Auto items resolve in
  onAddMediaItems; sign-in cookie excluded from backups
  (backup_rules + data_extraction_rules); notification permission
  asked only after onboarding; shared-link/shortcut intent not
  replayed on rotation; no double music-permission prompt after
  onboarding/Settings denial; dead back arrow on root screens;
  Liquid Glass toggle wired to mini-player/nav alpha; onboarding
  system-bar insets + step-2 back; search empty-state gated on
  loading; theme colour roles completed (no baseline purple),
  AMOLED cards/nav separate from true-black background; light
  window background (dark in values-night); removing the onboarding
  folder in Settings resets the offline source; 10 unused strings
  removed; README rewritten professionally (screenshots section
  ready under docs/screenshots/, template commented until the
  owner's screenshots arrive).
- Second audit pass fixes: backup also excludes WebView cookies +
  downloads folder; Android Auto meta-data (automotive_app_desc);
  cold-start restore resolves start song first, rest lazy, persist
  suppressed during restore, NEXT/PREV offset + stop guard, widget
  FGS placeholder while paused, Auto local: songs resolve; floating
  visualizer not sticky + only while playing; HLS manifest never
  saved as a download; download job unregister race; song-id path
  sanitising + shared-link id validation; 60 s stream-resolve
  deadline; transport cancellation rethrown; unused Wi-Fi permission
  dropped.
- Deferred (documented, post-v1): downloads die with process
  (needs FGS/WorkManager) and resume can splice a different format;
  exported PlaybackService ACTION_* intents / media-browser access
  callable by other apps (needs controller allowlist + token);
  service-side player-error recovery when UI is gone (ViewModel
  handles it while alive); speed/pitch + sleep timer live in
  ViewModel; lock-screen power-button relaunch suppression;
  Now Playing landscape/small-height clipping; sign-in WebView
  back/error/rotation state; EQ preset selection persistence and
  band-count refresh; lyrics auto-scroll vs manual scroll.
- Untested on owner's phone: this round's fixes, Android Auto
  playback, backup exclusion, permission timing. CI is the compiler
  (no local Gradle in sandbox).

---

## Historical log (pre-v1.0.0, superseded where noted below)

Updated: 2026-12-27 Group 2 (local commits, CI pending parent push)

## Done (verified)
- Full app implemented locally: 60 project files + assets-b64, own InnerTube
  client, playback, library/likes/playlists, lyrics, downloads, EQ,
  visualizer, widget, QS tile, sign-in, themes, video, sleep timer.
- PLAN.md matches Hibiki feature set incl. floating/lock-screen visualizer,
  subscribe; GPL reuse from Hibiki/Metrolist allowed with headers + credit.
- Repo github.com/saha-likhon/shirabe exists (public, main).
- Browser upload in progress: app/ landed (commits edd1237, 043adad);
  .github/ and gradle/ were still missing at last check 14:36.

## Not done
- ~~Full upload / green build~~ DONE: run #9 success 2026-12-27, artifact shirabe-debug-apk 23.6 MB, https://github.com/saha-likhon/shirabe/actions/runs/52089639440
- Updated README/PLAN (credits) upload.
- Pre-release APK / release.
- Phone test (Saha).

## Routes
- GitHub connector: connected as saha-likhon but write returns 403
  (repo not in app installation / no Contents+Workflows write).
- Working route: cloud browser signed in as saha-likhon, web upload.
- Local Gradle build impossible in sandbox (loopback blocked); CI is compiler.

## Resume
Check repo commits/tree, finish missing uploads via browser, watch Actions,
fix compile errors by uploading corrected files, repeat until green.

## Group 2 (implemented locally, NOT yet CI-verified)
- Stream: cache+expiry, single-flight, failure memory, typed errors,
  real cached sts, network retry, expired-URL re-resolve once.
- Queue persistence (QueueStore) + restore in PlaybackService;
  toggle/next/prev after process death restores then plays.
- EQ: bass/virtualizer live-apply; preset vs custom bands exclusive.
- FFT visualizer: own PCM processor + VisualizerBus; RECORD_AUDIO removed.
- Still basic: no parallel client race / cipher descramble; visualizer
  no styles, pre-EQ tap; widget render state in-memory; BT resumption
  and all Group 2 behaviour untested on device.

## Phone-test fixes (2026-12-27, untested on device, CI pending)
- Playback: Hibiki player chain VISIONOS(1.02/1.04/Safari, guest,
  fresh visitorData, LOGIN_REQUIRED refresh+retry) -> ANDROID
  20.10.38 -> WEB_REMIX+sts; per-client UA threaded to ExoPlayer
  (UaDataSource, fragment-encoded) and downloads; per-client failure
  reasons shown in UI + Logcat (ShirabeInnerTube).
- Settings crash: LocalizedContextWrapper keeps Activity chain
  (createConfigurationContext broke rememberLauncherForActivityResult).
- Home empty signed-out: keep playlist/mix cards + two-row songs,
  continuation once, FEmusic_charts fallback, visitorData bootstrap.
- ScreenSmokeTest (androidTest) opens all 13 screens + wrapper
  regression; CI assembleDebug does not compile/run it.
- CI #23 compile fixes: Regex escape, duplicate Dispatchers import,
  missing VisualizerBus import.

## Phone-test fixes round 2 (2026-12-27, untested on device, CI pending)
Songs play (CI #39 green). Fixes: (1) tap-to-play resolves only tapped
song, lazy background queue fill, cancel on new tap, row spinner;
(2) Home disk cache (HomeCache/DataStore) instant + background refresh,
skeleton first load, no empty-state while loading; (3) Albums/Artists
search tabs: album/artist list rows without videoId now parsed
(parseListItemCard), 3 filtered calls parallel, unfiltered fill;
(4) all Settings strings -> resources, 58 en + 58 bn, About credits
Hibiki/Metrolist; (5) nav/status bar colour + appearance flags per
theme incl. AMOLED black.

## 2026-12-27 screenshot round (Hibiki reference, local only, NOT pushed)
- CI #49 green for the 5 phone fixes (parent-verified).
- Bottom nav Online/Library/Equalizer, Online sign-in warning card, Library
  greeting/Device/Downloads + All/Favorites/Recent + in-library search,
  mini-player prev+progress, bottom Beam/Box visualizer (static/RGB,
  size/speed), Now Playing chip row (Up Next/±10s/Speed/Pitch/Reverse-basic),
  EQ draggable curve + built-in/device/custom presets + export/import/save/
  reset + Preamp/Bass/Virtualizer/Loudness, Settings hub sections
  (Companion/Appearance/Visualizer/Lock screen/Widgets/Library folders/
  Updates/About + Account/Backup), companion bg opacity,
  launcher-icon aliases, Liquid Glass (basic translucency),
  LockScreenActivity + FloatingVisualizerService wired in PlaybackService.
- 178 strings en+bn at that point; Bengali removed 2026-12-27 by Saha's
  decision (English-only: values-bn, language setting, locale wrapper
  deleted). aapt2 resource compile OK; no Gradle/device test.

## 2026-12-27 offline device music (local only, NOT pushed)
- Saha: app took no permission for songs on the phone, so none showed.
- Manifest READ_MEDIA_AUDIO + READ_EXTERNAL_STORAGE (maxSdkVersion 32);
  Library Device tab runtime request (rationale card + Allow button,
  re-scan on grant, Rescan button), MediaStore.Audio scan
  (IS_MUSIC, title/artist/album/duration/album-art URI), device count,
  in-library search + All/Favorites/Recent over device songs.
- Device songs are Song(id="local:<id>", localUri=content://…):
  resolveUri/queue-restore return the content URI directly (InnerTube
  resolver never invoked), single local tap fetches no related tracks,
  likes stay local (no setLiked sync), Download hidden/guarded,
  localUri persisted in queue. Library folders selected-only +
  Internal/SD-card source honoured best-effort via RELATIVE_PATH /
  VOLUME_NAME (path-only across volumes = basic).
- English strings only. No Gradle/device test; CI pending push.

## 2026-12-27 Stitch design approved + retheme (local only, NOT pushed)
- Saha approved Google Stitch design: mature dark premium + light mode
  (Lovable preview rejected as too cartoonish; credits out).
- Tokens: dark bg #0F1115, surface #1A1D24, accent teal #2D9D8F/#32A193,
  white/gray text; light #FAFAFA/white/dark text, same accent; AMOLED
  true black. Flat Material You, 12dp shape system, no pastel gradients.
- Companion = subtle accent variant only (surfaces fixed); mascot removed
  from Library greeting, stays in Companion settings + app icon.
  Search/artwork corners capped 12dp (circular artist art kept).
- Checks: no hardcoded colours outside ui/theme, no gradients, brace/
  import clean, XML well-formed, aapt2 compile+link OK (package attr
  supplied in /tmp manifest copy). No Gradle/device test; CI pending.

## 2026-12-27 Companion feature removed (local only, NOT pushed)
- Saha: "companion eda bad de feature ta" — Companion removed entirely.
- Deleted: Settings Companion row/section (palette, background artwork +
  opacity, launcher-icon picker), CompanionTheme enum + companion/
  companionThemeUi/companionBgOpacity/launcherIcon prefs + setters,
  accent variants (single teal #2D9D8F kept), CompanionBackground,
  companion/launcher strings. Settings subtitle no longer mentions it.
- App icon (shirabe_icon) kept as branding in Home header/About/lock
  screen (string renamed mascot_desc -> app_icon_desc).
- Launcher aliases kept in manifest (disabled); MainActivity resets to
  the default component on launch so upgraded installs that had a
  companion-coloured alias enabled return to the default icon and never
  lose the launcher entry.
- No Gradle/device test; CI pending push.

## Crash hardening (2026-12-27 ~18:46 Dhaka, phone crash after ~2 min playback)
- No stacktrace available; hardened likely culprits: FFT analysis wrapped
  (never breaks audio path) + sampleRate/channel/NaN bounds; lock-screen
  launch throttled 30s and activity finishes on screen-off (no relaunch
  loop); screen-off receiver registered once (was re-registered on every
  widget/tile command); floating visualizer start/stop only on state
  change (was startService every 5s); periodic tick + queue persist +
  effects attach guarded.
- New CrashLog: uncaught exceptions appended to filesDir/crash.log
  (64KB cap, chained handler), installed in MainActivity + PlaybackService.
  About-screen display not added yet.
- Note: these changes were swept into commit 1a0e14f (Companion removal)
  by concurrent work; tree clean after.

## 2026-12-27 Figma redesign + onboarding + offline permission (local, NOT pushed)
- Saha approved Figma Make "Shirabe UI Preview" (Online icon changed
  Home -> globe). Implemented its identity across Light/Dark/AMOLED:
  olive-black dark bg #10110F, surface/card #20221E, lime accent
  #D7FA77, on-accent #171F0B, text #F4F5EF / #ADB0A7, line
  #30332B, wave #454C38, glass #161814 at 93% alpha; light bg
  #FAFBF6, surface #E9EDE3, accent fill #CBE96B, accent mark/text
  #426119, on-accent #1D2C09, text #191D16 / #52594B, line
  #D7DCCF, wave #B8C1AC, glass #F6F8EF at 93%. AMOLED true black +
  dark accent/text. (Exact values inspected from the Figma Make
  generated code 2026-12-27, replacing the first coherent set;
  container levels Figma does not name are derived tonal steps.)
  Radii: featured/artwork 16dp, shelf artwork + mini-player 12dp,
  tiles/nav 8dp, mini-player artwork 6dp, chips/pills full.
  Greeting: Jakarta 800, -0.045em tracking.
- Typography bundled: Plus Jakarta Sans Bold/ExtraBold headlines
  (tight tracking), Inter Medium-SemiBold-Bold-ExtraBold UI/body
  (res/font, OFL licences in assets/licenses). Shapes 8/12/16/20/28.
- Bottom nav Online icon = Language (globe); glass nav bar and
  floating rounded glass mini-player. No feature removed.
- New app icon (Saha selected option 5 of 5, 2026-12-27): chibi
  girl, white/lime headphones, lime star, dark olive glow.
  Replaced everywhere: adaptive launcher (artwork at 80% with
  feathered edges over #171C0A so masks do not double-crop;
  character inside safe zone), legacy mipmap densities + round,
  in-app branding (Home header, onboarding Welcome, About, lock
  screen). Old lavender/mint/starlight/rose alias icons deleted;
  the disabled alias components now point at the new icon so
  upgraded installs keep a launcher entry. Notification/widget/
  shortcut keep the monochrome music-note vector (small-icon
  silhouette requirement).
- Offline songs fix: permission asked on app launch (all-audio
  choice) and on every Library visit until granted (denial no longer
  suppresses re-asking; once per visit, no loop); prominent Library
  permission card with Allow + Open app settings; songs list no
  longer hidden behind the card; granted-but-empty shows message +
  Rescan. MediaStore query no longer IS_MUSIC-only (hid real songs);
  excludes ringtone/alarm/notification only.
- First-launch onboarding (own wording): Welcome/terms cards
  (online/offline, privacy, permissions, EQ/visualizer, as-is,
  GPL-3.0) with "Sounds good — start listening", then source choice:
  "Just one folder" (SAF OpenDocumentTree, persistable permission,
  recursive DocumentsContract scan, playable content URIs) /
  "Every song on this phone" (Allow all audio -> permission +
  MediaStore scan) / "Skip for now". Persisted in DataStore
  (onboarding_accepted, music_source_choice, onboarding_folder_uri);
  existing installs see it once. Same choice changeable in
  Settings > Library; terms re-readable in Settings > About.
- versionCode 2 -> 3 (versionName stays 1.0.0).
- Static checks only: XML well-formed, brace scan clean, no
  teal/Stitch leftovers in code, font files verified TrueType.
  No Gradle/device test (sandbox loopback blocked); CI + Saha phone
  test pending. Untested: onboarding flow, folder picker/persistable
  permission, permission dialogs, device-song scan/playback, new
  theme/font rendering in all modes.

## Playback source-error fix (2026-12-27 evening, run #113 phone test)
- Phone evidence: search/songs load, tap -> mini-player + "Playback
  error: Source error", Now Playing 0:00/0:00, play does nothing.
  Stream resolution returned a URL the player rejected (403-class),
  and recovery was broken: retry-once flag never reset and the retry
  re-resolved through the SAME client chain, so it got the same kind
  of dead URL and then showed the bare error.
- Fix: every candidate stream is probed before use (ranged GET of
  first 1 KB with the exact client User-Agent; 200/206 required),
  trying up to 3 formats per client, then the next client. Audio
  preference is now itag 140 (AAC) before 251 (Opus/WebM). Chain
  gained ANDROID_VR and IOS guest clients between VISIONOS variants
  and ANDROID/WEB_REMIX. Stream cache TTL capped at 30 minutes.
  UA fragment encoding uses %20 (not '+').
- Player error recovery: up to 2 automatic retries, each excluding
  every client that already failed for that song; failure memory
  cleared when playback starts. Final error message includes the
  ExoPlayer error code name, HTTP status when present, and clients
  tried.
- UI: bottom FFT visualizer hidden while idle/paused (was a row of
  green dots above the mini-player); Now Playing chip row end
  padding so the last chip is fully visible when scrolled.
- versionCode 3 -> 4. Static checks only; CI + phone test pending.
  Untested: actual playback of online songs, probe behaviour on
  Saha's network, ANDROID_VR/IOS client acceptance, retry path,
  visualizer hide/show, chip scroll.
- Audit sweep same round (owner: fix all problems): MODIFY_AUDIO_
  SETTINGS added (EQ/bass/virtualizer/loudness were silently dead),
  ACCESS_WIFI_STATE added, unused USE_FULL_SCREEN_INTENT removed;
  dead back button on root screens fixed (canGoBack); cold-start
  share/shortcut intents no longer lost (viewModels delegate);
  sign-out clears WebView cookies; album/artist load failure shows
  Retry instead of endless spinner; lock screen keeps screen on
  only while playing; Library respects onboarding Skip (no
  permission nag); search/suggest/album/artist/lyrics jobs cancel
  stale results; EQ device preset no longer flattens curve;
  add-to-playlist dialog scrolls; Settings library-source changes
  rescan and folder mode scans every chosen folder; downloads:
  duplicate/already-downloaded guard, title shown, Resume button,
  416 treated as complete, failed resolve shows Failed; corrupt
  downloaded file no longer retry-loops (streams instead); queue
  fill/error-retry races re-check current song; folder-song
  localUri survives queue persist/restore (metadata extras);
  notification tap opens app (session activity); widget/tile cold
  start posts placeholder foreground notification within deadline;
  search query/tab survive rotation; search empty state + lyrics
  retry; folder scan guard 500->5000 dirs, .mp4 needs audio MIME,
  folder song ids are SHA-256 based.
- Found but NOT fixed this round (bigger/riskier, needs own round):
  downloads still die with process (needs FGS/WorkManager);
  Android Auto browse items still cannot start playback (needs
  onAddMediaItems resolution); exported service custom actions;
  cookie in backups (needs backup rules); widget/tile stale after
  process death; queue-save ordering races; Now Playing small-
  height clipping; notification permission asked before onboarding.

## Playback round 2 (2026-12-27 night, local, CI pending)
- Phone evidence run #114: all guest clients LOGIN_REQUIRED (bot
  check), WEB_REMIX ciphered only.
- Fixes: persisted visitorData (visitor_id endpoint bootstrap, sent
  in context + X-Goog-Visitor-Id, reused across launches); player
  calls for guest clients go to www.youtube.com with numeric
  X-YouTube-Client-Name; VISIONOS Safari UA (yt-dlp current);
  IOS_PRODUCER fallback; WEB_SAFARI HLS manifest fallback
  (media3-exoplayer-hls); TVHTML5/WEB_REMIX ciphered formats
  deciphered with yt-dlp EJS solver in locked-down WebView
  (assets/ytsolver: yt.solver.core.js Unlicense, meriyah ISC,
  astring MIT), probe-verified before play; signed-in cookie
  clients (WEB_REMIX, TVHTML5) tried first when signed in.
- Sandbox client tests (datacenter IP, not owner's): VISIONOS,
  ANDROID_VR, IOS, ANDROID, IOS_PRODUCER returned plain formats,
  probe 206; WEB_REMIX/TVHTML5 ciphered, deciphered URLs still
  403 (PO token); WEB_SAFARI HLS manifest 200.
- Error UI shortened (max 3 lines, sign-in hint); full detail in
  Logcat tag ShirabeInnerTube.
- Untested on owner's phone: everything above, esp. whether
  persisted visitorData clears the bot check on his network.
  Fallback if IP-level block persists: sign in (Settings > Account).
- Round 2b (Metrolist/InnerTubeX research): VISIONOS 0.1 primary
  profile (music host), Connection: close on guest attempts,
  visitor rotation via sw.js_data (up to 3) on LOGIN_REQUIRED/
  UNPLAYABLE, probe past 1.2 MB, IOS_PRODUCER 0.10 itag-18 last
  resort. Sandbox: VISIONOS 0.1 OK plain audio, probes 206 at
  0 and 1.2 MB; IOS_PRODUCER 0.10 OK itag 18 direct.

## Crash-loop fix (2026-12-27 night, run #115 phone evidence)
- Owner: ~10 min playback OK, then app crashes on every entry.
- Root cause: queue restore read `player.mediaItemCount` on the IO
  dispatcher; ExoPlayer throws IllegalStateException off its
  application thread. Only triggers once a queue is persisted (after
  playing), so every later launch crash-looped. Same wrong-thread
  reads in floating-visualizer sync and delayed-stop checks.
- Fixes: all player reads on Main; restore fully guarded; service
  scope has CoroutineExceptionHandler; DataStore corruption handlers
  (settings/queue/home) reset to defaults; Settings flow + all
  cold-start collectors fail-safe to defaults (onboarding gate can
  no longer hang); Settings writes best-effort; queue load validates
  and caps; Application class installs CrashLog before any screen;
  Settings > About shows last crash log with copy/share/clear.
- Long-playback hardening: bounded songCache (2000), capped lazy
  queue fill (150+50), capped failure/solver caches, persisted
  queue capped at 500, position save every 10 s. FFT processor was
  already bounded/guarded; stream cache already capped at 64.
- versionCode 7, versionName 1.0.0. Phone-untested until owner test.

## Stats + admin dashboard (2026-12-28, in v1.1.0 test build)
- Your Stats page (Library chip + Settings): total plays, listening
  time, last 7/30 days, top songs/artists — local play_events table
  (Room v2, additive migration 1->2). Pre-stats play counts seeded
  locally (never uploaded, listening time estimated).
- Anonymous usage stats ON by default, disclosed in onboarding +
  Settings > Anonymous stats, toggle off anytime, resettable random
  install ID. Sent: install ID, play counts, listening seconds,
  song title/artist/id, app version, country (locale), Android
  version. Never name/email/phone. Batched, throttled 1h, queued
  offline, dropped after 5 failed attempts.
- Backend in stats/: Cloudflare Worker + D1 (POST /v1/events,
  GET /api/summary bearer ADMIN_PASSWORD, GET /admin dashboard).
  Deployed as shirabe-stats Worker; app STATS_ENDPOINT points at it.
- README/website/onboarding wording corrected: "no personal
  tracking", stats disclosed. No radio (owner rejected).
- Phone-untested until owner test; no release published.
- Phone-reported fixes (Saha video 2026-12-28 09:37, static-verified
  only, awaiting his retest): visualizer lag — 512-frame window,
  ~60 fps publish, instant attack/faster release, preallocated
  analysis buffers, draw-phase state read (no recomposition storm);
  Now Playing seek glitch — seek bar isolated in its own composable,
  frame-interpolated thumb, seek once on release with no snap-back,
  fixed-width tabular time labels, fixed-height title block.

## v1.1.0 QA checklist (2026-12-28, static verification only)

Version stays 1.1.0 / versionCode 9, test build, no release
published. Nothing below is phone-verified; Saha's phone test is
still the ground truth for every item.

### A. Manifest / security — 6 fixed
- [x] A-F4 PlaybackService controller allowlist (own package,
  system UI, Bluetooth, Android Auto) + per-install token required
  on custom ACTION_* intents.
- [x] A-F3 Backup rules (cloud + device transfer) exclude settings/
  queue/home DataStores, Room DB (+wal/shm/journal), pending
  downloads, crash log, service token, WebView data, downloads.
- [x] A-F5 DownloadService onTimeout stops foreground + self.
- [x] A-F6 Dead launcher activity-aliases removed; ui-tooling-preview
  dependency removed. (`assets-b64/` still in repo: push tooling
  cannot delete files; see Remaining.)
- [x] G-F6 HTTPS-only stream/artwork URLs (parser sanitisation,
  http upgraded, widget refuses non-https).
- [x] Lock-screen player gated only by its own setting.

### B. Playback — 12 fixed
- [x] B-F1 Queue-restore generation token aborts on queue change.
- [x] B-F4 Queue-fill generation token (superseded tap cannot append).
- [x] B-F3 InnerTube per-client runCatching + safe JSON casts.
- [x] B-F5 Visitor rotation only on LOGIN_REQUIRED; good visitor
  never overwritten by a failed rotation.
- [x] B-F2 Player-error recovery in the service (works UI-less);
  UI only shows a delayed message if still not playing.
- [x] B-F6 Stream-cache expiry from expire param; HLS TTL 5 min;
  expired URLs never cached.
- [x] B-F7 JioSaavn candidates probed (https, ranged GET,
  audio content type) best-first.
- [x] B-F10 JioSaavn strict match (duration ±6s verified, artist
  overlap required, non-exact title needs both).
- [x] B-F12 Queue persist single-writer + latest-wins snapshots.
- [x] B-F13 SponsorBlock repeat-one guard + category whitelist.
- [x] B-F16 Play-count recorded once; stats checkpoint identity
  token; onDestroy flush before scope cancel.
- [x] B-F18 Error-retry cap time-based (3/song/5min), respects
  playWhenReady.

### C. Data / similar — 3 fixed
- [x] C9 Similar tries up to 4 ranked MusicBrainz recording IDs,
  studio/length preferred over live/remix/cover variants.
- [x] E12 Download 416 with no metadata restarts instead of
  marking a truncated file complete.
- [x] E13 Wi-Fi-only downloads persist as pending before the Wi-Fi
  check, resume on connectivity/launch, no "failed" toast.

### D. Stats / disclosure — 8 fixed
- [x] Full honest disclosure (random install ID, per-event UUID,
  songId incl. "local" marker, title/artist incl. device songs,
  exact startedAt, listened seconds, app/Android version, locale
  country) in Settings (full), About, stats README/worker header.
  Per Saha 2026-12-28: no stats disclosure/toggle in onboarding;
  README/website carry one short line only (see Release update).
- [x] Settings stats toggle (default on).
- [x] Toggle-off purges unsent queue; off-period plays are marked
  never-send at birth and never upload later.
- [x] Reset install ID purges unsent queue first.
- [x] Event UUID idempotency client + server (partial unique index,
  INSERT OR IGNORE, song_plays trigger, in-batch dedupe, accepted
  counts real inserts). Worker redeployed 2026-12-28 with D1
  binding + ADMIN_PASSWORD secret preserved; health check OK.
- [x] Seeding gated by persisted flag inside a Room transaction.
- [x] Stats send/purge/reset/seed serialised by one mutex.
- [x] QA test event (installId qa-audit-20261228-test) deleted
  from D1 incl. aggregate/install/rate rows; verified zero rows.

### E. Home / search — 5 fixed
- [x] F-F1 Offline vs empty distinguished (OfflineException) for
  home/search/album/artist.
- [x] F-F4 Per-screen loading/error + generation; loadHome guard.
- [x] F-F5 Search debounce 300ms, searchedQuery empty-state,
  clear button clears results/suggestions/error.
- [x] F-F7 Home cache timestamped; sign-out clears memory + disk
  cache and reloads as guest.
- [x] Home/search refresh guarded while loading.

### F. UI — 24 fixed
- [x] Library folder-mode hides dead source controls; selected-
  folders empty shows empty list + choose-folder prompt.
- [x] Library permission respects Skip, asked once (saveable).
- [x] Negative preamp is real PCM attenuation (-12..+12 honest).
- [x] Visualizer reserves height while paused (no layout shove).
- [x] Duplicate LazyColumn/LazyRow keys index-qualified everywhere.
- [x] Hardcoded version replaced by BuildConfig.VERSION_NAME
  (single source; buildConfig enabled).
- [x] Auto-update copy honest (≤1 check/3h while used, message
  only, nothing auto-downloads/installs).
- [x] EQ preset identity persisted; band count/presets/range
  re-queried when playback starts.
- [x] EQ import respects unit field, feedback toast, imported
  named preset saved; export writes unit=millibels.
- [x] EQ save dialog: blank disabled, duplicate overwrite warning,
  delete selected custom preset.
- [x] EQ controls disabled while EQ is off; subtitle honest.
- [x] Dynamic color disabled with note in AMOLED theme.
- [x] Lyrics fixed line height, speed-aware interpolation,
  autoscroll pauses 5s on manual drag.
- [x] Seek thumb speed-aware; slider disabled when duration unknown.
- [x] FFT analysis on worker thread with reused/double-buffered
  arrays (audio thread only copies samples).
- [x] Floating visualizer follows prefs live, stops when toggled off.
- [x] Widget dark-olive background, readable text, body tap opens
  app, sampled https artwork decode with byte cap.
- [x] Settings/Stats back arrows; per-section scroll saveable.
- [x] Album/artist empty states.
- [x] Downloads waiting state has no Resume (auto-resume note);
  delete download asks for confirmation.
- [x] Now Playing hides download/video for device songs; sleep
  timer shows selected check.
- [x] Sign-in WebView loading bar + main-frame error with Retry.
- [x] Onboarding sticky bottom action; network-contacts card.
- [x] Stats rows padding fixed (no double section padding, rank
  column aligned). Low: widgets pin button, sign-in card dismiss
  persisted, theme-flash mitigation (bounded sync prefs read).

### G. Credits / docs — 3 fixed
- [x] G-F2 Network disclosure list in README + onboarding +
  Settings/About + website FAQ.
- [x] G-F8 InnerTubeX + yt-dlp credits added below the verbatim
  credits block (README, About string, website footer).
- [x] PLAN.md wording corrected (stats disclosed default-on,
  Hibiki/Metrolist/InnerTubeX adapted GPL, yt-dlp informed).

### Remaining (honest)
- Phone verification of everything above: pending Saha's test.
  Especially: service error recovery, SponsorBlock repeat-one,
  Wi-Fi download resume, EQ/preamp audibility, widget, floating
  visualizer, stats purge/off behaviour, sign-in WebView.
- `assets-b64/` (13 .b64 files) still in repo: the push tool
  cannot delete files and per-file delete would need 13 separate
  approvals; remove in one manual commit when convenient.
- Stats worker migration (event_uuid column/index/trigger) applies
  lazily on first ingest after redeploy; not yet exercised by a
  real event (no test event was sent on purpose).

### Release update (2026-12-28, Saha)
- Fresh launch plan (Saha, 2026-12-28): delete old v1.0.0
  release + tag, publish ONE new permanently-signed v1.0.0
  (versionName 1.0.0, versionCode 9) with all v1.1 features +
  QA fixes. CI GREEN run #149
  (https://github.com/saha-likhon/shirabe/actions/runs/52248922074).
  Permanent signing approved; secret SHIRABE_KEYSTORE_PASSWORD
  added. Env-based release signingConfig committed (fallback
  debug). Workflow files cannot be pushed by the connector
  (403 on .github/workflows/*); ready-to-paste workflow YAML
  is in signing-workflows/ (build.yml.txt, keystore.yml.txt)
  for browser commit, then run "Generate release keystore"
  workflow_dispatch once (it commits the encrypted keystore),
  then CI builds signed release APK artifact
  shirabe-release-apk with cert fingerprint printed.
- README/website stats wording trimmed to one short line
  ("No ads, no personal tracking. Anonymous usage stats can be
  turned off in Settings."); stats disclosure removed from
  onboarding entirely (card + toggle); full clear disclosure +
  default-on toggle remain in Settings > Anonymous stats.

### Paste-link download stall fix (2026-12-28 phone bug)
- Root cause: single plain GET to googlevideo throttled to a drip
  (stuck Downloading 1%); UI rememberCoroutineScope could also
  cancel downloads when leaving Tools/Search.
- Fix: 1 MiB chunked Range transfer, 20s read timeout, 3 attempts
  with fresh stream URL + resume, detached manager/link scopes,
  Failed reason + Retry button, share-text URL extraction,
  related->search->bare-ID link resolution fallback.
