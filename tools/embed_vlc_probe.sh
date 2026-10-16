#!/bin/bash
set -euo pipefail
# Release archives never link or embed this experimental dependency.
if [ "$CONFIGURATION" != 'Debug' ]; then
  # Xcode may reuse an existing bundle. Remove only artifacts this phase owns.
  python3 - <<'PYTHON'
import os
from pathlib import Path
import shutil
app = (Path(os.environ['TARGET_BUILD_DIR']) / os.environ['UNLOCALIZED_RESOURCES_FOLDER_PATH']).resolve()
framework = (Path(os.environ['TARGET_BUILD_DIR']) / os.environ['FRAMEWORKS_FOLDER_PATH'] / 'MobileVLCKit.framework').resolve()
if app.suffix != '.app' or not framework.is_relative_to(app):
    raise SystemExit('Refusing cleanup outside an application bundle')
if framework.exists():
    shutil.rmtree(framework)
for name in ('MobileVLCKit-NOTICE.txt', 'MobileVLCKit-COPYING.txt'):
    (app / 'ThirdParty' / name).unlink(missing_ok=True)
PYTHON
  exit 0
fi
vendor="$SRCROOT/Vendor/MobileVLCKit-binary"
if [ "$PLATFORM_NAME" = 'iphonesimulator' ]; then
  slice='ios-arm64_i386_x86_64-simulator'
else
  slice='ios-arm64_armv7_armv7s'
fi
framework="$vendor/MobileVLCKit.xcframework/$slice/MobileVLCKit.framework"
if [ ! -d "$framework" ]; then
  echo 'error: Missing Debug VLC prototype dependency. Run bash tools/setup_vlc_probe.sh from the repository root.' >&2
  exit 1
fi
output="$TARGET_BUILD_DIR/$FRAMEWORKS_FOLDER_PATH"
mkdir -p "$output"
rsync -a --delete "$framework/" "$output/MobileVLCKit.framework/"
if [ -n "${EXPANDED_CODE_SIGN_IDENTITY:-}" ]; then
  /usr/bin/codesign --force --sign "$EXPANDED_CODE_SIGN_IDENTITY" --preserve-metadata=identifier,entitlements "$output/MobileVLCKit.framework"
fi
resources="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/ThirdParty"
mkdir -p "$resources"
cp "$vendor/COPYING.txt" "$resources/MobileVLCKit-COPYING.txt"
printf '%s\n' 'Experimental playback uses MobileVLCKit 3.7.3 by VideoLAN, LGPL 2.1 or later.' 'Source: https://code.videolan.org/videolan/VLCKit (319ed2c0); libVLC revision 79128878.' 'This component is present only in this local Debug prototype, not Release archives.' > "$resources/MobileVLCKit-NOTICE.txt"
