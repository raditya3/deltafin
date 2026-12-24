# Deltafin

Deltafin is a fork of [Findroid](https://github.com/jarnedemeulemeester/findroid), a native Jellyfin client for Android phones and Android TV. It has features of its own, and regularly merges the changes of Findroid.

## Working with Findroid

- Keep changes in Findroid's own files small, so that new versions of Findroid stay easy to merge. Put new features in their own files.
- The package `dev.jdtech.jellyfin` and names such as `FindroidMovie` are kept for the same reason. The user never sees them.
- Findroid is credited in the about screen, the README and the store text. Keep it that way.

## Commands

- Build: `./gradlew assembleDebug`
- Test: `./gradlew :core:testLibreDebugUnitTest :player:local:testDebugUnitTest`
- Format: `./gradlew ktfmtFormat`, checked by `./gradlew ktfmtCheck`
- JDK 17 is required

These checks have to pass before `main` is released automatically, see `.github/workflows/build.yaml`.

## Modules

- `app/phone`, `app/tv`: Two apps with their own Compose interface. Only the phone app has downloads.
- `modes/film`, `setup`, `settings`: View models and logic that both apps share.
- `core`: Dependency injection, downloads and background work.
- `data`: Jellyfin API, repositories and the Room database.
- `player/core`, `player/local`: ExoPlayer and mpv.

## Conventions

- Settings use the keys in `AppPreferences`.
- Dependencies are declared in `gradle/libs.versions.toml`, app and SDK versions in `buildSrc/src/main/kotlin/Versions.kt`.
- A change of the database needs a higher version, a migration and the exported schema in `data/schemas`.
