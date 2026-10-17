#!/usr/bin/env python3
"""Inspect a built StreamBox.app and exit 0 only if it has the Release (P1.1) shape.

Usage: python3 tools/inspect_release_app.py path/to/StreamBox.app [--archs "arm64"]

Checks: the thinned MobileVLCKit framework (archs equal the app's own archs unless --archs is
given), its @rpath linkage, the three bundled license files (NOTICE identical to the repo copy),
no Debug mirroring extension, symbols or ReplayKit linkage, and the Live Activity extension.
"""
import argparse
from pathlib import Path
import plistlib
import subprocess
import sys

REPO = Path(__file__).resolve().parent.parent
REPO_NOTICE = REPO / 'iosApp/ThirdParty/MobileVLCKit-NOTICE.txt'
VLC_LINK = '@rpath/MobileVLCKit.framework/MobileVLCKit'
MIRROR_SYMBOLS = ('MirrorReceiver', 'MirrorRenderer', 'MirrorLabView')
LICENSE_FILES = ('MobileVLCKit-NOTICE.txt', 'MobileVLCKit-COPYING.txt', 'MobileVLCKit-COMPONENTS.txt')


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True).stdout


def app_binaries(app):
    executable = plistlib.loads((app / 'Info.plist').read_bytes())['CFBundleExecutable']
    main = app / executable
    # Debug builds may move the code into <name>.debug.dylib; inspect it too when present.
    return main, [main] + [path for path in [app / f'{executable}.debug.dylib'] if path.exists()]


def inspect(app, archs=None):
    failures = []
    main, binaries = app_binaries(app)
    expected = set((archs or run('lipo', '-archs', str(main))).split())

    framework = app / 'Frameworks/MobileVLCKit.framework/MobileVLCKit'
    if not framework.is_file():
        failures.append('missing Frameworks/MobileVLCKit.framework/MobileVLCKit')
    else:
        actual = set(run('lipo', '-archs', str(framework)).split())
        if actual != expected:
            failures.append(f'MobileVLCKit archs {sorted(actual)} != built archs {sorted(expected)}')

    links = ''.join(run('otool', '-L', str(binary)) for binary in binaries)
    if VLC_LINK not in links:
        failures.append(f'app binary does not link {VLC_LINK}')
    if 'ReplayKit' in links:
        failures.append('app binary links ReplayKit')

    for name in LICENSE_FILES:
        if not (app / 'ThirdParty' / name).is_file():
            failures.append(f'missing ThirdParty/{name}')
    bundled_notice = app / 'ThirdParty/MobileVLCKit-NOTICE.txt'
    if bundled_notice.is_file() and bundled_notice.read_bytes() != REPO_NOTICE.read_bytes():
        failures.append('ThirdParty/MobileVLCKit-NOTICE.txt differs from iosApp/ThirdParty copy')

    if (app / 'PlugIns/StreamBoxBroadcast.appex').exists():
        failures.append('PlugIns/StreamBoxBroadcast.appex present (Debug mirroring)')
    symbols = ''.join(run('nm', str(binary)) for binary in binaries)
    for name in MIRROR_SYMBOLS:
        if name in symbols:
            failures.append(f'mirroring symbol {name} present')

    if not (app / 'PlugIns/StreamBoxLiveActivity.appex').is_dir():
        failures.append('missing PlugIns/StreamBoxLiveActivity.appex')
    return failures


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('app', type=Path)
    parser.add_argument('--archs', help='expected architectures (default: the app executable archs)')
    options = parser.parse_args()
    failures = inspect(options.app.resolve(), options.archs)
    for failure in failures:
        print(f'FAIL: {failure}')
    if failures:
        return 1
    print(f'OK: {options.app} has the Release shape')
    return 0


if __name__ == '__main__':
    sys.exit(main())
