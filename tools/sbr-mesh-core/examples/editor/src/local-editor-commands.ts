import {reviewFoldPolicy} from "./sbr-fold-policy";
import {reviewView} from "./sbr-review-framing";
// Local editor proof only. Never advertise as a remotely callable Hub operation.
import {EditorDocument,SetPartTransform,SetPartWidth,SetPartHeight,SetPartOrder,SetDeformerTransform,SetDeformerPivot,SetPartDeformer,SetDeformerParent,type EditCommand,type EditTransformChannel,type DeformerTransformChannel} from "@ikijs/editor";
import type {IkiModel,IkiPart,IkiExpression,IkiMotionClip,IkiMotionCurve} from "@ikijs/format";
import {pngSize,LIMITS,splitTextureBudget} from "./sbr-limits.mjs";
import {checkFolds,foldPoses,landParts,motionTransferFrames,curveSlopes,sampleCurve,IkiMotion,ParameterStore} from "@ikijs/engine";
import {useEditorStore} from "./store";
import {validateSbrDocument} from "./sbr-model-import";
import {SetKeyPoint,SetKeyPoints,keyInfo,keyTargets,type KeyTarget} from "./keyform-edit";
import {SetChainSegment,TunePhysicsBatch} from "./chain-edit";
import {AddHangingChain} from "./chain-author";
import {landingParameterIds,motionInteractionPoses,maskEditState,sharedMaskGroup,moveLayerBlock,customExpressionFromPose,partialKeyforms,edgeSubdivision,transferEdgeAttributes,rectangularCoverage,agentModelReviewPlan,bakeAccessoryAttachment,isFlexibleAccessory,motionBrushWeights,mirroredBrushPoint,transferPartMotion,transferPartGridMotion,connectedMotionBrushWeights,suggestInterpolatedSeamLinks,rigResourceAudit,hairEmptyMarginPlan,localFoldRepairCandidate,eyeRepairGroup,type SeamMotionLink} from "./rig-quality.mjs";
import {supplementalSwayFrames,supplementalSwayHasRoom,secondaryMotionPoses,reviewRigQuality} from "./sbr-bounded-rig";
const ops=["mesh.point","mesh.refine","mesh.coarsen","part.transform","part.width","part.height","part.order","deformer.transform","deformer.pivot","part.attach","deformer.parent","keyform.point","physics.segment","physics.chain"] as const;
// Agent-only local catalog. Do not extend the Android legacy/native allowlist.
const advancedAgentOps=["mesh.refine_layer","keyform.rebuild","keyform.motion_weight","part.mask","part.blend","part.mask_group_order","part.attachment","part.sway"] as const;
const detailedAgentOps=["mesh.points","mesh.smooth","keyform.points"] as const;
const transferAgentOps=["keyform.transfer","keyform.transfer_grid"] as const;
const templateAgentOps=["keyform.transfer_batch","keyform.create"] as const;
const poseAgentOps=["parameter.create","keyform.create2d","keyform.pose_batch"] as const;
const physicsAgentOps=["physics.tune_batch"] as const;
const motionAgentOps=["motion.set_clip","motion.delete_clip"] as const;
const agentOps=[...ops,...advancedAgentOps,...detailedAgentOps,...transferAgentOps,...templateAgentOps,...poseAgentOps,...physicsAgentOps,...motionAgentOps] as const;
const session=crypto.randomUUID();
function obj(v:unknown):Record<string,unknown>{if(!v||typeof v!=="object"||Array.isArray(v))throw Error("Expected object");return v as Record<string,unknown>;}
function exact(v:Record<string,unknown>,keys:string[]){if(Object.keys(v).length!==keys.length||keys.some(k=>!Object.prototype.hasOwnProperty.call(v,k)))throw Error("Unexpected fields");}
function id(v:unknown){if(typeof v!=="string"||!v.length||v.length>128)throw Error("Invalid ID");return v;}
function num(v:unknown,min:number,max:number){if(typeof v!=="number"||!Number.isFinite(v)||v<min||v>max)throw Error("Invalid number");return v;}
function int(v:unknown,min:number,max:number){const n=num(v,min,max);if(!Number.isSafeInteger(n))throw Error("Expected integer");return n;}
function one<T extends string>(v:unknown,values:readonly T[]):T{if(typeof v!=="string"||!values.includes(v as T))throw Error("Unknown field");return v as T;}
function channelValue(field:string,v:unknown){return field==="opacity"?num(v,0,1):field==="scaleX"||field==="scaleY"?num(v,.05,20):field==="rotation"?num(v,-360,360):num(v,-16384,16384);}
// A rest-point edit preserves vertex order, all UVs and every authored offset.
// Never use SetPartMesh to replace topology beneath existing keyforms.
export type MeshMove={point:number;dx:number;dy:number};
// Simultaneous moves: validate every affected triangle against the original,
// not against a sequence of intermediate edits. UVs and keyforms never change.
export class MoveMeshPoints implements EditCommand{
 readonly label:string="Move existing mesh points";
 private before?:number[];private after?:number[];
 constructor(private partId:string,private moves:MeshMove[]){this.moves=moves.map(m=>({...m}));}
 apply(doc:EditorDocument){
  const mesh=doc.findPart(this.partId).mesh;
  if(!mesh||mesh.vertices.length>8192||!this.moves.length||this.moves.length>64)throw Error("Mesh point budget");
  const before=mesh.vertices.slice(),after=before.slice(),selected=new Set<number>();
  for(const {point,dx,dy} of this.moves){
   if(!Number.isSafeInteger(point)||point<0||point*2+1>=before.length||selected.has(point)||!Number.isFinite(dx)||!Number.isFinite(dy)||Math.hypot(dx,dy)>.025||(!dx&&!dy))throw Error("Invalid, duplicate or excessive mesh movement");
   selected.add(point);after[point*2]+=dx;after[point*2+1]+=dy;
   if(!Number.isFinite(after[point*2])||!Number.isFinite(after[point*2+1])||(after[point*2]===before[point*2]&&after[point*2+1]===before[point*2+1]))throw Error("No mesh movement");
  }
  if(this.before&&(before.length!==this.before.length||before.some((v,i)=>v!==this.before![i])))throw Error("Mesh changed");
  const area=(v:number[],a:number,b:number,c:number)=>(v[b*2]-v[a*2])*(v[c*2+1]-v[a*2+1])-(v[b*2+1]-v[a*2+1])*(v[c*2]-v[a*2]);
  const touched=new Set<number>();
  for(let k=0;k<mesh.indices.length;k+=3){
   const a=mesh.indices[k],b=mesh.indices[k+1],c=mesh.indices[k+2];
   if(![a,b,c].some(i=>selected.has(i)))continue;
   for(const i of [a,b,c])if(selected.has(i))touched.add(i);
   const old=area(before,a,b,c),next=area(after,a,b,c);
   if(!Number.isFinite(old)||!Number.isFinite(next)||Math.abs(old)<1e-10||next/old<.25)throw Error("Mesh triangle would flip or collapse");
  }
  if(touched.size!==selected.size)throw Error("Unused vertex");
  this.before??=before;this.after=after;
  for(let i=0;i<after.length;i++)mesh.vertices[i]=after[i];
 }
 invert(doc:EditorDocument){
  const mesh=doc.findPart(this.partId).mesh;
  if(!mesh||!this.before||!this.after||mesh.vertices.length!==this.after.length||mesh.vertices.some((v,i)=>v!==this.after![i]))throw Error("Mesh undo target changed");
  for(let i=0;i<this.before.length;i++)mesh.vertices[i]=this.before[i];
 }
}
export class MoveMeshPoint extends MoveMeshPoints{
 readonly label="Move existing mesh point";
 constructor(partId:string,point:number,dx:number,dy:number){super(partId,[{point,dx,dy}]);}
}
// One bounded Laplacian relaxation step, only explicit interior vertices.
// Boundary is locked and all moves are computed from the same original mesh.
export function smoothMeshPoints(model:IkiModel,partId:string,points:number[],strength:number){
 const mesh=model.parts.find(p=>p.id===partId)?.mesh;
 if(!mesh||mesh.vertices.length>8192||mesh.indices.length>24576||!points.length||points.length>64||new Set(points).size!==points.length||!Number.isFinite(strength)||strength<=0||strength>1)throw Error("Invalid smooth selection");
 const edges=new Map<string,{a:number;b:number;count:number}>(),neighbors=new Map<number,Set<number>>();
 const add=(a:number,b:number)=>{
  const x=Math.min(a,b),y=Math.max(a,b),key=x+":"+y;
  const e=edges.get(key);if(e)e.count++;else edges.set(key,{a:x,b:y,count:1});
  if(!neighbors.has(a))neighbors.set(a,new Set());if(!neighbors.has(b))neighbors.set(b,new Set());
  neighbors.get(a)!.add(b);neighbors.get(b)!.add(a);
 };
 for(let i=0;i<mesh.indices.length;i+=3){const a=mesh.indices[i],b=mesh.indices[i+1],c=mesh.indices[i+2];add(a,b);add(b,c);add(c,a);}
 const boundary=new Set<number>();
 for(const e of edges.values()){if(e.count>2)throw Error("Non-manifold mesh");if(e.count===1){boundary.add(e.a);boundary.add(e.b);}}
 const moves:MeshMove[]=[];
 for(const point of points){
  const n=neighbors.get(point);
  if(!Number.isSafeInteger(point)||point<0||point*2+1>=mesh.vertices.length||boundary.has(point)||!n||n.size<3)throw Error("Smooth requires interior vertices");
  let x=0,y=0;for(const i of n){x+=mesh.vertices[i*2];y+=mesh.vertices[i*2+1];}
  let dx=(x/n.size-mesh.vertices[point*2])*strength,dy=(y/n.size-mesh.vertices[point*2+1])*strength;
  const d=Math.hypot(dx,dy);if(d<1e-10)continue;
  if(d>.025){dx*=.025/d;dy*=.025/d;}
  moves.push({point,dx,dy});
 }
 if(!moves.length)throw Error("Selected mesh is already smooth");
 return new MoveMeshPoints(partId,moves);
}
export function meshPointPoses(model:IkiModel,partId:string){
 const part=model.parts.find(p=>p.id===partId);
 if(!part?.mesh)throw Error("Mesh not found");
 const parents=new Set<string>();let parent=part.deformer;
 while(parent){if(parents.has(parent))throw Error("Deformer cycle");parents.add(parent);parent=model.deformers?.find(d=>d.id===parent)?.parent;}
 const poses=new Map<string,Record<string,number>>();
 const targets=keyTargets(model).filter(t=>t.kind==="part"?t.id===partId:parents.has(t.id));
 // Do not skip large authored targets that keyInfo cannot represent.
 const nodes=[part,...(model.deformers??[]).filter(d=>d.kind==="warp"&&parents.has(d.id))];
 let expected=0;
 for(const node of nodes)if("warps" in node||"warp2d" in node){
  const n=node as {warps?:unknown[];warp2d?:unknown};expected+=(n.warps?.length??0)+(n.warp2d?1:0);
 }
 if(targets.length!==expected)throw Error("Authored mesh exceeds safe review budget");
 for(const t of targets){
  const info=keyInfo(model,t);if(!info)throw Error("Authored keyform exceeds safe review budget");
  for(const pose of info.poses)poses.set(JSON.stringify(Object.entries(pose).sort()),pose);
 }
 return [...poses.values()];
}
// Add an interior vertex to one triangle, retaining every original vertex,
// UV, boundary edge, parameter and authored offset. Nonlinear warp children
// additionally need a landing equivalence proof before the edit is committed.
type MeshState=Pick<IkiPart,"mesh"|"warps"|"warp2d">;
function meshState(p:IkiPart):MeshState{return {mesh:p.mesh,warps:p.warps,warp2d:p.warp2d};}
function installMesh(p:IkiPart,s:MeshState){p.mesh=s.mesh;if(s.warps===undefined)delete p.warps;else p.warps=s.warps;if(s.warp2d===undefined)delete p.warp2d;else p.warp2d=s.warp2d;}
/** A centroid subdivision has identical affine interpolation by construction.
 * For directly warped geometry, the bilinear grid may move the centroid away
 * from the original rendered triangle. Compare the real engine landing before
 * mutation, across authored stops and the pinned engine's combined poses.
 * This is a bounded sampled proof, not continuous-parameter equivalence. */
