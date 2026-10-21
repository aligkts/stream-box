#!/bin/bash
# Real iOS native PCM probe. Generate the owned spoken-video fixture first.
set -euo pipefail
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode 26.5.app/Contents/Developer}"
: "${SIMULATOR_UDID:?Set a booted iOS simulator UDID}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD="$(mktemp -d /tmp/streambox-caption-probe.XXXXXX)"
APP="$BUILD/LiveCaptionsProbe.app"
export BUILD APP SIMULATOR_UDID
mkdir -p "$APP"
SDK="$(xcrun --sdk iphonesimulator --show-sdk-path)"
xcrun --sdk iphonesimulator swiftc -swift-version 5 -parse-as-library -sdk "$SDK" -target arm64-apple-ios15.3-simulator \
  "$ROOT/iosApp/iosApp/Playback/CaptionAudioTap.swift" "$ROOT/iosApp/iosApp/Playback/CaptionTextTail.swift" "$ROOT/tools/live_captions_probe.swift" \
  -module-cache-path "$BUILD/module-cache" -o "$APP/LiveCaptionsProbe"
cp "$ROOT/build/live-captions-media/spoken-video.mov" "$APP/spoken-video.mov"
python3 - <<'PY'
import os,plistlib,pathlib
app=pathlib.Path(os.environ['APP'])
(app/'Info.plist').write_bytes(plistlib.dumps(dict(CFBundleIdentifier='com.alicious.streambox.captionprobe',CFBundleExecutable='LiveCaptionsProbe',CFBundleName='Live Captions Probe',CFBundlePackageType='APPL',CFBundleVersion='1',CFBundleShortVersionString='1.0',MinimumOSVersion='15.3',UIDeviceFamily=[1],UILaunchScreen={},NSAppTransportSecurity={'NSAllowsArbitraryLoads':True})))
PY
codesign --force --sign - "$APP"
python3 - <<'PY'
import os,pathlib,subprocess,time,uuid,json
udid=os.environ['SIMULATOR_UDID'];bundle='com.alicious.streambox.captionprobe';run=str(uuid.uuid4())
def sim(*args,check=True):return subprocess.run(['xcrun','simctl',*args],capture_output=True,text=True,check=check,timeout=30)
launched=False
try:
    sim('install',udid,os.environ['APP'])
    sim('launch','--terminate-running-process',udid,bundle,run);launched=True
    docs=pathlib.Path(sim('get_app_container',udid,bundle,'data').stdout.strip())/'Documents'
    deadline=time.monotonic()+50
    while time.monotonic()<deadline:
        file=docs/'results.json'
        if file.exists():
            result=json.loads(file.read_text())
            if result.get('runID')==run:
                pathlib.Path('/tmp/streambox-caption-tap-results.json').write_text(json.dumps(result,indent=2)+'\n')
                print(json.dumps(result,indent=2),flush=True)
                if not result['allPassed']:raise SystemExit(1)
                break
        time.sleep(.2)
    else:raise SystemExit('Caption tap probe timed out; no UI/audio acceptance claimed')
finally:
    if launched:sim('terminate',udid,bundle)
PY
