/**
 * Everything a part does besides the head turn: the blink fold, gaze, brows,
 * mouth, hair sway, and the hang of hair and the neck's stillness under a
 * roll. Each is a per-vertex warp in the part's own ±0.5 space or a binding,
 * applied before the part's turn grid, so the turn carries it. Amplitudes are
 * the profile's (`profile.ts`).
 */

import {
  StandardParameter as P,
  type IkiBinding,
  type IkiGrid2DWarp,
  type IkiMesh,
  type IkiWarp,
} from "@ikijs/format";
import {
  bh,
  bw,
  boxOfLayer,
  columnRuns,
  cx,
  cy,
  DEG,
  meshPoints,
  roundTo,
  smoothstep,
  type Box,
} from "./layout";
import { AMPLITUDE, ROLL_DEG } from "./profile";
import { eyeSharedColumns } from "./adaptive-geometry";
import { type LayerInput } from "./types";

/** Hair sway parameters' range: a physics output, in degrees of swing. */
export const SWAY_RANGE = 20;
/** The sway grows down the layer as (distance from its top)^SWAY_CURVE. */
const SWAY_CURVE = 1.4;
/** The share of a roll the long hair gives back by hanging. */
const HAIR_HANG = 0.35;
/** The share of a roll a side lock gives back by hanging from its root. */
const LOCK_HANG = 0.45;
/** Roll stops for the hang and the neck: the profile's roll (`ROLL_DEG`),
 *  which the linear blend between 0 and ±30 carries within about a pixel. */
export const Z_STOPS = [-30, 0, 30];

type Vec = [number, number];

/** A warp whose keyform at each value is the model-space displacement `f`
 *  gives each vertex (`i` its index), stored in the part's local units. */
export function localWarp(
  parameter: string,
  mesh: IkiMesh,
  box: Box,
  values: number[],
  f: (p: Vec, value: number, i: number) => Vec,
): IkiWarp {
  const pts = meshPoints(mesh, box);
  const w = bw(box);
  const h = bh(box);
  return {
    parameter,
    keyforms: values.map((value) => ({
      value,
      offsets: pts.flatMap((p, i) => {
        const [dx, dy] = f(p, value, i);
        return [roundTo(dx / w, 1e-4), roundTo(dy / h, 1e-4)];
      }),
    })),
  };
}

/** The roll AngleZ `v` gives a head that rolls `deg` at ±30, radians,
 *  CCW-positive (AngleZ is clockwise-positive, Live2D's). */
export const rollOf = (v: number, deg = ROLL_DEG): number =>
  (-v / 30) * deg * DEG;

/** How far past its own box, per side, a part's vertices can travel under
 *  its warps (each at its extremes, summed) and its translate bindings —
 *  the margin its turn grid must cover, or the engine clamps it flat. */
export interface Reach {
  left: number;
  right: number;
  bottom: number;
  top: number;
}

export function motionReach(
  warps: IkiWarp[] | undefined,
  mesh: IkiMesh | undefined,
  box: Box,
  extra: Vec = [0, 0],
  combined = false,
): Reach {
  const out: Reach = {
    left: extra[0],
    right: extra[0],
    bottom: extra[1],
    top: extra[1],
  };
  if (mesh === undefined) return out;
  const pts = meshPoints(mesh, box);
  // For coupled mouth authoring, separate warps can each stay inside
  // the crop while their sum moves the same vertex outside it. Keep
  // per-vertex displacement extrema, not just individual box overruns.
  // Including zero is conservative even when a channel's rest is not zero.
  const envelope=combined&&warps&&warps.length>1
    ?pts.map(()=>({minX:0,maxX:0,minY:0,maxY:0})):undefined;
  for (const warp of warps ?? []) {
    const local=envelope?pts.map(()=>({minX:0,maxX:0,minY:0,maxY:0})):undefined;
    let l = 0;
    let r = 0;
    let b = 0;
    let t = 0;
    for (const k of warp.keyforms) {
      pts.forEach(([x, y], i) => {
        const dx=k.offsets[2*i]*bw(box),dy=k.offsets[2*i+1]*bh(box);
        const px = x + dx;
        const py = y + dy;
        if(local){
          const q=local[i];
          q.minX=Math.min(q.minX,dx);q.maxX=Math.max(q.maxX,dx);
          q.minY=Math.min(q.minY,dy);q.maxY=Math.max(q.maxY,dy);
        }
        l = Math.max(l, box.x0 - px);
        r = Math.max(r, px - box.x1);
        b = Math.max(b, box.y0 - py);
        t = Math.max(t, py - box.y1);
      });
    }
    out.left += l;
    out.right += r;
    out.bottom += b;
    out.top += t;
    if(envelope&&local)for(let i=0;i<envelope.length;i++){
      const e=envelope[i],q=local[i];
      e.minX+=q.minX;e.maxX+=q.maxX;e.minY+=q.minY;e.maxY+=q.maxY;
    }
  }
  if(envelope)pts.forEach(([x,y],i)=>{
    const e=envelope[i];
    out.left=Math.max(out.left,extra[0]+box.x0-x-e.minX);
    out.right=Math.max(out.right,extra[0]+x+e.maxX-box.x1);
    out.bottom=Math.max(out.bottom,extra[1]+box.y0-y-e.minY);
    out.top=Math.max(out.top,extra[1]+y+e.maxY-box.y1);
  });
  return out;
}

