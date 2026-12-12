import { EditorDocument, generateIkiFromLayerSet, EDITOR_VERSION, SHUT_BY } from "@ikijs/editor";
import { checkFolds, foldPoses, type FoldPose } from "@ikijs/engine";
import type { IkiModel } from "@ikijs/format";
import { measureFiles, createSharedAtlas, applySharedAtlas } from "./layer-pipeline";
import { pngSize } from "./sbr-limits.mjs";
import { preflightNativePng } from "./sbr-import-policy";
import { validateSbrModel } from "./sbr-model-import";

// Use the upstream pose sweep (including angle combinations) and add all
// authored one- and two-dimensional stops, including warp deformers.
// Yield between small batches rather than reducing review quality.
export async function reviewRigQuality(model:IkiModel,status:(s:string)=>void){
  const all=new Map<string,FoldPose>();
  function add(values:Record<string,number>){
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
  const poses=[...all.values()];
  const failures=new Map<string,string>();
  for(let i=0;i<poses.length;i+=8){
    status("Quality review "+Math.min(i+8,poses.length)+"/"+poses.length+" poses");
    const report=checkFolds(model,{poses:poses.slice(i,i+8),expected:(target,_,value)=>target.kind==="part"&&SHUT_BY.has(target.id)&&value(SHUT_BY.get(target.id)!)<=.001});
    for(const issue of report.offenders){
      const key=issue.target.kind+":"+issue.target.id;
      if(!failures.has(key))failures.set(key,key+" @ "+(issue.worst?.pose.name??"unknown"));
    }
    await new Promise<void>(resolve=>setTimeout(resolve,0));
  }
  return {poses:poses.length,issues:[...failures.values()]};
}

export async function createBoundedDocument(files:File[], status:(s:string)=>void) {
  await preflightNativePng(files);
  const [w,h]=pngSize(await files[0].slice(0,33).arrayBuffer());
  const measured=await measureFiles(files,w,h,status);
  const byRole=new Map(measured.layers.map(l=>[l.role,l.bbox]));
  const face=byRole.get("face"),left=byRole.get("eye_L"),right=byRole.get("eye_R");
  if(face&&left&&right) {
    const center=(r:{x:number;w:number})=>r.x+r.w/2;
    if(center(left)<=center(right)) throw Error("Eye sides reversed: character left is screen right");
    for(const eye of [left,right]) if(center(eye)<face.x-face.w*.2 || center(eye)>face.x+face.w*1.2 ||
        eye.y+eye.h/2<face.y-face.h*.2 || eye.y+eye.h/2>face.y+face.h*1.2) throw Error("Eye outside face");
  }
  const model=generateIkiFromLayerSet(measured.layers,{width:w,height:h},measured.turnOptions);
  model.generator={tool:"SBR Iki Editor",rigger:"@ikijs/editor@"+EDITOR_VERSION};
  const doc=new EditorDocument(model);
  const atlas=await createSharedAtlas(files,measured,status);
  applySharedAtlas(doc,atlas);
  const candidate=validateSbrModel(doc.serialize(),true);
  const review=await reviewRigQuality(candidate,status);
  if(review.issues.length)throw Error("Mesh quality gate: "+review.issues.length+" targets across "+review.poses+" poses. "+review.issues.slice(0,4).join("; "));
  return doc;
}
