import {landParts,prepareLandParts,projectView,type IkiView} from "@ikijs/engine";
import {StandardParameter as P,type IkiModel,type IkiPart,type IkiMotionClip} from "@ikijs/format";
/** Stable review framing over neutral, declared head corners, body and physics endpoints.
 * The full original model remains unchanged. A partial sweep includes the
 * original canvas; invalid geometry falls back to it. */
export function reviewView(model:IkiModel){
 const fallback={x:0,y:0,width:model.canvas.width,height:model.canvas.height};
 const ids=model.parts.map(p=>p.id),byId=new Map(model.parameters.filter(p=>p.min<p.max).map(p=>[p.id,p]));
 const angles=[P.AngleX,P.AngleY,P.AngleZ].filter(id=>byId.has(id));
 const poses:Record<string,number>[]=[{}],seen=new Set(["[]"]);
 const add=(pose:Record<string,number>)=>{
  const key=JSON.stringify(Object.entries(pose).sort(([a],[b])=>a.localeCompare(b)));
  if(!seen.has(key)){seen.add(key);poses.push(pose);}
 };
 const outputs=[...(model.physics??[]).map(r=>r.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))];
 const limbs=["L","R"].flatMap(side=>["SbrHip_"+side,"SbrKnee_"+side,"SbrAnkle_"+side,"SbrWrist_"+side,"ParamWrist"+side]);
 let corners:Record<string,number>[]=[{}];
 for(const id of angles){const p=byId.get(id)!;corners=corners.flatMap(v=>[{...v,[id]:p.min},{...v,[id]:p.max}]);}
 for(const pose of corners)add(pose);
 for(const id of new Set([...angles,P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ,P.Breath,P.MouthOpen,P.ArmLeft,P.ArmRight,P.ElbowLeft,P.ElbowRight,...limbs,"SbrBodyBalance"])){
  const p=byId.get(id);if(p){add({[id]:p.min});add({[id]:p.max});}
 }
 // Include coordinated limb endpoints. Separate hand/leg parameters are
 // authored by the existing Iki importer, not inferred from texture names.
 for(const side of ["L","R"]){
  const chain=[side==="L"?P.ArmLeft:P.ArmRight,side==="L"?P.ElbowLeft:P.ElbowRight,"SbrWrist_"+side,"ParamWrist"+side,"SbrHip_"+side,"SbrKnee_"+side,"SbrAnkle_"+side];
  for(const end of ["min","max"] as const){
   const pose:Record<string,number>={};
   for(const id of chain){const p=byId.get(id);if(p)pose[id]=p[end];}
   add(pose);
  }
 }
 for(const id of new Set(outputs)){const p=byId.get(id);if(p){add({[id]:p.min});add({[id]:p.max});}}
 const vertices=model.parts.reduce((n,p)=>n+(p.mesh?.vertices.length??8)/2,0),grid=(model.deformers??[]).reduce((n,d)=>n+(d.kind==="warp"?d.grid.points.length/2:4),0);
 // Keep the existing work ceiling. When a complex model exceeds it,
 // retain the original canvas as well as the sampled landed geometry.
 const budget=Math.min(64,Math.floor(1_500_000/Math.max(1,vertices+grid)));
 if(budget<1)return fallback;
 const partial=poses.length>budget;
 let x0=partial?-model.canvas.width/2:Infinity,x1=partial?model.canvas.width/2:-Infinity;
 let y0=partial?-model.canvas.height/2:Infinity,y1=partial?model.canvas.height/2:-Infinity;
 try{
  const land=prepareLandParts(model,ids);
  for(const pose of poses.slice(0,budget))for(const [,points] of land(pose))for(let i=0;i<points.length;i+=2){
   const x=points[i],y=points[i+1];if(!Number.isFinite(x)||!Number.isFinite(y))return fallback;
   x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
  }
 }catch{return fallback;}
 const w=x1-x0,h=y1-y0;
 if(!(w>0&&h>0)||w>model.canvas.width*4||h>model.canvas.height*4)return fallback;
 return {x:(x0+x1)/2,y:(y0+y1)/2,width:w*1.4,height:h*1.4};
}

