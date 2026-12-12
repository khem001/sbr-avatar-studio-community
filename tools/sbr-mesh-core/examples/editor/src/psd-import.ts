// PSD layer pixels are stored at their layer bounds (top/left/right/bottom) per
// the PSD spec — not at canvas origin. compositeLayerPixels places them onto a
// full-document-sized canvas so the shared equal-canvas-size check passes
// and the layer's position is preserved in the output bitmap.

import { readPsd } from "ag-psd";
import { LIMITS, inputBudget } from "./sbr-limits.mjs";
import { parseLayerRoles } from "@ikijs/editor";

/**
 * Composites a single PSD layer's pixel data onto a blank full-document canvas.
 *
 * @param layerData - Raw RGBA pixels for the layer, stored at layer bounds.
 *   Only the 8-bit subset of ag-psd's PixelArray union is accepted here;
 *   non-8-bit documents are rejected upstream (by a later task's header guard)
 *   so they never reach this function.
 * @param layerW - Width of the layer rectangle in pixels.
 * @param layerH - Height of the layer rectangle in pixels.
 * @param left   - Left edge of the layer rectangle in document coordinates.
 * @param top    - Top edge of the layer rectangle in document coordinates.
 * @param docW   - Full document width in pixels.
 * @param docH   - Full document height in pixels.
 * @returns A new Uint8ClampedArray of length docW * docH * 4 (RGBA, all zeros
 *   outside the layer's intersection with the document canvas).
 */
export function compositeLayerPixels(
  layerData: Uint8ClampedArray | Uint8Array,
  layerW: number,
  layerH: number,
  left: number,
  top: number,
  docW: number,
  docH: number,
): Uint8ClampedArray {
  const out = new Uint8ClampedArray(docW * docH * 4);

  if (layerW === 0 || layerH === 0) {
    return out;
  }

  // Destination rect (document coordinates, clamped to doc bounds)
  const dxStart = Math.max(0, left);
  const dyStart = Math.max(0, top);
  const dxEnd = Math.min(docW, left + layerW);
  const dyEnd = Math.min(docH, top + layerH);

  // Empty intersection — layer is fully outside the document
  if (dxEnd <= dxStart || dyEnd <= dyStart) {
    return out;
  }

  // Source offset: if left < 0 we skip the first (-left) columns in layerData,
  // and similarly for top < 0.
  const sxOffset = dxStart - left; // >= 0
  const syOffset = dyStart - top; // >= 0

  const copyW = dxEnd - dxStart; // number of pixels per row to copy

  for (let row = 0; row < dyEnd - dyStart; row++) {
    const sy = syOffset + row;
    const dy = dyStart + row;
    const srcRowStart = (sy * layerW + sxOffset) * 4;
    const dstRowStart = (dy * docW + dxStart) * 4;
    out.set(
      layerData.subarray(srcRowStart, srcRowStart + copyW * 4),
      dstRowStart,
    );
  }

  return out;
}

// ---------------------------------------------------------------------------
// Header guard
// ---------------------------------------------------------------------------

/**
 * Reads the fixed 26-byte PSD/PSB file header from a raw ArrayBuffer.
 * All multi-byte fields are big-endian (per the PSD spec).
 *
 * Offsets (verified against ag-psd psdReader.js):
 *   0–3   signature (ASCII "8BPS")
 *   4–5   version uint16  (1 = PSD, 2 = PSB)
 *   6–11  reserved (skipped)
 *   12–13 channels uint16
 *   14–17 height uint32
 *   18–21 width uint32
 *   22–23 bitsPerChannel uint16
 *   24–25 colorMode uint16
 */
export function parsePsdHeader(buffer: ArrayBuffer): {
  version: number;
  channels: number;
  width: number;
  height: number;
  bitsPerChannel: number;
  colorMode: number;
} {
  if (buffer.byteLength < 26) {
    throw new Error(
      `psd import: file too small to be a valid PSD (${buffer.byteLength} bytes, need >= 26)`,
    );
  }

  const view = new DataView(buffer);

  // Signature: bytes 0–3 must be ASCII "8BPS"
  const sig = String.fromCharCode(
    view.getUint8(0),
    view.getUint8(1),
    view.getUint8(2),
    view.getUint8(3),
  );
  if (sig !== "8BPS") {
    throw new Error(`psd import: not a PSD file (bad signature "${sig}")`);
  }

  return {
    version: view.getUint16(4, false),
    channels: view.getUint16(12, false),
    height: view.getUint32(14, false),
    width: view.getUint32(18, false),
    bitsPerChannel: view.getUint16(22, false),
    colorMode: view.getUint16(24, false),
  };
}

