"""Local-only See-through -> Iki service. No external upload, no secrets, no idle polling."""
import argparse, base64, io, json, os, re, subprocess, sys, tempfile, threading
from pathlib import Path
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from PIL import Image, ImageOps
from psd_tools import PSDImage

MAX_INPUT=24*1024*1024
MAX_OUTPUT=64*1024*1024
MAX_BUNDLE=44*1024*1024
MAX_SIDE=2048
MAX_PIXELS=32_000_000
MAX_LAYERS=256
PIN="fc4440db7c076518e313f378e28b1504e9886a95"
Image.MAX_IMAGE_PIXELS=16_000_000
LOCK=threading.Lock()
DIRECT={"face":"face","nose":"nose","mouth":"mouth","front hair":"hair_front","back hair":"hair_back","hairf":"hair_front","hairb":"hair_back","eyer":"eye_R","eyel":"eye_L","browr":"brow_R","browl":"brow_L"}
SIDES={"eyewhite":"eye","irides":"iris","eyelash":"lash","eyebrow":"brow"}
BODY={"body","skin","neck","topwear","bottomwear","legwear","footwear","neckwear","handwear","handwear-l","handwear-r","arm","arms","leg","legs"}
FACE={"ears","earl","earr","ears-l","ears-r","beard"}
HAIR={"headwear","earwear","earwear-l","earwear-r"}
def role(name):
    n=re.sub(r"[-_\s]+","-",name.lower().strip())
    if n in DIRECT:return DIRECT[n]
    aliases={"front-hair":"hair_front","back-hair":"hair_back","hairfront":"hair_front","hairback":"hair_back","irisl":"iris_L","irisr":"iris_R","eye-white-l":"eye_L","eye-white-r":"eye_R"}
    if n in aliases:return aliases[n]
    canonical=n.replace("-","_")
    canonical=re.sub(r"_([lr])$",lambda m:"_"+m[1].upper(),canonical)
    if re.fullmatch(r"extra_(body|ear|head|face)_[a-z0-9_]{1,48}(?:_[LR])?",canonical):return canonical
    if canonical in {"face","nose","mouth","mouth_open","mouth_inner","mouth_tongue","mouth_teeth","lip_lower","lip_upper","body","hair_back","hair_front","hair_side_L","hair_side_R","arm_L","arm_R","forearm_pose_L","forearm_pose_R","eye_L","eye_R","iris_L","iris_R","pupil_L","pupil_R","highlight_L","highlight_R","lash_L","lash_R","lash_lower_L","lash_lower_R","brow_L","brow_R","blush_L","blush_R"}:return canonical
    if n=="skin":return "body"
    if n in BODY:return "extra_body_"+canonical
    if n=="beard":return "extra_face_beard"
    if n in FACE:return "extra_ear_"+canonical
    if n in HAIR or n=="eyewear":return "extra_head_"+canonical
    m=re.fullmatch(r"(eyewhite|irides|eyelash|eyebrow)-([lr])",n)
    if m:return SIDES[m[1]]+"_"+m[2].upper()
    if n in SIDES or n=="eyes":raise ValueError("Unsplit eye layer: "+name)
    raise ValueError("Unsupported semantic layer (not discarded): "+name)

