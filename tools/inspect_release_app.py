#!/usr/bin/env python3
"""Inspect a built StreamBox.app and exit 0 only if it has the Release (P1.1) shape.

Usage: python3 tools/inspect_release_app.py path/to/StreamBox.app [--archs "arm64"]

Checks: the thinned MobileVLCKit framework (archs equal the app's own archs unless --archs is
given), its @rpath linkage, the three bundled license files (NOTICE identical to the repo copy),
the Live Activity extension, and screen mirroring (P1.2): the broadcast upload extension with its
bundle id, the mirroring App Group in the app's and the extension's signed entitlements, the
receiver/renderer symbols, no Debug lab symbols, and an extension that links neither
Shared.framework nor MobileVLCKit and carries no text pointing at the Debug lab.
"""
import argparse
from pathlib import Path
import plistlib
import subprocess
import sys
import tempfile

REPO = Path(__file__).resolve().parent.parent
REPO_NOTICE = REPO / 'iosApp/ThirdParty/MobileVLCKit-NOTICE.txt'
VLC_LINK = '@rpath/MobileVLCKit.framework/MobileVLCKit'
BROADCAST_APPEX = 'PlugIns/StreamBoxBroadcast.appex'
BROADCAST_ID = 'com.alicious.streambox.Broadcast'
BROADCAST_POINT = 'com.apple.broadcast-services-upload'
MIRROR_GROUP = 'group.com.alicious.streambox.mirroring'
LAB_SYMBOLS = ('MirrorLabView', 'MirrorFloatingPreview')
REQUIRED_SYMBOLS = ('MirrorReceiver', 'MirrorRenderer')
# User-facing extension text must not point at the Debug-only mirroring lab.
LAB_TEXT = (b'mirroring preview',)
LICENSE_FILES = ('MobileVLCKit-NOTICE.txt', 'MobileVLCKit-COPYING.txt', 'MobileVLCKit-COMPONENTS.txt')


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True).stdout


def section_entitlements(binary):
    """Entitlements Xcode embeds in __TEXT,__entitlements (ad-hoc simulator signing)."""
    with tempfile.TemporaryDirectory(prefix='streambox-inspect-') as scratch:
        archs = run('lipo', '-archs', str(binary)).split()
        if len(archs) > 1:
            thin = Path(scratch) / 'thin'
            run('lipo', str(binary), '-thin', archs[0], '-output', str(thin))
            binary = thin
        lines = run('otool', '-l', str(binary)).splitlines()
        for index, line in enumerate(lines):
            if line.split() == ['sectname', '__entitlements']:
                fields = dict(entry.split(None, 1) for entry in
                              (item.strip() for item in lines[index + 1:index + 8]) if ' ' in entry)
                offset, size = int(fields['offset']), int(fields['size'], 16)
                with open(binary, 'rb') as handle:
                    handle.seek(offset)
                    return plistlib.loads(handle.read(size))
    return {}


def signed_groups(bundle):
    """App Groups in the bundle's signed entitlements, or in the embedded section when the
    simulator build is ad-hoc signed (its signature then carries an empty dictionary)."""
    result = subprocess.run(['codesign', '-d', '--entitlements', '-', '--xml', str(bundle)],
                            capture_output=True)
    entitlements = {}
    if result.returncode == 0 and result.stdout.strip():
        entitlements = plistlib.loads(result.stdout)
    if not entitlements:
        executable = plistlib.loads((bundle / 'Info.plist').read_bytes())['CFBundleExecutable']
        entitlements = section_entitlements(bundle / executable)
    return list(entitlements.get('com.apple.security.application-groups', []))


def inspect_broadcast(app, failures):
    appex = app / BROADCAST_APPEX
    if not appex.is_dir():
        failures.append(f'missing {BROADCAST_APPEX}')
        return
    info = plistlib.loads((appex / 'Info.plist').read_bytes())
    if info.get('CFBundleIdentifier') != BROADCAST_ID:
        failures.append(f'{BROADCAST_APPEX} bundle id {info.get("CFBundleIdentifier")!r} != {BROADCAST_ID}')
    point = info.get('NSExtension', {}).get('NSExtensionPointIdentifier')
    if point != BROADCAST_POINT:
        failures.append(f'{BROADCAST_APPEX} extension point {point!r} != {BROADCAST_POINT}')
    if MIRROR_GROUP not in signed_groups(appex):
        failures.append(f'{BROADCAST_APPEX} entitlements lack {MIRROR_GROUP}')
    links = run('otool', '-L', str(appex / info['CFBundleExecutable']))
    for forbidden in ('Shared.framework', 'MobileVLCKit'):
        if forbidden in links:
            failures.append(f'{BROADCAST_APPEX} links {forbidden}')
    contents = b''.join(path.read_bytes().lower() for path in appex.rglob('*') if path.is_file())
    for text in LAB_TEXT:
        if text in contents:
            failures.append(f'{BROADCAST_APPEX} contains Debug lab text {text.decode()!r}')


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

    for name in LICENSE_FILES:
        if not (app / 'ThirdParty' / name).is_file():
            failures.append(f'missing ThirdParty/{name}')
    bundled_notice = app / 'ThirdParty/MobileVLCKit-NOTICE.txt'
    if bundled_notice.is_file() and bundled_notice.read_bytes() != REPO_NOTICE.read_bytes():
        failures.append('ThirdParty/MobileVLCKit-NOTICE.txt differs from iosApp/ThirdParty copy')

    inspect_broadcast(app, failures)
    if MIRROR_GROUP not in signed_groups(app):
        failures.append(f'app entitlements lack {MIRROR_GROUP}')
    symbols = ''.join(run('nm', str(binary)) for binary in binaries)
    for name in REQUIRED_SYMBOLS:
        if name not in symbols:
            failures.append(f'missing mirroring symbol {name}')
    for name in LAB_SYMBOLS:
        if name in symbols:
            failures.append(f'Debug lab symbol {name} present')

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