// ---------------------------------------------------------------------------
// Document validation
// ---------------------------------------------------------------------------

// ColorMode enum names for human-readable error messages.
const COLOR_MODE_NAMES: Record<number, string> = {
  0: "Bitmap",
  1: "Grayscale",
  2: "Indexed",
  3: "RGB",
  4: "CMYK",
  7: "Multichannel",
  8: "Duotone",
  9: "Lab",
};

/**
 * Validates a parsed PSD header against the constraints this import path
 * supports. Throws a descriptive error for any unsupported document property.
 */
export function validatePsdHeader(header: {
  version: number;
  width: number;
  height: number;
  bitsPerChannel: number;
  colorMode: number;
}): void {
  if (header.version !== 1) {
    throw new Error(
      `psd import: document: unsupported PSD version ${header.version}; PSB (version 2) is not supported`,
    );
  }

  if (header.colorMode !== 3) {
    const modeName = COLOR_MODE_NAMES[header.colorMode];
    const modeLabel =
      modeName !== undefined
        ? `${modeName} (${header.colorMode})`
        : String(header.colorMode);
    throw new Error(
      `psd import: document: unsupported color mode ${modeLabel}; only RGB is supported`,
    );
  }

  if (header.bitsPerChannel !== 8) {
    throw new Error(
      `psd import: document: unsupported bit depth ${header.bitsPerChannel}; only 8-bit is supported`,
    );
  }

  const budget=inputBudget(false);
  if (!header.width||!header.height||header.width>budget.side||header.height>budget.side)throw Error("psd import: document dimensions exceed the shared input budget");
}

// ---------------------------------------------------------------------------
// Layer selection
// ---------------------------------------------------------------------------

/**
 * Structural mirror of ag-psd's Layer interface, limited to the fields this
 * import path inspects. Using the full 4-member PixelArray union is required
 * so that real ag-psd Layer objects are assignable here — TypeScript does not
 * narrow imageData.data based on the header's bitsPerChannel guard.
 * The 8-bit narrowing happens later inside the DOM wrapper.
 */
export interface PsdLayerLike {
  name?: string;
  left?: number;
  top?: number;
  right?: number;
  bottom?: number;
  hidden?: boolean;
  opacity?: number;
  blendMode?: string;
  clipping?: boolean;
  children?: PsdLayerLike[];
  imageData?: {
    data: Uint8ClampedArray | Uint8Array | Uint16Array | Float32Array;
    width: number;
    height: number;
  };
  // Special-layer markers (LayerAdditionalInfo subset)
  effects?: unknown;
  text?: unknown;
  vectorFill?: unknown;
  vectorStroke?: unknown;
  vectorMask?: unknown;
  vectorOrigination?: unknown;
  adjustment?: unknown;
  placedLayer?: unknown;
  sectionDivider?: unknown;
  // Pixel-mask fields from LayerAdditionalInfo (ag-psd v30.1.1)
  mask?: unknown;
  realMask?: unknown;
}

/**
 * Iterates top-level PSD layers and returns only those that are importable as
 * plain raster layers. Throws on the first unsupported layer encountered.
 *
 * Groups, hidden layers, clipping masks, non-normal blend modes, partial
 * opacity, and all special layer types are rejected. Duplicate names are NOT
 * deduped here — that responsibility belongs to the downstream parseLayerRoles.
 */
