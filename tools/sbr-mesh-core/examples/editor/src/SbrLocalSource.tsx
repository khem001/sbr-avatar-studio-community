import {useRef,useState} from "react";
import {androidHost} from "./sbr-native";
import {readLayerBundle} from "./sbr-import-policy";
import {useEditorStore} from "./store";
const MAX_BUNDLE=44*1024*1024,MAX_IMAGE=24*1024*1024,MAX_PSD=64*1024*1024;
export function SbrLocalSource(){
 const enabled=!androidHost&&location.protocol==="http:"&&location.hostname==="127.0.0.1"&&new URLSearchParams(location.search).get("local")==="1";
 const [profile,setProfile]=useState("slow"),[file,setFile]=useState<File|null>(null),[busy,setBusy]=useState(false),[note,setNote]=useState("");
 const [canSave,setCanSave]=useState(false);
 const source=useRef<string|null>(null),locked=useRef(false);
 const importing=useEditorStore(s=>s.importing);
 if(!enabled)return null;
 async function run(kind:"bundle"|"psd"|"image",input:File){
  if(locked.current||useEditorStore.getState().importing)return;
  const cap=kind==="bundle"?MAX_BUNDLE:kind==="psd"?MAX_PSD:MAX_IMAGE;
  if(input.size<1||input.size>cap||(kind==="image"&&!/^image\/(png|jpeg)$/.test(input.type))){setNote("Invalid file or size");return;}
  if(!window.confirm("Replace the current workspace with a new rig? Export unsaved work first."))return;
  locked.current=true;setBusy(true);setNote(kind==="image"?"AI separation and hidden-pixel reconstruction on local GPU…":"Reading aligned layers…");
  const before=useEditorStore.getState();
  try{
   const response=kind==="bundle"?new Response(input):await fetch(kind==="psd"?"/api/convert-psd":"/api/decompose",{
    method:"POST",headers:kind==="psd"?{"Content-Type":"application/octet-stream"}:{"Content-Type":input.type,"X-SBR-Profile":profile},
    body:input,signal:AbortSignal.timeout(kind==="psd"?180000:3600000)
   });
   if(!response.ok)throw Error("Local processor rejected the request (HTTP "+response.status+")");
   const {files,raw,warnings}=await readLayerBundle(response);
   source.current=raw;setCanSave(true);
   const current=useEditorStore.getState();
   if(current.doc!==before.doc||current.revision!==before.revision||current.importSeq!==before.importSeq||current.importing||current.capture)throw Error("Workspace changed; saved layer bundle is available, import it again.");
   setNote("Building and checking the rig…");
   await current.importLayerSet(files,true);
   const after=useEditorStore.getState();
   if(after.doc===before.doc||after.generatorError)throw Error(after.generatorError??"Rig was not committed");
   setNote("Rig created. Check the rendered model."+ (warnings.length?" "+warnings.join(" · "):""));
  }catch(error){setNote(String(error));}
  finally{locked.current=false;setBusy(false);}
 }
 function download(){
  if(!source.current||locked.current)return;
  const url=URL.createObjectURL(new Blob([source.current],{type:"application/json"}));
  const a=document.createElement("a");a.href=url;a.download="avatar.sbrlayers";a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
 }
 return <details className="sbr-rig-tools"><summary>Local image-to-VTuber</summary>
  <fieldset disabled={busy||importing}>
   <legend>One image / prepared layers</legend>
   <small>Optional local GPU service. No cloud upload. Model weights must be installed separately.</small>
   <label>Source image<input aria-label="SBR local image" type="file" accept="image/png,image/jpeg" onChange={e=>setFile(e.currentTarget.files?.[0]??null)}/></label>
   <label>GPU profile<select value={profile} onChange={e=>setProfile(e.target.value)}><option value="slow">NF4 1024 — low VRAM</option><option value="blockswap">BF16 block swap 1024</option><option value="balanced">BF16 1280</option></select></label>
   <button type="button" disabled={!file} onClick={()=>file&&void run("image",file)}>Create from image</button>
   <label>Convert PSD locally<input aria-label="SBR local PSD" type="file" accept=".psd" onChange={e=>{const f=e.currentTarget.files?.[0];e.currentTarget.value="";if(f)void run("psd",f);}}/></label>
   <label>Open layer bundle<input aria-label="SBR layer bundle" type="file" accept=".sbrlayers,application/json" onChange={e=>{const f=e.currentTarget.files?.[0];e.currentTarget.value="";if(f)void run("bundle",f);}}/></label>
   <button type="button" disabled={!canSave} onClick={download}>Save layer bundle</button>
  </fieldset><p role="status">{note}</p>
 </details>;
}
