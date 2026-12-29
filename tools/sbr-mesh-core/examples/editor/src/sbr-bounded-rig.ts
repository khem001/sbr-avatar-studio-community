import {reviewFoldPolicy} from "./sbr-fold-policy";
import { createGridMesh, EditorDocument, generateIkiFromLayerSet, EDITOR_VERSION, bodyWarpHasFoldMargin } from "@ikijs/editor";
import { checkFolds, prepareFoldReview, foldPoses, landParts, prepareLandParts, motionTransferFrames, type FoldPose, type FoldTarget } from "@ikijs/engine";
import { StandardParameter as P, type IkiModel, type IkiPart } from "@ikijs/format";
import { measureFiles, createSharedAtlas, applySharedAtlas } from "./layer-pipeline";
import { LIMITS,RIG_AUTHOR_LIMITS,requireChainBudget,validateGeometryEnvelope,splitTextureBudget } from "./sbr-limits.mjs";
import { preflightNativePng } from "./sbr-import-policy";
import { headIntermediatePoses,effectiveReviewPose,facialInteractionPoses,isFlexibleAccessory,attachmentWarps,animalSwayKind,swayProgress,namedChainGroups,directionalChainLayout,sourceJointPivots,limbSeamWarp,limbMotionPoses,bodyBalancePlan,fingerRigGroups,fingerJointPivots,garmentSwayRole,handGripReviewPoses,eyeRepairGroup,localFoldRepairCandidate,singleMouthSpeechRepair,motionInteractionPoses,transferPartMotion,suggestInterpolatedSeamLinks,type SeamMotionLink } from "./rig-quality.mjs";
import { validateSbrModel,validateSbrDocument } from "./sbr-model-import";
import { AddHangingChain } from "./chain-author";
import { keyTargets,keyInfo } from "./keyform-edit";

// Bound the split to one additional pose per context. Explicit left/right
// panels move independently; otherwise partition the stable sorted roles.
function opposingClothPose(values:Record<string,number>,ids:string[],parameters:Map<string,IkiModel["parameters"][number]>,end:"min"|"max"){
 const active=[...new Set(ids)].filter(id=>{const p=parameters.get(id);return p&&p.min<p.max;}).sort();
 if(active.length<2)return undefined;
 const split={...values},other=end==="min"?"max":"min";
 let first=0,second=0;
 active.forEach((id,i)=>{
  const phase=id.endsWith("_L")?end:id.endsWith("_R")?other:i%2?other:end;
  split[id]=parameters.get(id)![phase];if(phase===end)first++;else second++;
 });
 if(!first||!second)active.forEach((id,i)=>{split[id]=parameters.get(id)![i%2?other:end];});
 return split;
}

// Bounded independent-phase stress sweep, not a Cartesian product of every
// authored keyform. Named hanging pieces can lag in opposite directions
// while the head and body turn. Reuse the existing fold evaluator.
export function secondaryMotionPoses(model:IkiModel):Record<string,number>[]{
  const byId=new Map(model.parameters.map(p=>[p.id,p]));
  const head=[P.AngleX,P.AngleY,P.AngleZ],body=[P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ];
  const hair=new Set<string>([P.HairSwayX,P.HairSwayZ,P.HairBackSway,"SbrHairSideL","SbrHairSideR","SbrHairBackPitch"]);
  const outputs=(model.physics??[]).map(r=>r.output.parameter).filter(id=>hair.has(id)||id.startsWith("SbrSway_")||id.startsWith("SbrClothPitch_"));
  const animalOutputs=[...new Set(outputs)].filter(id=>id.startsWith("SbrSway_")&&animalSwayKind(id.slice("SbrSway_".length))!==null&&byId.has(id)&&byId.get(id)!.min<byId.get(id)!.max);
  const ears=animalOutputs.filter(id=>animalSwayKind(id.slice("SbrSway_".length))==="ear");
  const tails=animalOutputs.filter(id=>animalSwayKind(id.slice("SbrSway_".length))==="tail");
  const chains=(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>({id:s.output.parameter,body:c.anchorDeformer.startsWith("sbrAutoAnchor_")})));
  if(!outputs.length&&!chains.length)return [];
  const poses=new Map<string,Record<string,number>>();
  for(const h of ["min","max"] as const)for(const b of ["min","max"] as const)
    for(const sh of ["min","max"] as const)for(const sb of ["min","max"] as const){
      const values:Record<string,number>={};
      const add=(id:string,end:"min"|"max")=>{const p=byId.get(id);if(p&&p.min!==p.max)values[id]=p[end];};
      for(const id of head)add(id,h);
      for(const id of body)add(id,b);
      for(const id of outputs)add(id,id.startsWith("SbrSway_extra_body_")||id.startsWith("SbrClothPitch_")?sb:sh);
      for(const c of chains)add(c.id,c.body?sb:sh);
      poses.set(JSON.stringify(values),values);
      // Front and rear hair springs may be out of phase at a reversal.
      // Test both actual output ranges without adding a new spring.
      const back=byId.get(P.HairBackSway);
      if(back&&outputs.includes(back.id)&&outputs.some(id=>id===P.HairSwayX||id===P.HairSwayZ)){
        const opposite={...values,[back.id]:back[sh==="min"?"max":"min"]};
        poses.set(JSON.stringify(opposite),opposite);
      }
      // Sample independent distal locks and rear pitch against shared
      // front/back sway, including asymmetric reversal.
      for(const id of ["SbrHairSideL","SbrHairSideR","SbrHairBackPitch"]){
        const p=byId.get(id);if(!p||!outputs.includes(id))continue;
        const phase={...values,[id]:p[sh==="min"?"max":"min"]};
        poses.set(JSON.stringify(phase),phase);
      }
      // Independent animal springs can reverse at different moments.
      // Two bounded families, not a Cartesian product of every accessory.
      // Include both ear sides against the same head motion and tail
      // reversal against the torso. Skip missing or locked outputs.
      if(ears.some(id=>id.endsWith("_L"))&&ears.some(id=>id.endsWith("_R"))){
        const split={...values};
        for(const id of ears)addAnimal(split,id,id.endsWith("_L")?sh:sh==="min"?"max":"min");
        poses.set(JSON.stringify(split),split);
      }
      if(tails.length){
        const reverse={...values};
        for(const id of tails)addAnimal(reverse,id,sb==="min"?"max":"min");
        poses.set(JSON.stringify(reverse),reverse);
      }
      function addAnimal(pose:Record<string,number>,id:string,end:"min"|"max"){pose[id]=byId.get(id)![end];}
      // Opposite cloth / body phase and shifted stance are independent
      // sources of deformation, not just the all-positive extreme.
      const cloth=outputs.filter(id=>id.startsWith("SbrSway_")&&garmentSwayRole(id.slice("SbrSway_".length)));
      const pitch=outputs.filter(id=>id.startsWith("SbrClothPitch_"));
      if(pitch.length){const phase={...values};for(const id of pitch){const p=byId.get(id);if(p)phase[id]=p[sb==="min"?"max":"min"];}poses.set(JSON.stringify(phase),phase);}
      if(cloth.length){
        const opposite={...values};
        for(const id of cloth){const p=byId.get(id);if(p)opposite[id]=p[sb==="min"?"max":"min"];}
        poses.set(JSON.stringify(opposite),opposite);
        const split=opposingClothPose(values,cloth,byId,sb);
        if(split){
          poses.set(JSON.stringify(split),split);
          const breath=byId.get(P.Breath);
          if(breath&&breath.min<breath.max){
            const breathing={...split,[P.Breath]:breath.max};
            poses.set(JSON.stringify(breathing),breathing);
          }
        }
        const balance=byId.get("SbrBodyBalance");
        if(balance)for(const v of [balance.min,balance.max]){
          const shifted={...opposite,[balance.id]:v};
          poses.set(JSON.stringify(shifted),shifted);
        }
      }
    }
  // Four bounded reversal contexts with both independent locks. The
  // earlier sweep inverts one output at a time and ties yaw/pitch/roll
  // signs together; that cannot expose every opposing-lock combination.
  // These are stress poses, not a claim that all spring extrema are
  // simultaneously reachable from a real input trajectory.
  if(outputs.includes("SbrHairSideL")&&outputs.includes("SbrHairSideR")){
    for(const yaw of ["min","max"] as const)for(const roll of ["min","max"] as const){
      const other=(end:"min"|"max")=>end==="min"?"max":"min";
      const values:Record<string,number>={};
      const set=(id:string,end:"min"|"max")=>{const p=byId.get(id);if(p&&p.min<p.max)values[id]=p[end];};
      set(P.AngleX,yaw);set(P.AngleY,other(yaw));set(P.AngleZ,roll);
      set(P.BodyAngleX,other(yaw));set(P.BodyAngleY,yaw);set(P.BodyAngleZ,other(roll));
      for(const [id,end] of [[P.HairSwayX,yaw],[P.HairSwayZ,roll],[P.HairBackSway,other(yaw)],["SbrHairSideL",other(yaw)],["SbrHairSideR",yaw],["SbrHairBackPitch",yaw]] as const)
        if(outputs.includes(id))set(id,end);
      poses.set(JSON.stringify(values),values);
    }
  }
  return [...poses.values()];
}

// Exercise expression transitions with asymmetric eyes, gaze, brows and
// head/body rotation. Only use declared controls; do not invent rig channels.
export function facialTransitionPoses(model:Pick<IkiModel,"parameters">):Record<string,number>[]{
  const parameters=new Map(model.parameters.map(p=>[p.id,p]));
  const poses:Record<string,number>[]=[];
  for(const side of ["L","R"] as const)for(const phase of ["min","max"] as const)for(const fraction of [.5,1]){
    const values:Record<string,number>={};
    const opposite=phase==="min"?"max":"min";
    const set=(id:string,end:"min"|"max",t=fraction)=>{
      const p=parameters.get(id);
      if(p&&p.min<p.max)values[id]=p.default+(p[end]-p.default)*t;
    };
    for(const id of [P.AngleX,P.AngleZ,P.EyeballX])set(id,phase);
    for(const id of [P.AngleY,P.BodyAngleX,P.EyeballY])set(id,opposite);
    set(P.BodyAngleZ,phase);
    set(P.MouthOpen,"max",fraction);
    set(P.MouthForm,phase);
    set(side==="L"?P.EyeOpenLeft:P.EyeOpenRight,"min",fraction===1?.9:.5);
    set(side==="L"?P.EyeSmileLeft:P.EyeSmileRight,"max");
    set(side==="L"?P.BrowLeftY:P.BrowRightY,phase);
    set(side==="L"?P.BrowLeftAngle:P.BrowRightAngle,opposite);
    set(side==="L"?P.BrowRightY:P.BrowLeftY,opposite);
    set(side==="L"?P.BrowRightAngle:P.BrowLeftAngle,phase);
    if(Object.keys(values).length){
      poses.push(values);
      // Same head and mouth pose, but reverse the brow tilt relative to
      // the elevation. Exercise the mixed 2D grid, not only its corners.
      const mixed={...values};
      for(const id of [P.BrowLeftAngle,P.BrowRightAngle]){
        const p=parameters.get(id);if(p&&id in mixed)mixed[id]=Math.max(p.min,Math.min(p.max,2*p.default-mixed[id]));
      }
      if(Object.keys(mixed).some(id=>mixed[id]!==values[id]))poses.push(mixed);
    }
  }
  return poses;
}

// Bounded torso/limb interaction independent of optional cloth physics.
// Use declared active controls only, omit locked/missing axes. Both
// sides can bend in the same or opposite direction at intermediate and
// extreme values while the chest is raised. No all-joint Cartesian product.
export function bodyBreathPoses(model:Pick<IkiModel,"parameters">):Record<string,number>[]{
  const byId=new Map(model.parameters.map(p=>[p.id,p]));
  const active=(id:string)=>{const p=byId.get(id);return p&&p.min<p.max?p:undefined;};
  const breath=active(P.Breath);
  const torso=[P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ];
  if(!breath||!torso.some(id=>active(id)))return [];
  const joints=(side:"L"|"R")=>[side==="L"?P.ArmLeft:P.ArmRight,side==="L"?P.ElbowLeft:P.ElbowRight,"SbrWrist_"+side,"ParamWrist"+side,...["Hip","Knee","Ankle"].map(j=>"Sbr"+j+"_"+side)];
  const out=new Map<string,Record<string,number>>();
  for(const phase of ["min","max"] as const)for(const fraction of [.5,1])for(const opposed of [false,true]){
    const reverse=phase==="min"?"max":"min",values:Record<string,number>={[P.Breath]:breath.default+(breath.max-breath.default)*fraction};
    const set=(id:string,end:"min"|"max")=>{const p=active(id);if(p)values[id]=p.default+(p[end]-p.default)*fraction;};
    set(P.BodyAngleX,phase);set(P.BodyAngleY,reverse);set(P.BodyAngleZ,opposed?reverse:phase);
    set(P.AngleX,reverse);set(P.AngleZ,phase);set("SbrBodyBalance",reverse);
    for(const id of joints("L"))set(id,phase);
    for(const id of joints("R"))set(id,opposed?reverse:phase);
    out.set(JSON.stringify(values),values);
  }
  return [...out.values()];
}