// --- eyes ---------------------------------------------------------------------

/** How far a shut eye's line sags at its middle below its ends, over the
 *  eye's width: the lids meet along the lower lid's curve. Less reads as a
 *  ruled line; more, with the lash mirrored onto it, as a grin. */
const BLINK_SAG = 0.16;
/** Retain positive ribbon thickness even in the last part of a blink.
 *  The drawn upper lash fades out as the shut-lash variants fade in; do
 *  not flatten visible mesh triangles to near zero to hide the stroke.
 *  The authored fully open endpoint and shared closing line are unchanged. */
const LASH_KEEP: readonly [open: number, keep: number][] = [
  [0, 0.25],
  [0.1, 0.6],
  [0.25, 0.85],
  [1, 1],
];
/** The closed lash is the drawn lash's body mirrored about its own middle,
 *  this much of its thickness: a drawn shut eye's lash hangs down. */
const CLOSED_LASH_KEEP = 0.95;
/** How many opacity bindings on the eye-open parameter bring a shut lash
 *  in: it shows at (1 - open)^n, so with 6 it is under a fifth until the eye
 *  is a quarter open. Fewer, and it ghosts over a half-shut eye. */
const SHUT_LASH_FADE = 6;
/** The closed lash's mesh: a column every this many px, CLOSED_LASH_ROWS
 *  rows from the body's top to its bottom, CLOSED_LASH_SPARE px past each. */
const CLOSED_LASH_STEP = 6;
const CLOSED_LASH_ROWS = 4;
const CLOSED_LASH_SPARE = 2;

/** How far a smiling shut eye's line arches, over the eye's width: its ends
 *  this far under its middle. The closed line's sag, turned over. */
const SMILE_ARCH = 0.16;

/** The line a smiling eye shuts on, model y at model x: an arch whose middle
 *  is `travel` of the eye's height down, where the closed line's ends are,
 *  and whose ends are SMILE_ARCH of the eye's width lower (never under the
 *  eye's bottom). */
export function smileLine(eye: Box, travel: number): (x: number) => number {
  const c = cx(eye);
  const half = bw(eye) / 2;
  return (x) => {
    const u = Math.max(-1.15, Math.min(1.15, (x - c) / half));
    return Math.max(
      eye.y0,
      eye.y1 - travel * bh(eye) - SMILE_ARCH * bw(eye) * u * u,
    );
  };
}

/** The line a shut eye closes on, model y at model x: its ends `travel` of
 *  the eye's height down from its top, its middle BLINK_SAG of the eye's
 *  width lower, though never under the eye's bottom (a long, low eye would
 *  otherwise shut below its own lower lid). Past the eye's ends it rises a
 *  little further and holds. */
export function closedLine(eye: Box, travel: number): (x: number) => number {
  const c = cx(eye);
  const half = bw(eye) / 2;
  return (x) => {
    const u = Math.max(-1.15, Math.min(1.15, (x - c) / half));
    return Math.max(
      eye.y0,
      eye.y1 - travel * bh(eye) - BLINK_SAG * bw(eye) * (1 - u * u),
    );
  };
}

/** The eye white folds shut onto the closed line, the upper lid coming
 *  `travel` of the eye's height down at its ends; as its clip region closes,
 *  the iris is cut away rather than squashed. Shut, it has no height at all:
 *  any band left open shows a strip of iris under the lash. Unlike a
 *  visible eyelash, this mask deliberately has zero thickness when shut. */
export function blinkFold(
  param: string,
  mesh: IkiMesh,
  box: Box,
  travel: number,
  eye: Box = box,
): IkiWarp {
  const line = closedLine(eye, travel);
  return localWarp(param, mesh, box, [0, 1], ([x, y], v) =>
    v === 1 ? [0, 0] : [0, line(x) - y],
  );
}