def prepare_layers(psd_path):
    if psd_path.stat().st_size>MAX_OUTPUT:raise ValueError("PSD exceeds budget")
    psd=PSDImage.open(psd_path)
    w,h=psd.size
    if not(0<w<=MAX_SIDE and 0<h<=MAX_SIDE):raise ValueError("PSD dimensions exceed budget")
    layers=list(psd)
    if not layers or len(layers)>MAX_LAYERS or len(layers)*w*h>MAX_PIXELS:raise ValueError("PSD pixel budget exceeded")
    grouped={}
    warnings=[]
    # psd-tools iterates bottom-to-top. Retain separate supplemental roles.
    has_body=any(role(l.name)=="body" for l in layers if l.name.lower().strip() not in {"background","bg"})
    for layer in layers:
        if not layer.visible:raise ValueError("Hidden layer requires manual preparation: "+layer.name)
        if layer.is_group():raise ValueError("Unexpected PSD group")
        name=layer.name
        if name.lower().strip() in {"background","bg"}:
            warnings.append("Background excluded from avatar.");continue
        r=role(name)
        if r=="extra_body_neck" and not has_body:
            r="body";has_body=True;warnings.append("Neck used as body anchor")
        image=layer.composite(viewport=layer.bbox) if layer.has_mask() else layer.topil()
        if image is None:raise ValueError("Missing PSD pixels: "+name)
        image=image.convert("RGBA")
        if image.size!=(layer.width,layer.height):raise ValueError("Mask canvas mismatch: "+name)
        if image.width*image.height>MAX_PIXELS or layer.opacity!=255:raise ValueError("Unsupported layer size/opacity")
        if not (0<=layer.left<layer.right<=w and 0<=layer.top<layer.bottom<=h):raise ValueError("Layer extends outside canvas: "+name)
        alpha_box=image.getchannel("A").getbbox()
        if alpha_box is None:raise ValueError("Empty source layer: "+name)
        if r in grouped:raise ValueError("Duplicate semantic role; name each piece explicitly: "+name)
        # Retain the actual alpha crop and its absolute canvas position.
        # Do not hold a full RGBA canvas for every layer simultaneously.
        x0,y0,x1,y1=alpha_box
        grouped[r]=(image.crop(alpha_box),layer.left+x0,layer.top+y0)
        if r.startswith("extra_"):warnings.append(name+" retained as independent attached mesh")
    missing={"face","eye_L","eye_R"}-grouped.keys()
    if missing:raise ValueError("Missing required roles: "+", ".join(sorted(missing)))
    lips={"mouth_inner","lip_lower","lip_upper"}
    present=lips.intersection(grouped)
    if present:
        if present!=lips or {"mouth","mouth_open"}.intersection(grouped):raise ValueError("Incomplete or mixed lip set")
    elif "mouth" not in grouped or {"mouth_tongue","mouth_teeth"}.intersection(grouped):
        raise ValueError("Mouth or complete lip set required")
    # Verify actual screen-side geometry, not suffix guesses.
    def bounds(entry):
        img,x,y=entry
        return x,y,x+img.width,y+img.height
    left=bounds(grouped["eye_L"])
    right=bounds(grouped["eye_R"])
    if left[0]+left[2]<=right[0]+right[2]:raise ValueError("Eye positions are reversed or ambiguous")
    result=[]; total=0; encoded=0
    for name,(img,x,y) in grouped.items():
        # Keep sbrlayers/1 compatibility and original pixel alignment.
        # Materialize only the current full-size transparent canvas.
        canvas=Image.new("RGBA",(w,h))
        try:
            canvas.alpha_composite(img,(x,y))
            buf=io.BytesIO();canvas.save(buf,format="PNG");payload=buf.getvalue()
        finally:
            canvas.close()
        total+=len(payload)
        if len(payload)>MAX_INPUT or total>MAX_OUTPUT:raise ValueError("Layer output exceeds budget")
        b64=base64.b64encode(payload).decode("ascii");encoded+=len(b64)
        if encoded>MAX_BUNDLE-65536:raise ValueError("Layer bundle exceeds Android/browser budget")
        result.append({"name":name+".png","png":b64})
    return {"format":"sbrlayers/1","layers":result,"warnings":warnings+["Supplemental meshes follow head/body attachments; custom articulation requires editing."]}

PROFILES={
    "balanced":("inference_psd.py",["--resolution","1280","--resolution_depth","768","--group_offload"],1800),
    "slow":("inference_psd_quantized.py",["--quant_mode","nf4","--resolution","1024","--resolution_depth","768","--group_offload"],3300),
    "blockswap":("inference_psd_blockswap.py",["--resolution","1024","--resolution_depth","768"],3300),
}
def inference_command(repo,python,src,out,profile):
    if profile not in PROFILES:raise ValueError("Unknown GPU profile")
    script,flags,timeout=PROFILES[profile]
    return [python,str(repo/"inference/scripts"/script),"--srcp",str(src),"--save_dir",str(out),"--save_to_psd","--tblr_split",*flags],timeout

def prepare_inference_image(data,src):
    with Image.open(io.BytesIO(data)) as im:
        if im.format not in {"PNG","JPEG"} or not(0<im.width<=4096 and 0<im.height<=4096):raise ValueError("Unsupported image dimensions or format")
        if getattr(im,"is_animated",False):raise ValueError("Animated image not supported")
        # Match the displayed orientation of camera/phone JPEGs before
        # segmentation. Preserve visible RGB and partial alpha exactly.
        rgba=ImageOps.exif_transpose(im).convert("RGBA")
        try:
            if rgba.getchannel("A").getbbox() is None:raise ValueError("Empty source image")
            rgba.save(src,format="PNG")
        finally:
            rgba.close()