/** Observed alpha only. Geometry or coverage cannot certify anatomy,
 * natural expression, source color fidelity, or a correct draw order. */
export type PreviewPixelMetrics={visible:number;edge:number};
export type PreviewRegion={name:string;bounds:PixelRect;pixels:number;visible:number;solid:number;changed?:number;comparisonPixels?:number;clipped:boolean};
type PixelRect={x0:number;y0:number;x1:number;y1:number};
export type LayerPixelEvidence={pose:string;id:string;rawPixels:number;maskedPixels:number;maskReducedPixels:number;effectPixels:number;resolution:"sampled"|"small";observation:"no_raw_coverage"|"fully_masked"|"no_detectable_effect"|"partial_mask"|"detectable_effect"|"insufficient_resolution"};
export type VisualOrderFallback={ids:[string,string];switchPose:Record<string,number>;switchDifference:number;matchedPoses:number;applied?:boolean};
export type VisualMaskFallback={id:string;mask:string;pose:string;gained:number;changed:number;matchedPoses:number;applied?:boolean};
export type PreviewQuality={revision:number;checked:number;cases:({name:string;regions:PreviewRegion[]}&PreviewPixelMetrics)[];issues:string[];layers:LayerPixelEvidence[];orderFallback?:VisualOrderFallback;maskFallback?:VisualMaskFallback;motionFallback?:VisualMotionFallback;transition?:TransitionReview;elapsedMs?:number;captureDraws?:number;restoreDraws?:number};
export function summarizePreviewPixels(rgba:ArrayLike<number>,width:number,height:number):PreviewPixelMetrics{
 if(!Number.isSafeInteger(width)||!Number.isSafeInteger(height)||width<1||height<1||width>1024||height>1024||rgba.length!==width*height*4)throw Error("Invalid preview pixels");
 let visible=0,edge=0;
 for(let y=0;y<height;y++)for(let x=0;x<width;x++){
  if(rgba[(y*width+x)*4+3]===0)continue;
  visible++;
  if(x===0||x===width-1||y===0||y===height-1)edge++;
 }
 return {visible,edge};
}

// Map actual landed geometry through the renderer's own camera projection.
// Regions describe the composited pixels in a projected bounding rectangle,
// NOT per-layer visibility: other parts can legitimately cover this area.
function regionSelection(model:IkiModel){
 const groups=[
  {name:"face",ids:["face"]},
  ...["L","R"].map(side=>({name:"eye_"+side,ids:["eye","iris","pupil","highlight","lash","lash_lower","lash_closed","lash_smile"].map(s=>s+"_"+side)})),
  {name:"mouth",ids:["mouth","mouth_open","mouth_inner","mouth_tongue","mouth_teeth","lip_lower","lip_upper"]},
  {name:"hair_front",ids:["hair_front"]},{name:"hair_back",ids:["hair_back"]},
  ...["L","R"].map(side=>({name:"hair_side_"+side,ids:["hair_side_"+side]}))
 ];
 const present=new Set(model.parts.map(p=>p.id)),ids=[...new Set(groups.flatMap(g=>g.ids).filter(id=>present.has(id)))];
 return {groups,ids};
}
function projectRegions(groups:ReturnType<typeof regionSelection>["groups"],landed:Map<string,Float32Array>,view:IkiView,width:number,height:number){
 const m=projectView(width,height,view);
 const out:{name:string;bounds:PixelRect}[]=[];
 for(const group of groups){
  let x0=Infinity,y0=Infinity,x1=-Infinity,y1=-Infinity;
  for(const id of group.ids){
   const v=landed.get(id);if(!v)continue;
   for(let i=0;i<v.length;i+=2){
    const x=(1+m[0]*v[i]+m[2]*v[i+1]+m[4])*width/2;
    const y=(1-m[1]*v[i]-m[3]*v[i+1]-m[5])*height/2;
    if(!Number.isFinite(x)||!Number.isFinite(y))throw Error("Invalid projected review region");
    x0=Math.min(x0,x);y0=Math.min(y0,y);x1=Math.max(x1,x);y1=Math.max(y1,y);
   }
  }
  if(x1>x0&&y1>y0)out.push({name:group.name,bounds:{x0:Math.floor(x0),y0:Math.floor(y0),x1:Math.ceil(x1),y1:Math.ceil(y1)}});
 }
 return out;
}
export function previewRegionBounds(model:IkiModel,pose:Record<string,number>,view:IkiView,width:number,height:number){
 const {groups,ids}=regionSelection(model);
 return projectRegions(groups,landParts(model,pose,ids),view,width,height);
}
/** Same region projection, prepared only for a single immutable review. */
export function preparePreviewRegionBounds(model:IkiModel){
 const {groups,ids}=regionSelection(model),land=prepareLandParts(model,ids);
 return (pose:Record<string,number>,view:IkiView,width:number,height:number)=>projectRegions(groups,land(pose),view,width,height);
}
// Compare the same alpha-weighted RGB values as the original pixel oracle,
 // with no per-pixel array/callback and no repeated channel multiplication.