/** A lower lash is visible ink, not a clipping mask. Keep a narrow
 * ribbon at closure instead of collapsing all vertices onto the line.
 * Interpolation retains positive thickness throughout blink.
 * The shared smile interaction still moves it onto the same arch.
 * The authored open pose remains exactly unchanged. */
export function lowerLashFold(
  param:string,mesh:IkiMesh,box:Box,eye:Box,travel:number,shape:LashShape,
):IkiWarp{
  const line=closedLine(eye,travel),keep=.25;
  return localWarp(param,mesh,box,[0,1],([x,y],v)=>
    v===1?[0,0]:[0,line(x)+keep*(y-shape.mid(x))-y],
  );
}

/** A lash's drawn body, in model space. */
export interface LashShape {
  /** The body's [top, bottom] at model x, or null where the lash has no
   *  paint in that column. */
  body(x: number): [number, number] | null;
  /** The body's middle at model x, carried level past its ends. */
  mid(x: number): number;
  /** The first and last model columns that hold paint. */
  x0: number;
  x1: number;
}

/**
 * The lash's body per column, off its `rowRuns`: the thickest run of its
 * paint, so a lid crease drawn apart above the lash, in the same layer, is
 * not the lash; a median over 5 columns drops a flick thinner than that. Its
 * middle is the mean of 9 columns. A lash measured without runs is its box.
 */
export function lashShape(layer: LayerInput, b: Box): LashShape {
  // The crop's columns, the first at b.x0: a canvas of odd width puts that
  // on a half px, so nothing here is rounded to a whole model x.
  const left = b.x0;
  const n = layer.bbox.w;
  const runs: ([number, number] | null)[] = Array.from(
    { length: n },
    () => null,
  );
  if (layer.rowRuns === undefined) {
    runs.fill([b.y1, b.y0]);
  } else {
    for (const [col, list] of columnRuns(layer)) {
      const [top, bottom] = list.reduce((best, run) =>
        run[1] - run[0] > best[1] - best[0] ? run : best,
      );
      runs[col - layer.bbox.x] = [b.y1 - top, b.y1 - bottom];
    }
  }
  // A layer of soft paint alone has runs for no column: its box stands in.
  if (!runs.some((r) => r !== null)) runs.fill([b.y1, b.y0]);
  const painted = runs.flatMap((r, k) => (r === null ? [] : [k]));
  // Cache the nearest painted column once. The old repeated linear
  // search made every mesh vertex scan the whole lash again.
  const nearest = new Int32Array(n);
  let cursor=0;
  for(let k=0;k<n;k++){
    while(cursor+1<painted.length&&Math.abs(painted[cursor+1]-k)<Math.abs(painted[cursor]-k))cursor++;
    nearest[k]=painted[cursor];
  }
  const at = (x: number) => Math.max(0, Math.min(n - 1, Math.floor(x - left)));
  // Small eyes need a proportionally smaller smoothing window. A
  // fixed nine-column average can flatten most of a tiny drawn arch.
  const span=painted[painted.length-1]-painted[0]+1;
  const medianRadius=Math.min(2,Math.floor(span/12));
  const smoothRadius=Math.min(4,Math.floor(span/8));
  const median = (k: number, i: 0 | 1) => {
    const v: number[] = [];
    for (let d = -medianRadius; d <= medianRadius; d++) {
      const r = runs[k + d];
      if (r) v.push(r[i]);
    }
    v.sort((p, q) => p - q);
    return v[Math.floor(v.length / 2)];
  };
  const bodies=runs.map((r,k):[number,number]|null=>r===null?null:[median(k,0),median(k,1)]);
  const midpoints=new Float64Array(n);
  for(let k=0;k<n;k++){
    let sum=0;
    for(let d=-smoothRadius;d<=smoothRadius;d++){
      const r=bodies[nearest[Math.max(0,Math.min(n-1,k+d))]]!;
      sum+=(r[0]+r[1])/2;
    }
    midpoints[k]=sum/(2*smoothRadius+1);
  }
  const body = (x: number): [number, number] | null =>bodies[at(x)];
  return {
    body,
    // Pixel centres are samples; interpolate them continuously at mesh
    // columns rather than jumping at a pixel boundary.
    mid: (x) => {
      const u=Math.max(0,Math.min(n-1,x-left-.5)),k=Math.floor(u);
      return midpoints[k]+(midpoints[Math.min(n-1,k+1)]-midpoints[k])*(u-k);
    },
    x0: left + painted[0],
    x1: left + painted[painted.length - 1] + 1,
  };
}