// Use the upstream pose sweep (including angle combinations) and add all
// authored one- and two-dimensional stops, including warp deformers.
// Yield between small batches rather than reducing review quality.
export async function reviewRigQuality(model:IkiModel,status:(s:string)=>void){
  const all=new Map<string,FoldPose>();
  const parameters=new Map(model.parameters.map(p=>[p.id,p]));
  function add(input:Record<string,number>){
    const values=effectiveReviewPose(parameters,input);
    const key=JSON.stringify(Object.entries(values).sort(([a],[b])=>a.localeCompare(b)));
    if(!all.has(key)){
      if(all.size>=32768)throw Error("Quality review exceeds 32768 distinct poses; split authored parameter groups");
      all.set(key,{name:Object.entries(values).map(([k,v])=>k+"="+v).join(" ")||"rest",values});
    }
  }
  // Guard the potential lattice expansion before asking upstream to enumerate.
  let authored=0;
  const nodes=[...model.parts,...(model.deformers??[]).filter(d=>d.kind==="warp")];
  for(const n of nodes){
    if(!("warps" in n)&&!("warp2d" in n))continue;
    const w=n as Pick<import("@ikijs/format").IkiPart,"warps"|"warp2d">;
    for(const warp of w.warps??[])authored+=warp.keyforms.length;
    if(w.warp2d)authored+=w.warp2d.valuesX.length*w.warp2d.valuesY.length;
    if(authored>30000)throw Error("Too many authored stops for bounded quality review");
  }
  for(const pose of foldPoses(model))add(pose.values);
  for(const n of nodes){
    if(!("warps" in n)&&!("warp2d" in n))continue;
    const w=n as Pick<import("@ikijs/format").IkiPart,"warps"|"warp2d">;
    for(const warp of w.warps??[])for(const frame of warp.keyforms)add({[warp.parameter]:frame.value});
    if(w.warp2d)for(const x of w.warp2d.valuesX)for(const y of w.warp2d.valuesY)add({[w.warp2d.parameter]:x,[w.warp2d.parameterY]:y});
  }
  for(const values of secondaryMotionPoses(model))add(values);
  const groups:string[][]=[];
  for(const side of ["L","R"]){
    // Review ordinary arms even when the source has no separate wrist.
    // Missing optional joints are omitted rather than skipping the chain.
    const present=(ids:string[])=>ids.filter(id=>parameters.has(id));
    const leg=present(["SbrHip_"+side,"SbrKnee_"+side,"SbrAnkle_"+side]);
    const arm=present([side==="L"?P.ArmLeft:P.ArmRight,side==="L"?P.ElbowLeft:P.ElbowRight]);
    if(leg.length>1)groups.push(leg);
    if(arm.length>1)groups.push(arm);
    // Per-digit local groups, not a Cartesian product of ten fingers.
    for(const digit of ["thumb","index","middle","ring","little"]){
      const base="SbrFinger_"+digit;
      const ids=[base+"_"+side,...[1,2,3].map(n=>base+"_"+n+"_"+side)].filter(id=>model.parameters.some(p=>p.id===id));
      if(ids.length){
        groups.push(ids);
        const wrist="SbrWrist_"+side;
        if(ids.length<=2)groups.push([wrist,...ids]);
        else{groups.push([wrist,...ids.slice(0,2)]);groups.push([wrist,...ids.slice(1)]);}
      }
    }
    for(const wrist of ["SbrWrist_"+side,"ParamWrist"+side]){
      if(model.parameters.some(p=>p.id===wrist))groups.push([side==="L"?P.ArmLeft:P.ArmRight,side==="L"?P.ElbowLeft:P.ElbowRight,wrist]);
    }
  }
  const limbPoses=limbMotionPoses(model,groups,P.BodyAngleZ);
  const balance=model.parameters.find(p=>p.id==="SbrBodyBalance");
  for(const values of limbPoses){
    add(values);
    if(balance)for(const v of [balance.min,balance.max])add({...values,[balance.id]:v});
    // Sample the new wrist shear between authored stops with the same
    // shoulder, elbow and body-roll context.
    for(const id of ["ParamWristL","ParamWristR"]){
      const wrist=model.parameters.find(p=>p.id===id);
      if(wrist&&id in values&&values[id]!==wrist.default)add({...values,[id]:(values[id]+wrist.default)/2});
    }
  }
  // Opposite-side stance and upper/lower body interaction: exercise
  // endpoints and intermediate bends together without an all-joint product.
  const bodyPose=(side:string,phase:"min"|"max",fraction:number)=>{
    const values:Record<string,number>={};
    const set=(id:string,end:"min"|"max")=>{
      const p=parameters.get(id);
      if(p&&p.min<p.max)values[id]=p.default+(p[end]-p.default)*fraction;
    };
    for(const joint of ["Hip","Knee","Ankle"])set("Sbr"+joint+"_"+side,phase);
    for(const id of [side==="L"?P.ArmLeft:P.ArmRight,side==="L"?P.ElbowLeft:P.ElbowRight,"SbrWrist_"+side,"ParamWrist"+side])set(id,phase);
    return values;
  };
  const cloth=(model.physics??[]).map(r=>r.output.parameter).filter(id=>id.startsWith("SbrClothPitch_")||id.startsWith("SbrSway_")&&garmentSwayRole(id.slice("SbrSway_".length)));
  for(const phase of ["min","max"] as const)for(const fraction of [.5,1]){
    const other=phase==="min"?"max":"min";
    for(const right of [phase,other] as const){
      const values={...bodyPose("L",phase,fraction),...bodyPose("R",right,fraction)};
      if(!Object.keys(values).length)continue;
      add(values);
      const roll=parameters.get(P.BodyAngleZ);
      if(roll)for(const v of [roll.min,roll.max])add({...values,[roll.id]:v});
      if(balance)for(const v of [balance.min,balance.max])add({...values,[balance.id]:v});
      // Clothing can lag in either direction during a limb motion. Use
      // existing physics outputs and two independent cloth phases only.
      if(cloth.length)for(const end of ["min","max"] as const){
        const combined={...values};
        for(const id of cloth){const p=parameters.get(id);if(p)combined[id]=p[end];}
        add(combined);
        const split=opposingClothPose(combined,cloth.filter(id=>id.startsWith("SbrSway_")),parameters,end);
        if(split){
          add(split);
          const breath=parameters.get(P.Breath),pitch=parameters.get(P.BodyAngleY);
          if(breath&&pitch)add({...split,[P.Breath]:breath.max,[P.BodyAngleY]:pitch[end]});
        }
      }
    }
  }
  for(const values of bodyBreathPoses(model))add(values);
  for(const values of handGripReviewPoses(model))add(values);
  for(const values of headIntermediatePoses(model,[P.AngleX,P.AngleY]))add(values);
  for(const values of facialInteractionPoses(model,{x:P.AngleX,y:P.AngleY,gazeX:P.EyeballX,gazeY:P.EyeballY,leftOpen:P.EyeOpenLeft,rightOpen:P.EyeOpenRight,leftSmile:P.EyeSmileLeft,rightSmile:P.EyeSmileRight,mouthOpen:P.MouthOpen,mouthForm:P.MouthForm}))add(values);
  for(const values of facialTransitionPoses(model))add(values);
  const poses=[...all.values()];
  const failures=new Map<string,FoldTarget>();
  const policy=reviewFoldPolicy(model);
  // The draft stays immutable during this review. Retain its rest areas
  // and landing buffers across UI yields, but keep the same independent
  // eight-pose reports and existing failure ordering.
  const reviewBatch=prepareFoldReview(model);
  for(let i=0;i<poses.length;i+=8){
    status("Quality review "+Math.min(i+8,poses.length)+"/"+poses.length+" poses");
    const report=reviewBatch({poses:poses.slice(i,i+8),...policy});
    for(const issue of report.offenders){
      const key=issue.target.kind+":"+issue.target.id;
      const prior=failures.get(key);
      // Preserve the more severe observed offender, not the first batch.
      // Raw area ratio breaks ties within a kind; authored compression
      // remains classified exclusively by the existing engine policy.
      if(!prior||(issue.kind==="flip"&&prior.kind!=="flip")||
        (issue.kind===prior.kind&&(issue.worst?.ratio??Infinity)<(prior.worst?.ratio??Infinity)))failures.set(key,issue);
    }
    await new Promise<void>(resolve=>setTimeout(resolve,0));
  }
  const ordered=[...failures.values()].sort((a,b)=>
    Number(b.kind==="flip")-Number(a.kind==="flip")||
    (a.worst?.ratio??Infinity)-(b.worst?.ratio??Infinity)||
    a.target.id.localeCompare(b.target.id));
  const issues=ordered.map(issue=>{
    const hit=issue.worst,key=issue.target.kind+":"+issue.target.id;
    const where=hit?("triangle" in hit.where?" triangle "+hit.where.triangle:" cell "+hit.where.col+","+hit.where.row):"";
    const ratio=hit&&Number.isFinite(hit.ratio)?" ratio "+hit.ratio.toPrecision(7):"";
    return key+" "+issue.kind+where+ratio+" @ "+(hit?.pose.name??"unknown");
  });
  // Internal repair evidence: one actual worst finding per existing
  // target, not one per pose or triangle. The failures map already owns
  // these references; do not apply a transport budget to local repair.
  // Missing/nonfinite findings still make the evidence incomplete.
  const details=[];
  for(const issue of ordered){
    const hit=issue.worst;
    if(!hit||!Number.isFinite(hit.ratio))continue;
    details.push({target:issue.target,kind:issue.kind,ratio:hit.ratio,where:hit.where,rest:hit.rest,pose:hit.pose.values});
  }
  return {poses:poses.length,issues,details};
}

/** Bounded draft-only repair for generator-owned horizontal sway and hem
 * pitch. Multiple parts/channels may contribute at the same failing pose.
 * Preserve user motion, source meshes, springs, neutral and pinned offsets. */
type RigReview=Awaited<ReturnType<typeof reviewRigQuality>>;
type RigStatus=(s:string)=>void;
// Complete details stay in local repair. Only the existing agent report
// crosses the bounded native bridge; omit whole findings, never poses.
export function boundedRigReviewDetails(review:RigReview){
 const details:RigReview["details"]=[];
 const encoder=new TextEncoder();let bytes=2;
 for(const d of review.details){
  const n=encoder.encode(JSON.stringify(d)).length+(details.length?1:0);
  if(details.length>=12||bytes+n>8192)break;
  details.push(d);bytes+=n;
 }
 return {issueDetails:details,issueDetailsTruncated:details.length<review.issues.length};
}

// Parsed model values are JSON data. Compare the entire validated model,
// not just the repaired channel or a count/hash of mesh vertices. Avoid
// serializing another copy of a large atlas or geometry array. Different
// object key order is immaterial; array order and numeric values are not.
function sameReviewedValue(a:unknown,b:unknown):boolean{
 if(Object.is(a,b))return true;
 if(a===null||b===null||typeof a!=="object"||typeof b!=="object")return false;
 if(Array.isArray(a)||Array.isArray(b)){
  if(!Array.isArray(a)||!Array.isArray(b)||a.length!==b.length)return false;
  for(let i=0;i<a.length;i++)if(!sameReviewedValue(a[i],b[i]))return false;
  return true;
 }
 const x=a as Record<string,unknown>,y=b as Record<string,unknown>;
 const keys=Object.keys(x);
 if(keys.length!==Object.keys(y).length)return false;
 for(const key of keys)if(!Object.prototype.hasOwnProperty.call(y,key)||!sameReviewedValue(x[key],y[key]))return false;
 return true;
}
/** Only for the immediate, unpublished installation of an already reviewed
 * repair. The caller still validates the actual document envelope first.
 * No persistent cache, revision inference, or reuse of a failed proof.
 */
export async function reviewInstalledGeneratedRig(installed:IkiModel,proven:IkiModel,proof:RigReview|undefined,status:RigStatus):Promise<RigReview>{
 if(proof&&!proof.issues.length&&!proof.details.length&&proof.poses>0&&sameReviewedValue(installed,proven)){
  status("Verified installed repair matches reviewed model · "+proof.poses+" poses reused");
  return proof;
 }
 return reviewRigQuality(installed,status);
}
export async function repairGeneratedSway(model:IkiModel,review:RigReview,generated:ReadonlySet<string>,status:RigStatus){
  return repairGeneratedSwayCandidate(model,review,generated,status,[]);
}
// A private intermediate step may retain only the exact measured failures
// assigned to the next repair family. Never publish this intermediate draft.
async function repairGeneratedSwayCandidate(model:IkiModel,review:RigReview,generated:ReadonlySet<string>,status:RigStatus,remaining:readonly string[]){
  const acceptable=(r:RigReview)=>r.issues.length===remaining.length&&r.issues.every((issue,i)=>issue===remaining[i]);
  if(!review.issues.length||review.issues.length!==review.details.length)return undefined;
  const affected=new Map<string,Set<number>>();
  const ids=new Set<string>();
  for(const finding of review.details){
    const id=finding.target.id;
    if(finding.target.kind!=="part"||!generated.has(id)||!("triangle" in finding.where))return undefined;
    const part=model.parts.find(p=>p.id===id),mesh=part?.mesh;
    if(!mesh||!part)return undefined;
    const triangle=finding.where.triangle;
    if(!Number.isSafeInteger(triangle)||triangle<0||triangle>=mesh.indices.length/3)return undefined;
    const vertices=mesh.indices.slice(triangle*3,triangle*3+3);
    if(vertices.length!==3||new Set(vertices).size!==3||vertices.some(v=>!Number.isSafeInteger(v)||v<0||v*2+1>=mesh.vertices.length))return undefined;
    let contributing=false;
    for(const axis of [0,1]){
      if(axis===1&&!garmentSwayRole(id))continue;
      const parameter=(axis===0?"SbrSway_":"SbrClothPitch_")+id;
      if(!finding.pose[parameter])continue;
      const param=model.parameters.find(p=>p.id===parameter);
      const warps=part.warps?.filter(w=>w.parameter===parameter)??[];
      const warp=warps[0];
      if(!param||param.default!==0||param.min!==-1||param.max!==1||warps.length!==1||
         warp.keyforms.length!==3||warp.keyforms.some((f,i)=>f.value!==i-1||f.offsets.length!==mesh.vertices.length||f.offsets.some((v,k)=>!Number.isFinite(v)||(i===1||k%2!==axis)&&v!==0))||
         !model.physics?.some(r=>r.id===(axis===0?"sbrSpring_":"sbrHem_")+id&&r.output.parameter===parameter))return undefined;
      const indices=vertices.map(v=>v*2+axis);
      const frame=warp.keyforms[finding.pose[parameter]<0?0:2];
      if(!indices.some(k=>frame.offsets[k]!==0))continue;
      const selected=affected.get(parameter)??new Set<number>();
      for(const k of indices)selected.add(k);
      affected.set(parameter,selected);
      contributing=true;
    }
    if(!contributing)return undefined;
    ids.add(id);
  }
  const channels=[...affected.keys()];
  const hasOtherMotion=model.parts.some(p=>p.warps?.some(w=>affected.has(w.parameter)&&w.keyforms.some(f=>f.offsets.some((v,k)=>v!==0&&!affected.get(w.parameter)!.has(k)))));
  const modes:("local"|"whole")[]=hasOtherMotion?["local","whole"]:["whole"];
  const trial=(mode:"local"|"whole",strengths:ReadonlyMap<string,number>)=>({
    ...model,parts:model.parts.map(p=>!ids.has(p.id)?p:{...p,warps:p.warps!.map(w=>!affected.has(w.parameter)?w:{...w,keyforms:w.keyforms.map(f=>({...f,offsets:f.offsets.map((v,k)=>mode==="whole"||affected.get(w.parameter)!.has(k)?v*strengths.get(w.parameter)!:v)}))})})
  });
  for(const mode of modes)for(const strength of [.75,.5,.25]){
    const strengths=new Map(channels.map(id=>[id,strength]));
    let candidate=trial(mode,strengths);
    status("Checking "+mode+" motion repair "+Math.round(strength*100)+"%");
    let result=await reviewRigQuality(candidate,status);
    if(!acceptable(result))continue;
    // Recover stronger motion independently when more than one channel
    // failed. Limit extra full sweeps; never accept without a full review.
    if(channels.length>1)for(const channel of channels.slice(0,4)){
      const stronger=new Map(strengths);stronger.set(channel,1);
      const attempt=trial(mode,stronger);
      const checked=await reviewRigQuality(attempt,status);
      if(acceptable(checked)){strengths.set(channel,1);candidate=attempt;result=checked;}
    }
    return {candidate,ids:[...ids],channels,strength,retained:Object.fromEntries(strengths),mode,review:result};
  }
  return undefined;
}

/** Draft-only fallback using the same local repair candidate as the editor.
 * Select only generator-owned facial channels with a measured failing pose.
 * Never attenuate blink, vertical lip closure, joints, or arbitrary user
 * art. A proven shared horizontal speech field is repaired as a group;
 * independent speech and face interior use explicit generator eligibility.
 * Reject incomplete evidence, neutral defects and unresolved failures.
 */
// The generator bakes the same horizontal affine speech field in each
// mouth crop's own normalized coordinates. Prove that shared field before
// repairing it as a group; independent damping could tear the lip seam.
const mouthGroupRole=(id:string)=>/^(?:mouth|mouth_open|mouth_inner|mouth_teeth|mouth_tongue|lip_upper|lip_lower)$/.test(id);
async function repairGeneratedMouthGroup(model:IkiModel,review:RigReview,generated:ReadonlySet<string>,status:RigStatus){
 const parts=model.parts.filter(p=>mouthGroupRole(p.id)),ids=parts.map(p=>p.id),members=new Set(ids);
 const pair=members.has("mouth")&&members.has("mouth_open")&&ids.length===2;
 const stack=members.has("mouth_inner")&&members.has("lip_upper")&&members.has("lip_lower")&&!members.has("mouth")&&!members.has("mouth_open");
 if((!pair&&!stack)||members.size!==ids.length||ids.some(id=>!generated.has(id)))return undefined;
 if(model.parts.some(p=>!members.has(p.id)&&(/^(?:mouth_|lip_|teeth(?:_|$)|tongue(?:_|$))/.test(p.id)||p.clip?.masks.some(id=>members.has(id))||p.occlusion?.by.some(id=>members.has(id)))))return undefined;
 const x=model.parameters.find(p=>p.id===P.MouthOpen),y=model.parameters.find(p=>p.id===P.MouthForm);
 if(!x||!y||x.min!==0||x.max!==1||x.default!==0||y.min!==-1||y.max!==1||y.default!==0)return undefined;
 const grids=new Map<string,NonNullable<IkiPart["warp2d"]>>();
 for(const p of parts){
  const g=p.warp2d,t=p.transform,inside=p.id==="mouth_teeth"||p.id==="mouth_tongue";
  if(!p.mesh||p.deformer!=="mouthWarp"||p.occlusion||!g||!Number.isFinite(p.width)||p.width<=0||!Number.isFinite(t.x)||!Number.isFinite(t.y)||(t.rotation??0)!==0||(t.scaleX??1)!==1||(t.scaleY??1)!==1)return undefined;
  if(inside?(!p.clip||p.clip.nested||p.clip.masks.length!==1||p.clip.masks[0]!=="mouth_inner"):!!p.clip)return undefined;
  if(p.bindings?.some(b=>b.channel!=="opacity"))return undefined;
  if(g.parameter!==P.MouthOpen||g.parameterY!==P.MouthForm||g.valuesX.join(",")!=="0,0.5,1"||g.valuesY.join(",")!=="-1,0,1"||g.keyforms2d.length!==9)return undefined;
  if((p.warps??[]).filter(w=>w.parameter===P.MouthForm).length!==1||(p.warps??[]).filter(w=>w.parameter===P.MouthOpen).length!==1||(p.warps??[]).length!==2)return undefined;
  if(!g.keyforms2d.every((f,i)=>f.offsets.length===p.mesh!.vertices.length&&f.offsets.every((v,k)=>Number.isFinite(v)&&(!(i%3===0||Math.floor(i/3)===1||k%2===1)||v===0))))return undefined;
  grids.set(p.id,g);
 }
 // Confirm a common affine displacement in canvas units at every
 // speech stop, allowing only the generator's 1e-4 normalized rounding.
 // The field remains common if all its values receive one shared factor.
 for(let frame=0;frame<9;frame++){
  let lo=Infinity,hi=-Infinity,dl=0,dh=0,maxWidth=0;
  for(const p of parts){
   const v=p.mesh!.vertices,o=grids.get(p.id)!.keyforms2d[frame].offsets;
   maxWidth=Math.max(maxWidth,p.width);
   for(let i=0;i<v.length;i+=2){
    const px=p.transform.x+v[i]*p.width,d=o[i]*p.width;
    if(!Number.isFinite(px)||!Number.isFinite(d))return undefined;
    if(px<lo){lo=px;dl=d;}if(px>hi){hi=px;dh=d;}
   }
  }
  if(!(hi>lo))return undefined;
  const slope=(dh-dl)/(hi-lo),tolerance=maxWidth*.0002+1e-6;
  for(const p of parts){
   const v=p.mesh!.vertices,o=grids.get(p.id)!.keyforms2d[frame].offsets;
   for(let i=0;i<v.length;i+=2)if(Math.abs(o[i]*p.width-(dl+(p.transform.x+v[i]*p.width-lo)*slope))>tolerance)return undefined;
  }
 }
 const stops=new Set<number>();
 for(const d of review.details){
  if(d.target.kind!=="part"||!members.has(d.target.id)||!("triangle" in d.where))return undefined;
  const vx=d.pose[P.MouthOpen]??0,vy=d.pose[P.MouthForm]??0;
  if(!Number.isFinite(vx)||!Number.isFinite(vy)||vx<=0||vx>1||vy<-1||vy>1||vy===0)return undefined;
  const hit=checkFolds(model,{poses:[{name:"speech group evidence",values:d.pose}],...reviewFoldPolicy(model)}).offenders.find(v=>v.target.kind==="part"&&v.target.id===d.target.id);
  const where=hit?.worst?.where;
  if(!where||!("triangle" in where)||where.triangle!==d.where.triangle)return undefined;
  for(const iy of contributingGridStops([-1,0,1],vy))for(const ix of contributingGridStops([0,.5,1],vx)){
   if(ix>0&&iy!==1)stops.add(iy*3+ix);
  }
 }
 if(!stops.size||![...grids.values()].some(g=>[...stops].some(i=>g.keyforms2d[i].offsets.some(v=>v!==0))))return undefined;
 const rest=landParts(model,{},ids);
 for(const strength of [.75,.5,.25]){
  const candidate={...model,parts:model.parts.map(p=>{
   const g=grids.get(p.id);
   return g?{...p,warp2d:{...g,keyforms2d:g.keyforms2d.map((f,i)=>stops.has(i)?{...f,offsets:f.offsets.map(v=>v===0?v:v*strength)}:f)}}:p;
  })};
  const now=landParts(candidate,{},ids);
  if(ids.some(id=>{const a=rest.get(id),b=now.get(id);return !a||!b||a.length!==b.length||a.some((v,i)=>!Number.isFinite(b[i])||v!==b[i]);}))continue;
  status("Checking shared mouth speech repair · "+Math.round(strength*100)+"% retained");
  const checked=await reviewRigQuality(candidate,status);
  if(!checked.issues.length)return {candidate,ids,changes:parts.map(p=>({id:p.id,parameter:P.MouthOpen,parameterY:P.MouthForm,vertices:Array.from({length:p.mesh!.vertices.length/2},(_,i)=>i)})),strength,adjacent:false,review:checked};
 }
 return undefined;
}