function pixelDelta(a:ArrayLike<number>,b:ArrayLike<number>,i:number,x:number,y:number){
 const ar=a[i]*x,br=b[i]*y,ag=a[i+1]*x,bg=b[i+1]*y,ab=a[i+2]*x,bb=b[i+2]*y;
 const exact=x!==y||ar!==br||ag!==bg||ab!==bb;
 const changed=Math.abs(x-y)>=12||Math.abs(ar-br)>=12*255||Math.abs(ag-bg)>=12*255||Math.abs(ab-bb)>=12*255;
 return (exact?1:0)|(changed?2:0);
}
/** Reuse only the full, unmodified neutral composite already read in the
 * same synchronous review, at its identical view and size. Diagnostic
 * candidates and nonempty poses must always be rendered independently. */
export function readNeutralBaseline(pose:Record<string,number>,neutral:Uint8ClampedArray|undefined,read:(pose:Record<string,number>)=>Uint8ClampedArray){
 return neutral&&Object.keys(pose).length===0?neutral:read(pose);
}
export function summarizePreviewRegion(rgba:ArrayLike<number>,width:number,height:number,name:string,bounds:PixelRect,baseline?:ArrayLike<number>,baselineBounds?:PixelRect):PreviewRegion{
 if(!Number.isSafeInteger(width)||!Number.isSafeInteger(height)||width<1||height<1||width>1024||height>1024||rgba.length!==width*height*4||baseline&&baseline.length!==rgba.length)throw Error("Invalid region pixels");
 const valid=(b:PixelRect)=>[b.x0,b.y0,b.x1,b.y1].every(Number.isSafeInteger)&&b.x1>b.x0&&b.y1>b.y0;
 if(!valid(bounds)||baselineBounds&&!valid(baselineBounds))throw Error("Invalid review bounds");
 const clampX=(x:number)=>Math.max(0,Math.min(width,x)),clampY=(y:number)=>Math.max(0,Math.min(height,y));
 const {x0,y0,x1,y1}=bounds;
 const clipped=x0<0||y0<0||x1>width||y1>height;
 const row:PreviewRegion={name,bounds,pixels:0,visible:0,solid:0,clipped};
 for(let y=clampY(y0);y<clampY(y1);y++)for(let x=clampX(x0);x<clampX(x1);x++){
  const alpha=rgba[(y*width+x)*4+3];row.pixels++;if(alpha>0)row.visible++;if(alpha>=128)row.solid++;
 }
 if(baseline&&baselineBounds){
  // Compare the union of the neutral and current ROI in the same view.
  // Alpha-weighted color avoids counting undefined RGB in transparent pixels.
  let changed=0,comparisonPixels=0;
  for(let y=clampY(Math.min(y0,baselineBounds.y0));y<clampY(Math.max(y1,baselineBounds.y1));y++)
   for(let x=clampX(Math.min(x0,baselineBounds.x0));x<clampX(Math.max(x1,baselineBounds.x1));x++){
    const i=(y*width+x)*4,a=rgba[i+3],b=baseline[i+3];
    if(!a&&!b)continue;
    comparisonPixels++;
    if(pixelDelta(rgba,baseline,i,a,b)&2)changed++;
   }
  row.changed=changed;row.comparisonPixels=comparisonPixels;
 }
 return row;
}
// Only isolated existing expression cases; head or body movement would
// make an image-space change ambiguous. No new pose or render is needed.
export function expressionRegionComparison(caseName:string,region:string){
 return (caseName==="blink"&&/^eye_[LR]$/.test(region))||((caseName==="mouth_open"||caseName==="smile")&&region==="mouth");
}

