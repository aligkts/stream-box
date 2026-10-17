#!/bin/bash
# Embeds the unmodified, replaceable MobileVLCKit dynamic framework in every configuration,
# thinned to $ARCHS, together with the LGPL license, notice and component list.
set -euo pipefail
# Archive/export (ACTION=install) is distribution: blocked until the owner closes the licence gates.
approval="$SRCROOT/ThirdParty/DISTRIBUTION_APPROVED"
if [ "${ACTION:-build}" = 'install' ] && [ ! -f "$approval" ]; then
  echo "error: Distribution blocked: owner gates G1 (LGPL approach under App Store signing) and G3 (complete component list; libzvbi may be GPL-only) are open. See docs/STORE.md. After both are closed, the owner creates iosApp/ThirdParty/DISTRIBUTION_APPROVED to allow archives." >&2
  exit 1
fi
vendor="${VLC_VENDOR_DIR:-$SRCROOT/Vendor/MobileVLCKit-binary}"
if [ "$PLATFORM_NAME" = 'iphonesimulator' ]; then
  slice='ios-arm64_i386_x86_64-simulator'
else
  slice='ios-arm64_armv7_armv7s'
fi
framework="$vendor/MobileVLCKit.xcframework/$slice/MobileVLCKit.framework"
if [ ! -d "$framework" ] || [ ! -f "$vendor/COPYING.txt" ]; then
  echo 'error: Missing MobileVLCKit. Run bash tools/setup_vlc.sh from the repository root.' >&2
  exit 1
fi
notices="$SRCROOT/ThirdParty"
for name in MobileVLCKit-NOTICE.txt MobileVLCKit-COMPONENTS.txt; do
  if [ ! -f "$notices/$name" ]; then
    echo "error: Missing $notices/$name" >&2
    exit 1
  fi
done
# Delete only artifacts this phase owns, and only inside the application bundle.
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
PYTHON
output="$TARGET_BUILD_DIR/$FRAMEWORKS_FOLDER_PATH"
mkdir -p "$output"
rsync -a --delete --exclude Headers --exclude PrivateHeaders --exclude Modules "$framework/" "$output/MobileVLCKit.framework/"
binary="$output/MobileVLCKit.framework/MobileVLCKit"
for arch in $(/usr/bin/lipo -archs "$binary"); do
  case " $ARCHS " in
    *" $arch "*) ;;
    *) /usr/bin/lipo -remove "$arch" "$binary" -output "$binary" ;;
  esac
done
if [ -n "${EXPANDED_CODE_SIGN_IDENTITY:-}" ]; then
  /usr/bin/codesign --force --sign "$EXPANDED_CODE_SIGN_IDENTITY" --preserve-metadata=identifier,entitlements "$output/MobileVLCKit.framework"
fi
resources="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/ThirdParty"
mkdir -p "$resources"
cp "$vendor/COPYING.txt" "$resources/MobileVLCKit-COPYING.txt"
cp "$notices/MobileVLCKit-NOTICE.txt" "$resources/MobileVLCKit-NOTICE.txt"
cp "$notices/MobileVLCKit-COMPONENTS.txt" "$resources/MobileVLCKit-COMPONENTS.txt"