export async function repairGeneratedFace(model:IkiModel,review:Awaited<ReturnType<typeof reviewRigQuality>>,generated:ReadonlySet<string>,status:(s:string)=>void){
  if(!review.issues.length||review.issues.length!==review.details.length)return undefined;
  if(checkFolds(model,{poses:[{name:"neutral",values:{}}],...reviewFoldPolicy(model)}).offenders.length)return undefined;
  if(model.parts.filter(p=>mouthGroupRole(p.id)).length>1&&review.details.some(d=>d.target.kind==="part"&&mouthGroupRole(d.target.id)))
    return repairGeneratedMouthGroup(model,review,generated,status);
  const params=new Map(model.parameters.map(p=>[p.id,p]));
  const ids=new Set<string>(),neutralIds=new Set<string>();
  const targets:{id:string;triangle:number;pose:Record<string,number>;side?:"L"|"R";generatedKind?:"faceInterior"|"singleMouthSpeech";channels:{parameter:string;parameterY?:string}[]}[]=[];
  for(const finding of review.details){
    const id=finding.target.id;
    if(finding.target.kind!=="part"||!generated.has(id)||ids.has(id)||!("triangle" in finding.where))return undefined;
    const part=model.parts.find(p=>p.id===id);
    if(!part?.mesh)return undefined;
    const eye=/^(?:iris|pupil|highlight|lash|lash_lower|lash_closed|lash_smile)_([LR])$/.exec(id);
    const generatedKind=id==="face"?"faceInterior":id==="mouth"?"singleMouthSpeech":undefined;
    if(!eye&&!generatedKind&&!/^(?:nose|brow_[LR])$/.test(id))return undefined;
    if(generatedKind==="singleMouthSpeech"&&!singleMouthSpeechRepair(model,id))return undefined;
    if(generatedKind==="faceInterior"&&(part.deformer!=="headDeformer"||part.warp2d||part.warps?.some(w=>w.parameter!==P.AngleX&&w.parameter!==P.AngleY)))return undefined;
    const side=eye?.[1] as "L"|"R"|undefined;
    if(side){
      try{
        const group=eyeRepairGroup(model,side);
        if(!group.parts.includes(id))return undefined;
        for(const member of [group.mask,...group.parts])neutralIds.add(member);
      }catch{return undefined;}
    }
    ids.add(id);neutralIds.add(id);
    const allowed=new Set<string>(generatedKind==="singleMouthSpeech"?[P.MouthOpen,P.MouthForm]:side?[P.EyeballX,P.EyeballY,P.AngleX,P.AngleY]:[P.AngleX,P.AngleY]);
    // Independent generated brows have their own expression lattice.
    // Never borrow the opposite brow, blink, or mouth channels.
    if(id==="brow_L"){allowed.add(P.BrowLeftY);allowed.add(P.BrowLeftAngle);}
    if(id==="brow_R"){allowed.add(P.BrowRightY);allowed.add(P.BrowRightAngle);}
    const active=(key:string)=>allowed.has(key)&&params.has(key)&&finding.pose[key]!==undefined&&finding.pose[key]!==params.get(key)!.default;
    const channels:{parameter:string;parameterY?:string}[]=[];
    // Prefer isolated gaze before head fields. A coupled grid must be
    // considered as one channel, not flattened to independent 1D offsets.
    if(generatedKind!=="singleMouthSpeech")for(const w of part.warps??[])if(active(w.parameter))channels.push({parameter:w.parameter});
    const grid=part.warp2d;
    if(grid&&allowed.has(grid.parameter)&&allowed.has(grid.parameterY)&&(active(grid.parameter)||active(grid.parameterY)))channels.push({parameter:grid.parameter,parameterY:grid.parameterY});
    channels.sort((a,b)=>Number(![P.EyeballX as string,P.EyeballY as string].includes(a.parameter))-Number(![P.EyeballX as string,P.EyeballY as string].includes(b.parameter)));
    // Only the four allowed independent axes (or their coupled grid)
    // can enter this bounded search. Refuse ambiguous duplicate drivers.
    if(!channels.length||channels.length>4||new Set(channels.map(c=>c.parameter)).size!==channels.length)return undefined;
    targets.push({id,triangle:finding.where.triangle,pose:finding.pose,side,generatedKind,channels});
  }
  const rest=landParts(model,{},[...neutralIds]);
  for(const adjacent of [false,true])for(const strength of [.75,.5,.25]){
    let candidate=model;
    const changes:{id:string;parameter:string;parameterY?:string;vertices:number[]}[]=[];
    let resolved=0;
    for(const target of targets){
      // A single channel is preferred. Two distinct channels may jointly
      // fold the same triangle; test a pair only after every single
      // candidate at this strength/region fails its measured pose.
      const groups=target.channels.map(channel=>[channel]);
      for(let i=0;i<target.channels.length;i++)for(let j=i+1;j<target.channels.length;j++){
        const a=target.channels[i],b=target.channels[j];
        const axes=new Set([a.parameter,a.parameterY].filter(Boolean));
        if(axes.has(b.parameter)||b.parameterY&&axes.has(b.parameterY))continue;
        groups.push([a,b]);
      }
      for(const group of groups){
        let draft=candidate,triangle=target.triangle;
        const edits:typeof changes=[],visited=new Set<number>();
        let passed=false;
        // One review reports only the worst triangle per part. When a
        // second region is revealed at the same measured pose, repair
        // that region too. Each trial starts from the unchanged candidate.
        // At most three distinct triangles; no repeated damping of a
        // failed triangle and no edit to a region without fold evidence.
        try{
          for(let region=0;region<3;region++){
            if(visited.has(triangle))break;
            visited.add(triangle);
            for(const channel of group){
              const trial=localFoldRepairCandidate(draft,target.id,channel.parameter,triangle,strength,channel.parameterY,adjacent,target.side,target.generatedKind);
              draft=trial.candidate;edits.push({id:target.id,...channel,vertices:trial.vertices});
            }
            const hit=checkFolds(draft,{poses:[{name:"repair evidence",values:target.pose}],...reviewFoldPolicy(draft)});
            const remaining=hit.offenders.find(v=>v.target.kind==="part"&&v.target.id===target.id);
            if(!remaining){passed=true;break;}
            const where=remaining.worst?.where;
            if(!where||!("triangle" in where)||visited.has(where.triangle))break;
            triangle=where.triangle;
          }
        }catch{continue;}
        if(!passed)continue;
        // No intermediate draft is installed. Neutral and the entire rig
        // must still pass the same complete review below.
        candidate=draft;changes.push(...edits);resolved++;break;
      }
      if(resolved===0||changes[changes.length-1]?.id!==target.id)break;
    }
    if(resolved!==targets.length)continue;
    const now=landParts(candidate,{},[...neutralIds]);
    if([...neutralIds].some(id=>{
      const a=rest.get(id),b=now.get(id);
      return !a||!b||a.length!==b.length||a.some((v,i)=>!Number.isFinite(b[i])||Math.abs(v-b[i])>.002);
    }))continue;
    status("Checking generated facial repair · "+(adjacent?"edge ring":"triangle")+" · "+Math.round(strength*100)+"% retained");
    const checked=await reviewRigQuality(candidate,status);
    if(!checked.issues.length)return {candidate,ids:[...ids],changes,strength,adjacent,review:checked};
  }
  return undefined;
}

/** Coordinate the already existing repair families without installing
 * partial results. Complete evidence is required; ownership partitions
 * must be disjoint. A full sweep must pass on the combined candidate. */
type GeneratedRigReject="incomplete_evidence"|"unsupported_target"|"unsupported_owner"|"neutral_defect"|"sway_unresolved"|"face_unresolved"|"final_unresolved";
// Only this failure summary crosses the private renderer bridge. Preserve
// the original grammar, counts and four-item limit. Include the Error:
// prefix in the existing 8192-byte/character envelope. Never cut a pose
// into a different pose just to satisfy transport.
export function rigQualityFailureMessage(review:RigReview,reason:GeneratedRigReject){
 const header="Mesh quality gate: "+review.issues.length+" targets across "+review.poses+" poses. repair="+reason+"; ";
 const encoder=new TextEncoder(),entries:string[]=[];
 for(const issue of review.issues.slice(0,4)){
  const trial=header+[...entries,issue].join("; ");
  if(encoder.encode("Error: "+trial).length>8192)break;
  entries.push(issue);
 }
 return header+(entries.length?entries.join("; "):"details unavailable");
}
// A feature grid is a shared owner of its child meshes. Attempt a local
// repair only with direct cell evidence, not merely a folded child.
// Match the engine's clamped bilinear support. At an exact stop only
// that stop contributes; between stops both have positive weight.
// A generated neutral frame is never eligible for modification.
function contributingGridStops(stops:number[],value:number):number[]{
 if(!Number.isFinite(value)||stops.some((v,i)=>!Number.isFinite(v)||i>0&&v<=stops[i-1]))return [];
 const last=stops.length-1;
 if(value<=stops[0])return [0];
 if(value>=stops[last])return [last];
 const exact=stops.indexOf(value);
 if(exact>=0)return [exact];
 const high=stops.findIndex(v=>v>value);
 return high>0?[high-1,high]:[];
}
// Each plan is independent: one generated head-feature lattice with
// direct cell evidence at a sampled pose, with no matrix descendants.
function featureGridRepairPlan(model:IkiModel,finding:RigReview["details"][number],owned:ReadonlySet<string>){
 const id=finding.target.id;
 if(!owned.has(id)||! /^(?:eyeWarp_[LR]|browWarp_[LR]|noseWarp|mouthWarp)$/.test(id)||!("col" in finding.where))return undefined;
 const grid=model.deformers?.find(d=>d.id===id);
 if(!grid||grid.kind!=="warp"||grid.parent!=="headDeformer"||grid.warps?.length||!grid.warp2d)return undefined;
 // Do not move matrix descendants or repair unrelated failures as a side effect.
 if(model.deformers?.some(d=>d.parent===id))return undefined;
 const children=model.parts.filter(p=>p.deformer===id);
 if(!children.length)return undefined;
 const w=grid.warp2d,{cols,rows,points}=grid.grid;
 if(w.parameter!==P.AngleX||w.parameterY!==P.AngleY||cols<2||rows<2||cols>8||rows>8||points.length!==(cols+1)*(rows+1)*2)return undefined;
 const px=model.parameters.find(p=>p.id===w.parameter),py=model.parameters.find(p=>p.id===w.parameterY);
 if(!px||!py||px.default!==0||py.default!==0)return undefined;
 const nx=w.valuesX.length,ny=w.valuesY.length,rx=w.valuesX.indexOf(0),ry=w.valuesY.indexOf(0);
 if(nx<2||nx>9||ny<2||ny>9||rx<0||ry<0||w.keyforms2d.length!==nx*ny||w.keyforms2d.some(f=>f.offsets.length!==points.length||f.offsets.some(v=>!Number.isFinite(v)))||w.keyforms2d[ry*nx+rx].offsets.some(v=>v!==0))return undefined;
 const vx=finding.pose[w.parameter]??px.default,vy=finding.pose[w.parameterY]??py.default;
 if(!Number.isFinite(vx)||!Number.isFinite(vy)||vx<px.min||vx>px.max||vy<py.min||vy>py.max)return undefined;
 const xs=contributingGridStops(w.valuesX,vx),ys=contributingGridStops(w.valuesY,vy);
 if(!xs.length||!ys.length)return undefined;
 const stops=ys.flatMap(y=>xs.map(x=>y*nx+x)).filter(i=>i!==ry*nx+rx);
 if(!stops.length)return undefined;
 const {col,row}=finding.where;
 if(!Number.isInteger(col)||!Number.isInteger(row)||col<0||row<0||col>=cols||row>=rows)return undefined;
 const evidence=checkFolds(model,{poses:[{name:"grid repair evidence",values:finding.pose}],...reviewFoldPolicy(model)}).offenders.find(d=>d.target.kind==="deformer"&&d.target.id===id);
 const where=evidence?.worst?.where;
 if(!where||!("col" in where)||where.col!==col||where.row!==row)return undefined;
 const first=row*(cols+1)+col,vertices=[first,first+1,first+cols+1,first+cols+2];
 // Preserve average translation separately at every contributing stop.
 // Skip a stop with no differential motion; never add or move keyframes.
 const edits=new Map<number,{mx:number;my:number}>();
 for(const at of stops){
  const original=w.keyforms2d[at].offsets;
  if(vertices.every(v=>original[2*v]===original[2*first]&&original[2*v+1]===original[2*first+1]))continue;
  edits.set(at,{mx:vertices.reduce((sum,v)=>sum+original[2*v],0)/4,my:vertices.reduce((sum,v)=>sum+original[2*v+1],0)/4});
 }
 if(!edits.size)return undefined;
 return {id,children:children.map(p=>p.id),replacement(strength:number){
  return {...grid,warp2d:{...w,keyforms2d:w.keyforms2d.map((f,i)=>{
   const edit=edits.get(i);
   if(!edit)return f;
   const original=f.offsets,offsets=original.slice(),{mx,my}=edit;
   for(const v of vertices){offsets[2*v]=mx+(original[2*v]-mx)*strength;offsets[2*v+1]=my+(original[2*v+1]-my)*strength;}
   return {...f,offsets};
  })}};
 }};
}

/** Repair independent sibling feature grids together. Use the same three
 * full sweeps as the single-grid path to measure the strongest passing
 * candidate for each subtree, then prove the combined model if needed.
 * Never install a partial result or infer success from a child alone. */