function proveSubdivision(model:IkiModel,part:IkiPart,coarse:MeshState,fine:MeshState,ids:number[],centroid:number){
 const direct=model.deformers?.find(d=>d.id===part.deformer)?.kind==="warp";
 const protectedMask=!!part.clip||!!part.occlusion||model.parts.some(p=>p.clip?.masks.includes(part.id)||p.occlusion?.by.includes(part.id));
 if(!direct&&!protectedMask)return;
 const a=coarse.mesh,b=fine.mesh;
 if(!a||!b||b.vertices.length!==a.vertices.length+2)throw Error("Subdivision proof topology");
 // Bound the model's authored data before enumerating; retain the same
 // safety cap. The landing of this part cannot read a sibling's parameters.
 let authored=0;
 for(const node of [...model.parts,...(model.deformers??[]).filter(d=>d.kind==="warp")]){
  if("warps" in node)for(const warp of node.warps??[])authored+=warp.keyforms.length;
  if("warp2d" in node&&node.warp2d)authored+=node.warp2d.keyforms2d.length;
  if(authored>8192)throw Error("Subdivision proof exceeds authored pose budget");
 }
 const relevant=landingParameterIds(model,part);
 // Preserve all lattice definitions for foldPoses, but generate angle
 // combinations only for drivers capable of moving the edited vertices.
 const scoped={...model,parameters:model.parameters.filter(p=>relevant.has(p.id))};
 const poses=new Map<string,Record<string,number>>();
 const add=(values:Record<string,number>)=>{
  const key=JSON.stringify(Object.entries(values).sort(([x],[y])=>x.localeCompare(y)));
  if(!poses.has(key)){if(poses.size>=2048)throw Error("Subdivision pose budget exceeded");poses.set(key,values);}
 };
 for(const pose of foldPoses(scoped))add(pose.values);
 // Preserve projections of lattices that share only one relevant axis.
 // Their intermediate key stops may matter even if their second axis does not.
 for(const node of model.parts){
  const w=node.warp2d;if(!w)continue;
  if(relevant.has(w.parameter)&&!relevant.has(w.parameterY))for(const x of w.valuesX)add({[w.parameter]:x});
  if(relevant.has(w.parameterY)&&!relevant.has(w.parameter))for(const y of w.valuesY)add({[w.parameterY]:y});
 }
 for(const values of meshPointPoses(model,part.id))add(values);
 // Include relevant declared parameter midpoints in addition to key stops.
 for(const p of scoped.parameters)if(p.min!==p.max)add({[p.id]:(p.min+p.max)/2});
 const candidate=(state:MeshState):IkiModel=>({...model,parts:model.parts.map(p=>p===part?{...p,...state}:p)});
 const coarseModel=candidate(coarse),fineModel=candidate(fine);
 const oldIndex=(i:number)=>i>centroid?i-1:i;
 const tol=protectedMask?.002:.01;
 for(const values of poses.values()){
  const before=landParts(coarseModel,values,[part.id]).get(part.id),after=landParts(fineModel,values,[part.id]).get(part.id);
  if(!before||!after||before.length!==a.vertices.length||after.length!==b.vertices.length)throw Error("Subdivision landing unavailable");
  for(let i=0;i<b.vertices.length/2;i++){
   const x=i===centroid?ids.reduce((s,j)=>s+before[oldIndex(j)*2],0)/3:before[oldIndex(i)*2];
   const y=i===centroid?ids.reduce((s,j)=>s+before[oldIndex(j)*2+1],0)/3:before[oldIndex(i)*2+1];
   const error=Math.hypot(after[i*2]-x,after[i*2+1]-y);
   if(!Number.isFinite(error)||error>tol)throw Error("Subdivision changes rendered warp/mask geometry; choose a smaller triangle or keep existing topology");
  }
 }
}
export class RefineMeshTriangle implements EditCommand{
 readonly label="Refine one mesh triangle";
 private before?:MeshState;private after?:MeshState;private baseBefore?:number[];private baseAfter?:number[];
 constructor(private partId:string,private triangle:number){}
 apply(doc:EditorDocument){
  const p=doc.findPart(this.partId),m=doc.getModel(),mesh=p.mesh;
  if(!mesh||mesh.vertices.length>=8192||mesh.indices.length>24570||!Number.isSafeInteger(this.triangle)||this.triangle<0||this.triangle*3+2>=mesh.indices.length)throw Error("Triangle or mesh budget");
  if(this.after){
   const at=this.triangle*3,ids=mesh.indices.slice(at,at+3);
   proveSubdivision(m,p,meshState(p),this.after,ids,mesh.vertices.length/2);
   installMesh(p,structuredClone(this.after));doc.restoreBaseMeshUvs(p.id,this.baseAfter?.slice());return;
  }
  const at=this.triangle*3,ids=mesh.indices.slice(at,at+3),[a,b,c]=ids;
  if(new Set(ids).size!==3)throw Error("Degenerate triangle");
  const x=(i:number)=>mesh.vertices[i*2],y=(i:number)=>mesh.vertices[i*2+1];
  if(Math.abs((x(b)-x(a))*(y(c)-y(a))-(y(b)-y(a))*(x(c)-x(a)))<1e-10)throw Error("Degenerate triangle");
  const add=(array:number[])=>{
   if(array.length!==mesh.vertices.length)throw Error("Mesh attribute count mismatch");
   return [...array,ids.reduce((s,i)=>s+array[i*2],0)/3,ids.reduce((s,i)=>s+array[i*2+1],0)/3];
  };
  const n=mesh.vertices.length/2,before=structuredClone(meshState(p)),after=structuredClone(before);
  after.mesh={vertices:add(mesh.vertices),uvs:add(mesh.uvs),indices:[...mesh.indices.slice(0,at),a,b,n,b,c,n,c,a,n,...mesh.indices.slice(at+3)]};
  for(const warp of after.warps??[])for(const frame of warp.keyforms)frame.offsets=add(frame.offsets);
  if(after.warp2d)for(const frame of after.warp2d.keyforms2d)frame.offsets=add(frame.offsets);
  const base=doc.captureBaseMeshUvs(p.id);doc.restoreBaseMeshUvs(p.id,base);
  if(!base)throw Error("Base UV history unavailable");
  const baseAfter=add(base);
  proveSubdivision(m,p,before,after,ids,n);
  this.before=before;this.after=after;this.baseBefore=base.slice();this.baseAfter=baseAfter;
  installMesh(p,structuredClone(after));doc.restoreBaseMeshUvs(p.id,baseAfter.slice());
 }
 invert(doc:EditorDocument){
  if(!this.before||!this.baseBefore)throw Error("Mesh refinement history missing");
  installMesh(doc.findPart(this.partId),structuredClone(this.before));doc.restoreBaseMeshUvs(this.partId,this.baseBefore.slice());
 }
}
// Only reverse a centroid subdivision when all attributes, including every
// authored offset, still interpolate exactly. Never delete arbitrary vertices.
export class CoarsenMeshPoint implements EditCommand{
 readonly label="Remove redundant interior mesh point";
 private before?:MeshState;private baseBefore?:number[];
 constructor(private partId:string,private point:number){}
 apply(doc:EditorDocument){
  const p=doc.findPart(this.partId),m=doc.getModel(),mesh=p.mesh,n=this.point;
  if(!mesh||mesh.vertices.length>8192||mesh.indices.length>24576||!Number.isSafeInteger(n)||n<0||n*2+1>=mesh.vertices.length)throw Error("Mesh point unavailable");

  const hits:number[]=[];
  for(let j=0;j<mesh.indices.length;j+=3)if(mesh.indices.slice(j,j+3).includes(n))hits.push(j);
  if(hits.length!==3||hits[1]!==hits[0]+3||hits[2]!==hits[0]+6)throw Error("Only redundant interior subdivision points can be removed");
  const at=hits[0],[a,b,k,b2,c,k2,c2,a2,k3]=mesh.indices.slice(at,at+9);
  if(k!==n||k2!==n||k3!==n||b2!==b||c2!==c||a2!==a||new Set([a,b,c,n]).size!==4)throw Error("Not a reversible centroid subdivision");
  const remove=(arr:number[])=>{
   if(arr.length!==mesh.vertices.length)throw Error("Attribute count mismatch");
   for(let i=0;i<2;i++){
    const want=(arr[a*2+i]+arr[b*2+i]+arr[c*2+i])/3;
    if(!Number.isFinite(want)||Math.abs(arr[n*2+i]-want)>1e-9*Math.max(1,Math.abs(want)))throw Error("Point has independent geometry, UV or keyform edits");
   }
   return [...arr.slice(0,n*2),...arr.slice(n*2+2)];
  };
  const before=structuredClone(meshState(p)),after=structuredClone(before),remap=(v:number)=>v>n?v-1:v;
  after.mesh={vertices:remove(mesh.vertices),uvs:remove(mesh.uvs),indices:[...mesh.indices.slice(0,at),a,b,c,...mesh.indices.slice(at+9)].map(remap)};
  for(const warp of after.warps??[])for(const frame of warp.keyforms)frame.offsets=remove(frame.offsets);
  if(after.warp2d)for(const frame of after.warp2d.keyforms2d)frame.offsets=remove(frame.offsets);
  const base=doc.captureBaseMeshUvs(p.id);doc.restoreBaseMeshUvs(p.id,base);if(!base)throw Error("Base UV history unavailable");
  const baseAfter=remove(base);
  proveSubdivision(m,p,after,before,[a,b,c],n);
  this.before=before;this.baseBefore=base.slice();
  installMesh(p,structuredClone(after));doc.restoreBaseMeshUvs(p.id,baseAfter.slice());
 }
 invert(doc:EditorDocument){
  if(!this.before||!this.baseBefore)throw Error("Mesh history unavailable");
  installMesh(doc.findPart(this.partId),structuredClone(this.before));doc.restoreBaseMeshUvs(this.partId,this.baseBefore.slice());
 }
}
// Invert only a small local displacement through the actual renderer landing.
// A finite-difference Jacobian handles matrix/warp chains without duplicating
// their math; reject singular or non-linear drops rather than guessing.
export function meshDropDelta(model:IkiModel,params:Record<string,number>,partId:string,point:number,dx:number,dy:number){
 const part=model.parts.find(p=>p.id===partId),mesh=part?.mesh;
 if(!part||!mesh||!Number.isSafeInteger(point)||point<0||point*2+1>=mesh.vertices.length||!Number.isFinite(dx)||!Number.isFinite(dy))throw Error("Invalid mesh drop");
 const i=point*2;
 const land=(u:number,v:number)=>{
  const vertices=mesh.vertices.slice();vertices[i]+=u;vertices[i+1]+=v;
  const candidate={...model,parts:model.parts.map(p=>p===part?{...p,mesh:{...mesh,vertices}}:p)};
  const pts=landParts(candidate,params,[partId]).get(partId);
  if(!pts||!Number.isFinite(pts[i])||!Number.isFinite(pts[i+1]))throw Error("Mesh projection unavailable");
  return [pts[i],pts[i+1]];
 };
 const h=.0005,o=land(0,0),x=land(h,0),y=land(0,h);
 const a=(x[0]-o[0])/h,b=(x[1]-o[1])/h,c=(y[0]-o[0])/h,d=(y[1]-o[1])/h,det=a*d-b*c;
 if(!Number.isFinite(det)||Math.abs(det)<1e-6)throw Error("Mesh point cannot be moved at this pose");
 const u=(d*dx-c*dy)/det,v=(a*dy-b*dx)/det;
 if(Math.hypot(u,v)>.025)throw Error("Move a shorter distance per drag");
 const next=land(u,v);
 if(Math.hypot(next[0]-o[0]-dx,next[1]-o[1]-dy)>Math.max(.05,Math.hypot(dx,dy)*.05))throw Error("Nonlinear mesh drop; use a smaller movement or neutral pose");
 return {dx:u,dy:v};
}
export function applyCanvasMeshEdit(partId:string,revision:number,edit:{type:"mesh.point";point:number;dx:number;dy:number}|{type:"mesh.refine";triangle:number}|{type:"mesh.coarsen";point:number}){
 const bridge=(window as unknown as {sbrIkiLocalCommand?:(input:unknown)=>{ok:boolean;error?:string}}).sbrIkiLocalCommand;
 if(!bridge)throw Error("Local mesh editor unavailable");
 const result=bridge({op:"apply",session,revision,edit:{...edit,id:partId}});
 if(!result.ok)throw Error(result.error??"Mesh edit rejected");
}
// Explicitly replace ONLY the generated sway channel. Other hand-authored
// channels, springs, topology, UVs and the rest transform remain unchanged.
export function canRebuildSupplementalSway(model:IkiModel,part:IkiPart){
 const parameter="SbrSway_"+part.id,warp=part.warps?.find(w=>w.parameter===parameter);
 const p=model.parameters.find(p=>p.id===parameter);
 const spring=model.physics?.find(r=>r.id==="sbrSpring_"+part.id&&r.output.parameter===parameter);
 return !!(part.id.startsWith("extra_")&&part.mesh&&part.mesh.vertices.length<=8192&&p?.min===-1&&p.max===1&&p.default===0&&spring&&warp&&warp.keyforms.length===3&&warp.keyforms.every((f,i)=>f.value===i-1&&f.offsets.length===part.mesh!.vertices.length)&&supplementalSwayHasRoom(model,part,warp.keyforms));
}
export class RebuildSupplementalSway implements EditCommand{
 readonly label="Rebuild supplemental sway anchor";
 private before?:NonNullable<IkiPart["warps"]>[number]["keyforms"];
 constructor(private partId:string,private root:number,private strength:number){}
 apply(doc:EditorDocument){
  const p=doc.findPart(this.partId);
  if(!canRebuildSupplementalSway(doc.getModel(),p))throw Error("No eligible generated sway channel");
  const warp=p.warps!.find(w=>w.parameter==="SbrSway_"+p.id)!;
  const frames=supplementalSwayFrames(p,this.root,this.strength);
  if(!supplementalSwayHasRoom(doc.getModel(),p,frames))throw Error("Sway exceeds body warp room");
  this.before=structuredClone(warp.keyforms);
  warp.keyforms=frames;
 }
 invert(doc:EditorDocument){
  const warp=doc.findPart(this.partId).warps?.find(w=>w.parameter==="SbrSway_"+this.partId);
  if(!warp||!this.before)throw Error("Sway history unavailable");
  warp.keyforms=structuredClone(this.before);
 }
}
const HEAD_FOLLOW=["ParamAngleX","ParamAngleY"];
const plainHeadMesh=(p:IkiPart)=>p.deformer==="headDeformer"&&!!p.mesh&&p.mesh.vertices.length<=1250&&!p.warp2d&&!p.bindings?.length&&(p.transform.rotation??0)===0&&(p.transform.scaleX??1)===1&&(p.transform.scaleY??1)===1;
export function canBakeAttachment(model:IkiModel,p:IkiPart){
 return model.generator?.tool==="SBR Iki Editor"&&isFlexibleAccessory(p.id)&&!p.id.startsWith("extra_body_")&&plainHeadMesh(p)&&!p.clip&&!p.occlusion&&!model.parts.some(q=>q.clip?.masks.includes(p.id)||q.occlusion?.by.includes(p.id))&&(p.warps??[]).every(w=>HEAD_FOLLOW.includes(w.parameter)||w.parameter==="SbrSway_"+p.id)&&HEAD_FOLLOW.every(id=>model.parameters.some(v=>v.id===id&&v.default===0));
}
export function attachmentParents(model:IkiModel){
 return model.parts.filter(p=>["face","hair_front","hair_back"].includes(p.id)&&plainHeadMesh(p)&&HEAD_FOLLOW.every(id=>p.warps?.some(w=>w.parameter===id&&w.keyforms.some(f=>f.value===0&&f.offsets.every(v=>v===0)))));
}
export class BakeAccessoryAttachment implements EditCommand{
 readonly label="Bake accessory attachment";
 private before?:{warps:IkiPart["warps"]};
 constructor(private targetId:string,private parentId:string,private strength:number,private weighted:boolean){}
 apply(doc:EditorDocument){
  const m=doc.getModel(),p=doc.findPart(this.targetId),source=attachmentParents(m).find(q=>q.id===this.parentId);
  if(!source||!canBakeAttachment(m,p))throw Error("Choose compatible generated head accessory and parent");
  const next=bakeAccessoryAttachment(source,p,HEAD_FOLLOW,this.strength,this.weighted);
  const candidate={...m,parts:m.parts.map(q=>q===p?{...p,warps:next}:q)};
  const a=landParts(m,{},[p.id]).get(p.id),b=landParts(candidate,{},[p.id]).get(p.id);
  if(!a||!b||a.length!==b.length||a.some((v,i)=>!Number.isFinite(b[i])||Math.abs(v-b[i])>.002))throw Error("Attachment changes neutral pose");
  // Bounded head grid plus independent sway extremes; compare actual full
  // model landing before changing the editor document.
  const axes=HEAD_FOLLOW.map(id=>m.parameters.find(v=>v.id===id)!);
  const samples=axes.map(v=>[v.min,(v.min+v.default)/2,v.default,(v.default+v.max)/2,v.max]);
  const poses:{name:string;values:Record<string,number>}[]=[];
  const sway=m.parameters.find(v=>v.id==="SbrSway_"+p.id);
  for(const x of samples[0])for(const y of samples[1])for(const v of sway?[sway.min,sway.default,sway.max]:[0]){
   const values:Record<string,number>={[HEAD_FOLLOW[0]]:x,[HEAD_FOLLOW[1]]:y};if(sway)values[sway.id]=v;
   poses.push({name:"attachment:"+poses.length,values});
  }
  const report=checkFolds(candidate,{poses,...reviewFoldPolicy(candidate)});
  if(report.offenders.length)throw Error("Attachment fold gate: "+report.offenders.length);
  this.before??={warps:structuredClone(p.warps)};
  p.warps=next;
 }
 invert(doc:EditorDocument){
  if(!this.before)throw Error("Attachment history missing");
  const p=doc.findPart(this.targetId);
  if(this.before.warps===undefined)delete p.warps;else p.warps=structuredClone(this.before.warps);
 }
}
export type MotionTransferJob={source:string;target:string;parameter:string;mode:"seam"|"surface";links:SeamMotionLink[];strength:number;replace:boolean};
function seamLandingGap(a:ArrayLike<number>,b:ArrayLike<number>,link:SeamMotionLink){
 const x=link.source*2,y=link.target*2,end=link.sourceEnd,weight=link.fraction;
 const ax=end===undefined?a[x]:a[x]*(1-weight!)+a[end*2]*weight!;
 const ay=end===undefined?a[x+1]:a[x+1]*(1-weight!)+a[end*2+1]*weight!;
 return Math.hypot(ax-b[y],ay-b[y+1]);
}
// Plan against a disposable candidate. The document is untouched until every
// requested transfer, neutral landing and combined sampled fold gate succeeds.
function planPartMotion(m:IkiModel,job:MotionTransferJob){
  const p=m.parts.find(v=>v.id===job.target),source=m.parts.find(v=>v.id===job.source),driver=m.parameters.find(v=>v.id===job.parameter);
  if(!p||!source)throw Error("Transfer part missing");
  const protectedPart=(q:IkiPart)=>!!q.clip||!!q.occlusion||m.parts.some(v=>v.clip?.masks.includes(q.id)||v.occlusion?.by.includes(q.id));
  // First increment: independent non-mask siblings; no new parameter or
  // physics output manipulation. Source and target are never reparented.
  if(!driver||protectedPart(p)||protectedPart(source)||m.physicsChains?.some(c=>c.segments.some(s=>s.output.parameter===driver.id)))throw Error("Unsupported transfer driver or mask dependency");
  const framesSpace=motionTransferFrames(m,source,p);
  const next=transferPartMotion(source,p,driver.id,driver.default,job.mode,job.links,job.strength,job.replace,framesSpace);
  if(JSON.stringify(next)===JSON.stringify(p.warps))throw Error("Motion is unchanged");
  const candidate={...m,parts:m.parts.map(q=>q===p?{...p,warps:next}:q)};
  const ids=[p.id,source.id],a=landParts(m,{},ids),b=landParts(candidate,{},ids);
  for(const id of ids){const old=a.get(id),now=b.get(id);if(!old||!now||old.length!==now.length||old.some((v,i)=>!Number.isFinite(now[i])||Math.abs(v-now[i])>.002))throw Error("Transfer changes neutral landing");}
  const poses=new Map<string,Record<string,number>>();
  const add=(values:Record<string,number>)=>{const key=JSON.stringify(Object.entries(values).sort());if(!poses.has(key)){if(poses.size>=512)throw Error("Transfer pose budget");poses.set(key,values);}};
  add({});for(const part of [p,source])for(const values of meshPointPoses(m,part.id))add(values);
  const frames=next.find(w=>w.parameter===driver.id)!.keyforms;
  const values=frames.flatMap((f,i)=>i?[(frames[i-1].value+f.value)/2,f.value]:[f.value]);
  for(const v of values){
   const pose={[driver.id]:v};add(pose);
   if(job.mode==="seam"&&job.strength===1&&job.links.some(l=>l.weight===1)){
    const landed=landParts(candidate,pose,ids),sv=landed.get(source.id),tv=landed.get(p.id);
    if(!sv||!tv)throw Error("Seam landing unavailable");
    for(const l of job.links)if(l.weight===1&&seamLandingGap(sv,tv,l)>.06)throw Error("Seam landing differs");
   }
  }
  // Include the newly transferred channel and existing sibling/parent
  // drivers at combined extrema, rather than inspecting isolated keys only.
  const edited=candidate.parts.find(q=>q.id===p.id)!;
  for(const values of motionInteractionPoses(candidate,edited,[driver.id]))add(values);
  for(const values of motionInteractionPoses(candidate,source,[driver.id]))add(values);
  if(framesSpace&&job.mode==="seam"&&job.strength===1&&job.links.some(l=>l.weight===1))for(const pose of poses.values()){
   const landed=landParts(candidate,pose,ids),sv=landed.get(source.id),tv=landed.get(p.id);
   if(!sv||!tv||job.links.some(l=>l.weight===1&&seamLandingGap(sv,tv,l)>.06))throw Error("Cross-deformer seam landing differs");
  }
  const report=checkFolds(candidate,{poses:[...poses.values()].map((values,i)=>({name:"transfer:"+i,values})),...reviewFoldPolicy(candidate)});
  if(report.offenders.length)throw Error("Transfer fold gate");
  return next;
}
/** Read-only measured seam gap across authored stops and midpoints. */
export function reviewSeamMotion(m:IkiModel,sourceId:string,targetId:string,parameters:string[],links:MotionTransferJob["links"]){
 const a=m.parts.find(p=>p.id===sourceId),b=m.parts.find(p=>p.id===targetId);
 if(!a?.mesh||!b?.mesh||a===b||!links.length||links.length>64||!parameters.length||parameters.length>8)throw Error("Seam review budget");
 const used=new Set<number>();
 for(const l of links){if(!Number.isSafeInteger(l.source)||!Number.isSafeInteger(l.target)||l.source<0||l.target<0||l.source*2+1>=a.mesh.vertices.length||l.target*2+1>=b.mesh.vertices.length||used.has(l.target))throw Error("Invalid seam link");
  if(l.sourceEnd!==undefined||l.fraction!==undefined){
   if(l.sourceEnd===undefined||!Number.isSafeInteger(l.sourceEnd)||l.sourceEnd<0||l.sourceEnd*2+1>=a.mesh.vertices.length||l.sourceEnd===l.source||l.fraction===undefined||!Number.isFinite(l.fraction)||l.fraction<=0||l.fraction>=1)throw Error("Invalid interpolated seam link");
  }
  used.add(l.target);}
 const unique=new Map<string,Record<string,number>>();
 const add=(pose:Record<string,number>)=>{
  const normalized=Object.fromEntries(Object.entries(pose).filter(([id,v])=>m.parameters.find(p=>p.id===id)?.default!==v));
  const key=JSON.stringify(Object.entries(normalized).sort());
  if(!unique.has(key)){if(unique.size>=512)throw Error("Seam sample budget");unique.set(key,normalized);}
 };
 add({});
 const drivers=[];
 for(const id of new Set(parameters)){
  const d=m.parameters.find(p=>p.id===id),w=a.warps?.find(w=>w.parameter===id);
  if(!d||!w)throw Error("Seam channel unavailable");
  drivers.push(d);
  const target=b.warps?.find(w=>w.parameter===id);
  const stops=[...new Set([d.min,d.default,d.max,...w.keyforms.map(f=>f.value),...(target?.keyforms.map(f=>f.value)??[])])].sort((a,b)=>a-b);
  for(let i=0;i<stops.length;i++){if(i)add({[id]:(stops[i]+stops[i-1])/2});add({[id]:stops[i]});}
 }
 // Coupled extrema catch gaps which isolated channel tests can miss.
 for(let i=0;i<drivers.length;i++)for(let j=i+1;j<drivers.length;j++){
  const x=drivers[i],y=drivers[j];
  for(const u of [x.min,x.max])for(const v of [y.min,y.max])add({[x.id]:u,[y.id]:v});
 }
 const poses=[...unique.values()];
 let worst=0,rest=0,worstPose:Record<string,number>={};
 for(const [i,pose] of poses.entries()){
  const land=landParts(m,pose,[sourceId,targetId]),s=land.get(sourceId),t=land.get(targetId);
  if(!s||!t)throw Error("Seam landing unavailable");
  for(const l of links){const gap=seamLandingGap(s,t,l);if(!Number.isFinite(gap))throw Error("Nonfinite seam gap");if(i===0)rest=Math.max(rest,gap);if(gap>worst){worst=gap;worstPose=pose;}}
 }
 return {links:links.length,poses:poses.length,rest,worst,worstPose};
}
// The same candidate planner serves manual edits and automatic seam repair.
// No writes until the complete candidate passes all existing gates.
function planTransferBatch(m:IkiModel,jobs:MotionTransferJob[]){
  if(!jobs.length||jobs.length>8)throw Error("Transfer batch budget");
  const targets=new Set(jobs.map(j=>j.target)),keys=new Set<string>(),drivers=new Set<string>();
  for(const job of jobs){
   const key=JSON.stringify([job.target,job.parameter]);
   if(targets.has(job.source)||keys.has(key))throw Error("Dependent or duplicate transfer");
   keys.add(key);drivers.add(job.parameter);
  }
  let candidate:IkiModel={...m,parts:m.parts.slice()};
  for(const job of jobs){
   const next=planPartMotion(candidate,job);
   candidate={...candidate,parts:candidate.parts.map(p=>p.id===job.target?{...p,warps:next}:p)};
  }
  const poses: {name:string;values:Record<string,number>}[]=[{name:"transfer-neutral",values:{}}];
  const channels=m.parameters.filter(p=>drivers.has(p.id));
  for(let i=0;i<channels.length;i++)for(let j=i+1;j<channels.length;j++){
   const a=channels[i],b=channels[j];
   for(const x of [a.min,a.max])for(const y of [b.min,b.max])poses.push({name:"transfer-pair:"+poses.length,values:{[a.id]:x,[b.id]:y}});
  }
  if(poses.length>128)throw Error("Combined transfer pose budget");
  const report=checkFolds(candidate,{poses,...reviewFoldPolicy(candidate)});
  if(report.offenders.length)throw Error("Combined transfer fold gate");
  // Ensure full-weight seams also hold at sampled combined driver extrema.
  for(const job of jobs)if(job.mode==="seam"&&job.strength===1&&job.links.some(l=>l.weight===1)){
   for(const {values} of poses){
    const landed=landParts(candidate,values,[job.source,job.target]),a=landed.get(job.source),b=landed.get(job.target);
    if(!a||!b||job.links.some(l=>l.weight===1&&seamLandingGap(a,b,l)>.06))throw Error("Combined seam landing differs");
   }
  }
  return {candidate,targets};
}
/** Read-only repair proposal for exact matching mesh siblings.
 * Refuse ambiguous correspondence, neutral drift, already closed seams,
 * and any candidate that fails the original transfer and fold gates. */