/** The upper lash comes down onto the closed line, straightened along its
 *  own middle so that it lies on the line whatever arch it was drawn with,
 *  retains a narrow ribbon as it lands (LASH_KEEP). An opacity binding
 *  hides it when shut; the closed/smiling lashes then show instead. */
export function lashFold(
  param: string,
  mesh: IkiMesh,
  lash: Box,
  eye: Box,
  travel: number,
  shape: LashShape,
): IkiWarp {
  const line = closedLine(eye, travel);
  const keep = new Map(LASH_KEEP);
  const stops = LASH_KEEP.map(([open]) => open);
  return localWarp(param, mesh, lash, stops, ([x, y], v) => {
    if (v === 1) return [0, 0];
    const mid = shape.mid(x);
    return [0, mid + (1 - v) * (line(x) - mid) + keep.get(v)! * (y - mid) - y];
  });
}

/** The smiling lash, the other shut lash: the lash as drawn, come down whole
 *  onto the smile line with no thinning and no mirror, since a laughing eye
 *  is the lash's own arch, its flicks up. Like the closed lash it shows only
 *  as the eye shuts (`shutLashFades`). Shut it lies on the arch at any smile;
 *  `smileBend` takes it back to the shared shut line (the closed line at
 *  smile 0) at smile 0. */
export function smileLashFold(
  param: string,
  mesh: IkiMesh,
  lash: Box,
  eye: Box,
  travel: number,
  shape: LashShape,
): IkiWarp {
  const line = smileLine(eye, travel);
  return localWarp(param, mesh, lash, [0, 1], ([x], v) =>
    v === 1 ? [0, 0] : [0, line(x) - shape.mid(x)],
  );
}

/** How far the arch lies above the closed line at model x: the lift a smile
 *  gives the shut line. Positive across the eye's middle, negative toward its
 *  corners (|u| > 1/sqrt 2), where the arch's ends dip below the closed line's.
 *  It is of the two clamped lines, so it is read per vertex and never from a
 *  closed form. */
const smileLift = (eye: Box, travel: number): ((x: number) => number) => {
  const arch = smileLine(eye, travel);
  const closed = closedLine(eye, travel);
  return (x) => arch(x) - closed(x);
};

/**
 * At full opening the smiling eye receives a small shared cheek lift,
 * strongest in the middle of the eye and zero at the corners. This is
 * a shear in y, not a squeeze: retain the original mask aperture and
 * lash thickness. At closure retain the original shared smile line.
 * The open-end offset is identical in model space for white and lashes.
 * Interpolate on the existing two-dimensional open/smile grid.
 */
export function openSmileLift(eye:Box,x:number):number{
 const u=Math.max(-1,Math.min(1,(x-cx(eye))/(bw(eye)/2)));
 return Math.min(.10*bh(eye),.04*bw(eye))*(1-u*u);
}
export function smileBend(
  eyeOpen: string,
  eyeSmile: string,
  mesh: IkiMesh,
  box: Box,
  eye: Box,
  travel: number,
  shutsOn: "closed" | "arch",
): IkiGrid2DWarp {
  const lift = smileLift(eye, travel);
  const h = bh(box);
  const at = shutsOn === "closed" ? 2 : 0;
  const sign = shutsOn === "closed" ? 1 : -1;
  const pts = meshPoints(mesh, box);
  return {
    parameter: eyeOpen,
    parameterY: eyeSmile,
    valuesX: [0, 1],
    valuesY: [0, 1],
    keyforms2d: [0, 1, 2, 3].map((k) => ({
      offsets:pts.flatMap(([x])=>[0,roundTo((k===at?sign*lift(x):k===3?openSmileLift(eye,x):0)/h,1e-4)]),
    })),
  };
}

/** Conservative extra room for the shared expression grid. Keep all
 * authored samples, including the hidden lash, within the feature lattice.
 */
export function smileReach(warp:IkiGrid2DWarp,box:Box):number{
 let reach=0;
 for(const k of warp.keyforms2d)for(let i=1;i<k.offsets.length;i+=2)reach=Math.max(reach,Math.abs(k.offsets[i])*bh(box));
 return reach;
}

/**
 * A shut lash's opacity bindings: SHUT_LASH_FADE on the eye-open parameter,
 * so it shows at (1 - open)^n, and one on the smile parameter that says
 * which of the two it is: the closed lash is whole at smile 0 and gone at 1
 * (`smiling` false), the smiling lash the reverse. A part's opacity bindings
 * multiply. The drawn lash fades out on EyeOpen, so a fully open eye
 * retains its authored stroke; a shut eye between 0 and 1 shows both lashes, each in part, on
 * one line (`smileBend`).
 */
