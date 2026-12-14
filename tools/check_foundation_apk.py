"""Check the current single-engine debug APK contents; not a signing or rights check."""
import sys
import zipfile

REQUIRED_ASSETS = (
    "assets/iki/index.html", "assets/iki/runtime.html", "assets/licenses/Iki-MIT.txt",
    "assets/avatar.html", "assets/rig.js", "assets/mesh.html", "assets/mesh.js",
    "assets/face_landmarker.task", "assets/pose_landmarker_lite.task",
    "assets/hand_landmarker.task", "assets/licenses/COMPONENTS.txt",
    "assets/licenses/Apache-2.0.txt", "assets/licenses/runtime-dependencies.txt",
    "assets/licenses/model-sha256.txt", "assets/licenses/ONNXRuntime-MIT.txt",
    "assets/licenses/ONNXRuntime-audit.txt",
)
RETIRED = (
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


def check(path):
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate APK entries")
        banned = [n for n in names if n.startswith(("assets/cubism/", "assets/inochi/"))
                  or n == "assets/miko.html"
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


if __name__ == "__main__":
    try:
        check(sys.argv[1])
        print("Current SBR APK contents checks passed (not signer verification)")
    except (IndexError, OSError, ValueError, zipfile.BadZipFile) as error:
        raise SystemExit(str(error))