export function previewSeamRepair(m:IkiModel,sourceId:string,targetId:string,parameters:string[]){
 const source=m.parts.find(p=>p.id===sourceId),target=m.parts.find(p=>p.id===targetId);
 if(!source||!target)throw Error("Select source and target");
 const links=suggestInterpolatedSeamLinks(source,target,motionTransferFrames(m,source,target));
 const before=reviewSeamMotion(m,sourceId,targetId,parameters,links);
 if(before.rest>.06)throw Error("Seam must already meet at rest");
 if(before.worst<=.06)throw Error("Matching seam already within tolerance");
 const jobs:MotionTransferJob[]=[];
 for(const parameter of new Set(parameters)){
  // Do not overwrite channels whose matching vertices already agree.
  if(reviewSeamMotion(m,sourceId,targetId,[parameter],links).worst<=.06)continue;
  jobs.push({source:sourceId,target:targetId,parameter,mode:"seam",links,strength:1,replace:true});
 }
 if(!jobs.length)throw Error("Combined-only seam gap needs manual review");
 const {candidate}=planTransferBatch(m,jobs);
 const after=reviewSeamMotion(candidate,sourceId,targetId,parameters,links);
 if(after.rest>before.rest+.002||after.worst>.06||before.worst-after.worst<=.01)throw Error("No safe measurable seam repair");
 return {before,after,jobs,interpolated:links.filter(l=>l.sourceEnd!==undefined).length};
}
export class TransferPartMotionBatch implements EditCommand{
 readonly label:string="Transfer motion channels";
 private before?:{id:string;warps:IkiPart["warps"]}[];
 constructor(private jobs:MotionTransferJob[]){this.jobs=structuredClone(jobs);}
 apply(doc:EditorDocument){
  const {candidate,targets}=planTransferBatch(doc.getModel(),this.jobs);
  this.before??=[...targets].map(id=>({id,warps:structuredClone(doc.findPart(id).warps)}));
  for(const id of targets)doc.findPart(id).warps=candidate.parts.find(p=>p.id===id)!.warps;
 }
 invert(doc:EditorDocument){
  if(!this.before)throw Error("Transfer history missing");
  for(const row of this.before){const p=doc.findPart(row.id);if(row.warps===undefined)delete p.warps;else p.warps=structuredClone(row.warps);}
 }
}
export class TransferPartMotion extends TransferPartMotionBatch{
 readonly label="Transfer part motion";
 constructor(source:string,target:string,parameter:string,mode:"seam"|"surface",links:MotionTransferJob["links"],strength:number,replace:boolean){super([{source,target,parameter,mode,links,strength,replace}]);}
}
// Local-only 2D transfer; uses the existing mesh correspondence, fold and
// neutral landing gates. Never mutate the document during review.
export class TransferPartGridMotion implements EditCommand{
 readonly label="Transfer 2D motion";
 private before?:{grid:IkiPart["warp2d"]};
 constructor(private job:MotionTransferJob){this.job=structuredClone(job);}
 apply(doc:EditorDocument){
  const m=doc.getModel(),p=doc.findPart(this.job.target),source=doc.findPart(this.job.source),grid=source.warp2d;
  const protectedPart=(q:IkiPart)=>!!q.clip||!!q.occlusion||m.parts.some(v=>v.clip?.masks.includes(q.id)||v.occlusion?.by.includes(q.id));
  if(!grid||grid.parameter!==this.job.parameter||protectedPart(p)||protectedPart(source))throw Error("Unsupported grid or mask dependency");
  const active=[grid.parameter,grid.parameterY],owned=new Set([...(m.physics??[]).map(r=>r.output.parameter),...(m.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))]);
  if(active.some(id=>owned.has(id)||!m.parameters.some(d=>d.id===id)))throw Error("Unsupported grid driver");
  const neutral=Object.fromEntries(m.parameters.map(d=>[d.id,d.default]));
  const next=transferPartGridMotion(source,p,neutral,this.job.mode,this.job.links,this.job.strength,this.job.replace,motionTransferFrames(m,source,p));
  if(JSON.stringify(next)===JSON.stringify(p.warp2d))throw Error("Motion is unchanged");
  const edited={...p,warp2d:next},candidate={...m,parts:m.parts.map(q=>q===p?edited:q)};
  doc.validateCandidate(candidate);
  const ids=[source.id,p.id],rest=landParts(m,{},ids),now=landParts(candidate,{},ids);
  for(const id of ids){const a=rest.get(id),b=now.get(id);if(!a||!b||a.length!==b.length||a.some((v,i)=>!Number.isFinite(b[i])||Math.abs(v-b[i])>.002))throw Error("Transfer changes neutral landing");}
  const poses=new Map<string,Record<string,number>>();
  const add=(v:Record<string,number>)=>{const key=JSON.stringify(Object.entries(v).sort());if(!poses.has(key)){if(poses.size>=512)throw Error("Transfer pose budget");poses.set(key,v);}};
  const samples=(vs:number[])=>vs.flatMap((v,i)=>i?[(vs[i-1]+v)/2,v]:[v]);
  add({});for(const q of [source,p])for(const v of meshPointPoses(m,q.id))add(v);
  for(const x of samples(next.valuesX))for(const y of samples(next.valuesY))add({[active[0]]:x,[active[1]]:y});
  for(const q of [source,edited])for(const v of motionInteractionPoses(candidate,q,active))add(v);
  const report=checkFolds(candidate,{poses:[...poses.values()].map((values,i)=>({name:"grid-transfer:"+i,values})),...reviewFoldPolicy(candidate)});
  if(report.offenders.length)throw Error("Transfer fold gate");
  if(this.job.mode==="seam"&&this.job.strength===1&&this.job.links.some(l=>l.weight===1))for(const pose of poses.values()){
   const landed=landParts(candidate,pose,ids),a=landed.get(source.id),b=landed.get(p.id);
   if(!a||!b||this.job.links.some(l=>l.weight===1&&seamLandingGap(a,b,l)>.06))throw Error("Grid seam landing differs");
  }
  this.before??={grid:structuredClone(p.warp2d)};
  p.warp2d=next;
 }
 invert(doc:EditorDocument){
  if(!this.before)throw Error("Grid transfer history missing");
  const p=doc.findPart(this.job.target);
  if(this.before.grid===undefined)delete p.warp2d;else p.warp2d=structuredClone(this.before.grid);
 }
}
// Author a new empty 1D channel on an existing driver. Subsequent existing
// point/bulk-point edits supply actual offsets, never guessed motion.
export class CreatePartKeyform implements EditCommand{
 readonly label="Create part keyform channel";
 private before?:{warps:IkiPart["warps"]};
 constructor(private partId:string,private parameter:string,private stops:number[]){this.stops=stops.slice();}
 apply(doc:EditorDocument){
  const m=doc.getModel(),p=doc.findPart(this.partId),d=m.parameters.find(v=>v.id===this.parameter);
  if(!d||!p.mesh||p.mesh.vertices.length>8192||p.warp2d||p.bindings?.some(b=>b.parameter===this.parameter)||p.warps?.some(w=>w.parameter===this.parameter)||(p.warps?.length??0)>=8)throw Error("Choose an unused compatible part channel");
  if(m.physicsChains?.some(c=>c.segments.some(s=>s.output.parameter===d.id)))throw Error("Physics output channel unavailable");
  if(this.stops.length<2||this.stops.length>16||this.stops.length*p.mesh.vertices.length>65536||this.stops.some((v,i)=>!Number.isFinite(v)||v<d.min||v>d.max||i>0&&v<=this.stops[i-1])||!this.stops.includes(d.default))throw Error("Stops must be ordered, in range and include neutral");
  this.before??={warps:structuredClone(p.warps)};
  p.warps=[...(p.warps??[]),{parameter:d.id,keyforms:this.stops.map(value=>({value,offsets:p.mesh!.vertices.map(()=>0)}))}];
 }
 invert(doc:EditorDocument){
  if(!this.before)throw Error("Keyform creation history missing");
  const p=doc.findPart(this.partId);if(this.before.warps===undefined)delete p.warps;else p.warps=structuredClone(this.before.warps);
 }
}
// Custom drivers never shadow reserved tracking or physics channels.
export class CreateCustomParameter implements EditCommand{
 readonly label="Create custom parameter";
 constructor(private parameter:string,private name:string,private min:number,private max:number,private rest:number){}
 apply(doc:EditorDocument){
  const m=doc.getModel();
  if(!/^SbrCustom_[A-Za-z0-9_]{1,48}$/.test(this.parameter)||!this.name.trim()||this.name.length>80||[this.min,this.max,this.rest].some(v=>!Number.isFinite(v)||Math.abs(v)>10000)||this.min>=this.max||this.rest<this.min||this.rest>this.max||m.parameters.length>=128||m.parameters.some(p=>p.id===this.parameter))throw Error("Invalid or duplicate custom parameter");
  m.parameters.push({id:this.parameter,name:this.name.trim(),min:this.min,max:this.max,default:this.rest});
 }
 invert(doc:EditorDocument){
  const p=doc.getModel().parameters;
  if(p.at(-1)?.id!==this.parameter)throw Error("Parameter undo target changed");
  p.pop();
 }
}
export class CreatePoseLattice implements EditCommand{
 readonly label="Create two-axis keyforms";
 constructor(private kind:"part"|"grid",private targetId:string,private x:string,private y:string,private xs:number[],private ys:number[]){this.xs=xs.slice();this.ys=ys.slice();}
 apply(doc:EditorDocument){
  const m=doc.getModel(),p=this.kind==="part"?doc.findPart(this.targetId):doc.findWarpDeformer(this.targetId);
  const points="grid" in p?p.grid.points:p.mesh?.vertices;
  const x=m.parameters.find(d=>d.id===this.x),y=m.parameters.find(d=>d.id===this.y);
  const used=[...(p.warps??[]).map(w=>w.parameter),...("bindings" in p?(p.bindings??[]).map(b=>b.parameter):[])];
  if(!points||points.length>8192||!x||!y||x===y||p.warp2d||("grid" in p&&p.warps?.length)||used.includes(x.id)||used.includes(y.id)||m.physics?.some(r=>r.output.parameter===x.id||r.output.parameter===y.id)||m.physicsChains?.some(r=>r.segments.some(s=>s.output.parameter===x.id||s.output.parameter===y.id)))throw Error("Incompatible lattice target or driver");
  const valid=(a:number[],d:typeof x)=>a.length>=2&&a.length<=9&&a.includes(d.default)&&a.every((v,i)=>Number.isFinite(v)&&v>=d.min&&v<=d.max&&(!i||v>a[i-1]));
  if(!valid(this.xs,x)||!valid(this.ys,y)||this.xs.length*this.ys.length*points.length>65536)throw Error("Invalid lattice stops or storage budget");
  p.warp2d={parameter:x.id,parameterY:y.id,valuesX:this.xs.slice(),valuesY:this.ys.slice(),keyforms2d:Array.from({length:this.xs.length*this.ys.length},()=>({offsets:points.map(()=>0)}))};
 }
 invert(doc:EditorDocument){
  const p=this.kind==="part"?doc.findPart(this.targetId):doc.findWarpDeformer(this.targetId);
  if(p.warp2d?.parameter!==this.x||p.warp2d.parameterY!==this.y)throw Error("Lattice undo target changed");
  delete p.warp2d;
 }
}
export type PoseEditJob={target:KeyTarget;frame:number;changes:{component:number;value:number}[]};
// Edit multiple existing authored frames as one transaction, with the same
// point limits as single edits. Never allow a batch to disturb neutral.
export class EditPoseBatch implements EditCommand{
 readonly label="Edit coordinated keyform poses";
 private applied:SetKeyPoints[]=[];
 constructor(private jobs:PoseEditJob[]){this.jobs=structuredClone(jobs);}
 apply(doc:EditorDocument){
  const m=doc.getModel(),seen=new Set<string>(),poses=new Map<string,Record<string,number>>();
  if(!this.jobs.length||this.jobs.length>8||this.jobs.reduce((n,j)=>n+j.changes.length,0)>128)throw Error("Pose batch budget");
  const add=(v:Record<string,number>)=>{const k=JSON.stringify(Object.entries(v).sort());if(!poses.has(k)){if(poses.size>=512)throw Error("Pose review budget");poses.set(k,v);}};
  add({});
  const ids=m.parts.map(p=>p.id),rest=landParts(m,{},ids);
  const drivers=new Set<string>();
  const commands=this.jobs.map(j=>{
   const k=JSON.stringify([j.target.kind,j.target.id,j.target.axis,j.frame]),info=keyInfo(m,j.target);
   if(seen.has(k)||!info?.frames[j.frame])throw Error("Duplicate or missing pose frame");
   seen.add(k);
   for(const v of info.poses){add(v);for(const id of Object.keys(v))drivers.add(id);}
   if(j.target.kind==="part")for(const v of meshPointPoses(m,j.target.id))add(v);
   return new SetKeyPoints(j.target,j.frame,j.changes);
  });
  const ds=m.parameters.filter(p=>drivers.has(p.id));
  for(let i=0;i<ds.length;i++)for(let j=i+1;j<ds.length;j++)for(const x of [ds[i].min,ds[i].max])for(const y of [ds[j].min,ds[j].max])add({[ds[i].id]:x,[ds[j].id]:y});
  this.applied=[];
  try{
   for(const cmd of commands){cmd.apply(doc);this.applied.push(cmd);}
   const now=landParts(m,{},ids);
   for(const id of ids){const a=rest.get(id),b=now.get(id);if(!a||!b||a.length!==b.length||a.some((v,i)=>!Number.isFinite(b[i])||Math.abs(v-b[i])>.002))throw Error("Pose batch changes neutral landing");}
   const report=checkFolds(m,{poses:[...poses.values()].map((values,i)=>({name:"pose-batch:"+i,values})),...reviewFoldPolicy(m)});
   if(report.offenders.length)throw Error("Coordinated pose fold gate");
  }catch(e){this.invert(doc);throw e;}
 }
 invert(doc:EditorDocument){for(const cmd of this.applied.slice().reverse())cmd.invert(doc);this.applied=[];}
}
function bool(v:unknown){if(typeof v!=="boolean")throw Error("Expected boolean");return v;}
function partTarget(v:unknown):KeyTarget{
 const t=obj(v);exact(t,["kind","id","axis"]);
 return {kind:one(t.kind,["part"]),id:id(t.id),axis:int(t.axis,-1,255)};
}
// Reuse the reviewed manual commands; no new rig engine, network or grants.
function transferJob(a:Record<string,unknown>):MotionTransferJob{
 exact(a,["source","target","parameter","mode","links","strength","replace"]);
 if(!Array.isArray(a.links)||a.links.length>64)throw Error("Transfer link budget");
 const links=a.links.map(v=>{const l=obj(v);exact(l,["source","target","weight"]);return {source:int(l.source,0,624),target:int(l.target,0,624),weight:num(l.weight,0,1)};});
 return {source:id(a.source),target:id(a.target),parameter:id(a.parameter),mode:one(a.mode,["seam","surface"]),links,strength:num(a.strength,0,1),replace:bool(a.replace)};
}
function buildAdvancedAgent(a:Record<string,unknown>):EditCommand{
 switch(one(a.type,[...advancedAgentOps,...detailedAgentOps,...transferAgentOps,...templateAgentOps,...poseAgentOps,...physicsAgentOps,...motionAgentOps] as const)){
 case "motion.set_clip":exact(a,["type","group","clip","replace"]);return new SetMotionClip(id(a.group),parseMotionDraft(a.clip),bool(a.replace));
 case "motion.delete_clip":exact(a,["type","group"]);return new SetMotionClip(id(a.group));
 case "physics.tune_batch":{
  exact(a,["type","jobs"]);if(!Array.isArray(a.jobs)||!a.jobs.length||a.jobs.length>16)throw Error("Physics batch budget");
  return new TunePhysicsBatch(a.jobs.map(v=>{const j=obj(v);exact(j,["kind","id","segment","field","value"]);return {kind:one(j.kind,["spring","chain"]),id:id(j.id),segment:int(j.segment,-1,127),field:one(j.field,["mass","stiffness","damping","scale","restAngle","gravityAngle","gravityStrength","jointLimit"]),value:num(j.value,-360,360)};}));
 }
 case "parameter.create":exact(a,["type","id","name","min","max","default"]);return new CreateCustomParameter(id(a.id),id(a.name),num(a.min,-10000,10000),num(a.max,-10000,10000),num(a.default,-10000,10000));
 case "keyform.create2d":{
  exact(a,["type","kind","id","parameterX","parameterY","stopsX","stopsY"]);
  const stops=(v:unknown)=>{if(!Array.isArray(v)||v.length<2||v.length>9)throw Error("Lattice stops budget");return v.map(x=>num(x,-100000,100000));};
  return new CreatePoseLattice(one(a.kind,["part","grid"]),id(a.id),id(a.parameterX),id(a.parameterY),stops(a.stopsX),stops(a.stopsY));
 }
 case "keyform.pose_batch":{
  exact(a,["type","jobs"]);if(!Array.isArray(a.jobs)||!a.jobs.length||a.jobs.length>8)throw Error("Pose batch budget");
  return new EditPoseBatch(a.jobs.map(v=>{const j=obj(v);exact(j,["target","frame","changes"]);const t=obj(j.target);exact(t,["kind","id","axis"]);if(!Array.isArray(j.changes)||!j.changes.length||j.changes.length>64)throw Error("Pose changes budget");
   return {target:{kind:one(t.kind,["part","grid"]),id:id(t.id),axis:int(t.axis,-1,255)},frame:int(j.frame,0,127),changes:j.changes.map(v=>{const z=obj(v);exact(z,["component","value"]);return {component:int(z.component,0,8191),value:num(z.value,-16384,16384)};})};
  }));
 }
 case "keyform.transfer_batch":exact(a,["type","jobs"]);if(!Array.isArray(a.jobs)||!a.jobs.length||a.jobs.length>8)throw Error("Transfer batch budget");return new TransferPartMotionBatch(a.jobs.map(v=>transferJob(obj(v))));
 case "keyform.create":exact(a,["type","id","parameter","stops"]);if(!Array.isArray(a.stops)||a.stops.length<2||a.stops.length>16)throw Error("Keyform stops budget");return new CreatePartKeyform(id(a.id),id(a.parameter),a.stops.map(v=>num(v,-100000,100000)));
 case "keyform.transfer_grid":{
  exact(a,["type","source","target","parameter","mode","links","strength","replace"]);
  const {type:_,...job}=a;return new TransferPartGridMotion(transferJob(job));
 }
 case "keyform.transfer":{
  exact(a,["type","source","target","parameter","mode","links","strength","replace"]);
  const {type:_,...job}=a;return new TransferPartMotionBatch([transferJob(job)]);
 }
 case "mesh.points":{
  exact(a,["type","id","moves"]);if(!Array.isArray(a.moves)||!a.moves.length||a.moves.length>64)throw Error("Mesh move budget");
  return new MoveMeshPoints(id(a.id),a.moves.map(v=>{const m=obj(v);exact(m,["point","dx","dy"]);return {point:int(m.point,0,4095),dx:num(m.dx,-.025,.025),dy:num(m.dy,-.025,.025)};}));
 }
 case "mesh.smooth":{
  exact(a,["type","id","points","strength"]);if(!Array.isArray(a.points)||!a.points.length||a.points.length>64)throw Error("Smooth selection budget");
  return smoothMeshPoints(useEditorStore.getState().doc.getModel(),id(a.id),a.points.map(v=>int(v,0,4095)),num(a.strength,0,1));
 }
 case "keyform.points":{
  exact(a,["type","target","frame","changes"]);const t=obj(a.target);exact(t,["kind","id","axis"]);
  const target:KeyTarget={kind:one(t.kind,["part","grid"]),id:id(t.id),axis:int(t.axis,-1,255)};
  if(!Array.isArray(a.changes)||!a.changes.length||a.changes.length>64)throw Error("Keyform edit budget");
  return new SetKeyPoints(target,int(a.frame,0,127),a.changes.map(v=>{const m=obj(v);exact(m,["component","value"]);return {component:int(m.component,0,8191),value:num(m.value,-16384,16384)};}));
 }
 case "mesh.refine_layer":exact(a,["type","id"]);return new RefineLayerTopology(id(a.id));
 case "keyform.rebuild":{
  exact(a,["type","target","operation","strength"]);
  const operation=one(a.operation,["strength","insertX","insertY"]);
  const strength=num(a.strength,0,1.25);
  if(operation!=="strength"&&strength!==1)throw Error("Refinement strength must be one");
  return new RebuildPartKeyforms(partTarget(a.target),operation,strength);
 }
 case "keyform.motion_weight":
  exact(a,["type","target","point","radius","strength","paired"]);
  return new BrushPartMotion(partTarget(a.target),int(a.point,0,4095),num(a.radius,.02,1),num(a.strength,0,1.25),bool(a.paired));
 case "part.mask":{
  exact(a,["type","id","mode","sources","parameter","amounts","replace"]);
  const mode=one(a.mode,["none","clip","occlusion"]);
  if(!Array.isArray(a.sources)||a.sources.length>8)throw Error("Invalid mask sources");
  const sources=a.sources.map(id),parameter=a.parameter===null?undefined:id(a.parameter);
  const amounts=a.amounts===null?undefined:Array.isArray(a.amounts)&&a.amounts.length===3?a.amounts.map(x=>num(x,0,1)):(()=>{throw Error("Invalid mask amounts");})();
  if(mode==="none"&&(sources.length||parameter!==undefined||amounts!==undefined))throw Error("Remove mask has no sources or stops");
  if(mode==="clip"&&(parameter!==undefined||amounts!==undefined))throw Error("Clip has no occlusion stops");
  if(mode==="occlusion"&&(parameter===undefined||amounts===undefined))throw Error("Occlusion requires parameter and stops");
  const p=useEditorStore.getState().doc.findPart(id(a.id));
  if((p.clip||p.occlusion)&&!bool(a.replace))throw Error("Explicit mask replacement required");
  bool(a.replace);
  return new SetPartMask(id(a.id),mode,sources,parameter,amounts);
 }
 case "part.blend":exact(a,["type","id","mode"]);return new SetPartBlend(id(a.id),one(a.mode,["normal","multiply","screen"]));
 case "part.mask_group_order":exact(a,["type","id","direction","grouped"]);return new MoveMaskGroup(id(a.id),one(a.direction,["front","back"]),bool(a.grouped));
 case "part.attachment":exact(a,["type","id","parent","strength","weighted","replace"]);if(!bool(a.replace))throw Error("Explicit attachment replacement required");return new BakeAccessoryAttachment(id(a.id),id(a.parent),num(a.strength,0,1),bool(a.weighted));
 case "part.sway":exact(a,["type","id","root","strength"]);return new RebuildSupplementalSway(id(a.id),num(a.root,0,1),num(a.strength,0,1.25));
 }
}
function build(a:Record<string,unknown>):EditCommand{
 switch(one(a.type,ops)){
 case "mesh.coarsen": exact(a,["type","id","point"]);return new CoarsenMeshPoint(id(a.id),int(a.point,0,4095));
 case "mesh.refine": exact(a,["type","id","triangle"]);return new RefineMeshTriangle(id(a.id),int(a.triangle,0,8191));
 case "mesh.point": exact(a,["type","id","point","dx","dy"]);return new MoveMeshPoint(id(a.id),int(a.point,0,4095),num(a.dx,-.025,.025),num(a.dy,-.025,.025));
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
type MaskState=Pick<IkiPart,"clip"|"occlusion">;
function writeMask(p:IkiPart,state:MaskState){
 if(state.clip===undefined)delete p.clip;else p.clip=structuredClone(state.clip);
 if(state.occlusion===undefined)delete p.occlusion;else p.occlusion=structuredClone(state.occlusion);
}
// Local editor only. Do not add a remotely callable operation.
export class SetPartMask implements EditCommand{
 readonly label="Edit layer mask";private previous?:MaskState;
 constructor(private target:string,private mode:"none"|"clip"|"occlusion",private sources:string[],private parameter?:string,private amounts?:number[]){this.sources=[...sources];this.amounts=amounts?.slice();}
 apply(doc:EditorDocument){
  const m=doc.getModel(),part=doc.findPart(this.target);
  const next=maskEditState(m,this.target,this.mode,this.sources,this.parameter,this.amounts);
  this.previous??=structuredClone({clip:part.clip,occlusion:part.occlusion});
  writeMask(part,next);
 }
 invert(doc:EditorDocument){
  if(!this.previous)throw Error("Mask undo history missing");
  writeMask(doc.findPart(this.target),this.previous);
 }
}
export class SetPartBlend implements EditCommand{
 readonly label="Layer blend mode";private previous?:IkiPart["blendMode"];private captured=false;
 constructor(private id:string,private mode:NonNullable<IkiPart["blendMode"]>){}
 apply(doc:EditorDocument){
  const p=doc.findPart(this.id);
  if(!this.captured){this.previous=p.blendMode;this.captured=true;}
  if(this.mode==="normal")delete p.blendMode;else p.blendMode=this.mode;
 }
 invert(doc:EditorDocument){
  if(!this.captured)throw Error("Blend undo history missing");
  const p=doc.findPart(this.id);if(this.previous===undefined)delete p.blendMode;else p.blendMode=this.previous;
 }
}
export class MoveMaskGroup implements EditCommand{
 readonly label="Move layer block";private previous?:{id:string;order:number}[];private next?:{id:string;order:number}[];
 constructor(private id:string,private direction:"front"|"back",private grouped:boolean){}
 apply(doc:EditorDocument){
  const m=doc.getModel();
  if(!this.next){
   const ids=this.grouped?sharedMaskGroup(m,this.id):[this.id];
   this.previous=m.parts.map(p=>({id:p.id,order:p.order}));
   this.next=moveLayerBlock(m.parts,ids,this.direction);
  }
  for(const row of this.next)doc.findPart(row.id).order=row.order;
 }
 invert(doc:EditorDocument){
  if(!this.previous)throw Error("Order history missing");
  for(const row of this.previous)doc.findPart(row.id).order=row.order;
 }
}
// Only user-owned sbr_ presets. No change to imported or built-in entries.
// Same format and interpolation as the runtime, limited to one-shot authored clips.
export function parseMotionDraft(value:unknown):IkiMotionClip{
 const a=obj(value);exact(a,["description","duration","fadeIn","fadeOut","curves"]);
 const duration=num(a.duration,.1,30);
 if(typeof a.description!=="string"||!a.description.trim()||a.description.length>200)throw Error("Motion description");
 if(!Array.isArray(a.curves)||!a.curves.length||a.curves.length>12)throw Error("Motion track budget");
 let total=0;
 const curves:IkiMotionCurve[]=a.curves.map(value=>{
  const t=obj(value);exact(t,["parameter","interpolation","keys"]);
  if(!Array.isArray(t.keys)||t.keys.length<1||t.keys.length>32||(total+=t.keys.length)>128)throw Error("Motion key budget");
  let previous=-1;
  const keys:[number,number][]=t.keys.map(k=>{
   if(!Array.isArray(k)||k.length!==2)throw Error("Invalid motion key");
   const time=num(k[0],0,duration);if(time<=previous||previous>=0&&time-previous<.001)throw Error("Keys must be ordered and at least 1 ms apart");previous=time;
   return [time,num(k[1],-100000,100000)];
  });
  return {parameter:id(t.parameter),interpolation:one(t.interpolation,["linear","smooth"] as const),keys};
 });
 if(new Set(curves.map(c=>c.parameter)).size!==curves.length)throw Error("Duplicate motion track");
 return {description:a.description,duration,fadeIn:num(a.fadeIn,0,duration),fadeOut:num(a.fadeOut,0,duration),curves};
}
export function validateMotionDraft(model:IkiModel,clip:IkiMotionClip):IkiMotionClip{
 const parsed=parseMotionDraft(clip);
 const physics=new Set([...(model.physics??[]).map(p=>p.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))]);
 for(const c of parsed.curves){
  const p=model.parameters.find(p=>p.id===c.parameter);
  if(!p||physics.has(c.parameter)||c.keys.some(k=>k[1]<p.min||k[1]>p.max))throw Error("Unknown, physics-owned or out-of-range track: "+c.parameter);
 }
 return parsed;
}
export function sampleMotionPose(clip:IkiMotionClip,time:number):Record<string,number>{
 const t=Math.max(0,Math.min(clip.duration,time));
 return Object.fromEntries(clip.curves.map(c=>[c.parameter,sampleCurve(c.keys,t,c.interpolation==="linear"?undefined:curveSlopes(c.keys))]));
}
export type MotionRuntimeOptions={repeat:number;loop:string;expression:string;next:string};
export function parseMotionRuntimeOptions(value:unknown):MotionRuntimeOptions{
 const a=obj(value);exact(a,["repeat","loop","expression","next"]);
 const optional=(v:unknown)=>{if(typeof v!=="string"||v.length>128)throw Error("Invalid runtime selection");return v;};
 return {repeat:int(a.repeat,1,3),loop:id(a.loop),expression:optional(a.expression),next:optional(a.next)};
}
/** Preview-only driver. Same motion player as live; no model mutation or additional renderer. */
export class MotionRuntimeSession{
 readonly model:IkiModel;readonly store:ParameterStore;readonly driver:IkiMotion;
 readonly duration:number;readonly outputs:Set<string>;readonly peaks:Record<string,number>=Object.create(null);
 private readonly sequence:string[];private position=0;private tailStart:number|null=null;private clock=0;private first=true;
 frames=0;completed=0;done=false;
 constructor(model:IkiModel,draft:IkiMotionClip,options:MotionRuntimeOptions,private sink?:(id:string,value:number)=>void){
  const clip=validateMotionDraft(model,draft),o=parseMotionRuntimeOptions(options);
  if(model.parameters.length>128||model.parts.length>128||(model.deformers?.length??0)>128)throw Error("Runtime review model budget");
  if(o.loop!=="Idle"&&!Object.prototype.hasOwnProperty.call(model.loops??{},o.loop))throw Error("Loop unavailable");
  if(o.expression&&!model.expressions?.some(e=>e.id===o.expression))throw Error("Expression unavailable");
  const next=o.next&&Object.prototype.hasOwnProperty.call(model.motions??{},o.next)?model.motions![o.next][0]:undefined;
  if(o.next&&!next)throw Error("Follow-up clip unavailable");
  if(next&&(!Number.isFinite(next.duration)||next.duration<.1||next.duration>30||next.curves.length>32||next.curves.reduce((n,c)=>n+c.keys.length,0)>512))throw Error("Follow-up clip budget");
  this.duration=clip.duration*o.repeat+(next?.duration??0);
  if(this.duration>60)throw Error("Runtime sequence exceeds 60 seconds");
  let group="sbr_runtime_preview";while(Object.prototype.hasOwnProperty.call(model.motions??{},group))group+="_";
  this.model={...model,motions:{...model.motions,[group]:[clip]}};
  this.sequence=Array.from({length:o.repeat},()=>group);if(next)this.sequence.push(o.next);
  this.store=new ParameterStore(model.parameters);
  this.outputs=new Set([...(model.physics??[]).map(p=>p.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))]);
  const declared=new Set(model.parameters.map(p=>p.id)),defaults=new Map(model.parameters.map(p=>[p.id,p.default]));
  this.driver=new IkiMotion(this.model,id=>this.store.get(id),(id,v)=>{
   if(!declared.has(id))return;
   if(!Number.isFinite(v))throw Error("Nonfinite runtime parameter: "+id);
   this.store.set(id,v);const value=this.store.get(id);
   if(this.outputs.has(id))this.peaks[id]=Math.max(this.peaks[id]??0,Math.abs(value-(defaults.get(id)??0)));
   this.sink?.(id,value);
  });
  if(!this.driver.setLoop(o.loop)||o.expression&&!this.driver.playExpression(o.expression)||!this.driver.playMotion(this.sequence[0],0))throw Error("Runtime start rejected");
  for(const p of model.parameters)this.sink?.(p.id,this.store.get(p.id));
 }
 get elapsed(){return this.clock/1000;}
 step(deltaMs:number){
  if(this.done)return;
  if(!Number.isFinite(deltaMs)||deltaMs<0)throw Error("Invalid runtime clock");
  this.clock+=this.first?0:Math.min(100,deltaMs);this.first=false;
  this.driver.update(1+this.clock);this.frames++;
  if(!this.driver.activeMotion()&&this.tailStart===null){
   this.completed++;this.position++;
   if(this.position<this.sequence.length){
    if(!this.driver.playMotion(this.sequence[this.position],0))throw Error("Runtime transition rejected");
   }else this.tailStart=this.clock;
  }
  if(this.tailStart!==null&&this.clock-this.tailStart>=1000)this.done=true;
  if(this.clock>(this.duration+5)*1000)throw Error("Runtime sequence did not complete");
 }
 pose():Record<string,number>{return Object.fromEntries(this.model.parameters.map(p=>[p.id,this.store.get(p.id)]));}
}
export function reviewMotionRuntime(model:IkiModel,clip:IkiMotionClip,options:MotionRuntimeOptions){
 const run=new MotionRuntimeSession(model,clip,options);
 const limit=Math.ceil((run.duration+5)*60)+2;
 const ids=model.parameters.map(p=>p.id),n=ids.length;
 // The existing runtime budget bounds this numeric buffer to about 4 MiB.
 // Sample the actual completed timeline, not a pessimistic timeout length.
 // Preserve first/last and up to 120 evenly-spaced frames without thousands
 // of temporary pose objects or changing the motion/physics driver.
 const history=new Float64Array(limit*n);
 let frames=0;
 for(let i=0;i<limit&&!run.done;i++){
  run.step(1000/60);
  for(let k=0;k<n;k++)history[frames*n+k]=run.store.get(ids[k]);
  frames++;
 }
 if(!run.done)throw Error("Runtime review did not complete");
 const count=Math.min(120,frames),poses:{name:string;values:Record<string,number>}[]=[];
 for(let i=0;i<count;i++){
  const at=count===1?0:Math.round(i*(frames-1)/(count-1));
  const values=Object.fromEntries(ids.map((id,k)=>[id,history[at*n+k]]));
  poses.push({name:"runtime:"+at,values});
 }
 const report=checkFolds(model,{poses,...reviewFoldPolicy(model)});
 return {geometry:report.offenders.length?"issues":"passed",frames:run.frames,testedPoses:report.poses,completedClips:run.completed,physicsOutputs:run.outputs.size,physicsPeak:run.peaks,issues:report.offenders.slice(0,20).map(x=>x.target.kind+":"+x.target.id+":"+x.kind),visualReview:"required" as const};
}
export class SetMotionClip implements EditCommand{
 readonly label="Custom motion";private before?:IkiModel["motions"];private captured=false;
 constructor(private group:string,private draft?:IkiMotionClip,private replace=false){this.draft=draft?structuredClone(draft):undefined;}
 apply(doc:EditorDocument){
  const m=doc.getModel(),motions=m.motions??{},exists=Object.prototype.hasOwnProperty.call(motions,this.group);
  if(!/^sbr_[a-z0-9][a-z0-9_]{0,39}$/.test(this.group))throw Error("Only custom sbr_ motion groups");
  if(!this.draft&&!exists)throw Error("Motion not found");
  if(this.draft&&exists&&(!this.replace||motions[this.group].length!==1))throw Error("Explicit replacement of one custom clip required");
  if(this.draft&&!exists&&Object.keys(motions).length>=32)throw Error("Motion group budget");
  const next={...motions};
  if(this.draft){
   const clip=validateMotionDraft(m,this.draft);
   const times=new Set<number>(Array.from({length:33},(_,i)=>i*clip.duration/32));
   for(const c of clip.curves)for(let i=0;i<c.keys.length;i++){times.add(c.keys[i][0]);if(i>0)times.add((c.keys[i-1][0]+c.keys[i][0])/2);}
   if(times.size>300)throw Error("Motion review budget");
   const report=checkFolds(m,{poses:[...times].map((t,i)=>({name:"motion:"+i,values:sampleMotionPose(clip,t)})),...reviewFoldPolicy(m)});
   if(report.offenders.length)throw Error("Motion pose fold gate: "+report.offenders.length);
   next[this.group]=[clip];
  }else delete next[this.group];
  if(!this.captured){this.before=m.motions===undefined?undefined:structuredClone(m.motions);this.captured=true;}
  m.motions=next;
  try{doc.toIkiModel();}catch(e){this.invert(doc);throw e;}
 }
 invert(doc:EditorDocument){if(!this.captured)throw Error("Motion history missing");if(this.before===undefined)delete doc.getModel().motions;else doc.getModel().motions=structuredClone(this.before);}
}
export class SetCustomExpression implements EditCommand{
 readonly label="Custom expression";private previous?:IkiExpression[];private captured=false;
 constructor(private id:string,private draft?:{description:string;fadeIn:number;fadeOut:number;pose:Record<string,number>},private replace=false){this.draft=draft?structuredClone(draft):undefined;}
 apply(doc:EditorDocument){
  const m=doc.getModel(),list=m.expressions??[],index=list.findIndex(e=>e.id===this.id);
  if(!/^sbr_[a-z0-9][a-z0-9_]{0,39}$/.test(this.id))throw Error("Only custom sbr_ expressions can be changed");
  if(!this.draft&&index<0)throw Error("Custom expression not found");
  if(this.draft&&index>=0&&!this.replace)throw Error("Confirm replacement of existing expression");
  if(this.draft&&index<0&&list.length>=32)throw Error("Expression budget reached");
  const next=list.slice();
  if(this.draft){
   const e=customExpressionFromPose(m,this.id,this.draft.description,this.draft.fadeIn,this.draft.fadeOut,this.draft.pose);
   if(index<0)next.push(e);else next[index]=e;
  }else next.splice(index,1);
  if(!this.captured){this.previous=m.expressions===undefined?undefined:structuredClone(m.expressions);this.captured=true;}
  m.expressions=next;
 }
 invert(doc:EditorDocument){
  if(!this.captured)throw Error("Expression history missing");
  const m=doc.getModel();
  if(this.previous===undefined)delete m.expressions;else m.expressions=structuredClone(this.previous);
 }
}
// Local part-only operation; no shared deformer or unrelated driver edits.
/** Refine a complete existing layer conformingly, retaining every authored
 * vertex and transferring all UV/offset attributes to shared edge midpoints.
 * No new art or guessed correspondence outside the original triangles. */
