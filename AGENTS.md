# Deltafin

Deltafin is a fork of [Findroid](https://github.com/jarnedemeulemeester/findroid), a native Jellyfin client for Android phones and Android TV. It has features of its own, and regularly merges the changes of Findroid.

## Working with Findroid

- Keep changes in Findroid's own files small, so that new versions of Findroid stay easy to merge. Put new features in their own files.
- The package `dev.jdtech.jellyfin` and names such as `FindroidMovie` are kept for the same reason. The user never sees them.
- Findroid is credited in the about screen, the README and the store text. Keep it that way.

## Commands

- Build: `./gradlew assembleDebug`
- Test: `./gradlew testLibreDebugUnitTest testDebugUnitTest`
- Format: `./gradlew ktfmtFormat`, checked by `./gradlew ktfmtCheck`
- JDK 25 is used, always the newest one with long-term support. Gradle downloads it if it is missing, the version is in `Versions.kt`, `gradle/gradle-daemon-jvm.properties`, `build.yaml` and `release.yaml`

These checks run for every commit. Releases are started by hand, and need them to pass as well, see `.github/workflows/build.yaml` and `release.yaml`.

## Commits and versions

The type at the start of a commit message decides the version of the next release, see `.github/next-version.sh`. Nobody sets a version by hand. The first number stays 0 while the app is an alpha, and only the user decides when that ends. Choose the type by what changes for the people who use the app, not by how much code changes:

| Type | Use it when | Version |
|---|---|---|
| `feat!:`, `fix!:` or another type with `!` | An update takes something away or needs action: a feature or setting is removed, downloads or logins are lost, or a newer Android or Jellyfin server is required | Minor, 0.2.3 → 0.3.0 |
| `feat:` | They can do something new, or something works clearly differently | Minor, 0.2.3 → 0.3.0 |
| `fix:` | Something works that didn't before | Patch, 0.2.3 → 0.2.4 |
| `refactor:`, `test:`, `docs:`, `build:`, `ci:`, `chore:` | They notice nothing | Patch, 0.2.3 → 0.2.4 |

- The highest one since the last release counts, and only once: three features are still one minor version.
- With `!`, explain in the text of the commit what is lost and what to do about it.
- Ask the user before using `!`. If unsure between two others, take the lower one.
- `feat:` and `fix:` messages are the changelog of the release, see `.github/release-notes.sh`. Write them for the people who use the app.
- Keep different types in different commits, so that the changelog is right.

## Modules

- `app/phone`, `app/tv`: Two apps with their own Compose interface. Only the phone app has downloads.
- `modes/film`, `setup`, `settings`: View models and logic that both apps share.
- `modes/seerr`: Requests of new movies and shows with Seerr, only used by the phone app.
- `core`: Dependency injection, downloads and background work.
- `data`: Jellyfin API, repositories and the Room database.
- `player/core`, `player/local`: ExoPlayer.
- `testing`: Test database, pretend Jellyfin server and test data. Never part of the app.

## Conventions

- Settings use the keys in `AppPreferences`.
- Dependencies are declared in `gradle/libs.versions.toml`, app and SDK versions in `buildSrc/src/main/kotlin/Versions.kt`.
- All flows and their tests are listed in `docs/flows.md`. A new or changed flow needs its row and its tests.
- `docs/security.md` lists what has to stay safe, such as tokens that never appear in addresses, logs or backups.
- Classes get what they need in the constructor. Put an interface in front of Android services, so that tests can replace them.
- A change of the database needs a higher version, a migration and the exported schema in `data/schemas`.
