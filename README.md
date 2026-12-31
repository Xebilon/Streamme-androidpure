<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="StreamMe" width="110">

# StreamMe

**Your world. Your next obsession.**

A free, native Android IPTV player for **Android TV boxes, Google TV and Fire TV**, **phones and tablets**.<br>
Bring your own **Xtream Codes** subscription or **M3U playlist**, and StreamMe turns it into a tidy library with a proper TV guide.

[![Build](https://github.com/Xebilon/Streamme-androidpure/actions/workflows/build.yml/badge.svg)](https://github.com/Xebilon/Streamme-androidpure/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/Xebilon/Streamme-androidpure?label=download&display_name=release&color=ef2d56)](https://github.com/Xebilon/Streamme-androidpure/releases/latest)
![Android 6.0+](https://img.shields.io/badge/Android-6.0%2B-3ddc84)
![Android TV](https://img.shields.io/badge/Android%20TV-ready-555)
[![Licence GPL-3.0](https://img.shields.io/badge/licence-GPL--3.0-blue)](LICENSE)

**[Download for Android](https://github.com/Xebilon/Streamme-androidpure/releases/latest)** · [What's new](CHANGELOG.md) · [Report a problem](https://github.com/Xebilon/Streamme-androidpure/issues)

<img src="docs/screenshots/home.jpg" alt="StreamMe's Home on a TV" width="860">

</div>

> [!IMPORTANT]
> **StreamMe is a player only.** It has no channels, films, series, playlists or guides of its own. It doesn't host, sell, link to or recommend any content or provider, and it isn't linked to any provider.
> You sign in with a subscription or playlist you already have. Only play content you have the right to watch, and follow the law where you live. See the [Terms of use](TERMS.md).

## Highlights

- **Pure Android.** Written in Kotlin and Jetpack Compose, with no web page inside.
- **Made for the remote and for touch.** One app for the TV box, the phone and the tablet.
- **One card per title, one row per channel.** The same film or channel in different languages and qualities becomes one, with its versions to choose from. If one doesn't play, StreamMe switches to the next by itself.
- **Live TV that goes back.** On channels your provider records: *Start over*, a *Catch-up* list, and a live TV bar you can drag back.
- **A real TV guide.** A grid on TVs and tablets, a list on phones, with now and next everywhere, and reminders.
- **Plays almost anything.** ExoPlayer with FFmpeg sound, and VLC as a backup engine.
- **Yours.** Profiles, kids profiles, a parental PIN, themes, and a switch for every feature.
- **Private.** No accounts, no ads, no tracking. Your sign-in stays on the device.

## Install

Download the newest `StreamMe-<version>.apk` from **[Releases](https://github.com/Xebilon/Streamme-androidpure/releases/latest)**. Every release lists what's new.

**Android TV, Google TV or Fire TV**
1. Install the free **Downloader** app on the box (from the Play Store or Amazon Appstore).
2. Enter the APK's download link from the Releases page and install it.
3. If asked, allow installs from Downloader: *Settings → Device Preferences → Security → Unknown sources* (Android TV) or *Settings → My Fire TV → Developer options → Install unknown apps* (Fire TV).

You can also copy the APK to the box with a USB stick or an app such as *Send Files to TV*.

**Phone or tablet**
1. Open the Releases page on the device and download the APK.
2. Open it. When Android asks, allow your browser to *install unknown apps*.

**Updating:** the app checks for a new version every time you open it and shows what's new, with *Install now* or *Later*. You can also use Settings → App → *Check for updates*. A new version installs over the old one and keeps your sign-in, lists and history. The full history is in [CHANGELOG.md](CHANGELOG.md).

## Coming from the older StreamMe app

This app has its own app ID (`app.streamme`), so it installs next to the older one. To bring your things over: in the older app choose **Settings → App → Save backup**, sign in here with the same account, and choose **Settings → App → Restore from file**. Your profiles, My List, history, categories and settings come along.

Not in the native app yet: your own guide (XMLTV), a second provider, accounts for internet subtitles, Play on your TV, Ask StreamMe, search in the guide, collections and "because you watched".

## Terms of use and licence

Using StreamMe means accepting its **[Terms of use](TERMS.md)**. In short:

- StreamMe is a player only. It has no content of its own, and it doesn't host, sell, link to or recommend any content or provider.
- You bring your own subscription or playlist, and you're responsible for having the right to watch what you play.
- It's free and comes as it is, without any warranty.

*Terms of use* and *Privacy* are on the sign-in screen, and in **Settings → App → About** with the licences.

**Licence.** StreamMe is free software under the [GNU General Public License version 3](LICENSE). You may use, study, share and change it. If you share a changed version, it has to stay under the same licence, with its source code. The FFmpeg decoder StreamMe uses is under the same licence.

**Additional permission (GPL section 7).** You may combine StreamMe with the Google Play services libraries it uses for casting (`com.google.android.gms`) and share the result, even though those libraries are not under the GPL.

**Open-source parts**

| Part | Licence |
|---|---|
| AndroidX Media3 (ExoPlayer) and other AndroidX libraries | Apache 2.0 |
| Jellyfin Media3 FFmpeg decoder, with FFmpeg | GPL 3.0 (FFmpeg: LGPL 2.1 or later) |
| libVLC (VideoLAN) | LGPL 2.1 or later |
| ZXing | Apache 2.0 |
| Jetpack Compose, Kotlin coroutines | Apache 2.0 |
| Coil | Apache 2.0 |
| Google Play services (Cast) | Google's own terms |

**In this repository**, issues, pull requests and discussions that name, link to or recommend providers, playlists or other sources are closed. Screenshots and examples only use made-up titles.

## Building from source

Requirements: **JDK 17** and the **Android SDK** (or Android Studio).

```bash
git clone https://github.com/Xebilon/Streamme-androidpure.git
cd Streamme-androidpure
gradle :app:assembleRelease        # Gradle 8.14
# → app/build/outputs/apk/release/app-release.apk
```

GitHub Actions builds every push to `main` (`.github/workflows/build.yml`) and publishes it as a release named after `version.txt` (for example *StreamMe 2.0*, with `StreamMe-2.0.apk`), with the text from `RELEASE_NOTES.md` as its "What's new". The build stops if `version.txt` wasn't raised since the last release. Tags stay `build-N`, and the build number is the Android version code, so each build installs over the previous one. Pushes to `dev` only check that the code compiles (`check.yml`).

> [!NOTE]
> The signing key is in the repository on purpose, so that every build, whoever builds it, can update an installed copy. It is only suitable for a sideloaded app. Use your own key if you publish a fork.

## Project layout

```
app/src/main/java/app/streamme/
  core/        Everything that doesn't need Android: reading providers and playlists, joining versions,
               the guide, search, saved lists and settings, and what the player is told to play.
               Tested in app/src/test
  ui/          The screens, in Jetpack Compose: Shell (menu, sign-in), Home, Live (channels, guide),
               Titles (films, series, details, search), SettingsScreen, Windows, Parts (buttons, pictures…)
  AppModel     The app's state, and everything you can do in it
app/src/main/java/app/reelbox/
  MainActivity The app's window
  Player…      The full-screen player with its engines (ExoPlayer, VLC), multi-view, recordings,
               downloads, reminders, casting, the widget and the TV home screen's row
```

A push to `native` or `dev` runs the tests, draws every main screen with a made-up provider, and builds a test APK (under *Actions*). Only a push to `main` makes a release.