export function shutLashFades(
  eyeOpen: string,
  eyeSmile: string,
  smiling: boolean,
): IkiBinding[] {
  const fade = (parameter: string, shown: 0 | 1): IkiBinding => ({
    parameter,
    channel: "opacity",
    from: 1 - shown,
    to: shown,
  });
  return [
    ...Array.from({ length: SHUT_LASH_FADE }, () => fade(eyeOpen, 0)),
    fade(eyeSmile, smiling ? 1 : 0),
  ];
}

/**
 * The closed lash: the drawn lash's body mirrored about its own middle,
 * riding down to the closed line with the drawn lash and fading in over the
 * end of the blink (`shutLashFades`). A lash is drawn arched over an open
 * eye, its flicks up; mirrored it is the downward curve of a drawn shut eye.
 * Its mesh is a ribbon over the body alone, sampling the lash's own crop, so
 * no texture is added and nothing but the body is mirrored.
 */
export function closedLash(
  param: string,
  lash: Box,
  eye: Box,
  travel: number,
  shape: LashShape,
): { mesh: IkiMesh; warp: IkiWarp } {
  const line = closedLine(eye, travel);
  const xs: number[] = [];
  for (let x = shape.x0; x < shape.x1; x += CLOSED_LASH_STEP) xs.push(x);
  xs.push(shape.x1);
  // Include the eye-white's shared closing-line samples as well as
  // the existing ribbon samples; preserve painted extent endpoints.
  const columns = eyeSharedColumns(xs,eye).flatMap((x) => {
    const body = shape.body(Math.min(x, shape.x1 - 1));
    return body === null ? [] : [{ x, body }];
  });
  const vertices: number[] = [];
  const uvs: number[] = [];
  for (let r = 0; r <= CLOSED_LASH_ROWS; r++) {
    for (const { x, body } of columns) {
      const top = Math.min(lash.y1, body[0] + CLOSED_LASH_SPARE);
      const bottom = Math.max(lash.y0, body[1] - CLOSED_LASH_SPARE);
      const y = top + (r / CLOSED_LASH_ROWS) * (bottom - top);
      const mid = shape.mid(x);
      vertices.push(
        roundTo((x - cx(lash)) / bw(lash), 1e-5),
        roundTo(
          (mid - CLOSED_LASH_KEEP * (y - mid) - cy(lash)) / bh(lash),
          1e-5,
        ),
      );
      uvs.push(
        roundTo((x - lash.x0) / bw(lash), 1e-5),
        roundTo((lash.y1 - y) / bh(lash), 1e-5),
      );
    }
  }
  const n = columns.length;
  const indices: number[] = [];
  for (let r = 0; r < CLOSED_LASH_ROWS; r++) {
    for (let c = 0; c + 1 < n; c++) {
      const tl = r * n + c;
      const bl = tl + n;
      indices.push(bl, bl + 1, tl, tl, bl + 1, tl + 1);
    }
  }
  const mesh = { vertices, uvs, indices };
  return {
    mesh,
    warp: localWarp(param, mesh, lash, [0, 1], ([x], v) =>
      v === 1 ? [0, 0] : [0, line(x) - shape.mid(x)],
    ),
  };
}

/** Gaze: the iris (and pupil) travel within the white, a fraction of the
 *  iris's own width; a highlight is a reflection and travels half as far. */
/** Limit symmetric travel to the available eye box on both sides of the
 * iris centre. Symmetry is essential: zero gaze must keep the authored
 * neutral position because bindings interpolate from min to max.
 * A mask still handles the curved edge and blink; this is not a contour fit. */
