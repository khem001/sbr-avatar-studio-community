import {IkiPlayer,PhysicsMotion,HairChainMotion,IdleMotion} from "@ikijs/engine";
import {loadIkiModel,parseIkiModelWithLocalTextures,StandardParameter as P,type IkiModel} from "@ikijs/format";
import {PoseMotion} from "./avatar-motion.mjs";
import {frameView,overlayBounds} from "./avatar-framing.mjs";
import {measurePosedFraming} from "./posed-framing.mjs";
import {RenderClock,frameCap,bindDraw} from "./render-clock.mjs";
const canvas=document.querySelector<HTMLCanvasElement>("#avatar")!;
const w=window as any,q=new URLSearchParams(location.search);
import {LIMITS,pngSize,readBoundedUtf8,validateModelEnvelope,validateGeometryEnvelope} from "./limits.mjs";
let player:IkiPlayer|undefined,physics:PhysicsMotion|undefined,chains:HairChainMotion|undefined,model:IkiModel|undefined,raf=0,paused=false,dead=false;
w.sbrState="loading";w.sbrFrames=0;
const renderClock=new RenderClock(frameCap(q.get("fps")??60));
w.sbrRenderCap=renderClock.cap;let draw:(()=>void)|undefined;
const pose=new PoseMotion();
let idle:IdleMotion|undefined;
let framing:ReturnType<typeof measurePosedFraming>|undefined,currentView:ReturnType<typeof frameView>|undefined;
let requestedView={z:Number(q.get("zoom")??100),x:Number(q.get("x")??0),y:Number(q.get("y")??0),frame:q.get("frame")??"full"};
function view(z:number,x:number,y:number,frame:string){
 requestedView={z,x,y,frame};if(!player||!framing)return;
 currentView=frameView(framing,frame,z,x,y);
 const {width,height,x:cx,y:cy}=currentView;player.setView({width,height,x:cx,y:cy});
}
w.sbrSetView=view;
w.sbrOverlayBounds=()=>overlayBounds(currentView,canvas.clientWidth,canvas.clientHeight);
w.setPose=(yaw=0,pitch=0,roll=0,blinkL=0,blinkR=0,mouth=0,smile=0,gazeX=0,gazeY=0,browL=0,browR=0)=>{
 pose.set([yaw,pitch,roll,blinkL,blinkR,mouth,smile,gazeX,gazeY,browL,browR]);
};
w.sbrSetTrackingHold=(value:boolean)=>pose.hold(value);
const ids=[P.AngleX,P.AngleY,P.AngleZ,P.EyeOpenLeft,P.EyeOpenRight,P.MouthOpen,P.MouthForm,P.EyeballX,P.EyeballY,P.BrowLeftY,P.BrowRightY];
function tick(now:number){
 if(dead||paused||!player)return;
 const v=pose.step(now);
 if(!pose.held){
  for(let i=0;i<ids.length;i++)player.setParameter(ids[i],i===1||i===8?-v[i]:i===3||i===4?1-v[i]:v[i]);
  // Virtual active clock: no catch-up spring jump after hide/hold.
  idle?.update(pose.time);physics?.update(pose.time);chains?.update(pose.time);
 }
 if(draw&&renderClock.due(now,w.sbrRenderCap)){
  try{draw();w.sbrFrames++;if(w.sbrState==="loading")w.sbrState="loaded";}catch(e){console.error("Iki draw",e);shutdown();w.sbrState="error";return;}
 }
 raf=requestAnimationFrame(tick);
}
w.sbrSetPaused=(value:boolean)=>{
 if(dead||paused===value)return;paused=value;cancelAnimationFrame(raf);pose.resetClock();renderClock.reset();
 if(!player||!draw)return;if(!value)raf=requestAnimationFrame(tick);
};
// Reports actual pose state, not claimed render FPS. Used by local diagnostics/tests.
w.sbrIkiMotionState=()=>({current:pose.current.slice(),held:pose.held,activeMs:pose.time,framing:framing?.source,samples:framing?.samples??0,framingReason:framing?.reason,view:currentView,renderCap:renderClock.cap,draws:w.sbrFrames});
function shutdown(){dead=true;cancelAnimationFrame(raf);draw=undefined;player?.destroy();player=undefined;}
canvas.addEventListener("webglcontextlost",e=>{e.preventDefault();w.sbrState="contextlost";shutdown();});
window.addEventListener("pagehide",shutdown);
type TextureEntry={sha256:string;bytes:number;width:number;height:number};
type LocalResolver=(source:string,index:number)=>Promise<Blob>;
// A split descriptor can only name content-addressed PNGs owned by the host.
// Native storage/interception is a separate milestone; embedded files remain unchanged.
async function readRuntimeModel(response:Response):Promise<{model:IkiModel;resolve?:LocalResolver}>{
 const raw=await readBoundedUtf8(response);
 const parsed=JSON.parse(raw);
 if(parsed?.format!=="sbr-texture-model/1"){
  const m=loadIkiModel(raw);validateModelEnvelope(m,true);return {model:m};
 }
 if(Object.keys(parsed).sort().join(",")!=="format,model,textures"||!Array.isArray(parsed.textures))throw Error("Split descriptor envelope");
 const m=parseIkiModelWithLocalTextures(parsed.model);validateGeometryEnvelope(m,true);
 const entries:TextureEntry[]=parsed.textures;
 if(entries.length!==m.textures?.length)throw Error("Split texture count");
 let pixels=0,bytes=0;const seen=new Set<string>();
 for(const [index,e] of entries.entries()){
  if(!e||Object.keys(e).sort().join(",")!=="bytes,height,sha256,width"||!(/^[a-f0-9]{64}$/).test(e.sha256)||
    !Number.isSafeInteger(e.bytes)||e.bytes<33||e.bytes>68*1024*1024||
    !Number.isSafeInteger(e.width)||!Number.isSafeInteger(e.height)||e.width<1||e.height<1||e.width>LIMITS.atlas||e.height>LIMITS.atlas||
    seen.has(e.sha256)||m.textures[index].source!=="sbr-texture:"+e.sha256||
    (pixels+=e.width*e.height)>LIMITS.pixels||(bytes+=e.bytes)>256*1024*1024)throw Error("Split texture budget or identity");
  seen.add(e.sha256);
 }
 return {model:m,resolve:async(source,index)=>{
  const e=entries[index];
  if(!e||source!=="sbr-texture:"+e.sha256||dead)throw Error("Texture session unavailable");
  const r=await fetch("./local-texture/"+e.sha256+".png",{cache:"no-store",redirect:"error"});
  if(!r.ok||!r.body||r.headers.get("Content-Type")?.split(";")[0]!=="image/png")throw Error("Local texture unavailable");
  const reader=r.body.getReader();let count=0;const chunks:Uint8Array[]=[];
  try{
   while(true){const {done,value}=await reader.read();if(done)break;
    if(dead||(count+=value.byteLength)>e.bytes)throw Error("Texture size/session");
    chunks.push(new Uint8Array(value));
   }
  }finally{await reader.cancel().catch(()=>{});reader.releaseLock();}
  if(count!==e.bytes)throw Error("Texture length mismatch");
  const blob=new Blob(chunks,{type:"image/png"});chunks.length=0;
  const [width,height]=pngSize(await blob.slice(0,33).arrayBuffer());
  if(width!==e.width||height!==e.height)throw Error("Texture dimensions mismatch");
  const digest=await crypto.subtle.digest("SHA-256",await blob.arrayBuffer());
  const hex=Array.from(new Uint8Array(digest),b=>b.toString(16).padStart(2,"0")).join("");
  if(hex!==e.sha256||dead)throw Error("Texture hash/session");
  return blob;
 }};
}
(async()=>{try{
 const response=await fetch("./local-model",{cache:"no-store"});if(!response.ok)throw Error("Local model unavailable");
 const loaded=await readRuntimeModel(response);model=loaded.model;framing=measurePosedFraming(model);
 if(dead)return;player=new IkiPlayer(canvas);const result=await player.load(model,loaded.resolve);if(dead)return;if(result.superseded||result.failedTextures.length)throw Error("Texture failure");
 if(q.get("physics")!=="0"){
  // Only breath and subtle ambient drift: never override tracked head, eyes or mouth.
  idle=new IdleMotion((id,value)=>{if(id===P.Breath||id===P.AmbientSway)player?.setParameter(id,value*.35);},{parameters:model.parameters});
  const read=(id:string)=>player!.getParameter(id),sink=(id:string,value:number)=>player!.setParameter(id,value);physics=new PhysicsMotion(model.physics??[],model.parameters,read,sink);chains=new HairChainMotion(model.physicsChains??[],model.parameters,model.deformers??[],read,sink);}
 view(requestedView.z,requestedView.x,requestedView.y,requestedView.frame);
 draw=bindDraw(player);
 if(!paused)raf=requestAnimationFrame(tick);
 }catch(e){console.error("Iki runtime",e);shutdown();w.sbrState="error";}})();
