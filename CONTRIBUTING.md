# Contributing to Shirabe

Thank you for helping make Shirabe better.

## Reporting bugs

Please use the [issue templates](https://github.com/saha-likhon/shirabe/issues/new/choose)
and include:

- Shirabe version (Settings > About)
- Android version and phone model
- What you did, what you expected, and what happened
- A screenshot or screen recording if it is a UI problem

## Suggesting features

Open a feature request and describe the problem it solves, not only
the solution. Small, focused requests are easier to build.

## Building

Requirements: JDK 17 and the Android SDK (platform 37 to compile,
build-tools 36.1.0). The app runs on Android 7.0–16.

```bash
git clone https://github.com/saha-likhon/shirabe.git
cd shirabe
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Stack: Kotlin, Jetpack Compose, Material 3, Media3 (ExoPlayer +
MediaSession), MVVM, Room, DataStore.

## Pull requests

- Keep each pull request focused on one change.
- Match the existing code style; English UI strings only.
- Do not add ads, tracking, or internet radio.
- Never commit API keys, cookies, keystores or personal data.
- Describe how you tested the change. A green GitHub Actions build
  is required; phone testing is appreciated and should be stated
  honestly.

## License

By contributing, you agree that your contribution is licensed under
GPL-3.0, the same license as Shirabe.
