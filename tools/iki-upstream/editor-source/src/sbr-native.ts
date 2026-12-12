import { useEditorStore } from "./store";
import { installLocalEditorCommands } from "./local-editor-commands";
import { validateSbrModel, adoptSbrModel } from "./sbr-model-import";
import { readNativeLayers } from "./sbr-import-policy";
import type { IkiPlayer } from "@ikijs/engine";

export const androidHost = import.meta.env.MODE === "sbr-android" || new URLSearchParams(location.search).get("host") === "android";
let snapshot: Uint8Array | undefined;
let snapshotDoc: ReturnType<typeof useEditorStore.getState>["doc"] | undefined;
let parentDoc: typeof snapshotDoc;
let snapshotHasParent=false;
let sourceDoc:typeof snapshotDoc;
let sourceToken:string|null=null;
let snapshotSourceToken:string|null=null;
let player: IkiPlayer | null = null;
let previewCanvas: HTMLCanvasElement | null = null;
let previewBytes: Uint8Array | undefined;
let paused = false;
let readyRevision = -1;
let nativeImportBusy = false;
export function bindSbrPlayer(value: IkiPlayer | null, canvas: HTMLCanvasElement | null = null) {
  player = value; previewCanvas=canvas;previewBytes=undefined;
  readyRevision = -1;
  if (player && paused) player.stop();
}
export function markSbrPreview(revision: number) { readyRevision = revision; }
export function sbrIsPaused() { return paused; }
if (androidHost) {
  installLocalEditorCommands(()=>!paused&&!nativeImportBusy&&!snapshot,rev=>rev===readyRevision);
  Object.assign(window, {
    sbrIkiPreviewBegin: (input:unknown) => {
      previewBytes=undefined;
      const state=useEditorStore.getState(),active=player,canvas=previewCanvas;
      if(!active||!canvas||paused||nativeImportBusy||snapshot||state.importing||state.capture||state.revision!==readyRevision||!state.doc.getModel().parts.length)return 0;
      if(!input||typeof input!=="object"||Array.isArray(input))return 0;
      const pose=input as Record<string,unknown>,entries=Object.entries(pose);
      if(entries.length>32)return 0;
      const parameters=active.getParameters(),byId=new Map(parameters.map(p=>[p.id,p]));
      for(const [id,value] of entries){const p=byId.get(id);if(!p||typeof value!=="number"||!Number.isFinite(value)||value<p.min||value>p.max)return 0;}
      // The pinned player has no public synchronous render API. Draw and copy in
      // the same JS turn so WebGL's non-preserved buffer is never read later.
      const draw=(active as unknown as {renderFrame?:()=>void}).renderFrame;
      if(typeof draw!=="function")return 0;
      const old=parameters.map(p=>[p.id,active.getParameter(p.id)] as const);
      const copy=document.createElement("canvas");
      try{
        for(const p of parameters)active.setParameter(p.id,p.default);
        for(const [id,value] of entries)active.setParameter(id,value as number);
        draw.call(active);
        if(!canvas.width||!canvas.height)return 0;
        const scale=Math.min(1,1024/Math.max(canvas.width,canvas.height));
        copy.width=Math.max(1,Math.round(canvas.width*scale));copy.height=Math.max(1,Math.round(canvas.height*scale));
        const ctx=copy.getContext("2d");if(!ctx)return 0;
        ctx.drawImage(canvas,0,0,copy.width,copy.height);
        const rgba=ctx.getImageData(0,0,copy.width,copy.height).data;
        let visible=false;for(let i=3;i<rgba.length;i+=4){if(rgba[i]>0){visible=true;break;}}
        if(!visible)return 0;
        const url=copy.toDataURL("image/png"),prefix="data:image/png;base64,";
        if(!url.startsWith(prefix)||url.length>prefix.length+Math.ceil(2*1024*1024/3)*4)return 0;
        previewBytes=Uint8Array.from(atob(url.slice(prefix.length)),c=>c.charCodeAt(0));
        if(previewBytes.length>2*1024*1024){previewBytes=undefined;return 0;}
        return previewBytes.length;
      }catch{previewBytes=undefined;return 0;}
      finally{copy.width=copy.height=0;for(const [id,value] of old)active.setParameter(id,value);draw.call(active);}
    },
    sbrIkiPreviewChunk: (offset:number,length:number)=>{
      if(!previewBytes||!Number.isSafeInteger(offset)||!Number.isSafeInteger(length)||offset<0||length<1||length>24576||offset+length>previewBytes.length)return null;
      return btoa(String.fromCharCode(...previewBytes.subarray(offset,offset+length)));
    },
    sbrIkiPreviewEnd:()=>{previewBytes=undefined;},
    sbrIkiExportBegin: () => {
      snapshot = undefined; snapshotDoc=undefined; snapshotHasParent=false;snapshotSourceToken=null;
      const state = useEditorStore.getState();
      if (paused || nativeImportBusy || state.importing || state.revision !== readyRevision || state.capture) return 0;
      try {
        const raw = state.doc.serialize();
        validateSbrModel(raw, true);
        snapshot = new TextEncoder().encode(raw);snapshotDoc=state.doc;snapshotHasParent=parentDoc===state.doc;snapshotSourceToken=sourceDoc===state.doc?sourceToken:null;
        return snapshot.length;
      } catch (error) {
        state.setExportError(String(error));
        return 0;
      }
    },
    sbrIkiExportChunk: (offset: number, length: number) => {
      if (!snapshot || !Number.isSafeInteger(offset) || !Number.isSafeInteger(length) ||
          offset < 0 || length < 1 || length > 24576 || offset + length > snapshot.length) return null;
      return btoa(String.fromCharCode(...snapshot.subarray(offset, offset + length)));
    },
    sbrIkiExportHasParent:()=>!!snapshot&&snapshotHasParent,
    sbrIkiExportSourceToken:()=>snapshot?snapshotSourceToken:null,
    sbrIkiMarkSaved:()=>{if(snapshot&&snapshotDoc)parentDoc=snapshotDoc;},
    sbrIkiExportEnd: () => { snapshot = undefined;snapshotDoc=undefined;snapshotHasParent=false;snapshotSourceToken=null; },
    sbrIkiOpenNativeModel:()=>{
      if(nativeImportBusy||snapshot||useEditorStore.getState().importing)return false;
      nativeImportBusy=true;
      const before=useEditorStore.getState();
      void(async()=>{
        try{
          const response=await fetch("./local-model",{cache:"no-store"});
          if(!response.ok||!response.body)throw Error("Saved model unavailable");
          const reader=response.body.getReader(),decoder=new TextDecoder("utf-8",{fatal:true});
          let raw="",bytes=0;
          try{
            while(true){const {done,value}=await reader.read();if(done)break;bytes+=value.byteLength;if(bytes>32*1024*1024)throw Error("Saved model exceeds budget");raw+=decoder.decode(value,{stream:true});}
            raw+=decoder.decode();
          }finally{await reader.cancel().catch(()=>{});reader.releaseLock();}
          const model=validateSbrModel(raw,true);adoptSbrModel(model,before);
          parentDoc=useEditorStore.getState().doc;
        }catch(e){useEditorStore.getState().setExportError(String(e));}
        finally{nativeImportBusy=false;}
      })();
      return true;
    },
    sbrIkiImportNativePsd: () => {
      if (nativeImportBusy || useEditorStore.getState().importing) return false;
      nativeImportBusy=true;
      const before=useEditorStore.getState();
      void (async()=>{
        try {
          const response=await fetch("./local-layers",{cache:"no-store"}),token=response.headers.get("X-SBR-Source");
          const files=await readNativeLayers(response);
          const current=useEditorStore.getState();
          if (current.doc!==before.doc || current.revision!==before.revision || current.importSeq!==before.importSeq || current.importing) throw Error("Document changed during import");
          await current.importLayerSet(files);
          const after=useEditorStore.getState();if(after.doc!==before.doc&&!after.generatorError&&token&&/^[a-f0-9-]{36}$/.test(token)){sourceDoc=after.doc;sourceToken=token;}
        } catch(error) { useEditorStore.getState().setGeneratorError(String(error)); }
        finally { nativeImportBusy=false; }
      })();
      return true;
    },
    sbrIkiPause: (value: boolean) => {
      if (paused === value) return;
      paused = value;
      if (value) player?.stop(); else player?.start();
    },
  });
  window.addEventListener("pagehide", () => { previewBytes=undefined;snapshot = undefined; paused = true; player?.stop(); });
}
