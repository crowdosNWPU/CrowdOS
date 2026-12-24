#!/usr/bin/env sh
# Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
# Licensed under the Apache License, Version 2.0 (the "License");
# Copies built crowdos-web static assets into mobile/capacitor/www cleanly.

set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
CAP_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)"
DEFAULT_DIST="$CAP_DIR/../../crowdos-web/dist"
FALLBACK_STATIC="$CAP_DIR/../../crowdos-server/src/main/resources/static"
TARGET_DIR="$CAP_DIR/www"

SOURCE_DIR="${CROWDOS_WEB_DIST:-}"
if [ -z "$SOURCE_DIR" ]; then
  if [ -d "$DEFAULT_DIST" ] && [ -f "$DEFAULT_DIST/index.html" ]; then
    SOURCE_DIR="$DEFAULT_DIST"
  elif [ -d "$FALLBACK_STATIC" ] && [ -f "$FALLBACK_STATIC/index.html" ]; then
    SOURCE_DIR="$FALLBACK_STATIC"
  else
    echo "[CrowdOS Capacitor] ERROR: Built frontend assets not found." >&2
    echo "  Checked: $DEFAULT_DIST" >&2
    echo "  Checked: $FALLBACK_STATIC" >&2
    echo "  Build crowdos-web first:" >&2
    echo "    cd ../../crowdos-web && npm ci && npx vite build --outDir dist" >&2
    exit 1
  fi
fi

if [ ! -f "$SOURCE_DIR/index.html" ]; then
  echo "[CrowdOS Capacitor] ERROR: $SOURCE_DIR does not contain index.html" >&2
  exit 1
fi

echo "[CrowdOS Capacitor] Syncing web assets from: $SOURCE_DIR"
rm -rf "$TARGET_DIR"
mkdir -p "$TARGET_DIR"
cp -R "$SOURCE_DIR"/. "$TARGET_DIR"/

echo "[CrowdOS Capacitor] Synced cleanly into: $TARGET_DIR"
echo "[CrowdOS Capacitor] Next step: npx cap sync"
