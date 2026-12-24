# Security

Results of the review of the whole app in December 2026.

## How the app protects its data

- The login token is only sent in the `Authorization` header. Addresses of videos, images and
  subtitles don't contain it, and it isn't logged.
- Tokens are stored in the private database of the app. Backups only contain the settings, so the
  user has to log in again on a new phone.
- Only the start screen can be opened by other apps.
- Files are only written to the directory of the app. Ids from a server that would lead somewhere
  else are rejected.
- A download only uses the token of the server it was started on, and only sends it to that server.

## How releases are protected

- The signing key and its passwords are GitHub secrets. Only the release job can read them, and it
  only runs when it is started by hand on `main`.
- GitHub Actions are set to exact commits, and the download of Gradle is checked with a checksum.
- `local.properties` and keystore files are ignored by git.

## Known limits

These are choices of Findroid that Deltafin keeps:

- **HTTP is allowed.** Many home servers have no certificate. Anyone in the same network can then
  read the password and the token. Use HTTPS if the server can be reached from the internet.
- **Certificates installed by the user are trusted.** This is needed for servers with their own
  certificate.
- **mpv doesn't check certificates** (`tls-verify=no`). Somebody in the network could replace a
  video, but not read the token. ExoPlayer, the default, does check them.
- Trailer links are opened as the server sends them.

## Report a problem

Please don't describe a vulnerability in a public issue. Use "Report a vulnerability" in the
[Security tab](https://github.com/raditya3/deltafin/security) if it is available, or open an issue
that only asks for a private contact.
