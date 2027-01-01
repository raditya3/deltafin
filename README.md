![Deltafin banner](images/deltafin-banner.png)

# Deltafin

[![Build](https://github.com/raditya3/deltafin/actions/workflows/build.yaml/badge.svg?branch=main&event=push)](https://github.com/raditya3/deltafin/actions/workflows/build.yaml?query=branch%3Amain)

Deltafin is a third-party Android application for Jellyfin that provides a native user interface to browse and play movies and series.

It is a fork of [Findroid](https://github.com/jarnedemeulemeester/findroid) by [Jarne Demeulemeester](https://github.com/jarnedemeulemeester), with features of its own. Most of this app is the work of Jarne and the other Findroid contributors. See [Credits](#credits).

Deltafin requires Jellyfin server version 12.0 or higher.

**Deltafin is not affiliated with or supported by the Findroid project.** Please report problems with this app [here](https://github.com/raditya3/deltafin/issues), not to Findroid.

## What is different from Findroid
- Downloads made for slow and unstable connections
  - Continue where they stopped after a lost connection, or after the app was closed
  - A notification when a download has stopped and needs you to open the app
- Smaller downloads: the server makes a video smaller first, to save data, time and storage
- Play a video while it is still downloading, or when only a part of it is downloaded
  - Parts that are already downloaded are never streamed again (ExoPlayer only)
- The player shows if a video is loaded from the download or from the server
- Has its own app ID, so it can be installed next to Findroid

## Download
Deltafin is still an alpha. Get the newest version from [Releases](https://github.com/raditya3/deltafin/releases). Most phones need the `arm64-v8a` file.

## Screenshots
These screenshots are from Findroid.

| Home                                | Library                             | Movie                           | Season                            | Episode                             |
|-------------------------------------|-------------------------------------|---------------------------------|-----------------------------------|-------------------------------------|
| ![Home](fastlane/metadata/android/en-US/images/phoneScreenshots/1_en-US.png) | ![Library](fastlane/metadata/android/en-US/images/phoneScreenshots/2_en-US.png) | ![Movie](fastlane/metadata/android/en-US/images/phoneScreenshots/3_en-US.png) | ![Season](fastlane/metadata/android/en-US/images/phoneScreenshots/4_en-US.png) | ![Episode](fastlane/metadata/android/en-US/images/phoneScreenshots/5_en-US.png) |

## Features
- Completely native interface
- Supported media items: movies, series, seasons, episodes 
  - Direct play only (server-side transcoding is planned)
- Offline playback / downloads
- ExoPlayer
  - Video codecs: H.263, H.264, H.265, VP8, VP9, AV1 
    - Support depends on Android device
  - Audio codecs: Vorbis, Opus, FLAC, ALAC, PCM, MP3, AAC, AC-3, E-AC-3, DTS, DTS-HD, TrueHD 
    - Support provided by ExoPlayer FFmpeg extension
  - Subtitle codecs: SRT, VTT, SSA/ASS, PGSSUB
    - SSA/ASS has limited styling support see [this issue](https://github.com/google/ExoPlayer/issues/8435)
- Request new movies and shows with [Seerr](https://github.com/seerr-team/seerr) (phone only)
- Picture-in-picture mode
- Media chapters
  - Timeline markers
  - Chapter navigation gestures
- Trickplay
- Media segments
  - Skip button
  - Auto skip

## Releases
Every commit is checked: formatting, unit tests and debug builds. The check "Build passing" shows if all of them are fine.

A release is only made by hand. Open the [Release workflow](https://github.com/raditya3/deltafin/actions/workflows/release.yaml), select "Run workflow" and the branch `main`. If all checks pass, the signed app is added to [Releases](https://github.com/raditya3/deltafin/releases).

Every release gets its version by itself, from the commits since the one before it: `feat:`, `feat!:` or `BREAKING CHANGE:` raises the second number, and anything else the third one. The first one stays 0 while the app is an alpha, and every release is marked as a pre-release. Without new commits there is no release.

The changelog is made from the same commits. Features and fixes get their own list, changes with `!` come first and with the text of their commit, and everything else is folded at the end. It is shown on the page of the workflow run before the app is built.

The release build is signed with a key from these [repository secrets](https://docs.github.com/actions/security-for-github-actions/security-guides/using-secrets-in-github-actions):

| Secret                      | Value                                |
|-----------------------------|--------------------------------------|
| `SIGNING_KEYSTORE`          | The keystore file, encoded as Base64 |
| `SIGNING_KEYSTORE_PASSWORD` | Password of the keystore             |
| `SIGNING_KEY_ALIAS`         | Name of the key                      |
| `SIGNING_KEY_PASSWORD`      | Password of the key                  |

## Development
- [All flows of the app and their tests](docs/flows.md)
- [Security](docs/security.md)
- [Guidelines](AGENTS.md)

## Credits
Deltafin is based on [Findroid](https://github.com/jarnedemeulemeester/findroid), created by [Jarne Demeulemeester](https://github.com/jarnedemeulemeester) and its [contributors](https://github.com/jarnedemeulemeester/findroid/graphs/contributors). The translations are made by the Findroid community.

If you like this app, consider [supporting the developer of Findroid](https://ko-fi.com/jarnedemeulemeester).

## License
Like Findroid, this project is licensed under [GPLv3](LICENSE). It is a modified version of Findroid, changed since December 2026. The [commit history](https://github.com/raditya3/deltafin/commits) shows all changes.

The logo contains a modified version of the Android robot.

The Android robot is reproduced or modified from work created and shared by Google and used according to terms described in the Creative Commons 3.0 Attribution License.

Android is a trademark of Google LLC.
