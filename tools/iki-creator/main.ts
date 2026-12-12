import {IkiMotion,IkiPlayer,checkFolds} from "@ikijs/engine";
import {loadIkiModel,StandardParameter as P,type IkiModel} from "@ikijs/format";
import {EditorDocument,generateIkiFromLayerSet,packAtlas,uvRectFor,partIdsOfRole,EDITOR_VERSION,ATLAS_PADDING,SHUT_BY} from "@ikijs/editor";
import {buildLayerInputs,cropBitmap} from "./upstream/auto-rig-image";
import {renderAtlas,type DecodedSource} from "./upstream/atlas-image";
import {LIMITS,checkSelection,pngSize,checkPixels} from "./limits.mjs";
import {RigInspector} from "./rig-inspector";
const get=<T extends HTMLElement>(id:string)=>document.getElementById(id) as T;
const status=get("status"),host=get("host"),modelInput=get<HTMLInputElement>("model"),layerInput=get<HTMLInputElement>("layers"),rig=get<HTMLButtonElement>("rig"),save=get<HTMLButtonElement>("save");
const flat=get<HTMLInputElement>("flat"),create=get<HTMLButtonElement>("create");
const androidHost=new URLSearchParams(location.search).get("host")==="android";
const bundle=get<HTMLInputElement>("bundle"),psd=get<HTMLInputElement>("psd"),profile=get<HTMLSelectElement>("profile"),bundleSave=get<HTMLButtonElement>("bundleSave");
let lastBundle:unknown;
if(androidHost)get("psdControls").hidden=true;
if(androidHost){get("gpuControls").hidden=true;save.hidden=true;bundleSave.hidden=true;}
let player:IkiPlayer|undefined,motion:IkiMotion|undefined,current:IkiModel|undefined,raf=0,busy=false,paused=false;
function say(s:string){status.textContent=s;}
function control(id:string){return Number(get<HTMLInputElement>(id).value);}
function tick(now:number){if(paused||!player||!motion)return;const authored=inspector.previewPose();if(authored){for(const p of current?.parameters??[])player.setParameter(p.id,authored[p.id]??p.default);raf=requestAnimationFrame(tick);return;}if(get<HTMLInputElement>("graphicalEdit").checked){for(const p of current?.parameters??[])player.setParameter(p.id,p.default);raf=requestAnimationFrame(tick);return;}motion.update(now);for(const [id,v] of [[P.AngleX,control("yaw")],[P.AngleY,control("pitch")],[P.AngleZ,control("roll")],[P.MouthOpen,control("mouth")],[P.EyeOpenLeft,control("eyes")],[P.EyeOpenRight,control("eyes")]] as [string,number][])player.setParameter(id,v);raf=requestAnimationFrame(tick);}
function stop(){cancelAnimationFrame(raf);player?.destroy();player=undefined;motion=undefined;}
function embeddedPng(source:string){if(!source.startsWith("data:image/png;base64,")||source.length>LIMITS.model)throw Error("Only bounded embedded PNG textures are supported");const prefix=source.slice(22,70);const bytes=Uint8Array.from(atob(prefix),c=>c.charCodeAt(0));const d=new DataView(bytes.buffer);const signature=[137,80,78,71,13,10,26,10];if(bytes.length<24||signature.some((v,i)=>bytes[i]!==v)||d.getUint32(8)!==13||d.getUint32(12)!==0x49484452)throw Error("Invalid embedded PNG");const w=d.getUint32(16),h=d.getUint32(20);if(!w||!h||w>LIMITS.atlas||h>LIMITS.atlas)throw Error("Texture dimensions exceed limit");return w*h;}
async function preview(candidate:IkiModel){const checked=loadIkiModel(JSON.stringify(candidate));let pixels=0;for(const t of checked.textures??[]){pixels+=embeddedPng(t.source);if(pixels>LIMITS.pixels)throw Error("Texture budget exceeded");}if(checked.parts.length>128||(checked.textures??[]).length>8)throw Error("Model complexity exceeds proof budget");const canvas=document.createElement("canvas");const next=new IkiPlayer(canvas);try{const result=await next.load(checked);if(result.superseded||result.failedTextures.length)throw Error("Texture upload failed");const nextMotion=new IkiMotion(checked,id=>next.getParameter(id),(id,v)=>next.setParameter(id,v));stop();host.replaceChildren(canvas);player=next;motion=nextMotion;current=checked;if(!paused){raf=requestAnimationFrame(tick);next.start();}save.disabled=false;say("Loaded: "+checked.parts.length+" parts. ตรวจภาพด้วยตนเองก่อนใช้งาน");}catch(e){next.destroy();throw e;}}
function toggleInputs(value:boolean){bundle.disabled=psd.disabled=profile.disabled=create.disabled=flat.disabled=rig.disabled=modelInput.disabled=layerInput.disabled=value;save.disabled=value||!current;bundleSave.disabled=value||!lastBundle;}
const inspector=new RigInspector(preview,()=>{if(busy||!current)return false;busy=true;toggleInputs(true);return true;},()=>{busy=false;toggleInputs(false);});
async function run(work:()=>Promise<void>){if(busy)return;busy=true;inspector.open();current=undefined;lastBundle=undefined;stop();host.replaceChildren();bundle.disabled=psd.disabled=profile.disabled=bundleSave.disabled=create.disabled=flat.disabled=rig.disabled=modelInput.disabled=layerInput.disabled=save.disabled=true;try{await work();}catch(e){say("ไม่สำเร็จ: "+(e instanceof Error?e.message:String(e)));}finally{busy=false;inspector.open(current);toggleInputs(false);}}
modelInput.onchange=()=>{const f=modelInput.files?.[0];if(!f)return;void run(async()=>{if(f.size>LIMITS.model)throw Error("Model too large");say("กำลังตรวจไฟล์");await preview(loadIkiModel(await f.text()));});};
async function rigFiles(files:File[]){checkSelection(files);let total=0;let dims:string|undefined;for(const f of files){const [w,h]=pngSize(await f.slice(0,33).arrayBuffer());total=checkPixels(total,w,h);const key=w+"x"+h;if(dims&&dims!==key)throw Error("Canvas dimensions must match");dims=key;}
const decoded:{fileName:string;bitmap:ImageBitmap}[]=[],crops:DecodedSource[]=[];try{for(const f of files){say("อ่าน Layer: "+f.name);const bitmap=await createImageBitmap(f,{premultiplyAlpha:"none",imageOrientation:"none"});decoded.push({fileName:f.name,bitmap});}
const {layers,turnOptions}=buildLayerInputs(decoded);
const byRole=new Map(layers.map(l=>[l.role,l.bbox]));
const face=byRole.get("face"),left=byRole.get("eye_L"),right=byRole.get("eye_R");
const center=(r:{x:number,y:number,w:number,h:number})=>r.x+r.w/2;
if(face&&left&&right){
 if(center(left)<=center(right))throw Error("Eye sides reversed: character left is screen right");
 const margin=face.w*.20;
 for(const eye of [left,right])if(center(eye)<face.x-margin||center(eye)>face.x+face.w+margin||eye.y+eye.h/2<face.y-face.h*.20||eye.y+eye.h/2>face.y+face.h*1.20)throw Error("Eye outside face: correct the aligned layers first");
}
const qualityNotes:string[]=[];
if(!byRole.has("hair_back"))qualityNotes.push("ไม่มีผมด้านหลังแยก · ตรวจช่องว่างเมื่อหันหน้า");
if(!byRole.has("iris_L")||!byRole.has("iris_R"))qualityNotes.push("ตาไม่มีม่านตาแยกครบ · การมองอาจจำกัด");
if(!byRole.has("body"))qualityNotes.push("ไม่มีลำตัวแยก · ใช้ได้เฉพาะภาพหัว");
for(const layer of layers){const src=decoded.find(d=>d.fileName===layer.fileName)!.bitmap;for(const id of partIdsOfRole(layer.role)){const bitmap=await cropBitmap(src,layer.bbox);crops.push({id,name:layer.fileName,bitmap,width:layer.cropW,height:layer.cropH});}}
say("สร้าง Mesh และ Rig");const model=generateIkiFromLayerSet(layers,{width:layers[0].canvasW,height:layers[0].canvasH},turnOptions);model.generator={tool:"SBR Iki Creator Proof",rigger:"@ikijs/editor@"+EDITOR_VERSION};const doc=new EditorDocument(model);const layout=packAtlas(crops.map(c=>({id:c.id,width:c.width,height:c.height})),ATLAS_PADDING,LIMITS.atlas);if(layout.pageWidth>LIMITS.atlas||layout.pageHeight>LIMITS.atlas)throw Error("Atlas too large");doc.applyAtlas({textures:[{source:renderAtlas(crops,layout)}],partTextureAssignments:layout.placements.map(p=>({partId:p.id,uv:uvRectFor(p,{width:layout.pageWidth,height:layout.pageHeight})}))});const candidate=doc.getModel();const poses=[{name:"rest",values:{}}];for(const p of candidate.parameters){if(p.min!==p.max){poses.push({name:p.id+":min",values:{[p.id]:p.min}},{name:p.id+":max",values:{[p.id]:p.max}});}}say("ตรวจ Mesh "+poses.length+" poses");const report=checkFolds(candidate,{poses,expected:(target,pose,value)=>target.kind==="part"&&SHUT_BY.has(target.id)&&value(SHUT_BY.get(target.id)!)<=0.001});if(report.offenders.length)throw Error("Mesh quality gate: "+report.offenders.length+" abnormal targets; model not committed");await preview(candidate);say("สร้าง Rig และโหลด Texture สำเร็จ · "+report.poses+" sampled poses · ต้องตรวจภาพจริง"+(qualityNotes.length?"\n"+qualityNotes.join("\n"):""));}finally{for(const d of decoded)d.bitmap.close();for(const c of crops)c.bitmap.close();}}
rig.onclick=()=>void run(()=>rigFiles(Array.from(layerInput.files??[])));
const MAX_BUNDLE=44*1024*1024;
async function rigBundle(data:unknown){
 const value=data as {format?:string,layers?:{name:string,png:string}[],warnings?:string[]};
 if(!value||value.format!=="sbrlayers/1"||!Array.isArray(value.layers)||value.layers.length<1||value.layers.length>LIMITS.layers)throw Error("Invalid layer bundle");
 let encoded=0;const names=new Set<string>();
 const files=value.layers.map(l=>{
  if(typeof l.name!=="string"||!/^[A-Za-z0-9_]+\.png$/.test(l.name)||names.has(l.name)||typeof l.png!=="string"||l.png.length>LIMITS.file*1.4||(encoded+=l.png.length)>MAX_BUNDLE)throw Error("Invalid layer payload");
  names.add(l.name);return new File([Uint8Array.from(atob(l.png),c=>c.charCodeAt(0))],l.name,{type:"image/png"});
 });
 lastBundle=value; // retain the source bundle if geometry or rig generation fails
 await rigFiles(files);
 const warnings=Array.isArray(value.warnings)?value.warnings.filter(x=>typeof x==="string").slice(0,40).map(x=>x.slice(0,240)):[];
 say(status.textContent+"\n"+warnings.join("\n"));
}
async function receive(response:Response){
 if(!response.ok){const error=await response.json().catch(()=>({error:"Provider unavailable"}));throw Error(error.error||"Processing failed");}
 const length=Number(response.headers.get("Content-Length"));if(!Number.isSafeInteger(length)||length<1||length>MAX_BUNDLE)throw Error("Layer bundle exceeds device budget");
 await rigBundle(await response.json());
}
bundle.onchange=()=>void run(async()=>{const f=bundle.files?.[0];if(!f)return;if(f.size<1||f.size>MAX_BUNDLE)throw Error("Layer bundle too large");await rigBundle(JSON.parse(await f.text()));});
psd.onchange=()=>void run(async()=>{if(androidHost)return;const f=psd.files?.[0];if(!f)return;if(f.size<1||f.size>LIMITS.total)throw Error("PSD size");say("แปลง PSD เป็น Layer โดยไม่ใช้ GPU");await receive(await fetch("/api/convert-psd",{method:"POST",headers:{"Content-Type":"application/octet-stream"},body:f,signal:AbortSignal.timeout(180000)}));});
create.onclick=()=>void run(async()=>{if(androidHost)return;const f=flat.files?.[0];if(!f||!/^image\/(png|jpeg)$/.test(f.type)||f.size>LIMITS.file||f.size===0)throw Error("Choose a PNG/JPEG under 24 MB");say("AI แยกชิ้นส่วนและเติมส่วนที่ถูกบัง · "+profile.value+" · ประมวลผลทีละงาน");await receive(await fetch("/api/decompose",{method:"POST",headers:{"Content-Type":f.type,"X-SBR-Profile":profile.value},body:f,signal:AbortSignal.timeout(3600000)}));});
bundleSave.onclick=()=>{if(!lastBundle||busy)return;const url=URL.createObjectURL(new Blob([JSON.stringify(lastBundle)],{type:"application/json"}));const a=document.createElement("a");a.href=url;a.download="avatar.sbrlayers";a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
save.onclick=()=>{if(!current||busy)return;const url=URL.createObjectURL(new Blob([JSON.stringify(current)],{type:"application/json"}));const a=document.createElement("a");a.href=url;a.download="sbr-avatar.iki";a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
// Native host calls these only from the bundled page. UTF-8 bytes are pulled in bounded chunks.
let nativeExport:Uint8Array|undefined;
Object.assign(window,{
  sbrIkiExportBegin:()=>{if(!androidHost||busy||!current)return 0;nativeExport=new TextEncoder().encode(JSON.stringify(current));if(nativeExport.length>LIMITS.model){nativeExport=undefined;return 0;}return nativeExport.length;},
  sbrIkiExportChunk:(offset:number,length:number)=>{if(!nativeExport||!Number.isSafeInteger(offset)||!Number.isSafeInteger(length)||offset<0||length<1||length>24576||offset+length>nativeExport.length)return null;return btoa(String.fromCharCode(...nativeExport.subarray(offset,offset+length)));},
  sbrIkiExportEnd:()=>{nativeExport=undefined;},
  sbrIkiImportNativePsd:()=>{if(!androidHost||busy)return false;void run(async()=>{say("กำลังสร้าง Rig จาก PSD");const response=await fetch("./local-layers",{cache:"no-store"});if(!response.ok)throw Error("Local PSD unavailable");await rigBundle(await response.json());});return true;},
  sbrIkiPause:(value:boolean)=>{if(paused===value)return;paused=value;cancelAnimationFrame(raf);if(!player)return;if(value)player.stop();else{player.start();raf=requestAnimationFrame(tick);}}
});
document.addEventListener("visibilitychange",()=>{if(!androidHost)(window as any).sbrIkiPause(document.hidden);});
window.addEventListener("pagehide",()=>{nativeExport=undefined;stop();});
