# One command of a reviewer, see brief.md. This is all that a reviewer may run, so it only lets through what a
# user could do, and the changes of the connection. `run.sh` sets PANEL_E2E and PANEL_SHOTS.

. "${PANEL_E2E:?started by run.sh}/device.sh"
is_phone && { echo "only on the emulator"; exit 1; }

size() { IFS=x read -r W H < <(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'); }
swipe() { in_front && size && adb shell input swipe $((W * $1 / 100)) $((H * $2 / 100)) $((W * $3 / 100)) $((H * $4 / 100)) 400; sleep 1; }

command=$1; shift
case $command in
    ui | tap_text | tap_field | tap_button | type_text | enter | back | open_app | close_app | playing | downloads | wifi)
        "$command" "$@" ;;
    shot)
        name=$(tr -cd 'a-zA-Z0-9_-' <<<"${1:-screen}")
        shot "$name" >/dev/null && cp "$OUT/$name.png" "$PANEL_SHOTS/" && echo "shots/$name.png" ;;
    tap_xy)
        [[ $1 =~ ^[0-9]+$ && $2 =~ ^[0-9]+$ ]] || { echo "tap_xy x y"; exit 1; }
        in_front && adb shell input tap "$1" "$2"; sleep 1.5 ;;
    scroll_down) swipe 50 75 50 30 ;;
    scroll_up) swipe 50 30 50 75 ;;
    swipe_left) swipe 85 50 15 50 ;;
    swipe_right) swipe 15 50 85 50 ;;
    big_text) adb shell settings put system font_scale "$([ "$1" = on ] && echo 1.5 || echo 1.0)"; sleep 2 ;;
    server)
        [[ $1 =~ ^(rate|delay|offline)=[0-9]+$ ]] || { echo "only rate, delay or offline"; exit 1; }
        server "$1" ;;
    *) echo "unknown command: $command"; exit 1 ;;
esac
