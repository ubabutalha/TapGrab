# TapGrab

One-tap video, music and image downloader for Android. Copy a link, tap, done.

<p>
  <a href="https://ubabutalha.github.io/TapGrab/"><img src="docs/website.svg" height="56" alt="Open the TapGrab website"></a>
  <a href="https://github.com/ubabutalha/TapGrab/releases/latest/download/TapGrab.apk"><img src="docs/download.svg" height="56" alt="Download the APK"></a>
</p>

<p>
  <img src="docs/home.png" width="190" alt="Home screen with the round paste button">
  <img src="docs/choose.png" width="190" alt="Choosing video, audio or thumbnail">
  <img src="docs/video.png" width="190" alt="Choosing a quality, with cut, subtitles and time">
  <img src="docs/cut.png" width="190" alt="Cutting a part of a video">
</p>
<p>
  <img src="docs/queue.png" width="190" alt="Download queue">
  <img src="docs/playlist.png" width="190" alt="Choosing videos of a playlist">
  <img src="docs/ringtone.png" width="190" alt="Making a ringtone">
  <img src="docs/locked.png" width="190" alt="Locked folder">
</p>
<p>
  <img src="docs/filters.png" width="190" alt="Image search filters">
  <img src="docs/library.png" width="190" alt="Download history with size, date and time">
  <img src="docs/settings.png" width="190" alt="Settings">
  <img src="docs/light.png" width="190" alt="Light theme">
</p>
<p>
  <img src="docs/report.png" width="190" alt="Download report by month and site">
  <img src="docs/storage.png" width="190" alt="Storage used by downloads">
  <img src="docs/paused.png" width="190" alt="A download paused because the battery is low">
</p>

## Features

**Download**

- **One tap:** copy a link and tap the circle, or tap Share in any app and choose TapGrab. TapGrab can also offer a link you just copied.
- **Knows the link:** a video asks whether you want the video, its audio or its thumbnail. Sound and picture links go straight to their formats.
- **Every quality:** what the site offers, from the lowest to the highest, with an estimated size.
- **Cut:** download only a part, such as 1:00 to 2:00.
- **Subtitles:** added to the video, with a separate SRT file.
- **Playlists:** tick the videos you want and download them together.
- **Queue:** add more links while one is downloading. One downloads at a time for full speed; you can allow up to five.
- **Pause and resume:** by hand, or by itself when the network drops or the battery is low. It goes on where it stopped when the site allows it.
- **Timed downloads:** start at the hour you choose.
- **Your network:** Wi-Fi or mobile data, Wi-Fi only, or mobile data only.

**Keep and use**

- **Your folder:** files go to `Download/TapGrab` in `Video`, `Music` and `Image`, or to a folder you choose.
- **Clear names:** every file is called after its title, such as `Tea Garden Walk - TapGrab.mp4`.
- **History:** size, date and time of every download, sorted by site if you like.
- **Report:** files and data used per month, by type and by site.
- **Storage:** see what your downloads take up, and find old files and duplicates.
- **Ringtone:** pick a part of any saved video or song and set it as your ringtone.
- **Locked folder:** encrypted files behind a password or fingerprint.
- **Backup:** save settings, download history and search history to a file and restore them on another phone.

**Find**

- **Search inside the app:** Google, Microsoft Bing, DuckDuckGo, Yahoo, Yandex, Brave, Ecosia and Baidu, with a search history you can clear.
- **Image filters:** size, aspect ratio, color, type, time, format and usage rights. Each engine supports its own set of filters.

**Make it yours**

- 30 languages, including the guide and the FAQ. English is the default.
- A home screen widget that opens the copied link with one tap.
- Dark theme, light theme, or the same as your phone.
- Updates: the app tells you about a new release here, and **Check for updates** downloads it.

## Quality

| Type | Lowest | Highest | Formats |
| :--- | :--- | :--- | :--- |
| Video | 144p, or the lowest the site has | 8K, or the highest the site has | Usually MP4 |
| Audio | 64 kbps MP3, or the smallest the site has | Original, or 320 kbps MP3 | Original, MP3, M4A, WAV |
| Image | The smallest copy the site has | The largest copy the site has | Original, JPG, PNG, WEBP |

TapGrab does not compress videos again. It cannot make a file better than the one on the site: a 320 kbps MP3 is bigger than the original, not clearer. To keep the quality, a cut may start a few seconds early.

## Install

1. Get the APK from the [website](https://ubabutalha.github.io/TapGrab/) or from [Releases](https://github.com/ubabutalha/TapGrab/releases/latest).
2. Open the file and allow installation if your phone asks.
3. Copy a link, open TapGrab and tap the circle.

Requires Android 10 or newer. Use `TapGrab-old-phones.apk` only if `TapGrab.apk` does not install.

## Good to know

- Private posts and posts that need a login cannot be downloaded.
- Some sites, YouTube included, may block downloads from time to time.
- **Locked folder:** files are encrypted with AES-256-GCM and shown inside the app without being written out unlocked. A forgotten password cannot be recovered, and uninstalling the app deletes these files. The encryption has not been reviewed by outside experts.
- **Backup:** videos and locked files are not included. Copy them yourself.
- Some phones delay apps to save battery, so a timed or paused download can start late. Opening TapGrab starts it.
- Only download content you own or have permission to save. Always check the license on an image's own page.
- TapGrab is not affiliated with any social media platform or search engine.

## Contact

Made by Muhammad Abu Talha. Write to ubabutalha@gmail.com, or report a problem in [Issues](https://github.com/ubabutalha/TapGrab/issues).

## Build it yourself

Open the project in Android Studio, or run `./gradlew assembleRelease` with JDK 17 or newer.

To sign your build, put your own key next to `gradlew` with a `keystore.properties` file containing `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Both are ignored by Git.

To add a language, copy `app/src/main/res/values/strings.xml` to a new `values-xx` folder, translate it, and add one line to `Lang` in `TapGrabApp.kt`.

`app/src/main/res/raw/ytdlp` is an unmodified copy of [yt-dlp](https://github.com/yt-dlp/yt-dlp) 2026.12.12 packed into one file. The app refreshes it daily.

## Publishing

`.github/workflows/publish.yml` puts `site/` on the website. When `release/latest.json` names a new version, it also takes the signed APKs from the `apk` branch, checks them against the listed SHA-256 values, and creates the release. The signing key never touches GitHub.

## License

TapGrab is free software under the GNU General Public License v3.0. See [LICENSE](LICENSE).

Built with [youtubedl-android](https://github.com/JunkFood02/youtubedl-android), [yt-dlp](https://github.com/yt-dlp/yt-dlp) and FFmpeg.
