// Build-time adapter for the ORIGINAL Iki browser editor, not a new rig engine.
// Run against a disposable checkout, never against the owner's source checkout.
import {execFileSync} from "node:child_process";
import {readFileSync,writeFileSync,copyFileSync,mkdirSync} from "node:fs";
import {resolve} from "node:path";
import {fileURLToPath} from "node:url";
const root=resolve(process.argv[2]??"");
const pin="8c27475ce235d71b89983daaef537e9bbd74ac64";
const git=(...args)=>execFileSync("git",["-C",root,...args],{encoding:"utf8"}).trim();
if(!process.argv[2]||git("rev-parse","HEAD")!==pin||git("status","--porcelain")!=="") throw Error("Use a clean disposable Iki checkout at "+pin);
for(const [name,version] of Object.entries({editor:"0.41.0",engine:"0.15.0",format:"0.15.0"})){
 const pkg=JSON.parse(readFileSync(resolve(root,"packages",name,"package.json"),"utf8"));
 if(pkg.version!==version)throw Error("Unexpected Iki "+name+" version");
}
const base=resolve(root,"examples/editor");
copyFileSync(fileURLToPath(new URL("../iki-creator/limits.mjs",import.meta.url)),resolve(base,"src/sbr-limits.mjs"));
writeFileSync(resolve(base,"src/sbr-limits.d.mts"),`export const LIMITS: Readonly<{layers:number;side:number;pixels:number;file:number;total:number;model:number;atlas:number}>;\nexport function checkSelection(files: File[]): void;\nexport function pngSize(bytes: ArrayBuffer): [number,number];\nexport function checkPixels(total:number,w:number,h:number):number;\n`);
// Reuse the exact bounded layer pipeline already used by the SBR Creator.
// Copy source only to the temporary upstream checkout; no duplicate implementation.
for (const name of ["layer-pipeline.ts","atlas-plan.mjs","upstream/auto-rig-image.ts"]) {
 const source=fileURLToPath(new URL("../iki-creator/"+name,import.meta.url));
 const destination=resolve(base,"src",name);
 if(name.startsWith("upstream/")) mkdirSync(resolve(base,"src/upstream"),{recursive:true});
 copyFileSync(source,destination);
}
copyFileSync(resolve(base,"src/sbr-limits.mjs"),resolve(base,"src/limits.mjs"));
copyFileSync(resolve(base,"src/sbr-limits.d.mts"),resolve(base,"src/limits.d.mts"));
writeFileSync(resolve(base,"src/atlas-plan.d.mts"),`import type {LayerSetMeasurement,AtlasSource} from "@ikijs/editor";
export function atlasPlan(layers:LayerSetMeasurement["layers"],partIds:(role:string)=>readonly string[]): {sources:AtlasSource[];owners:Map<string,string>};
export function atlasBudget(layout:{pageWidth:number;pageHeight:number},side:number,pixels:number):number;
`);
function patch(path,edits){
 const full=resolve(base,path);let s=readFileSync(full,"utf8");
 for(const [from,to] of edits){
  if(s.split(from).length!==2)throw Error("Upstream patch anchor mismatch: "+path+" / "+from);
  s=s.replace(from,to);
 }
 writeFileSync(full,s);
}
writeFileSync(resolve(base,"src/sbr-model-import.ts"),`import { EditorDocument } from "@ikijs/editor";
import { loadIkiModel } from "@ikijs/format";
import { useEditorStore } from "./store";

const MAX = 32 * 1024 * 1024;
// The native SBR library uses embedded PNG textures. Do not fetch remote files
// or relax the existing Creator's model, texture and pixel budgets.
export async function openSbrModel(file: File): Promise<void> {
  const before = useEditorStore.getState();
  if (before.importing || file.size < 1 || file.size > MAX)
    throw Error("Model busy or exceeds 32 MiB");
  const model = validateSbrModel(await file.text());
  adoptSbrModel(model, before);
}

export function validateSbrModel(raw: string, native = false) {
  if (new TextEncoder().encode(raw).length > MAX) throw Error("Model exceeds 32 MiB");
  const model = loadIkiModel(raw);
  if (model.canvas.width > 4096 || model.canvas.height > 4096 || model.parameters.length > 256 || !model.parts.length || (native && !(model.textures?.length))) throw Error("Invalid model envelope");
  if (model.parts.length > 128 || (model.textures?.length ?? 0) > 8)
    throw Error("Model complexity exceeds SBR limits");
  let pixels = 0;
  for (const texture of model.textures ?? []) {
    if (!texture.source.startsWith("data:image/png;base64,"))
      throw Error("Only embedded PNG textures are supported");
    const header = atob(texture.source.slice("data:image/png;base64,".length, "data:image/png;base64,".length + 32));
    const bytes = Uint8Array.from(header, c => c.charCodeAt(0));
    const view = new DataView(bytes.buffer);
    if (bytes.length < 24 || view.getUint32(0) !== 0x89504e47 ||
        view.getUint32(4) !== 0x0d0a1a0a || view.getUint32(8) !== 13 || view.getUint32(12) !== 0x49484452)
      throw Error("Invalid PNG header");
    const width = view.getUint32(16), height = view.getUint32(20);
    if (!width || !height || width > 4096 || height > 4096 ||
        (pixels += width * height) > 32_000_000)
      throw Error("Embedded PNG pixel budget exceeded");
  }
  return model;
}

export function adoptSbrModel(model: ReturnType<typeof loadIkiModel>, before: ReturnType<typeof useEditorStore.getState>) {
  const doc = new EditorDocument(model);
  const current = useEditorStore.getState();
  if (current.doc !== before.doc || current.revision !== before.revision ||
      current.importSeq !== before.importSeq || current.importing)
    throw Error("Document changed during import; open again");
  current.prepareForExport();
  const old = useEditorStore.getState();
  useEditorStore.setState({
    doc, partTextures: {}, params: {}, selectedPartId: null,
    selectedDeformerId: null, gridEditMode: false, capture: null,
    atlasError: null, generatorError: null, editError: null, exportError: null,
    revision: old.revision + 1, importSeq: old.importSeq + 1,
  });
  for (const texture of Object.values(old.partTextures)) texture.bitmap.close();
}
`);

