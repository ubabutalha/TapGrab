# TapGrab

One-tap video, music and image downloader for Android. Copy a link, tap, done.

<p>
  <img src="docs/home.png" width="190" alt="Home screen with the round paste button">
  <img src="docs/video.png" width="190" alt="Choosing a video quality">
  <img src="docs/music.png" width="190" alt="Choosing a sound format">
  <img src="docs/progress.png" width="190" alt="Download in progress">
</p>
<p>
  <img src="docs/filters.png" width="190" alt="Image search filters">
  <img src="docs/library.png" width="190" alt="Download history with size, date and time">
  <img src="docs/settings.png" width="190" alt="Settings">
  <img src="docs/languages.png" width="190" alt="Language list with search">
</p>

## Features

- **One tap:** copy a link, tap the circle, choose, done. Links sent with the Share button work too.
- **Every quality:** TapGrab lists what the site offers, from the lowest to the highest, with an estimated size.
- **Sound from any video:** keep the original sound or make an MP3, M4A or WAV.
- **Images:** save the original or a JPG, PNG or WEBP copy.
- **Search inside the app:** Google, Microsoft Bing, DuckDuckGo, Yahoo, Yandex, Brave, Ecosia and Baidu.
- **Image filters:** size, aspect ratio, color, type, time, format and usage rights (Creative Commons or commercial), with a Reset button. Each engine supports its own set of filters.
- **Your folder:** files go to `Download/TapGrab` in `Video`, `Music` and `Image`, or to a folder you choose.
- **Your network:** Wi-Fi or mobile data, Wi-Fi only, or mobile data only.
- **Progress in notifications:** see the percentage outside the app, and cancel from there.
- **History:** size, date and time of every download.
- **30 languages:** English by default, with search to find yours.
- **Update notice:** the app tells you when a new release is on this page.
- Clear cache, a how-to guide, and questions and answers.

## Quality

| Type | Lowest | Highest | Formats |
| :--- | :--- | :--- | :--- |
| Video | 144p, or the lowest the site has | 8K, or the highest the site has | Usually MP4 |
| Music | 64 kbps MP3, or the smallest the site has | Original, or 320 kbps MP3 | Original, MP3, M4A, WAV |
| Image | The smallest copy the site has | The largest copy the site has | Original, JPG, PNG, WEBP |

TapGrab does not compress videos again. It cannot make a file better than the one on the site: a 320 kbps MP3 is bigger than the original, not clearer.

## Install

1. Open **Releases** and download the latest APK.
2. Open the file and allow installation if your phone asks.
3. Copy a link, open TapGrab and tap the circle.

Requires Android 10 or newer. Use `TapGrab-old-phones.apk` only if `TapGrab.apk` does not install.

## Good to know

- Private posts and posts that need a login cannot be downloaded.
- Some sites may block downloads from time to time.
- Only download content you own or have permission to save. The usage rights filter helps, but always check the license on the image's own page.
- TapGrab is not affiliated with any social media platform or search engine.

## Contact

Made by Muhammad Abu Talha. Write to ubabutalha@gmail.com, or report a problem in [Issues](https://github.com/ubabutalha/TapGrab/issues).

## Build it yourself

Open the project in Android Studio, or run `./gradlew assembleRelease` with JDK 17 or newer.

To sign your build, put your own key next to `gradlew` with a `keystore.properties` file containing `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Both are ignored by Git.

To add a language, copy `app/src/main/res/values/strings.xml` to a new `values-xx` folder, translate it, and add one line to `Lang` in `TapGrabApp.kt`.

## License

TapGrab is free software under the GNU General Public License v3.0. See [LICENSE](LICENSE).

Built with [youtubedl-android](https://github.com/JunkFood02/youtubedl-android), [yt-dlp](https://github.com/yt-dlp/yt-dlp) and FFmpeg.
