#!/bin/bash
# Usage: SIMULATOR_UDID=... FIXTURE_DIR=/tmp/streambox-vlc-fixtures bash tools/run_vlc_format_probe.sh
# Requires existing owned fixtures, Python 3, Xcode, and the vendored simulator VLC framework.
# Optional: DEVELOPER_DIR, VLC_FRAMEWORK, RESULT_PATH, SCREENSHOT_PATH, PROBE_TIMEOUT (seconds).
# PROBE_KIND=timeout or network exercises real adapters and requires a current Debug Shared framework.
# network injects loopback HTTP stalls; use PROBE_TIMEOUT=300 for paced HLS startup.
# PROBE_KIND=errors drives a bare AVPlayer into real failures (403/404/closed port/no-range/MKV)
# and classifies the observed domains/codes with the shared Kotlin code table.
# PROBE_KIND=logging loads a credentialed 404 URL through VLCBackend and fails if the app's console
# or unified log mentions the credentials. PROBE_LEAK_CONTROL=1 turns on libVLC debug logging and
# then passes only when the scan does find them (proves the scan can see libVLC output).
set -euo pipefail
export PYTHONDONTWRITEBYTECODE=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode 26.5.app/Contents/Developer}"
: "${SIMULATOR_UDID:?Set SIMULATOR_UDID to an already booted iOS simulator}"
FIXTURE_DIR="${FIXTURE_DIR:-/tmp/streambox-vlc-fixtures}"
VLC_FRAMEWORK="${VLC_FRAMEWORK:-$ROOT/iosApp/Vendor/MobileVLCKit-binary/MobileVLCKit.xcframework/ios-arm64_i386_x86_64-simulator/MobileVLCKit.framework}"
RESULT_PATH="${RESULT_PATH:-/tmp/streambox-vlc-format-results.json}"
SCREENSHOT_PATH="${SCREENSHOT_PATH:-/tmp/streambox-vlc-format-playing.png}"
PROBE_TIMEOUT="${PROBE_TIMEOUT:-180}"
export ROOT FIXTURE_DIR VLC_FRAMEWORK RESULT_PATH SCREENSHOT_PATH PROBE_TIMEOUT
export PROBE_KIND="${PROBE_KIND:-formats}"
BUILD="$(mktemp -d /tmp/streambox-vlc-probe.XXXXXX)"
export BUILD
APP="$BUILD/VLCFormatProbe.app"
mkdir -p "$APP/Frameworks"
cp -R "$VLC_FRAMEWORK" "$APP/Frameworks/"
SDK="$(xcrun --sdk iphonesimulator --show-sdk-path)"
ARCH="${PROBE_ARCH:-$(uname -m)}"
SOURCES=("$ROOT/tools/vlc_format_probe.swift")
EXTRA=()
if [ "$PROBE_KIND" = timeout ] || [ "$PROBE_KIND" = network ] || [ "$PROBE_KIND" = logging ]; then
  SHARED_FRAMEWORK="${SHARED_FRAMEWORK:-$ROOT/shared/build/xcode-frameworks/Debug/iphonesimulator$(xcrun --sdk iphonesimulator --show-sdk-version)/Shared.framework}"
  SOURCES=("$ROOT/tools/vlc_${PROBE_KIND}_probe.swift" "$ROOT/iosApp/iosApp/Playback/VLCBackend.swift")
  EXTRA=(-F "$(dirname "$SHARED_FRAMEWORK")" -framework Shared -lsqlite3 -Xlinker -dead_strip)
elif [ "$PROBE_KIND" = errors ]; then
  SOURCES=("$ROOT/tools/native_error_probe.swift")