export function selectImportableLayers(
  children: PsdLayerLike[],
): { name: string; layer: PsdLayerLike }[] {
  const result: { name: string; layer: PsdLayerLike }[] = [];

  for (const layer of children) {
    const rawName = layer.name ?? "";
    const label = rawName.length > 0 ? `"${rawName}"` : '"(unnamed)"';

    // Groups / folders
    if (layer.children !== undefined) {
      throw new Error(
        `psd import: layer ${label}: groups/folders are not supported in this slice`,
      );
    }

    if (layer.hidden === true) {
      throw new Error(
        `psd import: layer ${label}: hidden layers are not supported`,
      );
    }

    if (layer.clipping === true) {
      throw new Error(
        `psd import: layer ${label}: clipping layers are not supported`,
      );
    }

    if (layer.blendMode !== undefined && layer.blendMode !== "normal") {
      throw new Error(
        `psd import: layer ${label}: unsupported blend mode "${layer.blendMode}"; only normal is supported`,
      );
    }

    if (layer.opacity !== undefined && layer.opacity !== 1) {
      throw new Error(
        `psd import: layer ${label}: unsupported opacity ${layer.opacity}; only fully-opaque layers are supported`,
      );
    }

    // Special-layer markers — checked explicitly so a text layer WITH cached
    // imageData is still rejected via its marker, not allowed through.
    if (layer.text) {
      throw new Error(
        `psd import: layer ${label}: text layers are not supported`,
      );
    }
    if (layer.placedLayer) {
      throw new Error(
        `psd import: layer ${label}: smart-object layers are not supported`,
      );
    }
    if (
      layer.vectorFill ||
      layer.vectorStroke ||
      layer.vectorMask ||
      layer.vectorOrigination
    ) {
      throw new Error(
        `psd import: layer ${label}: vector/shape layers are not supported`,
      );
    }
    if (layer.adjustment) {
      throw new Error(
        `psd import: layer ${label}: adjustment layers are not supported`,
      );
    }
    if (layer.effects) {
      throw new Error(
        `psd import: layer ${label}: layer effects are not supported`,
      );
    }
    if (layer.sectionDivider) {
      throw new Error(
        `psd import: layer ${label}: groups/folders are not supported in this slice`,
      );
    }
    if (layer.mask) {
      throw new Error(
        `psd import: layer ${label}: layer masks are not supported`,
      );
    }
    if (layer.realMask) {
      throw new Error(
        `psd import: layer ${label}: layer masks are not supported`,
      );
    }

    // Must have actual pixel data
    if (
      !layer.imageData ||
      layer.imageData.width === 0 ||
      layer.imageData.height === 0
    ) {
      throw new Error(
        `psd import: layer ${label}: is not a raster layer (no pixel data)`,
      );
    }

    const name = rawName.length > 0 ? rawName : "(unnamed)";
    result.push({ name, layer });
  }

  return result;
}

// ---------------------------------------------------------------------------
// Budget helpers
// ---------------------------------------------------------------------------

/**
 * Returns the total pixel count for decoding `layerCount` layers from a
 * document of `docW × docH`. Each layer allocates one full-canvas RGBA buffer.
 * Exported so unit tests can verify the budget arithmetic without DOM APIs.
 */
export function totalDecodedPixels(
  docW: number,
  docH: number,
  layerCount: number,
): number {
  return docW * docH * layerCount;
}

// ---------------------------------------------------------------------------
// DOM wrapper — aligned PNG encoding (browser only)
// ---------------------------------------------------------------------------

/** Decode supported raster PSD into aligned PNG files for the one rig pipeline.
 * ag-psd still owns decoded source rasters, bounded before full decode.
 * Composite and encode only one full-canvas layer at a time.
 */
