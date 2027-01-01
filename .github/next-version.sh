#!/usr/bin/env bash
# Prints the version of the next release, based on the commits since the latest one:
#   "feat!: ..." or a "BREAKING CHANGE:" in the text  1.2.3 -> 2.0.0
#   "feat: ..."                                       1.2.3 -> 1.3.0
#   anything else                                     1.2.3 -> 1.2.4
# Fails if there is nothing new to release.
set -euo pipefail

previous=$(git describe --tags --abbrev=0 --match 'v[0-9]*')
# The first releases had a build number at the end, for example v1.2.1-3
version=${previous#v}
IFS=. read -r major minor patch <<< "${version%%-*}"

if [ "$(git rev-list --count "$previous..HEAD")" = 0 ]; then
  echo "There is nothing new since $previous" >&2
  exit 1
fi
subjects=$(git log --no-merges --format=%s "$previous..HEAD")
texts=$(git log --no-merges --format=%b "$previous..HEAD")

if grep -qE '^[a-z]+(\([^)]*\))?!:' <<< "$subjects" || grep -qE '^BREAKING[ -]CHANGE:' <<< "$texts"; then
  echo "$((major + 1)).0.0"
elif grep -qE '^feat(\([^)]*\))?:' <<< "$subjects"; then
  echo "$major.$((minor + 1)).0"
else
  echo "$major.$minor.$((patch + 1))"
fi
