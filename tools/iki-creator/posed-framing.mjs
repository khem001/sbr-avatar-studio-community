import {landParts} from "@ikijs/engine";
import {StandardParameter as P} from "@ikijs/format";
import {measureFraming} from "./avatar-framing.mjs";
const union=(a,b)=>!a?b:{x0:Math.min(a.x0,b.x0),x1:Math.max(a.x1,b.x1),y0:Math.min(a.y0,b.y0),y1:Math.max(a.y1,b.y1)};
const good=b=>b&&[b.x0,b.x1,b.y0,b.y1].every(Number.isFinite)&&b.x1>b.x0&&b.y1>b.y0;
function bounds(points){
 let x0=Infinity,x1=-Infinity,y0=Infinity,y1=-Infinity;
 for(let j=0;j<points.length;j+=2){const x=points[j],y=points[j+1];if(!Number.isFinite(x)||!Number.isFinite(y))throw Error("Nonfinite posed geometry");x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);}
 return {x0,x1,y0,y1};
}
export function framingPoses(model){
 const map=new Map(model.parameters.filter(p=>p.max>p.min).map(p=>[p.id,p])),poses=[{}],seen=new Set(["[]"]);
 const add=v=>{const key=JSON.stringify(Object.entries(v).sort(([a],[b])=>a.localeCompare(b)));if(!seen.has(key)){seen.add(key);poses.push(v);}};
 const angles=[P.AngleX,P.AngleY,P.AngleZ].filter(id=>map.has(id));
 for(const id of [...angles,P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ,P.Breath,P.MouthOpen,P.ArmLeft,P.ArmRight]){const p=map.get(id);if(p)for(const n of [p.min,p.max])add({[id]:n});}
 let corners=[{}];for(const id of angles){const p=map.get(id);corners=corners.flatMap(v=>[{...v,[id]:p.min},{...v,[id]:p.max}]);}
 for(const v of corners)add(v);
 const outputs=[...new Set([...(model.physics??[]).map(r=>r.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))])];
 for(const id of outputs){const p=map.get(id);if(p)for(const n of [p.min,p.max])add({[id]:n});}
 return poses;
}
// Bounded load-time geometry sweep. No GL readback, image processing or per-frame fit.
// If the model is too complex, use an explicit neutral fallback, never an incomplete
// sweep labelled as full coverage.
export function measurePosedFraming(model){
 const fallback=measureFraming(model),poses=framingPoses(model);
 const vertices=model.parts.reduce((n,p)=>n+(p.mesh?.vertices.length??8)/2,0);
 const grid=(model.deformers??[]).reduce((n,d)=>n+(d.kind==="warp"?d.grid.points.length/2:4),0);
 const fail=reason=>({...fallback,samples:0,reason});
 if(poses.length>64||(vertices+grid)*poses.length>1_500_000)return fail("pose-work-budget");
 try{
  const ids=model.parts.map(p=>p.id);let all=null,head=null,face=null,rest=null;
  for(let n=0;n<poses.length;n++){
   const landed=landParts(model,poses[n],ids);
   for(const [id,points] of landed){
    const b=bounds(points);if(!good(b))continue;
    all=union(all,b);
    if(n===0)rest=union(rest,b);
    if(n===0&&id==="face")face=b;
    if(/^(face|hair_front|hair_side_[LR]|brow_[LR]|eye_[LR]|nose|mouth|lip_)/.test(id))head=union(head,b);
   }
  }
  if(!good(all)||!good(rest)||all.x1-all.x0>model.canvas.width*4||all.y1-all.y0>model.canvas.height*4)return fail("pose-extent");
  if(!good(face)||!good(head)){face=null;head=null;}
  return {all,head,face,rest,source:"sampled-posed-geometry",samples:poses.length};
 }catch{return fail("pose-evaluation");}
}