// Iris, pupil and highlight must use the same reference for each eye.
// If the source lacks a separately painted iris, use the measured pupil
// (then highlight) centre rather than discarding the eye-box constraint.
// Retain the former estimated iris width in that case: a small reflection
// is not evidence of the full iris diameter.
export function gazeReference(byRole:ReadonlyMap<string,LayerInput>,side:"L"|"R",eye:Box):{width:number;anchor:Box|undefined}{
 const iris=byRole.get("iris_"+side);
 const reference=iris??byRole.get("pupil_"+side)??byRole.get("highlight_"+side);
 return {width:iris?.cropW??.46*bw(eye),anchor:reference?boxOfLayer(reference):undefined};
}
function gazeTravel(irisW:number,share:number,eye?:Box,iris?:Box):Vec{
 let gx=AMPLITUDE.gazeX*irisW,gy=AMPLITUDE.gazeY*irisW;
 if(eye&&iris){
  const x=cx(iris),y=cy(iris),padX=bw(eye)*.1,padY=bh(eye)*.1;
  gx=Math.min(gx,Math.max(0,x-eye.x0-padX,0),Math.max(0,eye.x1-padX-x));
  gy=Math.min(gy,Math.max(0,y-eye.y0-padY,0),Math.max(0,eye.y1-padY-y));
 }
 // Round down, not to nearest: retain the measured bound.
 const bounded=(v:number)=>Math.floor(Math.max(0,v)*share*10+1e-8)/10;
 return [bounded(gx),bounded(gy)];
}
export function gazeBindings(irisW: number, share = 1,eye?:Box,iris?:Box): IkiBinding[] {
  const [gx,gy]=eye&&iris?gazeTravel(irisW,share,eye,iris):[round1(AMPLITUDE.gazeX*irisW*share),round1(AMPLITUDE.gazeY*irisW*share)];
  return [
    {
      parameter: P.EyeballX,
      channel: "translateX",
      from: -round1(gx),
      to: round1(gx),
    },
    {
      parameter: P.EyeballY,
      channel: "translateY",
      from: -round1(gy),
      to: round1(gy),
    },
  ];
}

export function gazeReach(irisW: number, share = 1,eye?:Box,iris?:Box): Vec {
  return eye&&iris?gazeTravel(irisW,share,eye,iris):[AMPLITUDE.gazeX * irisW * share, AMPLITUDE.gazeY * irisW * share];
}

// --- brows ----------------------------------------------------------------------

/** How far a brow raises and lowers, px. */
export function browReach(hh: number): number {
  return AMPLITUDE.brow * hh;
}

export function browBindings(side: "L" | "R", reach: number): IkiBinding[] {
  const y = side === "L" ? P.BrowLeftY : P.BrowRightY;
  const a = side === "L" ? P.BrowLeftAngle : P.BrowRightAngle;
  return [
    {
      parameter: y,
      channel: "translateY",
      from: -round1(reach),
      to: round1(reach),
    },
    { parameter: a, channel: "rotate", from: -BROW_TILT, to: BROW_TILT },
  ];
}
export const BROW_TILT = 15;

/** Preserve the painted neutral shape. A lifted brow arches and a lowered
 * brow flattens; tilt changes which end of the arch carries the expression.
 * The added displacement depends only on x, so the two rows at any x retain
 * their original thickness. Both endpoints stay on the original rigid pose.
 */
export function browShapeReach(box:Box):number{
 return Math.min(bh(box)*.24,bw(box)*.045);
}
export function browShape(side:"L"|"R",mesh:IkiMesh,box:Box):IkiGrid2DWarp{
 const stops=[-1,0,1],pts=meshPoints(mesh,box),amp=browShapeReach(box);
 return {
  parameter:side==="L"?P.BrowLeftY:P.BrowRightY,
  parameterY:side==="L"?P.BrowLeftAngle:P.BrowRightAngle,
  valuesX:[...stops],valuesY:[...stops],
  keyforms2d:stops.flatMap(tilt=>stops.map(lift=>({
   offsets:pts.flatMap(([x])=>{
    const u=Math.max(-1,Math.min(1,2*(x-cx(box))/bw(box)));
    // Mirrored anatomical bias; the unmodified rigid angle remains separate.
    const inner=side==="L"?-u:u;
    const bend=(1-u*u)*(lift*(.75+.25*tilt*inner)+.25*tilt*inner);
    return [0,roundTo(amp*bend/bh(box),1e-4)];
   }),
  }))),
 };
}

// --- mouth ----------------------------------------------------------------------

/** Where a mouth's Form bend and widen are centred, and how far they reach:
 *  the centre x, the half-width, and the corners' lift. A stack of mouth parts
 *  (the lip set) shares the frame of their union, so every part at the same x
 *  moves the same and the corners stay joined; the default is the part's own
 *  box, as the single closed mouth has always had. */
export interface MouthFrame {
  c: number;
  half: number;
  amp: number;
}

export const mouthFrameOf = (box: Box): MouthFrame => ({
  c: cx(box),
  half: bw(box) / 2,
  amp: 0.3 * bh(box),
});

/** Smile lifts the corners and widens the mouth a little; frown the reverse.
 *  `lift` is the share of a smile's corner lift (the bend's `u²` term) a
 *  vertex takes, 1 everywhere by default: the teeth hold their bottom edge
 *  with it (`teethLift`). The drop at the centre and the frown are not
 *  shared out. */
