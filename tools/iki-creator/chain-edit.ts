import type {EditCommand,EditorDocument} from "@ikijs/editor";
import {physicsInputs,type IkiPhysicsChain,type IkiPhysics,type IkiModel} from "@ikijs/format";
import {pulseRun,stepRun,reversalRun,anchorInputs,farEnd} from "@ikijs/engine";
// The pinned editor exposes spring commands but no chain command. Preserve the
// entire authored chain and change only a single existing segment's coefficient.
export class SetChainSegment implements EditCommand{
 readonly label="Tune chain segment";
 private previous:IkiPhysicsChain|undefined;
 constructor(private id:string,private segment:number,private key:string,private value:number){}
 apply(doc:EditorDocument){
  const chain=doc.getModel().physicsChains?.find(c=>c.id===this.id);
  if(!chain||!chain.segments[this.segment])throw Error("Chain segment missing");
  const next=structuredClone(chain),s=next.segments[this.segment],v=this.value;
  if(!Number.isFinite(v))throw Error("Nonfinite chain coefficient");
  if(this.key==="scale")s.output.scale=v;
  else if(this.key==="mass"||this.key==="stiffness"||this.key==="damping"||this.key==="restAngle")s[this.key]=v;
  else throw Error("Unknown chain field");
  // Conservative edit-only fixed-step guard. Not a mathematical proof of
  // nonlinear chain stability; untouched imported coefficients are preserved.
  if(s.mass<.1||s.mass>10||s.stiffness<0||s.stiffness>200||s.damping<0||s.damping>40||Math.abs(s.output.scale)>4||
    (s.stiffness+next.gravity.strength)/s.mass>1800||s.damping/s.mass>90)throw Error("Physics coefficient outside safe edit range");
  if(!this.previous)this.previous=structuredClone(chain);
  const list=doc.getModel().physicsChains!;const index=list.findIndex(c=>c.id===this.id);
  list[index]=next;
  try{doc.toIkiModel();}catch(e){list[index]=chain;throw e;}
 }
 invert(doc:EditorDocument){
  const list=doc.getModel().physicsChains!,index=list.findIndex(c=>c.id===this.id);
  if(index<0||!this.previous)throw Error("Chain undo target missing");list[index]=structuredClone(this.previous);
 }
}

