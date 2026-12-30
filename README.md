[![Shirabe. Your melody, your way.](docs/readme/hero.png)](https://getshirabe.asf.run)

<a href="https://github.com/saha-likhon/shirabe/releases/download/v1.2.0/shirabe-v1.2.0.apk"><img src="docs/readme/btn-download.svg" height="36" alt="Download the latest release" /></a> <a href="https://getshirabe.asf.run"><img src="docs/readme/btn-website.svg" height="36" alt="Website" /></a> <a href="https://t.me/saha807"><img src="docs/readme/btn-telegram.svg" height="36" alt="Telegram" /></a> <a href="https://github.com/saha-likhon/shirabe/releases"><img src="docs/readme/btn-releases.svg" height="36" alt="Releases" /></a> <a href="https://github.com/saha-likhon/shirabe/issues/new/choose"><img src="docs/readme/btn-issues.svg" height="36" alt="Report a bug" /></a> <a href="CHANGELOG.md"><img src="docs/readme/btn-changelog.svg" height="36" alt="Changelog" /></a>

![Online and offline in one player. Stream, or play the songs already on your phone, with queue, autoplay, waveform seek and a floating mini player.](docs/readme/strip-listen.png)

![Shaped to your sound and your look. Studio equalizer, visualizer, theme packs and three player designs.](docs/readme/features.png)

![Make it yours. Theme packs, player designs, visualizer and settings that stay out of your way.](docs/readme/strip-yours.png)

![Your year, rewound. Listening stats, Rewind, 11 theme packs and an Atelier full of tools.](docs/readme/banner-more.svg)

Free and open source, with no ads and no subscription. Works on Android 7.0 to 16, with voice search, library sorting, notification seek, AutoEq and a live visualizer — get it from the [website](https://getshirabe.asf.run) or [GitHub Releases](https://github.com/saha-likhon/shirabe/releases). A separate [Android TV APK](https://github.com/saha-likhon/shirabe/releases/tag/tv-v1.0.0) is available for TV boxes.

**What's new in v1.2.0** — Library sorting (artist, song, filename, time added, play count, sound quality), notification/lock-screen seek, a cleaned-up Home (Featured Mix, Year end bangers, one Bangladeshi Music album, normal suggestions), AutoEq with Bangladeshi-popular earbuds first including Hoco EQ34 Plus, a real-audio visualizer with opacity slider, separate online/offline favorites, and a home-screen widget. Full notes in the [v1.2.0 release](https://github.com/saha-likhon/shirabe/releases/tag/v1.2.0) and [CHANGELOG.md](CHANGELOG.md). Screenshots above predate v1.2.0 and may differ slightly.

**Known issues in v1.2.0** — fixes are in progress for v1.2.1 (not released yet; it will only ship after phone testing):

1. Visualizer bars can run under the phone navigation buttons, and the visualizer is on by default (it should be off by default, enabled from Settings).
2. Lock-screen visualizer does not work properly on some phones.
3. Seeking (dragging the progress bar) from the lock screen / notification may not work reliably.
4. Short audio under 1 minute (voice recordings, meme clips) can appear in the library as songs.
5. Some downloads fail with “no downloadable stream” or “stream link expired (403)” and queued downloads can stay at 0%.
6. Home-screen widget is oversized and may fail to add on some phones (reported on iQOO Z9 Turbo).
7. Background services may keep running and use battery when the app has not been used for a while.

![Questions](docs/readme/banner-questions.svg)

**Downloads and library**

#### Can I download whole albums and playlists?

Yes — single songs, whole albums, playlists and pasted YouTube / YouTube Music links. Downloads run in a queue with progress, pause, resume and cancel, and can be limited to Wi-Fi.

#### Why did a song fail to play or download?

Streaming depends on the service, so an occasional track can fail. Shirabe retries with other stream formats and can fall back to another source (turn it off in Settings if you prefer). If it keeps happening, please [open an issue](https://github.com/saha-likhon/shirabe/issues/new/choose) with the song name and your Android version.

#### Where are my playlists and settings stored?

On your device. You can export a JSON backup of your library, playlists and settings from the Atelier tab and restore it later; sign-in cookies and API keys are never included.

**Library and your phone**

#### Can I play music I already have?

Yes. On first launch, choose all audio on the phone or just one folder. Your songs appear in the Library under All songs and Device, next to Favorites, Recent and Downloads. You can change the source anytime in Settings > Library.

#### Do I need to sign in?

No. Search, streaming, lyrics and downloads work signed-out. Optional YouTube Music sign-in adds your account library and like sync; the cookie stays only on your phone and is excluded from backups.

#### Where are my listening statistics stored?

Your plays, listening time, top songs and artists, and your Rewind recap live on your device. Anonymous usage stats are on by default and can be turned off in Settings. Each play sends a random install ID, a random event ID, the song ID (device songs send only the word "local"), song title and artist including device songs, the exact start date and time, seconds listened, app and Android version, and country from your locale — never name, email, phone or file paths.

**Sound and lyrics**

#### Does the equalizer apply live?

Yes. Bands, presets, preamp, bass boost, virtualizer and loudness are applied while the song plays, and the FFT visualizer can run in the player, on the lock screen, or as a floating overlay.

#### Where do the lyrics come from?

From LRCLIB and Lyrics.ovh, tried in order, with an offline cache. Translation and romanization are optional and only run when you turn them on in the lyrics screen. Any line can become a shareable lyrics card.

**Installing and safety**

#### Is this app safe?

Shirabe is open source, so its code and build workflows can be inspected directly in this repository. No ads. Anonymous usage stats are on by default and can be turned off in Settings. Each play sends a random install ID, a random event ID, the song ID (device songs send only the word "local"), song title and artist including device songs, the exact start date and time, seconds listened, app and Android version, and country from your locale — never name, email, phone or file paths.

#### Which Android versions are supported?

Android 7.0 to Android 16. Newer phones run it too; the app targets Android 16. Install by opening the APK on your phone (allow installing from your browser/files app if asked), then choose where your songs come from.

#### How do I check that an APK comes from here?

Every official APK shares the same package name and signing certificate SHA-256 fingerprint (shown on two lines so it fits a phone screen — join them with no space to compare):

```
com.sahalikhon.shirabe
24:1D:62:4F:26:D0:37:60:F4:45:40:AA:57:28:0C:0E:
5C:3F:06:3A:F4:8F:C2:1B:D9:7B:2E:31:D5:04:4E:CE
```

On a computer, with the Android SDK Build Tools:

```bash
aapt2 dump packagename shirabe-v1.2.0.apk
apksigner verify --print-certs shirabe-v1.2.0.apk
```

Compare the package name and certificate SHA-256 digest with the lines above. If either differs, do not install the APK.

![Made together](docs/readme/banner-together.svg)

<p align="center">
  <a href="https://github.com/saha-likhon/shirabe/graphs/contributors"><img src="https://contrib.rocks/image?repo=saha-likhon/shirabe" alt="Contributors" /></a>
</p>

Thank you to everyone who reports bugs, suggests features and spreads the word. To help, start with the [Contributing Guide](CONTRIBUTING.md). Shirabe is a native Android app — Kotlin, Jetpack Compose, Material 3 and Media3 — and every push to `main` builds the permanently signed release APK in [GitHub Actions](https://github.com/saha-likhon/shirabe/actions). Developer: **Rakesh Saha Likhon** · [Telegram](https://t.me/saha807) · sahalikhon.official@gmail.com

Shirabe uses the APIs of [LRCLIB](https://lrclib.net), [Lyrics.ovh](https://lyrics.ovh), [SponsorBlock](https://sponsor.ajay.app), [MusicBrainz](https://musicbrainz.org), [ListenBrainz](https://listenbrainz.org) and, with your own key, [Last.fm](https://www.last.fm). Thank you to these projects.

**License and disclaimer**

## Credits and license
Shirabe is licensed under GPL-3.0.
- Hibiki (GPL-3.0): player chain and
  Home parsing, adapted.
  github.com/paradox1905006/Hibiki
- Metrolist (GPL-3.0): InnerTube
  patterns, via Hibiki.
  github.com/MetrolistGroup/Metrolist
Modified for Shirabe, December 2026.
- InnerTubeX (GPL-3.0): InnerTube
  request/response shapes, adapted.
  github.com/MetrolistGroup/InnerTubeX
- AutoEq (MIT) by Jaakko Pasanen: headphone correction data
  (oratory1990 and crinacle measurements). A model index and
  22 popular profiles are bundled in `assets/autoeq_*.txt`;
  other profiles are fetched once from the AutoEq repository
  and cached on device. License text in
  `assets/licenses/AutoEq-MIT.txt`.
  github.com/jaakkopasanen/AutoEq
- yt-dlp (Unlicense): download/stream
  approach informed by yt-dlp; EJS
  solver bundled as noted above.
  github.com/yt-dlp/yt-dlp

Shirabe is not affiliated with YouTube or Google, and it does not host or distribute any music. Streaming availability can change if the service changes. This repository and its contents are provided for educational and research purposes. The software is provided "as-is" without warranty of any kind, express or implied, as stated in the license. Use at your own responsibility.

Third-party: yt-dlp EJS solver (Unlicense) with meriyah (ISC) and astring (MIT) for stream signature deciphering, bundled in `assets/ytsolver` with license texts in `assets/licenses`. Fonts (all SIL OFL-1.1, license texts in `assets/licenses`): Plus Jakarta Sans and Inter for the UI, Hind Siliguri for Bengali text and Bebas Neue for big English lyric lines on share cards.

[GPL-3.0](LICENSE) · [Code of conduct](CODE_OF_CONDUCT.md) · [Contributing](CONTRIBUTING.md)