fi
xcrun swiftc "${SOURCES[@]}" ${EXTRA[@]+"${EXTRA[@]}"} -parse-as-library -sdk "$SDK" -target "$ARCH-apple-ios15.0-simulator" -F "$(dirname "$VLC_FRAMEWORK")" -framework UIKit -framework MobileVLCKit -Xlinker -rpath -Xlinker @executable_path/Frameworks -module-cache-path "$BUILD/module-cache" -o "$APP/VLCFormatProbe"
python3 - <<'PYINFO'
import os, plistlib
from pathlib import Path
app = Path(os.environ['BUILD']) / 'VLCFormatProbe.app'
with (app / 'Info.plist').open('wb') as f:
    plistlib.dump(dict(CFBundleIdentifier='com.alicious.streambox.vlcprobe', CFBundleExecutable='VLCFormatProbe', CFBundleName='VLC Format Probe', CFBundlePackageType='APPL', CFBundleVersion='1', CFBundleShortVersionString='1.0', MinimumOSVersion='15.0', UIDeviceFamily=[1,2], NSAppTransportSecurity=dict(NSAllowsArbitraryLoads=True), UILaunchScreen={}), f)
PYINFO
codesign --force --sign - "$APP/Frameworks/MobileVLCKit.framework"
codesign --force --sign - "$APP"
python3 - <<'PYRUN'
import functools, http.server, json, os, pathlib, re, socket, subprocess, sys, threading, time, uuid
sys.path.insert(0, str(pathlib.Path(os.environ["ROOT"]) / "tools"))
from vlc_probe_cleanup import cleanup_probe
fixtures = pathlib.Path(os.environ['FIXTURE_DIR']).resolve()
for name in ('owned.mp4', 'owned.ts', 'owned.mkv', 'owned.m3u8', 'corrupt.mp4'):
    if not (fixtures / name).is_file():
        raise SystemExit(f'Missing owned fixture: {name}')
network_up = threading.Event(); network_up.set()
logging_requests = [] # (path, carried Basic auth) only; never the header value
errors_kind = os.environ["PROBE_KIND"] == "errors"
def closed_port():
    with socket.socket() as probe_socket:
        probe_socket.bind(('127.0.0.1', 0)); return probe_socket.getsockname()[1]
CLOSED_PORT = closed_port() # bound then closed: connections are refused
class QuietHandler(http.server.SimpleHTTPRequestHandler):
    def do_GET(self):
        if os.environ["PROBE_KIND"] == "network" and self.path in ("/control/drop", "/control/restore"):
            if self.path.endswith("drop"): network_up.clear()
            else: network_up.set()
            self.send_response(204); self.end_headers(); return
        super().do_GET()
    def log_message(self, *args):
        if os.environ["PROBE_KIND"] == "logging":
            logging_requests.append(dict(path=self.path, basicAuth=self.headers.get('Authorization', '').startswith('Basic ')))
        if os.environ["PROBE_KIND"] == "network": print("Fixture HTTP:", self.command, self.path, flush=True)
    def send_head(self):
        # MP4 with a tail moov atom needs seekable HTTP input (single byte ranges).
        no_range = False
        if errors_kind:
            status = re.fullmatch(r'/status/(4\d\d)/.*', self.path)
            if status:
                self.send_error(int(status.group(1))); return None
            if self.path.startswith('/unreachable/'):
                self.send_response(302)
                self.send_header('Location', f'http://127.0.0.1:{CLOSED_PORT}/' + self.path.split('/', 2)[2])
                self.send_header('Content-Length', '0'); self.end_headers(); return None
            if self.path.startswith('/norange/'):
                no_range = True; self.path = '/' + self.path.split('/', 2)[2]
        path = pathlib.Path(self.translate_path(self.path))
        if not path.is_file():
            self.send_error(404); return None
        size = path.stat().st_size
        start, end = 0, size - 1
        value = None if no_range else self.headers.get('Range')
        if value:
            match = re.fullmatch(r'bytes=(\d*)-(\d*)', value.strip())
            if not match or not any(match.groups()):
                self.send_error(416); return None
            a, b = match.groups()
            if a:
                start = int(a); end = min(int(b), end) if b else end
            else:
                start = max(0, size - int(b))
            if start > end or start >= size:
                self.send_response(416); self.send_header('Content-Range', f'bytes */{size}'); self.end_headers(); return None
        self.send_response(206 if value else 200)
        if not no_range: self.send_header('Accept-Ranges', 'bytes')
        self.send_header('Content-Type', 'video/mp2t' if path.suffix == '.ts' else 'application/vnd.apple.mpegurl' if path.suffix == '.m3u8' else self.guess_type(str(path)))
        self.send_header('Content-Length', str(end - start + 1))
        if value: self.send_header('Content-Range', f'bytes {start}-{end}/{size}')
        self.end_headers()
        stream = path.open('rb'); stream.seek(start)
        self.remaining = end - start + 1
        return stream
    def copyfile(self, source, output):
        try:
            while self.remaining > 0:
                if os.environ["PROBE_KIND"] == "network":
                    if not network_up.wait(timeout=40): return
                    time.sleep(0.02)
                data = source.read(min(2048 if os.environ["PROBE_KIND"] == "network" else 65536, self.remaining))
                if not data: break
                output.write(data); self.remaining -= len(data)
        except (BrokenPipeError, ConnectionResetError):
            pass # VLC closes outstanding requests during seeks/async stop.
