import pathlib, subprocess, tempfile, shutil, json, struct, zlib, base64, time, urllib.request
import websocket
import os, signal, contextlib
root=pathlib.Path(__file__).resolve().parents[1]
js=(root/"tests/fixtures/legacy-renderer/mesh.js").read_text()
html=(root/"tests/fixtures/legacy-renderer/mesh.html").read_text()
# Enable the real capture entry point in this isolated file:// test only.
js=js.replace('const connectPreview=win.location.pathname==="/connect-preview";','const connectPreview=win.location.pathname==="/connect-preview"||win.location.protocol==="file:";')
js=js.replace('const draftCapture=win.location.pathname==="/connect-preview"&&win.location.origin==="https://sbr.invalid";','const draftCapture=(win.location.pathname==="/connect-preview"&&win.location.origin==="https://sbr.invalid")||win.location.protocol==="file:";')
# Observe actual WebGL pixels inside the draw, before compositor clears the back buffer.
js=js.replace('win.sbrFrames++;win.sbrState="loaded";','win.sbrFrames++;win.sbrState="loaded";if(win.sbrSmoke)win.sbrSmoke(gl,f.w,f.h,current,f.box);')
hook='''<script>
let initial=null;let tested=false;let holdPhase=0,heldHash=0,heldJaw=0,holdPaintVerified=false;
window.sbrSmokeReport={phase:'waiting_for_draw'};
window.addEventListener('error',()=>{window.sbrSmokeReport={phase:'js_error'};document.body.dataset.smoke='fail';});
window.addEventListener('unhandledrejection',()=>{window.sbrSmokeReport={phase:'unhandled_rejection'};document.body.dataset.smoke='fail';});
window.sbrSmoke=(gl,w,h,p,box)=>{
 if(tested||document.body.dataset.smoke==='fail')return;
 const bytes=new Uint8Array(w*h*4);gl.readPixels(0,0,w,h,gl.RGBA,gl.UNSIGNED_BYTE,bytes);
 let count=0,hash=0;for(let i=0;i<bytes.length;i+=4){if(bytes[i+3]>10)count++;hash=(Math.imul(hash,31)+bytes[i]+bytes[i+1]*3+bytes[i+2]*5+bytes[i+3]*7)|0;}
 const error=gl.getError(),stats=window.sbrModelStats;
 window.sbrSmokeReport={phase:initial===null?'initial':'pose',pixels:count,glError:error,jaw:p[5],frames:window.sbrFrames,stats};
 if(count<100||error!==gl.NO_ERROR||!stats||(window.expectedLayers&&(stats.layers!==window.expectedLayers||stats.vertices!==(window.expectedVertices||window.expectedLayers*(window.expectedIndexed?4:25))||stats.texturePixels!==window.expectedLayers*256))){document.body.dataset.smoke="fail";return;}
 if(holdPhase===1){
  if(hash!==heldHash||p[5]!==heldJaw||stats.lastPhysicsSteps!==0){document.body.dataset.smoke="fail";return;}
  holdPaintVerified=true;return;
 }
 if(holdPhase===2){
  if(p[5]<heldJaw&&hash!==heldHash){window.sbrSmokeReport.phase="passed";document.body.dataset.smoke="pass";tested=true;}
  return;
 }
 if(initial===null){
  initial=hash;
  // A valid partial draft need not contain any pose-reactive facial parts.
  if(window.expectedLayers===1){window.sbrSmokeReport.phase='passed';document.body.dataset.smoke='pass';tested=true;return;}
  if(window.expectedStressCount&&(stats.masked!==50||stats.lastMaskPasses!==20||stats.lastDrawCalls!==340||stats.lastGeometryComputations!==320||stats.lastGeometryHits!==20||!stats.persistentPositions||stats.positionBufferBytes!==7292*8||stats.lastPositionUploads!==320||stats.lastPositionUploadBytes!==7292*8)){document.body.dataset.smoke='fail';return;}
  if(window.expectedMaoCount&&(stats.masked!==37||stats.lastMaskPasses!==16||stats.lastDrawCalls!==278)){document.body.dataset.smoke='fail';return;}
  if(window.expectedMultiply){
   const pixel=(x,y)=>{const i=(Math.max(0,Math.min(h-1,h-1-Math.floor((y-box[1])*h/box[3])))*w+Math.max(0,Math.min(w-1,Math.floor((x-box[0])*w/box[2]))))*4;return Array.from(bytes.slice(i,i+4));};
   // Independent reference from straight RGB and alpha, expected premultiplied result.
   const ref=(s,d)=>{const a=s[3]/255,b=d[3]/255;return [0,1,2].map(i=>Math.round(s[i]*a*(1-b)+d[i]*b*(1-a)+s[i]*a*d[i]*b/255)).concat(Math.round(255*(a+b*(1-a))));};
   const probes=[
    [pixel(82.5,25),ref([80,160,240,128],[0,0,0,0])],
    [pixel(71.5,25),[0,0,0,0]],
    [pixel(22.5,25),ref([128,200,255,128],[200,100,50,128])],
    [pixel(172.5,25),ref([120,60,200,128],[0,0,0,0])],
    [pixel(112.5,25),ref([128,128,128,255],[200,100,50,255])]
   ];
   window.sbrSmokeReport.multiplyProbes=probes;
   if(stats.lastMultiplyCopies!==4||stats.compositeScratchPixels!==w*h||stats.lastMaskPasses!==1||probes.some(([actual,want])=>actual.some((v,i)=>Math.abs(v-want[i])>4))){document.body.dataset.smoke="fail";return;}
  }
  if(window.expectedPhysics&&(stats.physicsMembers!==11||stats.physicsGroups!==2||stats.physicsStates!==3||stats.lastPhysicsSteps!==3)){document.body.dataset.smoke='fail';return;}
  if(window.expectedMask){
   const pixel=(x,y)=>{const i=(Math.max(0,Math.min(h-1,h-1-Math.floor((y-box[1])*h/box[3])))*w+Math.max(0,Math.min(w-1,Math.floor((x-box[0])*w/box[2]))))*4;return Array.from(bytes.slice(i,i+4));};
   const inside=pixel(82.5,25),outside=pixel(71.5,25);
   window.sbrSmokeReport.compositing={inside,outside,maskPasses:stats.lastMaskPasses,drawCalls:stats.lastDrawCalls};
   if(stats.lastMaskPasses!==1||stats.lastDrawCalls!==25||inside[0]<250||inside[1]>4||Math.abs(inside[2]-64)>4||inside[3]<250||outside[0]>4||outside[1]<250||outside[2]>4||outside[3]<250){document.body.dataset.smoke="fail";return;}
  }
  // Deterministic sample at neutral pose. Compare every second pixel of the
  // actual framebuffer, including transparent and masked edges, in paired runs.
  if([64,128,198,262,320].includes(window.expectedLayers)){let chunks=[],part=[];for(let y=0;y<h;y+=2)for(let x=0;x<w;x+=2){const i=(y*w+x)*4;part.push(bytes[i],bytes[i+1],bytes[i+2],bytes[i+3]);if(part.length>=8192){chunks.push(String.fromCharCode(...part));part=[];}}chunks.push(String.fromCharCode(...part));window.sbrNeutral=btoa(chunks.join(""));window.sbrNeutralSize=[w,h];}
  if(window.expectedAdaptive){window.sbrSetMeshPressure(2);window.sbrSetTiming(true);}
  const move=()=>window.setPose(12,0,8,0.9,0,0.8,0.3,0,0,0,0,0,0);
  if(window.expectedStressCount){
   window.sbrSetTiming(true);
   // Let initial resize notifications settle, then inject identical poses.
   setTimeout(()=>{
    const before=window.sbrFrames;
    const ticker=setInterval(()=>window.setPose(0,0,0,0,0,0,0,0,0,0,0,0,0),20);
    setTimeout(()=>{
     clearInterval(ticker);
     if(window.sbrFrames!==before){document.body.dataset.smoke='fail';return;}
     window.sbrSetPaused(true);window.setPose(0,0,0,0,0,0,0,0,0,0,0,0,0);
     setTimeout(()=>{
      if(window.sbrFrames!==before){document.body.dataset.smoke='fail';return;}
      window.sbrSetPaused(false);
      setTimeout(()=>{
       if(window.sbrFrames!==before+1){document.body.dataset.smoke='fail';return;}
       if(window.sbrModelStats.lastPositionUploads!==0||window.sbrModelStats.lastPositionUploadBytes!==0){document.body.dataset.smoke='fail';return;}
       window.sbrIdleVerified=true;window.setPose(0,0,0,0,0,.8);
      },250);
     },100);
    },250);
   },350);
  }else move();
 }
 else if(p[5]>.3&&hash!==initial){if(window.expectedStressCount&&(!window.sbrIdleVerified||stats.lastPositionUploads!==2||stats.lastPositionUploadBytes!==2*36*8||stats.lastDrawCalls!==340)){document.body.dataset.smoke="fail";return;}if(window.expectedAdaptive&&(stats.runtimeVertices>=stats.vertices||stats.reducedLayers<1||stats.meshPressure!==2)){document.body.dataset.smoke="fail";return;}if(window.expectedStressCount){
    holdPhase=1;heldHash=hash;heldJaw=p[5];window.sbrSetTrackingHold(true);
    window.sbrSetPaused(true);window.sbrSetPaused(false);
    setTimeout(()=>{
      const before=window.sbrFrames;
      for(let i=0;i<100;i++)window.setPose(0,0,0,0,0,0);
      setTimeout(()=>{
       if(!holdPaintVerified||window.sbrFrames!==before){document.body.dataset.smoke="fail";return;}
       holdPhase=2;window.sbrSetTrackingHold(false);window.setPose(0,0,0,0,0,.1);
      },200);
    },350);
    return;
   }
   window.sbrSmokeReport.phase="passed";document.body.dataset.smoke="pass";tested=true;}
};
</script>'''
html=html.replace('<script src="mesh.js"></script>','<script>'+js+'</script>'+hook)
chrome=shutil.which("google-chrome") or shutil.which("chromium")
if not chrome: raise SystemExit("Chrome unavailable for WebGL smoke test")
# Small distinct RGBA fixtures; generated locally, no external artwork or model weights.
def png_uri(n,solid=None):
 def chunk(tag,data):
  return struct.pack(">I",len(data))+tag+data+struct.pack(">I",zlib.crc32(tag+data)&0xffffffff)
 w=h=16
 color=bytes((40+(n*23)%200,30+(n*41)%220,80+(n*17)%170,230))
 # Vary alpha and RGB at the edges, including an actual transparent mask region.
 def pixel(x,y):
  if solid is not None:return bytes(solid)
  if x<3 or y<2:return bytes((0,0,0,0))
  if x==3 or y==2:return color[:3]+bytes((112,))
  if (x+y)%5==0:return bytes((color[2],color[0],color[1],255))
  return color
 raw=b"".join(b"\x00"+b"".join(pixel(x,y) for x in range(w)) for y in range(h))
 png=b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",w,h,8,6,0,0,0))+chunk(b"IDAT",zlib.compress(raw))+chunk(b"IEND",b"")
 return "data:image/png;base64,"+base64.b64encode(png).decode("ascii")
