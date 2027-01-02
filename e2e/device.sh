# Commands to test the phone app on the emulator or a real phone: `. e2e/device.sh`
# CLAUDE.md explains when to use which. Works in Git Bash, run it in the root of the project.

E2E=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
OUT=$E2E/.cache
APP=io.github.raditya3.deltafin.debug
# Optional, to run next to another emulator and its servers: export EMULATOR_PORT=5556 JELLYFIN_PORT=18097
# SEERR_PORT=5056, and AVD=name for another device. The app uses the same addresses either way
EMULATOR=emulator-${EMULATOR_PORT:-5554}
SERVERS=localhost:${JELLYFIN_PORT:-18096}
mkdir -p "$OUT"

SDK=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$E2E/../local.properties" | tr -d '\r' | sed 's/\\\(.\)/\1/g')}
command -v cygpath >/dev/null && SDK=$(cygpath -u "$SDK")
SERIAL=$(cat "$OUT/serial" 2>/dev/null)

# Git Bash would change paths that are meant for the device
adb() { MSYS_NO_PATHCONV=1 "$SDK/platform-tools/adb" -s "${SERIAL:?first run use_emulator or use_phone}" "$@"; }
is_phone() { [[ $SERIAL != emulator-* ]]; }
wait_for() { local n=$1; shift; for _ in $(seq "$n"); do "$@" && return; sleep 1; done; return 1; }
booted() { [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }

# Starts the emulator if it isn't running. Another device than the first S26: AVD=name use_emulator
# As a phone of 15,000 to 20,000 rupees, see docs/principles.md: BUDGET=1 use_emulator
use_emulator() {
    SERIAL=$EMULATOR; echo "$SERIAL" >"$OUT/serial"
    booted || {
        local avd=${AVD:-$("$SDK/emulator/emulator" -list-avds | tr -d '\r' | grep -m1 S26)}
        # Without the snapshot, because it keeps the memory and cores it was made with
        nohup "$SDK/emulator/emulator" -avd "${avd:?no S26 emulator found, set AVD}" -port "${EMULATOR#emulator-}" -no-snapshot-save \
            ${BUDGET:+-no-snapshot-load -memory 4096 -cores 2} \
            -no-boot-anim -no-audio >"$OUT/emulator.log" 2>&1 &
        wait_for 90 booted || { echo "the emulator doesn't start, see $OUT/emulator.log"; return 1; }
    }
    budget "${BUDGET:+on}" || return
    # An earlier test may have left it offline
    wifi on && echo "emulator is ready"
}
# The screen of a budget phone. Only for the emulator
budget() {
    is_phone && { echo "only on the emulator"; return 1; }
    [ "$1" = on ] || { adb shell "wm size reset; wm density reset"; return; }
    adb shell "wm size 720x1600; wm density 280"
    local kb; kb=$(adb shell grep MemTotal /proc/meminfo | tr -dc 0-9)
    [ "$kb" -lt 4300000 ] || { echo "it has too much memory, run stop_emulator first"; return 1; }
}
wifi_connected() { adb shell cmd wifi status | grep -q "^Wifi is connected"; }
# wifi off also turns off mobile data, so that the device is offline. Only for the emulator
wifi() {
    is_phone && { echo "only on the emulator"; return 1; }
    [ "$1" = off ] && { adb shell "svc wifi disable; svc data disable"; return; }
    wifi_connected && return
    # Android never again connects by itself to a Wi-Fi that once had no internet
    adb shell "svc data enable; svc wifi enable; sleep 3; cmd wifi connect-network AndroidWifi open" >/dev/null
    wait_for 30 wifi_connected || { echo "Wi-Fi doesn't connect"; return 1; }
}
stop_emulator() { SERIAL=$EMULATOR adb emu kill; }

use_phone() {
    SERIAL=$("$SDK/platform-tools/adb" devices | tr -d '\r' | awk '$2=="device" && $1!~/^emulator/ {print $1; exit}')
    [ -n "$SERIAL" ] || { echo "no phone: check the cable, USB debugging and Auto Blocker"; return 1; }
    echo "$SERIAL" >"$OUT/serial"
    echo "$(adb shell getprop ro.product.model), $(locked && echo locked || echo unlocked)"
}
locked() { adb shell dumpsys window | grep -am1 isKeyguardShowing= | grep -q true; }

# Starts the pretend servers and lets the device reach them
start_servers() {
    curl -sf "$SERVERS/e2e" >/dev/null || {
        nohup python -u "$E2E/servers.py" >"$OUT/servers.log" 2>&1 &
        wait_for 15 curl -sf "$SERVERS/e2e" -o /dev/null || { cat "$OUT/servers.log"; return 1; }
    }
    adb reverse tcp:18096 "tcp:${JELLYFIN_PORT:-18096}" >/dev/null && adb reverse tcp:5055 "tcp:${SEERR_PORT:-5055}" >/dev/null && echo "servers are ready"
}
server() { curl -s "$SERVERS/e2e?$1"; echo; }
stop_servers() { adb reverse --remove-all 2>/dev/null; server stop=1; }

# Records a short video of the emulator for the servers, restart them afterwards
make_video() {
    is_phone && { echo "only on the emulator, a phone may show something private"; return 1; }
    adb shell 'screenrecord --time-limit 20 /sdcard/e2e.mp4 & for i in 1 2 3 4 5 6 7 8; do
        input keyevent KEYCODE_APP_SWITCH; sleep 1; input keyevent KEYCODE_HOME; sleep 1; done; wait'
    adb exec-out cat /sdcard/e2e.mp4 >"$OUT/video.mp4"; adb shell rm /sdcard/e2e.mp4; ls -l "$OUT/video.mp4"
}

# Updates the app and keeps its data. Only for the main profile, so that Secure Folder is left alone
install_app() {
    local abi apk; abi=$(adb shell getprop ro.product.cpu.abi | tr -d '\r')
    apk=$E2E/../app/phone/build/outputs/apk/libre/debug/phone-libre-$abi-debug.apk
    command -v cygpath >/dev/null && apk=$(cygpath -m "$apk")
    adb logcat -c; adb install --user 0 -r "$apk" | tail -1
}
open_app() { adb shell am start --user 0 -W -n $APP/dev.jdtech.jellyfin.MainActivity >/dev/null; sleep 2; }
close_app() { adb shell am force-stop $APP; }
reset_app() {
    is_phone && { echo "not on a phone, it would delete the downloads and logins there"; return 1; }
    adb shell pm clear $APP
    # Otherwise the first download asks for it, in a window of Android that covers the app
    adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
}

# Nothing is read or tapped while another app is open
in_front() {
    adb shell dumpsys activity activities | grep -am1 topResumedActivity | grep -q "$APP/" ||
        { echo "Deltafin isn't in front" >&2; return 1; }
}
dump() { in_front && adb exec-out uiautomator dump /dev/tty 2>/dev/null | sed 's/<node/\n<node/g'; }
ui() { dump | grep -oE '(text|content-desc)="[^"]+"' | cut -d= -f2-; }
shot() { in_front && adb exec-out screencap -p >"$OUT/${1:-screen}.png" && echo "$OUT/${1:-screen}.png"; }
tap_node() {
    local b; b=$(grep -oE 'bounds="[^"]+"' | sed -n "${1:-1}p" | tr -c '0-9\n' ' ')
    # shellcheck disable=SC2086
    set -- $b; [ $# = 4 ] || { echo "not found"; return 1; }
    adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 1.5
}
# The exact text, otherwise how a text starts, and optionally which one of several
tap_text() {
    local nodes found; nodes=$(dump) || return 1
    found=$(grep -F "\"$1\"" <<<"$nodes") || found=$(grep -F "\"$1" <<<"$nodes")
    tap_node "${2:-1}" <<<"$found"
}
tap_field() { dump | grep android.widget.EditText | tap_node "$1"; }
# A button that only has an icon, counted from the top. On a movie: 1 played, 2 favorite, 3 download
tap_button() { dump | grep android.widget.Button | grep 'clickable="true"' | tap_node "$1"; }
# The round button at the bottom, which has no text
tap_add() { dump | grep 'clickable="true"' | tail -1 | tap_node; }
# The gear on the home screen, which has no text either
open_settings() {
    local w h; IFS=x read -r w h < <(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+')
    in_front && adb shell input tap $((w * 91 / 100)) $((h * 67 / 1000)); sleep 1.5
}
type_text() { adb shell input text "${1// /%s}"; sleep 0.5; }
enter() { adb shell input keyevent KEYCODE_ENTER; sleep 2; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 1; }

# After reset_app or the first installation, up to the login screen
add_server() {
    open_app; tap_text Continue; ui | grep -q '"Not now"' && tap_text "Not now"
    tap_add; tap_field 1; type_text "$1"; enter
    wait_for 15 server_added || { echo "no answer from $1"; return 1; }
}
server_added() { ! ui | grep -q '"Server address"'; }
# Logs in to the pretend server
log_in() {
    add_server http://127.0.0.1:18096 || return
    tap_add; tap_field 1; type_text test; tap_field 2; type_text test; enter
    ui | grep -q '"Test Movie"' && echo "logged in" || { echo "login failed"; ui; return 1; }
}

downloads() { adb shell ls -l /sdcard/Android/data/$APP/files/downloads 2>/dev/null; }
playing() { adb shell dumpsys media_session | grep -A25 "$APP" | grep -om1 'state=PLAYING([0-9]*), position=[0-9]*'; }
# Closes the app and opens it 5 times. Milliseconds until the first picture, the middle one counts
start_time() {
    for _ in 1 2 3 4 5; do
        close_app; sleep 2
        adb shell am start --user 0 -W -n $APP/dev.jdtech.jellyfin.MainActivity | tr -d '\r' | sed -n 's/^TotalTime: //p'
        sleep 2
    done | sort -n | tr '\n' ' '; echo
}
# In KB: all memory of the app, and the images and other data outside of Java in "Native Heap"
memory() { adb shell dumpsys meminfo $APP | grep -E '^ +(Java Heap|Native Heap|Graphics|TOTAL PSS):'; }
# The frames since the last time it was called, for example after scrolling
smooth() {
    adb shell dumpsys gfxinfo $APP | grep -E '^(Total frames|Janky frames:|9[059]th percentile|Number Frozen)'
    adb shell dumpsys gfxinfo $APP reset >/dev/null
}
crashes() { echo "crashes: $(adb logcat -d -b crash | grep -c "Process: $APP")"; }
