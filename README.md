# TapGrab

One-tap video, music and image downloader for Android. Copy a link, tap, done.

<p>
  <img src="docs/home.png" width="240" alt="Home screen with the round paste button">
  <img src="docs/quality.png" width="240" alt="Pop-up for choosing the quality">
  <img src="docs/progress.png" width="240" alt="Download in progress">
</p>

## Features

- Paste a copied link with one tap on the circle
- Choose 1080p, 720p or 360p, plus 4K when the video has it
- Save music only, or the photo or cover image
- Videos are saved without re-compressing
- Files are sorted into `Download/TapGrab/Video`, `Music` and `Image`
- English, Chinese, Hindi, Spanish, Arabic and French

## Install

1. Open **Releases** and download the latest APK.
2. Open the file and allow installation if your phone asks.
3. Copy a link, open TapGrab and tap the circle.

Requires Android 10 or newer. Use `TapGrab-old-phones.apk` only if `TapGrab.apk` does not install.

## Good to know

- Private posts and posts that need a login cannot be downloaded.
- Some sites may block downloads from time to time.
- Only download content you own or have permission to save.
- TapGrab is not affiliated with any social media platform.

## Build it yourself

Open the project in Android Studio, or run `./gradlew assembleRelease` with JDK 17 or newer.

To sign your build, put your own key next to `gradlew` with a `keystore.properties` file containing `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Both are ignored by Git.

## License

TapGrab is free software under the GNU General Public License v3.0. See [LICENSE](LICENSE).

Built with [youtubedl-android](https://github.com/JunkFood02/youtubedl-android), [yt-dlp](https://github.com/yt-dlp/yt-dlp) and FFmpeg.