def model(version,n):
 kinds=["body","face","eyeL","eyeR","mouth"]
 layers=[]
 for i in range(n):
  kind=kinds[i] if i<5 else "accessory"
  # A grid of non-occluding tiles; mouth has visible deformation.
  layer={"id":"layer"+str(i),"kind":kind,"x":10+(i%8)*30,"y":10+(i//8)*36,"w":25,"h":30,"grid":4,"png":png_uri(i)}
  if i==5:layer["mask"]="layer2";layer["x"]=layers[2]["x"];layer["y"]=layers[2]["y"]
  if version==14:
   layer.pop('mask',None)
   mask=8+(i-32)*20//50 if 32<=i<82 else None
   slot=i if mask is None else mask
   layer.update(x=2+(slot%20)*13,y=10+(slot//20)*19,w=11,h=18,grid=5 if i<12 else 4)
   if i>=280:
    layer.pop('grid');layer['mesh']={'uv':[0,0,1,0,0,1,1,1],'triangles':[0,1,2,1,3,2]}
   if mask is not None:
    layer['mask']='layer'+str(mask)
    if i<46:layer['reverseMask']=True
  if version==13:
   layer.pop('mask',None)
   mask=8+(i-32)*16//37 if 32<=i<69 else None
   slot=i if mask is None else mask
   layer.update(x=2+(slot%20)*13,y=10+(slot//20)*22,w=11,h=20,grid=5 if i<12 else 4)
   if i>=232:
    layer.pop('grid');layer['mesh']={'uv':[0,0,1,0,0,1,1,1],'triangles':[0,1,2,1,3,2]}
   if mask is not None:
    layer['mask']='layer'+str(mask)
    if i<42:layer['reverseMask']=True
  if version==12:
   layer.update(x=3+(i%18)*14,y=10+(i//18)*28,w=12,h=26,grid=5)
   if i==5:layer.update(x=layers[2]['x'],y=layers[2]['y'])
  if version==5:
   layer.update(x=3+(i%16)*16,y=10+(i//16)*36,w=14,grid=6)
   if i==5:layer.update(x=layers[2]["x"],y=layers[2]["y"])
  if version==4 or (version==5 and i%2):
   layer.pop("grid")
   layer["mesh"]={"uv":[0,0,1,0,0,1,1,1],"triangles":[0,1,2,1,3,2]}
  layers.append(layer)
 if version==9:
  layers[2]["opacity"]=0
  for i,rgba in [(5,(255,0,0,255)),(6,(0,255,0,255)),(7,(0,0,255,64))]:
   layers[i].update(x=70,y=10,w=25,h=30,mask="layer2",png=png_uri(i,rgba))
  layers[6]["reverseMask"]=True;layers[7]["blend"]="add"
 if version==11:
  layers[0]["png"]=png_uri(0,(200,100,50,128))
  layers[2]["opacity"]=0
  layers[3]["png"]=png_uri(3,(200,100,50,255))
  for i,x,rgba in [(5,70,(80,160,240,128)),(6,10,(128,200,255,128)),(7,160,(120,60,200,128)),(9,100,(128,128,128,255))]:
   layers[i].update(x=x,y=10,w=25,h=30,png=png_uri(i,rgba),blend="multiply")
 if version==10:
  for i in range(5,16):
   layers[i]['physics']={'weight':.5+(i%4)*.25,'stiffness':85,'damping':9}
   if i<13:layers[i]['physics']['group']='Hair'
   elif i>=14:layers[i]['physics']['group']='Cloth'
 if version in (6,7,8):
  for l in layers:l["deformer"]="child"
  node={"id":"root","parent":"","param":"roll","x":130,"y":155,"tx":4,"ty":0,"angle":5,"sx":0,"sy":0}
  if version>=7:node["warp"]={"x":0,"y":0,"w":260,"h":330,"offsets":[0,0,0,0,0,0,0,0,12,-8,0,0,0,0,0,0,0,0]}
  if version==14:
   size=9;offsets=[]
   for y in range(size):
    for x in range(size):
     weight=(1-abs(x/4-1))*(1-abs(y/4-1));offsets.extend([12*weight,-8*weight])
   node["warp"]={**node["warp"],"size":size,"offsets":offsets}
  child={**node,"id":"child","parent":"root","param":"jaw","tx":0,"ty":3,"angle":0};child.pop("warp",None)
  if version==8:
   node["param"]="cp_Head"
   return {"version":8,"layers":layers,"deformers":[node,child],"parameters":[{"id":"cp_Head","source":"roll","gain":1}]}
  return {"version":version,"layers":layers,"deformers":[node,child]}
 return {"version":version,"layers":layers}

# Use Chrome DevTools and wall-clock polling. --dump-dom + virtual-time budget can
# finish before a chain of asynchronous image decodes/RAF callbacks completes.
# No passing merely because a timeout elapsed: actual pixels and a changed pose required.
def call(ws, seq, method, params=None):
 seq[0]+=1
 ident=seq[0]
 ws.send(json.dumps({"id":ident,"method":method,"params":params or {}}))
 while True:
  reply=json.loads(ws.recv())
  if reply.get("id")!=ident:continue
  if "error" in reply:raise RuntimeError(str(reply["error"]))
  return reply.get("result",{})

def status(ws,seq):
 result=call(ws,seq,"Runtime.evaluate",{"expression":"""JSON.stringify({result:document.body?.dataset.smoke||null,state:window.sbrState||null,frames:window.sbrFrames||0,progress:window.sbrLoadProgress||null,loadError:window.sbrLoadError||null,report:window.sbrSmokeReport||null})""","returnByValue":True})
 if "exceptionDetails" in result:raise RuntimeError("CDP evaluation failed")
 return json.loads(result["result"]["value"])

def run_case(case,d,attempt,atlas=True,adaptive=False):
 profile=pathlib.Path(d)/("chrome-"+str(attempt))
 p=pathlib.Path(d)/"smoke.html";p.write_text(case,encoding="utf-8")
 last={}
 with open(pathlib.Path(d)/("chrome-"+str(attempt)+".log"),"w+") as log:
  proc=subprocess.Popen([chrome,"--user-data-dir="+str(profile),"--headless","--no-sandbox","--disable-dev-shm-usage","--use-angle=swiftshader","--enable-unsafe-swiftshader","--disable-background-timer-throttling","--disable-renderer-backgrounding","--remote-debugging-address=127.0.0.1","--remote-debugging-port=0","--window-size=480,640","about:blank"],stdout=subprocess.DEVNULL,stderr=log,start_new_session=True)
  ws=None
  try:
   deadline=time.monotonic()+12
   portfile=profile/"DevToolsActivePort"
   # Chrome creates the file before its contents and DevTools endpoint are ready.
   page=None
   while time.monotonic()<deadline:
    if proc.poll() is not None:raise RuntimeError("Chrome exited during launch")
    try:
     lines=portfile.read_text().splitlines()
     if len(lines)>=2:
      port=int(lines[0])
      if 0<port<=65535:
       with urllib.request.urlopen(f"http://127.0.0.1:{port}/json/list",timeout=1) as response:pages=json.load(response)
       page=next((x for x in pages if x.get("type")=="page" and x.get("webSocketDebuggerUrl")),None)
       if page is not None:break
    except (OSError,ValueError):pass
    time.sleep(.1)
   if page is None:raise RuntimeError("Chrome debugging endpoint unavailable")
   ws=websocket.create_connection(page["webSocketDebuggerUrl"],timeout=5,suppress_origin=True)
   seq=[0]
   call(ws,seq,"Page.navigate",{"url":p.as_uri()+"?atlas="+("1" if atlas else "0")+"&adaptiveMesh="+("1" if adaptive else "0")})
   deadline=time.monotonic()+35
   while time.monotonic()<deadline:
    last=status(ws,seq)
    if last["result"]=="pass":
     capture=call(ws,seq,"Runtime.evaluate",{"expression":"JSON.stringify({pixels:window.sbrNeutral||null,size:window.sbrNeutralSize||null})","returnByValue":True})
     # Explicitly dispose after successful drawing. Check real GL handle
     # bookkeeping, idempotence and that stale callbacks cannot restart rendering.
     if last.get("report",{}).get("stats",{}).get("layers")==320:
      report=call(ws,seq,"Runtime.evaluate",{"expression":"JSON.stringify(window.sbrTakeRuntimeMetrics())","returnByValue":True})
      v=json.loads(report["result"]["value"])
      if len(v)!=25 or v[17]<1 or v[18]!=340*v[17] or v[19]+v[20]!=v[18] or v[21]>v[18] or v[22]>v[21]*1352 or v[24]!=7292*8:raise RuntimeError("Invalid renderer window: "+str(v))
     if last.get("report",{}).get("stats",{}).get("version")==2 or last.get("report",{}).get("stats",{}).get("layers")==1:
      ack=call(ws,seq,"Runtime.evaluate",{"expression":"window.sbrCapturePose([12,0,8,0,0,.8,0,0,0,0,0,0,0],[])","returnByValue":True})
      assert ack["result"]["value"] is True
      deadline_capture=time.monotonic()+10
      while time.monotonic()<deadline_capture:
       shot=call(ws,seq,"Runtime.evaluate",{"expression":"window.sbrCaptureResult","returnByValue":True})["result"].get("value")
       if shot:break
       time.sleep(.2)
      assert shot and shot.startswith("data:image/png;base64,")
      png=base64.b64decode(shot.split(",",1)[1]);assert png[:8]==b"\x89PNG\r\n\x1a\n" and len(png)>100
     released=call(ws,seq,"Runtime.evaluate",{"expression":"JSON.stringify((()=>{const frames=window.sbrFrames,a=window.sbrDispose(),b=window.sbrDispose();window.setPose(10);return {a,b,frames,state:window.sbrState,stats:window.sbrModelStats};})())","returnByValue":True})
     release=json.loads(released["result"]["value"])
     a=release["a"]
     if release["state"]!="disposed" or release["stats"] is not None or a!=release["b"] or a["textures"]<1 or a["buffers"]<3 or a["programs"]!=1 or any(a[k]!=0 for k in ("remainingTextures","remainingBuffers","remainingPrograms")):raise RuntimeError("Resource release failed: "+json.dumps(release))
     time.sleep(.1)
     after=status(ws,seq)
     if after["frames"]!=release["frames"] or after["state"]!="disposed":raise RuntimeError("Disposed renderer restarted")
     return last,json.loads(capture["result"]["value"])
    if last["result"]=="fail" or last["state"] in ("error","contextlost"):raise RuntimeError("Renderer/test reported failure: "+json.dumps(last))
    if proc.poll() is not None:raise RuntimeError("Chrome exited during test")
    time.sleep(.2)
   raise RuntimeError("No verified draw/pose before deadline: "+json.dumps(last))
  finally:
   # Chrome can leave child processes writing profile files after its parent exits.
   # Shut down this test's own process group; do not kill unrelated browsers.
   if ws is not None:
    with contextlib.suppress(OSError, websocket.WebSocketException):ws.close()
   with contextlib.suppress(ProcessLookupError):os.killpg(proc.pid,signal.SIGTERM)
   try:proc.wait(timeout=5)
   except subprocess.TimeoutExpired:pass
   with contextlib.suppress(ProcessLookupError):os.killpg(proc.pid,signal.SIGKILL)
   proc.wait(timeout=5)

@contextlib.contextmanager
def isolated_profile():
 # Retry removal on a transient profile-write race. Cleanup is never a
 # substitute for the pixel, pose, atlas or adaptive assertions below.
 d=tempfile.mkdtemp(prefix="sbr-webgl-")
 try:yield d
 finally:
  for attempt in range(6):
   try:shutil.rmtree(d);break
   except FileNotFoundError:break
   except OSError:
    if attempt==5:raise
    time.sleep(.2*(attempt+1))

captures={}
for version,n,atlas,adaptive in [(0,0,True,False),(14,1,True,False),(2,24,True,False),(3,64,False,False),(3,64,True,False),(3,64,True,True),(4,24,True,False),(5,128,False,False),(5,128,True,False),(6,24,True,False),(7,24,True,False),(8,24,True,False),(9,24,True,False),(10,24,True,False),(11,24,False,False),(11,24,True,False),(12,198,False,False),(12,198,True,False),(13,262,False,False),(13,262,True,False),(14,320,False,False),(14,320,True,False)]:
 case=html if not n else html.replace("/*MODEL*/null",json.dumps(model(version,n))).replace("window.sbrSmokeReport={phase:'waiting_for_draw'};",f"window.expectedLayers={n};window.sbrSmokeReport={{phase:'waiting_for_draw'}};")
 if version==14 and n==1:case=case.replace("window.expectedLayers=1;", "window.expectedLayers=1;window.expectedVertices=36;")
 if version==14:case=case.replace("window.expectedLayers=320;", "window.expectedLayers=320;window.expectedVertices=7292;window.expectedStressCount=true;")
 if version==13:case=case.replace("window.expectedLayers=262;", "window.expectedLayers=262;window.expectedVertices=6052;window.expectedMaoCount=true;")
 if version==12:case=case.replace("window.expectedLayers=198;", "window.expectedLayers=198;window.expectedVertices=7128;")
 if version==11:case=case.replace("window.expectedLayers=24;", "window.expectedLayers=24;window.expectedMultiply=true;")
 if version==10:case=case.replace("window.expectedLayers=24;", "window.expectedLayers=24;window.expectedPhysics=true;")
 if version==9:case=case.replace("window.expectedLayers=24;", "window.expectedLayers=24;window.expectedMask=true;")
 if version==4:case=case.replace("window.expectedLayers=24;", "window.expectedLayers=24;window.expectedIndexed=true;")
 if version==5:case=case.replace("window.expectedLayers=128;", "window.expectedLayers=128;window.expectedVertices=3392;")
 with isolated_profile() as d:
  for attempt in range(2):
   try:
    report,capture=run_case(case.replace("window.expectedLayers=64;", "window.expectedLayers=64;window.expectedAdaptive=true;") if adaptive else case,d,attempt,atlas,adaptive)
    stats=report["report"]["stats"]
    if n in (64,128,198,262,320):
     if atlas:
      assert stats["atlasPages"]>0 and not stats["atlasFallback"] and stats["textureCount"]<n and stats["lastDrawTextureBinds"]<n
      assert stats["allocatedTexturePixels"]<=stats["texturePixels"]*1.35
     else:assert stats["atlasPages"]==0 and stats["textureCount"]==n
     if not adaptive:captures[n,atlas]=capture
    print(f"WebGL browser draw and pose-change smoke passed V{version}/{n}, atlas={atlas}: "+json.dumps(report),flush=True)
    break
   except (RuntimeError, OSError, ValueError, StopIteration, websocket.WebSocketException) as exc:
    print(f"WebGL case V{version}/{n}, attempt {attempt+1}: {exc}",flush=True)
    if attempt==1:raise
# Compare neutral frame color/alpha, not a synthetic planner output.
for n in (64,128,198,262,320):
 a,b=captures[n,False],captures[n,True]
 assert a["size"]==b["size"] and a["pixels"] and b["pixels"]
 x,y=base64.b64decode(a["pixels"]),base64.b64decode(b["pixels"])
 assert len(x)==len(y) and len(x)>1000
 delta=[abs(p-q) for p,q in zip(x,y)]
 mean=sum(delta)/len(delta);large=sum(d>8 for d in delta)/len(delta)
 print(f"Atlas vs separate textures: mean channel error={mean:.5f}, >8 fraction={large:.6f}, max={max(delta)}",flush=True)
 assert mean<=0.5 and large<=0.001, "Atlas changed rendered pixels beyond tolerance"
