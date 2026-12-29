import { useEditorStore } from "./store";
import {reviewView,summarizePreviewPixels,preparePreviewRegionBounds,readNeutralBaseline,summarizePreviewRegion,expressionRegionComparison,summarizeLayerEvidence,layerEvidenceTargets,previewPixelDifference,planVisualOrderFallback,planVisualMaskFallback,measureMaskFallback,planVisualMotionFallback,type GazeBindingUpdate,type PreviewQuality,type TransitionReview} from "./sbr-review-framing";
import {agentModelReviewPlan} from "./rig-quality.mjs";
import type {IkiModel} from "@ikijs/format";
import { installLocalEditorCommands, MotionRuntimeSession, parseMotionDraft, parseMotionRuntimeOptions, sampleGeneratedTransition, reviewMotionRandom } from "./local-editor-commands";
import { validateSbrModel, validateParsedNativeModel, adoptSbrModel, validateSbrDocument } from "./sbr-model-import";
import { readNativeLayers } from "./sbr-import-policy";
import { reviewRigQuality, type RigImportStage } from "./sbr-bounded-rig";
import { LIMITS, pngSize, readBoundedUtf8, parseSplitDescriptor, readSplitTexture } from "./sbr-limits.mjs";
import { parseIkiModelWithLocalTextures } from "@ikijs/format";
import type { LocalTextureAsset } from "@ikijs/editor";
import type { IkiPlayer } from "@ikijs/engine";

