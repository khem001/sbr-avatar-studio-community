import type {IkiModel,IkiWarpDeformer} from "@ikijs/format";
import type {EditorDocument,EditCommand} from "@ikijs/editor";
export type KeyTarget={kind:"part"|"grid",id:string,axis:number}; // -1 = authored 2D lattice
export function keyTargets(model:IkiModel):KeyTarget[]{
 const out:KeyTarget[]=[];
 for(const p of model.parts)if(p.mesh&&p.mesh.vertices.length<=8192){
  for(let j=0;j<(p.warps?.length??0);j++)out.push({kind:"part",id:p.id,axis:j});
  if(p.warp2d)out.push({kind:"part",id:p.id,axis:-1});
 }
 for(const d of model.deformers??[])if(d.kind==="warp"&&d.grid.points.length<=8192){
  for(let j=0;j<(d.warps?.length??0);j++)out.push({kind:"grid",id:d.id,axis:j});
  if(d.warp2d)out.push({kind:"grid",id:d.id,axis:-1});
 }
 return out;
}
export function keyInfo(model:IkiModel,t:KeyTarget){
 const node=t.kind==="part"?model.parts.find(p=>p.id===t.id):(model.deformers??[]).find((d):d is IkiWarpDeformer=>d.kind==="warp"&&d.id===t.id);
 if(!node)return;
 const points="grid" in node?node.grid.points:node.mesh?.vertices;
 if(!points||points.length>8192)return;
 const warp=t.axis===-1?node.warp2d:node.warps?.[t.axis];
 if(!warp)return;
 const frames="keyforms2d" in warp?warp.keyforms2d:warp.keyforms;
 if(!frames.length||frames.length>128)return;
 const poses="keyforms2d" in warp?warp.keyforms2d.map((_,k)=>({[warp.parameter]:warp.valuesX[k%warp.valuesX.length],[warp.parameterY]:warp.valuesY[Math.floor(k/warp.valuesX.length)]})):warp.keyforms.map(k=>({[warp.parameter]:k.value}));
 return {points,frames,poses,label: "keyforms2d" in warp?warp.parameter+" / "+warp.parameterY:warp.parameter};
}
export class SetKeyPoints implements EditCommand{
 readonly label:string="Edit existing keyform points";private before?:number[];private after?:number[];
 constructor(private target:KeyTarget,private frame:number,private changes:{component:number;value:number}[]){this.changes=changes.map(c=>({...c}));}
 apply(doc:EditorDocument){
  const info=keyInfo(doc.getModel(),this.target),offsets=info?.frames[this.frame]?.offsets;
  if(!info||!offsets||offsets.length!==info.points.length||!this.changes.length||this.changes.length>64)throw Error("Invalid keyform points");
  const before=offsets.slice(),after=before.slice(),seen=new Set<number>();
  const span=Math.max(doc.getModel().canvas.width,doc.getModel().canvas.height),limit=this.target.kind==="grid"?span*.05:.05;
  for(const {component,value} of this.changes){
   if(!Number.isInteger(component)||component<0||component>=offsets.length||seen.has(component)||!Number.isFinite(value)||Math.abs(value-before[component])>limit)throw Error("Invalid, duplicate or excessive keyform movement");
   seen.add(component);after[component]=value;
  }
  if(this.before&&(before.length!==this.before.length||before.some((v,i)=>v!==this.before![i])))throw Error("Keyform changed");
  for(let i=0;i<after.length;i++)offsets[i]=after[i];
  try{doc.toIkiModel();}catch(e){for(let i=0;i<before.length;i++)offsets[i]=before[i];throw e;}
  this.before??=before;this.after=after;
 }
 invert(doc:EditorDocument){
  const offsets=keyInfo(doc.getModel(),this.target)?.frames[this.frame]?.offsets;
  if(!offsets||!this.before||!this.after||offsets.length!==this.after.length||offsets.some((v,i)=>v!==this.after![i]))throw Error("Keyform undo target changed");
  for(let i=0;i<this.before.length;i++)offsets[i]=this.before[i];
 }
}
export class SetKeyPoint extends SetKeyPoints{
 readonly label="Edit existing keyform point";
 constructor(target:KeyTarget,frame:number,component:number,value:number){super(target,frame,[{component,value}]);}
}
