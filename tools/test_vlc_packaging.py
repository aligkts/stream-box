"""Run the Embed VLC engine phase against disposable fake vendor frameworks and app bundles."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

PHASE_NAME = subprocess.check_output([
    'ruby', '-e', 'require "xcodeproj"; p=Xcodeproj::Project.open("iosApp/iosApp.xcodeproj"); t=p.targets.find{|x| x.name=="iosApp"}; puts t.shell_script_build_phases.map(&:name).grep(/VLC/).join("|")'
], text=True).strip()
PHASE = subprocess.check_output([
    'ruby', '-e', 'require "xcodeproj"; p=Xcodeproj::Project.open("iosApp/iosApp.xcodeproj"); t=p.targets.find{|x| x.name=="iosApp"}; puts t.shell_script_build_phases.find{|x| x.name=~/VLC/}.shell_script'
], text=True)
REPO = Path(__file__).resolve().parent.parent


def fake_slice(root, sdk, archs):
    slice_dir = root / 'MobileVLCKit.xcframework' / sdk
    framework = slice_dir / 'MobileVLCKit.framework'
    for sub in ('Headers', 'PrivateHeaders', 'Modules'):
        (framework / sub).mkdir(parents=True)
        (framework / sub / 'marker').write_text(sub)
    (slice_dir / 'dSYMs').mkdir(parents=True)
    (slice_dir / 'dSYMs' / 'marker').write_text('dsym')
    source = slice_dir / 'stub.c'
    source.write_text('int stub(void) { return 1; }\n')
    command = ['xcrun', '-sdk', sdk_name(sdk), 'clang', '-dynamiclib', '-install_name',
               '@rpath/MobileVLCKit.framework/MobileVLCKit', '-o', str(framework / 'MobileVLCKit'), str(source)]
    for arch in archs:
        command += ['-arch', arch]
    subprocess.run(command, check=True, capture_output=True)
    (framework / 'Info.plist').write_text('<plist/>')


def sdk_name(slice_name):
    return 'iphonesimulator' if 'simulator' in slice_name else 'iphoneos'


class VLCPackagingTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls._vendor_dir = tempfile.TemporaryDirectory(prefix='streambox-vlc-vendor-')
        cls.vendor = Path(cls._vendor_dir.name)
        fake_slice(cls.vendor, 'ios-arm64_armv7_armv7s', ['arm64', 'arm64e'])
        fake_slice(cls.vendor, 'ios-arm64_i386_x86_64-simulator', ['arm64', 'x86_64'])
        (cls.vendor / 'COPYING.txt').write_text('GNU LESSER GENERAL PUBLIC LICENSE test copy')

    @classmethod
    def tearDownClass(cls):
        cls._vendor_dir.cleanup()

    def run_phase(self, config='Release', platform='iphoneos', archs='arm64', vendor=None, prepare=None):
        temporary = tempfile.TemporaryDirectory(prefix='streambox-vlc-packaging-')
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        (root / 'StreamBox.app/Frameworks').mkdir(parents=True)
        if prepare:
            prepare(root / 'StreamBox.app')
        env = dict(os.environ, CONFIGURATION=config, PLATFORM_NAME=platform, ARCHS=archs,
                   TARGET_BUILD_DIR=str(root), FRAMEWORKS_FOLDER_PATH='StreamBox.app/Frameworks',
                   UNLOCALIZED_RESOURCES_FOLDER_PATH='StreamBox.app', SRCROOT=str(REPO / 'iosApp'),
                   VLC_VENDOR_DIR=str(vendor or self.vendor))
        env.pop('EXPANDED_CODE_SIGN_IDENTITY', None)
        result = subprocess.run(['bash', '-c', PHASE], env=env, capture_output=True, text=True, cwd=REPO)
        return result, root / 'StreamBox.app'

    @staticmethod
    def archs_of(app):
        return subprocess.check_output(['lipo', '-archs', str(app / 'Frameworks/MobileVLCKit.framework/MobileVLCKit')], text=True).strip()

    @staticmethod
    def listing(app):
        return sorted(str(p.relative_to(app)) for p in app.rglob('*'))

    def test_phase_is_named_embed_vlc_engine(self):
        self.assertEqual('Embed VLC engine', PHASE_NAME)

    def test_release_device_embeds_thinned_framework(self):
        result, app = self.run_phase('Release', 'iphoneos', 'arm64')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual('arm64', self.archs_of(app))
        framework = app / 'Frameworks/MobileVLCKit.framework'
        for name in ('Headers', 'PrivateHeaders', 'Modules', 'dSYMs'):
            self.assertFalse((framework / name).exists(), name)
        self.assertFalse((app / 'Frameworks/dSYMs').exists())
        for name in ('COPYING', 'NOTICE', 'COMPONENTS'):
            self.assertTrue((app / f'ThirdParty/MobileVLCKit-{name}.txt').is_file(), name)
        notice = (app / 'ThirdParty/MobileVLCKit-NOTICE.txt').read_text()
        self.assertIn('LGPL', notice)
        self.assertIn('Source: https://code.videolan.org/videolan/VLCKit', notice)
        self.assertIn('Offer:', notice)
        self.assertNotIn('Debug', notice)

    def test_release_simulator_thins_to_archs(self):
        result, app = self.run_phase('Release', 'iphonesimulator', 'arm64')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual('arm64', self.archs_of(app))

    def test_debug_matches_release_layout(self):
        release, release_app = self.run_phase('Release')
        debug, debug_app = self.run_phase('Debug')
        self.assertEqual(0, release.returncode, release.stderr)
        self.assertEqual(0, debug.returncode, debug.stderr)
        self.assertEqual(self.listing(release_app), self.listing(debug_app))

    def test_missing_vendor_fails_in_release(self):
        result, _ = self.run_phase('Release', vendor=self.vendor / 'absent')
        self.assertNotEqual(0, result.returncode)
        self.assertIn('tools/setup_vlc.sh', result.stderr)

    def test_stale_output_replaced_unrelated_preserved(self):
        def prepare(app):
            (app / 'Frameworks/Shared.framework').mkdir()
            (app / 'Frameworks/Shared.framework/Shared').write_text('must remain')
            (app / 'Frameworks/MobileVLCKit.framework').mkdir()
            (app / 'Frameworks/MobileVLCKit.framework/stale').write_text('old')
            (app / 'ThirdParty').mkdir()
            (app / 'ThirdParty/other.txt').write_text('must remain')
        result, app = self.run_phase(prepare=prepare)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual('must remain', (app / 'Frameworks/Shared.framework/Shared').read_text())
        self.assertEqual('must remain', (app / 'ThirdParty/other.txt').read_text())
        self.assertFalse((app / 'Frameworks/MobileVLCKit.framework/stale').exists())


if __name__ == '__main__':
    unittest.main()