server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), functools.partial(QuietHandler, directory=str(fixtures)))
threading.Thread(target=server.serve_forever, daemon=True).start()
udid = os.environ['SIMULATOR_UDID']; bundle = 'com.alicious.streambox.vlcprobe'
def sim(*args, check=True):
    return subprocess.run(['xcrun', 'simctl', *args], check=check, text=True, capture_output=True, timeout=30)
def classify_error_rows(result):
    # Mirrors classifyNativeError; the code table is read from the Kotlin source, the single source of truth.
    source = (pathlib.Path(os.environ['ROOT']) / 'shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackErrorClassifier.kt').read_text()
    consts = dict(re.findall(r'private const val (\w+) = "([^"]+)"', source))
    table = {}
    for const, body in re.findall(r'(\w+) to mapOf\((.*?)\n    \)', source, re.S):
        for code, kind in re.findall(r'(-?\d+)L to PlaybackErrorKind\.(\w+)', body):
            table[(consts[const], int(code))] = kind
    blocking = ['Auth', 'Missing', 'Network', 'Protected']; switchable = ['Codec', 'Container', 'Transport']
    for row in result['results']:
        if not row.get('failed'): row['kind'] = None; continue
        codes = [(row['domain'], row['code'])] + [(u['domain'], u['code']) for u in row['underlying']]
        kinds = [table[c] for c in codes if c in table]
        kinds += {401: ['Auth'], 403: ['Auth'], 404: ['Missing'], 410: ['Missing']}.get(row.get('httpStatus'), [])
        row['kind'] = next((k for k in blocking if k in kinds), next((k for k in kinds if k in switchable), 'Unknown'))
        row['classifiedAsExpected'] = row['kind'] in row['expected']
    result['allPassed'] = result['allPassed'] and all(r.get('classifiedAsExpected') for r in result['results'])
logging_kind = os.environ["PROBE_KIND"] == "logging"
leak_control = logging_kind and os.environ.get("PROBE_LEAK_CONTROL") == "1"
SECRETS = ('SB_SENTINEL_9F2C', 'probeuser')
console_path = pathlib.Path(os.environ['BUILD']) / 'console.txt'
def scan_logging(result):
    # Console via --console-pty (stdout/stderr), plus the unified log for the probe process.
    time.sleep(1)
    console = console_path.read_text(errors='replace')
    # Narrow to this run's process: --last 2m can still hold an earlier run (e.g. the leak control).
    pid = re.search(rf'VLCLoggingProbe marker stdout {re.escape(run_id)} pid (\d+)', console)
    if not pid: raise SystemExit('Logging probe pid not found in console capture')
    shown = subprocess.run(['xcrun', 'simctl', 'spawn', udid, 'log', 'show', '--last', '2m', '--info', '--debug',
                            '--predicate', f'process == "VLCFormatProbe" AND processID == {pid.group(1)}'], text=True, capture_output=True, timeout=120)
    unified = shown.stdout + shown.stderr
    checks = dict(
        consoleCaptured=f'VLCLoggingProbe marker stdout {run_id}' in console,
        unifiedLogCaptured=shown.returncode == 0 and f'VLCLoggingProbe marker nslog {run_id}' in unified,
        pid=int(pid.group(1)), consoleBytes=len(console), unifiedLogBytes=len(unified),
        consoleLeaks=[s for s in SECRETS if s in console], unifiedLogLeaks=[s for s in SECRETS if s in unified],
        leakControl=leak_control,
        requests=logging_requests[:10],
    )
    result['logScan'] = checks
    reached = any(r['path'] == '/missing.ts' for r in logging_requests)
    captured = reached and checks['consoleCaptured'] and checks['unifiedLogCaptured']
    leaked = bool(checks['consoleLeaks'] or checks['unifiedLogLeaks'])
    result['allPassed'] = result['allPassed'] and captured and (leaked if leak_control else not leaked)
