// Build-time adapter for the ORIGINAL Iki browser editor, not a new rig engine.
// Run against a disposable checkout, never against the owner's source checkout.
import {execFileSync} from "node:child_process";
import {readFileSync,writeFileSync,copyFileSync} from "node:fs";
import {resolve} from "node:path";
const root=resolve(process.argv[2]??"");
const pin="8c27475ce235d71b89983daaef537e9bbd74ac64";
const git=(...args)=>execFileSync("git",["-C",root,...args],{encoding:"utf8"}).trim();
if(!process.argv[2]||git("rev-parse","HEAD")!==pin||git("status","--porcelain")!=="") throw Error("Use a clean disposable Iki checkout at "+pin);
for(const [name,version] of Object.entries({editor:"0.41.0",engine:"0.15.0",format:"0.15.0"})){
 const pkg=JSON.parse(readFileSync(resolve(root,"packages",name,"package.json"),"utf8"));
 if(pkg.version!==version)throw Error("Unexpected Iki "+name+" version");
}
const base=resolve(root,"examples/editor");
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
  const model = loadIkiModel(await file.text());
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
        view.getUint32(4) !== 0x0d0a1a0a || view.getUint32(12) !== 0x49484452)
      throw Error("Invalid PNG header");
    const width = view.getUint32(16), height = view.getUint32(20);
    if (!width || !height || width > 8192 || height > 8192 ||
        (pixels += width * height) > 32_000_000)
      throw Error("Embedded PNG pixel budget exceeded");
  }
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
patch("src/App.tsx",[
 ['import { Inspector } from "./Inspector";','import { Inspector } from "./Inspector";\\nimport { openSbrModel } from "./sbr-model-import";'.replace("\\n","\n")],
 ['<div style={{ display: "flex", flex: 1, overflow: "hidden" }}>','<div className="sbr-editor-shell" style={{ display: "flex", flex: 1, overflow: "hidden" }}>'],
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
console.log("Prepared original Iki editor at exact matching core pin. Build in its checkout; no APK changes.");
