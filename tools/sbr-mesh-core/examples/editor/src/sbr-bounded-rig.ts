import { EditorDocument, generateIkiFromLayerSet, EDITOR_VERSION, SHUT_BY } from "@ikijs/editor";
import { checkFolds } from "@ikijs/engine";
import { measureFiles, createSharedAtlas, applySharedAtlas } from "./layer-pipeline";
import { pngSize } from "./sbr-limits.mjs";
import { preflightNativePng } from "./sbr-import-policy";
import { validateSbrModel } from "./sbr-model-import";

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
  const poses:{name:string;values:Record<string,number>}[]=[{name:"rest",values:{}}];
  for(const p of candidate.parameters) if(p.min!==p.max) poses.push({name:p.id+":min",values:{[p.id]:p.min}},{name:p.id+":max",values:{[p.id]:p.max}});
  if(poses.length>640) throw Error("Pose review exceeds budget");
  const report=checkFolds(candidate,{poses,expected:(target,_,value)=>target.kind==="part"&&SHUT_BY.has(target.id)&&value(SHUT_BY.get(target.id)!)<=0.001});
  if(report.offenders.length) throw Error("Mesh quality gate: "+report.offenders.length+" abnormal targets");
  return doc;
}
