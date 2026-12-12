import { EditorDocument } from "@ikijs/editor";
import { LIMITS } from "./sbr-limits.mjs";
import { loadIkiModel } from "@ikijs/format";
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
  if (new TextEncoder().encode(raw).length > MAX) throw Error("Model exceeds 32 MiB");
  const model = loadIkiModel(raw);
  if (model.canvas.width > 4096 || model.canvas.height > 4096 || model.parameters.length > 256 || !model.parts.length || (native && !(model.textures?.length))) throw Error("Invalid model envelope");
  if (model.parts.length > LIMITS.parts || (model.textures?.length ?? 0) > 8)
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
