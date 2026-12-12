/**
 * App-side (DOM) helpers for the auto-rig import flow.
 *
 * DOM is allowed here (canvas / getImageData / ImageBitmap). Pure engine logic
 * lives in @ikijs/editor; this file only handles the pixel-level work that
 * requires a browser canvas.
 */

// Only the DOM pixel read is needed by SBR's sequential layer pipeline.
// Upstream MIT notice retained in this directory.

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

  const ctx = canvas.getContext("2d");
  if (ctx === null) {
    throw new Error("auto-rig: bitmapRgba: could not obtain 2d canvas context");
  }

  try {
    ctx.drawImage(bitmap, 0, 0);
    return ctx.getImageData(0, 0, width, height).data;
  } finally {
    canvas.width = canvas.height = 0;
  }
}
