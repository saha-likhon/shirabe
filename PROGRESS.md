# Shirabe progress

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
