import sys
import tempfile
import unittest
from pathlib import Path
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import check_foundation_apk as contents
from check_apk_upgrade import Identity, parse_identity, check_upgrade

PERSONAL = "com.sbr.avatar.foundation"
COMMUNITY = "com.sbr.avatar.community"
SHA = "a" * 64


class UpgradeTests(unittest.TestCase):
    def test_parse(self):
        self.assertEqual(parse_identity(
            f"package: name='{PERSONAL}' versionCode='112' versionName='4.9.5-rc.4'\n",
            f"Signer #1 certificate SHA-256 digest: {SHA.upper()}\n"),
            Identity(PERSONAL, 112, SHA))

    def test_refuse_unverified(self):
        badging = f"package: name='{PERSONAL}' versionCode='112'"
        for text in ("", "Signer #1 certificate SHA-256 digest: bad",
                     f"Signer #1 certificate SHA-256 digest: {SHA}\nSigner #2 certificate SHA-256 digest: {SHA}"):
            with self.assertRaises(ValueError):
                parse_identity(badging, text)

    def test_upgrade(self):
        old = Identity(PERSONAL, 112, SHA)
        check_upgrade(old, Identity(PERSONAL, 113, SHA), PERSONAL)
        for candidate in (Identity(COMMUNITY, 113, SHA),
                          Identity(PERSONAL, 111, SHA),
                          Identity(PERSONAL, 112, SHA),
                          Identity(PERSONAL, 113, "b" * 64)):
            with self.assertRaises(ValueError):
                check_upgrade(old, candidate, PERSONAL)


class ContentsTests(unittest.TestCase):
    def fixture(self, path, *, active=None, banned=None, extra=None, missing=None):
        with zipfile.ZipFile(path, "w") as z:
            for name in contents.REQUIRED_ASSETS:
                if name != missing:
                    z.writestr(name, b"fixture")
            names = list(contents.ACTIVE if active is None else active)
            if banned:
                names.append(banned)
            z.writestr("classes.dex", b" ".join(contents.descriptor(n) for n in names))
            if extra:
                z.writestr(extra, b"fixture")

    def test_current_adapters_and_retirement(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "fake.apk"
            self.fixture(p)
            contents.check(p)
            for name in contents.RETIRED_ASSETS:
                self.fixture(p, extra=name)
                with self.assertRaisesRegex(ValueError, "Retired or bundled weight files"):
                    contents.check(p)
            for name in ("LargeRuntimeRenderer", "HubPosePreview", "BenchmarkActivity",
                         "LiveRevisionWorkspace", "RendererHtml", "RendererTextureSource",
                         "RendererTexturePage", "RendererMetrics", "BenchmarkFixture",
                         "LiveMeshGeometry", "LiveRigGraph", "LiveMeshDiagram", "LiveRigDiagram", "HistoricalDraftExecutor",
                         "LargeRigEditing", "LargeMeshDrag", "HubRigCommands", "MeshSelection",
                         "MeshTopology", "RigMirror", "KeyformSheet",
                         "HubCreatorAssist", "MeshPoseInspector", "ModelQualityInspector",
                         "LargeWorkspace", "RigTexturePack"):
                self.fixture(p, banned=name)
                with self.assertRaisesRegex(ValueError, "Retired DEX class"):
                    contents.check(p)
            for kwargs in ({"banned": "AiModelBank"}, {"extra": "assets/model.onnx"},
                           {"missing": "assets/hand_landmarker.task"},
                           {"active": [n for n in contents.ACTIVE if n != "SamMaskInference"]}):
                self.fixture(p, **kwargs)
                with self.assertRaises(ValueError):
                    contents.check(p)


if __name__ == "__main__":
    unittest.main()