// Compare actual diagnostic renders, not mesh overlap. Omission preserves
// mask dependencies. A zero composited difference can also mean matching
// colors, not only concealment. Do not claim a physical occluder identity.
export function summarizeLayerEvidence(pose:string,id:string,raw:ArrayLike<number>,masked:ArrayLike<number>,full:ArrayLike<number>,omitted:ArrayLike<number>):LayerPixelEvidence{
 if(raw.length<4||raw.length%4||raw.length>1024*1024*4||[masked,full,omitted].some(a=>a.length!==raw.length))throw Error("Invalid layer evidence");
 let rawPixels=0,maskedPixels=0,maskReducedPixels=0,effectPixels=0;
 for(let i=0;i<raw.length;i+=4){
  const a=raw[i+3],b=masked[i+3];
  if(a>=16)rawPixels++;
  if(b>=16)maskedPixels++;
  if(a>=16&&a-b>=16)maskReducedPixels++;
  // Ignore transparent RGB. Only consider the actual masked footprint.
  const c=full[i+3],d=omitted[i+3];
  if(b>=16&&(pixelDelta(full,omitted,i,c,d)&2))effectPixels++;
 }
 const resolution=rawPixels>=16?"sampled":"small";
 const observation=rawPixels===0?"no_raw_coverage":resolution==="small"?"insufficient_resolution":maskedPixels===0?"fully_masked":effectPixels===0?"no_detectable_effect":maskReducedPixels>0?"partial_mask":"detectable_effect";
 return {pose,id,rawPixels,maskedPixels,maskReducedPixels,effectPixels,resolution,observation};
}
export function layerEvidenceTargets(model:IkiModel,pose:string){
 const byId=new Map(model.parts.filter(p=>!p.blendMode||p.blendMode==="normal").map(p=>[p.id,p]));
 const eye=(side:string)=>["pupil_"+side,"iris_"+side].find(id=>byId.has(id));
 if(pose==="neutral")return [eye("L"),eye("R"),"hair_front","hair_back"].filter((id):id is string=>!!id&&byId.has(id));
 if(pose==="yaw_left"||pose==="yaw_right"){
  const id=eye(pose==="yaw_left"?"L":"R");return id?[id]:[];
 }
 return [];
}

// A visual discontinuity is measured by comparing two painter orders at
// EXACTLY the same pose. Never compare adjacent motion frames to infer it.
export function previewPixelDifference(a:ArrayLike<number>,b:ArrayLike<number>){
 if(a.length!==b.length||a.length<4||a.length%4||a.length>1024*1024*4)throw Error("Invalid order comparison pixels");
 let changed=0,exact=0;
 for(let i=0;i<a.length;i+=4){
  const x=a[i+3],y=b[i+3];
  if(!x&&!y)continue;
  const delta=pixelDelta(a,b,i,x,y);
  if(delta&1)exact++;
  if(delta&2)changed++;
 }
 return {changed,exact};
}
/** Only the exact original bilateral generator track shape is eligible.
 * A fallback is considered for one pair per creation, when its early
 * switch visibly changes pixels yet neutral and full-turn sampled views
 * are pixel-identical with static order. No mask or geometry mutation. */