def decompose(data,repo,python,profile="slow"):
    with tempfile.TemporaryDirectory(prefix="sbr-avatar-") as folder:
        root=Path(folder); src=root/"input.png";out=root/"output"
        prepare_inference_image(data,src)
        cmd,timeout=inference_command(repo,python,src,out,profile)
        with (root/"inference.log").open("wb") as log:
            proc=subprocess.run(cmd,cwd=repo,stdout=log,stderr=subprocess.STDOUT,timeout=timeout,check=False)
        if proc.returncode:
            with (root/"inference.log").open("rb") as log:
                log.seek(max(0,(root/"inference.log").stat().st_size-65536))
                tail=log.read().decode("utf-8",errors="replace").lower()
            if "cuda out of memory" in tail or "outofmemoryerror" in tail:raise RuntimeError("GPU out of memory. Try slow/blockswap or a supported GPU; elapsed time alone cannot fix insufficient VRAM.")
            raise RuntimeError("See-through inference failed: check GPU, profile dependencies and model installation")
        files=[p for p in out.rglob("*.psd") if not p.name.endswith("_depth.psd")]
        if len(files)!=1:raise ValueError("Expected one decomposed PSD")
        return prepare_layers(files[0])

def serve(args):
    repo=Path(args.seethrough).resolve() if args.seethrough else None
    if repo is not None:
        actual=subprocess.check_output(["git","-C",str(repo),"rev-parse","HEAD"],text=True).strip()
        if actual!=PIN:raise SystemExit("See-through revision mismatch; checkout "+PIN)
    dist=Path(__file__).resolve().parents[2]/"upstream-iki"/"examples"/"editor"/"dist"
    if not (dist/"index.html").is_file():raise SystemExit("Build the unified SBR Creator workspace first; see README.md")
    origin="http://127.0.0.1:"+str(args.port)
    class Handler(SimpleHTTPRequestHandler):
        def __init__(self,*a,**kw):super().__init__(*a,directory=str(dist),**kw)
        def list_directory(self,path):self.send_error(404);return None
        def reply(self,status,body):
            raw=json.dumps(body).encode()
            self.send_response(status);self.send_header("Content-Type","application/json");self.send_header("Content-Length",str(len(raw)));self.send_header("Cache-Control","no-store");self.end_headers();self.wfile.write(raw)
        def do_POST(self):
            if self.path not in {"/api/decompose","/api/convert-psd"} or self.headers.get("Host")!="127.0.0.1:"+str(args.port) or self.headers.get("Origin")!=origin:
                self.reply(403,{"error":"Only same-origin local requests are allowed"});return
            allowed={"application/octet-stream"} if self.path=="/api/convert-psd" else {"image/png","image/jpeg"}
            if self.headers.get("Content-Type") not in allowed or self.headers.get("Transfer-Encoding"):
                self.reply(415,{"error":"Unsupported content type"});return
            try:n=int(self.headers.get("Content-Length","0"))
            except ValueError:n=0
            if not 0<n<=(MAX_OUTPUT if self.path=="/api/convert-psd" else MAX_INPUT):self.reply(413,{"error":"Image exceeds input budget"});return
            if not LOCK.acquire(blocking=False):self.reply(409,{"error":"GPU already processing an image"});return
            try:
                self.connection.settimeout(60)
                data=self.rfile.read(n)
                if len(data)!=n:raise ValueError("Incomplete image")
                if self.path=="/api/convert-psd":
                    with tempfile.TemporaryDirectory(prefix="sbr-psd-") as folder:
                        path=Path(folder)/"input.psd";path.write_bytes(data)
                        self.reply(200,prepare_layers(path))
                else:
                    if repo is None:raise ValueError("GPU inference is not configured. Import a decomposed PSD instead.")
                    self.reply(200,decompose(data,repo,args.python,self.headers.get("X-SBR-Profile","slow")))
            except (ValueError,RuntimeError,subprocess.TimeoutExpired,OSError) as e:
                self.reply(422,{"error":str(e)[:300] if isinstance(e,(ValueError,RuntimeError)) else "Local inference or transfer failed"})
            finally:LOCK.release()
    print("Local SBR Creator: "+origin+"/?local=1",flush=True)
    ThreadingHTTPServer(("127.0.0.1",args.port),Handler).serve_forever()

if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("--seethrough");p.add_argument("--python",default=sys.executable);p.add_argument("--port",type=int,default=8765);serve(p.parse_args())
