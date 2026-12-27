# Shirabe progress

Updated: 2026-12-27 15:45 Dhaka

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
