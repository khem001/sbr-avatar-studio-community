import { EditorDocument, type LocalTextureAsset } from "@ikijs/editor";
import { LIMITS, utf8Length, validateModelEnvelope, validateGeometryEnvelope, splitTextureBudget } from "./sbr-limits.mjs";
import { loadIkiModel, parseIkiModel } from "@ikijs/format";
import { useEditorStore } from "./store";

const MAX = LIMITS.model;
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
  if (utf8Length(raw) > MAX) throw Error("Model exceeds 32 MiB");
  const model = loadIkiModel(raw);
  validateModelEnvelope(model,native);
  return model;
}

// The native reader already enforces the UTF-8 byte cap before JSON.parse.
 // Validate that same parsed object, rather than parse a potentially
 // large legacy Base64 model a second time. Embedded-only parser unchanged.
export function validateParsedNativeModel(parsed:unknown){
  const model=parseIkiModel(parsed);
  validateModelEnvelope(model,true);
  return model;
}

export function validateSbrDocument(doc:EditorDocument,native=false){
  const model=doc.toIkiModel();
  const high=!!model.textures?.some(t=>doc.localTexture(t.source))&&new URLSearchParams(location.search).get("ramTier")==="high";
  const budget=splitTextureBudget(high);
  validateGeometryEnvelope(model,native,budget);
  let pixels=0,bytes=0;
  for(const texture of model.textures??[]){
    const asset=doc.localTexture(texture.source);
    if(asset){pixels+=asset.width*asset.height;bytes+=asset.blob.size;}
    else{
      const prefix="data:image/png;base64,";
      if(!texture.source.startsWith(prefix))throw Error("Unsupported texture");
      const header=Uint8Array.from(atob(texture.source.slice(prefix.length,prefix.length+32)),c=>c.charCodeAt(0)),d=new DataView(header.buffer);
      if(header.length<24||d.getUint32(0)!==0x89504e47||d.getUint32(4)!==0x0d0a1a0a||d.getUint32(8)!==13||d.getUint32(12)!==0x49484452)throw Error("Invalid PNG header");
      const w=d.getUint32(16),h=d.getUint32(20);
      if(!w||!h||w>LIMITS.atlas||h>LIMITS.atlas)throw Error("PNG dimensions");
      pixels+=w*h;bytes+=Math.floor((texture.source.length-prefix.length)*3/4);
    }
    if(pixels>budget.pixels||bytes>256*1024*1024)throw Error("Texture budget");
  }
  // Geometry size measured separately: no full embedded JSON serialization.
  const geometry={...model,textures:model.textures?.map(t=>({source:doc.localTexture(t.source)?t.source:"embedded"}))};
  if(utf8Length(JSON.stringify(geometry))>LIMITS.model)throw Error("Geometry budget");
  return model;
}
export function adoptSbrModel(model: ReturnType<typeof loadIkiModel>, before: ReturnType<typeof useEditorStore.getState>, assets:readonly LocalTextureAsset[]=[]){
  const doc = new EditorDocument(model,assets);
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
