#!/usr/bin/env bash
# Prints the changelog of the next release, based on the commits since the latest one:
#   "feat!: ..." or a "BREAKING CHANGE:" in the text  Important, with the text of the commit
#   "feat: ..."                                       New
#   "fix: ..."                                        Fixed
#   anything else                                     Other changes, folded
set -euo pipefail

previous=$(bash "$(dirname "$0")/previous-release.sh")
important='' new='' fixed='' other=''

for commit in $(git rev-list --no-merges "$previous..HEAD"); do
  subject=$(git log -1 --format=%s "$commit")
  # Without the lines at the end such as "Co-Authored-By:", which have names and addresses
  text=$(git log -1 --format=%b "$commit" | sed -E '/^[A-Za-z]+(-[A-Za-z]+)*-[Bb]y: /d')

  # "feat(player)!: add this" -> "feat", "!" and "add this"
  type='' breaking='' title=$subject
  if [[ $subject =~ ^([a-z]+)(\([^\)]*\))?(!?):\ *(.+)$ ]]; then
    type=${BASH_REMATCH[1]} breaking=${BASH_REMATCH[3]} title=${BASH_REMATCH[4]}
  fi
  if grep -qE '^BREAKING[ -]CHANGE:' <<< "$text"; then
    breaking='!'
  fi

  line="- ${title^}"$'\n'
  if [ -n "$breaking" ]; then
    important+=$line
    if [ -n "$text" ]; then
      # Every paragraph in one line, because GitHub keeps the line breaks of a release. Indented, so
      # that it belongs to the line above
      important+=$'\n'$(sed -E 's/^BREAKING[ -]CHANGE: *//' <<< "$text" | awk '
        /^$/ { if (open) print "\n"; open = 0; next }
        /^[-*] / && open { print ""; open = 0 }
        { printf "%s%s", open ? " " : "  ", $0; open = 1 }
        END { print "" }')$'\n\n'
    fi
  elif [ "$type" = feat ]; then
    new+=$line
  elif [ "$type" = fix ]; then
    fixed+=$line
  else
    other+=$line
  fi
done

echo 'Most phones need the `arm64-v8a` file.'
if [ -n "$important" ]; then printf '\n## Important\n\n%s' "$important"; fi
if [ -n "$new" ]; then printf '\n## New\n\n%s' "$new"; fi
if [ -n "$fixed" ]; then printf '\n## Fixed\n\n%s' "$fixed"; fi
if [ -n "$other" ]; then
  printf '\n<details>\n<summary>Other changes</summary>\n\n%s\n</details>\n' "$other"
fi
if [ -n "${GITHUB_REPOSITORY:-}" ]; then
  since=$previous
  if [[ $previous != v* ]]; then since=Findroid; fi
  printf '\n[All changes since %s](https://github.com/%s/compare/%s...v%s)\n' \
    "$since" "$GITHUB_REPOSITORY" "$previous" "$(bash "$(dirname "$0")/next-version.sh")"
fi
