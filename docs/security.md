# Security

Results of the review of the whole app in December 2026.

## How the app protects its data

- The login token is only sent in the `Authorization` header. Addresses of videos, images and
  subtitles don't contain it, and it isn't logged. Jellyfin puts it into the addresses of videos that
  it makes smaller, so the app removes it before it uses or stores them.
- Tokens are stored in the private database of the app. Backups only contain the settings, so the
  user has to log in again on a new phone.
- Only the start screen can be opened by other apps.
- Files are only written to the directory of the app. Ids from a server that would lead somewhere
  else are rejected.
- A download only uses the token of the server it was started on, and only sends it to that server.

## Seerr

- The session is stored in the private database like the token of Jellyfin, so it isn't in backups.
  It is only sent to the Seerr server it belongs to, and never logged. The password isn't stored.
- Seerr never gets the token of Jellyfin. For the login without a password, the app confirms a Quick
  Connect code of the server at the entered address. That server can then act as the user in
  Jellyfin, so the user should only enter the address of a Seerr server they trust.
- Seerr gets the TMDB numbers of a few titles that the user has watched lately, to recommend similar
  ones. It asks TMDB for them.
- HTTPS is tried first. If only HTTP works, the same limit as for Jellyfin applies, see below.
- It also gets the TMDB number of an actor whose page the user opens, but not which ones are suggested.
- Posters, backdrops and portraits come from `image.tmdb.org`, which sees the IP address of the device.

## How releases are protected

- The signing key and its passwords are GitHub secrets. Only the release job can read them, and it
  only runs when it is started by hand on `main`.
- GitHub Actions are set to exact commits, and the download of Gradle is checked with a checksum.
- Every change on `main` sends the list of libraries in the apps to GitHub, see
  `.github/workflows/libraries.yaml`. Dependabot warns if one of them has a known security problem.
- `local.properties` and keystore files are ignored by git.

## Known limits

These are choices of Findroid that Deltafin keeps:

- **HTTP is allowed.** Many home servers have no certificate. Anyone in the same network can then
  read the password and the token. Use HTTPS if the server can be reached from the internet.
- **Certificates installed by the user are trusted.** This is needed for servers with their own
  certificate.
- Trailer links are opened as the server sends them.

## Report a problem

Please don't describe a vulnerability in a public issue. Use "Report a vulnerability" in the
[Security tab](https://github.com/raditya3/deltafin/security) if it is available, or open an issue
that only asks for a private contact.
