#!/usr/bin/env bash
set -euo pipefail

# Syncs local git-ignored derived assets (offline PMTiles basemap, seed GTFS zip,
# and punctuality table) from the sibling iOS Routeline repository into :app assets.
# These files are listed in .gitignore and must never be committed to Git.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SOURCE_DATA_DIR="${1:-${PROJECT_ROOT}/../../iOS/Routeline/data}"
ASSETS_DIR="${PROJECT_ROOT}/app/src/main/assets"

mkdir -p "${ASSETS_DIR}/maps" "${ASSETS_DIR}/seed" "${ASSETS_DIR}/punctuality"

copy_if_present() {
  local src="$1"
  local dst="$2"
  local label="$3"
  if [[ -f "${src}" ]]; then
    cp -f "${src}" "${dst}"
    echo "Copied ${label} -> ${dst#${PROJECT_ROOT}/}"
  else
    echo "Skipped ${label} (not found at ${src})" >&2
  fi
}

copy_if_present "${SOURCE_DATA_DIR}/maps/madison.pmtiles" "${ASSETS_DIR}/maps/madison.pmtiles" "madison.pmtiles"
copy_if_present "${SOURCE_DATA_DIR}/seed/mmt_gtfs.zip" "${ASSETS_DIR}/seed/mmt_gtfs.zip" "mmt_gtfs.zip"
copy_if_present "${SOURCE_DATA_DIR}/punctuality/punctuality.json" "${ASSETS_DIR}/punctuality/punctuality.json" "punctuality.json"
