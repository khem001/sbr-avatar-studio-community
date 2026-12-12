// Local editor proof only. Never advertise as a remotely callable Hub operation.
import {EditorDocument,SetPartTransform,SetPartWidth,SetPartHeight,SetPartOrder,SetDeformerTransform,SetDeformerPivot,SetPartDeformer,SetDeformerParent,SHUT_BY,type EditCommand,type EditTransformChannel,type DeformerTransformChannel} from "@ikijs/editor";
import {checkFolds} from "@ikijs/engine";
import {useEditorStore} from "./store";
import {validateSbrModel} from "./sbr-model-import";
import {SetKeyPoint,keyInfo,keyTargets,type KeyTarget} from "./keyform-edit";
import {SetChainSegment} from "./chain-edit";
import {AddHangingChain} from "./chain-author";
const ops=["part.transform","part.width","part.height","part.order","deformer.transform","deformer.pivot","part.attach","deformer.parent","keyform.point","physics.segment","physics.chain"] as const;
const session=crypto.randomUUID();
function obj(v:unknown):Record<string,unknown>{if(!v||typeof v!=="object"||Array.isArray(v))throw Error("Expected object");return v as Record<string,unknown>;}
function exact(v:Record<string,unknown>,keys:string[]){if(Object.keys(v).length!==keys.length||keys.some(k=>!Object.prototype.hasOwnProperty.call(v,k)))throw Error("Unexpected fields");}
function id(v:unknown){if(typeof v!=="string"||!v.length||v.length>128)throw Error("Invalid ID");return v;}
function num(v:unknown,min:number,max:number){if(typeof v!=="number"||!Number.isFinite(v)||v<min||v>max)throw Error("Invalid number");return v;}
function int(v:unknown,min:number,max:number){const n=num(v,min,max);if(!Number.isSafeInteger(n))throw Error("Expected integer");return n;}
function one<T extends string>(v:unknown,values:readonly T[]):T{if(typeof v!=="string"||!values.includes(v as T))throw Error("Unknown field");return v as T;}
function channelValue(field:string,v:unknown){return field==="opacity"?num(v,0,1):field==="scaleX"||field==="scaleY"?num(v,.05,20):field==="rotation"?num(v,-360,360):num(v,-16384,16384);}
function build(a:Record<string,unknown>):EditCommand{
 switch(one(a.type,ops)){
 case "part.transform": {exact(a,["type","id","field","value"]);const f=one<EditTransformChannel>(a.field,["x","y","rotation","scaleX","scaleY","opacity"]);return new SetPartTransform(id(a.id),f,channelValue(f,a.value));}
 case "part.width": exact(a,["type","id","value"]);return new SetPartWidth(id(a.id),num(a.value,.01,8192));
 case "part.height": exact(a,["type","id","value"]);return new SetPartHeight(id(a.id),num(a.value,.01,8192));
 case "part.order": exact(a,["type","id","value"]);return new SetPartOrder(id(a.id),int(a.value,-32768,32767));
 case "deformer.transform": {exact(a,["type","id","field","value"]);const f=one<DeformerTransformChannel>(a.field,["x","y","rotation","scaleX","scaleY"]);return new SetDeformerTransform(id(a.id),f,channelValue(f,a.value));}
 case "deformer.pivot": exact(a,["type","id","x","y"]);return new SetDeformerPivot(id(a.id),{x:num(a.x,-16384,16384),y:num(a.y,-16384,16384)});
 case "part.attach": exact(a,["type","id","deformer"]);return new SetPartDeformer(id(a.id),a.deformer===null?undefined:id(a.deformer));
 case "deformer.parent": exact(a,["type","id","parent"]);return new SetDeformerParent(id(a.id),a.parent===null?undefined:id(a.parent));
 case "keyform.point": {exact(a,["type","target","frame","component","value"]);const t=obj(a.target);exact(t,["kind","id","axis"]);const target:KeyTarget={kind:one(t.kind,["part","grid"]),id:id(t.id),axis:int(t.axis,-1,255)};return new SetKeyPoint(target,int(a.frame,0,127),int(a.component,0,8191),num(a.value,-16384,16384));}
 case "physics.segment": exact(a,["type","id","segment","field","value"]);return new SetChainSegment(id(a.id),int(a.segment,0,127),one(a.field,["mass","stiffness","damping","scale","restAngle"]),num(a.value,-360,360));
 case "physics.chain": exact(a,["type","ids"]);if(!Array.isArray(a.ids)||a.ids.length<1||a.ids.length>3)throw Error("Invalid chain parts");return new AddHangingChain(a.ids.map(id));
 }
}
class Reviewed implements EditCommand{
 readonly label:string;
 constructor(private inner:EditCommand,private extra:Record<string,number>[]){this.label=inner.label;}
 apply(doc:EditorDocument){
  this.inner.apply(doc);
  try{
   const m=validateSbrModel(doc.serialize(),true);
   const poses:{name:string;values:Record<string,number>}[]=[{name:"rest",values:{}}];
   for(const p of m.parameters)if(p.min!==p.max)poses.push({name:p.id+":min",values:{[p.id]:p.min}},{name:p.id+":max",values:{[p.id]:p.max}});
   for(const [i,values] of this.extra.entries())poses.push({name:"edited:"+i,values});
   if(poses.length>640)throw Error("Pose budget exceeded");
   const report=checkFolds(m,{poses,expected:(target,_,value)=>target.kind==="part"&&SHUT_BY.has(target.id)&&value(SHUT_BY.get(target.id)!)<=.001});
   if(report.offenders.length)throw Error("Mesh quality gate: "+report.offenders.length);
  }catch(e){this.inner.invert(doc);throw e;}
 }
 invert(doc:EditorDocument){this.inner.invert(doc);}
}
export function installLocalEditorCommands(available:()=>boolean,previewReady:(revision:number)=>boolean){
 Object.assign(window,{sbrIkiLocalCommand:(input:unknown)=>{
  try{
   const q=obj(input);if(JSON.stringify(q).length>8192)throw Error("Request exceeds budget");
   const s=useEditorStore.getState(),m=s.doc.getModel();
   if(q.op==="inspect"){
    exact(q,["op","offset"]);const offset=int(q.offset,0,128);
    return {ok:true,session,revision:s.revision,ready:available()&&!s.importing&&!s.capture&&previewReady(s.revision),operations:ops,parts:m.parts.slice(offset,offset+16).map(p=>({id:p.id,width:p.width,height:p.height,order:p.order,transform:p.transform,deformer:p.deformer})),next:offset+16<m.parts.length?offset+16:null};
   }
   if(q.op==="read"){
    exact(q,["op","session","revision","section","id","offset","axis","frame"]);
    if(q.session!==session||q.revision!==s.revision)throw Error("Stale editor session/revision");
    if(!available()||s.importing||s.capture)throw Error("Editor busy");
    const offset=int(q.offset,0,1000000);
    const section=one(q.section,["parameters","deformers","chains","keytargets","part","dependencies","mesh.vertices","mesh.uvs","mesh.indices","keyform.part","keyform.grid"]);
    const page=(values:readonly unknown[],size=16)=>({total:values.length,items:values.slice(offset,offset+size),next:offset+size<values.length?offset+size:null});
    let data:unknown;
    if(section==="parameters")data=page(m.parameters);
    else if(section==="deformers")data=page((m.deformers??[]).map(d=>d.kind==="warp"?{id:d.id,kind:d.kind,parent:d.parent,pointCount:d.grid.points.length/2}:{id:d.id,kind:"matrix",parent:d.parent,pivot:d.pivot,transform:d.transform,bindings:d.bindings}));
    else if(section==="chains")data=page(m.physicsChains??[],2);
    else if(section==="keytargets")data=page(keyTargets(m));
    else if(section==="keyform.part"||section==="keyform.grid"){
     const target:KeyTarget={kind:section==="keyform.part"?"part":"grid",id:id(q.id),axis:int(q.axis,-1,255)};
     const info=keyInfo(m,target);if(!info)throw Error("Keyform not found");
     const frame=int(q.frame,0,info.frames.length-1);
     data={label:info.label,frameCount:info.frames.length,pose:info.poses[frame],...page(info.frames[frame].offsets,128)};
    }else{
     const part=m.parts.find(p=>p.id===id(q.id));if(!part)throw Error("Part not found");
     if(section==="part")data={id:part.id,width:part.width,height:part.height,order:part.order,transform:part.transform,deformer:part.deformer,color:part.color,texture:part.texture,clip:part.clip,occlusion:part.occlusion,bindings:part.bindings,mesh:part.mesh?{vertices:part.mesh.vertices.length/2,triangles:part.mesh.indices.length/3}:null};
     else if(section==="dependencies")data={parent:part.deformer??null,maskUsers:m.parts.filter(x=>x.clip?.masks.includes(part.id)).map(x=>x.id),occlusionUsers:m.parts.filter(x=>x.occlusion?.by.includes(part.id)).map(x=>x.id),clip:part.clip??null,occlusion:part.occlusion??null,warpCount:part.warps?.length??0,warp2d:!!part.warp2d,textureIndex:part.texture?.index??null,atlasPeers:part.texture?m.parts.filter(x=>x.id!==part.id&&x.texture?.index===part.texture?.index).map(x=>x.id):[],chainAnchors:(m.physicsChains??[]).filter(x=>x.anchorDeformer===part.deformer).map(x=>x.id)};
     else{if(!part.mesh)throw Error("No explicit mesh");data=page(section==="mesh.vertices"?part.mesh.vertices:section==="mesh.uvs"?part.mesh.uvs:part.mesh.indices,128);}
    }
    const result={ok:true,session,revision:s.revision,section,data,localOnly:true};
    if(new TextEncoder().encode(JSON.stringify(result)).length>32768)throw Error("Read result exceeds budget");
    return result;
   }
   exact(q,["op","session","revision","edit"]);
   if(q.op!=="apply"||q.session!==session||q.revision!==s.revision)throw Error("Stale editor session/revision");
   if(!available()||s.importing||s.capture||!previewReady(s.revision))throw Error("Editor busy or preview not ready");
   const edit=obj(q.edit),command=build(edit);
   const extra=edit.type==="keyform.point"?(keyInfo(m,edit.target as KeyTarget)?.poses??[]):[];
   if(!s.runCommand(new Reviewed(command,extra)))throw Error(useEditorStore.getState().editError??"Edit rejected");
   return {ok:true,session,revision:useEditorStore.getState().revision,localOnly:true};
  }catch(e){return {ok:false,error:String(e).slice(0,512)};}
 }});
}
