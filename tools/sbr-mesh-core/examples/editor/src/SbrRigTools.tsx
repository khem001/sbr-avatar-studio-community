import { useEffect, useState } from "react";
import type { EditCommand } from "@ikijs/editor";
import { motionTransferFrames } from "@ikijs/engine";
import { Reviewed, MoveMeshPoint, MoveMeshPoints, smoothMeshPoints, TransferPartMotionBatch, CreatePartKeyform, CreateCustomParameter, CreatePoseLattice, EditPoseBatch, type PoseEditJob, meshPointPoses, canRebuildSupplementalSway, RebuildSupplementalSway, SetPartMask, SetPartBlend, MoveMaskGroup, SetCustomExpression, RebuildPartKeyforms, RefineLayerTopology, BakeAccessoryAttachment, canBakeAttachment, attachmentParents, BrushPartMotion, pairedMotionBrush, reviewSeamMotion, previewSeamRepair } from "./local-editor-commands";
import { keyTargets, keyInfo, SetKeyPoint, SetKeyPoints } from "./keyform-edit";
import { eligiblePart, AddHangingChain } from "./chain-author";
import { SetChainSegment, TunePhysicsBatch, reviewPhysicsRig, suggestPhysicsTuning, type PhysicsSuggestion, type PhysicsTuneJob, type PhysicsTuneReport } from "./chain-edit";
import { useEditorStore } from "./store";
import { sharedMaskGroup,customExpressionChannels,customExpressionFromPose,suggestSeamLinks,type RigResourceAudit } from "./rig-quality.mjs";