export const androidHost = import.meta.env.MODE === "sbr-android" || new URLSearchParams(location.search).get("host") === "android";
let snapshot: Uint8Array | undefined;
let snapshotDoc: ReturnType<typeof useEditorStore.getState>["doc"] | undefined;
let parentDoc: typeof snapshotDoc;
let snapshotHasParent=false;
let sourceDoc:typeof snapshotDoc;
let sourceToken:string|null=null;
// One rejected unpublished local draft, not the active editor document.
type EditorDoc=NonNullable<typeof snapshotDoc>;
let failedDraft:{doc:EditorDoc;source:string}|undefined;
let reviewRequiredDoc:EditorDoc|undefined;
let snapshotSourceToken:string|null=null;
function clearLegacySnapshot(){snapshot=undefined;snapshotDoc=undefined;snapshotHasParent=false;snapshotSourceToken=null;}
let player: IkiPlayer | null = null;
let previewCanvas: HTMLCanvasElement | null = null;
let previewBytes: Uint8Array | undefined;
let previewStatus="idle";
let paused = false;
let readyRevision = -1;
let nativeImportBusy = false;
const reviewViews=new WeakMap<ReturnType<typeof useEditorStore.getState>["doc"],{revision:number;view:ReturnType<typeof reviewView>}>();
let layerImportResult:{state:"idle"|"pending"|"committed"|"rejected";error?:string;qualityError?:string}={state:"idle"};
// Fixed phase names only; no layer pixels, raw paths or user data in the trace.
type NativeImportStage=RigImportStage|"IKI_LAYER_READ";
type NativeImportRow={phase:NativeImportStage;state:"pending"|"ok"|"error";duration_ms:number};
let importTrace:NativeImportRow[]=[];
let importStageStart=0;
function finishImportStage(ok:boolean){
 const row=importTrace[importTrace.length-1];
 if(row?.state==="pending"){row.state=ok?"ok":"error";row.duration_ms=Math.max(0,Math.min(3600000,Math.round(performance.now()-importStageStart)));}
}
function beginImportStage(phase:NativeImportStage){
 finishImportStage(true);importStageStart=performance.now();importTrace.push({phase,state:"pending",duration_ms:0});
}
// Split export is staged independently of the legacy JSON save protocol.
type SplitPage={sha256:string;bytes:number;width:number;height:number};
type SplitMode="normal"|"draft"|"recovery";
type SplitSnapshot={token:string;doc:EditorDoc;anchor:EditorDoc;revision:number;importSeq:number;mode:SplitMode;reviewRequired:boolean;parent:boolean;source:string|null;descriptor:Blob;pages:Blob[];entries:SplitPage[]};
let splitSnapshot:SplitSnapshot|undefined;
let splitPending=false,splitEpoch=0,splitError:string|null=null;
let splitChunkPending=false,splitChunkResult:{token:string;index:number;offset:number;data:string}|null=null;
const splitBusy=()=>splitPending||!!splitSnapshot;
function clearSplit(){splitEpoch++;splitPending=false;splitSnapshot=undefined;splitError=null;splitChunkPending=false;splitChunkResult=null;}
function sameSplit(s:SplitSnapshot){const now=useEditorStore.getState();return !paused&&!now.importing&&!now.capture&&now.doc===s.anchor&&now.revision===s.revision&&now.importSeq===s.importSeq&&(s.mode==="recovery"?failedDraft?.doc===s.doc:now.doc===s.doc&&readyRevision===s.revision);}
async function buildSplit(epoch:number,before:ReturnType<typeof useEditorStore.getState>,mode:SplitMode){
 const failed=mode==="recovery"?failedDraft:undefined;
 const doc=failed?.doc??before.doc;
 const reviewRequired=mode==="recovery"||reviewRequiredDoc===doc;
 const model=validateSbrDocument(doc,true);
 const pages:Blob[]=[],entries:SplitPage[]=[];
 let total=0;const seen=new Set<string>();
 const check=()=>{const now=useEditorStore.getState();if(epoch!==splitEpoch||paused||now.doc!==before.doc||now.revision!==before.revision||now.importSeq!==before.importSeq||now.importing||now.capture||(mode==="recovery"?failedDraft!==failed||!failed:readyRevision!==before.revision))throw Error("Split export changed or cancelled");};
 try{
  check();
  if(mode==="normal"&&reviewRequired){
   const review=await reviewRigQuality(model,()=>check());
   check();
   if(review.issues.length||review.details.length)throw Error("Recovered draft requires mesh quality repair");
  }
  for(const texture of model.textures??[]){
   check();
   const asset=doc.localTexture(texture.source);
   const blob=asset?.blob??await (await fetch(texture.source)).blob();
   if(blob.type!=="image/png"||blob.size<45||blob.size>68*1024*1024||(total+=blob.size)>256*1024*1024)throw Error("Split PNG budget");
   const [width,height]=pngSize(await blob.slice(0,33).arrayBuffer());
   const sha256=asset?.sha256??Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",await blob.arrayBuffer())),b=>b.toString(16).padStart(2,"0")).join("");
   check();if(seen.has(sha256))throw Error("Duplicate texture page requires deduplication");
   seen.add(sha256);pages.push(blob);entries.push({sha256,bytes:blob.size,width,height});texture.source="sbr-texture:"+sha256;
  }
  const descriptor=new Blob([JSON.stringify({format:"sbr-texture-model/1",model:parseIkiModelWithLocalTextures(model),textures:entries})],{type:"application/json"});
  if(descriptor.size>LIMITS.model||descriptor.size+total>256*1024*1024)throw Error("Split archive budget");
  check();
  splitSnapshot={token:crypto.randomUUID(),doc,anchor:before.doc,revision:before.revision,importSeq:before.importSeq,mode,reviewRequired:mode!=="normal"&&reviewRequired,parent:mode!=="recovery"&&parentDoc===doc,source:failed?.source??(sourceDoc===doc?sourceToken:null),descriptor,pages,entries};
 }catch(error){if(epoch===splitEpoch)splitError=String(error);}
 finally{if(epoch===splitEpoch)splitPending=false;}
}
export function bindSbrPlayer(value: IkiPlayer | null, canvas: HTMLCanvasElement | null = null) {
  player = value; previewCanvas=canvas;previewBytes=undefined;
  readyRevision = -1;
  if (player && paused) player.stop();
}
// Synchronous copy of the actual existing preview renderer. No second
// player, texture upload, PNG encode or asynchronous read of a WebGL buffer.
function openReviewCapture(active:IkiPlayer,canvas:HTMLCanvasElement){
 const draw=(active as unknown as {renderFrame?:(size?:{width:number;height:number})=>void}).renderFrame;
 if(typeof draw!=="function")throw Error("Renderer capture unavailable");
 const parameters=active.getParameters(),byId=new Map(parameters.map(p=>[p.id,p]));
 const old=parameters.map(p=>[p.id,active.getParameter(p.id)] as const),oldView=active.getView();
 let closed=false,draws=0,restores=0;
 const capture=(pose:Record<string,number>,view:ReturnType<typeof reviewView>,size?:{width:number;height:number},layer?:{id:string;mode:"isolated"|"raw"|"omit"},staticPair?:readonly [string,string],eyeMask?:{id:string;mode:"isolated"|"full"},gaze?:readonly GazeBindingUpdate[])=>{
 if(closed)throw Error("Review capture closed");
 for(const [id,value] of Object.entries(pose)){const p=byId.get(id);if(!p||!Number.isFinite(value)||value<p.min||value>p.max)throw Error("Invalid review pose");}
 const copy=document.createElement("canvas");
 try{
  // Set the exact effective value once; omitted controls still reset to default.
  for(const p of parameters)active.setParameter(p.id,Object.prototype.hasOwnProperty.call(pose,p.id)?pose[p.id]:p.default);
  active.setView(view);
  draws++;
  if(gaze){if(!size)throw Error("Gaze review requires fixed size");active.renderGazeReview(size,gaze,layer);}
  else if(layer){if(!size)throw Error("Layer review requires fixed size");active.renderLayerReview(size,layer.id,layer.mode);}else if(staticPair){if(!size)throw Error("Order review requires fixed size");active.renderStaticPairReview(size,staticPair);}else if(eyeMask){if(!size)throw Error("Mask review requires fixed size");active.renderEyeMaskReview(size,eyeMask.id,eyeMask.mode);}else draw.call(active,size);
  if(!canvas.width||!canvas.height||size&&(canvas.width!==size.width||canvas.height!==size.height))throw Error("Preview dimensions unavailable");
  const scale=Math.min(1,1024/Math.max(canvas.width,canvas.height));
  copy.width=Math.max(1,Math.round(canvas.width*scale));copy.height=Math.max(1,Math.round(canvas.height*scale));
  const ctx=copy.getContext("2d");if(!ctx)throw Error("Preview readback unavailable");
  ctx.drawImage(canvas,0,0,copy.width,copy.height);
  return copy;
 }catch(error){copy.width=copy.height=0;throw error;}
 };
 return {capture,get draws(){return draws;},get restores(){return restores;},close(){
  if(closed)return;closed=true;
  active.setView(oldView);for(const [id,value] of old)active.setParameter(id,value);
  if(draws){draw.call(active);restores++;}
 }};
}
function captureReviewCanvas(active:IkiPlayer,canvas:HTMLCanvasElement,...args:Parameters<ReturnType<typeof openReviewCapture>["capture"]>){
 const session=openReviewCapture(active,canvas);
 let copy:HTMLCanvasElement|undefined;
 try{copy=session.capture(...args);return copy;}
 finally{try{session.close();}catch(e){if(copy)copy.width=copy.height=0;throw e;}}
}
export function reviewGeneratedPreview(active:IkiPlayer,model:IkiModel,revision:number,allowOrderFallback=true):PreviewQuality{
 const started=performance.now();
 const result:PreviewQuality={revision,checked:0,cases:[],issues:[],layers:[]};
 const canvas=previewCanvas;
 if(!canvas||player!==active||paused){result.issues.push("Preview unavailable");result.elapsedMs=Math.round(performance.now()-started);return result;}
 let capture:ReturnType<typeof openReviewCapture>|undefined;
 try{
 capture=openReviewCapture(active,canvas);
 const captureImage=capture.capture;
 const view=reviewView(model),plan=agentModelReviewPlan(model);
 let neutralPixels:Uint8ClampedArray|undefined;
 try{
  // Existing pose plan; small bounded readback only after new generation.
  const size={width:384,height:384};
  let neutral=0;
  const regionBounds=preparePreviewRegionBounds(model);
  const neutralBounds=new Map<string,ReturnType<typeof regionBounds>[number]["bounds"]>();
  for(const item of plan.cases){
   const copy=captureImage(item.pose,view,size);
   try{
    const ctx=copy.getContext("2d");if(!ctx)throw Error("Preview readback unavailable");
    const rgba=ctx.getImageData(0,0,copy.width,copy.height).data;
    const metrics=summarizePreviewPixels(rgba,copy.width,copy.height);
    const bounds=regionBounds(item.pose,view,copy.width,copy.height);
    if(item.name==="neutral"){
     neutral=metrics.visible;neutralPixels=rgba;
     for(const region of bounds)neutralBounds.set(region.name,region.bounds);
    }
    const regions=bounds.map(region=>{
     const compare=expressionRegionComparison(item.name,region.name);
     const row=summarizePreviewRegion(rgba,copy.width,copy.height,region.name,region.bounds,compare?neutralPixels:undefined,compare?neutralBounds.get(region.name):undefined);
     if(row.clipped)result.issues.push(item.name+" / "+row.name+": projected region exceeds frame");
     else if(row.pixels>=16&&!row.visible)result.issues.push(item.name+" / "+row.name+": transparent region");
     if(compare&&!row.clipped&&row.comparisonPixels!==undefined&&row.comparisonPixels>=16&&row.changed===0)
      result.issues.push(item.name+" / "+row.name+": no detectable local pixel change");
     return row;
    });
    result.checked++;
    result.cases.push({name:item.name,...metrics,regions});
    // At most six probes across the existing neutral/yaw captures. Retain
    // only counts; diagnostic canvases and buffers are transient.
    for(const id of layerEvidenceTargets(model,item.name)){
     try{
      const part=model.parts.find(p=>p.id===id)!;
      const read=(mode:"isolated"|"raw"|"omit")=>{
       const diagnostic=captureImage(item.pose,view,size,{id,mode});
       try{const ctx=diagnostic.getContext("2d");if(!ctx)throw Error("Layer readback unavailable");return ctx.getImageData(0,0,size.width,size.height).data;}
       finally{diagnostic.width=diagnostic.height=0;}
      };
      const masked=read("isolated"),raw=part.clip||part.occlusion?read("raw"):masked,omitted=read("omit");
      const evidence=summarizeLayerEvidence(item.name,id,raw,masked,rgba,omitted);
      result.layers.push(evidence);
      if(evidence.observation==="fully_masked"||evidence.observation==="no_detectable_effect"||evidence.observation==="no_raw_coverage")result.issues.push(item.name+" / "+id+": "+evidence.observation.replaceAll("_"," ")+"; confirm intended visibility");
     }catch{result.issues.push(item.name+" / "+id+": layer evidence unavailable");}
    }
    if(!metrics.visible)result.issues.push(item.name+": empty render");
    else if(metrics.edge)result.issues.push(item.name+": visible pixels touch frame edge");
    if(item.name!=="neutral"&&neutral>0&&metrics.visible<neutral*.25)result.issues.push(item.name+": large coverage loss");
   }finally{copy.width=copy.height=0;}
  }
 }catch{result.issues.push("Preview pixel review incomplete");}
 if(allowOrderFallback&&result.checked===plan.cases.length&&!result.issues.some(s=>s.includes("empty render"))){
  try{
   const size={width:384,height:384};
   const read=(pose:Record<string,number>,pair?:readonly [string,string])=>{
    const copy=captureImage(pose,view,size,undefined,pair);
    try{const ctx=copy.getContext("2d");if(!ctx)throw Error("Order readback unavailable");return ctx.getImageData(0,0,size.width,size.height).data;}
    finally{copy.width=copy.height=0;}
   };
   const fallback=planVisualOrderFallback(model,(ids,pose)=>previewPixelDifference(readNeutralBaseline(pose,neutralPixels,read),read(pose,ids)));
   if(fallback)result.orderFallback=fallback;
  }catch{result.issues.push("Generated order comparison incomplete");}
 }
 if(allowOrderFallback&&!result.orderFallback&&result.checked===plan.cases.length&&!result.issues.some(s=>s.includes("empty render")||s.includes("incomplete")||s.includes("unavailable"))){
  try{
   const size={width:384,height:384};
   const read=(pose:Record<string,number>,layer?:{id:string;mode:"isolated"},eyeMask?:{id:string;mode:"isolated"|"full"})=>{
    const copy=captureImage(pose,view,size,layer,undefined,eyeMask);
    try{const ctx=copy.getContext("2d");if(!ctx)throw Error("Mask readback unavailable");return ctx.getImageData(0,0,size.width,size.height).data;}
    finally{copy.width=copy.height=0;}
   };
   const fallback=planVisualMaskFallback(model,result,plan.cases,(id,iris,pose,affected)=>{
    const full=readNeutralBaseline(pose,neutralPixels,read),candidate=read(pose,undefined,{id,mode:"full"});
    if(!affected)return previewPixelDifference(full,candidate);
    return measureMaskFallback(read(pose,{id,mode:"isolated"}),read(pose,undefined,{id,mode:"isolated"}),read(pose,{id:iris,mode:"isolated"}),full,candidate);
   });
   if(fallback)result.maskFallback=fallback;
  }catch{result.issues.push("Generated eye mask comparison incomplete");}
 }
 if(allowOrderFallback&&!result.orderFallback&&!result.maskFallback&&result.checked===plan.cases.length&&!result.issues.some(s=>s.includes("empty render")||s.includes("incomplete")||s.includes("unavailable"))){
  try{
   const size={width:384,height:384};
   const read=(pose:Record<string,number>,layer?:{id:string;mode:"isolated"|"raw"|"omit"},updates?:readonly GazeBindingUpdate[])=>{
    const copy=captureImage(pose,view,size,layer,undefined,undefined,updates);
    try{const ctx=copy.getContext("2d");if(!ctx)throw Error("Gaze readback unavailable");return ctx.getImageData(0,0,size.width,size.height).data;}
    finally{copy.width=copy.height=0;}
   };
   const fallback=planVisualMotionFallback(model,result,plan.cases,(pose,layer,updates)=>!layer&&!updates?readNeutralBaseline(pose,neutralPixels,read):read(pose,layer,updates));
   if(fallback)result.motionFallback=fallback;
  }catch{result.issues.push("Generated gaze comparison incomplete");}
 }
 neutralPixels=undefined;
 // A pending repair will receive the same review on its accepted revision.
 // Otherwise sample the actual runtime, including its computed physics.
 if(!result.orderFallback&&!result.maskFallback&&!result.motionFallback&&result.checked===plan.cases.length){
  const at=performance.now(),transition:TransitionReview={state:"unavailable",frames:0,tracks:[],physicsOutputs:0,physicsActive:0,peak:0,geometryIssues:[],samples:[],elapsedMs:0};
  result.transition=transition;
  try{
   const sampled=sampleGeneratedTransition(model);
   if(!sampled)transition.state="not_applicable";
   else{
    const {samples,...metrics}=sampled;
    Object.assign(transition,metrics);
    const size={width:256,height:256};
    let previous:Uint8ClampedArray|undefined;
    for(const s of samples){
     const copy=captureImage(s.pose,view,size);
     try{
      const ctx=copy.getContext("2d");if(!ctx)throw Error("Motion readback unavailable");
      const rgba=ctx.getImageData(0,0,size.width,size.height).data,m=summarizePreviewPixels(rgba,size.width,size.height);
      transition.samples.push({frame:s.frame,seconds:s.seconds,...m,...(previous?{difference:previewPixelDifference(previous,rgba).changed}:{})});
      previous=rgba;
      if(!m.visible)result.issues.push("Motion frame "+s.frame+": empty render");
      else if(m.edge)result.issues.push("Motion frame "+s.frame+": visible pixels touch frame edge");
     }finally{copy.width=copy.height=0;}
    }
    transition.state="sampled";
    if(transition.geometryIssues.length)result.issues.push("Mixed motion geometry: "+transition.geometryIssues.join(", "));
    if(transition.physicsOutputs&&!transition.physicsActive)result.issues.push("Mixed motion: no sampled physics response; confirm driver coverage");
   }
  }catch{result.issues.push("Mixed motion review incomplete");}
  finally{transition.elapsedMs=Math.round(performance.now()-at);}
 }
 }catch{result.issues.push("Preview capture session incomplete");}
 finally{
  if(capture){
   try{capture.close();}catch{result.issues.push("Preview restore unavailable");}
   result.captureDraws=capture.draws;result.restoreDraws=capture.restores;
  }
 }
 result.elapsedMs=Math.round(performance.now()-started);
 return result;
}
export function markSbrPreview(revision: number) { readyRevision = revision; }
export function sbrIsPaused() { return paused; }
if (androidHost) {
  // One local comparison, retaining metadata only. The caller owns images.
  type Comparison={token:string;doc:NonNullable<typeof snapshotDoc>;revision:number;pose:Record<string,number>;view:ReturnType<typeof reviewView>;sha256:string};
  let comparison:Comparison|undefined,comparisonBusy=false;
  useEditorStore.subscribe((next,previous)=>{
    if(comparison&&(next.doc!==comparison.doc||next.revision>comparison.revision+1))comparison=undefined;
    if(next.doc===previous.doc)return;
    failedDraft=undefined;
    if(reviewRequiredDoc!==next.doc)reviewRequiredDoc=undefined;
    previewBytes=undefined;
    if(parentDoc!==next.doc)parentDoc=undefined;
    if(sourceDoc!==next.doc){sourceDoc=undefined;sourceToken=null;}
    if(snapshotDoc&&snapshotDoc!==next.doc)clearLegacySnapshot();
    if(splitBusy())clearSplit();
  });
  installLocalEditorCommands(()=>!paused&&!nativeImportBusy&&!snapshot&&!splitBusy(),rev=>rev===readyRevision);
  const capturePose=(input:unknown,enginePose=false,fixedView?:ReturnType<typeof reviewView>,captureSize?:{width:number;height:number}):number => {
      previewBytes=undefined;previewStatus="not_ready";
      const state=useEditorStore.getState(),active=player,canvas=previewCanvas;
      if(!active||!canvas||paused||nativeImportBusy||snapshot||splitBusy()||state.importing||state.capture||state.revision!==readyRevision||!state.doc.getModel().parts.length)return 0;
      previewStatus="invalid_pose";
      if(!input||typeof input!=="object"||Array.isArray(input))return 0;
      const pose=input as Record<string,unknown>,entries=Object.entries(pose);
      if(entries.length>(enginePose?LIMITS.parameters:32))return 0;
      const parameters=active.getParameters(),byId=new Map(parameters.map(p=>[p.id,p]));
      for(const [id,value] of entries){
        const p=byId.get(id);
        if(!p){previewStatus="unknown_parameter";return 0;}
        if(typeof value!=="number"||!Number.isFinite(value)){previewStatus="invalid_pose";return 0;}
        if(value<p.min||value>p.max){previewStatus="parameter_range";return 0;}
      }
      previewStatus="render";
      let copy:HTMLCanvasElement|undefined;
      try{
        let view=fixedView;
        if(!view){
          let frame=reviewViews.get(state.doc);
          if(!frame||frame.revision!==state.revision){frame={revision:state.revision,view:reviewView(state.doc.getModel())};reviewViews.set(state.doc,frame);}
          view=frame.view;
        }
        copy=captureReviewCanvas(active,canvas,pose as Record<string,number>,view,captureSize);
        const ctx=copy.getContext("2d");if(!ctx)return 0;
        const rgba=ctx.getImageData(0,0,copy.width,copy.height).data;
        if(!summarizePreviewPixels(rgba,copy.width,copy.height).visible){previewStatus="empty";return 0;}
        previewStatus="png";
        const url=copy.toDataURL("image/png"),prefix="data:image/png;base64,";
        if(!url.startsWith(prefix)||url.length>prefix.length+Math.ceil(2*1024*1024/3)*4)return 0;
        previewBytes=Uint8Array.from(atob(url.slice(prefix.length)),c=>c.charCodeAt(0));
        if(previewBytes.length>2*1024*1024){previewBytes=undefined;return 0;}
        previewStatus="ok";return previewBytes.length;
      }catch{previewBytes=undefined;return 0;}
      finally{if(copy)copy.width=copy.height=0;}
  };
  // Capture from the same actual player, with the baseline camera fixed.
  // Neither the live authored model nor its current pose is modified.
  const comparisonReady=(revision:number)=>{
    const s=useEditorStore.getState();
    if(!Number.isSafeInteger(revision)||s.revision!==revision||readyRevision!==revision||!player||!previewCanvas||paused||nativeImportBusy||snapshot||splitBusy()||s.importing||s.capture)throw Error("Comparison editor not ready");
    return s;
  };
  async function comparisonImage(pose:Record<string,number>,view:ReturnType<typeof reviewView>){
    const count=capturePose(pose,true,view,{width:768,height:768});
    const bytes=previewBytes;previewBytes=undefined;
    if(!bytes||count!==bytes.length||count<45||count>2*1024*1024)throw Error("Comparison PNG unavailable");
    const chunks:string[]=[];
    for(let i=0;i<bytes.length;i+=24576)chunks.push(btoa(String.fromCharCode(...bytes.subarray(i,i+24576))));
    const [width,height]=pngSize(bytes.slice(0,33).buffer);
    if(width!==768||height!==768)throw Error("Comparison capture dimensions changed");
    const sha256=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",bytes.slice().buffer)),b=>b.toString(16).padStart(2,"0")).join("");
    return {bytes:count,width,height,sha256,image:"data:image/png;base64,"+chunks.join("")};
  }
  const comparisonError=(error:unknown)=>({ok:false,localOnly:true,error:String(error).slice(0,240)});
  Object.assign(window, {
    sbrIkiComparisonBegin:async(input:unknown)=>{
      if(comparisonBusy||comparison)return comparisonError("Comparison already active");
      comparisonBusy=true;
      try{
        if(!input||typeof input!=="object"||Array.isArray(input)||Object.keys(input).sort().join(",")!=="pose,revision")throw Error("Invalid comparison request");
        const q=input as {revision:number;pose:Record<string,number>},s=comparisonReady(q.revision);
        const pose=structuredClone(q.pose),view=reviewView(s.doc.getModel());
        const image=await comparisonImage(pose,view),now=comparisonReady(q.revision);
        if(now.doc!==s.doc)throw Error("Comparison document changed during capture");
        comparison={token:crypto.randomUUID(),doc:s.doc,revision:q.revision,pose,view,sha256:image.sha256};
        return {ok:true,localOnly:true,token:comparison.token,revision:q.revision,pose,view,...image,visualReview:"required"};
      }catch(error){return comparisonError(error);}
      finally{comparisonBusy=false;}
    },
    sbrIkiComparisonFinish:async(input:unknown)=>{
      if(comparisonBusy)return comparisonError("Comparison busy");
      comparisonBusy=true;
      try{
        if(!input||typeof input!=="object"||Array.isArray(input)||Object.keys(input).sort().join(",")!=="revision,token")throw Error("Invalid comparison request");
        const q=input as {token:string;revision:number},base=comparison;
        if(!base||q.token!==base.token||q.revision!==base.revision+1)throw Error("Comparison requires exactly one subsequent revision");
        const s=comparisonReady(q.revision);
        if(s.doc!==base.doc)throw Error("Comparison document changed");
        const image=await comparisonImage(base.pose,base.view),now=comparisonReady(q.revision);
        if(comparison!==base||now.doc!==base.doc)throw Error("Comparison changed during capture");
        comparison=undefined;
        return {ok:true,localOnly:true,token:base.token,revision:q.revision,beforeRevision:base.revision,beforeSha256:base.sha256,pose:base.pose,view:base.view,...image,visualReview:"required"};
      }catch(error){return comparisonError(error);}
      finally{comparisonBusy=false;}
    },
    sbrIkiComparisonCancel:(token:unknown)=>{
      if(comparisonBusy||!comparison||token!==comparison.token)return false;
      comparison=undefined;return true;
    },
    sbrIkiPreviewBegin: (input:unknown)=>capturePose(input),
    sbrIkiPreviewStatus:()=>previewStatus,
    sbrIkiFramedPreviewBegin:(input:unknown)=>{
      previewBytes=undefined;previewStatus="invalid_view";
      if(!input||typeof input!=="object"||Array.isArray(input)||Object.keys(input).sort().join(",")!=="pose,view")return 0;
      const q=input as {pose:unknown;view:ReturnType<typeof reviewView>},v=q.view;
      if(!v||typeof v!=="object"||Array.isArray(v)||Object.keys(v).sort().join(",")!=="height,width,x,y"||[v.x,v.y,v.width,v.height].some(n=>typeof n!=="number"||!Number.isFinite(n)||Math.abs(n)>131072)||v.width<.01||v.height<.01)return 0;
      return capturePose(q.pose,false,v,{width:768,height:768});
    },
    sbrIkiMotionPreviewBegin: (input:unknown)=>{
      previewBytes=undefined;
      const state=useEditorStore.getState();
      if(!player||!previewCanvas||paused||nativeImportBusy||snapshot||splitBusy()||state.importing||state.capture||state.revision!==readyRevision)return null;
      if(!input||typeof input!=="object"||Array.isArray(input)||Object.keys(input).sort().join(",")!=="clip,frame,options")return null;
      const q=input as {clip:unknown;options:unknown;frame:unknown};
      if(typeof q.frame!=="number"||!Number.isSafeInteger(q.frame)||q.frame<0||q.frame>3900||new TextEncoder().encode(JSON.stringify(q)).length>7000)return null;
      try{
        const run=new MotionRuntimeSession(state.doc.getModel(),parseMotionDraft(q.clip),parseMotionRuntimeOptions(q.options),undefined,reviewMotionRandom());
        for(let i=0;i<=q.frame;i++){if(run.done)return null;run.step(1000/60);}
        const bytes=capturePose(run.pose(),true);
        if(!bytes)return null;
        return {bytes,frame:q.frame,elapsed_ms:Math.round(run.elapsed*1000),physics_outputs:run.outputs.size,physics_peak:run.peaks};
      }catch{previewBytes=undefined;return null;}
    },
    sbrIkiPreviewChunk: (offset:number,length:number)=>{
      if(!previewBytes||!Number.isSafeInteger(offset)||!Number.isSafeInteger(length)||offset<0||length<1||length>24576||offset+length>previewBytes.length)return null;
      return btoa(String.fromCharCode(...previewBytes.subarray(offset,offset+length)));
    },
    sbrIkiPreviewEnd:()=>{previewBytes=undefined;},
    // Host starts, checks status, requests one bounded chunk at a time.
    // No production save switches to this protocol until native staging is wired.
    sbrIkiSplitBegin:(mode:SplitMode="normal")=>{
      const state=useEditorStore.getState();
      if(!["normal","draft","recovery"].includes(mode)||paused||nativeImportBusy||snapshot||splitBusy()||state.importing||state.capture||(mode==="recovery"?!failedDraft:state.revision!==readyRevision))return false;
      splitError=null;splitPending=true;const epoch=++splitEpoch;
      void buildSplit(epoch,state,mode).catch(e=>{if(epoch===splitEpoch){splitError=String(e);splitPending=false;}});
      return true;
    },
    sbrIkiSplitStatus:()=>{
      if(splitPending)return {state:"pending"};
      const s=splitSnapshot;
      if(!s)return {state:splitError?"error":"idle",error:splitError};
      if(!sameSplit(s)){clearSplit();return {state:"error",error:"Split snapshot stale"};}
      return {state:"ready",token:s.token,descriptorBytes:s.descriptor.size,pages:s.entries,parent:s.parent,source:s.source,mode:s.mode,reviewRequired:s.reviewRequired};
    },
    sbrIkiSplitChunk:(token:string,index:number,offset:number,length:number)=>{
      const s=splitSnapshot;
      if(!s||s.token!==token||!sameSplit(s)||!Number.isSafeInteger(index)||index< -1||index>=s.pages.length||!Number.isSafeInteger(offset)||!Number.isSafeInteger(length)||offset<0||length<1||length>24576)return null;
      const blob=index===-1?s.descriptor:s.pages[index];
      if(offset+length>blob.size)return null;
      // evaluateJavascript cannot await a Promise. Host polls the one chunk result.
      if(splitChunkPending)return null;
      splitChunkResult=null;splitChunkPending=true;const epoch=splitEpoch;
      void blob.slice(offset,offset+length).arrayBuffer().then(bytes=>{
        if(epoch===splitEpoch&&splitSnapshot===s&&sameSplit(s))splitChunkResult={token,index,offset,data:btoa(String.fromCharCode(...new Uint8Array(bytes)))};
      }).catch(()=>{if(epoch===splitEpoch)splitError="Split chunk read failed";}).finally(()=>{if(epoch===splitEpoch)splitChunkPending=false;});
      return true;
    },
    sbrIkiSplitChunkResult:()=>splitChunkPending?{state:"pending"}:splitChunkResult?{state:"ready",...splitChunkResult}:{state:"error"},
    sbrIkiSplitMarkSaved:(token:string)=>{
      const s=splitSnapshot;if(!s||s.mode!=="normal"||s.token!==token||!sameSplit(s))return false;parentDoc=s.doc;return true;
    },
    sbrIkiSplitDraftStored:(token:string)=>{
      const s=splitSnapshot;
      if(!s||s.mode==="normal"||s.token!==token||!sameSplit(s))return false;
      if(s.mode==="recovery")failedDraft=undefined;
      clearSplit();return true;
    },
    sbrIkiSplitEnd:()=>{clearSplit();},
    sbrIkiExportBegin: () => {
      if(splitBusy())return 0;
      clearLegacySnapshot();
      const state = useEditorStore.getState();
      if (paused || nativeImportBusy || state.importing || state.revision !== readyRevision || state.capture || reviewRequiredDoc===state.doc) return 0;
      try {
        const raw = state.doc.serialize();
        validateSbrModel(raw, true);
        snapshot = new TextEncoder().encode(raw);snapshotDoc=state.doc;snapshotHasParent=parentDoc===state.doc;snapshotSourceToken=sourceDoc===state.doc?sourceToken:null;
        return snapshot.length;
      } catch (error) {
        state.setExportError(String(error));
        return 0;
      }
    },
    sbrIkiExportChunk: (offset: number, length: number) => {
      if (!snapshot || !Number.isSafeInteger(offset) || !Number.isSafeInteger(length) ||
          offset < 0 || length < 1 || length > 24576 || offset + length > snapshot.length) return null;
      return btoa(String.fromCharCode(...snapshot.subarray(offset, offset + length)));
    },
    sbrIkiExportHasParent:()=>!!snapshot&&snapshotHasParent,
    sbrIkiExportSourceToken:()=>snapshot?snapshotSourceToken:null,
    sbrIkiMarkSaved:()=>{if(snapshot&&snapshotDoc)parentDoc=snapshotDoc;},
    sbrIkiExportEnd:clearLegacySnapshot,
    sbrIkiOpenNativeModel:()=>{
      if(nativeImportBusy||snapshot||splitBusy()||useEditorStore.getState().importing)return false;
      importTrace=[];failedDraft=undefined;
      nativeImportBusy=true;layerImportResult={state:"pending"};
      const before=useEditorStore.getState();
      void(async()=>{
        try{
          const response=await fetch("./local-model",{cache:"no-store"});
          const raw=await readBoundedUtf8(response);
          const parsed=JSON.parse(raw);
          let model;const assets:LocalTextureAsset[]=[];
          if(parsed?.format==="sbr-texture-model/1"){
            const split=parseSplitDescriptor(parsed,parseIkiModelWithLocalTextures,new URLSearchParams(location.search).get("ramTier")==="high");
            const stopped=()=>{const now=useEditorStore.getState();return paused||now.doc!==before.doc||now.revision!==before.revision||now.importSeq!==before.importSeq||now.importing;};
            for(const entry of split.entries){
              const blob=await readSplitTexture(entry,stopped);
              if(stopped())throw Error("Document changed during split import");
              assets.push({sha256:entry.sha256,width:entry.width,height:entry.height,blob});
            }
            model=split.model;
          }else model=validateParsedNativeModel(parsed);
          adoptSbrModel(model,before,assets);
          parentDoc=useEditorStore.getState().doc;
          if(response.headers.get("X-SBR-Draft-Review")==="1")reviewRequiredDoc=parentDoc;
          layerImportResult={state:"committed"};
        }catch(e){const message=String(e).slice(0,512);layerImportResult={state:"rejected",error:message};useEditorStore.getState().setExportError(message);}
        finally{nativeImportBusy=false;}
      })();
      return true;
    },
    sbrIkiImportNativePsd: () => {
      if (paused || nativeImportBusy || snapshot || splitBusy() || useEditorStore.getState().importing) return false;
      nativeImportBusy=true;layerImportResult={state:"pending"};failedDraft=undefined;
      const before=useEditorStore.getState();
      importTrace=[];beginImportStage("IKI_LAYER_READ");
      void (async()=>{
        try {
          const response=await fetch("./local-layers",{cache:"no-store"}),token=response.headers.get("X-SBR-Source");
          const files=await readNativeLayers(response);
          const current=useEditorStore.getState();
          if (current.doc!==before.doc || current.revision!==before.revision || current.importSeq!==before.importSeq || current.importing || current.capture) throw Error("Document changed during import");
          const rawHints=response.headers.get("X-SBR-Arm-Hints");let hints:unknown;
          if(rawHints&&rawHints.length<=2048)try{hints=JSON.parse(rawHints);}catch{/* optional local evidence */}
          const allowRecovery=androidHost&&response.headers.get("X-SBR-Draft-Recovery")==="1"&&!!token&&/^[a-f0-9-]{36}$/.test(token);
          await current.importLayerSet(files,hints,beginImportStage,allowRecovery?doc=>{
            if(!paused&&token)failedDraft={doc,source:token};
          }:undefined);
          const after=useEditorStore.getState();
          if(after.generatorError)throw new Error(after.generatorError.replace(/^(?:Error: )+/,""));
          if(after.doc===before.doc)throw Error("Rig was not committed");
          if(token&&/^[a-f0-9-]{36}$/.test(token)){sourceDoc=after.doc;sourceToken=token;}
          finishImportStage(true);layerImportResult={state:"committed"};
        } catch(error) {
          finishImportStage(false);
          const full=String(error),message=full.slice(0,512);
          // Only the bundled quality report, complete or absent. Native code
          // independently sanitizes it before the existing local log writer.
          const qualityError=full.length<=8192&&full.startsWith("Error: Mesh quality gate: ")?full:undefined;
          layerImportResult={state:"rejected",error:message,...(qualityError?{qualityError}:{})};
          useEditorStore.getState().setGeneratorError(message);
        }
        finally { nativeImportBusy=false; }
      })();
      return true;
    },
    // A terminal receipt describes the current document, not just the file
    // fetched by the last attempt. Failed imports keep prior provenance.
    sbrIkiNativeImportStatus:()=>({...layerImportResult,trace:importTrace.map(row=>({...row})),source:sourceDoc===useEditorStore.getState().doc?sourceToken:null,...(layerImportResult.state==="rejected"&&failedDraft?{recoverySource:failedDraft.source}:{})}),
    sbrIkiPause: (value: boolean) => {
      if (paused === value) return;
      paused = value;
      if(paused)comparison=undefined;
      if (value) player?.stop(); else player?.start();
    },
  });
  window.addEventListener("pagehide", () => { comparison=undefined;previewBytes=undefined;failedDraft=undefined;reviewRequiredDoc=undefined;clearLegacySnapshot();clearSplit();paused = true; player?.stop(); });
}
