<p align="center">
  <img src="assets/readme/notflix-wordmark.svg" alt="Notflix" width="380">
</p>

<p align="center">
  <b>A Netflix-style interface for Android TV, Android phones and iPhone, built on <a href="https://github.com/NuvioMedia/NuvioTV">NuvioTV</a> and <a href="https://github.com/NuvioMedia/NuvioMobile">NuvioMobile</a>.</b>
</p>

<p align="center">
  <a href="https://github.com/DaoeZ/notflix/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/DaoeZ/notflix?label=release&color=E50914"></a>
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-blue"></a>
  <img alt="Android TV 7.0+" src="https://img.shields.io/badge/Android%20TV-7.0%2B-3DDC84">
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84">
  <img alt="iOS 16.1+" src="https://img.shields.io/badge/iPhone%20%26%20iPad-iOS%2016.1%2B-lightgrey">
</p>

<p align="center">
  <b>English</b> · <a href="README.es.md">Español</a> · <a href="README.ja.md">日本語</a>
</p>

<p align="center">
  <a href="https://daoez.github.io/"><b>Website</b></a> · <a href="https://daoez.github.io/download/">Download</a> · <a href="https://daoez.github.io/addons/">Add-ons guide</a> · <a href="https://discord.gg/dewjycRdGS">Discord</a> · <a href="https://www.reddit.com/r/NotflixTV/">Reddit</a>
</p>

<p align="center">
  <img src="assets/readme/browse.gif" alt="Browsing the Notflix home screen with a remote" width="860">
</p>

Notflix is a fan-made presentation layer for Nuvio. It keeps everything Nuvio does (Stremio addons, profiles, account sync, debrid services, subtitles, players) and puts a cinematic interface on top of it. On TV it is built for the remote: an animated banner, cards that grow and play the trailer, and full-screen details. On phones it is built for touch. Autoplay picks a working source for you on both.

> [!IMPORTANT]
> Notflix hosts, indexes and distributes **no content**. It only shows what the addons and services you set up return. It is an independent fan project, **not affiliated with any streaming service**, and not an official Nuvio release.

## What's new in 1.1

