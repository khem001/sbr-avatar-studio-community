"""Check the current single-engine debug APK contents; not a signing or rights check."""
import sys
import struct
import zipfile

REQUIRED_ASSETS = (
    "assets/iki/index.html", "assets/iki/runtime.html", "assets/licenses/Iki-MIT.txt",
    "assets/face_landmarker.task", "assets/pose_landmarker_lite.task",
    "assets/hand_landmarker.task", "assets/licenses/COMPONENTS.txt",
    "assets/licenses/Apache-2.0.txt", "assets/licenses/runtime-dependencies.txt",
    "assets/licenses/model-sha256.txt", "assets/licenses/ONNXRuntime-MIT.txt",
    "assets/licenses/ONNXRuntime-audit.txt",
)
RETIRED_ASSETS = frozenset(("assets/avatar.html", "assets/rig.js", "assets/mesh.html", "assets/mesh.js"))
RETIRED = (
    "LargeRuntimeRenderer", "HubPosePreview", "BenchmarkActivity",
    "LiveRevisionWorkspace", "RendererHtml",
    "RendererTextureSource", "RendererTexturePage", "RendererMetrics", "BenchmarkFixture",
    "LiveMeshGeometry", "LiveRigGraph", "LiveMeshDiagram", "LiveRigDiagram", "HistoricalDraftExecutor",
    "LargeRigEditing", "LargeMeshDrag", "HubRigCommands", "MeshSelection",
    "MeshTopology", "RigMirror", "KeyformSheet",
    "HubCreatorAssist", "MeshPoseInspector", "ModelQualityInspector",
    "LargeWorkspace", "RigTexturePack",
    "MeshEditorActivity", "LargeTexturePreviewActivity", "StudioInspector",
    "ExpressionGallery", "LargeMeshCanvas", "CubismLocalPack", "VoiceLabActivity",
    "AiModelCenterActivity", "AiModelBank", "AiModelFiles", "ImageAiRuntime", "InochiAssets",
)
ACTIVE = (
    "IkiCreatorActivity", "ImageCutoutActivity", "VoiceStudioActivity",
    "AnimeMaskInference", "SamMaskInference", "InpaintInference", "SemanticInference",
    "DepthInference", "FaceHintInference", "BodyHintInference",
    "IkiDraftStore", "HubFirebaseService",
)


def descriptor(name):
    return ("Lcom/sbr/avatar/" + name + ";").encode("ascii")


def elf_load_alignment(data):
    """Return the smallest ELF64 PT_LOAD alignment, or None if unrecognized."""
    if len(data) < 64 or data[:4] != b"\x7fELF" or data[4] != 2 or data[5] not in (1, 2):
        return None
    endian = "<" if data[5] == 1 else ">"
    phoff = struct.unpack_from(endian + "Q", data, 32)[0]
    entsize, count = struct.unpack_from(endian + "HH", data, 54)
    if entsize < 56 or phoff + entsize * count > len(data):
        return None
    alignments = []
    for i in range(count):
        p = phoff + i * entsize
        kind = struct.unpack_from(endian + "I", data, p)[0]
        if kind == 1:
            offset, address = struct.unpack_from(endian + "QQ", data, p + 8)
            alignment = struct.unpack_from(endian + "Q", data, p + 48)[0]
            alignments.append(alignment if (offset - address) % 16384 == 0 else 0)
    return min(alignments) if alignments else None


def report_native_alignment(z):
    # Report, rather than reject, to keep internal 4 KiB device testing possible.
    # ELF alignment alone does not certify APK zip alignment or device behavior.
    libs = sorted(n for n in z.namelist()
                  if n.startswith(("lib/arm64-v8a/", "lib/x86_64/")) and n.endswith(".so"))
    for n in libs:
        align = elf_load_alignment(z.read(n))
        result = "unverified" if align is None else ("16 KiB ELF alignment" if align >= 16384 else "WARNING: below 16 KiB ELF alignment")
        print(n + ": " + result)
    if not libs:
        print("No 64-bit native libraries found; alignment not verified")


def check(path):
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate APK entries")
        banned = [n for n in names if n.startswith(("assets/cubism/", "assets/inochi/"))
                  or n == "assets/miko.html" or n in RETIRED_ASSETS
                  or n.lower().endswith((".moc3", ".model3.json", ".inx", ".inp",
                                         ".pth", ".index", ".onnx"))
                  or "live2d" in n.lower()]
        if banned:
            raise ValueError("Retired or bundled weight files: " + ", ".join(banned))
        missing = set(REQUIRED_ASSETS) - set(names)
        if missing:
            raise ValueError("Missing required APK assets: " + ", ".join(sorted(missing)))
        dex = [n for n in names if n.endswith(".dex")]
        if not dex:
            raise ValueError("APK has no DEX")
        found = set()
        for n in dex:
            data = z.read(n)
            for name in RETIRED:
                if descriptor(name) in data:
                    raise ValueError("Retired DEX class: " + name)
            found.update(name for name in ACTIVE if descriptor(name) in data)
        missing = set(ACTIVE) - found
        if missing:
            raise ValueError("Missing active DEX classes: " + ", ".join(sorted(missing)))
        report_native_alignment(z)


if __name__ == "__main__":
    try:
        check(sys.argv[1])
        print("Current SBR APK contents checks passed (not signer verification)")
    except (IndexError, OSError, ValueError, zipfile.BadZipFile) as error:
        raise SystemExit(str(error))
