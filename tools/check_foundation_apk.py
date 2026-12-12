import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
    names = z.namelist()
    banned = [n for n in names if n.startswith(("assets/cubism/","assets/inochi/")) or n=="assets/miko.html" or n.lower().endswith((".moc3",".model3.json",".inx",".inp",".pth",".index",".onnx")) or "live2d" in n.lower()]
    assert not banned, banned
    for n in ["assets/iki/index.html","assets/iki/runtime.html","assets/licenses/Iki-MIT.txt","assets/avatar.html","assets/rig.js","assets/mesh.html","assets/mesh.js","assets/face_landmarker.task","assets/licenses/COMPONENTS.txt","assets/licenses/Apache-2.0.txt","assets/licenses/runtime-dependencies.txt","assets/licenses/model-sha256.txt","assets/licenses/ONNXRuntime-MIT.txt","assets/licenses/ONNXRuntime-audit.txt"]:
        assert n in names,n
    for n in names:
        if n.endswith(".dex"):
            d=z.read(n)
            for sig in [b"Lcom/sbr/avatar/MeshEditorActivity;",b"Lcom/sbr/avatar/LargeTexturePreviewActivity;",b"Lcom/sbr/avatar/StudioInspector;",b"Lcom/sbr/avatar/ExpressionGallery;",b"Lcom/sbr/avatar/LargeMeshCanvas;",b"Lcom/sbr/avatar/CubismLocalPack;",b"Lcom/sbr/avatar/VoiceLabActivity;",b"Lcom/sbr/avatar/AiModelCenterActivity;",b"Lcom/sbr/avatar/AiModelBank;",b"Lcom/sbr/avatar/AnimeMaskInference;",b"Lcom/sbr/avatar/SamMaskInference;",b"Lcom/sbr/avatar/InpaintInference;"]:
                assert sig not in d, sig
print("Foundation package exclusion checks passed")
