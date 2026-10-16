"""Verify Release cleanup inside a disposable app bundle, including reused Debug output."""
import os
from pathlib import Path
import subprocess
import tempfile

with tempfile.TemporaryDirectory(prefix="streambox-vlc-packaging-") as directory:
    root = Path(directory)
    app = root / "StreamBox.app"
    framework = app / "Frameworks/MobileVLCKit.framework"
    other = app / "Frameworks/Shared.framework"
    resources = app / "ThirdParty"
    for folder in (framework, other, resources):
        folder.mkdir(parents=True, exist_ok=True)
    (framework / "MobileVLCKit").write_text("disposable probe binary")
    (other / "Shared").write_text("must remain")
    (resources / "MobileVLCKit-NOTICE.txt").write_text("probe notice")
    (resources / "MobileVLCKit-COPYING.txt").write_text("probe license")
    (resources / "other.txt").write_text("must remain")
    environment = dict(os.environ, CONFIGURATION="Release", TARGET_BUILD_DIR=str(root),
                       FRAMEWORKS_FOLDER_PATH="StreamBox.app/Frameworks", UNLOCALIZED_RESOURCES_FOLDER_PATH="StreamBox.app")
    subprocess.run(["bash", "tools/embed_vlc_probe.sh"], env=environment, check=True)
    assert not framework.exists(), "Release retained the Debug framework"
    assert not (resources / "MobileVLCKit-NOTICE.txt").exists()
    assert not (resources / "MobileVLCKit-COPYING.txt").exists()
    assert (other / "Shared").exists()
    assert (resources / "other.txt").exists()
print("Release cleanup passed; unrelated artifacts preserved.")
