import {IkiPlayer,PhysicsMotion,HairChainMotion,IdleMotion,prepareExpressionMix,type ExpressionWeight} from "@ikijs/engine";
import {loadIkiModel,parseIkiModelWithLocalTextures,StandardParameter as P,DEFAULT_FADE_SECONDS,type IkiModel} from "@ikijs/format";
import {PoseMotion,nativePoseValues,fingerBindingPlan,fingerParameterValue,upperBodyBindingPlan,upperBodyParameterValue,trackedAperture,eyeExpressionEffect,applyEyeExpression,expressionMixDuration} from "./avatar-motion.mjs";
import {frameView,overlayBounds} from "./avatar-framing.mjs";
import {measurePosedFraming} from "./posed-framing.mjs";
import {RenderClock,frameCap,bindDraw,FrameTiming} from "./render-clock.mjs";
const canvas=document.querySelector<HTMLCanvasElement>("#avatar")!;
const w=window as any,q=new URLSearchParams(location.search);
import {readBoundedUtf8,validateModelEnvelope,parseSplitDescriptor,readSplitTexture,requireGpuTextureSize} from "./limits.mjs";
let player:IkiPlayer|undefined,physics:PhysicsMotion|undefined,chains:HairChainMotion|undefined,model:IkiModel|undefined,raf=0,paused=false,dead=false;
const lifetime=new AbortController();
w.sbrState="loading";w.sbrFrames=0;
const renderClock=new RenderClock(frameCap(q.get("fps")??60));
w.sbrRenderCap=renderClock.cap;let draw:(()=>void)|undefined;
let frameTiming:FrameTiming|undefined,timingEpoch=-1;
w.sbrSetTiming=(enabled:boolean,epoch=0)=>{
 if(dead||!enabled){frameTiming=undefined;timingEpoch=-1;return;}
 if(!frameTiming||epoch!==timingEpoch){frameTiming=new FrameTiming();timingEpoch=epoch;}
};
w.sbrTakeFrameTiming=()=>frameTiming?.take()??null;
document.addEventListener("visibilitychange",()=>frameTiming?.reset());
const pose=new PoseMotion();
let fingerBindings:ReturnType<typeof fingerBindingPlan>=[],upperBindings:ReturnType<typeof upperBodyBindingPlan>=[];
let idle:IdleMotion|undefined;
let expressionMix:ExpressionWeight[]=[],expressionApplied=new Set<string>();
let evaluateExpressionMix:ReturnType<typeof prepareExpressionMix>|undefined;
// Snapshot bounded facial contributions, not a growing stack of poses.
let expressionEffects=new Map<string,number>(),expressionFrom=new Map<string,number>();
let expressionStarted=0,expressionDuration=0,expressionProgress=1;
const eyeChannel=(id:string)=>id===P.EyeOpenLeft||id===P.EyeOpenRight;
const expressionAllowed=new Set<string>([P.MouthForm,P.EyeOpenLeft,P.EyeOpenRight,P.EyeSmileLeft,P.EyeSmileRight,P.BrowLeftY,P.BrowRightY,P.BrowLeftAngle,P.BrowRightAngle,P.Cheek]);
let expressionPhysics=new Set<string>(),expressionDefaults=new Map<string,number>();
let expressionParameters=new Map<string,IkiModel["parameters"][number]>();
// Local host candidate; no network endpoint or automatic expression driver.
w.sbrSetExpressionMix=(input:unknown)=>{
 if(dead||!player||!model||!Array.isArray(input)||input.length>4)return false;
 const seen=new Set<string>(),next:ExpressionWeight[]=[];
 for(const x of input){
  if(!x||typeof x!=="object"||Object.keys(x).sort().join(",")!=="id,weight"||typeof x.id!=="string"||seen.has(x.id)||!model.expressions?.some(e=>e.id===x.id)||typeof x.weight!=="number"||!Number.isFinite(x.weight)||x.weight<0||x.weight>1)return false;
  seen.add(x.id);next.push({id:x.id,weight:x.weight});
 }
 if(JSON.stringify(next)===JSON.stringify(expressionMix))return true;
 const prepared=prepareExpressionMix(model.expressions,model.parameters,next,term=>expressionAllowed.has(term.parameter)&&!expressionPhysics.has(term.parameter)&&(!eyeChannel(term.parameter)||term.blend==="multiply"));
 expressionFrom=new Map(expressionEffects);
 evaluateExpressionMix=prepared;
 expressionStarted=pose.time;expressionDuration=expressionMixDuration(expressionMix,next,model.expressions,DEFAULT_FADE_SECONDS);
 expressionProgress=expressionDuration?0:1;expressionMix=next;return true;
};
w.sbrListExpressions=()=>!player||dead?[]:(model?.expressions??[]).filter(e=>e.id.length<=128&&e.parameters.some(term=>expressionAllowed.has(term.parameter)&&!expressionPhysics.has(term.parameter)&&(!eyeChannel(term.parameter)||term.blend==="multiply"))).slice(0,32).map(e=>e.id);
w.sbrIkiExpressionState=()=>({weights:expressionMix.map(w=>({...w})),progress:expressionProgress,applied:Object.fromEntries([...expressionApplied].map(id=>[id,player?.getParameter(id)]))});
let framing:ReturnType<typeof measurePosedFraming>|undefined,currentView:ReturnType<typeof frameView>|undefined;
let requestedView={z:Number(q.get("zoom")??100),x:Number(q.get("x")??0),y:Number(q.get("y")??0),frame:q.get("frame")??"full"};
function view(z:number,x:number,y:number,frame:string){
 requestedView={z,x,y,frame};if(!player||!framing)return;
 currentView=frameView(framing,frame,z,x,y);
 const {width,height,x:cx,y:cy}=currentView;player.setView({width,height,x:cx,y:cy});
}
w.sbrSetView=view;
w.sbrOverlayBounds=()=>overlayBounds(currentView,canvas.clientWidth,canvas.clientHeight);
w.setPose=(...values:number[])=>{
 pose.set(nativePoseValues(values));
};
w.sbrSetTrackingHold=(value:boolean)=>pose.hold(value);
// Native dispatch acknowledgment covers accepting the packet, not a
// displayed frame. Retain the separate legacy host APIs for other callers.
w.sbrApplyTrackingPose=(held:boolean,...values:number[])=>{
 if(w.sbrState==="contextlost")return -3;
 if(dead||!player||!draw||w.sbrState!=="loaded"||typeof held!=="boolean"||values.length>52)return false;
 pose.hold(held);pose.set(nativePoseValues(values));return true;
};
const ids=[P.AngleX,P.AngleY,P.AngleZ,P.EyeOpenLeft,P.EyeOpenRight,P.MouthOpen,P.MouthForm,P.EyeballX,P.EyeballY,P.BrowLeftY,P.BrowRightY];
// One mapping for the base writer and expression composition. Model
// ranges are resolved once on load; all other tracked signals keep their
// existing units and signs.
function trackedBase(i:number,v:number[]){
 const id=ids[i];
 if(i===3||i===4||i===5)return trackedAperture(expressionParameters.get(id),v[i],i!==5);
 return i===1||i===8?-v[i]:v[i];
}
function tick(now:number){
 if(dead||paused||!player)return;
 // The same display-clock admission governs motion and rendering. A
 // duplicate/backward callback must not advance or reseed any driver.
 if(!renderClock.accepts(now)){raf=requestAnimationFrame(tick);return;}
 try{
 const v=pose.step(now);
 if(!pose.held){
  for(let i=0;i<ids.length;i++)player.setParameter(ids[i],trackedBase(i,v));
  // Virtual active clock: no catch-up spring jump after hide/hold.
  idle?.update(pose.time);
  if(model&&(expressionMix.length||expressionApplied.size||expressionFrom.size||expressionProgress<1)){
   const base=(id:string)=>{const i=ids.indexOf(id as typeof ids[number]);return i<0?expressionDefaults.get(id)??0:trackedBase(i,v);};
   const byId=expressionParameters;
   const reference=(id:string)=>eyeChannel(id)?byId.get(id)?.max??1:base(id);
   const mixed=evaluateExpressionMix!(reference);
   const bounded=(id:string,n:number)=>{const p=byId.get(id)!;return Math.max(p.min,Math.min(p.max,n));};
   const t=expressionDuration?Math.min(1,Math.max(0,(pose.time-expressionStarted)/expressionDuration)):1;
   expressionProgress=t;const eased=t*t*(3-2*t),effects=new Map<string,number>();
   for(const id of new Set([...expressionFrom.keys(),...mixed.keys()])){
    if(t===1&&!mixed.has(id))continue;
    const b=bounded(id,reference(id)),target=mixed.get(id)??b;
    const to=eyeChannel(id)?eyeExpressionEffect(byId.get(id)!,b,target):target-b;
    const effect=(expressionFrom.get(id)??0)*(1-eased)+to*eased;
    effects.set(id,effect);
    const live=bounded(id,base(id));
    player.setParameter(id,eyeChannel(id)?applyEyeExpression(byId.get(id)!,live,effect):bounded(id,live+effect));
   }
   for(const id of expressionApplied)if(!effects.has(id))player.setParameter(id,base(id));
   expressionEffects=effects;expressionApplied=new Set(effects.keys());
   if(t===1)expressionFrom.clear();
  }
  for(const binding of fingerBindings)player.setParameter(binding.id,fingerParameterValue(binding,v));
  for(const binding of upperBindings)player.setParameter(binding.id,upperBodyParameterValue(binding,v));
  physics?.update(pose.time);chains?.update(pose.time);
 }
 if(draw&&renderClock.due(now,w.sbrRenderCap)){
  if(frameTiming&&!document.hidden){const start=performance.now();draw();frameTiming.record(now,renderClock.cap,performance.now()-start);}
  else draw();
  w.sbrFrames++;if(w.sbrState==="loading")w.sbrState="loaded";
 }
 raf=requestAnimationFrame(tick);
 }catch(e){
  console.error("Iki frame",e);
  if(w.sbrState!=="contextlost")w.sbrState="error";
  shutdown();
 }
}
w.sbrSetPaused=(value:boolean)=>{
 if(dead||paused===value)return;paused=value;cancelAnimationFrame(raf);pose.resetClock();renderClock.reset();frameTiming?.reset();
 if(!player||!draw)return;if(!value)raf=requestAnimationFrame(tick);
};
// Reports actual pose state, not claimed render FPS. Used by local diagnostics/tests.
w.sbrIkiMotionState=()=>({current:pose.current.slice(0,11),fingers:Object.fromEntries(fingerBindings.map(b=>[b.id,player?.getParameter(b.id)])),upperBody:Object.fromEntries(upperBindings.map(b=>[b.id,player?.getParameter(b.id)])),held:pose.held,activeMs:pose.time,framing:framing?.source,samples:framing?.samples??0,framingReason:framing?.reason,view:currentView,renderCap:renderClock.cap,draws:w.sbrFrames});
function shutdown(){
 if(dead)return;dead=true;lifetime.abort();cancelAnimationFrame(raf);draw=undefined;frameTiming=undefined;
 const old=player;player=undefined;
 try{old?.destroy();}finally{
  model=undefined;physics=undefined;chains=undefined;idle=undefined;framing=undefined;currentView=undefined;
  fingerBindings=[];upperBindings=[];expressionMix=[];evaluateExpressionMix=undefined;expressionApplied.clear();expressionEffects.clear();expressionFrom.clear();
  expressionPhysics.clear();expressionDefaults.clear();expressionParameters.clear();
 }
}
canvas.addEventListener("webglcontextlost",e=>{e.preventDefault();w.sbrState="contextlost";shutdown();});
window.addEventListener("pagehide",shutdown);
type LocalResolver=(source:string,index:number)=>Promise<Blob>;
async function readRuntimeModel(response:Response):Promise<{model:IkiModel;dimensions:{width:number;height:number}[];resolve?:LocalResolver}>{
 const raw=await readBoundedUtf8(response),parsed=JSON.parse(raw);
 if(parsed?.format!=="sbr-texture-model/1"){const model=loadIkiModel(raw);return {model,dimensions:validateModelEnvelope(model,true)};}
 const {model,entries}=parseSplitDescriptor(parsed,parseIkiModelWithLocalTextures,q.get("ramTier")==="high");
 return {model,dimensions:entries,resolve:(source,index)=>{
  const e=entries[index];if(!e||source!=="sbr-texture:"+e.sha256||dead)throw Error("Texture session unavailable");
  return readSplitTexture(e,()=>dead,lifetime.signal);
 }};
}
(async()=>{try{
 const response=await fetch("./local-model",{cache:"no-store",signal:lifetime.signal});if(!response.ok)throw Error("Local model unavailable");
 const loaded=await readRuntimeModel(response);if(dead)return;
 player=new IkiPlayer(canvas);
 // Iki creates WebGL2 on this canvas. Query that same context, never allocate a probe context.
 const gl=canvas.getContext("webgl2");
 requireGpuTextureSize(loaded.dimensions,gl?.getParameter(gl.MAX_TEXTURE_SIZE));
 model=loaded.model;framing=measurePosedFraming(model);
 expressionParameters=new Map(model.parameters.map(p=>[p.id,p]));
 expressionDefaults=new Map(model.parameters.map(p=>[p.id,p.default]));expressionPhysics=new Set([...(model.physics??[]).map(p=>p.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))]);
 fingerBindings=fingerBindingPlan(model.parameters,expressionPhysics);
 upperBindings=upperBodyBindingPlan(model.parameters,expressionPhysics);
 if(dead)return;const result=await player.load(model,loaded.resolve);if(dead)return;if(result.superseded||result.failedTextures.length)throw Error("Texture failure");
 if(q.get("physics")!=="0"){
  // Only breath and subtle ambient drift: never override tracked head, eyes or mouth.
  idle=new IdleMotion((id,value)=>{if(id===P.Breath||id===P.AmbientSway)player?.setParameter(id,value*.35);},{parameters:model.parameters});
  const read=(id:string)=>player!.getParameter(id),sink=(id:string,value:number)=>player!.setParameter(id,value);physics=new PhysicsMotion(model.physics??[],model.parameters,read,sink);chains=new HairChainMotion(model.physicsChains??[],model.parameters,model.deformers??[],read,sink);}
 view(requestedView.z,requestedView.x,requestedView.y,requestedView.frame);
 draw=bindDraw(player);
 if(!paused)raf=requestAnimationFrame(tick);
 }catch(e){if(dead)return;console.error("Iki runtime",e);shutdown();w.sbrState="error";}})();