export function planVisualOrderFallback(model:IkiModel,compare:(ids:[string,string],pose:Record<string,number>)=>{changed:number;exact:number}):VisualOrderFallback|undefined{
 const yaw=model.parameters.find(p=>p.id===P.AngleX),pitch=model.parameters.find(p=>p.id===P.AngleY);
 if(!yaw||yaw.default!==0||yaw.min>=0||yaw.max<=0)return undefined;
 const parts=[...model.parts].sort((a,b)=>a.order-b.order);
 const safe=(p:IkiModel["parts"][number])=>!p.clip&&!p.occlusion&&(!p.blendMode||p.blendMode==="normal")&&!parts.some(q=>q.clip?.masks.includes(p.id)||q.occlusion?.by.includes(p.id));
 for(let i=0;i+1<parts.length;i++){
  const a=parts[i],b=parts[i+1],x=a.orderTrack,y=b.orderTrack,gap=b.order-a.order;
  if(!x||!y||gap<=0||parts[i-1]?.order===a.order||parts[i+2]?.order===b.order||!safe(a)||!safe(b)||
     a.id.slice(0,-2)!==b.id.slice(0,-2)||!/_L$/.test(a.id)&&!/_R$/.test(a.id)||!/_L$/.test(b.id)&&!/_R$/.test(b.id)||a.id.slice(-2)===b.id.slice(-2)||
     !/^(hair_side_|extra_(?:ear|head)_)/.test(a.id)||x.parameter!==yaw.id||y.parameter!==yaw.id)continue;
  const end=[yaw.min,yaw.max].find(v=>{
   const expected=(offset:number)=>[{value:yaw.min,offset:v<0?offset:0},{value:v/8,offset},{value:0,offset:0},{value:yaw.max,offset:v>0?offset:0}].sort((p,q)=>p.value-q.value);
   const matches=(track:typeof x,offset:number)=>track.stops.length===4&&track.stops.every((s,j)=>s.value===expected(offset)[j].value&&s.offset===expected(offset)[j].offset);
   return matches(x,gap)&&matches(y,-gap);
  });
  if(end===undefined)continue;
  const ids:[string,string]=[a.id,b.id];
  // The generator's crossing lies halfway from zero to end/8. Probe just
  // after it, including pitch extremes (if present). Static order is the
  // conservative fallback only when the intended full-turn effect is absent.
  const at=end/16+end/1024;
  const poses:Record<string,number>[]=[{[yaw.id]:at}];
  if(pitch&&pitch.min<pitch.max)for(const v of [pitch.min,pitch.max])if(v!==pitch.default)poses.push({[yaw.id]:at,[pitch.id]:v});
  let switchPose:Record<string,number>|undefined,switchDifference=0;
  for(const pose of poses){const d=compare(ids,pose);if(d.changed>=8){switchPose=pose;switchDifference=d.changed;break;}}
  if(!switchPose)return undefined;
  // The early discontinuity is not enough evidence to remove a useful
  // depth switch later in the turn. Protect intermediate yaw and mixed
  // pitch anchors after the generated switch has completed.
  const anchors:Record<string,number>[]=[{}, {[yaw.id]:end},{[yaw.id]:end===yaw.max?yaw.min:yaw.max},{[yaw.id]:end/4},{[yaw.id]:end/2}];
  if(pitch&&pitch.min<pitch.max)for(const v of [pitch.min,pitch.max])if(v!==pitch.default){
   anchors.push({[yaw.id]:end,[pitch.id]:v},{[yaw.id]:end/2,[pitch.id]:v});
  }
  for(const pose of anchors)if(compare(ids,pose).exact!==0)return undefined;
  return {ids,switchPose,switchDifference,matchedPoses:anchors.length};
 }
 return undefined;
}

