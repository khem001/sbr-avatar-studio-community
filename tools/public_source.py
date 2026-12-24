"""Inspect and optionally export a clean source ZIP from an exact Git commit.
Local-only, read-only Git operations. This is a targeted guard, not a release approval.
"""
import argparse
import io
import pathlib
import re
import stat
import subprocess
import zipfile

TEXT_SUFFIXES = {".java", ".js", ".html", ".md", ".gradle", ".properties",
                 ".xml", ".svg", ".txt", ".yml", ".yaml", ".py", ".json"}
SBR_CORE_SOURCE = {
    "tools/sbr-mesh-core/examples/editor/physics-clock-proof.mjs",
    "tools/sbr-mesh-core/examples/editor/src/SbrLocalSource.tsx",
    "tools/sbr-mesh-core/examples/editor/src/App.tsx",
    "tools/sbr-mesh-core/examples/editor/src/Inspector.tsx",
    "tools/sbr-mesh-core/examples/editor/src/Preview.tsx",
    "tools/sbr-mesh-core/examples/editor/src/SbrRigTools.tsx",
    "tools/sbr-mesh-core/examples/editor/src/atlas-plan.d.mts",
    "tools/sbr-mesh-core/examples/editor/src/rig-quality.d.mts",
    "tools/sbr-mesh-core/examples/editor/src/local-editor-commands.ts",
    "tools/sbr-mesh-core/examples/editor/src/sbr-bounded-rig.ts",
    "tools/sbr-mesh-core/examples/editor/src/sbr-fold-policy.ts",
    "tools/sbr-mesh-core/examples/editor/src/sbr-review-framing.ts",
    "tools/sbr-mesh-core/examples/editor/src/sbr-import-policy.ts",
    "tools/sbr-mesh-core/examples/editor/src/sbr-limits.d.mts",
    "tools/sbr-mesh-core/examples/editor/src/sbr-model-import.ts",
    "tools/sbr-mesh-core/examples/editor/src/sbr-native.ts",
    "tools/sbr-mesh-core/examples/editor/src/store.ts",
    "tools/sbr-mesh-core/examples/editor/src/useReloadPreview.ts",
    "tools/sbr-mesh-core/examples/editor/src/GridOverlay.tsx",
    "tools/sbr-mesh-core/examples/editor/src/PartsTree.tsx",
    "tools/sbr-mesh-core/examples/editor/src/PivotOverlay.tsx",
    "tools/sbr-mesh-core/examples/editor/src/atlas-image.ts",
    "tools/sbr-mesh-core/examples/editor/src/auto-rig-image.ts",
    "tools/sbr-mesh-core/examples/editor/src/main.tsx",
    "tools/sbr-mesh-core/examples/editor/src/mesh-generator.ts",
    "tools/sbr-mesh-core/examples/editor/src/overlay-math.ts",
    "tools/sbr-mesh-core/examples/editor/src/psd-import.ts",
    "tools/sbr-mesh-core/examples/editor/src/sample-model.ts",
    "tools/sbr-mesh-core/examples/editor/src/vite-env.d.ts",
    "tools/sbr-mesh-core/examples/editor/vite.config.ts",
    "tools/sbr-mesh-core/packages/editor/src/alpha-bbox.ts",
    "tools/sbr-mesh-core/packages/editor/src/animations.ts",
    "tools/sbr-mesh-core/packages/editor/src/atlas.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/arms.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/bakes.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/body.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/chain.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/checks.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/context.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/custom-parts.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/drivers.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/face-mesh.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/fields.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/forearm-pose.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/generate.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/grid.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/hair-side-room.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/head.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/index.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/layout.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/mouth.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/patches.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/profile.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/rig-plan.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/roles.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/solve.ts",
    "tools/sbr-mesh-core/packages/editor/src/auto-rig/types.ts",
    "tools/sbr-mesh-core/packages/editor/src/binding-capture.ts",
    "tools/sbr-mesh-core/packages/editor/src/commands.ts",
    "tools/sbr-mesh-core/packages/editor/src/document.ts",
    "tools/sbr-mesh-core/packages/editor/src/factories.ts",
    "tools/sbr-mesh-core/packages/editor/src/grid-keyform.ts",
    "tools/sbr-mesh-core/packages/editor/src/index.ts",
    "tools/sbr-mesh-core/packages/editor/src/layer-measure.ts",
    "tools/sbr-mesh-core/packages/editor/src/mesh-uv.ts",
    "tools/sbr-mesh-core/packages/editor/src/reparent.ts",
    "tools/sbr-mesh-core/packages/editor/src/version.ts",
    "tools/sbr-mesh-core/packages/editor/tsup.config.ts",
    "tools/sbr-mesh-core/packages/engine/src/affine.ts",
    "tools/sbr-mesh-core/packages/engine/src/clip-player.ts",
    "tools/sbr-mesh-core/packages/engine/src/deform.ts",
    "tools/sbr-mesh-core/packages/engine/src/draw-order.ts",
    "tools/sbr-mesh-core/packages/engine/src/expression-player.ts",
    "tools/sbr-mesh-core/packages/engine/src/folds.ts",
    "tools/sbr-mesh-core/packages/engine/src/frame-clock.ts",
    "tools/sbr-mesh-core/packages/engine/src/hair-chain-motion.ts",
    "tools/sbr-mesh-core/packages/engine/src/idle-motion.ts",
    "tools/sbr-mesh-core/packages/engine/src/iki-motion.ts",
    "tools/sbr-mesh-core/packages/engine/src/index.ts",
    "tools/sbr-mesh-core/packages/engine/src/land.ts",
    "tools/sbr-mesh-core/packages/engine/src/math.ts",
    "tools/sbr-mesh-core/packages/engine/src/occlusion.ts",
    "tools/sbr-mesh-core/packages/engine/src/parameter-store.ts",
    "tools/sbr-mesh-core/packages/engine/src/physics-check.ts",
    "tools/sbr-mesh-core/packages/engine/src/physics-motion.ts",
    "tools/sbr-mesh-core/packages/engine/src/physics-runs.ts",
    "tools/sbr-mesh-core/packages/engine/src/player.ts",
    "tools/sbr-mesh-core/packages/engine/src/view.ts",
    "tools/sbr-mesh-core/packages/engine/src/warp-grid.ts",
    "tools/sbr-mesh-core/packages/engine/src/warp.ts",
    "tools/sbr-mesh-core/packages/engine/tsup.config.ts",
    "tools/sbr-mesh-core/packages/format/src/animations.ts",
    "tools/sbr-mesh-core/packages/format/src/index.ts",
    "tools/sbr-mesh-core/packages/format/src/parameters.ts",
    "tools/sbr-mesh-core/packages/format/src/physics.ts",
    "tools/sbr-mesh-core/packages/format/src/types.ts",
    "tools/sbr-mesh-core/packages/format/src/validate-animations.ts",
    "tools/sbr-mesh-core/packages/format/src/validate-primitives.ts",
    "tools/sbr-mesh-core/packages/format/src/validate.ts",
    "tools/sbr-mesh-core/packages/format/tsup.config.ts",
}
REQUIRED = {"LICENSE", "NOTICE.md", "CONTRIBUTING.md", "AGENTS.md",
            "app/build.gradle", ".github/workflows/build.yml"}
