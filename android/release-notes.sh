#!/usr/bin/env bash
# Writes a release's "What's new": the commits that changed the app (android/)
# since the last release, one line each, newest first. android-release.yml
# gives it to the Play Console (which shows it to testers and in the store, up
# to 500 characters per language) and to the GitHub release.
#
#   android/release-notes.sh android-3 <sha>          -> the text
#   android/release-notes.sh android-3 <sha> --json   -> PLAY_RELEASE_NOTES_JSON
#
# With no earlier release (or its tag missing), it lists the last ten commits
# that changed the app. Only a commit's first line is used, so write it for
# people: "Sky: a new look…", not "fix lint".
set -euo pipefail

from=${1:?usage: release-notes.sh <previous tag> <commit> [--json]}
to=${2:?usage: release-notes.sh <previous tag> <commit> [--json]}
json=${3:-}
limit=500

if git rev-parse -q --verify "refs/tags/$from" >/dev/null; then
  range=("$from..$to")
else
  range=(-n 10 "$to")
fi
mapfile -t subjects < <(git log --no-merges --format=%s "${range[@]}" -- android/)

text=''
for s in "${subjects[@]}"; do
  line="• $s"
  # Within Play's limit, leaving room for the line that says there's more.
  if (( ${#text} + ${#line} + 1 > limit - 20 )); then
    text+=$'\n'"• …and more"
    break
  fi
  text+=${text:+$'\n'}$line
done
[[ -n $text ]] || text="• Small fixes and improvements"

if [[ $json == --json ]]; then
  jq -cn --arg t "$text" '[{language: "en-US", text: $t}]'
else
  printf '%s\n' "$text"
fi