export async function repairGeneratedFeatureGrid(model:IkiModel,review:RigReview,owned:ReadonlySet<string>,status:RigStatus){
 return repairFeatureGridCandidate(model,review,owned,status);
}
// Deferred findings are permitted only by the unpublished coordinator.
// Require exactly the same measured findings, not just the same count.
function splitRigReview(review:RigReview,select:(detail:RigReview["details"][number])=>boolean):RigReview{
 const indices=review.details.flatMap((d,i)=>select(d)?[i]:[]);
 return {...review,issues:indices.map(i=>review.issues[i]),details:indices.map(i=>review.details[i])};
}
function sameRigFindings(a:RigReview,b:RigReview){
 return a.issues.length===a.details.length&&b.issues.length===b.details.length&&
  sameReviewedValue(a.issues,b.issues)&&sameReviewedValue(a.details,b.details);
}
async function repairFeatureGridCandidate(model:IkiModel,review:RigReview,owned:ReadonlySet<string>,status:RigStatus,deferred?:RigReview){
 if(!review.issues.length||review.issues.length!==review.details.length)return undefined;
 const grids=review.details.filter(d=>d.target.kind==="deformer");
 if(!grids.length||grids.length>6||new Set(grids.map(d=>d.target.id)).size!==grids.length)return undefined;
 if(checkFolds(model,{poses:[{name:"neutral",values:{}}],...reviewFoldPolicy(model)}).offenders.length)return undefined;
 const plans:NonNullable<ReturnType<typeof featureGridRepairPlan>>[]=[];
 for(const finding of grids){
  const plan=featureGridRepairPlan(model,finding,owned);
  if(!plan)return undefined;
  plans.push(plan);
 }
 const childOwner=new Map<string,string>();
 for(const plan of plans)for(const id of plan.children){
  if(childOwner.has(id))return undefined;
  childOwner.set(id,plan.id);
 }
 const owners=new Set(plans.map(p=>p.id)),children=[...childOwner.keys()];
 const owner=(d:RigReview["details"][number])=>d.target.kind==="deformer"?(owners.has(d.target.id)?d.target.id:undefined):childOwner.get(d.target.id);
 if(review.details.some(d=>owner(d)===undefined))return undefined;
 const rest=landParts(model,{},children);
 const sameNeutral=(candidate:IkiModel)=>{
  const neutral=landParts(candidate,{},children);
  return children.every(id=>{const a=rest.get(id),b=neutral.get(id);return !!a&&!!b&&a.length===b.length&&a.every((v,i)=>Number.isFinite(b[i])&&v===b[i]);});
 };
 const trial=(strengths:ReadonlyMap<string,number>)=>{
  const replacements=new Map(plans.map(p=>[p.id,p.replacement(strengths.get(p.id)!)]));
  return {...model,deformers:model.deformers!.map(d=>replacements.get(d.id)??d)};
 };
 const retained=new Map<string,number>();
 for(const strength of [.75,.5,.25]){
  const uniform=new Map(plans.map(p=>[p.id,strength])),candidate=trial(uniform);
  if(!sameNeutral(candidate))continue;
  status("Checking generated feature grids · "+Math.round(strength*100)+"% differential retained");
  const checked=await reviewRigQuality(candidate,status);
  if(checked.issues.length!==checked.details.length)continue;
  const foreign=splitRigReview(checked,d=>owner(d)===undefined);
  if(deferred?!sameRigFindings(foreign,deferred):foreign.issues.length!==0)continue;
  const failed=new Set(checked.details.map(owner).filter(id=>id!==undefined));
  for(const plan of plans)if(!failed.has(plan.id)&&!retained.has(plan.id))retained.set(plan.id,strength);
  if(retained.size!==plans.length)continue;
  const resolved=(r:RigReview)=>deferred?sameRigFindings(r,deferred):!r.issues.length;
  if(resolved(checked)&&plans.every(p=>retained.get(p.id)===strength))
   return {candidate,ids:plans.map(p=>p.id),retained:Object.fromEntries(retained),review:checked};
  const combined=trial(retained);
  if(sameNeutral(combined)){
   const final=await reviewRigQuality(combined,status);
   if(resolved(final))return {candidate:combined,ids:plans.map(p=>p.id),retained:Object.fromEntries(retained),review:final};
  }
  // If the mixed-strength candidate cannot be proven, keep the fully
  // verified uniform alternative, not a partial repair.
  if(resolved(checked))return {candidate,ids:plans.map(p=>p.id),retained:Object.fromEntries(uniform),review:checked};
  return undefined;
 }
 return undefined;
}

/** Body transition repair: retain the row-affine source field, planted
 * rows and every direct matrix attachment's complete cell. No change to
 * stance translation, head/shoulder/hip transforms or mesh topology. */
export async function repairGeneratedBodyGrid(model:IkiModel,review:RigReview,owned:ReadonlySet<string>,status:RigStatus){
 return repairBodyGridCandidate(model,review,owned,status);
}
async function repairBodyGridCandidate(model:IkiModel,review:RigReview,owned:ReadonlySet<string>,status:RigStatus,deferred?:RigReview){
 if(!owned.has("bodyWarp")||!review.issues.length||review.issues.length!==review.details.length)return undefined;
 const findings=review.details.filter(d=>d.target.kind==="deformer");
 if(findings.length!==1||findings[0].target.id!=="bodyWarp"||!("row" in findings[0].where))return undefined;
 const finding=findings[0],where=finding.where;
 if(!("row" in where))return undefined;
 const body=model.deformers?.find(d=>d.id==="bodyWarp");
 if(!body||body.kind!=="warp"||body.parent||body.warp2d||!body.warps?.length)return undefined;
 const children=model.parts.filter(p=>p.deformer===body.id);
 if(!children.some(p=>p.id==="body")||review.details.some(d=>d.target.kind==="part"&&!children.some(p=>p.id===d.target.id)))return undefined;
 const {cols,rows,points}=body.grid,stride=cols+1;
 if(cols<2||cols>8||rows<3||rows>32||points.length!==stride*(rows+1)*2||points.some(v=>!Number.isFinite(v)))return undefined;
 const ys=Array.from({length:rows+1},(_,r)=>points[2*r*stride+1]);
 if(ys.some((v,r)=>r>0&&v>=ys[r-1]))return undefined;
 const allowed=new Set<string>([P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ,P.AngleX,P.AngleZ,P.Breath,"SbrBodyBalance"]);
 const warps=body.warps,params=new Map(model.parameters.map(p=>[p.id,p]));
 if(new Set(warps.map(w=>w.parameter)).size!==warps.length||warps.some(w=>!allowed.has(w.parameter)||!params.has(w.parameter)||params.get(w.parameter)!.default!==0||!w.keyforms.some(f=>f.value===0)||w.keyforms.some(f=>f.offsets.length!==points.length||f.offsets.some(v=>!Number.isFinite(v)||f.value===0&&v!==0))))return undefined;
 // The positive body-bow channel supplies the generator's measured row
 // weight envelope. Never infer an editable row from a custom field.
 const bow=warps.find(w=>w.parameter===P.BodyAngleY),top=bow?.keyforms.find(f=>f.value===params.get(P.BodyAngleY)?.max);
 if(!top)return undefined;
 const weights=ys.map((_,r)=>top.offsets[2*r*stride+1]),max=Math.max(...weights);
 if(!(max>0)||weights.some((v,r)=>v<0||r>0&&v>weights[r-1]||Array.from({length:stride},(_,c)=>2*(r*stride+c)).some(k=>top.offsets[k]!==0||top.offsets[k+1]!==v)))return undefined;
 const locked=new Set<number>(weights.flatMap((v,r)=>v===0||v===max?[r]:[]));
 for(const d of model.deformers??[])if(d.parent===body.id){
  if(d.kind==="warp"||!Number.isFinite(d.pivot.x)||!Number.isFinite(d.pivot.y))return undefined;
  // Lock both rows of the bound cell, including both possible cells at
  // a boundary (conservative). This preserves all descendant frames.
  const py=Math.max(ys[rows],Math.min(ys[0],d.pivot.y));
  for(let r=0;r<rows;r++)if(py<=ys[r]&&py>=ys[r+1]){locked.add(r);locked.add(r+1);}
 }
 if(!Number.isInteger(where.row)||!Number.isInteger(where.col)||where.row<0||where.row>=rows||where.col<0||where.col>=cols)return undefined;
 const editable=[where.row,where.row+1].filter(r=>r>0&&r<rows&&!locked.has(r));
 if(!editable.length)return undefined;
 const policy=reviewFoldPolicy(model);
 if(checkFolds(model,{poses:[{name:"neutral",values:{}}],...policy}).offenders.length)return undefined;
 const hit=checkFolds(model,{poses:[{name:"body cell evidence",values:finding.pose}],...policy}).offenders.find(d=>d.target.kind==="deformer"&&d.target.id===body.id);
 const replay=hit?.worst?.where;
 if(!replay||!("row" in replay)||replay.row!==where.row||replay.col!==where.col)return undefined;
 const edits=new Map<string,Set<number>>();
 for(const w of warps){
  if(w.parameter==="SbrBodyBalance")continue;
  const p=params.get(w.parameter)!,value=finding.pose[w.parameter]??p.default;
  if(value===p.default||value<p.min||value>p.max)continue;
  const indices=contributingGridStops(w.keyforms.map(f=>f.value),value).filter(i=>w.keyforms[i].value!==0);
  if(indices.length)edits.set(w.parameter,new Set(indices));
 }
 if(!edits.size)return undefined;
 const ids=children.map(p=>p.id),rest=landParts(model,{},ids);
 // Prefer a single active field, then the measured combined fields.
 const groups=[...edits.keys()].map(id=>new Set([id]));
 if(edits.size>1)groups.push(new Set(edits.keys()));
 for(const strength of [.75,.5,.25])for(const group of groups){
  let changed=false;
  const next={...body,warps:warps.map(w=>!group.has(w.parameter)?w:{...w,keyforms:w.keyforms.map((f,i)=>{
   if(!edits.get(w.parameter)?.has(i))return f;
   const offsets=f.offsets.slice();
   for(const r of editable){
    const t=(ys[r-1]-ys[r])/(ys[r-1]-ys[r+1]);
    for(let c=0;c<stride*2;c++){
     const k=r*stride*2+c,upper=f.offsets[k-stride*2],lower=f.offsets[k+stride*2];
     const v=f.offsets[k]*strength+(upper+(lower-upper)*t)*(1-strength);
     if(v!==f.offsets[k]){offsets[k]=v;changed=true;}
    }
   }
   return {...f,offsets};
  })})};
  if(!changed)continue;
  const candidate={...model,deformers:model.deformers!.map(d=>d.id===body.id?next:d)};
  const local=checkFolds(candidate,{poses:[{name:"body repair evidence",values:finding.pose}],...reviewFoldPolicy(candidate)});
  if(local.offenders.some(d=>!deferred||!deferred.details.some(v=>v.target.kind===d.target.kind&&v.target.id===d.target.id)))continue;
  const neutral=landParts(candidate,{},ids);
  if(ids.some(id=>{const a=rest.get(id),b=neutral.get(id);return !a||!b||a.length!==b.length||a.some((v,i)=>!Number.isFinite(b[i])||v!==b[i]);}))continue;
  if(!bodyWarpHasFoldMargin(next))continue;
  status("Checking body transition rows "+editable.join(", ")+" · "+Math.round(strength*100)+"% original field retained");
  const checked=await reviewRigQuality(candidate,status);
  if(deferred?sameRigFindings(checked,deferred):!checked.issues.length)return {candidate,ids:[body.id],retained:{[body.id]:strength},review:checked,rows:editable,channels:[...group]};
  // Avoid a combinatorial number of complete model sweeps: another
  // channel at this strength is not proven by the measured pose alone.
  break;
 }
 return undefined;
}

export async function repairGeneratedRig(model:IkiModel,review:RigReview,generatedSway:ReadonlySet<string>,generatedFace:ReadonlySet<string>,status:RigStatus,onReject:(reason:GeneratedRigReject)=>void=()=>{}){
 const reject=(reason:GeneratedRigReject)=>{onReject(reason);return undefined;};
 if(!review.issues.length||review.issues.length!==review.details.length)return reject("incomplete_evidence");
 const swayIndices:number[]=[],faceIndices:number[]=[];
 for(const [i,d] of review.details.entries()){
  if(d.target.kind!=="part"||!("triangle" in d.where))return reject("unsupported_target");
  const id=d.target.id,inSway=generatedSway.has(id),inFace=generatedFace.has(id);
  if(inSway===inFace)return reject("unsupported_owner");
  (inSway?swayIndices:faceIndices).push(i);
 }
 if(checkFolds(model,{poses:[{name:"neutral",values:{}}],...reviewFoldPolicy(model)}).offenders.length)return reject("neutral_defect");
 const subset=(indices:number[]):RigReview=>({...review,issues:indices.map(i=>review.issues[i]),details:indices.map(i=>review.details[i])});
 const sway=swayIndices.length?await repairGeneratedSwayCandidate(model,subset(swayIndices),generatedSway,status,faceIndices.map(i=>review.issues[i])):undefined;
 if(swayIndices.length&&!sway)return reject("sway_unresolved");
 const intermediate=sway?.candidate??model;
 // The intermediate full sweep supplies actual current evidence, not a
 // stale subset from before secondary motion was changed.
 const facialReview=sway?.review??review;
 const face=faceIndices.length?await repairGeneratedFace(intermediate,facialReview,generatedFace,status):undefined;
 if(faceIndices.length&&!face)return reject("face_unresolved");
 const candidate=face?.candidate??intermediate,checked=face?.review??sway?.review;
 if(!checked||checked.issues.length)return reject("final_unresolved");
 return {candidate,ids:[...new Set([...(sway?.ids??[]),...(face?.ids??[])])],sway,face,review:checked};
}

/** Compose existing repair families on one unpublished draft. Each
 * grid stage may defer only unchanged findings outside its direct
 * ownership. Reuse its actual complete review as the next evidence.
 * No repeated repair cycles or partial publication. */