writeFileSync(resolve(base,"src/sbr-import-policy.ts"),"import { LIMITS, checkSelection, pngSize, checkPixels } from \"./sbr-limits.mjs\";\nexport async function preflightNativePng(files: File[]) {\n  checkSelection(files);\n  let pixels=0, dims=\"\";\n  for (const f of files) {\n    const [w,h]=pngSize(await f.slice(0,33).arrayBuffer());\n    pixels=checkPixels(pixels,w,h);\n    const key=w+\"x\"+h;\n    if (dims && key!==dims) throw Error(\"Layer canvas dimensions differ\");\n    dims=key;\n  }\n}\nexport async function readNativeLayers(response: Response): Promise<File[]> {\n  const cap=44*1024*1024;\n  if (!response.ok || !response.body) throw Error(\"Local layer bundle unavailable\");\n  const reader=response.body.getReader();\n  const decoder=new TextDecoder(\"utf-8\",{fatal:true});\n  let raw=\"\", total=0;\n  try {\n    while (true) {\n      const {value,done}=await reader.read();\n      if (done) break;\n      total+=value.byteLength;\n      if (total>cap) throw Error(\"Layer bundle exceeds budget\");\n      raw+=decoder.decode(value,{stream:true});\n    }\n    raw+=decoder.decode();\n  } finally { await reader.cancel().catch(()=>{}); reader.releaseLock(); }\n  const bundle=JSON.parse(raw);\n  if (bundle?.format!==\"sbrlayers/1\" || !Array.isArray(bundle.layers) ||\n      !bundle.layers.length || bundle.layers.length>LIMITS.layers) throw Error(\"Invalid layer bundle\");\n  let encoded=0;\n  const names=new Set<string>(), files:File[]=[];\n  for (const l of bundle.layers) {\n    if (typeof l?.name!==\"string\" || !/^[A-Za-z0-9_]+[.]png$/.test(l.name) ||\n        names.has(l.name) || typeof l.png!==\"string\" || l.png.length>LIMITS.file*1.4 ||\n        (encoded+=l.png.length)>cap) throw Error(\"Invalid layer payload\");\n    names.add(l.name);\n    files.push(new File([Uint8Array.from(atob(l.png),c=>c.charCodeAt(0))],l.name,{type:\"image/png\"}));\n  }\n  await preflightNativePng(files);\n  return files;\n}\n");
writeFileSync(resolve(base,"src/sbr-native.ts"),`import { useEditorStore } from "./store";
import { validateSbrModel } from "./sbr-model-import";
import { readNativeLayers } from "./sbr-import-policy";
import type { IkiPlayer } from "@ikijs/engine";

export const androidHost = new URLSearchParams(location.search).get("host") === "android";
let snapshot: Uint8Array | undefined;
let player: IkiPlayer | null = null;
let paused = false;
let readyRevision = -1;
let nativeImportBusy = false;
export function bindSbrPlayer(value: IkiPlayer | null) {
  player = value;
  readyRevision = -1;
  if (player && paused) player.stop();
}
export function markSbrPreview(revision: number) { readyRevision = revision; }
export function sbrIsPaused() { return paused; }
if (androidHost) {
  Object.assign(window, {
    sbrIkiExportBegin: () => {
      snapshot = undefined;
      const state = useEditorStore.getState();
      if (paused || nativeImportBusy || state.importing || state.revision !== readyRevision || state.capture) return 0;
      try {
        const raw = state.doc.serialize();
        validateSbrModel(raw, true);
        snapshot = new TextEncoder().encode(raw);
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
    sbrIkiExportEnd: () => { snapshot = undefined; },
    sbrIkiImportNativePsd: () => {
      if (nativeImportBusy || useEditorStore.getState().importing) return false;
      nativeImportBusy=true;
      const before=useEditorStore.getState();
      void (async()=>{
        try {
          const files=await readNativeLayers(await fetch("./local-layers",{cache:"no-store"}));
          const current=useEditorStore.getState();
          if (current.doc!==before.doc || current.revision!==before.revision || current.importSeq!==before.importSeq || current.importing) throw Error("Document changed during import");
          await current.importLayerSet(files);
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
  window.addEventListener("pagehide", () => { snapshot = undefined; paused = true; player?.stop(); });
}
`);
writeFileSync(resolve(base,"src/sbr-bounded-rig.ts"),"import { EditorDocument, generateIkiFromLayerSet, EDITOR_VERSION, SHUT_BY } from \"@ikijs/editor\";\nimport { checkFolds } from \"@ikijs/engine\";\nimport { measureFiles, createSharedAtlas } from \"./layer-pipeline\";\nimport { pngSize } from \"./sbr-limits.mjs\";\nimport { preflightNativePng } from \"./sbr-import-policy\";\nimport { validateSbrModel } from \"./sbr-model-import\";\n\nexport async function createBoundedDocument(files:File[], status:(s:string)=>void) {\n  await preflightNativePng(files);\n  const [w,h]=pngSize(await files[0].slice(0,33).arrayBuffer());\n  const measured=await measureFiles(files,w,h,status);\n  const byRole=new Map(measured.layers.map(l=>[l.role,l.bbox]));\n  const face=byRole.get(\"face\"),left=byRole.get(\"eye_L\"),right=byRole.get(\"eye_R\");\n  if(face&&left&&right) {\n    const center=(r:{x:number;w:number})=>r.x+r.w/2;\n    if(center(left)<=center(right)) throw Error(\"Eye sides reversed: character left is screen right\");\n    for(const eye of [left,right]) if(center(eye)<face.x-face.w*.2 || center(eye)>face.x+face.w*1.2 ||\n        eye.y+eye.h/2<face.y-face.h*.2 || eye.y+eye.h/2>face.y+face.h*1.2) throw Error(\"Eye outside face\");\n  }\n  const model=generateIkiFromLayerSet(measured.layers,{width:w,height:h},measured.turnOptions);\n  model.generator={tool:\"SBR Iki Editor\",rigger:\"@ikijs/editor@\"+EDITOR_VERSION};\n  const doc=new EditorDocument(model);\n  const atlas=await createSharedAtlas(files,measured,status);\n  doc.applyAtlas(atlas);\n  const candidate=validateSbrModel(doc.serialize(),true);\n  const poses:{name:string;values:Record<string,number>}[]=[{name:\"rest\",values:{}}];\n  for(const p of candidate.parameters) if(p.min!==p.max) poses.push({name:p.id+\":min\",values:{[p.id]:p.min}},{name:p.id+\":max\",values:{[p.id]:p.max}});\n  if(poses.length>640) throw Error(\"Pose review exceeds budget\");\n  const report=checkFolds(candidate,{poses,expected:(target,_,value)=>target.kind===\"part\"&&SHUT_BY.has(target.id)&&value(SHUT_BY.get(target.id)!)<=0.001});\n  if(report.offenders.length) throw Error(\"Mesh quality gate: \"+report.offenders.length+\" abnormal targets\");\n  return doc;\n}\n");
patch("src/store.ts",[
 ["    importLayerSet: async (files) => {","    importLayerSet: async (files) => {\n      if (new URLSearchParams(location.search).get(\"host\")===\"android\") {\n        if(get().importing) return;\n        clearCapture();\n        const before=get(), seq=before.importSeq+1;\n        set({importSeq:seq,importing:true,generatorError:null});\n        try {\n          const doc=await createBoundedDocument(files,()=>{});\n          const current=get();\n          if(current.importSeq!==seq || current.doc!==before.doc || current.revision!==before.revision || current.capture)\n            throw Error(\"Document changed during import\");\n          const old=current.partTextures;\n          set({doc,partTextures:{},params:{},selectedPartId:null,selectedDeformerId:null,gridEditMode:false,capture:null,\n            atlasError:null,generatorError:null,editError:null,exportError:null,revision:current.revision+1});\n          for(const t of Object.values(old)) t.bitmap.close();\n        } catch(error) {\n          if(get().importSeq===seq) set({generatorError:String(error)});\n        } finally {\n          if(get().importSeq===seq) set({importing:false});\n        }\n        return;\n      }"],
 ["      get().doc.applyAtlas(input);","      // A loaded or shared atlas has no decoded per-part side-table. Never discard unrelated committed textures.\n      if(get().doc.getModel().parts.some(p=>p.texture && !get().partTextures[p.id])) throw Error(\"Atlas contains committed textures; edit source layers before repacking\");\n      get().doc.applyAtlas(input);"],
 ['import { create } from "zustand";','import { create } from "zustand";\nimport { preflightNativePng } from "./sbr-import-policy";\nimport { validateSbrModel } from "./sbr-model-import";\nimport { createBoundedDocument } from "./sbr-bounded-rig";'],
 ['      const decodedBitmaps: ImageBitmap[] = [];','      const decodedBitmaps: ImageBitmap[] = [];'],
 ['      try {\n        // Decode into a flat ARRAY','      try {\n        if (new URLSearchParams(location.search).get("host")==="android") await preflightNativePng(files);\n        // Decode into a flat ARRAY'],
 ['        // Atomic commit: snapshot old side-table bitmaps before overwriting.','        if (new URLSearchParams(location.search).get("host")==="android") validateSbrModel(doc.serialize(),true);\n        // Atomic commit: snapshot old side-table bitmaps before overwriting.']
]);
patch("src/Preview.tsx",[
 ['import { GridOverlay } from "./GridOverlay";','import { GridOverlay } from "./GridOverlay";\nimport { bindSbrPlayer, sbrIsPaused } from "./sbr-native";'],
 ['    playerRef.current = player;\n    player.start();','    playerRef.current = player;\n    bindSbrPlayer(player);\n    if (!sbrIsPaused()) player.start();'],
 ['      player.destroy();','      bindSbrPlayer(null);\n      player.destroy();'],
 ['      motion.update(performance.now());','      if (!sbrIsPaused()) motion.update(performance.now());']
]);
patch("src/useReloadPreview.ts",[
 ['import { useEditorStore } from "./store";','import { useEditorStore } from "./store";\nimport { markSbrPreview } from "./sbr-native";'],
 ['      await player.load(model);','      markSbrPreview(-1);\n      const result = await player.load(model);\n      if (result.superseded || result.failedTextures.length) throw Error("Preview texture load failed");'],
 ['    setLoaded();','    if (useEditorStore.getState().revision === store.revision) markSbrPreview(store.revision);\n    setLoaded();']
]);