export function mouthForm(
  mesh: IkiMesh,
  box: Box,
  frame: MouthFrame = mouthFrameOf(box),
  lift: (p: Vec, i: number) => number = () => 1,
): IkiWarp {
  const { c, half, amp: a } = frame;
  return localWarp(P.MouthForm, mesh, box, [-1, 0, 1], (p, v, i) => {
    if (v === 0) return [0, 0];
    const x = p[0];
    const u = (x - c) / half;
    const widen = v > 0 ? 0.05 : 0.03;
    const share = v > 0 ? lift(p, i) : 1;
    return [v * widen * (x - c), v * a * (share * u * u - 0.3)];
  });
}

/** Open/form interaction, separate from the original expression and fold.
 * Use the shared mouth centre in model coordinates for every layer. Horizontal
 * affine motion leaves the selected straight teeth edge and vertical lip
 * closure untouched. Closed mouth and neutral form have exactly zero offset.
 * The moderate middle stop makes the shape respond before full opening.
 */
export function mouthSpeechShape(mesh:IkiMesh,box:Box,frame:MouthFrame=mouthFrameOf(box)):IkiGrid2DWarp{
 const pts=meshPoints(mesh,box),open=[0,.5,1],form=[-1,0,1],w=bw(box);
 return {
  parameter:P.MouthOpen,parameterY:P.MouthForm,valuesX:open,valuesY:form,
  keyforms2d:form.flatMap(v=>open.map(o=>({
   offsets:pts.flatMap(([x])=>[roundTo((x-frame.c)*(v<0?.12*v:.08*v)*(o===.5?.65:o)/w,1e-4),0]),
  }))),
 };
}
export function mouthSpeechReach(warp:IkiGrid2DWarp,box:Box):number{
 let reach=0;
 for(const k of warp.keyforms2d)for(let i=0;i<k.offsets.length;i+=2)reach=Math.max(reach,Math.abs(k.offsets[i])*bw(box));
 return reach;
}

/** The open drawing grows out of the closed lips: shut, it is a line along
 *  its own top lip; open, it is as wide as the profile's mouth gets. */
export function mouthOpenGrow(mesh: IkiMesh, box: Box,frame: MouthFrame = mouthFrameOf(box),closedAnchorY?:number): IkiWarp {
  const c = frame.c;
  // With an aligned source pair, compress about the closed drawing's
  // measured centre line. Full-open art and the legacy fallback remain exact.
  // At closure this is a translation plus positive uniform vertical scale.
  const shutTop=closedAnchorY===undefined?box.y1:closedAnchorY+bh(box)*.1;
  return localWarp(P.MouthOpen, mesh, box, [0, 1], ([x, y], v) =>
    v === 1
      ? [(AMPLITUDE.mouthOpenWidth - 1) * (x - c), 0]
      : [0, shutTop + (y - box.y1) * 0.2 - y],
  );
}

/** The closed lips widen as they open (and fade). */
export function mouthWiden(
  mesh: IkiMesh,
  box: Box,
  frame: MouthFrame = mouthFrameOf(box),
): IkiWarp {
  const c = frame.c;
  return localWarp(P.MouthOpen, mesh, box, [0, 1], ([x], v) => [
    v * (AMPLITUDE.mouthOpenWidth - 1) * (x - c),
    0,
  ]);
}

// --- hair -------------------------------------------------------------------------

/** The root-pinned sway's share of `amp` at model y down a layer over `b`:
 *  none at its top, all of it at its bottom and below. */
function swayAt(b: Box, y: number): number {
  return Math.min(1, Math.max(0, (b.y1 - y) / bh(b))) ** SWAY_CURVE;
}

/** Root-pinned sway: the top of the layer stays, its ends swing `amp` px at
 *  full sway. */
export function hairSway(
  param: string,
  mesh: IkiMesh,
  box: Box,
  amp: number,
): IkiWarp {
  return localWarp(
    param,
    mesh,
    box,
    [-SWAY_RANGE, 0, SWAY_RANGE],
    ([, y], v) => [(v / SWAY_RANGE) * amp * swayAt(box, y), 0],
  );
}

/** Tune only the existing independent side-lock spring. The effective
 * exposed span is measured below the same root band used by the keyforms.
 * Longer free locks have a lower natural frequency; damping scales with
 * sqrt(stiffness) to retain the original damping ratio. Bounds keep this
 * an authoring heuristic, not a claim of measured material properties.
 */
