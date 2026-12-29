# Shirabe Desktop (Windows + Linux) — feature 24

Separate build from the Android APK. Nothing in `desktop/` is included in
the phone app, and the Android build/CI does not depend on this folder.

## Approach (research summary)
- **1-wave** (github.com/xskysharma/1-wave, GPL-3.0) uses Kotlin +
  JetBrains Compose Multiplatform with shared UI code for Android/Desktop
  (Skia rendering) and Haze frosted glass. We follow the same stack:
  Compose Desktop (JVM), not Flutter/Electron.
- Versions matched to the Android app: Kotlin 2.3.20 +
  Compose Multiplatform 1.10.3 (published compatible pair).
- Packaging: Compose Desktop `nativeDistributions` wraps `jpackage`
  (JDK 17+): Windows `.exe`/`.msi` must build on Windows, Linux `.deb`
  on Linux — no cross-compilation, so CI has one job per OS.
  AppImage is not a jpackage format; add later via appimagetool on the
  `createDistributable` output if wanted.
- Hibiki/Metrolist are Android-only; no desktop code to reuse there.
  The Android `InnerTube.kt` is coupled to Android (`Context`, `Log`,
  WebView JS challenge solver), so online features need a port, not a
  copy-paste.

## Phase 1 (this commit): skeleton that runs
- Standalone Gradle project in `desktop/` (own `settings.gradle.kts`,
  root Android settings untouched).
- Compose UI with Android olive/lime tokens: sidebar, song list,
  player bar (seek/prev/play/next, auto-advance).
- Local music folder scan (mp3/m4a/aac/wav/flac/ogg/opus listing) and
  playback via JavaFX Media.
- `nativeDistributions` for Exe/Msi/Deb; CI workflow prepared at
  `desktop/ci/desktop.yml` (needs browser upload to
  `.github/workflows/desktop.yml` — connector gets 403 on workflows).

## Phase 2: online parity
1. Port InnerTube to pure JVM: replace `Context`/`Log`, visitor data in
   a file, JS challenge solver via GraalJS/Nashorn or bundled solver JS
   run in a JS engine; reuse Models/Shelf shapes.
2. Stream playback: YouTube audio is Opus/WebM — JavaFX cannot play it.
   Use mpv (via MediaMP or direct libmpv JNA) or vlcj (needs VLC).
   mpv bundling per-OS is the main packaging risk; decide before coding.
3. Search, home shelves (country-aware), lyrics (LRCLIB), downloads,
   playlists/favorites persisted in SQLite, settings.
4. Tray icon, media keys, notifications, .ico icon, AppImage.

## Build
```
./gradlew -p desktop run                 # dev run (needs JDK 17+)
./gradlew -p desktop packageExe          # Windows only
./gradlew -p desktop packageDeb          # Linux only
```
No local JDK in the agent environment — first compile happens in CI
after the workflow file is uploaded. Nothing is released without
Saha's approval.