export type PhysicsTuneJob={kind:"spring"|"chain";id:string;segment:number;field:string;value:number};
export type PhysicsTuneReport={id:string;inputs:number;reversalTests:number;outputs:{parameter:string;peak:number;releaseError:number;pinnedFrames:number;clippedFrames:number;resets:number;maxFrameDelta:number;tailSpread:number;neutralFinal:number;reversalSpan:number}[];status:"sampled"|"unexcited"};
export function reviewPhysicsRig(model:IkiModel,kind:"spring"|"chain",id:string):PhysicsTuneReport{
 const spring=kind==="spring"?model.physics?.find(r=>r.id===id):undefined;
 const chain=kind==="chain"?model.physicsChains?.find(r=>r.id===id):undefined;
 if(!spring&&!chain||model.parameters.length>128||(model.deformers?.length??0)>128||(chain?.segments.length??0)>8)throw Error("Physics review budget or rig missing");
 const outputs=spring?[spring.output.parameter]:chain!.segments.map(s=>s.output.parameter);
 const settings:Record<string,number>[]=[];
 if(spring)for(const input of physicsInputs(spring)){
  const p=model.parameters.find(p=>p.id===input.parameter);if(!p)throw Error("Physics input missing");
  const v=farEnd(p);if(v!==undefined)settings.push({[p.id]:v});
 }
 if(chain)for(const input of anchorInputs(model,chain))settings.push({[input.parameter]:input.value});
 if(settings.length>8)throw Error("Physics excitation budget");
 const rigs=spring?[spring]:[],chains=chain?[chain]:[];
 const baseline=stepRun(model,rigs,chains,{});
 const rows=outputs.map(parameter=>{
  const neutral=baseline.get(parameter);if(!neutral||!Number.isFinite(neutral.final))throw Error("Missing neutral physics trace");
  return {parameter,peak:0,releaseError:0,pinnedFrames:neutral.pinned.frames,clippedFrames:neutral.clippedFrames,resets:neutral.resets,maxFrameDelta:neutral.maxFrameDelta,tailSpread:neutral.tailSpread,neutralFinal:neutral.final,reversalSpan:0};
 });
 const record=(trace:ReturnType<typeof stepRun>,released:boolean,reversal=false)=>{
  for(const row of rows){
   const a=trace.get(row.parameter);
   if(!a||![a.peak,a.final,a.maxFrameDelta,a.tailSpread,a.lo,a.hi].every(Number.isFinite))throw Error("Nonfinite physics trace");
   if(Math.abs(a.peak)>Math.abs(row.peak))row.peak=a.peak;
   if(released){row.releaseError=Math.max(row.releaseError,Math.abs(a.final-row.neutralFinal));row.tailSpread=Math.max(row.tailSpread,a.tailSpread);}
   if(reversal)row.reversalSpan=Math.max(row.reversalSpan,a.hi-a.lo);
   row.maxFrameDelta=Math.max(row.maxFrameDelta,a.maxFrameDelta);
   row.pinnedFrames=Math.max(row.pinnedFrames,a.pinned.frames);
   row.clippedFrames=Math.max(row.clippedFrames,a.clippedFrames);
   row.resets+=a.resets;
  }
 };
 for(const values of settings){record(stepRun(model,rigs,chains,values),false);record(pulseRun(model,rigs,chains,values),true);}
 const combined=Object.assign({},...settings) as Record<string,number>;
 const reverse:Record<string,number>={};
 Object.entries(combined).forEach(([id,v],i)=>{
  const p=model.parameters.find(p=>p.id===id)!;const rest=Math.max(p.min,Math.min(p.max,p.default));
  reverse[id]=i%2===0?v:Math.max(p.min,Math.min(p.max,2*rest-v));
 });
 const reversalTests=settings.length?(Object.keys(combined).length>1&&JSON.stringify(combined)!==JSON.stringify(reverse)?[combined,reverse]:[combined]):[];
 for(const values of reversalTests)record(reversalRun(model,rigs,chains,values),true,true);
 return {id,inputs:settings.length,reversalTests:reversalTests.length,outputs:rows,status:settings.length?"sampled":"unexcited"};
}

function guardSpring(s:IkiPhysics,model:IkiModel){
 const p=model.parameters.find(p=>p.id===s.output.parameter);
 if(!p)throw Error("Spring output missing");
 // Native Iki hair presets use scale 7, 9 and 14 on [-20,20].
 // A fixed cap of 4 prevented even damping-only edits of those rigs.
 const scaleLimit=Math.max(4,Math.min(40,p.max-p.min));
 if(s.mass<.1||s.mass>10||s.stiffness<=0||s.stiffness>200||s.damping<0||s.damping>40||Math.abs(s.output.scale)>scaleLimit||s.stiffness/s.mass>1800||s.damping/s.mass>90)throw Error("Spring coefficient outside safe edit range");
}
function guardChain(chain:IkiPhysicsChain){
 if(!Number.isFinite(chain.gravity.angle)||Math.abs(chain.gravity.angle)>360||!Number.isFinite(chain.gravity.strength)||chain.gravity.strength<0||chain.gravity.strength>30)throw Error("Gravity outside safe edit range");
 for(const s of chain.segments)if(s.mass<.1||s.mass>10||s.stiffness<0||s.stiffness>200||s.damping<0||s.damping>40||Math.abs(s.output.scale)>4||(s.stiffness+chain.gravity.strength)/s.mass>1800||s.damping/s.mass>90||Math.abs(s.restAngle??0)>360)throw Error("Physics coefficient outside safe edit range");
}
export type PhysicsSuggestion={jobs:PhysicsTuneJob[];before:PhysicsTuneReport;after:PhysicsTuneReport;beforeScore:number;afterScore:number;tested:number};
/** A bounded, deterministic candidate search. No model mutation. A useful
 * movement range and neutral equilibrium are explicit constraints, not just
 * a preference for small output. Scores compare one rig with itself only. */
