import {landParts} from "@ikijs/engine";
import {StandardParameter as P,type IkiModel} from "@ikijs/format";
/** Stable review framing over neutral, declared head corners, body and physics endpoints.
 * The full original model remains unchanged. A bounded or invalid sweep
 * deliberately falls back to the original canvas. */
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
 for(const id of new Set([...angles,P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ,P.Breath,P.MouthOpen,P.ArmLeft,P.ArmRight,P.ElbowLeft,P.ElbowRight,...outputs])){
  const p=byId.get(id);if(p){add({[id]:p.min});add({[id]:p.max});}
 }
 let corners:Record<string,number>[]=[{}];
 for(const id of angles){const p=byId.get(id)!;corners=corners.flatMap(v=>[{...v,[id]:p.min},{...v,[id]:p.max}]);}
 for(const pose of corners)add(pose);
 const vertices=model.parts.reduce((n,p)=>n+(p.mesh?.vertices.length??8)/2,0),grid=(model.deformers??[]).reduce((n,d)=>n+(d.kind==="warp"?d.grid.points.length/2:4),0);
 // Bound work rather than allocate all joint/physics Cartesian products.
 // Match the live runtime's existing load-time geometry sweep budget.
 if(poses.length>64||(vertices+grid)*poses.length>1_500_000)return fallback;
 let x0=Infinity,x1=-Infinity,y0=Infinity,y1=-Infinity;
 try{
  for(const pose of poses)for(const [,points] of landParts(model,pose,ids))for(let i=0;i<points.length;i+=2){
   const x=points[i],y=points[i+1];if(!Number.isFinite(x)||!Number.isFinite(y))return fallback;
   x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
  }
 }catch{return fallback;}
 const w=x1-x0,h=y1-y0;
 if(!(w>0&&h>0)||w>model.canvas.width*4||h>model.canvas.height*4)return fallback;
 return {x:(x0+x1)/2,y:(y0+y1)/2,width:w*1.4,height:h*1.4};
}