- **iPhone and iPad:** Notflix is now officially available there too. [How to install it](#iphone-and-ipad).
- **Sources in your audio language come first**, and the last one you used carries a tag.
- **Auto-play suits your TV:** Dolby Vision, HDR or 4K sources your screen can't show go to the end of the line.
- **New intro, sign-in and "Who's watching?" screens.**
- **Seek bar previews** (optional): a small picture of the scene while you fast-forward or rewind.
- **TV:** hold OK to watch faster, from 1.25× to 3×, and long source lists open more smoothly.
- **Phone:** IMDb ratings for every episode, and Smart Downloads never delete what you downloaded yourself.
- **Profiles:** a new 14+ age level, and the age limit now also applies to Watch Party invites.
- **Notflix Web (test version):** [open Notflix in your computer's browser](https://daoez-stream.vercel.app/), with your same account.
- **Apple TV (first beta):** for tvOS 18 or later, not tried on a real Apple TV yet. [Download and steps](https://github.com/DaoeZ/notflix/releases/tag/tvos-beta-0.2.1-4).

Full list in the [release notes](https://github.com/DaoeZ/notflix/releases/latest).

## Screenshots

### Android TV

| | |
|:---:|:---:|
| <img src="assets/readme/home.jpg" alt="Home screen with a featured title" width="420"> | <img src="assets/readme/card.jpg" alt="Expanded card with rating, end time and actions" width="420"> |
| Home | Rest on a title and its card opens |
| <img src="assets/readme/top10.jpg" alt="Top 10 movies in your country today" width="420"> | <img src="assets/readme/what-to-watch.jpg" alt="What to watch today? picker" width="420"> |
| Top 10 in your country today | Can't decide? It picks for you |
| <img src="assets/readme/profiles.jpg" alt="Profile picker with a KIDS profile" width="420"> | <img src="assets/readme/search.jpg" alt="Search with the phone-keyboard button" width="420"> |
| Profiles, including KIDS | Search, or type it on your phone |

### Android phones

| Home | Title page | What to watch today? | Downloads | KIDS |
|:---:|:---:|:---:|:---:|:---:|
| <img src="assets/readme/mobile/home.jpg" alt="Notflix for Android Home with Continue watching and Top 10 rows" width="170"> | <img src="assets/readme/mobile/details.jpg" alt="Series page with Next up and Download buttons" width="170"> | <img src="assets/readme/mobile/what-to-watch.jpg" alt="What to watch today? with a suggested title" width="170"> | <img src="assets/readme/mobile/downloads.jpg" alt="Downloads with Send to TV" width="170"> | <img src="assets/readme/mobile/kids.jpg" alt="KIDS profile Home" width="170"> |

## Features

### Android TV

- **Home made for the couch.** A rotating banner with the title's logo, ready-made rows (popular, new, genres, actors, directors, studios), *Top 10 in your country today*, *My list*, *Because you watched*, a *This week* row and ratings that show whether they come from IMDb or TMDB.
- **What to watch today?** Press the button on Home (or Menu on the remote) and pick under 100 minutes, bedtime, top rated, unwatched in My list, animation or *Surprise me!*. There is a kids version too.
- **Cards that come alive.** Rest on a title and its card grows, plays the trailer and shows rating, year, runtime, end time, genres and synopsis. Play, open details, add to My list, mark as watched, mute or hide it right from the card. You choose the card size and how fast cards open.
- **Full-screen details** with backdrop, logo, cast, seasons, episodes, trailers and a season recap, plus a *Download* button next to *Play*.
- **Player built for the remote.** Buttons with icons and names (Audio & subtitles, Episodes, Next episode, Speed, More), ±10 s and a red progress bar. Choose and reorder the buttons. **Night mode** makes dialogue clearer and loud scenes softer, and the **sleep timer** stops after a set time or at the end of the episode. ExoPlayer and mpv are both available.
- **Your phone as a remote.** Scan the QR in Search to type searches, control playback or send a title from the phone, all over your home network.
- **Smart autoplay.** Order your addons, qualities and audio languages, and choose whether quality or language comes first. Audio tags are recognised in 35 languages, and playback starts with the matching audio track. Coming back to a title reuses the last link that worked for 7 days.
- **Profiles for the whole house.** **KIDS** profiles get their own Home and only see titles within their age limit. If the main profile has a PIN, nobody can change that limit without it.
- **Your language.** The interface comes in 36 languages, and titles, synopses, posters and trailers follow the app language through TMDB, falling back to English.
- **Downloads.** Download a movie or episode on the TV, or receive one from the phone app by scanning a QR code, then watch it without internet.
- **And more:** a calendar of upcoming episodes with *Remind me*, skip intro with IntroDB, Trakt and Simkl sign-in with a code, ambient mode, its own intro and interface sounds, and updates inside the app. You can switch back to the original Nuvio look in *Settings → Appearance* at any time.

### Android phones

- **The Notflix look, built for touch.** Rotating banner, the same rows as on TV (including Top 10 in your country), *What to watch today?*, and title pages with logo, trailer, seasons, episodes, a recap of the previous season (from season 2 on) and Wikipedia reviews.
- **Downloads** for compatible sources, including whole seasons, to internal storage or the SD card, with *Wi-Fi only* on by default. **Smart Downloads** delete watched episodes and queue the next one within a storage limit. **Send to TV** copies a finished download to the TV app.
- **TV remote and keyboard** from the phone, and send a title or episode to the TV.
- **Player** with labelled, customisable buttons, night mode, sleep timer, *Still watching?* and recommendations at the end.
- **Syncs with the TV app.** With the same Nuvio account you share profiles, library, progress, hidden titles, age limits, Notflix settings and Trakt.
- **The same rules as the TV**: KIDS profiles, hidden titles, priority autoplay, release calendar with *Remind me*, and *What's new* after each update.
- **Updates inside the app** from this repository's releases.

## Install

Notflix needs **Android 7.0 or later**, or **iOS / iPadOS 16.1 or later**. The apps install next to the official Nuvio apps, not over them.

### Android TV

For Android TV, Google TV, Fire TV and most Android boxes. If you already have Notflix, the app offers the update by itself.

| Your device | APK | Downloader code |
|---|---|---|
| Most TVs and sticks (Xiaomi, Fire TV, Chromecast with Google TV…) | [ARM32](https://github.com/DaoeZ/notflix/releases/latest/download/Notflix-armeabi-v7a.apk) | `6378067` |
| Recent 64-bit boxes (Nvidia Shield, newer Google TV devices…) | [ARM64](https://github.com/DaoeZ/notflix/releases/latest/download/Notflix-arm64-v8a.apk) | `8264266` |
| Not sure | [Universal](https://github.com/DaoeZ/notflix/releases/latest/download/Notflix-universal.apk) (bigger download) | `3774482` |

**With the Downloader app:**

1. Install **Downloader** (by AFTVnews) from your TV's app store and open it.
2. Type the code for your device and press *Go*.
3. When the download ends, press *Install*. The first time, the TV asks you to allow Downloader to install apps: turn it on and go back.
4. Open Notflix. Downloader can then delete the file to save space.

If the TV says the app isn't compatible, use the Universal code.

**With ADB** from a computer on the same network:

```bash
adb connect <tv-ip-address>
adb install Notflix-armeabi-v7a.apk
```

### Android phones

Open the [latest release](https://github.com/DaoeZ/notflix/releases/latest) on your phone and download the phone APK. Most phones need `Notflix-Mobile-arm64.apk`. Allow your browser to install apps when the phone asks.

### iPhone and iPad

Notflix is not on the App Store. You install it from a computer with [iloader](https://iloader.app/), which is free and needs no jailbreak or VPN.

1. Install iloader, version 2.4.8 or later. On Windows, install iTunes from Apple too.
2. Download [Notflix.ipa](https://github.com/DaoeZ/notflix/releases/latest/download/Notflix.ipa) to the computer.
3. Plug in the iPhone, unlock it and tap *Trust*.
4. Open iloader, sign in with your Apple Account, select your iPhone, press *Import IPA* and choose the file.
5. **On the iPhone**, go to *Settings → General → VPN & Device Management* and trust your Apple Account. Then turn on *Settings → Privacy & Security → Developer Mode*. The iPhone restarts.

With a free Apple Account, Apple makes you renew the app every 7 days: repeat step 4 without deleting Notflix and you keep your data. Already on SideStore or AltStore? Add `https://daoez.github.io/apps.json` in *Sources*.

> The TV app is not made for phones, and the phone app is not made for TVs. Install the right one on each device.

## First steps

1. Sign in with a Nuvio account by scanning the QR code, or choose *Continue without account*. With an account, your addons, profiles, library and progress appear on every device. Stremio users can move their account to Nuvio with the guides on r/NuvioAddons and r/StremioAddons.
2. **Add a source add-on.** Notflix comes with no content: until you add one, Play only finds trailers. The [add-ons guide](https://daoez.github.io/addons/) walks you through it.
3. Create a profile for each person, and a KIDS profile for the little ones.
4. Optional: connect Trakt or Simkl with a code in *Settings → Connected accounts*. You can also add your own TMDB key there, and it takes priority over the built-in one.

## Build from source

You need a JDK 21 and the Android SDK (Android Studio includes both).

```bash
git clone https://github.com/DaoeZ/notflix.git
cd notflix
CI_USE_DEBUG_SIGNING=true ./gradlew :app:assembleFullRelease
```

The APKs are in `app/build/outputs/apk/full/release/`. They are signed with your local debug key, so they can't install as updates over the official releases. If `ANDROID_HOME` is not set, put `sdk.dir=<path to the Android SDK>` in `local.properties`. Add `-PnotflixGithubOwner=<owner> -PnotflixGithubRepo=<repo>` to point in-app updates at your own fork. Builds from source have no built-in service keys, so enter your own TMDB key inside the app.

## Privacy

Notflix has no ads, no analytics and no tracking. Read the [privacy policy](PRIVACY.md) to see which services the app talks to and what stays on your device.

## Feedback

Found a bug or have an idea? Open an [issue](https://github.com/DaoeZ/notflix/issues/new/choose), post on [r/NotflixTV](https://www.reddit.com/r/NotflixTV/) or join the [Discord](https://discord.gg/dewjycRdGS). Please read [CONTRIBUTING](CONTRIBUTING.md) before sending a pull request.

## Credits

- **[NuvioTV](https://github.com/NuvioMedia/NuvioTV)** and **[NuvioMobile](https://github.com/NuvioMedia/NuvioMobile)** (GPL-3.0): the apps Notflix is built on. The engine, addons and playback are theirs.
- **Bebas Neue** by Dharma Type, SIL Open Font License 1.1.
- Metadata and artwork: [TMDB](https://www.themoviedb.org/) and each user's addons. This product uses the TMDB API but is not endorsed or certified by TMDB.
- Watch history, scrobbling and calendar: [Trakt](https://trakt.tv/). Notflix uses Trakt but is not endorsed or certified by Trakt.
- Full third-party notices in [`NOTICE.txt`](app/src/main/assets/notflix/NOTICE.txt).

## License

[GNU General Public License v3.0](LICENSE), the same as Nuvio.
