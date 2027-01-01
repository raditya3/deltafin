#!/usr/bin/env bash
# Prints the tag of the latest release. Before the first one, it prints the commit of Findroid that
# Deltafin started from, so that everything after it counts as new.
set -euo pipefail

findroid=8bb21834948056e09228d1309c7463be1e73d3b5

# Only 0.x, because the app is still an alpha. Findroid has tags such as v0.2.0 as well, which are in
# a clone that fetches from it. They are all older than the commit above.
tag=$(git tag --merged HEAD --no-merged "$findroid" --sort=-version:refname --list 'v0.*' | sed -n 1p)
echo "${tag:-$findroid}"
