import {landParts} from "@ikijs/engine";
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
export type PreviewQuality={revision:number;checked:number;cases:({name:string}&PreviewPixelMetrics)[];issues:string[]};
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
