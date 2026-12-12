import {IkiPlayer,PhysicsMotion,HairChainMotion,IdleMotion} from "@ikijs/engine";
import {loadIkiModel,StandardParameter as P,type IkiModel} from "@ikijs/format";
import {PoseMotion} from "./avatar-motion.mjs";
import {frameView,overlayBounds} from "./avatar-framing.mjs";
import {measurePosedFraming} from "./posed-framing.mjs";
import {RenderClock,frameCap,bindDraw} from "./render-clock.mjs";
const canvas=document.querySelector<HTMLCanvasElement>("#avatar")!;
const w=window as any,q=new URLSearchParams(location.search);
const MAX=32*1024*1024;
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
function validate(model:IkiModel){if(model.parts.length>320||(model.textures??[]).length>8)throw Error("Model complexity");let pixels=0;for(const t of model.textures??[]){const src=t.source;if(!src.startsWith("data:image/png;base64,")||src.length>MAX)throw Error("Embedded PNG required");const b=Uint8Array.from(atob(src.slice(22,70)),x=>x.charCodeAt(0));const d=new DataView(b.buffer);if(b.length<24||[137,80,78,71,13,10,26,10].some((n,i)=>b[i]!==n)||d.getUint32(8)!==13||d.getUint32(12)!==0x49484452)throw Error("PNG header");const width=d.getUint32(16),height=d.getUint32(20);if(!width||!height||width>4096||height>4096||(pixels+=width*height)>32000000)throw Error("Texture budget");}}
(async()=>{try{
 const response=await fetch("./local-model",{cache:"no-store"});if(!response.ok)throw Error("Local model unavailable");
 const bytes=await response.arrayBuffer();if(!bytes.byteLength||bytes.byteLength>MAX)throw Error("Model size");
 model=loadIkiModel(new TextDecoder("utf-8",{fatal:true}).decode(bytes));validate(model);framing=measurePosedFraming(model);
 if(dead)return;player=new IkiPlayer(canvas);const result=await player.load(model);if(dead)return;if(result.superseded||result.failedTextures.length)throw Error("Texture failure");
 if(q.get("physics")!=="0"){
  // Only breath and subtle ambient drift: never override tracked head, eyes or mouth.
  idle=new IdleMotion((id,value)=>{if(id===P.Breath||id===P.AmbientSway)player?.setParameter(id,value*.35);},{parameters:model.parameters});
  const read=(id:string)=>player!.getParameter(id),sink=(id:string,value:number)=>player!.setParameter(id,value);physics=new PhysicsMotion(model.physics??[],model.parameters,read,sink);chains=new HairChainMotion(model.physicsChains??[],model.parameters,model.deformers??[],read,sink);}
 view(requestedView.z,requestedView.x,requestedView.y,requestedView.frame);
 draw=bindDraw(player);
 if(!paused)raf=requestAnimationFrame(tick);
 }catch(e){console.error("Iki runtime",e);shutdown();w.sbrState="error";}})();