// A restored pupil must lie in the visible (possibly antialiased) iris
// AND the candidate's real eye-white stencil. Never reveal unsupported art.
export function measureMaskFallback(before:ArrayLike<number>,after:ArrayLike<number>,iris:ArrayLike<number>,full:ArrayLike<number>,candidate:ArrayLike<number>){
 if(before.length<4||before.length%4||before.length>1024*1024*4||[after,iris,full,candidate].some(a=>a.length!==before.length))throw Error("Invalid mask comparison pixels");
 let gained=0,outside=0,lost=0,changed=0,unrelated=0,alphaChanged=0;
 for(let i=0;i<before.length;i+=4){
  const a=before[i+3],b=after[i+3],x=full[i+3],y=candidate[i+3];
  if(b>=16&&a<16)gained++;
  if(b>0&&b>a&&iris[i+3]===0)outside++;
  if(b<a)lost++;
  if(x!==y)alphaChanged++;
  const delta=pixelDelta(full,candidate,i,x,y);
  if(delta&2)changed++;
  if((delta&1)&&b<=a)unrelated++;
 }
 return {gained,outside,lost,changed,unrelated,alphaChanged};
}
export function planVisualMaskFallback(model:IkiModel,report:Pick<PreviewQuality,"layers">,poses:readonly {name:string;pose:Record<string,number>}[],compare:(id:string,iris:string,pose:Record<string,number>,affected:boolean)=>ReturnType<typeof measureMaskFallback>|{exact:number}):VisualMaskFallback|undefined{
 const byId=new Map(model.parts.map(p=>[p.id,p]));
 const normal=(p:IkiModel["parts"][number])=>!p.blendMode||p.blendMode==="normal";
 // One trial only; other/ambiguous visibility problems stay diagnostics.
 for(const evidence of report.layers){
  const side=/^pupil_([LR])$/.exec(evidence.id)?.[1];
  if(!side||!["yaw_left","yaw_right"].includes(evidence.pose)||evidence.observation!=="fully_masked"||evidence.rawPixels<16)continue;
  const target=byId.get(evidence.id),iris=byId.get("iris_"+side),eye=byId.get("eye_"+side);
  if(!target||!iris||!eye||!target.mesh||!iris.mesh||!eye.mesh||![target,iris,eye].every(normal)||
     target.clip?.nested!==true||target.clip.masks.length!==1||target.clip.masks[0]!==iris.id||
     iris.clip?.nested||iris.clip?.masks.length!==1||iris.clip.masks[0]!==eye.id||
     target.occlusion||iris.occlusion||eye.clip||eye.occlusion||model.parts.some(p=>p.clip?.masks.includes(target.id)||p.occlusion?.by.includes(target.id)))continue;
  const neutral=report.layers.find(r=>r.pose==="neutral"&&r.id===target.id);
  if(!neutral||neutral.maskedPixels<16||neutral.effectPixels<8)continue;
  const selected=poses.find(p=>p.name===evidence.pose);
  if(!selected||!poses.some(p=>p.name==="neutral")||!poses.some(p=>p.name==="blink"))continue;
  const d=compare(target.id,iris.id,selected.pose,true);
  if(!("gained" in d)||d.gained<16||d.changed<8||d.outside||d.lost||d.unrelated||d.alphaChanged)return undefined;
  let matchedPoses=0;
  for(const item of poses){
   if(item===selected)continue;
   const anchor=compare(target.id,iris.id,item.pose,false);
   if(!("exact" in anchor)||anchor.exact!==0)return undefined;
   matchedPoses++;
  }
  return {id:target.id,mask:eye.id,pose:evidence.pose,gained:d.gained,changed:d.changed,matchedPoses};
 }
 return undefined;
}

