// Shared DOM pixel reader for the sequential SBR layer pipeline.
// Derived from Iki (MIT); notice retained at the core root.
/**
 * Rasterize a bitmap and return its straight-alpha RGBA, stride 4, top-left
 * origin — the pixels `createLayerSetMeasurer` measures.
 *
 * Throws if the 2d canvas context is unavailable.
 */
export function bitmapRgba(bitmap: ImageBitmap): Uint8ClampedArray {
  const { width, height } = bitmap;

  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;

  try {
    // This canvas is read back once, never used as a GPU render target.
    const ctx = canvas.getContext("2d",{willReadFrequently:true});
    if (ctx === null) {
      throw new Error("auto-rig: bitmapRgba: could not obtain 2d canvas context");
    }
    ctx.drawImage(bitmap, 0, 0);
    return ctx.getImageData(0, 0, width, height).data;
  } finally {
    canvas.width = canvas.height = 0;
  }
}
