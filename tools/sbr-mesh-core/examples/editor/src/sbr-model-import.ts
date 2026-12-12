import { EditorDocument } from "@ikijs/editor";
import { LIMITS, utf8Length, validateModelEnvelope } from "./sbr-limits.mjs";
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
  if (utf8Length(raw) > MAX) throw Error("Model exceeds 32 MiB");
  const model = loadIkiModel(raw);
  validateModelEnvelope(model,native);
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
