import importlib.util
import io
import pathlib
import subprocess
import tempfile
import unittest
import zipfile

MODULE = pathlib.Path(__file__).resolve().parents[1] / "tools/public_source.py"
SPEC = importlib.util.spec_from_file_location("public_source", MODULE)
guard = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(guard)


class PublicSourceTest(unittest.TestCase):
    def setUp(self):
        self.files = {name: "reviewed source\n" for name in guard.REQUIRED}
        self.files["app/build.gradle"] = (
            "sbrPersonal sbrFirebase sbrHubOrigin "
            "com.sbr.avatar.community com.sbr.avatar.foundation")
        self.files[".github/workflows/build.yml"] = "on:\n  workflow_dispatch:\n"
        self.files["app/hello.java"] = "class Hello {}"

    def inspect(self, additions=None, tracked=None):
        files = dict(self.files)
        files.update(additions or {})
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            for name, value in files.items():
                archive.writestr(name, value)
        return guard.inspect_archive(buffer.getvalue(), set(files) if tracked is None else tracked)

    def test_clean(self):
        self.assertEqual(self.inspect(), [])

    def test_exact_iki_adapter_path(self):
        path = "tools/sbr-mesh-core/examples/editor/src/local-editor-commands.ts"
        self.assertEqual(self.inspect({path: "export const reviewed = true;"}), [])
        self.assertTrue(self.inspect({"tools/iki-upstream/unreviewed.ts": "export {}"}))
        self.assertTrue(self.inspect({path: "https://owner." + "chatgpt.site"}))

    def test_rig_quality_declaration_exact_path(self):
        path = "tools/sbr-mesh-core/examples/editor/src/rig-quality.d.mts"
        self.assertEqual(self.inspect({path: "export function sample(): void;"}), [])
        self.assertTrue(self.inspect({path.replace("rig-quality", "unreviewed"): "export {}"}))
        self.assertTrue(self.inspect({path: "https://owner." + "chatgpt.site"}))

    def test_adaptive_geometry_exact_path(self):
        path = "tools/sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts"
        self.assertEqual(self.inspect({path: "export function contourRows() {}"}), [])
        self.assertTrue(self.inspect({path.replace("adaptive-geometry", "unreviewed"): "export {}"}))
        self.assertTrue(self.inspect({path: "https://owner." + "chatgpt.site"}))

    def test_physics_clock_proof_exact_path(self):
        path = "tools/sbr-mesh-core/examples/editor/physics-clock-proof.mjs"
        self.assertEqual(self.inspect({path: "import assert from 'node:assert/strict';"}), [])
        other = path.replace("physics-clock-proof", "unreviewed")
        self.assertIn((other, "unsafe or unexpected path"),
                      self.inspect({other: "export {}"}))
        self.assertIn((path, "hosted-hub-origin"),
                      self.inspect({path: "https://owner." + "chatgpt.site"}))
        self.assertIn((path, "non-text content"), self.inspect({path: b"\x00\xff"}))

    def test_draw_order_exact_path(self):
        path = "tools/sbr-mesh-core/packages/engine/src/draw-order.ts"
        self.assertEqual(self.inspect({path: "export class PoseDrawOrder {}"}), [])
        other = path.replace("draw-order", "unreviewed-draw-order")
        self.assertIn((other, "unsafe or unexpected path"),
                      self.inspect({other: "export {}"}))
        self.assertIn((path, "hosted-hub-origin"),
                      self.inspect({path: "https://owner." + "chatgpt.site"}))
        self.assertIn((path, "non-text content"),
                      self.inspect({path: b"\x00\xff"}))

    def test_review_helpers_exact_paths(self):
        for name in ("sbr-fold-policy", "sbr-review-framing"):
            path = "tools/sbr-mesh-core/examples/editor/src/" + name + ".ts"
            self.assertEqual(self.inspect({path: "export const reviewed = true;"}), [])
            self.assertIn((path, "hosted-hub-origin"),
                          self.inspect({path: "https://owner." + "chatgpt.site"}))
            self.assertIn((path, "non-text content"),
                          self.inspect({path: b"\x00\xff"}))
        other = "tools/sbr-mesh-core/examples/editor/src/unreviewed-review.ts"
        self.assertIn((other, "unsafe or unexpected path"),
                      self.inspect({other: "export {}"}))

    def test_retired_editor_overlay(self):
        self.assertTrue(self.inspect({"tools/iki-upstream/editor-source/src/sbr-native.ts": "export {}"}))
        self.assertTrue(self.inspect({"tools/iki-upstream/local-editor-commands.ts": "export {}"}))
        self.assertTrue(self.inspect({"tools/sbr-mesh-core/examples/editor/src/unreviewed.tsx": "export {}"}))

    def test_sbr_core_source(self):
        self.assertEqual(self.inspect({name: "export {}" for name in guard.SBR_CORE_SOURCE}), [])
        self.assertTrue(self.inspect({"tools/sbr-mesh-core/packages/engine/src/unreviewed.ts": "export {}"}))
        self.assertTrue(self.inspect({"tools/sbr-mesh-core/packages/engine/src/player.ts": "https://owner." + "chatgpt.site"}))

    def test_credentials_and_origin(self):
        for name, value in [
            ("app/google-services.json", "{}"),
            ("local.key", "test"),
            ("docs/sample.md", "-----BEGIN " + "PRIVATE KEY-----"),
            ("docs/api.md", "AIza" + "a" * 35),
            ("docs/token.md", "ghp_" + "x" * 36),
            ("docs/owner.md", "https://owner." + "chatgpt.site"),
            ("docs/contact.md", "user@" + "gmail.com"),
            ("assets/model.task", b"weights"),
            ("app/opaque.txt", b"\x00\xff"),
        ]:
            self.assertTrue(self.inspect({name: value}), name)

    def test_artifact_and_missing_file(self):
        self.assertTrue(self.inspect({".github/workflows/build.yml":
                                     "workflow_dispatch:\nuses: actions/" + "upload-artifact@v4"}))
        self.assertTrue(self.inspect(tracked=set(self.files) | {"missing.txt"}))

    def test_export_uses_committed_tree_only(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            def git(*args):
                return subprocess.check_output(["git", "-C", directory, *args],
                                               stderr=subprocess.STDOUT)
            git("init", "-q")
            for name, value in self.files.items():
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(value, encoding="utf-8")
            git("add", ".")
            git("-c", "user.name=Fixture", "-c", "user.email=fixture@example.org",
                "commit", "-qm", "Fixture")
            (root / "local.key").write_text("local-only", encoding="utf-8")
            sha, data, issues = guard.prepare(root, "HEAD")
            self.assertEqual(len(sha), 40)
            self.assertEqual(issues, [])
            with zipfile.ZipFile(io.BytesIO(data)) as archive:
                self.assertNotIn("local.key", archive.namelist())
                self.assertFalse(any(n.startswith(".git/") for n in archive.namelist()))


if __name__ == "__main__":
    unittest.main()
