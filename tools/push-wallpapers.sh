#!/usr/bin/env bash
# Copy every picture in wallpapers/ to the launcher's wallpapers folder on the TV. They then show up in
# Home settings > Wallpaper, named after the file (tahoe_day.jpg -> "Tahoe Day").
# A depth wallpaper's layers (name-fg.webp, name-glass.jpg) go along and stay out of the list.
# Usage: TV_HOST=192.168.1.50 tools/push-wallpapers.sh [file...]
set -euo pipefail
: "${TV_HOST:?set TV_HOST to your TV IP, e.g. TV_HOST=192.168.1.50}"
cd "$(dirname "$0")/.."
DEST=/sdcard/Android/data/com.gathin.tvhome/files/wallpapers
PY=tools/venv/bin/python; [ -x "$PY" ] || PY=tools/venv/Scripts/python.exe   # Windows (Git Bash)
export MSYS_NO_PATHCONV=1   # Git Bash: leave /sdcard/... alone
tools/tvsh mkdir -p "$DEST"
FILES=("$@"); [ ${#FILES[@]} -gt 0 ] || FILES=(wallpapers/*.jpg wallpapers/*.jpeg wallpapers/*.png wallpapers/*.webp)
for f in "${FILES[@]}"; do
  [ -f "$f" ] || continue
  "$PY" -I tools/b64push.py "$f" "$DEST/$(basename "$f")" | grep -E "MATCH|rror"
done