export function sideLockSpring(side:"L"|"R",freeSpan:number,headHeight:number):{mass:number;stiffness:number;damping:number}{
  const length=Number.isFinite(freeSpan)&&Number.isFinite(headHeight)&&freeSpan>0&&headHeight>0
    ?Math.min(1.5,Math.max(.75,freeSpan/headHeight)):1;
  return {mass:1,stiffness:(side==="L"?46:54)/length,damping:6/Math.sqrt(length)};
}

/** Extra distal motion, not a second shared root transform. Bound travel
 * by the actual crop and the existing rig profile; a zero sway profile
 * stays zero. All original root samples and the neutral pose stay fixed.
 */
export function hairDetailWarp(
  parameter:string,mesh:IkiMesh,box:Box,amp:number,axis:"horizontal"|"vertical",
  free:(y:number)=>number=()=>1,
):IkiWarp{
  const travel=Math.min(amp*.2,bw(box)*.08,bh(box)*.035);
  return localWarp(parameter,mesh,box,[-SWAY_RANGE,0,SWAY_RANGE],([,y],v)=>{
    const d=v/SWAY_RANGE*travel*swayAt(box,y)*free(y);
    return axis==="horizontal"?[d,0]:[0,d];
  });
}

/**
 * A side lock's sway on the bangs' spring: at and above where it leaves the
 * bangs (`attach.weight` 0) it takes the bangs' own sway at that row, so the
 * junction holds — its own profile would read none at its top, where the
 * bangs already swing (0.19 × amp on the tests' side-lock fixture); below
 * the root band (weight 1) it is its own root-pinned profile, `amp` at its
 * tip, however long the lock: carrying the bangs' share at the attachment on
 * down it instead would swing a 600 px lock starting at the top of 200 px
 * bangs 4.7 × amp.
 */
export function lockSway(
  param: string,
  mesh: IkiMesh,
  box: Box,
  amp: number,
  attach: { box: Box; weight: (y: number) => number },
): IkiWarp {
  return localWarp(
    param,
    mesh,
    box,
    [-SWAY_RANGE, 0, SWAY_RANGE],
    ([, y], v) => {
      const w = attach.weight(y);
      const share = (1 - w) * swayAt(attach.box, y) + w * swayAt(box, y);
      return [(v / SWAY_RANGE) * amp * share, 0];
    },
  );
}

/**
 * Hang under a roll: the head rotates `deg` about `pivot` at AngleZ ±30;
 * each vertex is turned back by `weight(y, i)` of that. The head's world roll
 * is `ROLL_DEG`; on a body its own roll is that less the body's roll at the
 * chin (`headOwnRoll`). The neck undoes all of the head's own roll, so it
 * rides the torso; long hair undoes some of the world roll, so it hangs
 * rather than swinging out like a board.
 */
export function tiltHang(
  mesh: IkiMesh,
  box: Box,
  pivot: Vec,
  weight: (y: number, i: number) => number,
  deg = ROLL_DEG,
): IkiWarp {
  return localWarp(P.AngleZ, mesh, box, Z_STOPS, ([x, y], v, i) => {
    const g = weight(y, i);
    if (g === 0 || v === 0) return [0, 0];
    const a = -g * rollOf(v, deg);
    const px = x - pivot[0];
    const py = y - pivot[1];
    return [
      pivot[0] + px * Math.cos(a) - py * Math.sin(a) - x,
      pivot[1] + px * Math.sin(a) + py * Math.cos(a) - y,
    ];
  });
}

/** Long hair's hang weight: none above the pivot, rising to HAIR_HANG at the
 *  layer's bottom. */
export function hairHangWeight(
  pivotY: number,
  bottom: number,
): (y: number) => number {
  // Hair that ends above the pivot (a fringe) hangs from nothing: it rolls
  // with the head.
  if (bottom >= pivotY) return () => 0;
  return (y) => HAIR_HANG * smoothstep(pivotY, bottom, y);
}

/** A side lock's hang weight, for a `tiltHang` about the lock's root (where
 *  it leaves the bangs) rather than the head's pivot: none on the root the
 *  bangs hide, LOCK_HANG past the root band (`free`, the face's share of its
 *  motion, `sideRootBlend`). The weight rises where the lever arm is the
 *  band's own height, so no lock folds, however short. Hung about the
 *  head's pivot from the chin down, as the long hair is, a lock ending just
 *  past the chin folded its tip at ±30, and one eased over a head height
 *  below the chin instead rolled with the head like a board (3 px of hang at
 *  the tip of a lock reaching the collar). */
export function lockHangWeight(
  free: (y: number) => number,
): (y: number) => number {
  return (y) => LOCK_HANG * free(y);
}

const round1 = (v: number) => roundTo(v, 0.1);
