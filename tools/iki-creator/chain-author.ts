import {landParts,HairChainMotion,ParameterStore} from "@ikijs/engine";
import {StandardParameter as P,type IkiModel,type IkiPart,type IkiMatrixDeformer,type IkiPhysicsChain} from "@ikijs/format";
import type {EditorDocument,EditCommand} from "@ikijs/editor";
import {directionalChainLayout,hullOverlapRatio,chooseChainRange,newContactExcess} from "./rig-quality.mjs";

const MAX_SEGMENTS=3,MAX_CHAINS=8,MAX_OUTPUTS=24;
export function eligiblePart(model:IkiModel,p:IkiPart){
 // Do not silently detach warp-driven hair, face masks, or animated parts.
 if(!p.deformer||p.bindings?.length||p.warps?.length||p.warp2d||p.clip||p.occlusion)return false;
 if(/^(face|eye_|iris_|pupil_|highlight_|lash_|brow_|mouth|lip_|nose|body|arm_|elbow_|forearm_|blush_)/i.test(p.id))return false;
 const d=model.deformers?.find(d=>d.id===p.deformer);
 if(!d||d.kind==="warp"||d.id.startsWith("sbr_chain_"))return false;
 if(model.parts.some(q=>q.clip?.masks.includes(p.id)||q.occlusion?.by.includes(p.id)))return false;
 const t=p.transform;
 return Math.abs(t.rotation??0)<1e-6&&Math.abs((t.scaleX??1)-1)<1e-6&&Math.abs((t.scaleY??1)-1)<1e-6&&p.width>0&&p.height>0;
}
function bounds(p:IkiPart){
 const v=p.mesh?.vertices??[-.5,-.5,.5,-.5,.5,.5,-.5,.5];let left=Infinity,right=-Infinity,top=-Infinity,bottom=Infinity;
 for(let j=0;j<v.length;j+=2){const x=p.transform.x+v[j]*p.width,y=p.transform.y+v[j+1]*p.height;left=Math.min(left,x);right=Math.max(right,x);top=Math.max(top,y);bottom=Math.min(bottom,y);}
 if(![left,right,top,bottom].every(Number.isFinite)||right<=left||top<=bottom)throw Error("Invalid segment geometry");
 return {x:(left+right)/2,top,bottom,width:right-left,height:top-bottom};
}
function snapshot(m:IkiModel){return {parts:m.parts,deformers:m.deformers,parameters:m.parameters,physicsChains:m.physicsChains};}
type Graph=ReturnType<typeof snapshot>;
function install(m:IkiModel,g:Graph){m.parts=g.parts;m.deformers=g.deformers;m.parameters=g.parameters;m.physicsChains=g.physicsChains;}
function movement(a:Float32Array,b:Float32Array){let max=0;if(a.length!==b.length)throw Error("Mesh length changed");for(let j=0;j<a.length;j+=2)max=Math.max(max,Math.hypot(a[j]-b[j],a[j+1]-b[j+1]));return max;}
export class AddHangingChain implements EditCommand{
 readonly label="Create hanging chain";private previous?:Graph;private next?:Graph;
 constructor(private ids:string[],private driverParameter:string=P.AngleZ,private directional=false,private protectAgainst?: "face"|"body"){this.ids=[...ids];}
 apply(doc:EditorDocument){
  const m=doc.getModel();
  if(this.next){install(m,this.next);return;}
  if(this.ids.length<1||this.ids.length>MAX_SEGMENTS||new Set(this.ids).size!==this.ids.length)throw Error("เลือก 1–3 ชิ้นเรียงจากโคนถึงปลาย");
  const selected=this.ids.map(id=>m.parts.find(p=>p.id===id));
  if(selected.some(p=>!p||!eligiblePart(m,p)))throw Error("รองรับเฉพาะชิ้นแยกที่ยึด Matrix และยังไม่มี Rig เคลื่อนไหวเฉพาะชิ้น");
  const parts=selected as IkiPart[],anchor=parts[0].deformer!;
  if(parts.some(p=>p.deformer!==anchor))throw Error("ชิ้นส่วนต้องมีจุดยึด Matrix เดียวกัน");
  const chainCount=m.physicsChains?.length??0,outputs=(m.physicsChains??[]).reduce((n,c)=>n+c.segments.length,0);
  if(chainCount>=MAX_CHAINS||outputs+parts.length>MAX_OUTPUTS||m.parameters.length+parts.length>256||(m.deformers?.length??0)+parts.length>128)throw Error("Chain budget exceeded");
  const boxes=parts.map(bounds);
  const layout=this.directional?directionalChainLayout(boxes.map(b=>({x:b.x,y:(b.top+b.bottom)/2,width:b.width,height:b.height}))):undefined;
  for(let j=1;!layout&&j<boxes.length;j++){
   const a=boxes[j-1],b=boxes[j];
   // Only downward, adjacent, separated pieces. No automatic cutting or
   // reparenting of a whole warped hair sheet.
   if(b.top>=a.top||Math.abs(b.top-a.bottom)>Math.max(a.height,b.height)*.35||Math.abs(b.x-a.x)>Math.max(a.width,b.width)*.65)throw Error("ชิ้นส่วนไม่ต่อกันจากโคนถึงปลาย");
  }
  const used=new Set([...m.parts.map(p=>p.id),...(m.deformers??[]).map(d=>d.id),...m.parameters.map(p=>p.id),...(m.physics??[]).map(r=>r.id),...(m.physicsChains??[]).map(c=>c.id)]);
  const unique=(prefix:string)=>{let n=1,id=prefix+n;while(used.has(id))id=prefix+(++n);used.add(id);return id;};
  const chain:IkiPhysicsChain={id:unique("sbr_hang_"),anchorDeformer:anchor,gravity:{angle:-90,strength:layout?1.5:5},segments:[]};
  const deformers:IkiMatrixDeformer[]=[],parameters=[...m.parameters],reparent=new Map<string,string>();
  let parent=anchor;
  for(let j=0;j<parts.length;j++){
   const id=unique("sbr_chain_"),param=unique("SBR_ChainAngle_"),b=boxes[j],max=parts.length===1?18:12;
   parameters.push({id:param,name:"Hanging "+parts[j].id,min:-max,max,default:0});
   deformers.push({id,parent,pivot:layout?.[j].pivot??{x:b.x,y:b.top},bindings:[{parameter:param,channel:"rotate",from:-max,to:max}]});
   chain.segments.push({output:{parameter:param,scale:1},limitToParameterRange:true,restAngle:layout?.[j].restAngle??(j===0?-90:0),mass:1,stiffness:14-j*2,damping:5-j*.5});
   reparent.set(parts[j].id,id);parent=id;
  }
  const previous=snapshot(m),next:Graph={parts:m.parts.map(p=>reparent.has(p.id)?{...p,deformer:reparent.get(p.id)}:p),deformers:[...(m.deformers??[]),...deformers],parameters,physicsChains:[...(m.physicsChains??[]),chain]};
  // New matrix nodes have identity at default; verify every selected vertex.
  const before=landParts(m,{},this.ids);install(m,next);
  try{
   // Review only newly authored chains. Adjacent seams and intentionally
   // overlapping art are not treated as physical collision.
   const obstacle=this.protectAgainst&&m.parts.some(p=>p.id===this.protectAgainst)?this.protectAgainst:undefined;
   if(parts.length===3||obstacle){
    const candidate=doc.toIkiModel();
    const ids=new Set(chain.segments.map(s=>s.output.parameter));
    const outputs=parameters.filter(p=>ids.has(p.id));
    const tip=this.ids[this.ids.length-1],root=this.ids[0];
    const targets=[...new Set([tip,...(parts.length===3?[root]:[]),...(obstacle?[obstacle]:[])])];
    const selfBase=parts.length===3?(()=>{const landed=landParts(candidate,{},targets);return hullOverlapRatio(landed.get(root)!,landed.get(tip)!);})():0;
    // Parent pose is held identical on both sides of each comparison.
    // Sample yaw and roll independently; no live collision solver.
    const parentPoses:Record<string,number>[]=[{}];
    if(obstacle){
     for(const id of [this.driverParameter,this.protectAgainst==="body"?P.BodyAngleX:P.AngleX]){
      const p=candidate.parameters.find(p=>p.id===id);
      if(p&&p.min!==p.max)parentPoses.push({[id]:p.min},{[id]:p.max});
     }
    }
    const references=obstacle?parentPoses.map(p=>{
     const landed=landParts(candidate,p,targets);
     return hullOverlapRatio(landed.get(tip)!,landed.get(obstacle)!);
    }):[];
    // If the source intentionally overlaps in its default pose, leave this
    // obstacle out altogether. Tails behind the body commonly do so.
    const reviewContact=!!obstacle&&references[0]<=.02;
    const factor=chooseChainRange(outputs,values=>{
     let excess=0;
     for(let i=0;i<(reviewContact?parentPoses.length:1);i++){
      const landed=landParts(candidate,{...parentPoses[i],...values},targets);
      if(i===0&&parts.length===3)excess=Math.max(excess,hullOverlapRatio(landed.get(root)!,landed.get(tip)!)-selfBase);
      if(reviewContact&&obstacle)excess=Math.max(excess,newContactExcess(references[i],hullOverlapRatio(landed.get(tip)!,landed.get(obstacle)!)));
     }
     return excess;
    });
    if(factor!==1){
     for(const p of outputs){p.min*=factor;p.max*=factor;}
     for(const d of deformers)for(const b of d.bindings??[]){b.from*=factor;b.to*=factor;}
    }
   }
   const checked=doc.toIkiModel(),after=landParts(checked,{},this.ids);
   for(const id of this.ids)if(!before.get(id)||!after.get(id)||movement(before.get(id)!,after.get(id)!)>.01)throw Error("ท่าพื้นฐานเปลี่ยน · ยกเลิก Chain");
   // Run actual upstream chain integrator on a short head-roll excursion.
   // Reject a fixed/nonresponsive anchor, not merely a structurally valid rig.
   const store=new ParameterStore(checked.parameters),roll=checked.parameters.find(p=>p.id===this.driverParameter);
   if(!roll||roll.max===roll.min)throw Error("จุดยึดต้องตอบสนองต่อการเอียงหัว");
   const byParam=new Map(checked.parameters.map(p=>[p.id,p]));
   let escaped=false;
   const driver=new HairChainMotion([chain],checked.parameters,checked.deformers??[],id=>store.get(id),(id,v)=>{
    const p=byParam.get(id)!;
    if(!Number.isFinite(v)||v<p.min-1e-8||v>p.max+1e-8)escaped=true;
    store.set(id,v);
   });
   const baseline=new ParameterStore(checked.parameters);
   const baselineDriver=layout?new HairChainMotion([chain],checked.parameters,checked.deformers??[],id=>baseline.get(id),(id,v)=>baseline.set(id,v)):undefined;
   let peak=0,visible=0,response=0;
   for(let step=0;step<=120;step++){
    store.set(roll.id,step<10?roll.default:step<40?roll.max:step<70&&layout?roll.min:step<70?roll.max:roll.default);
    driver.update(step*1000/60);
    baselineDriver?.update(step*1000/60);
    const values=Object.fromEntries(chain.segments.map(s=>[s.output.parameter,store.get(s.output.parameter)]));
    for(const [id,v] of Object.entries(values)){peak=Math.max(peak,Math.abs(v));response=Math.max(response,Math.abs(v-baseline.get(id)));}
    if(step%10===0){
     // Evaluate the isolated physics output at the neutral head pose.
     const moved=landParts(checked,values,this.ids);
     for(const id of this.ids)visible=Math.max(visible,movement(after.get(id)!,moved.get(id)!));
    }
   }
   if(escaped||driver.resets.some(n=>n>0)||baselineDriver?.resets.some(n=>n>0)||!Number.isFinite(peak)||visible<.1||peak<.1||(layout&&response<.05))throw Error("Chain ไม่ตอบสนองหรือไม่เสถียรในการทดสอบเบื้องต้น");
   // Stress the actual integrator on a disposable copy: saturate a narrow
   // parameter range, then release gravity. No model coefficients are changed.
   const stress=structuredClone(chain);
   stress.gravity={angle:stress.segments[0].restAngle!+90,strength:80};
   const first=stress.segments[0].output.parameter;
   const stressParams=checked.parameters.map(p=>p.id===first?{...p,min:-.5,max:.5,default:0}:p);
   const stressStore=new ParameterStore(stressParams);
   let hit=false,rawBad=false;
   const probe=new HairChainMotion([stress],stressParams,checked.deformers??[],id=>stressStore.get(id),(id,v)=>{
    if(id===first){if(!Number.isFinite(v)||Math.abs(v)>.50000001)rawBad=true;if(Math.abs(v)>.499)hit=true;}
    stressStore.set(id,v);
   });
   for(let step=0;step<=240;step++){
    if(step===60)stress.gravity.strength=0;
    probe.update(step*1000/60);
   }
   if(!hit||rawBad||probe.resets.some(n=>n>0)||Math.abs(stressStore.get(first))>.08)throw Error("Joint stop/recovery check failed");
   this.previous=previous;this.next=next;
  }catch(e){install(m,previous);throw e;}
 }
 invert(doc:EditorDocument){if(!this.previous)throw Error("Chain history missing");install(doc.getModel(),this.previous);}
}
