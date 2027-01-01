#!/usr/bin/env bash
# Prints the version of the next release, based on the commits since the latest one:
#   "feat!: ..." or a "BREAKING CHANGE:" in the text  0.2.3 -> 0.3.0
#   "feat: ..."                                       0.2.3 -> 0.3.0
#   anything else                                     0.2.3 -> 0.2.4
# The first number stays 0 while the app is an alpha, and the first release is 0.1.0.
# Fails if there is nothing new to release.
set -euo pipefail

previous=$(bash "$(dirname "$0")/previous-release.sh")

if [ "$(git rev-list --count "$previous..HEAD")" = 0 ]; then
  echo "There is nothing new since $previous" >&2
  exit 1
fi
if [[ $previous != v* ]]; then
  echo "0.1.0"
  exit
fi
IFS=. read -r major minor patch <<< "${previous#v}"
subjects=$(git log --no-merges --format=%s "$previous..HEAD")
texts=$(git log --no-merges --format=%b "$previous..HEAD")

if grep -qE '^[a-z]+(\([^)]*\))?!:' <<< "$subjects" || grep -qE '^BREAKING[ -]CHANGE:' <<< "$texts"; then
  echo "$major.$((minor + 1)).0"
elif grep -qE '^feat(\([^)]*\))?:' <<< "$subjects"; then
  echo "$major.$((minor + 1)).0"
else
  echo "$major.$minor.$((patch + 1))"
fi