export function SbrRigTools(){
 const doc=useEditorStore(s=>s.doc);
 const revision=useEditorStore(s=>s.revision);
 const busy=useEditorStore(s=>s.importing||s.capture!==null);
 const run=useEditorStore(s=>s.runCommand);
 const model=doc.getModel();
 void revision;
 const targets=keyTargets(model), [targetKey,setTarget]=useState(""),[frame,setFrame]=useState(0),[point,setPoint]=useState(0),[axis,setAxis]=useState(0);
 const [keyValue,setKeyValue]=useState("");
 const [keySelection,setKeySelection]=useState("");
 const [transferSource,setTransferSource]=useState(""),[transferTarget,setTransferTarget]=useState(""),[transferParameter,setTransferParameter]=useState(""),[transferMode,setTransferMode]=useState<"surface"|"seam">("surface"),[transferStrength,setTransferStrength]=useState("100"),[transferLinks,setTransferLinks]=useState("");
 const transferPart=model.parts.find(p=>p.id===transferSource);
 const [newChannelPart,setNewChannelPart]=useState(""),[newChannelParameter,setNewChannelParameter]=useState(""),[newChannelStops,setNewChannelStops]=useState("");
 const newChannelDriver=model.parameters.find(p=>p.id===newChannelParameter);
 const [customDriverId,setCustomDriverId]=useState(""),[customDriverName,setCustomDriverName]=useState(""),[customMin,setCustomMin]=useState("-1"),[customMax,setCustomMax]=useState("1"),[customRest,setCustomRest]=useState("0");
 const [latticeY,setLatticeY]=useState("");
 const [poseQueue,setPoseQueue]=useState<{revision:number;jobs:PoseEditJob[]}>({revision:-1,jobs:[]});
 const [partialStrength,setPartialStrength]=useState("100");
 const [brushRadius,setBrushRadius]=useState("20"),[brushStrength,setBrushStrength]=useState("50"),[brushPaired,setBrushPaired]=useState(false);
 const [brushConnected,setBrushConnected]=useState(false);
 const target=targets.find(t=>JSON.stringify(t)===targetKey);
 const info=target?keyInfo(model,target):undefined;
 const fi=Math.min(frame,Math.max(0,(info?.frames.length??1)-1)), pi=Math.min(point,Math.max(0,(info?.points.length??2)/2-1));
 const current=info?.frames[fi]?.offsets[pi*2+axis];
 const brushPair=target&&info?pairedMotionBrush(model,target,pi):null;
 const validBrush=Number.isFinite(number(brushRadius))&&number(brushRadius)>=2&&number(brushRadius)<=100&&Number.isFinite(number(brushStrength))&&number(brushStrength)>=0&&number(brushStrength)<=125&&(!brushPaired||!!brushPair);
 const chains=model.physicsChains??[],[chainId,setChain]=useState(""),[segment,setSegment]=useState(0),[field,setField]=useState<"mass"|"stiffness"|"damping"|"scale"|"restAngle">("damping"),[chainValue,setChainValue]=useState("");
 const chain=chains.find(c=>c.id===chainId),si=Math.min(segment,Math.max(0,(chain?.segments.length??1)-1)),seg=chain?.segments[si];
 const coefficient=seg?(field==="scale"?seg.output.scale:seg[field]??0):undefined;
 const [physicsKind,setPhysicsKind]=useState<"spring"|"chain">("spring"),[physicsId,setPhysicsId]=useState(""),[physicsSegment,setPhysicsSegment]=useState("-1"),[physicsField,setPhysicsField]=useState("damping"),[physicsValue,setPhysicsValue]=useState("");
 const [physicsQueue,setPhysicsQueue]=useState<{revision:number;jobs:PhysicsTuneJob[]}>({revision:-1,jobs:[]});
 const [physicsReport,setPhysicsReport]=useState<{revision:number;report:PhysicsTuneReport}|null>(null);
 const [physicsSuggestion,setPhysicsSuggestion]=useState<{revision:number;kind:"spring"|"chain";id:string;value:PhysicsSuggestion}|null>(null);
 const [physicsSearching,setPhysicsSearching]=useState(false);
 const activeSuggestion=physicsSuggestion?.revision===revision&&physicsSuggestion.kind===physicsKind&&physicsSuggestion.id===physicsId?physicsSuggestion.value:null;
 const candidates=model.parts.filter(p=>eligiblePart(model,p));
 const [root,setRoot]=useState(""),[middle,setMiddle]=useState(""),[tip,setTip]=useState("");
 const anchor=candidates.find(p=>p.id===root);
 const siblings=candidates.filter(p=>p.deformer===anchor?.deformer&&p.id!==root);
 const [message,setMessage]=useState("");
 const [reviewBusy,setReviewBusy]=useState(false),[reviewNote,setReviewNote]=useState("");
 const [reviewResult,setReviewResult]=useState<{revision:number;geometry:string;testedPoses:number;issueCount:number;issues:string[];resourceAudit?:RigResourceAudit}|null>(null);
 type ReviewCase={name:string;pose:Record<string,number>};
 type ReviewImage={revision:number;case:string;image:string;bytes:number};
 const [reviewCases,setReviewCases]=useState<{revision:number;session:string;cases:ReviewCase[]}|null>(null);
 const [reviewImage,setReviewImage]=useState<ReviewImage|null>(null),[reviewSeen,setReviewSeen]=useState<string[]>([]);
 const [reviewImageNote,setReviewImageNote]=useState("");
 // Drop the one retained PNG and all progress when the model changes.
 useEffect(()=>{setReviewCases(null);setReviewImage(null);setReviewSeen([]);setReviewImageNote("");},[doc,revision]);
 function renderReviewCase(plan:{revision:number;session:string;cases:ReviewCase[]},name:string){
  setReviewImage(null);setReviewImageNote("");
  try{
   const now=useEditorStore.getState();
   if(now.doc!==doc||now.revision!==plan.revision||!plan.cases.some(c=>c.name===name))throw Error("Review is stale — run again");
   const bridge=window as unknown as {sbrIkiLocalReviewImage?:(q:unknown)=>{ok:boolean;revision:number;case:string;image:string;bytes:number;error?:string}};
   const result=bridge.sbrIkiLocalReviewImage?.({session:plan.session,revision:plan.revision,case:name});
   if(!result?.ok||result.revision!==plan.revision||result.case!==name||!result.image.startsWith("data:image/png;base64,"))throw Error(result?.error??"Rendered preview unavailable");
   setReviewImage(result);setReviewSeen(old=>old.includes(name)?old:[...old,name]);
  }catch(e){setReviewImageNote(String(e));}
 }
 async function runAgentReview(){
  if(reviewBusy)return;
  const bridge=window as unknown as {
   sbrIkiLocalCommand?:(q:unknown)=>{ok:boolean;session:string;revision:number;ready:boolean};
   sbrIkiAgentReview?:(q:unknown)=>Promise<{ok:boolean;revision:number;geometry:string;testedPoses:number;issueCount:number;issues:string[];resourceAudit?:RigResourceAudit;error?:string}>;
   sbrIkiAgentPlan?:(q:unknown)=>{ok:boolean;revision:number;cases:ReviewCase[];error?:string};
  };
  setReviewResult(null);setReviewCases(null);setReviewImage(null);setReviewSeen([]);setReviewNote("");setReviewImageNote("");setReviewBusy(true);
  try{
   const state=bridge.sbrIkiLocalCommand?.({op:"inspect",offset:0});
   if(!state?.ok||!state.ready||!bridge.sbrIkiAgentReview)throw Error("Editor review unavailable");
   const result=await bridge.sbrIkiAgentReview({session:state.session,revision:state.revision});
   if(!result.ok)throw Error(result.error??"Review failed");
   if(useEditorStore.getState().doc!==doc||useEditorStore.getState().revision!==state.revision)throw Error("Review is stale — run again");
   setReviewResult(result);
   const plan=bridge.sbrIkiAgentPlan?.({session:state.session,revision:state.revision});
   if(!plan?.ok||plan.revision!==state.revision||!Array.isArray(plan.cases)||!plan.cases.length||plan.cases.length>12){setReviewImageNote(plan?.error??"Visual pose plan unavailable");return;}
   const local={revision:state.revision,session:state.session,cases:plan.cases};
   setReviewCases(local);renderReviewCase(local,local.cases[0].name);
  }catch(e){setReviewNote(String(e));}
  finally{setReviewBusy(false);}
 }
 const facial=customExpressionChannels(model),customs=(model.expressions??[]).filter(e=>/^sbr_[a-z0-9][a-z0-9_]{0,39}$/.test(e.id));
 const [customId,setCustomId]=useState(""),[customDescription,setCustomDescription]=useState("");
 const [customIn,setCustomIn]=useState("0.4"),[customOut,setCustomOut]=useState("0.4");
 const [customPose,setCustomPose]=useState<Record<string,number>>({});
 const customKey="sbr_"+customId;
 const existingCustom=customs.find(e=>e.id===customKey);
 const customDraft={description:customDescription,fadeIn:Number(customIn),fadeOut:Number(customOut),pose:customPose};
 function loadCustom(id:string){
  const e=customs.find(e=>e.id===id);if(!e)return;
  setCustomId(id.slice(4));setCustomDescription(e.description);setCustomIn(String(e.fadeIn??.4));setCustomOut(String(e.fadeOut??.4));
  const pose:Record<string,number>={};
  for(const term of e.parameters){
   const p=facial.find(p=>p.id===term.parameter);if(!p)continue;
   pose[p.id]=Math.max(p.min,Math.min(p.max,term.blend==="multiply"?p.default*term.value:term.blend==="overwrite"?term.value:p.default+term.value));
  }
  setCustomPose(pose);
 }
 function saveCustom(){
  try{
   if(!customIn.trim()||!customOut.trim())throw Error("Enter fade times");
   customExpressionFromPose(model,customKey,customDescription,customDraft.fadeIn,customDraft.fadeOut,customPose);
   if(existingCustom&&!window.confirm("Replace this custom expression? Undo restores it."))return;
   apply(new SetCustomExpression(customKey,customDraft,!!existingCustom),[customPose]);
  }catch(e){setMessage(String(e));}
 }
 const [maskTarget,setMaskTarget]=useState(""),[maskMode,setMaskMode]=useState<"none"|"clip"|"occlusion">("clip");
 const [maskSources,setMaskSources]=useState<string[]>([]),[maskSource,setMaskSource]=useState(""),[maskParam,setMaskParam]=useState("");
 const [maskAmounts,setMaskAmounts]=useState(["0","0","1"]);
 const maskPart=model.parts.find(p=>p.id===maskTarget);
 const availableMasks=model.parts.filter(p=>p.id!==maskTarget&&p.mesh&&!p.occlusion&&(maskMode==="clip"||!p.clip)&&!maskSources.includes(p.id));
 const physicsParams=new Set([...(model.physics??[]).map(r=>r.output.parameter),...chains.flatMap(c=>c.segments.map(s=>s.output.parameter))]);
 const maskParams=model.parameters.filter(p=>p.min<p.max&&!physicsParams.has(p.id));
 const maskParameter=maskParams.find(p=>p.id===maskParam);
 const groupMembers=maskPart?sharedMaskGroup(model,maskPart.id):[];
 const groupCount=groupMembers.length;
 const [groupOrder,setGroupOrder]=useState(false);
 const currentMask=maskPart?.clip?"Clip: "+maskPart.clip.masks.join(", "):maskPart?.occlusion?"Occlusion: "+maskPart.occlusion.by.join(", "):"None";
 const validMask=!!maskPart&&(maskMode==="none"||maskSources.length>0&&(maskMode==="clip"||!!maskParameter&&maskAmounts.every(v=>v.trim()&&Number.isFinite(Number(v))&&Number(v)>=0&&Number(v)<=1)));
 function selectMaskTarget(id:string){
  const p=model.parts.find(p=>p.id===id);
  setMaskTarget(id);setMaskMode(p?.occlusion?"occlusion":"clip");setMaskSources(p?.clip?.masks.slice()??p?.occlusion?.by.slice()??[]);setMaskSource("");setMaskParam(p?.occlusion?.parameter??"");setGroupOrder(false);
  const oc=p?.occlusion,par=model.parameters.find(v=>v.id===oc?.parameter);
  const at=(v:number)=>{const stops=oc!.stops;if(v<=stops[0].value)return stops[0].amount;for(let i=1;i<stops.length;i++)if(v<=stops[i].value){const a=stops[i-1],b=stops[i];return a.amount+(b.amount-a.amount)*(v-a.value)/(b.value-a.value);}return stops[stops.length-1].amount;};
  setMaskAmounts(oc&&par?[par.min,par.default,par.max].map(v=>String(at(v))):["0","0","1"]);
 }
 const attachmentParts=model.parts.filter(p=>canBakeAttachment(model,p)),parents=attachmentParents(model);
 const [attachId,setAttachId]=useState(""),[attachParent,setAttachParent]=useState(""),[attachStrength,setAttachStrength]=useState("100"),[attachMode,setAttachMode]=useState("weighted");
 const validAttachment=attachmentParts.some(p=>p.id===attachId)&&parents.some(p=>p.id===attachParent)&&Number.isFinite(number(attachStrength))&&number(attachStrength)>=0&&number(attachStrength)<=100;
 const swayParts=model.parts.filter(p=>canRebuildSupplementalSway(model,p));
 const [swayId,setSwayId]=useState(""),[swayRoot,setSwayRoot]=useState("0"),[swayStrength,setSwayStrength]=useState("100");
 const swayPart=swayParts.find(p=>p.id===swayId);
 const rootPercent=number(swayRoot),strengthPercent=number(swayStrength);
 const validSway=!!swayPart&&Number.isFinite(rootPercent)&&rootPercent>=0&&rootPercent<=80&&Number.isFinite(strengthPercent)&&strengthPercent>=0&&strengthPercent<=100;
 const meshParts=model.parts.filter(p=>p.mesh&&p.mesh.vertices.length<=8192);
 const [meshId,setMeshId]=useState(""),[vertex,setVertex]=useState(0),[dx,setDx]=useState(""),[dy,setDy]=useState("");
 const meshPart=meshParts.find(p=>p.id===meshId),mesh=meshPart?.mesh;
 const [meshSelection,setMeshSelection]=useState(""),[smoothStrength,setSmoothStrength]=useState("25");
 function selectedPoints(value:string,limit:number){
  const pieces=value.trim().split(/[,\s]+/);if(!value.trim()||pieces.length>64||pieces.some(v=>!/^\d+$/.test(v)))throw Error("Enter up to 64 vertex indices");
  const points=pieces.map(Number);if(points.some(v=>!Number.isSafeInteger(v)||v<0||v>=limit)||new Set(points).size!==points.length)throw Error("Invalid or duplicate vertex index");return points;
 }
 const vi=Math.min(vertex,Math.max(0,(mesh?.vertices.length??2)/2-1));
 function movePoint(){
  if(!mesh||!meshPart||busy)return;
  try{
   apply(new MoveMeshPoint(meshPart.id,vi,dx.trim()?Number(dx):0,dy.trim()?Number(dy):0),meshPointPoses(model,meshPart.id));
  }catch(e){setMessage(String(e));}
  setDx("");setDy("");
 }
 function apply(command:EditCommand,extra:Record<string,number>[]=[]){
  if(busy)return;
  setMessage(run(new Reviewed(command,extra,false))?"Applied — use the editor Undo / Redo":"Edit rejected — see editor error");
 }
 function number(value:string){return value.trim()?Number(value):NaN;}
 return <details className="sbr-rig-tools"><summary>Advanced rig tools</summary>
  <details><summary>Agent review</summary>
   <small>Run geometric quality review on this revision. Actual visual quality and device performance still require review. No image upload or remote command.</small>
   <button type="button" disabled={busy||reviewBusy||!model.parts.length} onClick={()=>void runAgentReview()}>{reviewBusy?"Reviewing…":"Review current rig"}</button>
   {reviewNote&&<p role="status">{reviewNote}</p>}
   {reviewResult&&<p role="status">{reviewResult.revision===revision?("Geometry "+reviewResult.geometry+" · "+reviewResult.testedPoses+" poses · "+reviewResult.issueCount+" affected targets. Visual review required."):"Review is stale · model changed"}</p>}
   {reviewResult?.revision===revision&&reviewResult.issues.length>0&&<ul>{reviewResult.issues.map(issue=><li key={issue}>{issue}</li>)}</ul>}
   {reviewImageNote&&<p role="status">{reviewImageNote}</p>}
   {reviewCases?.revision===revision&&<div>
    <small>Actual rendered pose previews · {reviewSeen.length}/{reviewCases.cases.length} rendered. Inspect each image; rendering does not mean visual acceptance.</small>
    <label>Review pose<select aria-label="SBR review pose" value={reviewImage?.revision===revision?reviewImage.case:""} disabled={busy||reviewBusy} onChange={event=>renderReviewCase(reviewCases,event.target.value)}>
     <option value="" disabled>Select pose</option>{reviewCases.cases.map(c=><option key={c.name} value={c.name}>{c.name}</option>)}
    </select></label>
    <button type="button" disabled={busy||reviewBusy||reviewSeen.length>=reviewCases.cases.length} onClick={()=>{const next=reviewCases.cases.find(c=>!reviewSeen.includes(c.name));if(next)renderReviewCase(reviewCases,next.name);}}>Render next review pose</button>
    {reviewImage?.revision===revision&&<figure style={{margin:"8px 0"}}><img alt={"Rig review "+reviewImage.case} src={reviewImage.image} style={{display:"block",width:"100%",maxHeight:360,objectFit:"contain",background:"#77727d"}}/><figcaption>{reviewImage.case} · {Math.ceil(reviewImage.bytes/1024)} KiB</figcaption></figure>}
   </div>}
    {reviewResult?.revision===revision&&reviewResult.resourceAudit&&<details><summary>Resource and driver review</summary>
     <small>Advisory references only; no automatic deletion. Parameters without direct geometry or physics inputs may still be deliberately authored.</small>
     {([["Unreferenced parameters","unreferencedParameters"],["No geometry / physics input","parametersWithoutGeometryOrPhysicsInput"],["Unused texture references","unreferencedTextures"],["Unattached deformers","unattachedDeformers"]] as const).map(([label,key])=>{
      const row=reviewResult.resourceAudit![key];return <p key={key}>{label}: {row.count}{row.items.length?" · "+row.items.join(", "):""}{row.count>row.items.length?" …":""}</p>;
     })}
    </details>}
  </details>
  <fieldset disabled={busy}><legend>Mesh rest point (preserve rig)</legend>
   <small>Move an existing vertex by a small amount, not regenerate the mesh. UVs, triangle indices and authored keyforms remain unchanged.</small>
   <label>Part<select aria-label="SBR mesh part" value={meshPart?meshId:""} onChange={e=>{setMeshId(e.target.value);setVertex(0);setDx("");setDy("");setMeshSelection("");}}><option value="">Select mesh</option>{meshParts.map(p=><option key={p.id} value={p.id}>{p.id}</option>)}</select></label>
   {mesh&&<><label>Vertex<input aria-label="SBR mesh vertex" type="number" min={0} max={mesh.vertices.length/2-1} value={vi} onChange={e=>{setVertex(Math.max(0,Math.floor(Number(e.target.value)||0)));setDx("");setDy("");}}/></label>
   <small>Current X {mesh.vertices[vi*2].toFixed(5)} / Y {mesh.vertices[vi*2+1].toFixed(5)}</small>
   <label>Delta X<input aria-label="SBR mesh dx" type="number" step="0.001" value={dx} onChange={e=>setDx(e.target.value)}/></label>
   <label>Delta Y<input aria-label="SBR mesh dy" type="number" step="0.001" value={dy} onChange={e=>setDy(e.target.value)}/></label>
   <button type="button" disabled={!dx.trim()&&!dy.trim()} onClick={movePoint}>Move mesh point</button>
   <details><summary>Selected vertices</summary>
    <small>Enter vertex indices separated by commas. Move together using Delta X/Y above, or smooth interior points without changing the boundary.</small>
    <label>Vertices<input aria-label="SBR mesh selection" value={meshSelection} onChange={e=>setMeshSelection(e.target.value)}/></label>
    <button type="button" disabled={!meshSelection.trim()||(!dx.trim()&&!dy.trim())} onClick={()=>{try{if(!meshPart)return;const points=selectedPoints(meshSelection,mesh.vertices.length/2);apply(new MoveMeshPoints(meshPart.id,points.map(point=>({point,dx:dx.trim()?Number(dx):0,dy:dy.trim()?Number(dy):0}))),meshPointPoses(model,meshPart.id));}catch(e){setMessage(String(e));}}}>Move selected vertices</button>
    <label>Smooth (%)<input aria-label="SBR smooth strength" type="number" min="1" max="100" value={smoothStrength} onChange={e=>setSmoothStrength(e.target.value)}/></label>
    <button type="button" disabled={!meshSelection.trim()} onClick={()=>{try{if(!meshPart)return;apply(smoothMeshPoints(model,meshPart.id,selectedPoints(meshSelection,mesh.vertices.length/2),number(smoothStrength)/100),meshPointPoses(model,meshPart.id));}catch(e){setMessage(String(e));}}}>Smooth selected interior</button>
   </details>
   <details><summary>Refine layer topology</summary><small>Split every triangle into four; transfer all existing keyforms and UVs. Original boundary and motion are checked before applying. Adds vertices, not new art.</small><button type="button" disabled={mesh.indices.length>6144||mesh.vertices.length>=8192} onClick={()=>{if(meshPart&&window.confirm("Refine only this layer and transfer its keyforms? Undo restores the old mesh."))apply(new RefineLayerTopology(meshPart.id));}}>Refine whole layer</button></details></>}
  </fieldset>
  <details><summary>Motion transfer / seam links</summary>
   <small>Transfer selected authored 1D channels between compatible mesh siblings. Surface uses normalized triangle interpolation. Manual seam requires matching rest vertices; enter source:target:weightPercent pairs. Repair also supports a verified subdivided shared edge. Bake only, not live glue.</small>
   <fieldset disabled={busy}>
    <label>Source<select aria-label="SBR transfer source" value={transferSource} onChange={e=>{setTransferSource(e.target.value);setTransferParameter("");setTransferTarget("");setTransferLinks("");}}><option value="">Select</option>{model.parts.filter(p=>p.mesh&&p.warps?.length).map(p=><option key={p.id}>{p.id}</option>)}</select></label>
    <label>Target<select aria-label="SBR transfer target" value={transferTarget} onChange={e=>{setTransferTarget(e.target.value);setTransferLinks("");}}><option value="">Select</option>{model.parts.filter(p=>p.mesh&&p.id!==transferSource&&!!transferPart&&(()=>{try{motionTransferFrames(model,transferPart,p);return true;}catch{return false;}})()).map(p=><option key={p.id}>{p.id}</option>)}</select></label>
    <label>Channel<select aria-label="SBR transfer parameter" value={transferParameter} onChange={e=>setTransferParameter(e.target.value)}><option value="">Select</option>{(transferPart?.warps?.length??0)>1&&<option value="__all__">All authored channels</option>}{transferPart?.warps?.map(w=><option key={w.parameter}>{w.parameter}</option>)}</select></label>
    <label>Mode<select value={transferMode} onChange={e=>setTransferMode(e.target.value as "seam"|"surface")}><option value="surface">Surface</option><option value="seam">Seam links</option></select></label>
    {transferMode==="seam"&&<>
     <label>Links<input aria-label="SBR transfer links" placeholder="0:0:100, 1:1:50" value={transferLinks} onChange={e=>setTransferLinks(e.target.value)}/></label>
     <button type="button" disabled={!transferPart||!transferTarget} onClick={()=>{try{const target=model.parts.find(p=>p.id===transferTarget);if(!transferPart||!target)return;const links=suggestSeamLinks(transferPart,target,motionTransferFrames(model,transferPart,target));setTransferLinks(links.map(l=>l.source+":"+l.target+":100").join(", "));setMessage(links.length+" matching boundary candidates · inspect before baking");}catch(e){setTransferLinks("");setMessage(String(e));}}}>Suggest matching seam points</button>
     <button type="button" disabled={!transferPart||!transferTarget||!transferParameter||!transferLinks.trim()} onClick={()=>{try{const links=transferLinks.trim().split(/[,\s]+/).map(s=>{const a=s.split(":");if(a.length!==3||a.some(v=>!v.trim()))throw Error("Invalid seam links");const [source,target,weight]=a.map(Number);return {source,target,weight:weight/100};});const parameters=transferParameter==="__all__"?(transferPart?.warps??[]).map(w=>w.parameter):[transferParameter];const r=reviewSeamMotion(model,transferSource,transferTarget,parameters,links);setMessage("Seam "+r.links+" links / "+r.poses+" poses · rest gap "+r.rest.toFixed(3)+" px · worst gap "+r.worst.toFixed(3)+" px · "+JSON.stringify(r.worstPose));}catch(e){setMessage(String(e));}}}>Measure seam motion</button>
     <button type="button" disabled={!transferPart||!transferTarget||!transferParameter} onClick={()=>{try{
      const parameters=transferParameter==="__all__"?(transferPart?.warps??[]).map(w=>w.parameter):[transferParameter];
      const repair=previewSeamRepair(model,transferSource,transferTarget,parameters);
      const summary="Matching seam: "+repair.before.worst.toFixed(3)+" → "+repair.after.worst.toFixed(3)+" px · "+repair.after.poses+" poses · "+repair.jobs.length+" channels"+(repair.interpolated?" · "+repair.interpolated+" interpolated points":"");
      setMessage(summary);
      if(window.confirm(summary+"\nApply verified candidate? Undo restores previous keyforms.")){
       apply(new TransferPartMotionBatch(repair.jobs)); 
      }
     }catch(e){setMessage(String(e));}}}>Repair matching seam</button>
    </>}
    <label>Strength (%)<input type="number" min="1" max="100" value={transferStrength} onChange={e=>setTransferStrength(e.target.value)}/></label>
    <button type="button" disabled={!transferSource||!transferTarget||!transferParameter} onClick={()=>{try{const links=transferMode==="surface"?[]:transferLinks.trim().split(/[,\s]+/).map(s=>{const a=s.split(":");if(a.length!==3||a.some(v=>!v.trim()))throw Error("Invalid seam links");const [source,target,weight]=a.map(Number);return {source,target,weight:weight/100};});const parameters=transferParameter==="__all__"?(transferPart?.warps??[]).map(w=>w.parameter):[transferParameter];if(window.confirm("Bake selected motion channels? Undo restores previous keyforms."))apply(new TransferPartMotionBatch(parameters.map(parameter=>({source:transferSource,target:transferTarget,parameter,mode:transferMode,links,strength:number(transferStrength)/100,replace:true}))));}catch(e){setMessage(String(e));}}}>Bake motion transfer</button>
   </fieldset>
  </details>
  <details><summary>Custom parameter</summary>
   <small>Creates a manual driver, not an automatic face-tracking channel.</small>
   <fieldset disabled={busy}>
    <label>ID suffix<input aria-label="SBR custom parameter ID" value={customDriverId} onChange={e=>setCustomDriverId(e.target.value)}/></label>
    <label>Name<input value={customDriverName} onChange={e=>setCustomDriverName(e.target.value)}/></label>
    <label>Minimum<input type="number" value={customMin} onChange={e=>setCustomMin(e.target.value)}/></label>
    <label>Neutral<input type="number" value={customRest} onChange={e=>setCustomRest(e.target.value)}/></label>
    <label>Maximum<input type="number" value={customMax} onChange={e=>setCustomMax(e.target.value)}/></label>
    <button type="button" disabled={!customDriverId.trim()||!customDriverName.trim()} onClick={()=>apply(new CreateCustomParameter("SbrCustom_"+customDriverId.trim(),customDriverName,number(customMin),number(customMax),number(customRest)))}>Create parameter</button>
   </fieldset>
  </details>
  <details><summary>Create keyform channel</summary>
   <small>Create a neutral empty 1D channel using an existing parameter. Edit offsets with the existing keyform tools afterwards.</small>
   <fieldset disabled={busy}>
    <label>Part<select aria-label="SBR new channel part" value={newChannelPart} onChange={e=>{setNewChannelPart(e.target.value);setNewChannelParameter("");setNewChannelStops("");}}><option value="">Select</option>{meshParts.map(p=><option key={p.id}>{p.id}</option>)}</select></label>
    <label>Parameter<select aria-label="SBR new channel parameter" value={newChannelParameter} onChange={e=>{setNewChannelParameter(e.target.value);setNewChannelStops("");}}><option value="">Select</option>{model.parameters.filter(p=>p.min<p.max&&!model.parts.find(q=>q.id===newChannelPart)?.warps?.some(w=>w.parameter===p.id)).map(p=><option key={p.id}>{p.id}</option>)}</select></label>
    {newChannelDriver&&<small>Range {newChannelDriver.min} to {newChannelDriver.max}; neutral {newChannelDriver.default}. Blank stops use min / neutral / max.</small>}
    <label>Stops<input aria-label="SBR new channel stops" value={newChannelStops} placeholder="Optional comma-separated values" onChange={e=>setNewChannelStops(e.target.value)}/></label>
    <button type="button" disabled={!newChannelPart||!newChannelDriver} onClick={()=>{try{if(!newChannelDriver)return;const stops=newChannelStops.trim()?newChannelStops.trim().split(/[,\s]+/).map(Number):[...new Set([newChannelDriver.min,newChannelDriver.default,newChannelDriver.max])];apply(new CreatePartKeyform(newChannelPart,newChannelDriver.id,stops));}catch(e){setMessage(String(e));}}}>Create empty channel</button>
    <details><summary>Two-axis lattice</summary>
     <small>Uses the selected part and X parameter above; the Y parameter adds a second independent axis. Each axis uses min / neutral / max.</small>
     <label>Y parameter<select value={latticeY} onChange={e=>setLatticeY(e.target.value)}><option value="">Select</option>{model.parameters.filter(p=>p.id!==newChannelParameter&&p.min<p.max).map(p=><option key={p.id}>{p.id}</option>)}</select></label>
     <button type="button" disabled={!newChannelPart||!newChannelDriver||!latticeY||latticeY===newChannelParameter} onClick={()=>{const y=model.parameters.find(p=>p.id===latticeY);if(!newChannelDriver||!y)return;const stops=(p:typeof y)=>[...new Set([p.min,p.default,p.max])];apply(new CreatePoseLattice("part",newChannelPart,newChannelDriver.id,y.id,stops(newChannelDriver),stops(y)));}}>Create empty 2D lattice</button>
    </details>
   </fieldset>
  </details>
  <fieldset disabled={busy}><legend>Layer compositing</legend>
   <small>Use existing mesh coverage. Clip keeps pixels inside the union; occlusion hides covered pixels according to a parameter. Clip can use a clipped source (up to four levels); create inner masks before outer masks. Hide behind requires independent sources.</small>
   <label>Target<select aria-label="SBR mask target" value={maskPart?maskTarget:""} onChange={e=>selectMaskTarget(e.target.value)}><option value="">Select layer</option>{model.parts.map(p=><option key={p.id} value={p.id}>{p.id}</option>)}</select></label>
   {maskPart&&<>
    <small>Current: {currentMask}</small>
    <label>Blend<select aria-label="SBR layer blend" value={maskPart.blendMode??"normal"} onChange={e=>apply(new SetPartBlend(maskTarget,e.target.value as "normal"|"screen"|"multiply"))}><option value="normal">Normal</option><option value="screen">Screen (lighten)</option><option value="multiply">Multiply (shadow)</option></select></label>
    {groupCount>1&&<><label><input type="checkbox" aria-label="SBR move mask group" checked={groupOrder} onChange={e=>setGroupOrder(e.target.checked)}/> Move shared mask group ({groupCount})</label>
    {groupOrder&&<small aria-label="SBR mask group members">Moving together: {groupMembers.join(", ")}</small>}</>}
    <div><button type="button" onClick={()=>apply(new MoveMaskGroup(maskTarget,"back",groupOrder&&groupCount>1))}>Move to back</button> <button type="button" onClick={()=>apply(new MoveMaskGroup(maskTarget,"front",groupOrder&&groupCount>1))}>Move to front</button></div>
    <label>Mode<select aria-label="SBR mask mode" value={maskMode} onChange={e=>setMaskMode(e.target.value as typeof maskMode)}><option value="clip">Clip inside</option><option value="occlusion">Hide behind</option><option value="none">Remove mask</option></select></label>
    {maskMode!=="none"&&<>
     <label>Source<select aria-label="SBR mask source" value={maskSource} onChange={e=>setMaskSource(e.target.value)}><option value="">Select mesh</option>{availableMasks.map(p=><option key={p.id} value={p.id}>{p.id}{p.clip?" (clipped)":""}</option>)}</select></label>
     <button type="button" disabled={!availableMasks.some(p=>p.id===maskSource)||maskSources.length>=8} onClick={()=>{setMaskSources([...maskSources,maskSource]);setMaskSource("");}}>Add mask source</button>
     {maskSources.map(id=><div key={id}>{id} <button type="button" aria-label={"Remove mask source "+id} onClick={()=>setMaskSources(maskSources.filter(x=>x!==id))}>Remove</button></div>)}
    </>}
    {maskMode==="occlusion"&&<>
     <label>Parameter<select aria-label="SBR mask parameter" value={maskParam} onChange={e=>setMaskParam(e.target.value)}><option value="">Select parameter</option>{maskParams.map(p=><option key={p.id} value={p.id}>{p.name??p.id}</option>)}</select></label>
     {maskParameter&&["Minimum","Neutral","Maximum"].map((label,i)=>(i!==1||maskParameter.default>maskParameter.min&&maskParameter.default<maskParameter.max)&&<label key={label}>{label} amount<input aria-label={"SBR mask "+label} type="number" min={0} max={1} step=".1" value={maskAmounts[i]} onChange={e=>setMaskAmounts(maskAmounts.map((v,j)=>i===j?e.target.value:v))}/></label>)}
    </>}
    <button type="button" disabled={!validMask} onClick={()=>{if((maskPart.clip||maskPart.occlusion)&&!window.confirm("Replace or remove the existing mask? Undo restores it."))return;apply(new SetPartMask(maskTarget,maskMode,maskSources,maskParam,maskAmounts.map(Number)));}}>Apply layer mask</button>
   </>}
  </fieldset>
  {facial.length>0&&<details><summary>Custom expressions</summary>
   <fieldset disabled={busy}>
    <small>Set facial values relative to neutral. Eye closure preserves live blinking; head, gaze, lip-sync and physics stay independent. Save, then use the existing expression mix preview.</small>
    {customs.length>0&&<label>Load custom<select aria-label="SBR load custom expression" value={existingCustom?.id??""} onChange={e=>loadCustom(e.target.value)}><option value="">Select saved custom</option>{customs.map(e=><option key={e.id} value={e.id}>{e.id}</option>)}</select></label>}
    <label>Name (sbr_)<input aria-label="SBR custom expression name" value={customId} maxLength={40} onChange={e=>setCustomId(e.target.value)}/></label>
    <label>Description<input aria-label="SBR custom expression description" value={customDescription} maxLength={160} onChange={e=>setCustomDescription(e.target.value)}/></label>
    <label>Fade in (s)<input aria-label="SBR custom fade in" type="number" min={0} max={2} step=".1" value={customIn} onChange={e=>setCustomIn(e.target.value)}/></label>
    <label>Fade out (s)<input aria-label="SBR custom fade out" type="number" min={0} max={2} step=".1" value={customOut} onChange={e=>setCustomOut(e.target.value)}/></label>
    <button type="button" onClick={()=>{const params=useEditorStore.getState().params;setCustomPose(Object.fromEntries(facial.map(p=>[p.id,Math.max(p.min,Math.min(/^ParamEye[LR]Open$/.test(p.id)?p.default:p.max,params[p.id]??p.default))])));}}>Capture current facial sliders</button>
    {facial.map(p=><label key={p.id}>{p.name??p.id}<input aria-label={"SBR custom value "+p.id} type="number" min={p.min} max={/^ParamEye[LR]Open$/.test(p.id)?p.default:p.max} step="any" value={customPose[p.id]??p.default} onChange={e=>{if(e.target.value.trim()&&Number.isFinite(Number(e.target.value)))setCustomPose({...customPose,[p.id]:Number(e.target.value)});}}/></label>)}
    <button type="button" onClick={saveCustom}>Save custom expression</button>
    <button type="button" onClick={()=>{setCustomId("");setCustomDescription("");setCustomIn("0.4");setCustomOut("0.4");setCustomPose({});}}>New / clear form</button>
    {existingCustom&&<button type="button" onClick={()=>{if(window.confirm("Delete this custom expression? Undo restores it."))apply(new SetCustomExpression(customKey));}}>Delete custom expression</button>}
   </fieldset>
  </details>}
  <fieldset disabled={busy}><legend>Existing keyform points</legend>
   <label>Keyform<select aria-label="SBR keyform" value={target?targetKey:""} onChange={e=>{setTarget(e.target.value);setFrame(0);setPoint(0);setKeyValue("");setBrushPaired(false);setKeySelection("");}}>
    <option value="">Select authored keyform</option>{targets.map(t=><option key={JSON.stringify(t)} value={JSON.stringify(t)}>{t.id} / {t.axis===-1?"2D":t.axis}</option>)}
   </select></label>
   {info&&target&&<><label>Frame<select aria-label="SBR frame" value={fi} onChange={e=>{setFrame(Number(e.target.value));setKeyValue("");}}>{info.poses.map((p,i)=><option key={i} value={i}>{Object.entries(p).map(([k,v])=>k+"="+v).join(" / ")}</option>)}</select></label>
   <label>Point<input aria-label="SBR point" type="number" min={0} max={info.points.length/2-1} value={pi} onChange={e=>{setPoint(Math.max(0,Math.floor(Number(e.target.value)||0)));setKeyValue("");}}/></label>
   <label>Axis<select value={axis} onChange={e=>{setAxis(Number(e.target.value));setKeyValue("");}}><option value={0}>X</option><option value={1}>Y</option></select></label>
   <label>Offset (current {current?.toFixed(5)})<input aria-label="SBR key offset" type="number" step="any" value={keyValue} onChange={e=>setKeyValue(e.target.value)}/></label>
   <button type="button" disabled={!Number.isFinite(number(keyValue))} onClick={()=>{apply(new SetKeyPoint(target,fi,pi*2+axis,number(keyValue)),info.poses);setKeyValue("");}}>Apply keyform point</button>
   <details><summary>Selected keyform points</summary><small>Set the selected X or Y component to the value above on this frame only. All edits share one undo and quality gate.</small>
    <label>Points<input aria-label="SBR keyform selection" value={keySelection} onChange={e=>setKeySelection(e.target.value)}/></label>
    <button type="button" disabled={!keySelection.trim()||!Number.isFinite(number(keyValue))} onClick={()=>{try{apply(new SetKeyPoints(target,fi,selectedPoints(keySelection,info.points.length/2).map(p=>({component:p*2+axis,value:number(keyValue)}))),info.poses);}catch(e){setMessage(String(e));}}}>Apply selected keyform points</button>
    <details><summary>Coordinated pose batch</summary>
     <small>Queue selected points on this frame, select another layer or frame, then apply all. Changing the document invalidates the queue.</small>
     <button type="button" disabled={!keySelection.trim()||!Number.isFinite(number(keyValue))||(poseQueue.revision===revision&&poseQueue.jobs.length>=8)} onClick={()=>{try{const job:PoseEditJob={target,frame:fi,changes:selectedPoints(keySelection,info.points.length/2).map(p=>({component:p*2+axis,value:number(keyValue)}))};setPoseQueue(q=>({revision,jobs:[...(q.revision===revision?q.jobs:[]),job]}));}catch(e){setMessage(String(e));}}}>Queue selected frame</button>
     <small>{poseQueue.revision===revision?poseQueue.jobs.length:0} queued frames</small>
     <button type="button" disabled={poseQueue.revision!==revision||!poseQueue.jobs.length} onClick={()=>{apply(new EditPoseBatch(poseQueue.jobs));setPoseQueue({revision:-1,jobs:[]});}}>Apply pose batch</button>
     <button type="button" onClick={()=>setPoseQueue({revision:-1,jobs:[]})}>Clear queue</button>
    </details>
   </details>
   {target.kind==="part"&&<details><summary>Partial re-rig</summary>
    <small>Only this keyform channel changes. Neutral, mesh, texture, other channels and shared deformers are preserved. Inserting intermediate stops does not create new motion until edited.</small>
    <label>Motion strength (%)<input aria-label="SBR partial strength" type="number" min={0} max={125} value={partialStrength} onChange={e=>setPartialStrength(e.target.value)}/></label>
    <button type="button" disabled={!Number.isFinite(number(partialStrength))||number(partialStrength)<0||number(partialStrength)>125} onClick={()=>{if(window.confirm("Rebuild only this channel's motion strength? Undo restores it."))apply(new RebuildPartKeyforms(target,"strength",number(partialStrength)/100));}}>Apply partial strength</button>
    <details><summary>Motion weight brush</summary>
     <small>Uses the selected point above as the brush center. Radius is in normalized crop space; strength scales motion relative to the authored neutral. Generated joint roots stay fixed. Mirrored mode applies to each side's own compatible channel in one undo step.</small>
     <label>Radius (%)<input aria-label="SBR brush radius" type="number" min={2} max={100} value={brushRadius} onChange={e=>setBrushRadius(e.target.value)}/></label>
     <label>Motion strength (%)<input aria-label="SBR brush strength" type="number" min={0} max={125} value={brushStrength} onChange={e=>setBrushStrength(e.target.value)}/></label>
     <label><input aria-label="SBR mirrored brush" type="checkbox" checked={brushPaired} disabled={!brushPair&&!brushPaired} onChange={e=>setBrushPaired(e.target.checked)}/> Mirror paired layer{brushPair?" · "+brushPair.target.id:" · no matching channel/point"}</label>
     <label><input type="checkbox" checked={brushConnected} onChange={e=>setBrushConnected(e.target.checked)}/> Follow connected mesh edges only</label>
     <button type="button" disabled={!validBrush} onClick={()=>{if(validBrush&&window.confirm("Adjust selected motion around this point? Undo restores all affected keyframes."))apply(new BrushPartMotion(target,pi,number(brushRadius)/100,number(brushStrength)/100,brushPaired,brushConnected));}}>Apply motion brush</button>
    </details>
    <button type="button" onClick={()=>apply(new RebuildPartKeyforms(target,"insertX"))}>Insert intermediate X / 1D stops</button>
    {target.axis===-1&&<button type="button" onClick={()=>apply(new RebuildPartKeyforms(target,"insertY"))}>Insert intermediate Y stops</button>}
   </details>}</>}
  </fieldset>
  {attachmentParts.length>0&&parents.length>0&&<details><summary>Accessory attachment</summary>
   <fieldset disabled={busy}>
    <small>Bake head movement into an accessory. Weighted mode uses multiple root contacts when safe, otherwise center follow. This replaces only head X/Y keyforms, not texture or physics. Reapply after changing parent geometry.</small>
    <label>Accessory<select aria-label="SBR attachment layer" value={attachId} onChange={e=>setAttachId(e.target.value)}><option value="">Select accessory</option>{attachmentParts.map(p=><option key={p.id} value={p.id}>{p.id}</option>)}</select></label>
    <label>Parent<select aria-label="SBR attachment parent" value={attachParent} onChange={e=>setAttachParent(e.target.value)}><option value="">Select parent mesh</option>{parents.map(p=><option key={p.id} value={p.id}>{p.id}</option>)}</select></label>
    <label>Mode<select aria-label="SBR attachment mode" value={attachMode} onChange={e=>setAttachMode(e.target.value)}><option value="weighted">Weighted root</option><option value="rigid">Center follow</option></select></label>
    <label>Follow strength (%)<input aria-label="SBR attachment strength" type="number" min={0} max={100} value={attachStrength} onChange={e=>setAttachStrength(e.target.value)}/></label>
    <button type="button" disabled={!validAttachment} onClick={()=>{if(validAttachment&&window.confirm("Replace head X/Y follow keyforms for this accessory? Undo restores them."))apply(new BakeAccessoryAttachment(attachId,attachParent,number(attachStrength)/100,attachMode==="weighted"));}}>Bake attachment</button>
   </fieldset>
  </details>}
  {swayParts.length>0&&<fieldset disabled={busy}><legend>Generated accessory sway</legend>
   <small>Rebuild only the selected sway keyform. Other keyforms and the spring are preserved. Use the existing Physics Rigs panel for spring coefficients.</small>
   <label>Layer<select aria-label="SBR sway layer" value={swayPart?swayId:""} onChange={e=>{setSwayId(e.target.value);setSwayRoot("0");setSwayStrength("100");}}><option value="">Select accessory</option>{swayParts.map(p=><option key={p.id} value={p.id}>{p.id}</option>)}</select></label>
   {swayPart&&<><label>Fixed band from top (%)<input aria-label="SBR sway root" type="number" min={0} max={80} value={swayRoot} onChange={e=>setSwayRoot(e.target.value)}/></label>
   <label>Preset strength (%)<input aria-label="SBR sway strength" type="number" min={0} max={100} value={swayStrength} onChange={e=>setSwayStrength(e.target.value)}/></label>
   <button type="button" disabled={!validSway} onClick={()=>{
    if(!validSway||!window.confirm("Replace only this accessory's sway keyforms? Undo restores the previous authored offsets."))return;
    try{apply(new RebuildSupplementalSway(swayPart.id,rootPercent/100,strengthPercent/100),meshPointPoses(model,swayPart.id));}catch(e){setMessage(String(e));}
   }}>Rebuild sway anchor</button></>}
  </fieldset>}
  <fieldset disabled={busy}><legend>Physics chain tuning</legend>
   <label>Chain<select aria-label="SBR chain" value={chain?chainId:""} onChange={e=>{setChain(e.target.value);setSegment(0);setChainValue("");}}><option value="">Select chain</option>{chains.map(c=><option key={c.id} value={c.id}>{c.id}</option>)}</select></label>
   {seg&&chain&&<><label>Segment<select value={si} onChange={e=>{setSegment(Number(e.target.value));setChainValue("");}}>{chain.segments.map((_,i)=><option key={i} value={i}>{i+1}</option>)}</select></label>
   <label>Property<select value={field} onChange={e=>{setField(e.target.value as typeof field);setChainValue("");}}>{["mass","stiffness","damping","scale","restAngle"].map(k=><option key={k}>{k}</option>)}</select></label>
   <label>Value (current {coefficient})<input aria-label="SBR chain value" type="number" step="any" value={chainValue} onChange={e=>setChainValue(e.target.value)}/></label>
   <button type="button" disabled={!Number.isFinite(number(chainValue))} onClick={()=>{apply(new SetChainSegment(chain.id,si,field,number(chainValue)));setChainValue("");}}>Apply chain tuning</button></>}
  </fieldset>
  <details><summary>Physics batch and motion test</summary>
   <small>Queue coefficients, gravity or joint range stops. Test the selected rig through actual step and release simulation; not a collision proof.</small>
   <fieldset disabled={busy||physicsSearching}>
    <label>Rig type<select value={physicsKind} onChange={e=>{setPhysicsKind(e.target.value as "spring"|"chain");setPhysicsId("");setPhysicsSegment("-1");setPhysicsField("damping");}}><option value="spring">Spring</option><option value="chain">Chain</option></select></label>
    <label>Rig<select aria-label="SBR batch physics rig" value={physicsId} onChange={e=>{setPhysicsId(e.target.value);setPhysicsSegment("-1");}}><option value="">Select</option>{(physicsKind==="spring"?(model.physics??[]):chains).map(r=><option key={r.id}>{r.id}</option>)}</select></label>
    <label>Property<select value={physicsField} onChange={e=>setPhysicsField(e.target.value)}>{(physicsKind==="spring"?["mass","stiffness","damping","scale"]:["mass","stiffness","damping","scale","restAngle","gravityAngle","gravityStrength","jointLimit"]).map(f=><option key={f}>{f}</option>)}</select></label>
    {physicsKind==="chain"&&!physicsField.startsWith("gravity")&&<label>Segment<select value={physicsSegment} onChange={e=>setPhysicsSegment(e.target.value)}><option value="-1">All segments</option>{chains.find(r=>r.id===physicsId)?.segments.map((_,i)=><option key={i} value={i}>{i+1}</option>)}</select></label>}
    <label>Value (joint limit: 0 off / 1 on)<input type="number" step="any" value={physicsValue} onChange={e=>setPhysicsValue(e.target.value)}/></label>
    <button type="button" disabled={!physicsId||!Number.isFinite(number(physicsValue))} onClick={()=>{const segments=physicsKind==="spring"||physicsField.startsWith("gravity")?[-1]:physicsSegment==="-1"?(chains.find(r=>r.id===physicsId)?.segments??[]).map((_,i)=>i):[Number(physicsSegment)];const jobs=segments.map(segment=>({kind:physicsKind,id:physicsId,segment,field:physicsField,value:number(physicsValue)}));const old=physicsQueue.revision===revision?physicsQueue.jobs:[];if(old.length+jobs.length>16){setMessage("Physics batch limit: 16");return;}setPhysicsQueue({revision,jobs:[...old,...jobs]});}}>Queue tuning</button>
    <small>{physicsQueue.revision===revision?physicsQueue.jobs.length:0} queued edits</small>
    <button type="button" disabled={physicsQueue.revision!==revision||!physicsQueue.jobs.length} onClick={()=>{apply(new TunePhysicsBatch(physicsQueue.jobs));setPhysicsQueue({revision:-1,jobs:[]});}}>Apply physics batch</button>
    <button type="button" onClick={()=>setPhysicsQueue({revision:-1,jobs:[]})}>Clear physics queue</button>
    <button type="button" disabled={!physicsId} onClick={()=>{try{setPhysicsReport({revision,report:reviewPhysicsRig(model,physicsKind,physicsId)});}catch(e){setPhysicsReport(null);setMessage(String(e));}}}>Test motion response</button>
    <button type="button" disabled={!physicsId||physicsSearching} onClick={()=>{
     setPhysicsSuggestion(null);setPhysicsSearching(true);setMessage("Testing bounded physics candidates…");
     const selected={revision,kind:physicsKind,id:physicsId};
     // Yield once to paint progress. Use a detached descriptor and reject
     // stale results; the existing editor owns every actual mutation.
     setTimeout(()=>{try{
      if(useEditorStore.getState().revision!==selected.revision)throw Error("Model changed before tuning");
      const value=suggestPhysicsTuning(useEditorStore.getState().doc.getModel(),selected.kind,selected.id);
      if(useEditorStore.getState().revision!==selected.revision)throw Error("Model changed during tuning");
      if(value){setPhysicsSuggestion({...selected,value});setMessage("Physics suggestion ready · inspect before applying");}
      else setMessage("No measured improvement within movement-preservation limits");
     }catch(e){setMessage(String(e));}finally{setPhysicsSearching(false);}},0);
    }}>{physicsSearching?"Testing physics…":"Suggest physics tuning"}</button>
    {activeSuggestion&&<div role="status" aria-label="SBR physics suggestion">
     <small>{activeSuggestion.tested} candidates tested · normalized error {activeSuggestion.beforeScore.toFixed(5)} → {activeSuggestion.afterScore.toFixed(5)} (lower is better; this rig only)</small>
     {activeSuggestion.jobs.map(j=><p key={j.id+":"+j.segment+":"+j.field}>{j.segment>=0?"Segment "+(j.segment+1)+" · ":""}{j.field}: {j.value}</p>)}
     {activeSuggestion.after.outputs.map((r,i)=><p key={r.parameter}>{r.parameter}: motion span {activeSuggestion.before.outputs[i].reversalSpan.toFixed(3)} → {r.reversalSpan.toFixed(3)} · recovery error {activeSuggestion.before.outputs[i].releaseError.toFixed(3)} → {r.releaseError.toFixed(3)} · clipping {r.clippedFrames} frames</p>)}
     <button type="button" onClick={()=>{if(useEditorStore.getState().revision!==revision)return;if(window.confirm("Apply tested physics values? Undo restores previous coefficients.")){apply(new TunePhysicsBatch(activeSuggestion.jobs));setPhysicsSuggestion(null);}}}>Apply suggested physics</button>
     <button type="button" onClick={()=>setPhysicsSuggestion(null)}>Discard suggestion</button>
    </div>}
    {physicsReport?.revision===revision&&<div role="status"><small>{physicsReport.report.id}: {physicsReport.report.status} · {physicsReport.report.inputs} input tests · {physicsReport.report.reversalTests} reversal tests</small>{physicsReport.report.outputs.map(r=><p key={r.parameter}>{r.parameter}: peak {r.peak.toFixed(3)}, neutral {r.neutralFinal.toFixed(3)}, release error {r.releaseError.toFixed(3)}, tail spread {r.tailSpread.toFixed(3)}, max frame change {r.maxFrameDelta.toFixed(3)}, reversal span {r.reversalSpan.toFixed(3)}, clipped {r.pinnedFrames} consecutive / {r.clippedFrames} total frames (worst run), resets {r.resets}</p>)}</div>}
   </fieldset>
  </details>
  <fieldset disabled={busy}><legend>Create hanging chain</legend><small>Choose separated, adjacent pieces from root to tip, sharing one matrix. No automatic cutting.</small>
   <label>Root<select aria-label="SBR chain root" value={anchor?root:""} onChange={e=>{setRoot(e.target.value);setMiddle("");setTip("");}}><option value="">Select root</option>{candidates.map(p=><option key={p.id} value={p.id}>{p.id}</option>)}</select></label>
   <label>Second<select aria-label="SBR chain second" value={siblings.some(p=>p.id===middle)?middle:""} onChange={e=>{setMiddle(e.target.value);setTip("");}}><option value="">None</option>{siblings.map(p=><option key={p.id} value={p.id}>{p.id}</option>)}</select></label>
   {middle&&<label>Third<select value={tip} onChange={e=>setTip(e.target.value)}><option value="">None</option>{siblings.filter(p=>p.id!==middle).map(p=><option key={p.id} value={p.id}>{p.id}</option>)}</select></label>}
   <button type="button" disabled={!anchor} onClick={()=>apply(new AddHangingChain([root,middle,tip].filter(Boolean)))}>Create physics chain</button>
  </fieldset><p role="status">{message}</p>
 </details>;
}