export class RefineLayerTopology implements EditCommand{
 readonly label="Refine layer topology";private before?:MeshState;private baseBefore?:number[];
 constructor(private partId:string){}
 apply(doc:EditorDocument){
  const m=doc.getModel(),p=doc.findPart(this.partId),mesh=p.mesh;
  if(!mesh)throw Error("Mesh unavailable");
  const {mesh:nextMesh,edges}=edgeSubdivision(mesh),n=mesh.vertices.length/2;
  const before=structuredClone(meshState(p)),next=structuredClone(before);
  next.mesh=nextMesh;
  const frames=[...(next.warps??[]).flatMap(w=>w.keyforms),...(next.warp2d?.keyforms2d??[])];
  if(frames.length>256||frames.length*nextMesh.vertices.length>262144)throw Error("Transferred keyform budget");
  for(const frame of frames)frame.offsets=transferEdgeAttributes(frame.offsets,n,edges);
  const base=doc.captureBaseMeshUvs(p.id);doc.restoreBaseMeshUvs(p.id,base);
  if(!base)throw Error("Base UV history unavailable");
  const nextBase=transferEdgeAttributes(base,n,edges);
  const candidate={...m,parts:m.parts.map(part=>part===p?{...p,...next}:part)};
  const relevant=landingParameterIds(m,p),scoped={...m,parameters:m.parameters.filter(d=>relevant.has(d.id))};
  const poses=new Map<string,Record<string,number>>();
  const add=(v:Record<string,number>)=>{const key=JSON.stringify(Object.entries(v).sort());if(!poses.has(key)){if(poses.size>=2048)throw Error("Topology proof pose budget");poses.set(key,v);}};
  add({});
  for(const v of foldPoses(scoped))add(v.values);
  for(const v of meshPointPoses(m,p.id))add(v);
  for(const d of scoped.parameters)if(d.min!==d.max)add({[d.id]:(d.min+d.max)/2});
  if(poses.size*nextMesh.vertices.length>2_000_000)throw Error("Topology proof work budget");
  const protectedMask=!!p.clip||!!p.occlusion||m.parts.some(q=>q.clip?.masks.includes(p.id)||q.occlusion?.by.includes(p.id));
  const tolerance=protectedMask?.002:.01;
  for(const values of poses.values()){
   const a=landParts(m,values,[p.id]).get(p.id),b=landParts(candidate,values,[p.id]).get(p.id);
   if(!a||!b||a.length!==mesh.vertices.length||b.length!==nextMesh.vertices.length)throw Error("Topology landing unavailable");
   for(let i=0;i<b.length/2;i++){
    const edge=i<n?undefined:edges[i-n];
    const x=edge?(a[edge[0]*2]+a[edge[1]*2])*.5:a[i*2],y=edge?(a[edge[0]*2+1]+a[edge[1]*2+1])*.5:a[i*2+1];
    const err=Math.hypot(x-b[i*2],y-b[i*2+1]);
    if(!Number.isFinite(err)||err>tolerance)throw Error("Topology refinement changes rendered geometry; retain the existing mesh");
   }
  }
  const report=checkFolds(candidate,{poses:[...poses.values()].map((values,i)=>({name:"topology:"+i,values})),...reviewFoldPolicy(candidate)});
  if(report.offenders.length)throw Error("Transferred keyform fold gate");
  this.before??=before;this.baseBefore??=base.slice();
  installMesh(p,structuredClone(next));doc.restoreBaseMeshUvs(p.id,nextBase);
 }
 invert(doc:EditorDocument){
  if(!this.before||!this.baseBefore)throw Error("Topology history missing");
  installMesh(doc.findPart(this.partId),structuredClone(this.before));doc.restoreBaseMeshUvs(this.partId,this.baseBefore.slice());
 }
}
export class RebuildPartKeyforms implements EditCommand{
 readonly label="Partial keyform rebuild";private before?:MeshState;private after?:MeshState;
 constructor(private target:KeyTarget,private operation:"strength"|"insertX"|"insertY",private strength=1){}
 apply(doc:EditorDocument){
  if(this.target.kind!=="part")throw Error("Choose a part-local keyform");
  const m=doc.getModel(),p=doc.findPart(this.target.id),info=keyInfo(m,this.target);
  if(!p.mesh||!info)throw Error("Keyform unavailable");
  const before=structuredClone(meshState(p)),next=structuredClone(before);
  const neutral=Object.fromEntries(m.parameters.map(p=>[p.id,p.default]));
  if(this.target.axis===-1){
   if(!next.warp2d)throw Error("Missing 2D keyform");
   next.warp2d=partialKeyforms(next.warp2d,neutral,this.operation,this.strength);
  }else{
   const w=next.warps?.[this.target.axis];if(!w)throw Error("Missing 1D keyform");
   next.warps![this.target.axis]=partialKeyforms(w,neutral,this.operation,this.strength);
  }
  const candidate={...m,parts:m.parts.map(part=>part===p?{...p,...next}:part)};
  const updated=keyInfo(candidate,this.target);
  if(!updated)throw Error("New keyform budget");
  const relevant=landingParameterIds(m,p),scoped={...m,parameters:m.parameters.filter(d=>relevant.has(d.id))};
  const poses=new Map<string,Record<string,number>>();
  const add=(v:Record<string,number>)=>{const k=JSON.stringify(Object.entries(v).sort());if(!poses.has(k)){if(poses.size>=2048)throw Error("Partial review pose budget");poses.set(k,v);}};
  add({});for(const v of info.poses)add(v);for(const v of updated.poses)add(v);
  for(const v of foldPoses(scoped))add(v.values);
  for(const v of meshPointPoses(m,p.id))add(v);
  const channel=this.target.axis===-1?p.warp2d!:p.warps![this.target.axis];
  for(const v of motionInteractionPoses(m,p,"parameterY" in channel?[channel.parameter,channel.parameterY]:[channel.parameter]))add(v);
  // Neutral must land identically even if the original neutral offsets
  // are nonzero. Refinement must also preserve all sampled motion.
  for(const values of this.operation==="strength"?[{}]:poses.values()){
   const a=landParts(m,values,[p.id]).get(p.id),b=landParts(candidate,values,[p.id]).get(p.id);
   if(!a||!b||a.length!==b.length||a.some((v,i)=>Math.abs(v-b[i])>.002||!Number.isFinite(b[i])))throw Error("Partial keyform landing changed unexpectedly");
  }
  const report=checkFolds(candidate,{poses:[...poses.values()].map((values,i)=>({name:"partial:"+i,values})),...reviewFoldPolicy(candidate)});
  if(report.offenders.length)throw Error("Partial keyform fold gate: "+report.offenders.length);
  this.before??=before;this.after=next;installMesh(p,structuredClone(next));
 }
 invert(doc:EditorDocument){if(!this.before||!this.after)throw Error("Partial keyform history missing");installMesh(doc.findPart(this.target.id),structuredClone(this.before));}
}
// Paired brush adjusts each side's own authored motion; it never assumes
// a shared parameter's sign or copies another part's art/keyframes.
export function pairedMotionBrush(model:IkiModel,target:KeyTarget,point:number):{target:KeyTarget;point:number}|null{
 if(target.kind!=="part"||target.axis<0)return null;
 const part=model.parts.find(p=>p.id===target.id),warp=part?.warps?.[target.axis];
 if(!part?.mesh||!warp||!/_([LR])$/.test(part.id))return null;
 const opposite=(id:string)=>id.replace(/_([LR])$/,(_,side:string)=>side==="L"?"_R":"_L");
 const sibling=model.parts.find(p=>p.id===opposite(part.id));
 if(!sibling?.mesh)return null;
 // Only known homologous generated channels. No ambiguous arbitrary names.
 let parameter:string;
 if(/^Sbr(?:Knee|Ankle|Wrist)_[LR]$/.test(warp.parameter)&&warp.parameter.endsWith(part.id.slice(-2)))parameter=opposite(warp.parameter);
 else if(warp.parameter==="SbrSway_"+part.id)parameter="SbrSway_"+sibling.id;
 else if(["ParamAngleX","ParamAngleY"].includes(warp.parameter))parameter=warp.parameter;
 else return null;
 const axis=sibling.warps?.findIndex(w=>w.parameter===parameter)??-1;
 if(axis<0)return null;
 const other=sibling.warps![axis];
 const a=model.parameters.find(p=>p.id===warp.parameter),b=model.parameters.find(p=>p.id===parameter);
 if(!a||!b||a.min!==b.min||a.max!==b.max||a.default!==b.default||warp.keyforms.length!==other.keyforms.length||warp.keyforms.some((f,i)=>f.value!==other.keyforms[i].value))return null;
 const match=mirroredBrushPoint(part.mesh.vertices,point,sibling.mesh.vertices);
 if(match===null)return null;
 return {target:{kind:"part",id:sibling.id,axis},point:match};
}
export class BrushPartMotion implements EditCommand{
 readonly label="Brush authored motion";
 private before?:{id:string;state:MeshState}[];
 constructor(private target:KeyTarget,private point:number,private radius:number,private strength:number,private paired:boolean,private connected=false){}
 apply(doc:EditorDocument){
  const model=doc.getModel();
  if(this.target.kind!=="part")throw Error("Choose a part-local keyform");
  const jobs=[{target:this.target,point:this.point}];
  if(this.paired){
   const pair=pairedMotionBrush(model,this.target,this.point);
   if(!pair)throw Error("No compatible mirrored vertex/channel");
   jobs.push(pair);
  }
  const neutral=Object.fromEntries(model.parameters.map(p=>[p.id,p.default]));
  const changes:{id:string;before:MeshState;next:MeshState}[]=[];
  const poses=new Map<string,Record<string,number>>();
  const add=(v:Record<string,number>)=>{const key=JSON.stringify(Object.entries(v).sort());if(!poses.has(key)){if(poses.size>=512)throw Error("Motion brush review budget");poses.set(key,v);}};
  add({});
  for(const job of jobs){
   const p=doc.findPart(job.target.id),info=keyInfo(model,job.target);
   if(!p.mesh||!info)throw Error("Brush keyform unavailable");
   const before=structuredClone(meshState(p)),next=structuredClone(before);
   const warp=job.target.axis===-1?next.warp2d:next.warps?.[job.target.axis];
   if(!warp)throw Error("Brush channel unavailable");
   const lockRoot=/^Sbr(?:Knee|Ankle|Wrist)_[LR]$/.test(warp.parameter);
   const weights=this.connected?connectedMotionBrushWeights(p.mesh,job.point,this.radius,lockRoot):motionBrushWeights(p.mesh.vertices,job.point,this.radius,lockRoot);
   if(job.target.axis===-1)next.warp2d=partialKeyforms(next.warp2d!,neutral,"strength",this.strength,weights);
   else next.warps![job.target.axis]=partialKeyforms(next.warps![job.target.axis],neutral,"strength",this.strength,weights);
   changes.push({id:p.id,before,next});
   for(const values of info.poses)add(values);
   for(const values of meshPointPoses(model,p.id))add(values);
   for(const values of motionInteractionPoses(model,p,"parameterY" in warp?[warp.parameter,warp.parameterY]:[warp.parameter]))add(values);
  }
  if(changes.every(c=>JSON.stringify(c.before)===JSON.stringify(c.next)))throw Error("Brush does not change motion");
  if(jobs.length===2){
   const params=jobs.map(j=>model.parts.find(p=>p.id===j.target.id)!.warps![j.target.axis].parameter);
   const a=model.parameters.find(p=>p.id===params[0])!,b=model.parameters.find(p=>p.id===params[1])!;
   if(a.id!==b.id)for(const x of [a.min,a.default,a.max])for(const y of [b.min,b.default,b.max])add({[a.id]:x,[b.id]:y});
  }
  const candidate={...model,parts:model.parts.map(p=>{const c=changes.find(c=>c.id===p.id);return c?{...p,...c.next}:p;})};
  const ids=changes.map(c=>c.id),a=landParts(model,{},ids),b=landParts(candidate,{},ids);
  for(const id of ids){
   const old=a.get(id),next=b.get(id);
   if(!old||!next||old.length!==next.length||old.some((v,i)=>!Number.isFinite(next[i])||Math.abs(v-next[i])>.002))throw Error("Brush changes neutral pose");
  }
  const report=checkFolds(candidate,{poses:[...poses.values()].map((values,i)=>({name:"brush:"+i,values})),...reviewFoldPolicy(candidate)});
  if(report.offenders.length)throw Error("Motion brush fold gate: "+report.offenders.length);
  this.before??=changes.map(c=>({id:c.id,state:c.before}));
  for(const c of changes)installMesh(doc.findPart(c.id),c.next);
 }
 invert(doc:EditorDocument){
  if(!this.before)throw Error("Brush history missing");
  for(const c of this.before)installMesh(doc.findPart(c.id),structuredClone(c.state));
 }
}
// A fully reviewed candidate is installed as one undoable part-local edit.
class InstallLocalFoldRepair implements EditCommand{
 readonly label="Repair selected motion region";
 constructor(private id:string,private before:Pick<IkiPart,"warps"|"warp2d">,private after:Pick<IkiPart,"warps"|"warp2d">){}
 private install(p:IkiPart,state:Pick<IkiPart,"warps"|"warp2d">){
  if(state.warps===undefined)delete p.warps;else p.warps=structuredClone(state.warps);
  if(state.warp2d===undefined)delete p.warp2d;else p.warp2d=structuredClone(state.warp2d);
 }
 apply(doc:EditorDocument){
  const p=doc.findPart(this.id);
  if(JSON.stringify([p.warps,p.warp2d])!==JSON.stringify([this.before.warps,this.before.warp2d]))throw Error("Repair channel changed");
  this.install(p,this.after);
 }
 invert(doc:EditorDocument){this.install(doc.findPart(this.id),this.before);}
}
export class Reviewed implements EditCommand{
 readonly label:string;
 constructor(private inner:EditCommand,private extra:Record<string,number>[]=[],private native=true){this.label=inner.label;}
 apply(doc:EditorDocument){
  this.inner.apply(doc);
  try{
   const m=validateSbrDocument(doc,this.native);
   const poses:{name:string;values:Record<string,number>}[]=[{name:"rest",values:{}}];
   for(const p of m.parameters)if(p.min!==p.max)poses.push({name:p.id+":min",values:{[p.id]:p.min}},{name:p.id+":max",values:{[p.id]:p.max}});
   for(const [i,values] of this.extra.entries())poses.push({name:"edited:"+i,values});
   for(const [i,values] of secondaryMotionPoses(m).entries())poses.push({name:"secondary:"+i,values});
   if(poses.length>640)throw Error("Pose budget exceeded");
   const report=checkFolds(m,{poses,...reviewFoldPolicy(m)});
   if(report.offenders.length)throw Error("Mesh quality gate: "+report.offenders.length);
  }catch(e){this.inner.invert(doc);throw e;}
 }
 invert(doc:EditorDocument){this.inner.invert(doc);}
}
// Local proof: replace a known source crop without changing geometry or UVs.
type Rect={x:number;y:number;w:number;h:number};
function pixel(v:number){const n=Math.round(v);if(Math.abs(v-n)>1e-4)throw Error("Atlas not pixel aligned");return n;}
function region(p:IkiPart,w:number,h:number):Rect{
 const uv=p.texture?.uv;if(!uv)throw Error("No texture");
 const r={x:pixel(uv.x*w-.5),y:pixel(uv.y*h-.5),w:pixel(uv.width*w+1),h:pixel(uv.height*h+1)};
 if(r.x<0||r.y<0||r.w<2||r.h<2||r.x+r.w+2>w||r.y+r.h+2>h)throw Error("Atlas region or padding unsupported");
 const u=p.mesh?.uvs??[];
 for(let i=0;i<u.length;i+=2)if(u[i]<uv.x-1e-7||u[i]>uv.x+uv.width+1e-7||u[i+1]<uv.y-1e-7||u[i+1]>uv.y+uv.height+1e-7)throw Error("Mesh UV outside region");
 return r;
}
function same(a:Rect,b:Rect){return a.x===b.x&&a.y===b.y&&a.w===b.w&&a.h===b.h;}
function intersects(a:Rect,b:Rect){return a.x<b.x+b.w+2&&b.x<a.x+a.w+2&&a.y<b.y+b.h+2&&b.y<a.y+a.h+2;}
function texturePlan(doc:EditorDocument,partId:string){
 const m=doc.getModel();
 const p=m.parts.find(p=>p.id===partId);if(!p?.texture)throw Error("Textured part not found");
 const index=p.texture.index,source=m.textures?.[index]?.source,prefix="data:image/png;base64,";
 if(!source||m.generator?.tool!=="SBR Iki Editor")throw Error("Unsupported atlas");
 const asset=doc.localTexture(source);let w:number,h:number;
 if(asset){w=asset.width;h=asset.height;}
 else{
  if(!source.startsWith(prefix))throw Error("Unsupported atlas");
  const bytes=Uint8Array.from(atob(source.slice(prefix.length,prefix.length+32)),c=>c.charCodeAt(0));
  if(bytes.length<24||bytes[0]!==137||bytes[1]!==80||bytes[2]!==78||bytes[3]!==71)throw Error("Invalid atlas PNG");
  const d=new DataView(bytes.buffer);w=d.getUint32(16);h=d.getUint32(20);
 }
 if(w<1||h<1||w>4096||h>4096||w*h>LIMITS.pixels)throw Error("Atlas budget");
 const rect=region(p,w,h),owners:string[]=[];
 for(const peer of m.parts){if(peer.texture?.index!==index)continue;const r=region(peer,w,h);if(same(rect,r))owners.push(peer.id);else if(intersects(rect,r))throw Error("Overlapping regions");}
 return {index,source,asset,w,h,rect,owners:owners.sort()};
}
// A subtractive hair crop changes only atlas alpha, not topology or placement.
function hairCropAllowed(doc:EditorDocument,plan:ReturnType<typeof texturePlan>){
 if(plan.owners.length!==1)return false;
 const model=doc.getModel(),part=model.parts.find(p=>p.id===plan.owners[0]);
 return !!part?.mesh&&/^(hair_back|hair_front|extra_hair_[A-Za-z0-9_]+)$/.test(part.id)&&!part.clip&&!part.occlusion&&
  !model.parts.some(p=>p.clip?.masks.includes(part.id)||p.occlusion?.by.includes(part.id));
}
export async function optimizeHairTexture(partId:string,revision:number,prune:boolean,swayScale:number){
 const bridge=(window as unknown as {sbrIkiLocalOptimizeHair?:(input:unknown)=>Promise<{ok:boolean;error?:string}>}).sbrIkiLocalOptimizeHair;
 if(!bridge)throw Error("Editor bridge unavailable");
 const result=await bridge({session,revision,id:partId,prune,swayScale});
 if(!result.ok)throw Error(result.error??"Hair optimization rejected");
}
const HAIR_SWAY=new Set(["ParamHairSwayX","ParamHairSwayZ","ParamHairBackSway","SbrHairSideL","SbrHairSideR","SbrHairBackPitch"]);
function hairSwayWarps(part:IkiPart){return (part.warps??[]).filter(w=>HAIR_SWAY.has(w.parameter));}
type HairCrop={left:number;top:number;right:number;bottom:number};
type HairFrame={x:number;y:number;width:number;height:number};
function hairFrame(raw:unknown,w:number,h:number):HairFrame{
 const q=obj(raw);exact(q,["x","y","width","height"]);
 const frame={x:int(q.x,0,w-1),y:int(q.y,0,h-1),width:int(q.width,1,w),height:int(q.height,1,h)};
 if(frame.x+frame.width>w||frame.y+frame.height>h)throw Error("Replacement outside original hair region");return frame;
}
function cropMargins(raw:unknown,w:number,h:number):HairCrop{
 const q=obj(raw);exact(q,["left","top","right","bottom"]);
 const c={left:int(q.left,0,w-1),top:int(q.top,0,h-1),right:int(q.right,0,w-1),bottom:int(q.bottom,0,h-1)};
 if(c.left+c.right>=w||c.top+c.bottom>=h||!Object.values(c).some(Boolean))throw Error("Invalid hair crop margins");
 return c;
}
export async function cropHairTexture(partId:string,revision:number,margins:HairCrop){
 const bridge=(window as unknown as {sbrIkiLocalCropHair?:(input:unknown)=>Promise<{ok:boolean;error?:string}>}).sbrIkiLocalCropHair;
 if(!bridge)throw Error("Editor bridge unavailable");
 const result=await bridge({session,revision,id:partId,margins});
 if(!result.ok)throw Error(result.error??"Hair crop rejected");
}
function shapeReplacementAllowed(doc:EditorDocument,plan:ReturnType<typeof texturePlan>){
 if(plan.owners.length!==1)return false;
 const model=doc.getModel(),part=model.parts.find(p=>p.id===plan.owners[0]),mesh=part?.mesh,uv=part?.texture?.uv;
 if(!part||!mesh||!uv||!/^extra_(head|ear|face|body)_/.test(part.id)||part.clip||part.occlusion||
    part.bindings?.length||
    model.parts.some(p=>p.clip?.masks.includes(part.id)||p.occlusion?.by.includes(part.id)))return false;
 // Accept both the original grid and conforming refinements, but never
 // a trimmed/holed mesh or arbitrary shifted UV mapping.
 return rectangularCoverage(mesh,uv);
}
// Direct warp-grid children are bilinear, not affine over a source triangle.
// The clipped mesh proof below is exact only for affine part placement.
function trimAllowed(doc:EditorDocument,plan:ReturnType<typeof texturePlan>){
 return shapeReplacementAllowed(doc,plan)&&!doc.getModel().deformers?.some(d=>d.id===doc.findPart(plan.owners[0]).deformer&&d.kind==="warp");
}
// Independent full-grid, affine parts can receive a new isolated padded page.
// Legacy embedded interchange is left untouched.
function resizeAllowed(doc:EditorDocument,plan:ReturnType<typeof texturePlan>){
 return trimAllowed(doc,plan)&&!!doc.getModel().textures?.every(t=>doc.localTexture(t.source));
}
// The UI and local command bridge use the exact same atlas plan and edit transaction.
export function compatibleTextureInfo(partId:string,revision:number){
 const s=useEditorStore.getState();
 if(s.revision!==revision||s.importing||s.capture||Object.keys(s.partTextures).length)return null;
 try{const p=texturePlan(s.doc,partId);return {width:p.rect.w,height:p.rect.h,owners:p.owners,allowCrop:hairCropAllowed(s.doc,p),allowSway:hairCropAllowed(s.doc,p)&&hairSwayWarps(s.doc.findPart(partId)).length>0,allowShape:shapeReplacementAllowed(s.doc,p),allowTrim:trimAllowed(s.doc,p),allowResize:resizeAllowed(s.doc,p),requiresRefinement:!!(s.doc.findPart(partId).warps?.length||s.doc.findPart(partId).warp2d)};}catch{return null;}
}
export async function replaceCompatibleTexture(partId:string,revision:number,owners:string[],file:File,allowShape=false,refineShape=false,trimShape=false,resizeShape=false){
 const bridge=(window as unknown as {sbrIkiLocalReplaceTexture?:(input:unknown,file:File)=>Promise<{ok:boolean;error?:string}>}).sbrIkiLocalReplaceTexture;
 if(!bridge)throw Error("Editor bridge unavailable");
 const result=await bridge({session,revision,id:partId,owners,allowShape,refineShape,trimShape,resizeShape},file);
 if(!result.ok)throw Error(result.error??"Texture replacement rejected");
}
// Prefer the existing exclusive page, then an unreferenced page, then append.
// Preserve all peer texture indices and bytes, including the old shared page.
async function prepareResize(doc:EditorDocument,plan:ReturnType<typeof texturePlan>,file:File){
 if(!resizeAllowed(doc,plan))throw Error("Resize requires an independent affine full-grid accessory in split storage");
 if(file.type!=="image/png"||file.size<1||file.size>LIMITS.file)throw Error("PNG input required");
 const [w,h]=pngSize(await file.slice(0,33).arrayBuffer());
 if(w<2||h<2||w+2>LIMITS.atlas||h+2>LIMITS.atlas)throw Error("Padded PNG dimensions exceed atlas budget");
 const sx=w/plan.rect.w,sy=h/plan.rect.h;
 if(sx<.25||sy<.25||sx>4||sy>4)throw Error("Resize scale must be between 0.25 and 4 per axis");
 if(sx===1&&sy===1)throw Error("Use the existing shape replacement for matching dimensions");
 const model=doc.getModel(),textures=model.textures??[];
 const exclusive=model.parts.every(p=>p.texture?.index!==plan.index||p.id===plan.owners[0]);
 const used=new Set(model.parts.flatMap(p=>p.texture?[p.texture.index]:[]));
 const unused=textures.findIndex((_,i)=>!used.has(i));
 const index=exclusive?plan.index:unused>=0?unused:textures.length;
 const previousSource=textures[index]?.source;
 const budget=splitTextureBudget(new URLSearchParams(location.search).get("ramTier")==="high");
 let total=(w+2)*(h+2);
 for(let i=0;i<textures.length;i++)if(i!==index){
  const asset=doc.localTexture(textures[i].source);
  if(!asset)throw Error("Split texture missing");
  total+=asset.width*asset.height;
 }
 if(total>budget.pixels||textures.length+(previousSource===undefined?1:0)>budget.texturePages)throw Error("New page exceeds texture budget");
 const canvas=document.createElement("canvas");let bitmap:ImageBitmap|undefined;
 try{
  bitmap=await createImageBitmap(file,{premultiplyAlpha:"none"});
  if(bitmap.width!==w||bitmap.height!==h)throw Error("Decoded dimensions differ");
  canvas.width=w+2;canvas.height=h+2;
  const ctx=canvas.getContext("2d",{willReadFrequently:true});
  if(!ctx)throw Error("Canvas unavailable");
  ctx.drawImage(bitmap,0,0);
  const rgba=ctx.getImageData(0,0,w,h).data;
  let visible=false;for(let i=3;i<rgba.length;i+=4)if(rgba[i]){visible=true;break;}
  if(!visible)throw Error("Replacement layer is empty");
  ctx.drawImage(bitmap,w-1,0,1,h,w,0,2,h);
  ctx.drawImage(bitmap,0,h-1,w,1,0,h,w,2);
  ctx.drawImage(bitmap,w-1,h-1,1,1,w,h,2,2);
  const blob=await new Promise<Blob>((resolve,reject)=>canvas.toBlob(b=>b?resolve(b):reject(Error("PNG encode")),"image/png"));
  const [width,height]=pngSize(await blob.slice(0,33).arrayBuffer());
  const sha256=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",await blob.arrayBuffer())),b=>b.toString(16).padStart(2,"0")).join("");
  if(textures.some((t,i)=>t.source==="sbr-texture:"+sha256&&i!==index))throw Error("Duplicate texture page; use compatible replacement");
  return {index,previousSource,sx,sy,source:doc.retainLocalTexture({sha256,width,height,blob}),uv:{x:.5/width,y:.5/height,width:(w-1)/width,height:(h-1)/height}};
 }finally{bitmap?.close();canvas.width=canvas.height=0;}
}
class ResizeAccessory implements EditCommand{
 readonly label="Resize accessory on isolated atlas page";
 private before?:{width:number;height:number;texture:NonNullable<IkiPart["texture"]>;uvs:number[];base:number[]};
 constructor(private partId:string,private oldIndex:number,private oldSource:string,private next:Awaited<ReturnType<typeof prepareResize>>){}
 apply(doc:EditorDocument){
  const p=doc.findPart(this.partId),table=doc.getModel().textures;
  if(!p.mesh||!p.texture||!table||p.texture.index!==this.oldIndex||table[this.oldIndex]?.source!==this.oldSource)throw Error("Resize source changed");
  if(this.next.previousSource===undefined?table.length!==this.next.index:table[this.next.index]?.source!==this.next.previousSource)throw Error("Texture table changed");
  if(doc.getModel().parts.some(peer=>peer.id!==p.id&&peer.texture?.index===this.next.index))throw Error("Destination texture page is in use");
  const base=doc.captureBaseMeshUvs(p.id);doc.restoreBaseMeshUvs(p.id,base);
  if(!base||base.length!==p.mesh.uvs.length)throw Error("Base UV history unavailable");
  const uv=p.texture.uv,n=this.next.uv;
  const remap=(arr:number[])=>arr.map((v,i)=>i%2===0?n.x+(v-uv.x)/uv.width*n.width:n.y+(v-uv.y)/uv.height*n.height);
  const sameUv=base.every((v,i)=>Math.abs(v-p.mesh!.uvs[i])<1e-8);
  // A newly generated editor can have normalized base UVs instead of atlas UVs.
  const normalized=base.every((v,i)=>Math.abs(v-(i%2===0?(p.mesh!.uvs[i]-uv.x)/uv.width:(p.mesh!.uvs[i]-uv.y)/uv.height))<1e-8);
  if(!sameUv&&!normalized)throw Error("Unsupported base UV mapping");
  const uvs=remap(p.mesh.uvs),baseAfter=sameUv?remap(base):base.slice();
  this.before={width:p.width,height:p.height,texture:structuredClone(p.texture),uvs:p.mesh.uvs.slice(),base:base.slice()};
  if(this.next.previousSource!==undefined)table[this.next.index]={source:this.next.source};else table.push({source:this.next.source});
  p.width*=this.next.sx;p.height*=this.next.sy;
  p.texture={...p.texture,index:this.next.index,uv:structuredClone(n)};
  p.mesh.uvs=uvs;doc.restoreBaseMeshUvs(p.id,baseAfter);
 }
 invert(doc:EditorDocument){
  const p=doc.findPart(this.partId),table=doc.getModel().textures,b=this.before;
  if(!b||!p.mesh||!table||table[this.next.index]?.source!==this.next.source)throw Error("Resize history unavailable");
  if(this.next.previousSource!==undefined)table[this.next.index]={source:this.next.previousSource};else{
   if(table.length!==this.next.index+1)throw Error("Texture history changed");
   table.pop();
  }
  p.width=b.width;p.height=b.height;p.texture=structuredClone(b.texture);p.mesh.uvs=b.uvs.slice();doc.restoreBaseMeshUvs(p.id,b.base.slice());
 }
}
class ReplaceAtlas implements EditCommand{
 readonly label="Replace compatible texture region";
 constructor(private index:number,private before:string,private after:string){}
 apply(doc:EditorDocument){const t=doc.getModel().textures?.[this.index];if(!t||t.source!==this.before)throw Error("Atlas changed");t.source=this.after;}
 invert(doc:EditorDocument){const t=doc.getModel().textures?.[this.index];if(!t||t.source!==this.after)throw Error("Atlas changed");t.source=this.before;}
}
// Atlas and topology changes are one undoable transaction.
class ReplaceAndRefine implements EditCommand{
 readonly label="Replace shape and refine affected mesh";
 constructor(private steps:EditCommand[]){}
 apply(doc:EditorDocument){
  const done:EditCommand[]=[];
  try{for(const step of this.steps){step.apply(doc);done.push(step);}}
  catch(error){for(const step of done.reverse())step.invert(doc);throw error;}
 }
 invert(doc:EditorDocument){for(let i=this.steps.length-1;i>=0;i--)this.steps[i].invert(doc);}
}
type PixelBounds={left:number;top:number;right:number;bottom:number};
// Conservative UV bounds intersection. Reverse order preserves earlier triangle indices.
function changedShapeTriangles(doc:EditorDocument,plan:ReturnType<typeof texturePlan>,bounds:PixelBounds|undefined){
 if(!bounds)throw Error("No alpha footprint changes to refine");
 const mesh=doc.findPart(plan.owners[0]).mesh;
 if(!mesh)throw Error("Mesh unavailable");
 const selected:number[]=[];
 const r=plan.rect;
 for(let k=0;k<mesh.indices.length;k+=3){
  const ids=mesh.indices.slice(k,k+3);
  const xs=ids.map(i=>mesh.uvs[i*2]*plan.w-r.x);
  const ys=ids.map(i=>mesh.uvs[i*2+1]*plan.h-r.y);
  if(Math.min(...xs)<=bounds.right&&Math.max(...xs)>=bounds.left&&Math.min(...ys)<=bounds.bottom&&Math.max(...ys)>=bounds.top)selected.push(k/3);
 }
 if(!selected.length)throw Error("Changed footprint does not intersect mesh");
 if(selected.length>16||mesh.vertices.length+selected.length*2>8192||mesh.indices.length+selected.length*6>24576)throw Error("Shape refinement exceeds local mesh budget; replace shape without refinement or edit a smaller region");
 return selected.reverse();
}
// Clip each original UV triangle independently to occupied tiles. Every new
// vertex carries its source triangle's barycentric weights. No extrapolation,
// no diagonal flip across a keyform boundary, no alpha threshold above zero.
type SourceVertex={ids:number[];weights:number[]};
type TrimPlan={vertices:SourceVertex[];indices:number[]};
function silhouettePlan(doc:EditorDocument,plan:ReturnType<typeof texturePlan>,pixels:Uint8ClampedArray):TrimPlan{
 const mesh=doc.findPart(plan.owners[0]).mesh;
 if(!mesh||!trimAllowed(doc,plan))throw Error("Silhouette trim requires an independent affine full-grid accessory");
 const {w,h,x,y}=plan.rect,step=Math.max(2,Math.ceil(Math.max(w,h)/8));
 const cols=Math.ceil(w/step),rows=Math.ceil(h/step),occupied=new Uint8Array(cols*rows);
 // Include the one-pixel sampling neighbourhood to protect translucent edges.
 for(let j=0;j<h;j++)for(let i=0;i<w;i++)if(pixels[(j*w+i)*4+3]){
  for(let r=Math.floor(Math.max(0,j-1)/step);r<=Math.floor(Math.min(h-1,j+1)/step);r++)
   for(let c=Math.floor(Math.max(0,i-1)/step);c<=Math.floor(Math.min(w-1,i+1)/step);c++)occupied[r*cols+c]=1;
 }
 const vertices:SourceVertex[]=[],indices:number[]=[];
 for(let k=0;k<mesh.indices.length;k+=3){
  const ids=mesh.indices.slice(k,k+3);
  const coord=(p:number[],axis:number)=>ids.reduce((s,id,i)=>s+p[i]*(mesh.uvs[id*2+axis]*(axis?plan.h:plan.w)-(axis?y:x)),0);
  for(let r=0;r<rows;r++)for(let c=0;c<cols;c++){
   if(!occupied[r*cols+c])continue;
   const left=Math.max(.5,c*step),right=Math.min(w-.5,(c+1)*step),top=Math.max(.5,r*step),bottom=Math.min(h-.5,(r+1)*step);
   if(right<=left||bottom<=top)continue;
   let poly:number[][]=[[1,0,0],[0,1,0],[0,0,1]];
   const clip=(axis:number,edge:number,sign:number)=>{
    const out:number[][]=[];
    for(let i=0;i<poly.length;i++){
     const a=poly[i],b=poly[(i+1)%poly.length],da=(coord(a,axis)-edge)*sign,db=(coord(b,axis)-edge)*sign;
     if(da>=0)out.push(a);
     if((da>=0)!==(db>=0)){
      const t=da/(da-db);out.push(a.map((v,j)=>v+(b[j]-v)*t));
     }
    }poly=out;
   };
   clip(0,left,1);clip(0,right,-1);clip(1,top,1);clip(1,bottom,-1);
   for(let j=1;j+1<poly.length;j++){
    const triangle=[poly[0],poly[j],poly[j+1]];
    const [a,b,d]=triangle.map(p=>[coord(p,0),coord(p,1)]);
    const area=(b[0]-a[0])*(d[1]-a[1])-(b[1]-a[1])*(d[0]-a[0]);
    // Ignore zero-area intersections on shared tile/triangle edges only.
    if(area===0||Math.abs(area)<1e-10)continue;
    if(vertices.length+3>4096||indices.length+3>24576)throw Error("Silhouette mesh exceeds local budget");
    for(const weights of triangle){indices.push(vertices.length);vertices.push({ids,weights});}
   }
  }
 }
 if(!indices.length)throw Error("No visible mesh coverage");
 return {vertices,indices};
}
class TrimSilhouette implements EditCommand{
 readonly label="Rebuild visible mesh with keyform transfer";
 private before?:MeshState;private baseBefore?:number[];
 constructor(private id:string,private plan:TrimPlan){}
 apply(doc:EditorDocument){
  const part=doc.findPart(this.id),mesh=part.mesh;
  if(!mesh)throw Error("Mesh unavailable");
  const before=structuredClone(meshState(part)),after=structuredClone(before);
  const base=doc.captureBaseMeshUvs(part.id);doc.restoreBaseMeshUvs(part.id,base);
  if(!base)throw Error("Base UV history unavailable");
  const transfer=(array:number[])=>{
   if(array.length!==mesh.vertices.length)throw Error("Mesh attribute count mismatch");
   return this.plan.vertices.flatMap(({ids,weights})=>[0,1].map(axis=>ids.reduce((s,id,i)=>s+weights[i]*array[id*2+axis],0)));
  };
  after.mesh={vertices:transfer(mesh.vertices),uvs:transfer(mesh.uvs),indices:this.plan.indices.slice()};
  for(const warp of after.warps??[])for(const frame of warp.keyforms)frame.offsets=transfer(frame.offsets);
  if(after.warp2d)for(const frame of after.warp2d.keyforms2d)frame.offsets=transfer(frame.offsets);
  const baseAfter=transfer(base);
  this.before=before;this.baseBefore=base.slice();
  installMesh(part,after);doc.restoreBaseMeshUvs(part.id,baseAfter);
 }
 invert(doc:EditorDocument){
  if(!this.before||!this.baseBefore)throw Error("Silhouette history unavailable");
  installMesh(doc.findPart(this.id),structuredClone(this.before));doc.restoreBaseMeshUvs(this.id,this.baseBefore.slice());
 }
}
// No spring is changed globally. Scale only the selected hair part's
// existing authored sway curves around their own neutral stop.
class ScaleHairSway implements EditCommand{
 readonly label="Adjust selected hair sway";
 private before?:IkiPart["warps"];
 constructor(private id:string,private strength:number){}
 apply(doc:EditorDocument){
  const part=doc.findPart(this.id),neutral=Object.fromEntries(doc.getModel().parameters.map(p=>[p.id,p.default]));
  if(!hairSwayWarps(part).length)throw Error("No authored hair sway");
  const next=part.warps!.map(w=>HAIR_SWAY.has(w.parameter)?partialKeyforms(w,neutral,"strength",this.strength):w);
  this.before=part.warps;part.warps=next;
 }
 invert(doc:EditorDocument){if(!this.before)throw Error("Sway history unavailable");doc.findPart(this.id).warps=this.before;}
}
async function hairPruneFromAtlas(doc:EditorDocument,plan:ReturnType<typeof texturePlan>){
 const part=doc.findPart(plan.owners[0]);
 if(!part.mesh||part.blendMode&&part.blendMode!=="normal")throw Error("Pruning requires normal blended hair");
 const bitmap=await createImageBitmap(plan.asset?.blob??await (await fetch(plan.source)).blob(),{premultiplyAlpha:"none"});
 const canvas=document.createElement("canvas");
 try{
  if(bitmap.width!==plan.w||bitmap.height!==plan.h)throw Error("Atlas dimensions changed");
  const r=plan.rect;canvas.width=r.w;canvas.height=r.h;
  const ctx=canvas.getContext("2d",{willReadFrequently:true});if(!ctx)throw Error("Canvas unavailable");
  ctx.drawImage(bitmap,r.x,r.y,r.w,r.h,0,0,r.w,r.h);
  return hairEmptyMarginPlan(part.mesh,ctx.getImageData(0,0,r.w,r.h).data,r,plan.w,plan.h);
 }finally{bitmap.close();canvas.width=canvas.height=0;}
}
async function replacePixels(plan:ReturnType<typeof texturePlan>,file:File|undefined,doc:EditorDocument,allowShape=false,refineShape=false,trimShape=false,crop?:HairCrop,frame?:HairFrame){
 if(crop?file!==undefined||!allowShape||refineShape||trimShape:!file||file.type!=="image/png"||file.size<1||file.size>LIMITS.file)throw Error("PNG input or crop required");
 const r=plan.rect,[sw,sh]=file?pngSize(await file.slice(0,33).arrayBuffer()):[r.w,r.h],w=r.w,h=r.h;
 if(!frame&&(sw!==w||sh!==h))throw Error("Replacement dimensions must match source crop");
 if(frame&&(!file||crop||!allowShape||refineShape||trimShape))throw Error("Invalid framed hair replacement");
 const part=doc.findPart(plan.owners[0]),fullCoverage=!!frame&&!!part.mesh&&!!part.texture&&rectangularCoverage(part.mesh,part.texture.uv);
 let atlas:ImageBitmap|undefined,replacement:ImageBitmap|undefined;
 const canvas=document.createElement("canvas"),patch=document.createElement("canvas");
 try{
  atlas=await createImageBitmap(plan.asset?.blob??await (await fetch(plan.source)).blob(),{premultiplyAlpha:"none"});
  if(file)replacement=await createImageBitmap(file,{premultiplyAlpha:"none"});
  if(atlas.width!==plan.w||atlas.height!==plan.h||(replacement&&(replacement.width!==sw||replacement.height!==sh)))throw Error("Decoded dimensions differ");
  canvas.width=plan.w;canvas.height=plan.h;patch.width=w;patch.height=h;
  const ctx=canvas.getContext("2d",{willReadFrequently:true}),pc=patch.getContext("2d",{willReadFrequently:true});
  if(!ctx||!pc)throw Error("Canvas unavailable");
  ctx.drawImage(atlas,0,0);
  const old=ctx.getImageData(r.x,r.y,w,h);
  if(replacement){if(frame){pc.imageSmoothingQuality="high";pc.drawImage(replacement,frame.x,frame.y,frame.width,frame.height);}else pc.drawImage(replacement,0,0);}
  else {
   if(!crop)throw Error("Missing hair crop");
   // Keep original coordinates and RGBA inside the selected rectangle. No
   // resampling, new opaque pixels, UV changes or deformation changes.
   pc.putImageData(old,0,0);
   pc.clearRect(0,0,w,crop.top);pc.clearRect(0,h-crop.bottom,w,crop.bottom);
   pc.clearRect(0,0,crop.left,h);pc.clearRect(w-crop.right,0,crop.right,h);
  }
  const next=pc.getImageData(0,0,w,h);
  let changed=false,visible=false;let bounds:PixelBounds|undefined;
  for(let i=0;i<old.data.length;i+=4){
   const alphaChanged=old.data[i+3]!==next.data[i+3];
   if(alphaChanged&&!allowShape)throw Error("Alpha footprint changed; requires partial rig");
   if(frame&&!fullCoverage&&next.data[i+3]>0&&old.data[i+3]===0)throw Error("New pixels outside existing hair coverage; source-aware re-rig required");
   if(alphaChanged&&refineShape){const x=(i/4)%w,y=Math.floor(i/4/w);if(!bounds)bounds={left:x,top:y,right:x+1,bottom:y+1};else{bounds.left=Math.min(bounds.left,x);bounds.top=Math.min(bounds.top,y);bounds.right=Math.max(bounds.right,x+1);bounds.bottom=Math.max(bounds.bottom,y+1);}}
   if(next.data[i+3]>0)visible=true;
   if(alphaChanged||old.data[i]!==next.data[i]||old.data[i+1]!==next.data[i+1]||old.data[i+2]!==next.data[i+2])changed=true;
  }
  if(!visible)throw Error("Replacement layer is empty");
  if(!changed)throw Error("No pixel changes");
  const triangles=refineShape?changedShapeTriangles(doc,plan,bounds):[];
  const trim=trimShape?silhouettePlan(doc,plan,next.data):undefined;
  ctx.clearRect(r.x,r.y,w+2,h+2);ctx.putImageData(next,r.x,r.y);
  ctx.drawImage(patch,w-1,0,1,h,r.x+w,r.y,2,h);
  ctx.drawImage(patch,0,h-1,w,1,r.x,r.y+h,w,2);
  ctx.drawImage(patch,w-1,h-1,1,1,r.x+w,r.y+h,2,2);
  if(plan.asset){
   const blob=await new Promise<Blob>((resolve,reject)=>canvas.toBlob(b=>b?resolve(b):reject(Error("PNG encode")),"image/png"));
   const [width,height]=pngSize(await blob.slice(0,33).arrayBuffer());
   const sha256=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",await blob.arrayBuffer())),b=>b.toString(16).padStart(2,"0")).join("");
   return {source:doc.retainLocalTexture({sha256,width,height,blob}),triangles,trim};
  }
  const source=canvas.toDataURL("image/png");
  if(!source.startsWith("data:image/png;base64,")||source.length>LIMITS.model)throw Error("Replacement exceeds budget");
  return {source,triangles,trim};
 }finally{atlas?.close();replacement?.close();canvas.width=canvas.height=patch.width=patch.height=0;}
}
export function installLocalEditorCommands(available:()=>boolean,previewReady:(revision:number)=>boolean){
 let replacing=false;
 const ready=(s:ReturnType<typeof useEditorStore.getState>)=>available()&&!replacing&&!s.importing&&!s.capture&&previewReady(s.revision);
 // Local-only agent review; no network provider or new remote grant.
 let reviewBusy=false;
 const identity=(q:Record<string,unknown>)=>{
  const s=useEditorStore.getState();
  if(q.session!==session||q.revision!==s.revision||!ready(s)||Object.keys(s.partTextures).length)throw Error("Stale or busy editor");
  if(!s.doc.getModel().parts.length)throw Error("No loaded model");
  return s;
 };
 const failure=(e:unknown)=>({ok:false,error:String(e).slice(0,512),localOnly:true});
 Object.assign(window,{
  sbrIkiAgentPlan:(input:unknown)=>{
   try{
    const q=obj(input);exact(q,["session","revision"]);const s=identity(q);
    return {ok:true,protocol:"sbr-agent-review/1",session,revision:s.revision,localOnly:true,
     capabilities:{reviewGeometry:"available",renderPose:"available",edit:"local_allowlist",imageInference:"not_verified",remote:"not_negotiated",publish:"not_permitted_by_this_contract"},
     operations:agentOps,legacyOperations:ops,advancedOperations:advancedAgentOps,detailedOperations:detailedAgentOps,transferOperations:transferAgentOps,templateOperations:templateAgentOps,poseOperations:poseAgentOps,physicsOperations:physicsAgentOps,motionOperations:motionAgentOps,hairCropOperations:["part.hair_crop"],hairReplaceOperations:["part.hair_replace"],hairOptimizeOperations:["part.hair_optimize"],hairOptimizeTargets:s.doc.getModel().parts.flatMap(p=>{if(!/^(hair_back|hair_front|extra_hair_[A-Za-z0-9_]+)$/.test(p.id))return [];try{const plan=texturePlan(s.doc,p.id);if(!hairCropAllowed(s.doc,plan))return [];return [{id:p.id,prune:!p.blendMode||p.blendMode==="normal",sway:hairSwayWarps(p).length>0}];}catch{return [];}}),hairCropTargets:s.doc.getModel().parts.filter(p=>/^(hair_back|hair_front|extra_hair_[A-Za-z0-9_]+)$/.test(p.id)).flatMap(p=>{try{const plan=texturePlan(s.doc,p.id);return hairCropAllowed(s.doc,plan)?[{id:p.id,width:plan.rect.w,height:plan.rect.h}]:[];}catch{return [];}}),localFoldRepair:"sbrIkiLocalFoldRepair",reviewView:reviewView(s.doc.getModel()),visualComparison:{begin:"sbrIkiComparisonBegin",finish:"sbrIkiComparisonFinish",cancel:"sbrIkiComparisonCancel"},motionReview:"sbrIkiMotionReview",...agentModelReviewPlan(s.doc.getModel()),visualReview:"required",deviceQA:"not_verified"};
   }catch(e){return failure(e);}
  },
  sbrIkiMotionReview:(input:unknown)=>{
   try{
    if(reviewBusy)throw Error("Review already running");
    const q=obj(input);exact(q,["session","revision","clip","options"]);
    if(new TextEncoder().encode(JSON.stringify(q)).length>8192)throw Error("Request exceeds budget");
    const s=identity(q);
    return {ok:true,protocol:"sbr-motion-runtime-review/1",session,revision:s.revision,localOnly:true,...reviewMotionRuntime(s.doc.getModel(),parseMotionDraft(q.clip),parseMotionRuntimeOptions(q.options))};
   }catch(e){return failure(e);}
  },
  sbrIkiAgentApply:(input:unknown)=>{
   try{
    if(reviewBusy)throw Error("Review already running");
    const q=obj(input);exact(q,["session","revision","edit"]);
    if(new TextEncoder().encode(JSON.stringify(q)).length>8192)throw Error("Request exceeds budget");
    const s=identity(q),m=s.doc.getModel(),edit=obj(q.edit);
    const type=one(edit.type,agentOps);
    const advanced=([...advancedAgentOps,...detailedAgentOps,...transferAgentOps,...templateAgentOps,...poseAgentOps,...physicsAgentOps,...motionAgentOps] as readonly string[]).includes(type);
    const command=advanced?buildAdvancedAgent(edit):build(edit);
    const extra=["mesh.point","mesh.refine","mesh.coarsen","part.sway","mesh.points","mesh.smooth"].includes(type)?meshPointPoses(m,id(edit.id)):type==="keyform.point"||type==="keyform.points"?(keyInfo(m,edit.target as KeyTarget)?.poses??[]):[];
    // Same reviewed transaction and undo history as manual tools.
    // Advanced commands use the browser model validator, never legacy native serialization.
    if(!s.runCommand(new Reviewed(command,extra,!advanced)))throw Error(useEditorStore.getState().editError??"Edit rejected");
    return {ok:true,protocol:"sbr-agent-review/1",session,revision:useEditorStore.getState().revision,operation:type,localOnly:true,visualReview:"required",remote:"not_negotiated"};
   }catch(e){return failure(e);}
  },
  sbrIkiAgentReview:async(input:unknown)=>{
   if(reviewBusy)return failure("Review already running");
   try{
    const q=obj(input);exact(q,["session","revision"]);const before=identity(q);
    reviewBusy=true;
    const unchanged=()=>{const now=identity(q);if(now.doc!==before.doc||now.importSeq!==before.importSeq)throw Error("Document changed during review");};
    try{
     validateSbrDocument(before.doc,false);
     const result=await reviewRigQuality(before.doc.getModel(),()=>unchanged());
     unchanged();
     return {ok:true,protocol:"sbr-agent-review/1",session,revision:before.revision,localOnly:true,
      geometry:result.issues.length?"issues":"passed",testedPoses:result.poses,issueCount:result.issues.length,issues:result.issues.slice(0,24).map(v=>v.slice(0,240)),
      issueDetails:result.details,issueDetailsTruncated:result.details.length<result.issues.length,
      resourceAudit:rigResourceAudit(before.doc.getModel()),visualReview:"required",deviceQA:"not_verified"};
    }finally{reviewBusy=false;}
   }catch(e){return failure(e);}
  },
  // Local-only proposal/apply. Reuse the full authoring sweep; no remote
  // capability or automatic publication. Never weaken a neutral defect.
  sbrIkiLocalFoldRepair:async(input:unknown)=>{
   if(reviewBusy||replacing)return failure("Editor busy");
   try{
    const q=obj(input),keys=["session","revision","id","parameter","apply"];
    for(const optional of ["parameterY","eyeSide"])if(Object.prototype.hasOwnProperty.call(q,optional))keys.push(optional);
    exact(q,keys);
    const s=identity(q),partId=id(q.id),parameter=id(q.parameter),parameterY=q.parameterY===undefined?undefined:id(q.parameterY),eyeSide=q.eyeSide===undefined?undefined:one(q.eyeSide,["L","R"] as const),apply=bool(q.apply);
    const m=s.doc.getModel(),part=m.parts.find(p=>p.id===partId),param=m.parameters.find(p=>p.id===parameter);
    if(!part?.mesh||!param||(parameterY===undefined?!part.warps?.some(w=>w.parameter===parameter):part.warp2d?.parameter!==parameter||part.warp2d.parameterY!==parameterY||!m.parameters.some(p=>p.id===parameterY)))throw Error("Select part-local motion");
    const group=eyeSide===undefined?undefined:eyeRepairGroup(m,eyeSide);
    if(group&&!group.parts.includes(partId))throw Error("Select an eye consumer or lash");
    reviewBusy=true;
    const unchanged=()=>{const now=identity(q);if(now.doc!==s.doc||now.importSeq!==s.importSeq)throw Error("Document changed during repair");};
    try{
     validateSbrDocument(s.doc,false);
     const rest=checkFolds(m,{poses:[{name:"rest",values:{}}],...reviewFoldPolicy(m)});
     if(rest.offenders.length)throw Error("Neutral geometry needs manual repair");
     const before=await reviewRigQuality(m,()=>unchanged());
     unchanged();
     if(!group&&(before.issues.length!==1||before.details.length!==1))throw Error("Repair requires exactly one measured failing part");
     if(group&&(!before.issues.length||before.issues.length>6||before.details.length!==before.issues.length||!before.details.some(d=>d.target.id===partId)))throw Error("Eye repair requires complete measured group failures");
     const targets:{id:string;triangle:number;pose:Record<string,number>}[]=[];
     for(const issue of before.details){
      const active=[parameter,...(parameterY===undefined?[]:[parameterY])].some(key=>issue.pose[key]!==undefined&&issue.pose[key]!==m.parameters.find(p=>p.id===key)?.default);
      if(issue.target.kind!=="part"||!(group?group.parts.includes(issue.target.id):issue.target.id===partId)||!("triangle" in issue.where)||!active)throw Error("Selected channel not active in failing triangle or failure outside group");
      targets.push({id:issue.target.id,triangle:issue.where.triangle,pose:issue.pose});
     }
     for(const adjacent of [false,true])for(const strength of [.75,.5,.25]){
      let candidate=m;const steps:EditCommand[]=[],regions:{id:string;triangle:number;vertices:number[]}[]=[];
      let changed=false;
      for(const target of targets){
       const original=m.parts.find(p=>p.id===target.id)!;
       let trial:ReturnType<typeof localFoldRepairCandidate>;
       try{trial=localFoldRepairCandidate(candidate,target.id,parameter,target.triangle,strength,parameterY,adjacent,eyeSide);}catch(e){
        if(adjacent&&String(e).includes("No bounded adjacent repair region")){
         trial=localFoldRepairCandidate(candidate,target.id,parameter,target.triangle,strength,parameterY,false,eyeSide);
        }else throw e;
       }
       candidate=trial.candidate;changed=true;
       steps.push(new InstallLocalFoldRepair(target.id,structuredClone({warps:original.warps,warp2d:original.warp2d}),{warps:trial.warps,warp2d:trial.warp2d}));
       regions.push({id:target.id,triangle:target.triangle,vertices:trial.vertices});
      }
      if(!changed)throw Error("No local motion to repair");
      // The same neutral landing must hold for the entire affected eye,
      // including the unchanged mask and nonfailing consumers.
      const ids=group?[group.mask,...group.parts]:targets.map(t=>t.id),a=landParts(m,{},ids),b=landParts(candidate,{},ids);
      for(const id of ids){
       const x=a.get(id),y=b.get(id);
       if(!x||!y||x.length!==y.length||x.some((v,i)=>!Number.isFinite(y[i])||Math.abs(v-y[i])>.002))throw Error("Repair changes neutral landing");
      }
      const after=await reviewRigQuality(candidate,()=>unchanged());
      unchanged();
      if(after.issues.length)continue;
      if(apply&&!s.runCommand(new Reviewed(new ReplaceAndRefine(steps),targets.map(t=>t.pose),false)))throw Error(useEditorStore.getState().editError??"Repair rejected");
      const selected=regions.find(r=>r.id===partId)!;
      return {ok:true,protocol:"sbr-agent-review/1",operation:"keyform.repair_local",session,revision:useEditorStore.getState().revision,localOnly:true,applied:apply,id:partId,parameter,...(parameterY===undefined?{}:{parameterY}),...(group?{eyeSide,mask:group.mask,groupParts:group.parts,regions}:{}),region:adjacent?"edge_ring":"triangle",triangle:selected.triangle,vertices:selected.vertices,strength,before:{issues:before.issues.length,testedPoses:before.poses},after:{issues:after.issues.length,testedPoses:after.poses},visualReview:"required",deviceQA:"not_verified"};
     }
     throw Error("No safe local repair; retain original motion");
    }finally{reviewBusy=false;}
   }catch(e){return failure(e);}
  },
  sbrIkiLocalReviewImage:(input:unknown)=>{
   try{
    const q=obj(input);exact(q,["session","revision","case"]);const s=identity(q);
    if(reviewBusy)throw Error("Review already running");
    const selected=agentModelReviewPlan(s.doc.getModel()).cases.find(c=>c.name===q.case);
    if(!selected)throw Error("Unknown review pose");
    const bridge=window as unknown as {
     sbrIkiPreviewBegin?:(pose:Record<string,number>)=>number;
     sbrIkiPreviewChunk?:(offset:number,length:number)=>string|null;
     sbrIkiPreviewEnd?:()=>void;
    };
    if(!bridge.sbrIkiPreviewBegin||!bridge.sbrIkiPreviewChunk||!bridge.sbrIkiPreviewEnd)throw Error("Local preview unavailable");
    try{
     const bytes=bridge.sbrIkiPreviewBegin(selected.pose);
     if(!Number.isSafeInteger(bytes)||bytes<8||bytes>2*1024*1024)throw Error("Actual renderer preview failed");
     // Chunk size is divisible by three; only the last may have padding.
     const chunks:string[]=[];
     for(let offset=0;offset<bytes;offset+=24576){
      const length=Math.min(24576,bytes-offset),chunk=bridge.sbrIkiPreviewChunk(offset,length);
      if(typeof chunk!=="string"||chunk.length!==4*Math.ceil(length/3))throw Error("Preview chunk unavailable");
      chunks.push(chunk);
     }
     const now=identity(q);if(now.doc!==s.doc||now.importSeq!==s.importSeq)throw Error("Review revision changed");
     const data=chunks.join("");
     if(!data.startsWith("iVBORw0KGgo"))throw Error("Preview PNG unavailable");
     return {ok:true,session,revision:s.revision,case:selected.name,pose:selected.pose,bytes,image:"data:image/png;base64,"+data,visualReview:"required",localOnly:true};
    }finally{bridge.sbrIkiPreviewEnd();}
   }catch(e){return failure(e);}
  },
  sbrIkiAgentPreview:(input:unknown)=>{
   try{
    const q=obj(input);exact(q,["session","revision","case"]);const s=identity(q);
    if(reviewBusy)throw Error("Review already running");
    const selected=agentModelReviewPlan(s.doc.getModel()).cases.find(c=>c.name===q.case);
    if(!selected)throw Error("Unknown review pose");
    const begin=(window as unknown as {sbrIkiPreviewBegin?:(pose:Record<string,number>)=>number}).sbrIkiPreviewBegin;
    if(!begin)throw Error("Local preview unavailable");
    const bytes=begin(selected.pose);if(!bytes)throw Error("Actual renderer preview failed");
    return {ok:true,protocol:"sbr-agent-review/1",session,revision:s.revision,localOnly:true,case:selected.name,pose:selected.pose,bytes,visualReview:"required"};
   }catch(e){return failure(e);}
  }
 });
 const editHair=async(input:unknown,replaceHair:boolean)=>{
  if(replacing||reviewBusy)return failure("Editor busy");
  try{
   const q=obj(input);exact(q,replaceHair?["session","revision","id","asset_sha256","frame"]:["session","revision","id","margins"]);
   const s=identity(q),plan=texturePlan(s.doc,id(q.id));
   if(!hairCropAllowed(s.doc,plan))throw Error("Crop requires independent hair without mask dependencies");
   const margins=replaceHair?undefined:cropMargins(q.margins,plan.rect.w,plan.rect.h),frame=replaceHair?hairFrame(q.frame,plan.rect.w,plan.rect.h):undefined;
   const hash=replaceHair?q.asset_sha256:undefined;
   if(replaceHair&&(typeof hash!=="string"||!/^[a-f0-9]{64}$/.test(hash)))throw Error("Invalid replacement hash");
   const poses=meshPointPoses(s.doc.getModel(),id(q.id));
   replacing=true;
   try{
    let file:File|undefined;
    if(replaceHair){
     const response=await fetch("./local-replacement/"+hash+".png",{cache:"no-store",redirect:"error"});
     if(!response.ok||response.headers.get("Content-Type")!=="image/png")throw Error("Replacement unavailable");
     const blob=await response.blob();
     if(blob.size<1||blob.size>2*1024*1024)throw Error("Replacement budget");
     const actual=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",await blob.arrayBuffer())),b=>b.toString(16).padStart(2,"0")).join("");
     if(actual!==hash)throw Error("Replacement hash mismatch");
     file=new File([blob],"replacement.png",{type:"image/png"});
    }
    const after=await replacePixels(plan,file,s.doc,true,false,false,margins,frame),current=useEditorStore.getState();
    if(current.doc!==s.doc||current.revision!==s.revision||current.importSeq!==s.importSeq||current.importing||current.capture||!available()||!previewReady(current.revision))throw Error("Editor changed during crop");
    if(!current.runCommand(new Reviewed(new ReplaceAtlas(plan.index,plan.source,after.source),poses)))throw Error(useEditorStore.getState().editError??"Crop rejected");
    return {ok:true,session,revision:useEditorStore.getState().revision,owners:plan.owners,protocol:"sbr-agent-review/1",operation:replaceHair?"part.hair_replace":"part.hair_crop",localOnly:true,visualReview:"required"};
   }finally{replacing=false;}
  }catch(e){return failure(e);}
 };
 Object.assign(window,{sbrIkiLocalCropHair:(input:unknown)=>editHair(input,false),sbrIkiLocalReplaceHair:(input:unknown)=>editHair(input,true)});
 Object.assign(window,{sbrIkiLocalOptimizeHair:async(input:unknown)=>{
  if(replacing||reviewBusy)return failure("Editor busy");
  try{
   const q=obj(input);exact(q,["session","revision","id","prune","swayScale"]);
   const s=identity(q),partId=id(q.id),plan=texturePlan(s.doc,partId);
   if(!hairCropAllowed(s.doc,plan))throw Error("Optimization requires independent hair");
   const prune=bool(q.prune),strength=num(q.swayScale,0,1);
   if(!prune&&strength===1)throw Error("No optimization requested");
   const poses=meshPointPoses(s.doc.getModel(),partId);
   replacing=true;
   try{
    const cut=prune?await hairPruneFromAtlas(s.doc,plan):undefined;
    const current=useEditorStore.getState();
    if(current.doc!==s.doc||current.revision!==s.revision||current.importSeq!==s.importSeq||current.importing||current.capture||!available()||!previewReady(current.revision))throw Error("Editor changed during optimization");
    const steps:EditCommand[]=[];
    if(strength!==1)steps.push(new ScaleHairSway(partId,strength));
    if(cut&&(cut.removedTriangles||cut.removedVertices))steps.push(new TrimSilhouette(partId,{vertices:cut.vertices.map(i=>({ids:[i],weights:[1]})),indices:cut.indices}));
    if(!steps.length)throw Error("No empty hair margins");
    if(!current.runCommand(new Reviewed(new ReplaceAndRefine(steps),poses)))throw Error(useEditorStore.getState().editError??"Hair optimization rejected");
    return {ok:true,session,revision:useEditorStore.getState().revision,operation:"part.hair_optimize",protocol:"sbr-agent-review/1",removedTriangles:cut?.removedTriangles??0,removedVertices:cut?.removedVertices??0,swayScale:strength,localOnly:true,visualReview:"required"};
   }finally{replacing=false;}
  }catch(e){return failure(e);}
 }});
 Object.assign(window,{sbrIkiLocalReplaceTexture:async(input:unknown,file:File)=>{
  if(replacing)return {ok:false,error:"Editor busy"};
  try{
   const q=obj(input);if(!("allowShape" in q))q.allowShape=false;if(!("refineShape" in q))q.refineShape=false;if(!("trimShape" in q))q.trimShape=false;if(!("resizeShape" in q))q.resizeShape=false;exact(q,["session","revision","id","owners","allowShape","refineShape","trimShape","resizeShape"]);if(typeof q.allowShape!=="boolean"||typeof q.refineShape!=="boolean"||typeof q.trimShape!=="boolean"||typeof q.resizeShape!=="boolean"||((q.refineShape||q.trimShape||q.resizeShape)&&!q.allowShape)||[q.refineShape,q.trimShape,q.resizeShape].filter(Boolean).length>1)throw Error("Invalid shape option");const s=useEditorStore.getState();
   if(q.session!==session||q.revision!==s.revision||!ready(s))throw Error("Stale or busy editor");
   if(Object.keys(s.partTextures).length)throw Error("Uncommitted source texture table");
   const plan=texturePlan(s.doc,id(q.id));
   if(!Array.isArray(q.owners)||JSON.stringify(q.owners.map(id).sort())!==JSON.stringify(plan.owners))throw Error("Shared owners must match");
   if(q.allowShape&&!shapeReplacementAllowed(s.doc,plan))throw Error("Shape change requires an independent full-grid accessory");
   const part=s.doc.findPart(id(q.id));
   if(q.trimShape&&!trimAllowed(s.doc,plan))throw Error("Silhouette trim requires an independent affine full-grid accessory");
   if(q.allowShape&&(part.warps?.length||part.warp2d)&&!q.refineShape&&!q.trimShape&&!q.resizeShape)throw Error("Authored keyforms require shape refinement");
   // Preflight authored target sizes before allocating any replacement image.
   const poses=q.allowShape?meshPointPoses(s.doc.getModel(),part.id):[];
   if(1+2*s.doc.getModel().parameters.filter(p=>p.min!==p.max).length+poses.length>640)throw Error("Pose budget exceeded");
   replacing=true;
   try{
    if(q.resizeShape){
     const next=await prepareResize(s.doc,plan,file),current=useEditorStore.getState();
     if(current.doc!==s.doc||current.revision!==s.revision||current.importing||current.capture||!available()||!previewReady(current.revision))throw Error("Editor changed during replacement");
     if(!current.runCommand(new Reviewed(new ResizeAccessory(part.id,plan.index,plan.source,next),poses)))throw Error(useEditorStore.getState().editError??"Resize rejected");
     return {ok:true,session,revision:useEditorStore.getState().revision,owners:plan.owners,resized:true,textureIndex:next.index,pageAction:next.previousSource===undefined?"append":next.index===plan.index?"replace":"reuse",localOnly:true};
    }
    const after=await replacePixels(plan,file,s.doc,q.allowShape,q.refineShape,q.trimShape),current=useEditorStore.getState();
    if(current.doc!==s.doc||current.revision!==s.revision||current.importing||current.capture||!available()||!previewReady(current.revision))throw Error("Editor changed during replacement");
    const texture=new ReplaceAtlas(plan.index,plan.source,after.source);
    const edit=after.trim?new ReplaceAndRefine([texture,new TrimSilhouette(part.id,after.trim)]):after.triangles.length?new ReplaceAndRefine([texture,...after.triangles.map(t=>new RefineMeshTriangle(plan.owners[0],t))]):texture;
    if(!current.runCommand(new Reviewed(edit,poses)))throw Error(useEditorStore.getState().editError??"Replacement rejected");
    return {ok:true,session,revision:useEditorStore.getState().revision,owners:plan.owners,refinedTriangles:after.triangles.length,trimmedTriangles:after.trim?after.trim.indices.length/3:0,localOnly:true};
   }finally{replacing=false;}
  }catch(e){return {ok:false,error:String(e).slice(0,512)};}
 }});

 Object.assign(window,{sbrIkiLocalCommand:(input:unknown)=>{
  try{
   const q=obj(input);if(JSON.stringify(q).length>8192)throw Error("Request exceeds budget");
   const s=useEditorStore.getState(),m=s.doc.getModel();
   if(q.op==="inspect"){
    exact(q,["op","offset"]);const offset=int(q.offset,0,LIMITS.parts);
    return {ok:true,session,revision:s.revision,ready:ready(s),operations:ops,parts:m.parts.slice(offset,offset+16).map(p=>({id:p.id,width:p.width,height:p.height,order:p.order,transform:p.transform,deformer:p.deformer})),next:offset+16<m.parts.length?offset+16:null};
   }
   if(q.op==="read"){
    exact(q,["op","session","revision","section","id","offset","axis","frame"]);
    if(q.session!==session||q.revision!==s.revision)throw Error("Stale editor session/revision");
    if(!available()||s.importing||s.capture)throw Error("Editor busy");
    const offset=int(q.offset,0,1000000);
    const section=one(q.section,["parameters","deformers","chains","keytargets","part","dependencies","texture.region","mesh.vertices","mesh.uvs","mesh.indices","keyform.part","keyform.grid"]);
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
     else if(section==="texture.region"){const {index,w,h,rect,owners}=texturePlan(s.doc,part.id);data={index,width:w,height:h,rect,owners};}
     else if(section==="dependencies")data={parent:part.deformer??null,maskUsers:m.parts.filter(x=>x.clip?.masks.includes(part.id)).map(x=>x.id),occlusionUsers:m.parts.filter(x=>x.occlusion?.by.includes(part.id)).map(x=>x.id),clip:part.clip??null,occlusion:part.occlusion??null,warpCount:part.warps?.length??0,warp2d:!!part.warp2d,textureIndex:part.texture?.index??null,atlasPeers:part.texture?m.parts.filter(x=>x.id!==part.id&&x.texture?.index===part.texture?.index).map(x=>x.id):[],chainAnchors:(m.physicsChains??[]).filter(x=>x.anchorDeformer===part.deformer).map(x=>x.id)};
     else{if(!part.mesh)throw Error("No explicit mesh");data=page(section==="mesh.vertices"?part.mesh.vertices:section==="mesh.uvs"?part.mesh.uvs:part.mesh.indices,128);}
    }
    const result={ok:true,session,revision:s.revision,section,data,localOnly:true};
    if(new TextEncoder().encode(JSON.stringify(result)).length>32768)throw Error("Read result exceeds budget");
    return result;
   }
   exact(q,["op","session","revision","edit"]);
   if(q.op!=="apply"||q.session!==session||q.revision!==s.revision)throw Error("Stale editor session/revision");
   if(!ready(s))throw Error("Editor busy or preview not ready");
   const edit=obj(q.edit),command=build(edit);
   const extra=(edit.type==="mesh.point"||edit.type==="mesh.refine"||edit.type==="mesh.coarsen")?meshPointPoses(m,id(edit.id)):edit.type==="keyform.point"?(keyInfo(m,edit.target as KeyTarget)?.poses??[]):[];
   if(!s.runCommand(new Reviewed(command,extra)))throw Error(useEditorStore.getState().editError??"Edit rejected");
   return {ok:true,session,revision:useEditorStore.getState().revision,localOnly:true};
  }catch(e){return {ok:false,error:String(e).slice(0,512)};}
 }});
}