PATTERNS = {
    "private-key": r"-----BEGIN (?:RSA |EC |OPENSSH |DSA |ENCRYPTED )?PRIVATE KEY-----",
    "service-account": r'"private_key"\s*:\s*"[^"]+"',
    "google-api-key": r"AIza[0-9A-Za-z_-]{35}",
    "github-token": r"(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,})",
    "literal-bearer": r"(?i)Bearer\s+[A-Za-z0-9_.-]{30,}",
    "hosted-hub-origin": r"(?i)https://[a-z0-9.-]+\.chatgpt\.site",
    "personal-email": r"(?i)\b[A-Za-z0-9._%+-]+@(?:gmail|hotmail|outlook)\.com\b",
}


def git(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args])


def forbidden_path(name):
    path = pathlib.PurePosixPath(name)
    parts = [p.lower() for p in path.parts]
    base = path.name.lower()
    return (
        not name or "\\" in name or path.is_absolute()
        or any(p in (".", "..", ".git", "secrets", "__pycache__") for p in parts)
        or base == "google-services.json"
        or (base.startswith(".env") and base != ".env.example")
        or base.startswith(("service-account", "firebase-adminsdk"))
        or (base not in {"license", ".gitignore", ".env.example"}
            and path.suffix.lower() not in TEXT_SUFFIXES
            and not (parts[:2] == ["tools", "iki-creator"] and path.suffix.lower() in {".ts", ".mjs"})
            and name not in {"tools/iki-upstream/prepare.mjs", "tools/iki-upstream/package-android.mjs"}
            and name not in SBR_CORE_SOURCE)
    )


