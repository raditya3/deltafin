#!/usr/bin/env bash
# Lets the panel review the phone app, see README.md.
#   bash e2e/panel/run.sh                  all reviewers
#   bash e2e/panel/run.sh newcomer         only some, added to the newest round
# Needs a ready emulator, the pretend servers and the installed app.

PANEL=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
export PANEL_E2E=$PANEL/..
. "$PANEL_E2E/device.sh"
is_phone && { echo "the panel only uses the emulator"; exit 1; }
booted || { echo "first run use_emulator"; exit 1; }
curl -sf localhost:18096/e2e -o /dev/null || { echo "first run start_servers"; exit 1; }

ROUNDS=$OUT/panel
if [ $# = 0 ]; then
    ROUND=$ROUNDS/$(date +%Y-%m-%d-%H%M)
    reviewers=$(basename -s .md "$PANEL"/reviewers/*.md)
else
    ROUND=$(ls -d "$ROUNDS"/*/ 2>/dev/null | tail -1); ROUND=${ROUND%/}; ROUND=${ROUND:-$ROUNDS/$(date +%Y-%m-%d-%H%M)}
    reviewers=$*
fi
mkdir -p "$ROUND"

normal() {
    adb shell settings put system font_scale 1.0
    server "offline=0&delay=0&rate=768" >/dev/null
    wifi on
}

for reviewer in $reviewers; do
    file=$PANEL/reviewers/$reviewer.md
    [ -f "$file" ] || { echo "no reviewer $reviewer"; continue; }
    echo "== $reviewer"
    normal; reset_app >/dev/null
    if grep -q "^start: logged_in" "$file"; then
        log_in || { echo "$reviewer can't start"; continue; }
    else
        open_app
    fi

    # An empty folder outside of the project and no customizations, so that the reviewer doesn't get CLAUDE.md,
    # the documents or the code, and isn't influenced by what the developer wanted
    desk=$(mktemp -d)
    export PANEL_SHOTS=$desk/shots
    mkdir "$PANEL_SHOTS"; cp "$PANEL/try.sh" "$desk/"
    { cat "$PANEL/brief.md"; echo; grep -v "^start:" "$file"; } |
        (cd "$desk" && claude -p --safe-mode --strict-mcp-config --allowedTools "Bash(bash try.sh *)" \
            --disallowedTools Edit Write WebSearch WebFetch Agent) \
            >"$ROUND/$reviewer.txt" 2>"$ROUND/$reviewer.log" || echo "$reviewer failed, see $ROUND/$reviewer.log"
    rm -rf "${ROUND:?}/$reviewer"; cp -r "$PANEL_SHOTS" "$ROUND/$reviewer"; rm -r "$desk"
done
normal
crashes | tee "$ROUND/crashes.txt"
python "$PANEL/score.py" "$ROUND"
