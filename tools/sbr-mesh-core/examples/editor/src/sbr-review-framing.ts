import {landParts,projectView,type IkiView} from "@ikijs/engine";
import {StandardParameter as P,type IkiModel} from "@ikijs/format";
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
  for(const pose of poses.slice(0,budget))for(const [,points] of landParts(model,pose,ids))for(let i=0;i<points.length;i+=2){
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
export type PreviewQuality={revision:number;checked:number;cases:({name:string;regions:PreviewRegion[]}&PreviewPixelMetrics)[];issues:string[];layers:LayerPixelEvidence[]};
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
export function previewRegionBounds(model:IkiModel,pose:Record<string,number>,view:IkiView,width:number,height:number){
 const groups=[
  {name:"face",ids:["face"]},
  ...["L","R"].map(side=>({name:"eye_"+side,ids:["eye","iris","pupil","highlight","lash","lash_lower","lash_closed","lash_smile"].map(s=>s+"_"+side)})),
  {name:"mouth",ids:["mouth","mouth_open","mouth_inner","mouth_tongue","mouth_teeth","lip_lower","lip_upper"]},
  {name:"hair_front",ids:["hair_front"]},{name:"hair_back",ids:["hair_back"]},
  ...["L","R"].map(side=>({name:"hair_side_"+side,ids:["hair_side_"+side]}))
 ];
 const present=new Set(model.parts.map(p=>p.id)),ids=[...new Set(groups.flatMap(g=>g.ids).filter(id=>present.has(id)))];
 const landed=landParts(model,pose,ids),m=projectView(width,height,view);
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
    if(Math.abs(a-b)>=12||[0,1,2].some(k=>Math.abs(rgba[i+k]*a-baseline[i+k]*b)>=12*255))changed++;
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
  if(b>=16&&(Math.abs(c-d)>=12||[0,1,2].some(k=>Math.abs(full[i+k]*c-omitted[i+k]*d)>=12*255)))effectPixels++;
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
