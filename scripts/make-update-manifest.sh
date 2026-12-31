#!/usr/bin/env bash
# Writes update.json, which the app reads to find new versions. Publish it in the same
# GitHub release as the APKs it lists.
# Usage: make-update-manifest.sh <versionCode> <versionName> <tag> <notes-file> <out.json> <abi=apk>...
set -euo pipefail
code=$1 name=$2 tag=$3 notes=$4 out=$5
shift 5
apks='{}'
for entry in "$@"; do
  abi=${entry%%=*} apk=${entry#*=}
  apks=$(jq -c --arg abi "$abi" --arg file "$(basename "$apk")" \
    --arg sha "$(sha256sum "$apk" | cut -d' ' -f1)" --argjson size "$(stat -c %s "$apk")" \
    '.[$abi] = {file: $file, sha256: $sha, size: $size}' <<<"$apks")
done
jq -n --argjson versionCode "$code" --arg versionName "$name" --arg tag "$tag" \
  --rawfile notes "$notes" --argjson apks "$apks" \
  '{versionCode: $versionCode, versionName: $versionName, tag: $tag, notes: $notes, apks: $apks}' > "$out"