export async function decodePsdLayers(file:File):Promise<File[]> {
  try {
    if(file.size<26||file.size>LIMITS.file)throw Error("psd import: file exceeds size budget");
    const buffer=await file.arrayBuffer();

    // Header guard runs BEFORE ag-psd decodes any layer pixels; this rejects
    // bad signature / PSB / non-RGB / non-8-bit / oversize cheaply upfront.
    const header = parsePsdHeader(buffer);
    validatePsdHeader(header);

    // Metadata preflight: read layer tree WITHOUT pixel data (skipLayerImageData)
    // so we can reject groups and apply the total-pixel budget before the
    // expensive full decode. Groups are rejected here first — this ensures no
    // nested-layer memory spike and makes the top-level count accurate for the
    // budget check. Full selectImportableLayers is not run here because its
    // empty-raster check requires imageData which is intentionally skipped.
    const meta = readPsd(buffer, {
      skipLayerImageData: true,
      skipCompositeImageData: true,
      skipThumbnail: true,
      skipLinkedFilesData: true,
    });
    for (const entry of meta.children ?? []) {
      // Detect groups/folders the same way selectImportableLayers does: presence
      // of `children` on the entry. Reject before the full pixel decode fires.
      if (entry.children !== undefined) {
        const rawName = entry.name ?? "";
        const label = rawName.length > 0 ? `"${rawName}"` : '"(unnamed)"';
        throw new Error(
          `psd import: layer ${label}: groups/folders are not supported in this slice`,
        );
      }
    }
    // With groups rejected, top-level count is the accurate importable-candidate
    // count — no nested layers can inflate the real allocation.
    const conservativeLayerCount = meta.children?.length ?? 0;
    const preflightPixels = totalDecodedPixels(
      meta.width,
      meta.height,
      conservativeLayerCount,
    );
    const budget=inputBudget(false);
    if(meta.width!==header.width||meta.height!==header.height||conservativeLayerCount<1||conservativeLayerCount>LIMITS.layers||preflightPixels>budget.pixels)
      throw Error("psd import: layer count or pixel budget exceeded");
    const pngName=(name:string)=>/\.png$/i.test(name)?name:name+".png";
    parseLayerRoles((meta.children??[]).map(layer=>pngName(layer.name??"")));
    let rasterPixels=0;
    for(const layer of meta.children??[]){
      const w=(layer.right??0)-(layer.left??0),h=(layer.bottom??0)-(layer.top??0);
      if(!Number.isSafeInteger(w)||!Number.isSafeInteger(h)||w<1||h<1||w>budget.side||h>budget.side||(rasterPixels+=w*h)>budget.pixels)
        throw Error("psd import: raster bounds exceed shared budget");
    }

    const psd = readPsd(buffer, {
      useImageData: true,
      skipCompositeImageData: true,
      skipThumbnail: true,
      skipLinkedFilesData: true,
    });

    const selected = selectImportableLayers(psd.children ?? []);
    if (selected.length === 0) {
      throw new Error("psd import: no importable raster layers found");
    }

    if(psd.width!==header.width||psd.height!==header.height||selected.length!==conservativeLayerCount)
      throw Error("psd import: decoded structure changed");
    const out:File[]=[];
    let encoded=0;
    for(const {name,layer} of selected){
      const {data,width,height}=layer.imageData!;
      if(!(data instanceof Uint8ClampedArray||data instanceof Uint8Array)||width<1||height<1||width>budget.side||height>budget.side||data.length!==width*height*4)
        throw Error("psd import: invalid 8-bit raster "+name);
      const full=compositeLayerPixels(data,width,height,layer.left??0,layer.top??0,psd.width,psd.height);
      const canvas=document.createElement("canvas");canvas.width=psd.width;canvas.height=psd.height;
      try{
        const ctx=canvas.getContext("2d");
        if(!ctx)throw Error("psd import: canvas unavailable");
        ctx.putImageData(new ImageData(new Uint8ClampedArray(full.buffer as ArrayBuffer,full.byteOffset,full.length),psd.width,psd.height),0,0);
        const blob=await new Promise<Blob>((resolve,reject)=>canvas.toBlob(b=>b?resolve(b):reject(Error("PSD PNG encoding failed")),"image/png"));
        if(blob.size<1||blob.size>LIMITS.file||(encoded+=blob.size)>LIMITS.total)throw Error("psd import: encoded layers exceed budget");
        out.push(new File([blob],pngName(name),{type:"image/png"}));
      }finally{canvas.width=canvas.height=0;}
    }
    return out;
  } catch (e) {
    // Outer catch: add "psd import: " prefix to raw third-party throws.
    // Already-prefixed errors (header guard, selectImportableLayers, inner
    // loop's typed throws) pass through unchanged.
    const msg = e instanceof Error ? e.message : String(e);
    if (msg.startsWith("psd import:")) {
      throw e;
    }
    throw new Error(`psd import: ${msg}`);
  }
}