export type GazeBindingUpdate={id:string;bindings:NonNullable<IkiPart["bindings"]>};
export type VisualMotionFallback={id:string;updates:GazeBindingUpdate[];pose:Record<string,number>;strength:number;gained:number;changed:number;matchedPoses:number;applied?:boolean};
type GazeRead=(pose:Record<string,number>,layer?:{id:string;mode:"isolated"|"raw"|"omit"},updates?:readonly GazeBindingUpdate[])=>ArrayLike<number>;
export function gazeCompositeEvidence(before:ArrayLike<number>,after:ArrayLike<number>,eye:ArrayLike<number>){
 if(before.length<4||before.length%4||before.length>1024*1024*4||after.length!==before.length||eye.length!==before.length)throw Error("Invalid gaze evidence");
 let changed=0,outside=0,alphaChanged=0;
 for(let i=0;i<before.length;i+=4){
  const a=before[i+3],b=after[i+3];
  if(a!==b)alphaChanged++;
  const delta=pixelDelta(before,after,i,a,b);
  if(delta&1){
   if(!eye[i+3])outside++;
   if(delta&2)changed++;
  }
 }
 return {changed,outside,alphaChanged};
}
function gazeAlphaCount(pixels:ArrayLike<number>){let count=0;for(let i=3;i<pixels.length;i+=4)if(pixels[i]>=16)count++;return count;}
export function planVisualMotionFallback(model:IkiModel,report:Pick<PreviewQuality,"layers">,poses:readonly {name:string;pose:Record<string,number>}[],read:GazeRead):VisualMotionFallback|undefined{
 const driver=model.parameters.find(p=>p.id===P.EyeballX);
 if(!driver||driver.min!==-1||driver.max!==1||driver.default!==0||!poses.some(p=>p.name==="neutral")||!poses.some(p=>p.name==="blink"))return undefined;
 const byId=new Map(model.parts.map(p=>[p.id,p]));
 for(const side of ["L","R"]){
  const white=byId.get("eye_"+side),iris=byId.get("iris_"+side);
  const group=["iris","pupil","highlight"].map(r=>byId.get(r+"_"+side)).filter((p):p is IkiPart=>!!p);
  const ids=new Set(group.map(p=>p.id)),target=group.find(p=>p.id.startsWith("pupil_"))??iris;
  if(!white?.mesh||!iris?.mesh||!target||white.clip||white.occlusion||
    group.some(p=>!p.mesh||p.occlusion||p.blendMode&&p.blendMode!=="normal"||p.deformer!==iris.deformer||
      !p.clip||p.clip.masks.length!==1||!(p.clip.masks[0]===white.id&&!p.clip.nested||p.id!==iris.id&&p.clip.masks[0]===iris.id&&p.clip.nested===true)||
      !p.bindings||p.bindings.filter(b=>b.parameter===driver.id).length!==1||
      !p.bindings.some(b=>b.parameter===driver.id&&b.channel==="translateX"&&b.from===-b.to&&b.to>=0))||
    model.parts.some(p=>!ids.has(p.id)&&(p.clip?.masks.some(id=>ids.has(id))||p.occlusion?.by.some(id=>ids.has(id)))))continue;
  const neutral=report.layers.find(r=>r.pose==="neutral"&&r.id===target.id);
  if(!neutral||neutral.maskedPixels<16||neutral.effectPixels<8)continue;
  for(const end of [-1,1]){
   const pose={[driver.id]:end},layer={id:target.id,mode:"isolated" as const};
   if(gazeAlphaCount(read(pose,layer))!==0||gazeAlphaCount(read(pose,{id:target.id,mode:"raw"}))<16)continue;
   const full=read(pose),whitePixels=read(pose,{id:white.id,mode:"isolated"});
   if(gazeAlphaCount(whitePixels)<16)continue;
   for(const strength of [.75,.5]){
    const updates=group.map(p=>({id:p.id,bindings:p.bindings!.map(b=>b.parameter===driver.id?{...b,from:b.from*strength,to:b.to*strength}:b)}));
    const gained=gazeAlphaCount(read(pose,layer,updates));
    if(gained<16)continue;
    const candidate=read(pose,undefined,updates),d=gazeCompositeEvidence(full,candidate,whitePixels);
    if(d.changed<8||d.outside||d.alphaChanged||previewPixelDifference(candidate,read(pose,{id:target.id,mode:"omit"},updates)).changed<8)continue;
    let matchedPoses=0,ok=true;
    const anchors=new Map<string,{pose:Record<string,number>;closed:boolean}>();
    const add=(pose:Record<string,number>,closed=false)=>{
     const key=JSON.stringify(Object.entries(pose).sort(([a],[b])=>a.localeCompare(b)));
     const old=anchors.get(key);
     anchors.set(key,{pose,closed:closed||!!old?.closed});
    };
    for(const p of poses)add(p.pose);
    add({[driver.id]:-end});
    // Protect both intermediate gaze directions, and the existing blink
    // and yaw poses with active gaze. This runs only after a measured
    // failing endpoint and a candidate recovery, not on ordinary frames.
    for(const value of [-.5,.5])add({[driver.id]:value});
    for(const item of poses.filter(p=>["blink","yaw_left","yaw_right"].includes(p.name))){
     for(const value of [-1,1])add({...item.pose,[driver.id]:value},item.name==="blink");
    }
    for(const {pose:anchor,closed} of anchors.values()){
     if(!anchor[driver.id]){
      if(previewPixelDifference(read(anchor),read(anchor,undefined,updates)).exact){ok=false;break;}
     }else{
      const old=gazeAlphaCount(read(anchor,layer)),next=gazeAlphaCount(read(anchor,layer,updates));
      const diff=gazeCompositeEvidence(read(anchor),read(anchor,undefined,updates),read(anchor,{id:white.id,mode:"isolated"}));
      // A closed lid must not start revealing art that was previously
      // completely masked. Other gaze poses must not lose coverage.
      if(diff.outside||diff.alphaChanged||next<old||(closed&&old===0&&next>0)){ok=false;break;}
     }
     matchedPoses++;
    }
    if(ok)return {id:target.id,updates,pose,strength,gained,changed:d.changed,matchedPoses};
   }
   return undefined;
  }
 }
 return undefined;
}

