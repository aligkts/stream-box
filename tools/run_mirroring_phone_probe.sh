#!/bin/bash
# Synthetic capture callbacks through the real sender/receiver/renderer. Not a system-broadcast test.
set -euo pipefail
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode 26.5.app/Contents/Developer}"
export PYTHONDONTWRITEBYTECODE=1
: "${SIMULATOR_UDID:?Set a booted iOS simulator UDID}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD="$(mktemp -d /tmp/streambox-mirror-probe.XXXXXX)"
APP="$BUILD/MirrorPhoneProbe.app"
# Optional sustained memory soak after the first media phase (seconds, e.g. 600); 0 = off.
# A soak compares the footprint at minute 1 with the end, so it must last at least 120 s.
export PROBE_SOAK_SECONDS="${PROBE_SOAK_SECONDS:-0}"
if ! [[ "$PROBE_SOAK_SECONDS" =~ ^[0-9]+$ ]] || { (( PROBE_SOAK_SECONDS != 0 )) && (( PROBE_SOAK_SECONDS < 120 || PROBE_SOAK_SECONDS > 3600 )); }; then
  echo 'PROBE_SOAK_SECONDS must be 0 (off) or a whole number from 120 to 3600' >&2; exit 2
fi
export BUILD APP SIMULATOR_UDID
export RESULT_PATH="${RESULT_PATH:-/tmp/streambox-mirroring-phone-results.json}"
export SCREENSHOT_PATH="${SCREENSHOT_PATH:-/tmp/streambox-mirroring-phone.png}"
mkdir -p "$APP"
SDK="$(xcrun --sdk iphonesimulator --show-sdk-path)"
export SDKROOT="$SDK"
xcrun --sdk iphonesimulator swiftc -D DEBUG -swift-version 5 -parse-as-library -sdk "$SDK" -target arm64-apple-ios15.3-simulator \
  "$ROOT/iosApp/MirroringShared/MirrorWire.swift" "$ROOT/iosApp/StreamBoxBroadcast/SampleHandler.swift" \
  "$ROOT/iosApp/iosApp/Mirroring/MirrorReceiver.swift" "$ROOT/iosApp/iosApp/Mirroring/MirrorRenderer.swift" \
  "$ROOT/iosApp/iosApp/Mirroring/MirrorMetrics.swift" \
  "$ROOT/iosApp/iosApp/Mirroring/MirrorFloatingPreview.swift" "$ROOT/iosApp/iosApp/Mirroring/MirrorStatus.swift" \
  "$ROOT/iosApp/iosApp/Mirroring/MirrorSession.swift" "$ROOT/iosApp/iosApp/Dlna/DlnaReceiverDemand.swift" \
  "$ROOT/tools/mirroring_phone_probe.swift" -module-cache-path "$BUILD/module-cache" -o "$APP/MirrorPhoneProbe"
python3 - <<'PYINFO'
import os, plistlib
from pathlib import Path
app = Path(os.environ['APP'])
(app/'Info.plist').write_bytes(plistlib.dumps(dict(CFBundleIdentifier='com.alicious.streambox.mirrorprobe',CFBundleExecutable='MirrorPhoneProbe',CFBundleName='Mirror Phone Probe',CFBundlePackageType='APPL',CFBundleVersion='1',CFBundleShortVersionString='1.0',MinimumOSVersion='15.3',UIDeviceFamily=[1,2],UIBackgroundModes=['audio'],UILaunchScreen={})))
(Path(os.environ['BUILD'])/'probe.entitlements').write_bytes(plistlib.dumps({'com.apple.security.application-groups':['group.com.alicious.streambox.mirroring']}))
PYINFO
codesign --force --sign - --entitlements "$BUILD/probe.entitlements" "$APP"
python3 - <<'PYRUN'
import json, os, pathlib, subprocess, time, uuid
soak=float(os.environ.get('PROBE_SOAK_SECONDS') or 0)
if soak!=0 and not 120<=soak<=3600: raise SystemExit('PROBE_SOAK_SECONDS must be 0 (off) or from 120 to 3600')
udid=os.environ['SIMULATOR_UDID']; bundle='com.alicious.streambox.mirrorprobe'; run_id=str(uuid.uuid4())
child_env=dict(os.environ, SIMCTL_CHILD_PROBE_SOAK_SECONDS=str(int(soak)))
def sim(*args, check=True):
    return subprocess.run(['xcrun','simctl',*args],check=check,text=True,capture_output=True,timeout=30,env=child_env)
launched=False
try:
    sim('install',udid,os.environ['APP'])
    sim('launch','--terminate-running-process',udid,bundle,run_id);launched=True
    docs=pathlib.Path(sim('get_app_container',udid,bundle,'data').stdout.strip())/'Documents'
    deadline=time.monotonic()+65+soak; captured=False
    while time.monotonic()<deadline:
        ready=docs/'capture-ready'
        if not captured and ready.exists() and ready.read_text()==run_id:
            shot=sim('io',udid,'screenshot',os.environ['SCREENSHOT_PATH'],check=False)
            captured=True
            print('Synthetic preview screenshot:',os.environ['SCREENSHOT_PATH'] if shot.returncode==0 else 'failed',flush=True)
        result_file=docs/'results.json'
        if result_file.exists():
            result=json.loads(result_file.read_text())
            if result.get('runID')==run_id:
                pathlib.Path(os.environ['RESULT_PATH']).write_text(json.dumps(result,indent=2)+'\n')
                print(json.dumps(result,indent=2),flush=True)
                if not result['allPassed']:raise SystemExit(1)
                break
        time.sleep(.15)
    else:
        pathlib.Path(os.environ['RESULT_PATH']).write_text(json.dumps(dict(runID=run_id,allPassed=False,failure='synthetic probe deadline exceeded'))+'\n')
        raise SystemExit('Synthetic probe deadline exceeded')
finally:
    if launched:
        result=sim('terminate',udid,bundle,check=False)
        if result.returncode!=0:
            raise RuntimeError('Synthetic probe termination failed')
        print('Synthetic probe stopped; simulator released.',flush=True)
PYRUN
