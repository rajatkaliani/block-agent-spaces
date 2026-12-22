#!/usr/bin/env bash
# Prints each screenshot as a small base64 JPEG between markers, so a reviewer who can read
# the job log but cannot download artifacts can still look at the pictures.
set -euo pipefail
dir="${1:?screenshot directory}"
size="${SHOT_SIZE:-960x540}"
quality="${SHOT_QUALITY:-62}"
shopt -s nullglob
for shot in "$dir"/*.png; do
  name="$(basename "$shot" .png)"
  echo "-----BEGIN SHOT $name-----"
  convert "$shot" -resize "$size" -quality "$quality" jpg:- | base64 -w 4000
  echo "-----END SHOT $name-----"
done