def inspect_archive(data, tracked):
    issues = []
    seen = set()
    contents = {}
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for item in archive.infolist():
            if item.is_dir():
                continue
            name = item.filename
            mode = (item.external_attr >> 16) & 0xFFFF
            if name in seen or stat.S_ISLNK(mode) or forbidden_path(name):
                issues.append((name, "unsafe or unexpected path"))
                continue
            seen.add(name)
            try:
                source = archive.read(item).decode("utf-8")
                if "\x00" in source:
                    raise UnicodeError("NUL")
            except UnicodeError:
                issues.append((name, "non-text content"))
                continue
            for label, pattern in PATTERNS.items():
                if re.search(pattern, source):
                    issues.append((name, label))
            if name in REQUIRED:
                contents[name] = source
    for name in sorted(tracked ^ seen):
        issues.append((name, "archive/tracked tree mismatch"))
    for name in sorted(REQUIRED - seen):
        issues.append((name, "required release-preparation file missing"))
    gradle = contents.get("app/build.gradle", "")
    if not all(marker in gradle for marker in (
            "sbrPersonal", "sbrFirebase", "sbrHubOrigin",
            "com.sbr.avatar.community", "com.sbr.avatar.foundation")):
        issues.append(("app/build.gradle", "build isolation markers missing"))
    workflow = contents.get(".github/workflows/build.yml", "")
    if "workflow_dispatch:" not in workflow or "actions/upload-artifact@" in workflow:
        issues.append((".github/workflows/build.yml", "manual dispatch / no artifact policy"))
    return sorted(set(issues))


def prepare(root, ref):
    sha = git(root, "rev-parse", "--verify", ref + "^{commit}").decode().strip()
    tracked = set()
    for entry in git(root, "ls-tree", "-r", "-z", "--full-tree", sha).split(b"\0"):
        if not entry:
            continue
        meta, path = entry.split(b"\t", 1)
        name = path.decode("utf-8")
        if meta.split()[0] not in (b"100644", b"100755"):
            raise ValueError("Non-regular tracked entry: " + name)
        tracked.add(name)
    data = git(root, "archive", "--format=zip", sha)
    return sha, data, inspect_archive(data, tracked)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=pathlib.Path, default=pathlib.Path("."))
    parser.add_argument("--ref", default="HEAD")
    parser.add_argument("--out", type=pathlib.Path)
    args = parser.parse_args()
    try:
        sha, data, issues = prepare(args.root, args.ref)
        if issues:
            for name, label in issues:
                print(f"BLOCK {name}: {label}")
            return 1
        if args.out:
            root = pathlib.Path(git(args.root, "rev-parse", "--show-toplevel").decode().strip()).resolve()
            out = args.out.resolve()
            if root == out or root in out.parents:
                raise ValueError("Export must be outside the source repository")
            with out.open("xb") as stream:
                stream.write(data)
            print("Exported clean source ZIP:", out)
        print("Targeted source guard passed for", sha, "(manual review still required)")
        return 0
    except (OSError, ValueError, UnicodeError, subprocess.CalledProcessError,
            zipfile.BadZipFile) as exc:
        print("BLOCK:", exc)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