run_id = str(uuid.uuid4()); launched = False; console_proc = None
try:
    sim('install', udid, str(pathlib.Path(os.environ['BUILD']) / 'VLCFormatProbe.app'))
    if logging_kind:
        args = [f'http://127.0.0.1:{server.server_port}', run_id] + (['control'] if leak_control else [])
        console_file = console_path.open('w')
        console_proc = subprocess.Popen(['xcrun', 'simctl', 'launch', '--console-pty', '--terminate-running-process', udid, bundle, *args],
                                        stdin=subprocess.DEVNULL, stdout=console_file, stderr=subprocess.STDOUT)
        launch_deadline = time.monotonic() + 30
        while 'VLCLoggingProbe marker stdout' not in console_path.read_text(errors='replace'):
            if console_proc.poll() is not None or time.monotonic() > launch_deadline:
                raise SystemExit('Logging probe did not start')
            time.sleep(0.1)
    else:
        sim('launch', '--terminate-running-process', udid, bundle, f'http://127.0.0.1:{server.server_port}', run_id)
    launched = True
    documents = pathlib.Path(sim('get_app_container', udid, bundle, 'data').stdout.strip()) / 'Documents'
    deadline = time.monotonic() + float(os.environ['PROBE_TIMEOUT']); captured = False
    while time.monotonic() < deadline:
        ready = documents / 'capture-ready'
        if not captured and ready.exists() and ready.read_text() == run_id:
            shot = sim('io', udid, 'screenshot', os.environ['SCREENSHOT_PATH'], check=False)
            captured = True
            print('Screenshot:', os.environ['SCREENSHOT_PATH'] if shot.returncode == 0 else 'capture failed', flush=True)
        result_file = documents / 'results.json'
        if result_file.exists():
            result = json.loads(result_file.read_text())
            if result.get('runID') == run_id:
                if errors_kind: classify_error_rows(result)
                if logging_kind: scan_logging(result)
                pathlib.Path(os.environ['RESULT_PATH']).write_text(json.dumps(result, indent=2) + '\n')
                print(json.dumps(result, indent=2), flush=True)
                if not result['allPassed']: raise SystemExit(1)
                break
        time.sleep(0.15)
    else:
        pathlib.Path(os.environ['RESULT_PATH']).write_text(json.dumps(dict(runID=run_id, allPassed=False, failure='runner deadline exceeded; app terminated')) + '\n')
        raise SystemExit('Bounded probe deadline exceeded')
finally:
    try:
        cleanup_probe(sim, udid, bundle, launched, network_up, server)
        if console_proc is not None:
            try: console_proc.wait(timeout=10)
            except subprocess.TimeoutExpired: console_proc.kill()
    except Exception as error:
        result_path = pathlib.Path(os.environ['RESULT_PATH'])
        result = json.loads(result_path.read_text()) if result_path.exists() else dict(runID=run_id)
        if result.get('runID') != run_id: result = dict(runID=run_id)
        result.update(allPassed=False, cleanupFailure=str(error))
        result_path.write_text(json.dumps(result, indent=2) + '\n')
        raise
PYRUN
