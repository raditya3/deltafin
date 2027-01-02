# Flows

Everything a user can do with Deltafin, and the tests that check it. Run all of them with
`./gradlew testLibreDebugUnitTest testDebugUnitTest`.

The tests use the real code, a real database and a pretend Jellyfin server (module `testing`), so
they need no device or network. What they can't cover is listed under
[Checked by hand](#checked-by-hand).

If you change a flow, change its row and its tests as well.

## Start and login

| Flow | What happens | Tests |
|---|---|---|
| Open the app | Goes to the setup, the login or the home screen, depending on what is stored | `MainViewModelTest` |
| Restore a backup on a new phone | Only settings are restored, so the app starts with the setup | `MainViewModelTest` |
| Local network permission | Asked once where Android needs it. Can be skipped, dismissing asks again next time | `SetupViewModelsTest` |
| Find servers in the network | Lists servers that answer | `SetupViewModelsTest` |
| Add a server | Connects and stores it once. Explains when the version is too old (needs 12.0) or nothing answers | `SetupRepositoryTest`, `SetupViewModelsTest` |
| Log in with a password | Stores the user and token. A wrong password stores nothing | `SetupRepositoryTest`, `SetupViewModelsTest` |
| Log in with Quick Connect | Shows a code, and waits until it is confirmed on another device | `SetupViewModelsTest` |
| Switch or remove users, servers and addresses | Uses the matching address and token. Removing a server removes its users | `SetupRepositoryTest`, `SetupViewModelsTest` |
| Update the app | Keeps servers, users and downloads of older versions | `DatabaseMigrationTest` |

## Browse

| Flow | What happens | Tests |
|---|---|---|
| Home screen | Shows suggestions, continue watching, next up and libraries, as chosen in the settings. They load at the same time, so a slow or failed one doesn't delay the others | `FilmViewModelsTest` |
| Libraries | Lists items, and remembers the sorting | `FilmViewModelsTest` |
| Collections, favorites, downloads | Grouped by movies, shows and episodes. An empty page says so, like a server without libraries for the user | `FilmViewModelsTest` |
| Movie, show, season, episode, person | Shows the details. A movie or episode shows the new position as soon as the player has stored it | `FilmViewModelsTest`, `JellyfinRepositoryTest` |
| Posters, backdrops and logos | Loaded from Jellyfin in about the size they are shown, in a few steps so that stored images are used again. The server never enlarges them | `JellyfinImageSizeTest` |
| Search | Finds items, and ignores an empty text. Says when nothing was found, which on the phone leads to the same search in Discover if Seerr is connected. A failed search is shown as an error with a retry button, without the results of another text | `FilmViewModelsTest`, `JellyfinRepositoryTest` |
| Mark as played or favorite | Sent to the server right away, or kept for later when it can't be reached | `FilmViewModelsTest`, `JellyfinRepositoryTest` |
| Server can't be reached | Shows an error with a retry button. Downloaded items are opened from the device. The home screen of the phone also leads to the downloads, and does so as well when the server is slow | `FilmViewModelsTest`, `JellyfinRepositoryTest` |

## Download (phone only)

| Flow | What happens | Tests |
|---|---|---|
| Start a download | Stores the item, then gets the video, subtitles, images, segments and preview images | `DownloadFlowTest`, `DownloaderViewModelTest` |
| Images of a download | At most 1920 x 1080 pixels, which is enough for posters and the top of a screen. Images that are already on the device are kept | `DownloadFlowTest`, `JellyfinImageSizeTest` |
| Download several episodes | The button of a show or season offers the next 5 unwatched episodes that aren't on the device, or the whole season, with their size. A show names the season, and continues in the next one. Skips what is downloaded or in the queue, and tries failed ones again | `EpisodeChoicesTest`, `EpisodeDownloadsTest`, `EpisodeDownloadViewModelTest`, `DownloadFlowTest` |
| Several episodes don't fit | Offers the first ones that do, and counts what is already in the queue. Says how much is missing when none fits | `EpisodeChoicesTest`, `EpisodeDownloadsTest`, `EpisodeDownloadViewModelTest` |
| Episodes can't be loaded | The sheet explains it and can try again. There is no button in offline mode | `EpisodeDownloadViewModelTest` |
| Follow or cancel the episodes of a show or season | Shows how many are left and why they wait. "Cancel all" keeps the finished ones | `EpisodeDownloadsTest`, `EpisodeDownloadViewModelTest` |
| Follow the progress | The button shows the progress, and why a download waits | `DownloaderViewModelTest`, `DownloadWaitReasonTest` |
| Download a smaller version | Next to the size of the original, a smaller size is offered with one tap, if it saves enough and the server allows it. The choice is remembered, and can be changed in the settings. Until a tenth is loaded, a tap on the card changes to the other size | `DownloadPlannerTest`, `DownloaderViewModelTest`, `EpisodeDownloadViewModelTest`, `SettingsTest` |
| The server makes a video smaller | It is loaded in pieces of 6 seconds, which are added to one file. Continues after an interruption with the missing piece, also when the server has forgotten its work. The server is told when it can stop | `ConversionFlowTest`, `TransportStreamTest`, `PieceListTest` |
| The server can't make a video smaller | Tries a few times, then shows an error that offers the original | `ConversionFlowTest`, `DownloadPlannerTest` |
| The server needs a while before it starts | The card says that the server is preparing the video, about 15 seconds on a real server | `DownloaderViewModelTest` |
| Subtitles of a smaller video | Embedded ones become files. They come after the video, because the server reads the whole original for them, which can take minutes | `ConversionFlowTest`, `DownloadQueueTest` |
| The server would draw subtitles into the picture | It's told not to. They couldn't be turned off, would be shown twice, and the server would need minutes before it starts | `ConversionFlowTest` |
| Choose subtitles of a smaller video | Only those that are there, without an empty entry | `PiecesDataSourceTest` |
| Time left | Shown on the card once the speed is known. For a smaller video it follows from the length that is loaded, because the size of the rest is unknown | `RemainingTimeTest` |
| Connection is lost | Continues at the same byte, never from the beginning | `ResumableFileDownloaderTest`, `DownloadFlowTest` |
| App is closed or killed | The remaining downloads are scheduled again. The file is checked against the last safe position | `DownloadSchedulerTest`, `ResumableFileDownloaderTest` |
| File changes on the server | Starts over instead of mixing two versions | `ResumableFileDownloaderTest`, `MediaIndexDownloaderTest` |
| List of downloads | Says for every movie how much is downloaded and why it isn't finished, or its size. Shows say how many episodes are finished | `DownloadSummariesTest` |
| Pause, resume, cancel, retry | Stops writing first. Cancelling removes all files | `DownloadFlowTest`, `DownloadGateTest`, `DownloadQueueTest` |
| Several downloads | One after another. A server that can't be reached doesn't block the others | `DownloadQueueTest` |
| Battery is low | Waits for the charger or the chosen level. "Start now" skips this once | `BatteryRuleTest`, `DownloadFlowTest`, `DownloadSchedulerTest`, `DownloadWorkerTest` |
| Wi-Fi, mobile data, roaming | Follows the settings | `DownloadSchedulerTest`, `DownloadWaitReasonTest` |
| Downloads have stopped | A notification opens the app, which continues them | `DownloadSchedulerTest` |
| Storage is full | Doesn't start, or stops with an error and keeps some space free | `DownloadFlowTest`, `ResumableFileDownloaderTest` |
| Server refuses the file, or the login has expired | Shows an error, and can be retried | `DownloadFlowTest`, `ResumableFileDownloaderTest` |
| Delete a download | Removes the files, and the show with its last episode. Asks first, with the name and size | `DownloadFlowTest`, `DownloaderViewModelTest` |
| Delete the downloads of a show or season | The Downloads tab has a button on every title, and a show or season has one when something is on the device. All episodes are selected, which can be changed to the watched ones or single ones, and the button says how much is deleted. Also removes what is still in the queue. Works without a connection | `StoredDownloadsTest`, `DeleteDownloadsViewModelTest` |
| Files are left over | Removed when no download needs them. Other files are never touched | `DownloadCleanerTest`, `DownloadFlowTest` |
| Malicious server | Ids that would leave the download directory are rejected | `DownloadStorageTest`, `DownloadFlowTest` |

## Play

| Flow | What happens | Tests |
|---|---|---|
| Play an item | Prefers a complete download, then the server, then a partial download. Continues at the last position | `PlaylistManagerTest` |
| Play a show or season | Starts with the next or first episode, then goes on with the following ones | `PlaylistManagerTest` |
| Play while downloading | Uses the bytes on the device, and only gets the missing ones from the server | `LocalFirstDataSourceTest`, `LocalFirstReaderTest` |
| Seek in a partial download | Works offline within the downloaded part, because the index is downloaded first | `MediaIndexTest`, `MediaIndexDownloaderTest`, `LocalFirstReaderTest` |
| Reach the missing part offline | Reports that it isn't downloaded yet | `LocalFirstDataSourceTest` |
| Play an incomplete smaller download | Plays what is there, also offline and while it grows. Preferred over the server if at least 5 minutes are left to play. At the end of it, the original from the server takes over, or a message says that the part is missing | `PiecesDataSourceTest`, `PlaylistManagerTest` |
| Label "From download" or "From server" | Follows where the bytes come from. The text itself is checked by hand | `LocalFirstReaderTest`, `LocalFirstDataSourceTest` |
| Preview images while seeking | Loaded from the device when they are downloaded | `JellyfinRepositoryTest` |
| Stop playback | Stores the position, except for the first 5%. Counts as watched near the end | `JellyfinRepositoryTest` |

## Offline

| Flow | What happens | Tests |
|---|---|---|
| Offline mode | Lists and searches the downloads, and finds the next episode | `JellyfinRepositoryTest` |
| Continue watching without a connection | The home screen lists the downloads that were started, also when offline mode is off. They show right away, until the server has answered | `FilmViewModelsTest`, `JellyfinRepositoryTest` |
| Watch without a connection | The position is kept, and sent once when the server is back, also if the download was deleted before | `JellyfinRepositoryTest`, `SyncWorkerTest`, `StoredDownloadsTest` |

## Settings

| Flow | What happens | Tests |
|---|---|---|
| Change a setting | Stored, and settings that depend on it are enabled | `SettingsTest` |
| Update from a version with mpv | The files and settings of mpv are removed once | `MpvCleanupWorkerTest` |

## Seerr (phone only)

The user can connect a [Seerr](https://github.com/seerr-team/seerr) server to request new movies and
shows. These tests also use a pretend Seerr server.

| Flow | What happens | Tests |
|---|---|---|
| Connect | Completes the address and logs in with Quick Connect, confirmed with the Jellyfin account of the app. Explains when there is no Seerr | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Connect with a password | Only asked when Quick Connect isn't possible. Works with Jellyfin and Seerr accounts, the password isn't stored | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Session has expired | Logs in again once, otherwise asks the user to do it | `SeerrRepositoryTest` |
| Disconnect, or remove the user | Removes the login, even if Seerr can't be reached. Every user has their own | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Discover | Shows recommendations first, then the actors of the watched movies, genres, trending titles, the own requests, popular and upcoming titles. The tab only exists when connected and online. Nothing of another user is shown after switching | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Load the discovery page | Shows every list as soon as it is there, and keeps the old ones when they can't be loaded again. Returning only loads what is missing, or everything after a request or cancellation, or after 15 minutes | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Large titles at the top | Up to five to swipe through, if possible recommendations that can be requested. Others are used when the recommendations take longer than 3 seconds. They are others when the tab is opened again or refreshed, but stay when the user returns from a title, or a part of the page can't be loaded again. They don't move by themselves, to save data and battery | `SeerrViewModelsTest` |
| Recommendations | Titles that are like what was watched lately in Jellyfin or requested, and like the one that is open. Works without the watched titles if Jellyfin can't tell them | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Browse with filters | Finds movies or shows by genre, rating, decade and length, sorted by popularity, rating or date. Keeps what also exists when the type is changed, and loads more at the end, with another try after an error | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Search for new titles | Starts after a short pause in typing, and loads more at the end, with another try after an error | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Find an actor | In Discover, in the search, in the cast of a title, or from their page in the library. Those in most of the movies that were watched lately are suggested, which Discover also works without | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Movies of an actor | Shows their name right away, then the movies in the library, which open in Jellyfin, other movies and shows, the best known first. Leaves out what isn't released, and where they only appear as themselves | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Play the movies of an actor | One after another. Starts with one that was already started, and leaves out the watched ones, unless there are no others. Plays all of them if Jellyfin can't tell | `SeerrRepositoryTest`, `SeerrViewModelsTest`, `PlaylistManagerTest` |
| Request a movie or seasons | Offers what isn't requested or available yet, if the account is allowed to. Asks which seasons if there are several. Shows the reason when Seerr refuses it | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Cancel a request | Only own requests that nobody has decided about yet | `SeerrRepositoryTest`, `SeerrViewModelsTest` |
| Open an available title | Goes to the movie or show in Jellyfin | `SeerrRepositoryTest` |

## Checked by hand

These have no automated test. Check the ones that a change touches on a device or an emulator:

- The layout of all screens on the phone and the TV, and the navigation between them
- Decoding and showing video, audio and subtitles, with ExoPlayer. Always check this after a change of
  the target Android version, see `TARGET_SDK` in `Versions.kt`
- Gestures, picture-in-picture, rotation, chapters, and the skip button in the player
- The text of the label "From download" or "From server"
- When Android really starts, stops or freezes the background download. The tests check what the app
  asks for, not what the device does. Samsung phones can freeze apps earlier than others
- Tapping the notifications
- The names of buttons that only have an icon, with TalkBack or `ui` of `e2e/device.sh`
- From a library search without a result to Discover, which has to search the same text. Without Seerr there
  is only a hint
- Moving the settings to a new phone with an Android backup
- The TV app as a whole. It shares the view models and the player with the phone app
- Things that Findroid doesn't support offline: favorites, persons, and the list of a whole library