export async function repairGeneratedCombined(model:IkiModel,review:RigReview,grids:ReadonlySet<string>,sway:ReadonlySet<string>,face:ReadonlySet<string>,status:RigStatus,onReject:(reason:GeneratedRigReject)=>void=()=>{}){
 const reject=(reason:GeneratedRigReject)=>{onReject(reason);return undefined;};
 if(!review.issues.length||review.issues.length!==review.details.length)return reject("incomplete_evidence");
 if(checkFolds(model,{poses:[{name:"neutral",values:{}}],...reviewFoldPolicy(model)}).offenders.length)return reject("neutral_defect");
 let candidate=model,current=review;
 const gridIds:string[]=[],retained:Record<string,number>={};
 for(const family of ["body","feature"] as const){
  const targets=new Set(current.details.filter(d=>d.target.kind==="deformer"&&(family==="body"?d.target.id==="bodyWarp":d.target.id!=="bodyWarp")).map(d=>d.target.id));
  if(!targets.size)continue;
  if([...targets].some(id=>!grids.has(id)))return reject("unsupported_owner");
  const children=new Set(candidate.parts.filter(p=>p.deformer&&targets.has(p.deformer)).map(p=>p.id));
  const belongs=(d:RigReview["details"][number])=>d.target.kind==="deformer"?targets.has(d.target.id):children.has(d.target.id);
  const active=splitRigReview(current,belongs),deferred=splitRigReview(current,d=>!belongs(d));
  const result=family==="body"?await repairBodyGridCandidate(candidate,active,grids,status,deferred):
   await repairFeatureGridCandidate(candidate,active,grids,status,deferred);
  if(!result)return reject("final_unresolved");
  candidate=result.candidate;current=result.review;gridIds.push(...result.ids);Object.assign(retained,result.retained);
 }
 const parts=current.issues.length?await repairGeneratedRig(candidate,current,sway,face,status,onReject):undefined;
 if(current.issues.length&&!parts)return undefined;
 if(parts){candidate=parts.candidate;current=parts.review;}
 if(current.issues.length||current.details.length)return reject("final_unresolved");
 return {candidate,gridIds,retained,ids:parts?.ids??[],sway:parts?.sway,face:parts?.face,review:current};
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
export type MotionTransferJob={source:string;target:string;parameter:string;mode:"seam"|"surface";links:SeamMotionLink[];strength:number;replace:boolean};
export function seamLandingGap(a:ArrayLike<number>,b:ArrayLike<number>,link:SeamMotionLink){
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
  const ids=[p.id,source.id],landCandidate=prepareLandParts(candidate,ids),a=landParts(m,{},ids),b=landCandidate({});
  for(const id of ids){const old=a.get(id),now=b.get(id);if(!old||!now||old.length!==now.length||old.some((v,i)=>!Number.isFinite(now[i])||Math.abs(v-now[i])>.002))throw Error("Transfer changes neutral landing");}
  const poses=new Map<string,Record<string,number>>();
  const add=(values:Record<string,number>)=>{const key=JSON.stringify(Object.entries(values).sort());if(!poses.has(key)){if(poses.size>=512)throw Error("Transfer pose budget");poses.set(key,values);}};
  add({});for(const part of [p,source])for(const values of meshPointPoses(m,part.id))add(values);
  const frames=next.find(w=>w.parameter===driver.id)!.keyforms;
  const values=frames.flatMap((f,i)=>i?[(frames[i-1].value+f.value)/2,f.value]:[f.value]);
  for(const v of values){
   const pose={[driver.id]:v};add(pose);
   if(job.mode==="seam"&&job.strength===1&&job.links.some(l=>l.weight===1)){
    const landed=landCandidate(pose),sv=landed.get(source.id),tv=landed.get(p.id);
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
   const landed=landCandidate(pose),sv=landed.get(source.id),tv=landed.get(p.id);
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
  // For the common yaw/pitch pair also examine intermediate mixed
  // motion. Isolated midpoints cannot reveal the sum of two small gaps.
  const samples=(p:typeof x)=>drivers.length===2
   ?[...new Set([p.min,(p.min+p.default)/2,(p.max+p.default)/2,p.max])]
   :[p.min,p.max];
  for(const u of samples(x))for(const v of samples(y))add({[x.id]:u,[y.id]:v});
 }
 const poses=[...unique.values()];
 let worst=0,rest=0,worstPose:Record<string,number>={};
 const landPair=prepareLandParts(m,[sourceId,targetId]);
 for(const [i,pose] of poses.entries()){
  const land=landPair(pose),s=land.get(sourceId),t=land.get(targetId);
  if(!s||!t)throw Error("Seam landing unavailable");
  for(const l of links){const gap=seamLandingGap(s,t,l);if(!Number.isFinite(gap))throw Error("Nonfinite seam gap");if(i===0)rest=Math.max(rest,gap);if(gap>worst){worst=gap;worstPose=pose;}}
 }
 return {links:links.length,poses:poses.length,rest,worst,worstPose};
}
// The same candidate planner serves manual edits and automatic seam repair.
// No writes until the complete candidate passes all existing gates.
export function planTransferBatch(m:IkiModel,jobs:MotionTransferJob[]){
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
   const landPair=prepareLandParts(candidate,[job.source,job.target]);
   for(const {values} of poses){
    const landed=landPair(values),a=landed.get(job.source),b=landed.get(job.target);
    if(!a||!b||job.links.some(l=>l.weight===1&&seamLandingGap(a,b,l)>.06))throw Error("Combined seam landing differs");
   }
  }
  return {candidate,targets};
}
/** Read-only repair proposal for exact matching mesh siblings.
 * Refuse ambiguous correspondence, neutral drift, already closed seams,
 * and any candidate that fails the original transfer and fold gates. */
function planMatchingSeamRepair(m:IkiModel,sourceId:string,targetId:string,parameters:string[],selected?:SeamMotionLink[]){
 const source=m.parts.find(p=>p.id===sourceId),target=m.parts.find(p=>p.id===targetId);
 if(!source||!target)throw Error("Select source and target");
 const links=selected??suggestInterpolatedSeamLinks(source,target,motionTransferFrames(m,source,target));
 const before=reviewSeamMotion(m,sourceId,targetId,parameters,links);
 if(before.rest>.06)throw Error("Seam must already meet at rest");
 if(before.worst<=.06)throw Error("Matching seam already within tolerance");
 const channels=[...new Set(parameters)];
 const makeJob=(parameter:string):MotionTransferJob=>({source:sourceId,target:targetId,parameter,mode:"seam",links,strength:1,replace:true});
 const jobs=channels.filter(parameter=>reviewSeamMotion(m,sourceId,targetId,[parameter],links).worst>.06).map(makeJob);
 const trials:MotionTransferJob[][]=jobs.length?[jobs]:[];
 // Two small discrepancies can sum to a real seam defect. Try the
 // least changed channels first, only when the measured worst pose
 // actually involves both drivers. Retain the existing transfer gates.
 const mixed=channels.length===2&&channels.every(id=>{
  const p=m.parameters.find(p=>p.id===id);
  return p&&before.worstPose[id]!==undefined&&before.worstPose[id]!==p.default;
 });
 if(mixed&&jobs.length<2){
  if(!jobs.length)for(const id of channels)trials.push([makeJob(id)]);
  trials.push(channels.map(makeJob));
 }
 if(!trials.length)throw Error("Combined-only seam gap needs manual review");
 for(const trial of trials){
  try{
   const {candidate}=planTransferBatch(m,trial);
   const after=reviewSeamMotion(candidate,sourceId,targetId,parameters,links);
   if(after.rest>before.rest+.002||after.worst>.06||before.worst-after.worst<=.01)continue;
   return {candidate,before,after,jobs:trial,interpolated:links.filter(l=>l.sourceEnd!==undefined).length};
  }catch{
   // Never install an incomplete transfer. A bounded alternative is
   // evaluated from the original model, not a partly edited draft.
  }
 }
 throw Error("No safe measurable seam repair");
}
export function previewSeamRepair(m:IkiModel,sourceId:string,targetId:string,parameters:string[]){
 const {candidate:_,...proposal}=planMatchingSeamRepair(m,sourceId,targetId,parameters);
 return proposal;
}
/** Source-supported matching boundary repair, only for generated flexible
 * head attachments. The measured solid-alpha row limits which exact seam
 * vertices can change; no inferred correspondence for detached layers. */
export type GeneratedSeamContact={source:string;target:string;root:number;x:number;y:number;minX:number;maxX:number};
export async function repairGeneratedSeams(model:IkiModel,contacts:readonly GeneratedSeamContact[],status:(s:string)=>void){
 let candidate=model;
 const repaired:{source:string;target:string;before:number;after:number;links:number;channels:string[]}[]=[];
 let examined=0,skipped=0;
 const targets=new Set<string>(),sources=new Set(contacts.map(c=>c.source));
 // A bounded draft-only pass, never a retry loop or runtime process.
 for(const contact of contacts){
  if(examined>=8)break;
  examined++;
  const {source:sourceId,target:targetId,root,x,y,minX,maxX}=contact;
  const source=candidate.parts.find(p=>p.id===sourceId),target=candidate.parts.find(p=>p.id===targetId);
  if(!source?.mesh||!target?.mesh||targets.has(targetId)||sources.has(targetId)||!["hair_front","hair_back","face"].includes(sourceId)||
     !isFlexibleAccessory(targetId)||targetId.startsWith("extra_body_")||source.deformer!==target.deformer||
     ![root,x,y,minX,maxX].every(Number.isFinite)||root<.125||root>.375||minX>=maxX||x<minX||x>maxX){skipped++;continue;}
  // Only the observed row and root band, not free tips or an entire
  // overlapping accessory. Existing planner validates the full seam.
  if(Math.abs(target.transform.y-y)>target.height/2+1){skipped++;continue;}
  const channels=[P.AngleX,P.AngleY].filter(id=>source.warps?.some(w=>w.parameter===id));
  if(!channels.length){skipped++;continue;}
  try{
   const links=suggestInterpolatedSeamLinks(source,target).filter(link=>{
    const i=link.target*2,vx=target.mesh!.vertices[i],vy=target.mesh!.vertices[i+1];
    const px=target.transform.x+vx*target.width,py=target.transform.y+vy*target.height;
    return px>=minX-.025&&px<=maxX+.025&&Math.abs(py-y)<=1&&swayProgress(targetId,vy,root)<=1e-8;
   });
   if(links.length<2){skipped++;continue;}
   const result=planMatchingSeamRepair(candidate,sourceId,targetId,channels,links);
   candidate=result.candidate;targets.add(targetId);
   repaired.push({source:sourceId,target:targetId,before:result.before.worst,after:result.after.worst,links:links.length,channels:result.jobs.map(j=>j.parameter)});
  }catch{skipped++;}
 }
 if(!repaired.length)return {candidate:model,repaired,examined,skipped,complete:examined===contacts.length};
 // Review all original parts and poses, not just the repaired boundary.
 const checked=await reviewRigQuality(candidate,status);
 if(checked.issues.length)return {candidate:model,repaired:[],examined,skipped:skipped+repaired.length,complete:examined===contacts.length};
 return {candidate,repaired,examined,skipped,complete:examined===contacts.length,review:checked};
}

type MeshBounds={minX:number;minY:number;maxX:number;maxY:number};
function landedBounds(v:Float32Array):MeshBounds{
  let minX=Infinity,minY=Infinity,maxX=-Infinity,maxY=-Infinity;
  for(let i=0;i<v.length;i+=2){minX=Math.min(minX,v[i]);maxX=Math.max(maxX,v[i]);minY=Math.min(minY,v[i+1]);maxY=Math.max(maxY,v[i+1]);}
  return {minX,minY,maxX,maxY};
}
function boundsOverlap(a:MeshBounds,b:MeshBounds){
  return Math.min(a.maxX,b.maxX)-Math.max(a.minX,b.minX)>.01&&Math.min(a.maxY,b.maxY)-Math.max(a.minY,b.minY)>.01;
}
type Triangle=readonly [number,number,number,number,number,number];
function landedTriangle(v:Float32Array,indices:readonly number[],i:number):Triangle{
  const a=indices[i]*2,b=indices[i+1]*2,c=indices[i+2]*2;
  return [v[a],v[a+1],v[b],v[b+1],v[c],v[c+1]];
}
// Strict positive interior overlap via separating axes. Touching edges
// and degenerate triangles are not crossing evidence.
function triangleArea(t:Triangle){
  return Math.abs((t[2]-t[0])*(t[5]-t[1])-(t[3]-t[1])*(t[4]-t[0]));
}
export function trianglesCross(a:Triangle,b:Triangle){
  if(!(triangleArea(a)>.0001&&triangleArea(b)>.0001))return false;
  // Same normalized separating axes and strict overlap threshold; avoid
  // creating projection arrays and spread arguments for every tested axis.
  for(let side=0;side<2;side++)for(let i=0;i<6;i+=2){
    const t=side===0?a:b;
    const j=(i+2)%6,dx=t[j]-t[i],dy=t[j+1]-t[i+1],length=Math.hypot(dx,dy);
    if(length<.000001)return false;
    const nx=-dy/length,ny=dx/length;
    const a0=a[0]*nx+a[1]*ny,a1=a[2]*nx+a[3]*ny,a2=a[4]*nx+a[5]*ny;
    const b0=b[0]*nx+b[1]*ny,b1=b[2]*nx+b[3]*ny,b2=b[4]*nx+b[5]*ny;
    if(Math.min(Math.max(a0,a1,a2),Math.max(b0,b1,b2))-Math.max(Math.min(a0,a1,a2),Math.min(b0,b1,b2))<=.01)return false;
  }
  return true;
}
/** Conservative generated bilateral painter order. Iki's existing turn
 * convention (auto-rig/solve.ts farStops, fields.ts sideOf) makes the
 * +x side far at positive yaw, the -x side far at negative yaw.
 * This is a semantic near-over-far policy for adjacent matching pairs,
 * not a general depth solver. A mesh overlap alone cannot choose depth.
 */
export function planGeneratedDrawOrder(model:IkiModel,generated:ReadonlySet<string>){
 const driver=model.parameters.find(p=>p.id===P.AngleX);
 const face=model.parts.find(p=>p.id==="face");
 const updates:{id:string;track:NonNullable<IkiPart["orderTrack"]>}[]=[];
 if(!driver||driver.default!==0||driver.min>=0||driver.max<=0||!face?.mesh||
    model.parts.some(p=>p.orderTrack)||model.physics?.some(r=>r.output.parameter===driver.id)||
    model.physicsChains?.some(c=>c.segments.some(s=>s.output.parameter===driver.id)))return updates;
 const ordered=[...model.parts].sort((a,b)=>a.order-b.order);
 const protectedPart=(p:IkiPart)=>!!p.clip||!!p.occlusion||(p.blendMode!==undefined&&p.blendMode!=="normal")||model.parts.some(q=>q.clip?.masks.includes(p.id)||q.occlusion?.by.includes(p.id));
 const eligible=(p:IkiPart)=>generated.has(p.id)&&!!p.mesh&&p.deformer===face.deformer&&!protectedPart(p)&&
   (/^hair_side_[LR]$/.test(p.id)||(/^(extra_ear_|extra_head_)/.test(p.id)&&animalSwayKind(p.id)==="ear"&&/_[LR]$/.test(p.id)));
 const rest=landParts(model,{},["face",...ordered.filter(eligible).map(p=>p.id)]);
 const faceBounds=landedBounds(rest.get("face")!),axis=(faceBounds.minX+faceBounds.maxX)/2;
 let checks=0;
 for(let n=0;n+1<ordered.length;n++){
  const a=ordered[n],b=ordered[n+1];
  if(!eligible(a)||!eligible(b)||a.id.slice(0,-2)!==b.id.slice(0,-2)||a.id.slice(-2)===b.id.slice(-2)||a.order>=b.order||
     ordered[n-1]?.order===a.order||ordered[n+2]?.order===b.order)continue;
  const av=rest.get(a.id)!,bv=rest.get(b.id)!,ab=landedBounds(av),bb=landedBounds(bv);
  const ax=(ab.minX+ab.maxX)/2-axis,bx=(bb.minX+bb.maxX)/2-axis;
  // Opposite measured sides, no rest overlap. L/R labels alone are not
  // trusted to determine the projected side.
  if(ax*bx>=0||Math.abs(ax)<.01||Math.abs(bx)<.01||boundsOverlap(ab,bb))continue;
  const end=bx>0?driver.max:driver.min,landPair=prepareLandParts(model,[a.id,b.id]);
  const switchEnd=end/8;
  // Include authored yaw stops of the pair and its shared ancestor
  // deformers, including either axis of existing 2D grids. An overlap
  // can appear and disappear between neutral and the endpoint.
  const stops=new Set<number>([0,switchEnd,end]);
  const collect=(node:Pick<IkiPart,"warps"|"warp2d">)=>{
   for(const w of node.warps??[])if(w.parameter===driver.id)for(const f of w.keyforms)stops.add(f.value);
   const grid=node.warp2d;
   if(grid?.parameter===driver.id)for(const v of grid.valuesX)stops.add(v);
   if(grid?.parameterY===driver.id)for(const v of grid.valuesY)stops.add(v);
  };
  collect(a);collect(b);
  let parent=a.deformer;
  const visited=new Set<string>();
  while(parent&&!visited.has(parent)){
   visited.add(parent);
   const node=model.deformers?.find(d=>d.id===parent);
   if(!node)break;
   if(node.kind==="warp")collect(node);
   parent=node.parent;
  }
  // Normalize by signed endpoint so both yaw directions use the same
  // sequence. Bound work without dropping authored stops silently.
  const fractions=[...stops].map(v=>v/end).filter(v=>Number.isFinite(v)&&v>=0&&v<=1).sort((x,y)=>x-y);
  if(fractions.length>64)continue;
  const samples=new Set<number>(fractions);
  for(let i=1;i<fractions.length;i++)samples.add((fractions[i-1]+fractions[i])/2);
  for(let i=0;i<=8;i++)samples.add(i/8);
  for(let i=0;i<=4;i++)samples.add(i/32);
  // The early interval must be clear even at off-grid authored keys.
  // Never switch the painter order while the sampled bounds overlap.
  if([...samples].filter(v=>v<=1/8).some(v=>{
   const pose=landPair({[driver.id]:end*v});
   return boundsOverlap(landedBounds(pose.get(a.id)!),landedBounds(pose.get(b.id)!));
  }))continue;
  let overlap=false;
  const ai=a.mesh!.indices,bi=b.mesh!.indices;
  search:for(const v of [...samples].filter(v=>v>1/8).sort((a,b)=>b-a)){
   const landed=landPair({[driver.id]:end*v}),x=landed.get(a.id)!,y=landed.get(b.id)!;
   if(!boundsOverlap(landedBounds(x),landedBounds(y)))continue;
   for(let i=0;i<ai.length;i+=3){
    const t=landedTriangle(x,ai,i);
    for(let j=0;j<bi.length;j+=3){
     if(++checks>100000)return updates;
     if(trianglesCross(t,landedTriangle(y,bi,j))){overlap=true;break search;}
    }
   }
  }
  if(!overlap)continue;
  const gap=b.order-a.order;
  if(!Number.isFinite(gap)||gap>32768)continue;
  const track=(offset:number)=>({parameter:driver.id,stops:[{value:driver.min,offset:end<0?offset:0},{value:switchEnd,offset},{value:0,offset:0},{value:driver.max,offset:end>0?offset:0}].sort((p,q)=>p.value-q.value)});
  // Both effective orders stay within their original adjacent interval;
  // no unrelated layer or mask is moved. At neutral, offsets are zero.
  updates.push({id:a.id,track:track(gap)},{id:b.id,track:track(-gap)});
  n++;
 }
 return updates;
}

/** Diagnostic only: explicit bilateral garment panels separated at rest,
 * tested using landed mesh triangles and existing secondary-motion poses.
 * Mesh overlap is not proof of visible pixel collision or wrong draw order. */
export async function reviewGarmentCrossings(model:IkiModel,status:(s:string)=>void){
  const byId=new Map(model.parts.map(p=>[p.id,p]));
  const possible=model.parts.flatMap(p=>{
    if(!p.mesh||!garmentSwayRole(p.id)||!p.id.endsWith("_L"))return [];
    const right=byId.get(p.id.slice(0,-2)+"_R");
    return right?.mesh&&garmentSwayRole(right.id)?[{left:p,right}]:[];
  });
  const findings:{left:string;right:string;pose:Record<string,number>;triangles:[number,number]}[]=[];
  if(!possible.length)return {findings,complete:true,pairs:0,checks:0};
  const allIds=[...new Set(possible.flatMap(p=>[p.left.id,p.right.id]))];
  const rest=landParts(model,{},allIds);
  // Exclude all rest AABB overlaps conservatively; those may be intentional.
  const pairs=possible.filter(p=>!boundsOverlap(landedBounds(rest.get(p.left.id)!),landedBounds(rest.get(p.right.id)!)));
  if(!pairs.length)return {findings,complete:true,pairs:0,checks:0};
  const ids=[...new Set(pairs.flatMap(p=>[p.left.id,p.right.id]))];
  const seen=new Set<string>();
  let checks=0;
  const poses=secondaryMotionPoses(model);
  // Keep prepared geometry only within an existing synchronous eight-pose
  // slice. Rebuild after yielding: no scratch survives an async boundary.
  let land:ReturnType<typeof prepareLandParts>|undefined;
  for(let n=0;n<poses.length;n++){
    if(seen.size===pairs.length)break;
    land??=prepareLandParts(model,ids);
    const pose=poses[n],landed=land(pose);
    for(const {left,right} of pairs){
      if(seen.has(left.id))continue;
      const a=landed.get(left.id)!,b=landed.get(right.id)!;
      if(!boundsOverlap(landedBounds(a),landedBounds(b)))continue;
      const ai=left.mesh!.indices,bi=right.mesh!.indices;
      search:for(let i=0;i<ai.length;i+=3){
        const at=landedTriangle(a,ai,i);
        for(let j=0;j<bi.length;j+=3){
          if(checks>=100000)return {findings,complete:false,pairs:pairs.length,checks};
          checks++;
          if(!trianglesCross(at,landedTriangle(b,bi,j)))continue;
          findings.push({left:left.id,right:right.id,pose:{...pose},triangles:[i/3,j/3]});
          seen.add(left.id);break search;
        }
      }
    }
    if(n%8===7){land=undefined;status("Checking garment crossings "+(n+1)+"/"+poses.length);await new Promise<void>(resolve=>setTimeout(resolve,0));}
  }
  return {findings,complete:true,pairs:pairs.length,checks};
}

// Explicit dangling-piece roles only: an ear, hat, pin or fitted garment is
// not automatically a flexible object. Keep the original attachment and rest
// art. Reuse Iki's spring and 1D mesh keyforms, not a second physics engine.
// Distinct presets, not another solver. Pitch remains independent.
export function garmentMotionProfile(role:string){
 if(!garmentSwayRole(role))return undefined;
 if(/^extra_body_cape_panel(?:_[LR])?$/.test(role))return {curve:2.6,bias:.12,roll:.55,yaw:.45,stiffness:26,damping:5.5,pitchStiffness:32,pitchDamping:6};
 if(/^extra_body_coat_tail(?:_[LR])?$/.test(role))return {curve:2.4,bias:.10,roll:.60,yaw:.40,stiffness:32,damping:6,pitchStiffness:38,pitchDamping:6.5};
 if(/^extra_body_cloth_flap(?:_[LR])?$/.test(role))return {curve:1.8,bias:.08,roll:.75,yaw:.25,stiffness:52,damping:8,pitchStiffness:58,pitchDamping:8.5};
 return {curve:2,bias:.08,roll:.70,yaw:.30,stiffness:38,damping:7,pitchStiffness:46,pitchDamping:7.5};
}
// Shared preset math for generation and explicit local re-authoring.
// Root is a fixed band measured from the original top (normalized y=.5).
export function supplementalSwayFrames(part:IkiPart,root=0,strength=1){
  if(!part.mesh||!Number.isFinite(root)||root<0||root>.8||!Number.isFinite(strength)||strength<0||strength>1)throw Error("Invalid sway anchor or strength");
  const animal=animalSwayKind(part.id);
  const profile=garmentMotionProfile(part.id),garment=!!profile;
  const extent=Math.min(animal==="tail"?.16:garment?.05:.08,part.height*(animal==="tail"?.12:garment?.045:.07)/part.width)*strength;
  const mesh=part.mesh;
  return [-1,0,1].map(value=>({value,offsets:mesh.vertices.map((_,i)=>{
    if(i%2!==0||value===0)return 0;
    const t=swayProgress(part.id,mesh.vertices[i+1],root);
    if(t===0)return 0;
    if(!profile)return value*extent*t*t;
    const x=Math.max(-.5,Math.min(.5,mesh.vertices[i]));
    const side=part.id.endsWith("_L")?-1:part.id.endsWith("_R")?1:0;
    const edge=side===0?Math.abs(x)*2:.5+side*x;
    return value*extent*Math.pow(t,profile.curve)*(1-profile.bias*edge*t);
  })}));
}
// A direct body-grid child may sway only when its complete generated
// footprint stays inside the rest lattice. This prevents grid-edge clamping.
// The subsequent multi-pose fold review checks the nonlinear landing.
export function supplementalSwayHasRoom(model:IkiModel,part:IkiPart,frames:ReturnType<typeof supplementalSwayFrames>){
  const parent=model.deformers?.find(d=>d.id===part.deformer);
  if(!parent||parent.kind!=="warp")return true;
  if(parent.id!=="bodyWarp"||!part.id.startsWith("extra_body_")||!part.mesh||part.bindings?.length||part.warp2d)return false;
  const tr=part.transform;
  if((tr.rotation??0)!==0||(tr.scaleX??1)!==1||(tr.scaleY??1)!==1)return false;
  const pitchId="SbrClothPitch_"+part.id;
  const pitch=part.warps?.filter(w=>w.parameter===pitchId)??[];
  if(part.warps?.some(w=>w.parameter!=="SbrSway_"+part.id&&w.parameter!==pitchId)||pitch.length>1)return false;
  if(pitch.length){
    const p=model.parameters?.find(p=>p.id===pitchId),keys=pitch[0].keyforms;
    if(!garmentSwayRole(part.id)||p?.min!==-1||p.max!==1||p.default!==0||
      keys.length!==3||keys.some((f,j)=>f.value!==j-1||f.offsets.length!==part.mesh!.vertices.length||f.offsets.some((v,i)=>!Number.isFinite(v)||(i%2===0||j===1)&&v!==0)))return false;
    if(frames.some(f=>f.offsets.length!==part.mesh!.vertices.length||f.offsets.some((v,i)=>!Number.isFinite(v)||i%2===1&&v!==0)))return false;
    // Re-author only horizontal sway, but validate the existing vertical
    // channel at every combined corner before accepting the new offsets.
    frames=frames.flatMap(a=>keys.map(b=>({value:a.value,offsets:a.offsets.map((v,i)=>v+b.offsets[i])})));
  }
  const {points,cols,rows}=parent.grid;
  const minX=points[0],maxX=points[cols*2],maxY=points[1],minY=points[rows*(cols+1)*2+1];
  const vertices=part.mesh.vertices;
  return frames.every(f=>vertices.every((v,i)=>{
    const p=i%2===0?tr.x+(v+f.offsets[i])*part.width:tr.y+(v+f.offsets[i])*part.height;
    return Number.isFinite(p)&&(i%2===0?p>=minX+.01&&p<=maxX-.01:p>=minY+.01&&p<=maxY-.01);
  }));
}
// Fit the existing sway keyforms to actual available lattice space. Keep
// the root and rest art unchanged; never extrapolate or clamp vertices.
// A smaller valid motion is preferable to silently discarding cloth motion.
export function fitSupplementalSway(model:IkiModel,part:IkiPart,root=0){
  const full=supplementalSwayFrames(part,root);
  if(supplementalSwayHasRoom(model,part,full))return full;
  const neutral=supplementalSwayFrames(part,root,0);
  if(!supplementalSwayHasRoom(model,part,neutral))return undefined;
  let lo=0,hi=1,best=neutral;
  for(let i=0;i<10;i++){
    const mid=(lo+hi)/2,frames=supplementalSwayFrames(part,root,mid);
    if(supplementalSwayHasRoom(model,part,frames)){lo=mid;best=frames;}
    else hi=mid;
  }
  return lo>0&&best.some(f=>f.offsets.some(v=>v!==0))?best:undefined;
}
// A separate vertical hem response to body pitch. Its displacement
// grows quadratically below the same root band as horizontal sway.
// Check all nine combined corners against the original lattice. The
// vertical gradient is bounded by 2*extent/(1-root), below .12 here.
export function fitGarmentPitch(model:IkiModel,part:IkiPart,root:number,sway:ReturnType<typeof supplementalSwayFrames>){
  if(!garmentSwayRole(part.id)||!part.mesh||part.warps?.some(w=>w.parameter==="SbrClothPitch_"+part.id)||!Number.isFinite(root)||root<.25||root>.375)return undefined;
  const extent=Math.min(.025,part.width*.04/part.height);
  const frames=(strength:number)=>[-1,0,1].map(value=>({value,offsets:part.mesh!.vertices.map((_,i)=>{
    if(i%2===0||value===0)return 0;
    const t=swayProgress(part.id,part.mesh!.vertices[i],root);
    return t===0?0:value*extent*strength*t*t;
  })}));
  const fits=(pitch:ReturnType<typeof frames>)=>supplementalSwayHasRoom(model,part,sway.flatMap(a=>pitch.map(b=>({value:a.value,offsets:a.offsets.map((v,i)=>v+b.offsets[i])}))));
  for(const strength of [1,.75,.5,.25]){
    const pitch=frames(strength);
    if(pitch.some(f=>f.offsets.some(v=>v!==0))&&fits(pitch))return pitch;
  }
  return undefined;
}
// Authoring-time adaptation, not a new simulation. The free span is
// dimensionless so resizing all source art does not change the response.
// Keep the role's damping ratio and bounded frequency; never guess material.
export function adaptiveAccessorySpring(part:Pick<IkiPart,"width"|"height">,canvasHeight:number,root:number,stiffness:number,damping:number){
  if(![part.width,part.height,canvasHeight,root,stiffness,damping].every(Number.isFinite)||part.width<=0||part.height<=0||canvasHeight<=0||root<0||root>.8||stiffness<=0||damping<=0)throw Error("Invalid adaptive spring geometry");
  const freeSpan=part.height*(1-root)/canvasHeight;
  const slenderness=part.height*(1-root)/part.width;
  const factor=Math.max(.8,Math.min(1.25,Math.sqrt(.12/Math.max(.01,freeSpan))*Math.pow(Math.max(.5,Math.min(2,1/slenderness)),.12)));
  return {stiffness:stiffness*factor,damping:damping*Math.sqrt(factor)};
}
// These are role-specific authoring defaults, not measured materials.
// The existing geometry-sensitive spring applies the same bounded free
// span adjustment to each preset. No change to the existing mesh motion.
export function accessoryMotionProfile(role:string){
  if(!isFlexibleAccessory(role)||garmentSwayRole(role)||animalSwayKind(role))return undefined;
  if(/^extra_(head|ear|body)_(earring|earrings|earwear)(?:_[LR])?$/.test(role))return {roll:.8,yaw:.2,stiffness:72,damping:8};
  if(/^extra_(head|ear|body)_(hair_tassel|tassel)(?:_[LR])?$/.test(role))return {roll:.6,yaw:.4,stiffness:38,damping:5.5};
  if(/^extra_(head|ear|body)_(scarf|necktie|tie)(?:_[LR])?$/.test(role))return {roll:.65,yaw:.35,stiffness:32,damping:5};
  return {roll:.65,yaw:.35,stiffness:role.startsWith("extra_body_")?32:60,damping:role.startsWith("extra_body_")?5:7};
}
// A head-carried flexible part can respond to torso motion even when
// head tracking is steady or its corresponding head axis is locked.
// Keep the total input weight unchanged and use only active controls.
export function accessoryLagInputs(model:Pick<IkiModel,"parameters">,body:boolean,rollWeight:number,yawWeight:number){
  const active=(id:string)=>model.parameters.some(p=>p.id===id&&p.min<p.max);
  const result:import("@ikijs/format").IkiPhysicsInput[]=[];
  for(const [head,torso,weight] of [[P.AngleZ,P.BodyAngleZ,rollWeight],[P.AngleX,P.BodyAngleX,yawWeight]] as const){
    if(weight===0)continue;
    if(body){
      if(active(torso))result.push({parameter:torso,weight,mode:"lag"});
    }else if(active(head)){
      const share=active(torso) ? .2 : 0;
      result.push({parameter:head,weight:weight*(1-share),mode:"lag"});
      if(share)result.push({parameter:torso,weight:weight*share,mode:"lag"});
    }else if(active(torso))result.push({parameter:torso,weight,mode:"lag"});
  }
  const sum=result.reduce((n,i)=>n+i.weight,0);
  if(sum>0&&Math.abs(sum-1)>1e-12)for(const i of result)i.weight/=sum;
  return result;
}
// Existing generation path: admit actual motion before allocating its
// parameter or changing the part. Locked/absent controls cannot drive it.
export function addSupplementalSway(model:IkiModel,part:IkiPart,root=0){
  if(!isFlexibleAccessory(part.id)||!part.mesh)return;
  const garment=garmentMotionProfile(part.id),animal=animalSwayKind(part.id);
  if(garment){
    const body=model.deformers?.find(d=>d.id==="bodyWarp");
    if(body?.kind!=="warp"||part.deformer!==body.id)return;
  }
  const anchor=garment?Math.max(.25,root):root;
  const body=part.id.startsWith("extra_body_");
  const profile=garment??(animal?{roll:.65,yaw:.35,stiffness:animal==="ear"?75:24,damping:animal==="ear"?8:4.5}:accessoryMotionProfile(part.id));
  if(!profile)return;
  const inputs=accessoryLagInputs(model,body,profile.roll,profile.yaw);
  if(!inputs.length)return;
  const frames=fitSupplementalSway(model,part,anchor);
  if(!frames||!frames.some(f=>f.offsets.some(v=>v!==0)))return;
  if(model.parameters.length>=LIMITS.parameters)throw Error("Supplemental motion parameter budget");
  const parameter="SbrSway_"+part.id;
  const spring={id:"sbrSpring_"+part.id,output:{parameter,scale:garment ? .65 : .75},mass:1,...adaptiveAccessorySpring(part,model.canvas.height,anchor,profile.stiffness,profile.damping)};
  part.warps=[...(part.warps??[]),{parameter,keyforms:frames}];
  model.parameters.push({id:parameter,name:"Sway "+part.id,min:-1,max:1,default:0});
  if(inputs.length===1&&!garment&&!animal)(model.physics??=[]).push({...spring,input:inputs[0]});
  else (model.physics??=[]).push({...spring,inputs});
  if(garment){
    const pitchDriver=model.parameters.find(p=>p.id===P.BodyAngleY&&p.min<p.max);
    const pitch=pitchDriver&&model.parameters.length<LIMITS.parameters?fitGarmentPitch(model,part,anchor,frames):undefined;
    if(pitch){
      const id="SbrClothPitch_"+part.id;
      part.warps.push({parameter:id,keyforms:pitch});
      model.parameters.push({id,name:"Hem pitch "+part.id,min:-1,max:1,default:0});
      model.physics!.push({id:"sbrHem_"+part.id,input:{parameter:P.BodyAngleY,weight:1,mode:"lag"},output:{parameter:id,scale:.65},mass:1,...adaptiveAccessorySpring(part,model.canvas.height,anchor,garment.pitchStiffness,garment.pitchDamping)});
    }
  }
}

/** Verify the compensated proximal edge in the actual engine frame.
 * Reuse this after installation, with bounded contexts drawn from the
 * actual ancestor bindings and grid channels, not guessed joint names. */
export function verifyGeneratedLimbRoot(model:IkiModel,id:string,deformer:string,parameter:string){
 const part=model.parts.find(p=>p.id===id),p=model.parameters.find(p=>p.id===parameter);
 if(!part?.mesh||!p||part.deformer!==deformer)throw Error("Missing generated limb: "+id);
 const warp=part.warps?.find(w=>w.parameter===parameter);
 if(!warp)return 0;
 const stops=warp.keyforms.map(f=>f.value);
 if(stops.length<2)throw Error("Missing limb seam stops: "+id);
 const roots:number[]=[];
 for(let i=0;i<part.mesh.vertices.length;i+=2)if(part.mesh.vertices[i+1]===.5)roots.push(i);
 if(!roots.length)throw Error("Missing limb seam root: "+id);
 const land=prepareLandParts(model,[id]);
 let checked=0;
 const check=(context:Record<string,number>,values:number[],tolerance:number)=>{
  const reference=land(context).get(id)!;
  for(const value of values)if(value!==p.default){
   const pose=land({...context,[parameter]:value}).get(id)!;
   if(roots.some(i=>!Number.isFinite(pose[i])||!Number.isFinite(pose[i+1])||Math.hypot(pose[i]-reference[i],pose[i+1]-reference[i+1])>tolerance))throw Error("Limb seam anchor moved: "+id+" @ "+value);
   checked++;
  }
 };
 check({},stops.flatMap((v,i)=>i?[(stops[i-1]+v)/2,v]:[v]),.05);
 const byId=new Map(model.parameters.map(q=>[q.id,q])),ancestors=new Set<string>();
 const visited=new Set<string>();let parentId=model.deformers?.find(d=>d.id===deformer)?.parent;
 while(parentId&&!visited.has(parentId)){
  visited.add(parentId);
  const parent=model.deformers?.find(d=>d.id===parentId);
  if(!parent)break;
  if(parent.kind==="warp"){
   for(const w of parent.warps??[])if(w.parameter!==parameter)ancestors.add(w.parameter);
   if(parent.warp2d)for(const key of [parent.warp2d.parameter,parent.warp2d.parameterY])if(key!==parameter)ancestors.add(key);
  }else for(const b of parent.bindings??[])if(b.parameter!==parameter)ancestors.add(b.parameter);
  parentId=parent.parent;
 }
 const contexts=new Map<string,Record<string,number>>();
 const add=(pose:Record<string,number>)=>{
  const active=Object.entries(pose).filter(([key,v])=>key!==parameter&&byId.get(key)?.default!==v).sort(([a],[b])=>a.localeCompare(b));
  if(active.length)contexts.set(JSON.stringify(active),Object.fromEntries(active));
 };
 // Keep the existing two roll extrema and ancestor midpoint stress,
 // adding independent torso yaw/pitch, stance and all ancestor warps
 // to the same two mixed contexts, not a Cartesian product.
 const roll=byId.get(P.BodyAngleZ);
 if(roll)for(const v of [roll.min,roll.max])add({[roll.id]:v});
 for(const end of ["min","max"] as const){
  const context:Record<string,number>={};
  for(const key of ancestors){const q=byId.get(key);if(q)context[key]=(q.default+q[end])/2;}
  if(roll)context[roll.id]=(roll.default+roll[end])/2;
  add(context);
 }
 for(const key of [P.BodyAngleX,P.BodyAngleY,"SbrBodyBalance"])if(ancestors.has(key)){
  const q=byId.get(key);
  if(q)for(const v of [q.min,q.max])add({[key]:v});
 }
 const mids=[...new Set([(stops[0]+stops[1])/2,(stops[stops.length-2]+stops[stops.length-1])/2])];
 for(const context of contexts.values())check(context,mids,.1);
 return checked;
}

/** Generated cloth shares the actual body lattice. Verify that its
 * measured pinned band and available grid room survive the final repair. */
export function verifyGeneratedGarmentRoot(model:IkiModel,id:string,root:number){
 const p=model.parts.find(p=>p.id===id),swayId="SbrSway_"+id,pitchId="SbrClothPitch_"+id;
 if(!p?.mesh||!garmentSwayRole(id)||p.deformer!=="bodyWarp"||!Number.isFinite(root)||root<.25||root>=1)throw Error("Invalid generated garment: "+id);
 const sway=p.warps?.find(w=>w.parameter===swayId);
 if(!sway)return 0;
 const pitch=p.warps?.find(w=>w.parameter===pitchId);
 if(!supplementalSwayHasRoom(model,p,sway.keyforms))throw Error("Garment motion exceeds body grid: "+id);
 const roots:number[]=[];
 for(let i=0;i<p.mesh.vertices.length;i+=2)if(swayProgress(id,p.mesh.vertices[i+1],root)<=1e-8)roots.push(i);
 for(const w of [sway,pitch])if(w&&w.keyforms.some(f=>roots.some(i=>f.offsets[i]!==0||f.offsets[i+1]!==0)))throw Error("Garment seam anchor moved: "+id);
 if(!roots.length)return 0;
 const land=prepareLandParts(model,[id]),body=model.deformers?.find(d=>d.id==="bodyWarp");
 const drivers=body?.kind==="warp"?body.warps??[]:[];
 const contexts:Record<string,number>[]=[{}];
 for(const end of ["min","max"] as const){
  const pose:Record<string,number>={};
  for(const w of drivers){const q=model.parameters.find(q=>q.id===w.parameter);if(q)pose[q.id]=q[end];}
  contexts.push(pose);
 }
 let checked=0;
 for(const context of contexts){
  const reference=land(context).get(id)!;
  for(const value of [-1,1])for(const hem of pitch?[-1,1]:[0]){
   const pose=land({...context,[swayId]:value,...(pitch?{[pitchId]:hem}:{})}).get(id)!;
   if(roots.some(i=>!Number.isFinite(pose[i])||!Number.isFinite(pose[i+1])||Math.hypot(pose[i]-reference[i],pose[i+1]-reference[i+1])>.002))throw Error("Garment seam anchor moved: "+id);
   checked++;
  }
 }
 return checked;
}

export type RigImportStage="IKI_LAYER_PREFLIGHT"|"IKI_LAYER_ROLES"|"IKI_LAYER_MEASURE"|"IKI_LAYER_ALIGN"|"IKI_RIG_GENERATE"|"IKI_RIG_ATTACH"|"IKI_ATLAS"|"IKI_RIG_PHYSICS"|"IKI_RIG_VALIDATE"|"IKI_RIG_QUALITY"|"IKI_RIG_COMMIT";
export async function createBoundedDocument(files:File[], status:(s:string)=>void,blobBacked=false,hints?:unknown,stage:(phase:RigImportStage)=>void=()=>{},onUnresolvedQuality?:(doc:EditorDocument)=>void) {
  stage("IKI_LAYER_PREFLIGHT");
  const {width:w,height:h}=await preflightNativePng(files);
  const measured=await measureFiles(files,w,h,status,stage);
  stage("IKI_LAYER_ALIGN");
  const byRole=new Map(measured.layers.map(l=>[l.role,l.bbox]));
  const face=byRole.get("face"),left=byRole.get("eye_L"),right=byRole.get("eye_R");
  if(face&&left&&right) {
    const center=(r:{x:number;w:number})=>r.x+r.w/2;
    if(center(left)<=center(right)) throw Error("Eye sides reversed: character left is screen right");
    for(const eye of [left,right]) if(center(eye)<face.x-face.w*.2 || center(eye)>face.x+face.w*1.2 ||
        eye.y+eye.h/2<face.y-face.h*.2 || eye.y+eye.h/2>face.y+face.h*1.2) throw Error("Eye outside face");
  }
  // A completely disjoint clipped part cannot be rendered at rest. Check
  // only obvious placement failures; partially overlapping/oversized art is
  // intentional in many rigs and must not be resized or rejected here.
  status("Checking source layer alignment…");
  const intersects=(a:{x:number;y:number;w:number;h:number},b:{x:number;y:number;w:number;h:number})=>
    a.x<b.x+b.w&&b.x<a.x+a.w&&a.y<b.y+b.h&&b.y<a.y+a.h;
  for(const side of ["L","R"]){
    const eye=byRole.get("eye_"+side);
    if(!eye)continue; // required-role parser reports missing eyes.
    for(const name of ["iris","pupil","highlight"]){
      const role=name+"_"+side,b=byRole.get(role);
      if(b&&!intersects(b,eye))throw Error("Source alignment: "+role+" does not overlap eye_"+side);
    }
  }
  const inner=byRole.get("mouth_inner");
  if(inner)for(const role of ["mouth_tongue","mouth_teeth"]){
    const b=byRole.get(role);
    if(b&&!intersects(b,inner))throw Error("Source alignment: "+role+" does not overlap mouth_inner");
  }
  if(face)for(const role of ["mouth","mouth_open","mouth_inner","lip_upper","lip_lower"]){
    const b=byRole.get(role);
    // A generous face margin permits stylized mouths and separate jaw art.
    const expanded={x:face.x-face.w*.2,y:face.y-face.h*.2,w:face.w*1.4,h:face.h*1.4};
    if(b&&!intersects(b,expanded))throw Error("Source alignment: "+role+" is outside face");
  }
  // A swapped eye pair may also fail alpha intersection. Report placement
  // first; reject all remaining pixel-level mismatches before rig generation.
  if(measured.alphaAlignmentError)throw Error(measured.alphaAlignmentError);
  // Optional private guided evidence is checked against measured layer alpha.
  const evidence=hints as {format?:unknown;bundle_sha256?:unknown;width?:unknown;height?:unknown;arms?:Record<string,unknown>;hips?:{left_image?:unknown;right_image?:unknown}}|undefined;
  const separateHands=new Set(measured.extras.map(l=>l.role));
  const measuredLayers=measured.layers.map(l=>/^arm_[LR]$/.test(l.role)&&separateHands.has("extra_body_hand_"+l.role.slice(-1))?{...l,suppressWristMotion:true}:l);
  let hinted=measuredLayers;
  if(evidence?.format==="sbr-arm-hints/1"&&typeof evidence.bundle_sha256==="string"&&/^[a-f0-9]{64}$/.test(evidence.bundle_sha256)&&evidence.width===w&&evidence.height===h){
    const point=(v:unknown):[number,number]|undefined=>Array.isArray(v)&&v.length===2&&v.every(Number.isFinite)&&v[0]>=0&&v[0]<w&&v[1]>=0&&v[1]<h?[v[0],v[1]]:undefined;
    hinted=measuredLayers.map(l=>{
      if(l.role==="body"){
        const left=point(evidence.hips?.left_image),right=point(evidence.hips?.right_image);
        return left&&right?{...l,bodyHipHint:{left,right}}:l;
      }
      if(!/^arm_[LR]$/.test(l.role))return l;
      const raw=evidence.arms?.[l.role] as {shoulder?:unknown;elbow?:unknown;wrist?:unknown}|undefined;
      const shoulder=point(raw?.shoulder),elbow=point(raw?.elbow),wrist=point(raw?.wrist);
      return shoulder&&elbow&&wrist?{...l,armJointHint:{shoulder,elbow,wrist}}:l;
    });
  }
  stage("IKI_RIG_GENERATE");
  let model:ReturnType<typeof generateIkiFromLayerSet>;
  try{model=generateIkiFromLayerSet(hinted,{width:w,height:h},measured.turnOptions);}
  catch(error){if(hinted===measuredLayers)throw error;status("Landmark geometry rejected · using measured silhouette");model=generateIkiFromLayerSet(measuredLayers,{width:w,height:h},measured.turnOptions);}
  // Keep supplemental art as independent mesh/texture parts. Explicitly
  // named dangling pieces may receive bounded secondary motion.
  stage("IKI_RIG_ATTACH");
  const original=model.parts.slice().sort((a,b)=>a.order-b.order);
  const generatedFace=new Set(original.map(p=>p.id));
  const generatedFeatureGrids=new Set((model.deformers??[]).filter(d=>d.kind==="warp").map(d=>d.id));
  const chains=namedChainGroups(measured.extras.map(l=>l.role));
  const chainByRole=new Map(chains.flatMap(g=>g.ids.map(id=>[id,g] as const)));
  // Explicit separate limb art; do not cut existing body or arm textures.
  const limbNodes=new Map<string,{deformer:string;anchor:string;parameter:string}>();
  const extraByRole=new Map(measured.extras.map(l=>[l.role,l.bbox]));
  const box=(b:{x:number;y:number;w:number;h:number})=>({x:b.x+b.w/2-w/2,y:h/2-b.y-b.h/2,width:b.w,height:b.h});
  const sourcePivots=(roles:string[],boxes:ReturnType<typeof box>[])=>
    sourceJointPivots(boxes,roles.map(role=>measured.seams.get(role)),w);
  function joint(role:string,parent:string,pivot:{x:number;y:number},parameter:string,name:string,range:[number,number],anchor:string,sign=1){
    if(model.parameters.length>=LIMITS.parameters||(model.deformers?.length??0)>=RIG_AUTHOR_LIMITS.deformers)throw Error("Limb rig budget");
    const deformer="sbrLimb_"+role;
    model.parameters.push({id:parameter,name,min:range[0],max:range[1],default:0});
    (model.deformers??=[]).push({id:deformer,parent,pivot,bindings:[{parameter,channel:"rotate",from:sign*range[0],to:sign*range[1]}]});
    limbNodes.set(role,{deformer,anchor,parameter});return deformer;
  }
  for(const side of ["L","R"]){
    const roles=["thigh","shin","foot"].map(r=>"extra_body_"+r+"_"+side);
    const present=roles.filter(r=>extraByRole.has(r));
    if(present.length){
      if(!extraByRole.has(roles[0])||!extraByRole.has(roles[1])||present.length<2)throw Error("Leg needs thigh and shin: "+side);
      const body=model.deformers?.find(d=>d.id==="bodyWarp"&&d.kind==="warp");
      if(!body||body.kind!=="warp")throw Error("Leg needs body anchor");
      const pivots=sourcePivots(present,present.map(r=>box(extraByRole.get(r)!)));
      const {points,cols,rows}=body.grid,root=pivots[0];
      if(root.x<points[0]||root.x>points[cols*2]||root.y>points[1]||root.y<points[rows*(cols+1)*2+1])throw Error("Hip pivot outside body grid: "+side);
      let parent=body.id;
      for(let i=0;i<present.length;i++){
        const label=["Hip","Knee","Ankle"][i];
        const range:[number,number]=i===0?[-18,18]:i===1?[0,30]:[-15,15];
        parent=joint(present[i],parent,pivots[i],"Sbr"+label+"_"+side,label+" "+side,range,"before:body",side==="L"?1:-1);
      }
    }
    const hand="extra_body_hand_"+side,handBox=extraByRole.get(hand);
    if(handBox){
      const arm=byRole.get("arm_"+side);
      if(!arm||!model.deformers?.some(d=>d.id==="forearmDeformer_"+side))throw Error("Hand needs existing arm: "+side);
      if(byRole.has("forearm_pose_"+side))throw Error("Separate hand cannot use a swapped forearm pose: "+side);
      const pivot=sourcePivots(["arm_"+side,hand],[box(arm),box(handBox)])[1];
      joint(hand,"forearmDeformer_"+side,pivot,"SbrWrist_"+side,"Wrist "+side,[-25,25],"before:forearm_"+side);
    }
  }
  // Finger layers use the already-created hand as their parent. A missing
  // palm or unsupported seam is an input error, not an invented bone.
  const fingerRoots=new Map<string,number[]>();
  for(const group of fingerRigGroups(measured.extras.map(l=>l.role))){
    const hand="extra_body_hand_"+group.side,handNode=limbNodes.get(hand);
    if(!handNode)throw Error("Finger needs explicit hand layer: "+group.side);
    const roles=[hand,...group.roles];
    const pivots=fingerJointPivots(roles.map(r=>box(extraByRole.get(r)!)),roles.map(r=>measured.seams.get(r)),w);
    const roots=fingerRoots.get(group.side)??[];
    if(roots.some(x=>Math.abs(x-pivots[0].x)<2))throw Error("Finger roots are ambiguous: "+group.side);
    roots.push(pivots[0].x);fingerRoots.set(group.side,roots);
    let parent=handNode.deformer;
    for(let i=0;i<group.roles.length;i++){
      const role=group.roles[i],parameter=role.replace("extra_body_finger_","SbrFinger_");
      // Conservative planar rotations for down-pointing explicit art.
      parent=joint(role,parent,pivots[i],parameter,group.digit+" "+group.side+(group.roles.length>1?" "+(i+1):""),[-12,12],handNode.anchor,group.side==="L"?1:-1);
    }
  }
  // Explicit bilateral stance only. Single-leg and bust rigs retain their
  // original behavior. Use the existing body lattice and hip matrices.
  const balanceLegs=["L","R"].map(side=>{
    const hip=limbNodes.get("extra_body_thigh_"+side),ankle=limbNodes.get("extra_body_foot_"+side);
    const hd=model.deformers?.find(d=>d.id===hip?.deformer),ad=model.deformers?.find(d=>d.id===ankle?.deformer);
    return hd&&hd.kind!=="warp"&&ad&&ad.kind!=="warp"?{hd,ad}:undefined;
  });
  let stanceShift=0;
  if(balanceLegs.every(l=>l!==undefined)){
    const legs=balanceLegs.map(l=>l!);
    const body=model.deformers?.find(d=>d.id==="bodyWarp"&&d.kind==="warp");
    const torso=original.find(p=>p.id==="body");
    if(!body||body.kind!=="warp"||!torso||body.warp2d)throw Error("Balance requires body lattice");
    if(model.parameters.length>=LIMITS.parameters)throw Error("Balance parameter budget");
    const plan=bodyBalancePlan(torso.width,legs.map(l=>({hip:l.hd.pivot,ankle:l.ad.pivot})));
    stanceShift=plan.shift;
    const parameter="SbrBodyBalance";
    model.parameters.push({id:parameter,name:"Body Balance",min:-1,max:1,default:0});
    (body.warps??=[]).push({parameter,keyforms:[-1,0,1].map(value=>({value,offsets:body.grid.points.map((_,i)=>i%2?0:value*plan.shift)}))});
    for(let i=0;i<legs.length;i++){
      const angle=plan.angles[i];
      (legs[i].hd.bindings??=[]).push({parameter,channel:"rotate",from:angle,to:-angle});
    }
  }
  const generatedSway=new Set<string>();
  const generatedSeams:GeneratedSeamContact[]=[];
  const groups=new Map<string,typeof original>();
  for(const layer of measured.extras){
    const b=layer.bbox,kind=layer.role.split("_")[1],chain=chainByRole.get(layer.role);
    const x=b.x+b.w/2-w/2,y=h/2-b.y-b.h/2;
    let deformer="headDeformer",anchor=kind==="ear"?"before:face":kind==="face"?"after:face":"top";
    const limb=limbNodes.get(layer.role);
    if(limb){deformer=limb.deformer;anchor=limb.anchor;}
    else if(kind==="body"){
      const body=model.deformers?.find(d=>d.id==="bodyWarp"&&d.kind==="warp");
      if(!body||body.kind!=="warp")throw Error("Separate body layer requires a body/skin anchor: "+layer.fileName);
      const {points,cols,rows}=body.grid;
      const minX=points[0],maxX=points[cols*2],maxY=points[1],minY=points[rows*(cols+1)*2+1];
      // If the crop lies outside the body grid, carry it rigidly at a valid
      // pivot instead of extrapolating a deformation or flattening the art.
      if(chain){
        deformer="sbrAutoAnchor_"+chain.key;
        if(!model.deformers?.some(d=>d.id===deformer)){
          const root=measured.extras.find(l=>l.role===chain.ids[0])!.bbox;
          const layout=chain.directional?directionalChainLayout(chain.ids.map(id=>{
            const b=measured.extras.find(l=>l.role===id)!.bbox;
            return {x:b.x+b.w/2-w/2,y:h/2-b.y-b.h/2,width:b.w,height:b.h};
          })):undefined;
          const px=layout?.[0].pivot.x??(root.x+root.w/2-w/2),py=layout?.[0].pivot.y??(h/2-root.y);
          if(px<minX||px>maxX||py<minY||py>maxY)throw Error("Tail chain root outside body grid: "+chain.key);
          (model.deformers??=[]).push({id:deformer,parent:body.id,pivot:{x:px,y:py}});
        }
      }else if(x-b.w/2>=minX&&x+b.w/2<=maxX&&y-b.h/2>=minY&&y+b.h/2<=maxY)deformer=body.id;
      else{
        deformer="sbrAnchor_"+layer.role;
        (model.deformers??=[]).push({id:deformer,parent:body.id,pivot:{x:Math.max(minX,Math.min(maxX,x)),y:Math.max(minY,Math.min(maxY,y+(animalSwayKind(layer.role)==="tail"?b.h/2:0)))}});
      }
      anchor=chain||animalSwayKind(layer.role)==="tail"?"before:body":"after:body";
    }
    const part:typeof original[number]={id:layer.role,width:b.w,height:b.h,color:[1,1,1,1],transform:{x,y},order:0,deformer,
      mesh:layer.mesh??createGridMesh(Math.max(1,Math.min(24,Math.ceil(b.w/24))),Math.max(1,Math.min(24,Math.ceil(b.h/24))) )};
    // A supported hip seam can use the same inverse joint compensation as
    // knee/ankle/wrist. Do not constrain a detached or ambiguous thigh.
    const hipContact=layer.role.includes("_thigh_")&&layer.contact?.role==="body"&&layer.contact.root>0;
    if(limb&&(!layer.role.includes("_thigh_")||hipContact)){
      const node=model.deformers?.find(d=>d.id===limb.deformer);
      const param=model.parameters.find(p=>p.id===limb.parameter);
      if(!node||node.kind==="warp"||!param)throw Error("Missing limb joint");
      const binding=node.bindings?.find(b=>b.parameter===param.id&&b.channel==="rotate");
      if(!binding)throw Error("Missing limb rotation");
      const sign=(binding.to-binding.from)/(param.max-param.min);
      part.warps=[limbSeamWarp(part,node.pivot,param,sign)];
    }
    addSupplementalSway(model,part,layer.contact?.root??0);
    if(part.warps?.some(w=>w.parameter==="SbrSway_"+part.id))generatedSway.add(part.id);
    // Only explicit flexible head/ear roles. Preserve rest art and independent
    // spring; follow the actual authored mesh at the attachment root.
    if(kind!=="body"&&isFlexibleAccessory(part.id)){
      const roles=kind==="ear"||animalSwayKind(part.id)==="ear"?["face"]:["hair_front","hair_back","face"];
      const preferred=layer.contact?.role;
      // The contact rank is a hint, not a forced new parent. Keep the
      // existing warp admission and legacy order when evidence is weak.
      if(preferred&&roles.includes(preferred)){roles.splice(roles.indexOf(preferred),1);roles.unshift(preferred);}
      for(const role of roles){
        const source=original.find(p=>p.id===role);
        if(!source)continue;
        const observed=preferred===role?layer.contact?.anchor:undefined;
        const contact=observed?{x:observed.x-w/2,y:h/2-observed.y,minX:observed.minX-w/2,maxX:observed.maxX-w/2,root:layer.contact!.root}:undefined;
        const follow=attachmentWarps(source,part,[P.AngleX,P.AngleY],true,contact);
        if(follow.length){
          // The baked accessory motion depends on the original face field.
          // Leave face-plate auto repair to a seam-aware family in this case.
          if(source.id==="face")generatedFace.delete("face");
          part.warps=[...(part.warps??[]),...follow];
          if(contact)generatedSeams.push({source:source.id,target:part.id,...contact});
          break;
        }
      }
    }
    const group=groups.get(anchor)??[];group.push(part);groups.set(anchor,group);
  }
  // Feet/shins draw behind their proximal segments regardless of input order.
  const rank=(p:IkiPart)=>p.id.includes("_foot_")?0:p.id.includes("_shin_")?1:p.id.includes("_thigh_")?2:3;
  const lower=groups.get("before:body");if(lower)lower.sort((a,b)=>rank(a)-rank(b));
  // Distal digits draw beneath the proximal segment and palm. Preserve all
  // other group order; do not depend on input filename ordering.
  const fingerRank=(p:IkiPart)=>p.id.startsWith("extra_body_finger_")?-(Number(/_([123])_[LR]$/.exec(p.id)?.[1]??1)):0;
  for(const side of ["L","R"]){const parts=groups.get("before:forearm_"+side);if(parts)parts.sort((a,b)=>fingerRank(a)-fingerRank(b));}
  model.parts=original.flatMap(p=>[...(groups.get("before:"+p.id)??[]),p,...(groups.get("after:"+p.id)??[])]);
  model.parts.push(...(groups.get("top")??[]));
  if(model.parts.length!==original.length+measured.extras.length)throw Error("Supplemental draw order anchor missing");
  // Reject impossible geometry before allocating any atlas canvas. Full
  // format, texture and motion validation still runs on the final document.
  validateGeometryEnvelope(model,false,splitTextureBudget(blobBacked&&new URLSearchParams(location.search).get("ramTier")==="high"));
  model.parts.forEach((p,i)=>p.order=i);
  model.generator={tool:"SBR Iki Editor",rigger:"@ikijs/editor@"+EDITOR_VERSION};
  if(chains.length)requireChainBudget(model,chains.map(chain=>chain.ids.length));
  const doc=new EditorDocument(model);
  stage("IKI_ATLAS");
  const atlas=await createSharedAtlas(files,measured,status,blobBacked);
  applySharedAtlas(doc,atlas);
  stage("IKI_RIG_PHYSICS");
  for(const chain of chains){
    status("Checking physics chain: "+chain.key);
    // Draft only: failure leaves the previous imported document untouched.
    new AddHangingChain(chain.ids,chain.body?P.BodyAngleZ:P.AngleZ,chain.directional===true,chain.body?"body":"face").apply(doc);
    await new Promise<void>(resolve=>setTimeout(resolve,0));
  }
  stage("IKI_RIG_VALIDATE");
  const candidate=blobBacked?validateSbrDocument(doc,true):validateSbrModel(doc.serialize(),true);
  stage("IKI_RIG_QUALITY");
  const review=await reviewRigQuality(candidate,status);
  let reviewedModel=candidate;
  if(review.issues.length){
    let repairReason:GeneratedRigReject="final_unresolved";
    const repaired=await repairGeneratedCombined(candidate,review,generatedFeatureGrids,generatedSway,generatedFace,status,reason=>{repairReason=reason;});
    if(!repaired){
      // Structurally validated, textured, unpublished draft only.
      onUnresolvedQuality?.(doc);
      throw Error(rigQualityFailureMessage(review,repairReason));
    }
    // One unpublished installation, only after every repair family passed.
    for(const id of repaired.gridIds){
      const source=repaired.candidate.deformers!.find(d=>d.id===id);
      if(!source||source.kind!=="warp")throw Error("Generated grid repair missing");
      const target=doc.findWarpDeformer(id);
      if(id==="bodyWarp"&&source.warps&&!source.warp2d)target.warps=structuredClone(source.warps);
      else if(source.warp2d)target.warp2d=structuredClone(source.warp2d);
      else throw Error("Generated grid repair missing");
    }
    for(const id of repaired.ids){
      const before=candidate.parts.find(p=>p.id===id)!;
      const source=repaired.candidate.parts.find(p=>p.id===id)!;
      const target=doc.findPart(id);
      if(before.warps!==source.warps&&source.warps)target.warps=target.warps!.map((w,i)=>source.warps![i]!==before.warps?.[i]?structuredClone(source.warps![i]):w);
      if(before.warp2d!==source.warp2d&&source.warp2d)target.warp2d=structuredClone(source.warp2d);
    }
    const final=blobBacked?validateSbrDocument(doc,true):validateSbrModel(doc.serialize(),true);
    const checked=await reviewInstalledGeneratedRig(final,repaired.candidate,repaired.review,status);
    if(checked.issues.length)throw Error("Targeted repair failed final document review");
    reviewedModel=final;
    if(repaired.gridIds.length)status("Warp grids repaired: "+Object.entries(repaired.retained).map(([id,v])=>id+" "+Math.round(v*100)+"%").join(", ")+" · visual confirmation required");
    const {sway,face}=repaired;
    if(sway)status("Motion repaired: "+sway.ids.join(", ")+" · "+sway.mode+" offsets retained "+Object.entries(sway.retained).map(([id,v])=>id+" "+Math.round(v*100)+"%").join(", "));
    if(face)status("Facial motion repaired: "+face.changes.map(v=>v.id+" / "+v.parameter+(v.parameterY?" + "+v.parameterY:"")).join("; ")+" · visual confirmation required");
  }
  if(generatedSeams.length){
    const seams=await repairGeneratedSeams(reviewedModel,generatedSeams,status);
    if(seams.repaired.length){
      // Only changed target channels are installed, including newly
      // authored follow channels. All other objects remain untouched.
      for(const row of seams.repaired){
        const target=doc.findPart(row.target),next=seams.candidate.parts.find(p=>p.id===row.target)!;
        const previous=target.warps??[];
        target.warps=next.warps!.map(w=>row.channels.includes(w.parameter)?structuredClone(w):previous.find(v=>v.parameter===w.parameter)!);
      }
      reviewedModel=blobBacked?validateSbrDocument(doc,true):validateSbrModel(doc.serialize(),true);
      const verified=await reviewInstalledGeneratedRig(reviewedModel,seams.candidate,seams.review,status);
      if(verified.issues.length)throw Error("Generated seam repair failed final document review");
      status("Matching attachment seams repaired: "+seams.repaired.map(r=>r.target+" "+r.before.toFixed(3)+" → "+r.after.toFixed(3)+" px").join("; ")+" · visual confirmation required");
    }
    if(!seams.complete)status("Attachment seam review incomplete: remaining contacts require review");
  }
  // These checks belong to the actual accepted document, after all
  // generated repair families. Do not rerun them on an earlier draft.
  {
    const candidate=reviewedModel;
  if(limbNodes.size){
    status("Checking articulated limb movement…");
    const ids=[...limbNodes.keys(),"face"],landLimbs=prepareLandParts(candidate,ids),rest=landLimbs({});
    const delta=(a:Float32Array,b:Float32Array)=>{let max=0;for(let i=0;i<a.length;i+=2)max=Math.max(max,Math.hypot(a[i]-b[i],a[i+1]-b[i+1]));return max;};
    for(const [id,node] of limbNodes){
      const part=candidate.parts.find(p=>p.id===id)!,landed=rest.get(id)!;
      const expected=Float32Array.from(part.mesh!.vertices.map((v,i)=>i%2?part.transform.y+v*part.height:part.transform.x+v*part.width));
      if(delta(landed,expected)>.05)throw Error("Limb rest pose moved: "+id);
      const p=candidate.parameters.find(p=>p.id===node.parameter)!;
      const moved=landLimbs({[p.id]:p.max});
      if(delta(landed,moved.get(id)!)<.1||delta(rest.get("face")!,moved.get("face")!)>.01)throw Error("Limb motion check: "+id);
      verifyGeneratedLimbRoot(candidate,id,node.deformer,node.parameter);
      for(const [child,info] of limbNodes){
        let parent=candidate.deformers?.find(d=>d.id===info.deformer)?.parent;
        while(parent&&parent!==node.deformer)parent=candidate.deformers?.find(d=>d.id===parent)?.parent;
        if(parent===node.deformer&&delta(rest.get(child)!,moved.get(child)!)<.1)throw Error("Limb child does not follow: "+child);
        if(id.startsWith("extra_body_finger_")&&child!==id&&parent!==node.deformer&&delta(rest.get(child)!,moved.get(child)!)>.01)throw Error("Finger moved unrelated limb: "+id+" → "+child);
      }
    }
  }
  if(stanceShift){
    status("Checking bilateral stance…");
    const ids=["body","extra_body_foot_L","extra_body_foot_R"],landStance=prepareLandParts(candidate,ids),rest=landStance({});
    const centerX=(v:Float32Array)=>{let sum=0;for(let i=0;i<v.length;i+=2)sum+=v[i];return sum/(v.length/2);};
    for(const value of [-1,1]){
      const moved=landStance({SbrBodyBalance:value});
      const shift=centerX(moved.get("body")!)-centerX(rest.get("body")!);
      if(Math.abs(shift-value*stanceShift)>.05)throw Error("Balance torso shift mismatch");
      // Approximate distal horizontal compensation at neutral joint angles,
      // not a promise of fixed feet when other parameters are driven.
      for(const id of ids.slice(1)){
        const drift=Math.abs(centerX(moved.get(id)!)-centerX(rest.get(id)!));
        if(drift>stanceShift*.65+.05)throw Error("Balance foot drift: "+id);
      }
    }
  }
  }
  for(const layer of measured.extras)if(generatedSway.has(layer.role)&&garmentSwayRole(layer.role)){
    const checked=verifyGeneratedGarmentRoot(reviewedModel,layer.role,Math.max(.25,layer.contact?.root??0));
    if(!checked)status("Garment root review requires visible contact: "+layer.role);
  }
  const orders=planGeneratedDrawOrder(reviewedModel,new Set([...generatedFace,...measured.extras.map(l=>l.role)]));
  if(orders.length){
    for(const {id,track} of orders)doc.findPart(id).orderTrack=structuredClone(track);
    reviewedModel=blobBacked?validateSbrDocument(doc,true):validateSbrModel(doc.serialize(),true);
    status("Generated bilateral draw order: "+orders.map(o=>o.id).join(", ")+" · visual confirmation required");
  }
  const crossings=await reviewGarmentCrossings(reviewedModel,status);
  if(crossings.findings.length||!crossings.complete)status("Garment mesh crossing review: "+crossings.findings.map(f=>f.left+" / "+f.right).join("; ")+(crossings.complete?"":" (incomplete budget)")+"; visual confirmation required");
  return doc;
}