export function suggestPhysicsTuning(model:IkiModel,kind:"spring"|"chain",id:string):PhysicsSuggestion|null{
 const before=reviewPhysicsRig(model,kind,id);
 if(before.status!=="sampled"||before.outputs.some(o=>o.resets>0))throw Error("Need finite excited baseline for automatic tuning");
 const range=(parameter:string)=>{
  const p=model.parameters.find(v=>v.id===parameter),r=p?p.max-p.min:0;
  if(!Number.isFinite(r)||r<=0)throw Error("Physics output has no range");
  return r;
 };
 const score=(report:PhysicsTuneReport)=>Math.max(...report.outputs.map(o=>{
  const r=range(o.parameter);
  return (o.releaseError+o.tailSpread)/r+o.clippedFrames/300+o.pinnedFrames/300+o.resets*10;
 }));
 const beforeScore=score(before);
 // No needless tuning of an already settled, unclipped rig.
 if(beforeScore<.001||before.outputs.every(o=>o.reversalSpan/range(o.parameter)<.01))return null;
 const spring=kind==="spring"?model.physics?.find(r=>r.id===id):undefined;
 const chain=kind==="chain"?model.physicsChains?.find(r=>r.id===id):undefined;
 if(!spring&&!chain)throw Error("Physics rig missing");
 let best:PhysicsSuggestion|null=null,tested=0;
 const clipped=before.outputs.some(o=>o.clippedFrames>0);
 // Critical damping is only a starting point; actual nonlinear chain
 // and spring traces determine eligibility. Do not change mass/stiffness.
 // Lag output is x minus the moving input: higher damping may increase
 // slow reversal amplitude even while improving settling. Include gentle
 // increments instead of jumping straight to near-critical damping.
 const candidates=clipped?[[.2,1],[.35,1],[.65,1],[.35,.85],[.85,.75]]:[[.2,1],[.35,1],[.65,1],[.85,1],[1.05,1]];
 for(const [ratio,scale] of candidates){
  const candidate:IkiModel={...model,physics:structuredClone(model.physics),physicsChains:structuredClone(model.physicsChains)};
  const jobs:PhysicsTuneJob[]=[];
  const update=(s:{mass:number;stiffness:number;damping:number;output:{scale:number}},gravity:number,segment:number)=>{
   const target=Math.max(s.damping,ratio*2*Math.sqrt(s.mass*(s.stiffness+gravity)));
   const damping=Math.round(Math.min(40,90*s.mass,target)*1000)/1000;
   if(damping>s.damping+1e-6){s.damping=damping;jobs.push({kind,id,segment,field:"damping",value:damping});}
   if(scale!==1&&s.output.scale!==0){
    const v=Math.round(s.output.scale*scale*1000000)/1000000;
    if(v!==s.output.scale){s.output.scale=v;jobs.push({kind,id,segment,field:"scale",value:v});}
   }
  };
  try{
   if(spring){const s=candidate.physics!.find(r=>r.id===id)!;update(s,0,-1);guardSpring(s,candidate);}
   else{const ch=candidate.physicsChains!.find(r=>r.id===id)!;ch.segments.forEach((s,i)=>update(s,ch.gravity.strength,i));guardChain(ch);}
   if(!jobs.length||jobs.length>16)continue;
   tested++;
   const after=reviewPhysicsRig(candidate,kind,id);
   if(after.status!=="sampled"||after.outputs.length!==before.outputs.length)continue;
   const safe=after.outputs.every((o,i)=>{
    const b=before.outputs[i],r=range(o.parameter);
    return o.parameter===b.parameter&&o.resets===0&&o.pinnedFrames<60&&o.clippedFrames<=b.clippedFrames&&
     Math.abs(o.neutralFinal-b.neutralFinal)<=.02*r&&
     o.reversalSpan>=.65*b.reversalSpan&&o.reversalSpan<=1.25*b.reversalSpan+.01*r&&
     Math.abs(o.peak)>=.65*Math.abs(b.peak)&&
     o.maxFrameDelta<=b.maxFrameDelta+.02*r&&
     o.releaseError<=b.releaseError+.001*r&&o.tailSpread<=b.tailSpread+.001*r;
   });
   const afterScore=score(after);
   if(!safe||beforeScore-afterScore<Math.max(.0001,beforeScore*.03)||best&&afterScore>=best.afterScore)continue;
   best={jobs,before,after,beforeScore,afterScore,tested};
  }catch{ /* Reject this candidate; keep the original authored rig. */ }
 }
 if(best)best.tested=tested;
 return best;
}
export class TunePhysicsBatch implements EditCommand{
 readonly label="Tune physics batch";
 private before?:Pick<IkiModel,"physics"|"physicsChains">;
 constructor(private jobs:PhysicsTuneJob[]){this.jobs=structuredClone(jobs);}
 apply(doc:EditorDocument){
  const m=doc.getModel(),candidate:IkiModel={...m,physics:structuredClone(m.physics),physicsChains:structuredClone(m.physicsChains)};
  if(!this.jobs.length||this.jobs.length>16)throw Error("Physics batch budget");
  const seen=new Set<string>(),touched=new Map<string,{kind:"spring"|"chain";id:string}>();
  for(const j of this.jobs){
   if(!Number.isFinite(j.value)||!Number.isSafeInteger(j.segment))throw Error("Invalid physics value");
   const key=JSON.stringify([j.kind,j.id,j.segment,j.field]);if(seen.has(key))throw Error("Duplicate physics edit");seen.add(key);
   touched.set(JSON.stringify([j.kind,j.id]),{kind:j.kind,id:j.id});if(touched.size>4)throw Error("Physics rig budget");
   if(j.kind==="spring"){
    const s=candidate.physics?.find(r=>r.id===j.id);if(!s||j.segment!==-1)throw Error("Spring missing");
    if(j.field==="scale")s.output.scale=j.value;
    else if(j.field==="mass"||j.field==="stiffness"||j.field==="damping")s[j.field]=j.value;
    else throw Error("Unknown spring field");
   }else if(j.kind==="chain"){
    const chain=candidate.physicsChains?.find(r=>r.id===j.id);if(!chain)throw Error("Chain missing");
    if(j.field==="gravityAngle"||j.field==="gravityStrength"){
     if(j.segment!==-1)throw Error("Gravity targets entire chain");
     if(j.field==="gravityAngle")chain.gravity.angle=j.value;else chain.gravity.strength=j.value;
    }else{
     const s=chain.segments[j.segment];if(!s)throw Error("Segment missing");
     if(j.field==="scale")s.output.scale=j.value;
     else if(j.field==="mass"||j.field==="stiffness"||j.field==="damping"||j.field==="restAngle")s[j.field]=j.value;
     else if(j.field==="jointLimit"&&(j.value===0||j.value===1))s.limitToParameterRange=j.value===1;
     else throw Error("Unknown chain field");
    }
   }else throw Error("Unknown physics kind");
  }
  if(JSON.stringify([m.physics,m.physicsChains])===JSON.stringify([candidate.physics,candidate.physicsChains]))throw Error("Physics unchanged");
  let outputs=0;
  for(const {kind,id} of touched.values()){
   if(kind==="spring"){guardSpring(candidate.physics!.find(r=>r.id===id)!,candidate);outputs++;}
   else{const chain=candidate.physicsChains!.find(r=>r.id===id)!;guardChain(chain);outputs+=chain.segments.length;}
   if(outputs>8)throw Error("Physics output budget");
   const report=reviewPhysicsRig(candidate,kind,id);
   if(report.outputs.some(r=>r.resets>0||r.pinnedFrames>=60))throw Error("Physics trace unstable or persistently clipped");
  }
  const before={physics:m.physics,physicsChains:m.physicsChains};
  if(candidate.physics===undefined)delete m.physics;else m.physics=candidate.physics;
  if(candidate.physicsChains===undefined)delete m.physicsChains;else m.physicsChains=candidate.physicsChains;
  try{doc.toIkiModel();}catch(e){if(before.physics===undefined)delete m.physics;else m.physics=before.physics;if(before.physicsChains===undefined)delete m.physicsChains;else m.physicsChains=before.physicsChains;throw e;}
  this.before??=structuredClone(before);
 }
 invert(doc:EditorDocument){
  if(!this.before)throw Error("Physics history missing");
  const m=doc.getModel(),b=structuredClone(this.before);
  if(b.physics===undefined)delete m.physics;else m.physics=b.physics;
  if(b.physicsChains===undefined)delete m.physicsChains;else m.physicsChains=b.physicsChains;
 }
}
