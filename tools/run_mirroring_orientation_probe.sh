#!/bin/bash
# Generated callbacks only. Run only after coordinating exclusive simulator/App Group use.
# PROBE_MODE=compile builds/signs without touching any simulator.
# PROBE_MODE=host-audit runs generated CoreImage/JPEG/reconstruction tests on the Mac only.
# PROBE_SWAP_ORIENTATION=1 makes the host audit swap 6/8 and must FAIL.
# PROBE_NEGATIVE_CONTROL=1 omits orientation attachments; the probe must FAIL at EXIF3 on the corner
# oracle, and the runner then exits 0 (any other outcome, including a pass, exits non-zero).
set -euo pipefail
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode 26.5.app/Contents/Developer}"
export PYTHONDONTWRITEBYTECODE=1
MODE="${PROBE_MODE:-run}"
case "$MODE" in compile|run|host-audit) ;; *) echo 'PROBE_MODE must be compile, run or host-audit' >&2; exit 2 ;; esac
if [[ "$MODE" == run ]]; then : "${SIMULATOR_UDID:?Set a coordinated booted iOS simulator UDID}"; fi
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD="$(mktemp -d /tmp/streambox-mirror-orientation.XXXXXX)"
if [[ "$MODE" == host-audit ]]; then
  HOST_SDK="$(xcrun --sdk macosx --show-sdk-path)"
  export SDKROOT="$HOST_SDK"
  xcrun --sdk macosx swiftc -swift-version 5 -parse-as-library -sdk "$HOST_SDK" \
    "$ROOT/tools/mirroring_orientation_probe.swift" -module-cache-path "$BUILD/module-cache" -o "$BUILD/orientation-host-audit"
  if [[ "${PROBE_SWAP_ORIENTATION:-0}" == 1 ]]; then
    "$BUILD/orientation-host-audit" --swap-orientation
  else
    "$BUILD/orientation-host-audit"
  fi
  exit 0
fi
APP="$BUILD/MirrorOrientationProbe.app"
export BUILD APP
export RESULT_PATH="${RESULT_PATH:-/tmp/streambox-mirroring-orientation-results.json}"
mkdir -p "$APP"
SDK="$(xcrun --sdk iphonesimulator --show-sdk-path)"
export SDKROOT="$SDK"
xcrun --sdk iphonesimulator swiftc -D DEBUG -swift-version 5 -parse-as-library -sdk "$SDK" -target arm64-apple-ios15.3-simulator \
  "$ROOT/iosApp/MirroringShared/MirrorWire.swift" "$ROOT/iosApp/StreamBoxBroadcast/SampleHandler.swift" \
  "$ROOT/tools/mirroring_orientation_probe.swift" -module-cache-path "$BUILD/module-cache" -o "$APP/MirrorOrientationProbe"
python3 - <<'PYINFO'
import os, plistlib
from pathlib import Path
app = Path(os.environ['APP'])
(app/'Info.plist').write_bytes(plistlib.dumps(dict(CFBundleIdentifier='com.alicious.streambox.mirrororientationprobe',CFBundleExecutable='MirrorOrientationProbe',CFBundleName='Mirror Orientation Probe',CFBundlePackageType='APPL',CFBundleVersion='1',CFBundleShortVersionString='1.0',MinimumOSVersion='15.3',UIDeviceFamily=[1,2],UILaunchScreen={})))
(Path(os.environ['BUILD'])/'probe.entitlements').write_bytes(plistlib.dumps({'com.apple.security.application-groups':['group.com.alicious.streambox.mirroring']}))
PYINFO
codesign --force --sign - --entitlements "$BUILD/probe.entitlements" "$APP"
printf 'Compiled and signed: %s\n' "$APP"
if [[ "$MODE" == compile ]]; then exit 0; fi
export SIMULATOR_UDID
python3 - <<'PYRUN'
import json, os, pathlib, subprocess, time, uuid
udid=os.environ['SIMULATOR_UDID']; bundle='com.alicious.streambox.mirrororientationprobe'; run_id=str(uuid.uuid4())
def sim(*args, check=True):
    return subprocess.run(['xcrun','simctl',*args],check=check,text=True,capture_output=True,timeout=20)
launched=False
result_path=pathlib.Path(os.environ['RESULT_PATH'])
try:
    sim('install',udid,os.environ['APP'])
    args=[run_id]
    negative=os.environ.get('PROBE_NEGATIVE_CONTROL')=='1'
    if negative: args.append('--omit-orientation')
    sim('launch','--terminate-running-process',udid,bundle,*args); launched=True
    docs=pathlib.Path(sim('get_app_container',udid,bundle,'data').stdout.strip())/'Documents'
    deadline=time.monotonic()+40
    while time.monotonic()<deadline:
        path=docs/'results.json'
        if path.exists() and path.stat().st_size <= 16_384:
            result=json.loads(path.read_text())
            if result.get('runID')==run_id:
                result_path.write_text(json.dumps(result,indent=2)+'\n')
                print(json.dumps(result,indent=2),flush=True)
                if negative:
                    cases=[row.get('case') for row in result.get('results',[])]
                    failure=result.get('failure') or ''
                    if not result['allPassed'] and cases==['EXIF1'] and failure.startswith('EXIF3 ') and 'corner oracle' in failure:
                        print('Negative control OK: missing orientation failed at EXIF3 on the corner oracle.',flush=True)
                        break
                    raise SystemExit('Negative control did not fail at EXIF3 on the corner oracle')
                if not result['allPassed']: raise SystemExit(1)
                break
        time.sleep(.1)
    else: raise RuntimeError('generated callback probe deadline exceeded')
except (RuntimeError, subprocess.SubprocessError) as error:
    result_path.write_text(json.dumps(dict(runID=run_id,allPassed=False,failure=type(error).__name__))+'\n')
    raise SystemExit('Generated callback probe failed; see bounded result JSON')
finally:
    if launched:
        stopped=sim('terminate',udid,bundle,check=False)
        if stopped.returncode!=0: raise SystemExit('Generated callback probe termination failed')
        print('Generated callback probe stopped; simulator released.',flush=True)
PYRUN