patch("src/App.tsx",[
 ['import { Inspector } from "./Inspector";','import { Inspector } from "./Inspector";\\nimport { openSbrModel } from "./sbr-model-import";\\nimport { androidHost } from "./sbr-native";'.replaceAll("\\n","\n")],
 ['<div style={{ display: "flex", flex: 1, overflow: "hidden" }}>','<div className="sbr-editor-shell" style={{ display: "flex", flex: 1, overflow: "hidden" }}>'],
 ['          onClick={handleExport}', '          hidden={androidHost}\n          onClick={handleExport}'],
 ['        <PartsTree />',`        <label className="sbr-open">Open .iki model
          <input aria-label="Open .iki model" type="file" accept=".iki,application/json"
            onChange={async (event) => {
              const file = event.currentTarget.files?.[0];
              event.currentTarget.value = "";
              if (!file || !window.confirm("Replace the current editor workspace? Export unsaved changes first.")) return;
              try { await openSbrModel(file); }
              catch (e) { useEditorStore.getState().setExportError(String(e)); }
            }} />
        </label>
        <PartsTree />`]
]);
patch("index.html",[
 ["<title>Iki editor — auto-rig PNG or PSD layers in the browser</title>","<title>SBR · Iki Editor integration preview</title>"],
 ["    </style>",`      .sbr-editor-shell { min-width:0; }
      .sbr-editor-shell > aside { box-sizing:border-box; flex-shrink:0; }
      .sbr-editor-shell > aside:first-child { background:#241936 !important; }
      .sbr-open { display:flex; flex-direction:column; gap:6px; margin-bottom:16px; color:#fff; font-size:13px; }
      .sbr-open input { max-width:100%; color:#fff; }
      .sbr-editor-shell button { min-height:34px; }
      .sbr-editor-shell button:focus-visible, .sbr-editor-shell input:focus-visible { outline:2px solid #bca2ff; outline-offset:2px; }
      @media (max-width:760px) {
        .sbr-editor-shell { flex-direction:column; overflow-y:auto !important; }
        .sbr-editor-shell > aside { width:100% !important; max-height:35vh; }
        .sbr-editor-shell > main { min-height:420px; flex:none !important; }
      }
    </style>`]
]);
copyFileSync(resolve(root,"LICENSE"),resolve(base,"SBR-IKI-LICENSE.txt"));
console.log("Prepared original Iki editor with native host adapter at matching core pin. No APK changes.");
