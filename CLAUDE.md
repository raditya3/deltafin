@AGENTS.md

# New features

Every new feature, and every change of how one works, has to follow these principles:

@docs/principles.md

- When planning, say how the feature behaves offline and on a slow connection, and how many taps it takes.
- Before calling it done, go through the checklist at the end of the principles, and report what wasn't checked.

# End-to-end tests

Test as much as possible on the emulator. The user's Galaxy S26 Ultra comes last, and only for what the
emulator can't show.

| Step | Where | Server | What for |
|---|---|---|---|
| 1 | Unit tests | Pretend server of `testing` | Everything in `docs/flows.md` |
| 2 | Emulator, also as a budget phone | Pretend servers of `e2e` | Every changed flow, including errors, outages and slow networks |
| 3 | Emulator | The user's real servers | Login, real videos, real Seerr. Only if the change touches the servers |
| 4 | S26 Ultra | The user's real servers | What only a Samsung phone shows. Only when steps 1 to 3 pass |

Fix a problem and repeat the steps from 1. Don't go to the next step with a failing one. In the report, say
which steps ran, on which device, and what wasn't tested.

The addresses of the real servers are in `CLAUDE.local.md`, which isn't in git. If it's missing, ask the user.

## Commands

`e2e/device.sh` has the commands, and `e2e/servers.py` is a pretend Jellyfin and Seerr server. They work in Git
Bash, from the root of the project. Every new shell has to load them again:

```bash
. e2e/device.sh
```

- Look: `ui` lists the texts on the screen, `shot name` saves a picture in `e2e/.cache`.
- Tap: `tap_text Play`, `tap_field 1`, `tap_button 3`, `tap_add`, `open_settings`, `back`, `type_text "two words"`, `enter`.
- Check: `playing`, `downloads`, `crashes`, and `e2e/.cache/servers.log` for what the app has asked the server.
- Measure: `start_time`, `memory`, `smooth`, see "Budget phone" below.
- App: `install_app`, `open_app`, `close_app`. `reset_app` only works on the emulator.

They do nothing while another app is in front. Look with `ui` before and after a tap, never tap blindly.
The commands use the device of the last `use_emulator` or `use_phone`.

## Step 2: emulator with pretend servers

Build first. Don't run Gradle while the emulator starts, both need a lot of memory.

```bash
./gradlew assembleLibreDebug
. e2e/device.sh
use_emulator     # starts the S26 Ultra emulator if needed, and gets it online
start_servers
install_app
reset_app        # removes all data of the app
log_in           # adds http://127.0.0.1:18096 and logs in
```

Then go through the changed flow. Some examples:

- **Play**: once `make_video`, then `server stop=1` and `start_servers`. `tap_text "Test Movie"`, `tap_text Play`,
  and `playing` twice: the position has to grow. Without `make_video` the videos are random bytes, which can only
  be downloaded.
- **Previews while seeking**: play "Test Movie" and drag the seek bar. They go from blue to red. With
  `server previews=720`, as many as a movie of 2 hours has, `memory` has to stay about the same.
- **Download with an outage**: `server rate=100`, `tap_text "Second Movie"`, `tap_button 3`, `tap_text Internal`.
  Then `server offline=1`, and after a few seconds `server "offline=0&rate=3000"`. The log has to show that it
  continued (`bytes=…-`), and the sha256 of the file has to be the one in the first line of the log.
- **Smaller download**: "Long Movie" has 30 minutes. `tap_button 3`, `tap_text Smaller`, `tap_text Internal`. Every
  piece of 6 seconds shows its number, so a picture of the player tells if the position is right. The errors are
  `server convert=0`, `server broken=1` and `server subtitles=60`.
- **Offline**: `wifi off`, later `wifi on`.
- **Seerr**: `open_settings`, `tap_text Seerr`, `tap_field 1`, `type_text 127.0.0.1:5055`, `enter`. The errors
  are `server quickconnect=0` (password `test1234`), `server expired=1` and `server quota=1`.
- **Budget phone**: `stop_emulator`, then `BUDGET=1 use_emulator` starts it with 4 GB of memory, 2 cores and an
  HD+ screen. `start_time`, `memory`, and `smooth` after scrolling have to stay within the limits of
  `docs/principles.md`. The processor of the PC is faster than the one of a phone, so a good start time here
  proves nothing, but a worse one than before is a problem. A debug build is slower than a release.
- **App killed**: `close_app` is "Force stop", after which Android starts nothing until the app is opened. For
  the normal case, go to the home screen and run `adb shell am kill $APP`.

`crashes` has to say 0 at the end. Stop only what you have started: `stop_servers`, `stop_emulator`.

## Step 3: emulator with the real servers

Use `reset_app` and `add_server <address>` instead of `log_in`, then `tap_add` for the login screen. Ask the user to log in, or to approve the
Quick Connect code that the app shows. Never ask for the password, and never type it.

The data on these servers is real:

- Looking, searching and playing is fine. Playing changes the watch progress, so use a title the user has named.
- Ask before a Seerr request, which can start a real download on the server. Cancel it afterwards.
- Ask before changing favorites or the watched state, and put them back.
- No outages, load tests or wrong passwords. That's what the pretend servers are for.

## Step 4: S26 Ultra

Only for what the emulator can't show: Samsung freezing the app in the background, real Wi-Fi and battery,
decoding of real videos (HDR, 4K), speed and how it looks.

Ask the user first, and wait until they say that the phone is ready:

1. Auto Blocker off (Settings → Security and privacy). It may turn itself on again after about 30 minutes, which
   ends the connection, so have everything built and prepared before asking.
2. USB debugging on, cable in, and "Allow" tapped on the phone.
3. Phone unlocked, if the test needs the screen.

```bash
. e2e/device.sh
use_phone        # shows the model, and if it's locked
downloads        # write this down, and compare it at the end
install_app      # "Deltafin Debug", next to the normal app. Keeps its data
open_app
```

It's the user's own phone:

- Never uninstall the app or delete its data. Only update it, the downloads and logins have to stay.
- Only touch `$APP`. Leave the normal Deltafin, other apps and the Secure Folder alone, so always use user 0.
- If the phone is locked or another app is in front, stop and ask. Never unlock it.
- Change no settings of the phone. Reading the screen during a video can turn on the landscape lock, so compare
  `adb shell settings get system user_rotation` before and after, and put it back.
- Don't ask the user to set the battery usage to "Unrestricted". The app has to work without it.
- Samsung delays the alarms of a frozen app and lets jobs start late. Wait 10 to 15 minutes before you call a
  background download stuck. "Freecess" in `adb logcat` shows when the app was frozen.
- The pretend servers work here as well with `start_servers`, for outages. Run `stop_servers` afterwards.

At the end run `crashes`, compare `downloads`, remove only what the test has added, and tell the user that they
can turn Auto Blocker on again.


When a feature/fix is fully verified e2e and by user, add spec docs for it and test cases