export type TransitionSample={frame:number;seconds:number;pose:Record<string,number>};
export type TransitionReview={state:"sampled"|"unavailable"|"not_applicable";frames:number;tracks:string[];physicsOutputs:number;physicsActive:number;peak:number;geometryIssues:string[];samples:({frame:number;seconds:number;difference?:number}&PreviewPixelMetrics)[];elapsedMs:number};
/** One temporary clip using only declared non-physics controls.
 * Signed fractions are relative to the actual neutral and endpoint ranges.
 * The opposite turn, asynchronous blink and mouth opening deliberately
 * overlap. Existing runtime drives physics; never key its outputs. */
export function generatedTransitionClip(model:IkiModel):IkiMotionClip|undefined{
 const owned=new Set([...(model.physics??[]).map(p=>p.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))]);
 const patterns:[string,number[]][]=[
  [P.AngleX,[0,.8,.4,-.8,0]],[P.AngleY,[0,.45,-.4,.3,0]],[P.AngleZ,[0,-.3,.3,-.3,0]],
  ["ParamEyeLOpen",[0,0,-1,0,0]],["ParamEyeROpen",[0,0,-1,0,0]],
  [P.EyeballX,[0,-.6,.6,-.5,0]],[P.EyeballY,[0,.35,-.35,.25,0]],
  [P.MouthOpen,[0,.7,.25,.85,0]],[P.MouthForm,[0,.45,-.35,.5,0]],
  [P.BodyAngleX,[0,-.5,.25,.5,0]],[P.BodyAngleY,[0,.3,-.3,.3,0]],[P.BodyAngleZ,[0,.3,-.3,.3,0]]
 ];
 const byId=new Map(model.parameters.map(p=>[p.id,p])),times=[0,.4,.8,1.2,2];
 const curves:IkiMotionClip["curves"]=[];
 for(const [id,pattern] of patterns){
  const p=byId.get(id);
  if(!p||owned.has(id)||!(p.min<p.max))continue;
  const rest=Math.max(p.min,Math.min(p.max,p.default));
  // The old clip closed both eyes at .8 s and took .4 s to close
  // each lid. Exercise distinct, short closures during the mouth and
  // head motion, not merely different depths at the same instant.
  const trackTimes=id==="ParamEyeLOpen"?[0,.6,.7,.85,2]:
   id==="ParamEyeROpen"?[0,.7,.8,.9,2]:times;
  const keys=trackTimes.map((t,i):[number,number]=>[t,rest+pattern[i]*(pattern[i]<0?rest-p.min:p.max-rest)]);
  if(keys.every(k=>k[1]===rest))continue;
  curves.push({parameter:id,interpolation:"linear",keys});
 }
 return curves.length?{description:"Generated mixed motion review",duration:2,fadeIn:0,fadeOut:.2,curves}:undefined;
}
export const generatedTransitionFrames=[0,24,48,72,96,120,144,168] as const;
const blinkFrames=[36,39,42,45,51,54,60] as const;
/** A bounded event-focused review. Do not pay for blink captures on a
 * model without a movable eyelid track. Same 60 Hz runtime and 256px
 * renderer; all samples are shared by visual and geometry review. */
export function transitionReviewFrames(clip:IkiMotionClip):number[]{
 const eyes=clip.curves.some(c=>c.parameter==="ParamEyeLOpen"||c.parameter==="ParamEyeROpen");
 return eyes?[...generatedTransitionFrames,...blinkFrames].sort((a,b)=>a-b):[...generatedTransitionFrames];
}
