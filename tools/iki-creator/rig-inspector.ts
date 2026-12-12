import {EditorDocument,SetPartTransform,SetPartWidth,SetPartHeight,SetPartOrder,SetDeformerPivot,SetPhysicsRig,SHUT_BY,type EditCommand} from "@ikijs/editor";
import {checkFolds} from "@ikijs/engine";
import {StandardParameter as P,type IkiModel} from "@ikijs/format";
import {LIMITS} from "./limits.mjs";
import {RigHandles,dragCommand} from "./rig-handles";
import {SetChainSegment} from "./chain-edit";
import {AddHangingChain,eligiblePart} from "./chain-author";
import {measurePosedFraming} from "./posed-framing.mjs";
import {keyTargets,keyInfo,SetKeyPoint,type KeyTarget} from "./keyform-edit";
type Field={key:string,label:string,value:number,min:number,max:number};
const el=<T extends HTMLElement>(id:string)=>document.getElementById(id) as T;
const option=(value:string,label:string)=>new Option(label,value);
const finite=(n:number,min:number,max:number)=>{if(!Number.isFinite(n)||n<min||n>max)throw Error("ค่าที่กรอกเกินช่วงที่รองรับ");return n;};
export function qualityReport(model:IkiModel,combined=false,extra:Record<string,number>[]=[]){
 const poses:{name:string,values:Record<string,number>}[]=[{name:"rest",values:{}}];
 const byId=new Map(model.parameters.map(p=>[p.id,p]));
 for(const p of model.parameters)if(p.min!==p.max){poses.push({name:p.id+":min",values:{[p.id]:p.min}},{name:p.id+":max",values:{[p.id]:p.max}});}
 if(combined){
  // Bounded pair/triple sweep; never claim exhaustive proof.
  for(const a of [P.AngleX,P.AngleY,P.AngleZ]){
   const pa=byId.get(a);if(!pa)continue;
   for(const b of [P.AngleY,P.AngleZ,P.EyeOpenLeft,P.EyeOpenRight,P.MouthOpen]){
    const pb=byId.get(b);if(!pb||a===b)continue;
    for(const x of [pa.min,pa.max])for(const y of [pb.min,pb.max])poses.push({name:a+" / "+b+" "+x+" / "+y,values:{[a]:x,[b]:y}});
   }
  }
 }
 for(const [n,values] of extra.entries())poses.push({name:"authored-keyform:"+n,values});
 if(poses.length>640)throw Error("Pose review exceeds budget");
 return checkFolds(model,{poses,expected:(target,_,value)=>target.kind==="part"&&SHUT_BY.has(target.id)&&value(SHUT_BY.get(target.id)!)<=0.001});
}
export class RigInspector {
 private doc:EditorDocument|undefined;
 private target=el<HTMLSelectElement>("editTarget");
 private field=el<HTMLSelectElement>("editField");
 private value=el<HTMLInputElement>("editValue");
 private apply=el<HTMLButtonElement>("editApply");
 private undo=el<HTMLButtonElement>("editUndo");
 private redo=el<HTMLButtonElement>("editRedo");
 private review=el<HTMLButtonElement>("editReview");
 private note=el("editNote");
 private panel=el<HTMLDetailsElement>("rigInspector");
 private chainAuthor=el("chainAuthor");private chainSecond=el<HTMLSelectElement>("chainSecond");private chainThird=el<HTMLSelectElement>("chainThird");private chainCreate=el<HTMLButtonElement>("chainCreate");
 private keyTools=el("keyTools");private keyFrame=el<HTMLSelectElement>("keyFrame");private keyPoint=el<HTMLSelectElement>("keyPoint");private keyPreview=el<HTMLInputElement>("keyPreview");
 private keyTarget():KeyTarget|undefined{return this.target.value.startsWith("key:")?JSON.parse(this.target.value.slice(4)):undefined;}
 previewPose(){const t=this.keyTarget(),m=this.doc?.getModel();return t&&m&&this.keyPreview.checked?keyInfo(m,t)?.poses[Number(this.keyFrame.value)]:undefined;}
 private count=0;
 private redoBlocked=false;
 private busy=false;
 private fields:Field[]=[];
 private graphical=el<HTMLInputElement>("graphicalEdit");
 private handles=new RigHandles(delta=>{try{if(!this.doc||this.busy||!this.graphical.checked)return;const cmd=dragCommand(this.doc.getModel(),this.target.value,delta);void this.change("apply",cmd);}catch(e){this.note.textContent=String(e);}});
 private syncHandles(){this.handles.update(this.doc?.getModel(),this.target.value,this.graphical.checked&&!this.busy);}
 constructor(private render:(candidate:IkiModel)=>Promise<void>,private lock:()=>boolean,private unlock:()=>void){
  this.target.onchange=()=>this.refreshFields();this.field.onchange=()=>this.refreshValue();this.graphical.onchange=()=>this.syncHandles();
  this.apply.onclick=()=>void this.change("apply");this.undo.onclick=()=>void this.change("undo");this.redo.onclick=()=>void this.change("redo");
  this.review.onclick=()=>void this.change("review");
  this.keyFrame.onchange=()=>this.refreshFields();this.keyPoint.onchange=()=>this.refreshFields();
  this.chainCreate.onclick=()=>{const ids=[this.target.value.slice(5),this.chainSecond.value,this.chainThird.value].filter(Boolean);void this.change("apply",new AddHangingChain(ids));};
 }
 open(model?:IkiModel){
  this.graphical.checked=false;el("graphicalTools").hidden=!model;
  this.doc=model?new EditorDocument(model):undefined;this.count=0;this.redoBlocked=false;this.panel.hidden=!model;
  this.note.textContent=model?"แก้ทีละค่า แล้วตรวจผลใน Preview · บันทึกเป็นโมเดลใหม่":"";
  this.refreshTargets();this.refreshFields();
 }
 private refreshTargets(){
  const model=this.doc?.getModel(),prev=this.target.value;this.target.replaceChildren();
  if(model){
   for(const p of model.parts)this.target.add(option("part:"+p.id,"Layer · "+p.id));
   for(const t of keyTargets(model)){const info=keyInfo(model,t);if(info)this.target.add(option("key:"+JSON.stringify(t),"Keyform · "+t.id+" · "+info.label));}
   for(const d of model.deformers??[])if(d.kind!=="warp")this.target.add(option("pivot:"+d.id,"Pivot · "+d.id));
   for(const p of model.physics??[])this.target.add(option("spring:"+p.id,"Physics · "+p.id));
   for(const c of model.physicsChains??[])for(let j=0;j<c.segments.length;j++)this.target.add(option("chain:"+JSON.stringify([c.id,j]),"Chain · "+c.id+" · "+(j+1)));
  }
  if(Array.from(this.target.options).some(o=>o.value===prev))this.target.value=prev;
 }
 private refreshChainAuthor(){
  const m=this.doc?.getModel(),p=this.target.value.startsWith("part:")?m?.parts.find(p=>p.id===this.target.value.slice(5)):undefined;
  const allowed=!!(m&&p&&eligiblePart(m,p));this.chainAuthor.hidden=!allowed;
  for(const select of [this.chainSecond,this.chainThird]){const prev=select.value;select.replaceChildren(option("","ไม่เพิ่ม"));if(allowed)for(const q of m!.parts)if(q!==p&&q.deformer===p!.deformer&&eligiblePart(m!,q))select.add(option(q.id,q.id));if(Array.from(select.options).some(o=>o.value===prev))select.value=prev;}
 }
 private refreshFields(){
  const doc=this.doc;this.fields=[];this.keyTools.hidden=true;
  if(doc&&this.target.value){
   const [kind,...rest]=this.target.value.split(":"),id=rest.join(":"),m=doc.getModel(),span=Math.max(m.canvas.width,m.canvas.height);
   const field=(key:string,label:string,value:number,min:number,max:number)=>({key,label,value,min,max});
   if(kind==="part"){
    const p=doc.findPart(id),t=p.transform;this.fields=[
     field("x","ตำแหน่ง X",t.x,-span*2,span*2),field("y","ตำแหน่ง Y (ขึ้นเป็นบวก)",t.y,-span*2,span*2),
     field("width","ความกว้าง",p.width,.1,span*2),field("height","ความสูง",p.height,.1,span*2),
     field("rotation","หมุน (องศา)",t.rotation??0,-180,180),field("opacity","ความทึบ",t.opacity??1,0,1),
     field("order","ลำดับซ้อน",p.order,-1000,1000)];
   }else if(kind==="pivot"){
    const p=doc.findMatrixDeformer(id).pivot;this.fields=[field("x","จุดหมุน X",p.x,-span*2,span*2),field("y","จุดหมุน Y",p.y,-span*2,span*2)];
   }else if(kind==="spring"){
    const p=doc.findPhysicsRig(id);
    this.fields=[field("mass","มวล",p.mass,.1,10),field("stiffness","ความแข็ง",p.stiffness,.1,200),field("damping","แรงหน่วง",p.damping,0,40),field("scale","ขนาดการแกว่ง",p.output.scale,-60,60)];
   }else if(kind==="key"){
    const t=this.keyTarget()!,info=keyInfo(m,t);
    if(info){this.keyTools.hidden=false;this.graphical.checked=false;
     const choose=(s:HTMLSelectElement,labels:string[])=>{const prev=s.value;s.replaceChildren(...labels.map((v,j)=>option(String(j),v)));if(Array.from(s.options).some(o=>o.value===prev))s.value=prev;};
     choose(this.keyFrame,info.poses.map(p=>Object.entries(p).map(([id,v])=>id+"="+v).join(" / ")));
     choose(this.keyPoint,Array.from({length:info.points.length/2},(_,j)=>"จุด "+(j+1)+" · "+info.points[j*2].toFixed(2)+", "+info.points[j*2+1].toFixed(2)));
     const offsets=info.frames[Number(this.keyFrame.value)].offsets,k=Number(this.keyPoint.value)*2,limit=t.kind==="grid"?span*.05:.05;
     this.fields=[field("dx","Offset X",offsets[k],offsets[k]-limit,offsets[k]+limit),field("dy","Offset Y",offsets[k+1],offsets[k+1]-limit,offsets[k+1]+limit)];
     el("keyUnits").textContent=t.kind==="grid"?"หน่วยพิกัดโมเดล (Y ขึ้นเป็นบวก)":"หน่วยพิกัด Mesh เฉพาะชิ้น (ไม่ใช่พิกเซล)";
    }
   }else if(kind==="chain"){
    const [cid,j]=JSON.parse(id),p=m.physicsChains?.find(c=>c.id===cid)?.segments[j];
    if(p)this.fields=[field("mass","มวลช่วงผม",p.mass,.1,10),field("stiffness","ความแข็ง",p.stiffness,0,200),field("damping","แรงหน่วง",p.damping,0,40),field("scale","ตัวคูณองศาการแกว่ง",p.output.scale,-4,4),field("restAngle","องศาพัก",p.restAngle??0,-180,180)];
   }
  }
  const prev=this.field.value;this.field.replaceChildren(...this.fields.map(f=>option(f.key,f.label)));
  if(this.fields.some(f=>f.key===prev))this.field.value=prev;this.refreshValue();this.syncHandles();this.refreshChainAuthor();
 }
 private refreshValue(){
  const f=this.fields.find(f=>f.key===this.field.value);
  this.value.value=f?String(f.value):"";this.value.min=f?String(f.min):"";this.value.max=f?String(f.max):"";
  this.buttons();
 }
 private buttons(){
  const no=this.busy||!this.doc;
  this.target.disabled=this.field.disabled=this.value.disabled=this.apply.disabled=no||!this.fields.length;
  this.keyFrame.disabled=this.keyPoint.disabled=this.keyPreview.disabled=no;
  this.chainSecond.disabled=this.chainThird.disabled=this.chainCreate.disabled=no;this.graphical.disabled=no||!!this.keyTarget();this.review.disabled=no;this.undo.disabled=no||!this.doc?.canUndo();this.redo.disabled=no||this.redoBlocked||!this.doc?.canRedo();
 }
 private command():EditCommand{
  const doc=this.doc!,f=this.fields.find(f=>f.key===this.field.value);if(!f||!this.value.value.trim())throw Error("เลือกค่าและกรอกตัวเลข");
  const n=finite(Number(this.value.value),f.min,f.max),[kind,...rest]=this.target.value.split(":"),id=rest.join(":");
  if(kind==="part"){
   if(f.key==="width")return new SetPartWidth(id,n);
   if(f.key==="height")return new SetPartHeight(id,n);
   if(f.key==="order")return new SetPartOrder(id,n);
   if(f.key==="x"||f.key==="y"||f.key==="rotation"||f.key==="opacity")return new SetPartTransform(id,f.key,n);
  }
  if(kind==="pivot"){const old=doc.findMatrixDeformer(id).pivot;return new SetDeformerPivot(id,{...old,[f.key]:n});}
  if(kind==="spring"){
   const rig=structuredClone(doc.findPhysicsRig(id));
   if(f.key==="scale")rig.output.scale=n;else if(f.key==="mass"||f.key==="stiffness"||f.key==="damping")rig[f.key]=n;else throw Error("Unknown spring field");
   return new SetPhysicsRig(id,rig);
  }
  if(kind==="key")return new SetKeyPoint(this.keyTarget()!,Number(this.keyFrame.value),Number(this.keyPoint.value)*2+(f.key==="dy"?1:0),n);
  if(kind==="chain"){const [cid,j]=JSON.parse(id);return new SetChainSegment(cid,j,f.key,n);}
  throw Error("Unknown field");
 }
 private async change(action:"apply"|"undo"|"redo"|"review",supplied?:EditCommand){
  if(this.busy||!this.doc||!this.lock())return;this.busy=true;this.buttons();this.syncHandles();
  let doc=this.doc,changed=false;
  try{
   // Let the status render before a bounded geometry review.
   this.note.textContent="กำลังตรวจโมเดล";await new Promise<void>(resolve=>requestAnimationFrame(()=>resolve()));
   if(action==="review"){
    const candidate=doc.toIkiModel(),report=qualityReport(candidate,true),framing=measurePosedFraming(candidate);
    this.note.textContent=report.poses+" ท่าที่ตรวจ · "+report.offenders.length+" จุดผิดปกติ"+report.offenders.slice(0,8).map(o=>"\n"+o.target.id+" · "+o.kind+" · "+(o.worst?.pose.name??"")).join("")+"\nกรอบการเคลื่อนไหว: "+framing.samples+" ท่า"+(framing.reason?" · "+framing.reason:"")+"\nตรวจภาพและ Physics จริงเพิ่มเติม";
    return;
   }
   if(action==="apply"){if(this.count>=32){doc=new EditorDocument(doc.toIkiModel());this.doc=doc;this.count=0;this.redoBlocked=false;}doc.execute(supplied??this.command());changed=true;this.redoBlocked=false;}
   else if(action==="undo"&&doc.canUndo()){doc.undo();changed=true;}
   else if(action==="redo"&&!this.redoBlocked&&doc.canRedo()){doc.redo();changed=true;}
   if(!changed)return;
   const candidate=doc.toIkiModel();
   if(new TextEncoder().encode(JSON.stringify(candidate)).length>LIMITS.model)throw Error("Model size budget");
   const t=this.keyTarget(),info=t?keyInfo(candidate,t):undefined;
   const report=qualityReport(candidate,false,info?.poses??[]);
   if(report.offenders.length)throw Error("Mesh quality gate: "+report.offenders.length+" abnormal targets");
   await this.render(candidate);
   if(action==="apply")this.count++;
   this.note.textContent="ปรับแล้ว · "+report.poses+" ท่าพื้นฐานผ่าน · ตรวจภาพจริงก่อนบันทึก";
  }catch(e){
   if(changed){if(action==="undo")doc.redo();else{doc.undo();this.redoBlocked=true;}}
   this.note.textContent="ไม่บันทึกการแก้ไข: "+(e instanceof Error?e.message:String(e));
  }finally{this.busy=false;this.refreshTargets();this.refreshFields();this.unlock();}
 }
}
