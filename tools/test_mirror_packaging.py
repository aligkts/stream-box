"""Exercise the Xcode phase against disposable bundles; no source-text assertions."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

PHASE = subprocess.check_output([
    'ruby', '-e', 'require "xcodeproj"; p=Xcodeproj::Project.open("iosApp/iosApp.xcodeproj"); t=p.targets.find{|x| x.name=="iosApp"}; puts t.shell_script_build_phases.find{|x| x.name=="Embed screen mirroring extension"}.shell_script'
], text=True)

class MirrorPackagingTest(unittest.TestCase):
    def run_phase(self, config, missing=False):
        temporary = tempfile.TemporaryDirectory(prefix='streambox-mirror-packaging-')
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        products = root / 'products'
        source = products / 'StreamBoxBroadcast.appex'
        plugins = root / 'StreamBox.app/PlugIns'
        widget = plugins / 'StreamBoxLiveActivity.appex'
        widget.mkdir(parents=True)
        (widget / 'marker').write_text('preserve widget')
        target = plugins / 'StreamBoxBroadcast.appex'
        target.mkdir()
        (target / 'stale').write_text('old debug output')
        if not missing:
            source.mkdir(parents=True)
            (source / 'marker').write_text('broadcast test product')
        env = dict(os.environ, CONFIGURATION=config, TARGET_BUILD_DIR=str(root),
                   PLUGINS_FOLDER_PATH='StreamBox.app/PlugIns', BUILT_PRODUCTS_DIR=str(products))
        result = subprocess.run(['bash', '-c', PHASE], env=env, capture_output=True, text=True)
        return result, target, widget

    def test_debug_embeds_the_built_extension(self):
        result, target, widget = self.run_phase('Debug')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual('broadcast test product', (target / 'marker').read_text())
        self.assertTrue((widget / 'marker').exists())

    def test_release_embeds_the_built_extension_and_keeps_widget(self):
        result, target, widget = self.run_phase('Release')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual('broadcast test product', (target / 'marker').read_text())
        self.assertFalse((target / 'stale').exists())
        self.assertTrue((widget / 'marker').exists())

    def test_missing_extension_fails_in_every_configuration(self):
        for config in ('Debug', 'Release'):
            result, _, _ = self.run_phase(config, missing=True)
            self.assertNotEqual(0, result.returncode, config)

if __name__ == '__main__': unittest.main()
