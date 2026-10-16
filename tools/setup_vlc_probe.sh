#!/bin/bash
# Local Debug-only dependency, pinned to the official CocoaPods distribution and checksum.
set -euo pipefail
project_root="$(cd "$(dirname "$0")/.." && pwd)"
cache_dir="${VLC_PROBE_CACHE:-${TMPDIR:-/tmp}/streambox-vlc-download}"
archive="$cache_dir/MobileVLCKit-3.7.3.tar.xz"
expected='0d04059906962ddc9a7bd1ebaa12e1f9ae85eb2466116a97a2f46886dd27a0a9'
mkdir -p "$cache_dir"
if [ ! -f "$archive" ]; then
  curl --fail --location --retry 2 --connect-timeout 20 'https://download.videolan.org/pub/cocoapods/prod/MobileVLCKit-3.7.3-319ed2c0-79128878.tar.xz' -o "$archive"
fi
actual="$(shasum -a 256 "$archive" | cut -d ' ' -f 1)"
if [ "$actual" != "$expected" ]; then
  echo 'MobileVLCKit checksum mismatch; cached archive was not extracted.' >&2
  exit 1
fi
mkdir -p "$project_root/iosApp/Vendor"
tar -xJf "$archive" -C "$project_root/iosApp/Vendor" MobileVLCKit-binary/MobileVLCKit.xcframework MobileVLCKit-binary/COPYING.txt
printf '%s\n' 'MobileVLCKit 3.7.3 verified and installed locally for Debug builds.'
