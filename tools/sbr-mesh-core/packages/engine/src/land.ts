import type {
  IkiDeformer,
  IkiModel,
  IkiPart,
  IkiWarpDeformer,
} from "@ikijs/format";
import { type Affine, multiply, rotate, scale, translate } from "./affine";
import {
  type ResolvedDeformers,
  type ResolvedTransform,
  evaluateTransform,
  resolveDeformers,
} from "./deform";
import { ParameterStore } from "./parameter-store";
import { applyPartKeyforms } from "./warp";
import { applyWarpToChild, transformGridPoints } from "./warp-grid";

/** The corners `createUnitQuad` uploads, which a part without a mesh draws. */
export const UNIT_QUAD = [-0.5, -0.5, 0.5, -0.5, -0.5, 0.5, 0.5, 0.5];

/**
 * The model's deformers with every binding and keyform removed: the rig no
 * parameter moves. Its matrix worlds place a rest location, and a part's
 * baseline, in model space.
 */
export function staticDeformers(model: IkiModel): IkiDeformer[] {
  return (model.deformers ?? []).map((d) =>
    d.kind === "warp"
      ? { ...d, warps: undefined, warp2d: undefined }
      : { ...d, bindings: undefined },
  );
}

/** A part's placement as `player.ts` drawPart builds it: translate · rotate · scale(size). */
export function placement(part: IkiPart, t: ResolvedTransform): Affine {
  return multiply(
    multiply(translate(t.x, t.y), rotate(t.rotation)),
    scale(part.width * t.scaleX, part.height * t.scaleY),
  );
}

/** A part's points set up to land at any pose, and their baseline. */
export interface LandedPart {
  part: IkiPart;
  /** The warp deformer it hangs from, which lands it instead of a matrix. */
  warpDeformer?: IkiWarpDeformer;
  /** The points as the renderer holds them: part-local, float32. */
  vertices: Float32Array;
  /** Per-pose scratch: the points after the part's keyforms, then where they land. */
  local: Float32Array;
  landed: Float32Array;
  /**
   * The baseline's points: `vertices` on the STATIC chain, model space — for
   * folds, the authored mesh. Not the rendered rest pose, which is `landPart`
   * at a resting store.
   */
  restPoints: Float64Array;
}

/**
 * A part's landing, its baseline set once: `vertices` (its mesh's, or any
 * part-local points) through the part's base transform and the static world
 * it hangs from — its matrix deformer's, or its warp's PARENT's (identity at
 * a root). The grid never enters it, so a vertex the grid pins to its edge is
 * measured, not cancelled.
 */
export function landedPart(
  part: IkiPart,
  vertices: number[],
  deformers: IkiDeformer[],
  worlds: Map<string, Affine>,
  store: ParameterStore,
): LandedPart {
  // Found as drawPart finds it: a part hung from a warp is that warp's child.
  const warpDeformer = deformers.find(
    (d): d is IkiWarpDeformer => d.kind === "warp" && d.id === part.deformer,
  );
  const frame = warpDeformer ? warpDeformer.parent : part.deformer;
  const placed = placement(
    part,
    evaluateTransform(part.transform, undefined, store),
  );
  // Float64: a triangle authored degenerate stays exactly so, under folds'
  // `tiny`.
  const restPoints = transformGridPoints(
    vertices,
    frame === undefined ? placed : multiply(worlds.get(frame)!, placed),
    new Float64Array(vertices.length),
  );
  return {
    part,
    warpDeformer,
    vertices: Float32Array.from(vertices),
    local: new Float32Array(vertices.length),
    landed: new Float32Array(vertices.length),
    restPoints,
  };
}

/**
 * Where `landing`'s part lands at a pose, model space, by drawPart's three
 * branches: a warp child bound to its RAW rest grid and sampled on the
 * resolved one, a matrix child through its deformer's world, a free part by
 * its placement alone. `resolved` is the live rig at `store`'s pose, not the
 * static chain's worlds.
 */
export function landPart(
  landing: LandedPart,
  store: ParameterStore,
  { worlds, grids }: ResolvedDeformers,
): Float32Array {
  const { part, warpDeformer, local, landed } = landing;
  applyPartKeyforms(landing.vertices, part.warps, part.warp2d, store, local);
  const placed = placement(
    part,
    evaluateTransform(part.transform, part.bindings, store),
  );
  if (warpDeformer) {
    const grid = grids.get(warpDeformer.id)!;
    applyWarpToChild(local, placed, warpDeformer.grid, grid, landed);
  } else if (part.deformer !== undefined) {
    const world = worlds.get(part.deformer)!;
    transformGridPoints(local, multiply(world, placed), landed);
  } else {
    transformGridPoints(local, placed, landed);
  }
  return landed;
}

/**
 * Where the named parts land with `values` set (every other parameter at its
 * default), model space (x right, y up): the points as drawPart lands them,
 * the path `checkFolds` and `checkPhysics` read. A part without a mesh lands
 * the unit quad's four corners. Each result is a copy, so two poses can be
 * held at once. An id the model lacks is absent from the map, and a value for
 * a parameter it lacks is dropped, as the store does.
 */
export function landParts(
  model: IkiModel,
  values: Record<string, number>,
  partIds: readonly string[],
): Map<string, Float32Array> {
  const deformers = model.deformers ?? [];
  const restStore = new ParameterStore(model.parameters);
  const store = new ParameterStore(model.parameters);
  for (const [id, value] of Object.entries(values)) store.set(id, value);
  const { worlds } = resolveDeformers(staticDeformers(model), restStore);
  const resolved = resolveDeformers(deformers, store);
  const out = new Map<string, Float32Array>();
  for (const id of partIds) {
    const part = model.parts.find((p) => p.id === id);
    if (!part) continue;
    const landing = landedPart(
      part,
      part.mesh?.vertices ?? UNIT_QUAD,
      deformers,
      worlds,
      restStore,
    );
    out.set(id, Float32Array.from(landPart(landing, store, resolved)));
  }
  return out;
}

/** Prepare the existing landing path for repeated poses of one unchanged
 * model and fixed part selection. The caller owns this synchronous review
 * scope; discard it before any model edit. Each result owns its points.
 * No renderer state is touched. */
export function prepareLandParts(model: IkiModel, partIds: readonly string[]) {
  const deformers = model.deformers ?? [];
  const restStore = new ParameterStore(model.parameters);
  const store = new ParameterStore(model.parameters);
  const { worlds } = resolveDeformers(staticDeformers(model), restStore);
  const parts = new Map<string, IkiPart>();
  for (const part of model.parts) if (!parts.has(part.id)) parts.set(part.id, part);
  const prepared = new Map<string, LandedPart>();
  for (const id of partIds) {
    const part = parts.get(id);
    if (part && !prepared.has(id)) prepared.set(id, landedPart(
      part, part.mesh?.vertices ?? UNIT_QUAD, deformers, worlds, restStore,
    ));
  }
  return (values: Record<string, number>): Map<string, Float32Array> => {
    store.reset();
    for (const [id, value] of Object.entries(values)) store.set(id, value);
    const resolved = resolveDeformers(deformers, store);
    const out = new Map<string, Float32Array>();
    for (const [id, landing] of prepared) {
      out.set(id, Float32Array.from(landPart(landing, store, resolved)));
    }
    return out;
  };
}

/** Resolve the two part-local frames relative to their closest shared matrix
 * ancestor. Only fixed divergent matrix branches are eligible: their relative
 * affine remains constant even if the shared ancestor moves during tracking.
 * No reparenting, nonlinear inverse, or neutral-only approximation. */
export function motionTransferFrames(model:IkiModel,source:IkiPart,target:IkiPart):{source:Affine;target:Affine}|undefined{
  if(source.deformer===target.deformer)return undefined;
  if(source.bindings?.length||target.bindings?.length)throw Error("Transfer requires fixed part placement");
  const nodes=new Map((model.deformers??[]).map(d=>[d.id,d]));
  const ancestry=(part:IkiPart)=>{
    const chain:IkiDeformer[]=[];let id=part.deformer;
    while(id!==undefined){
      const d=nodes.get(id);
      if(!d||chain.includes(d))throw Error("Invalid transfer hierarchy");
      chain.push(d);id=d.parent;
    }
    return chain;
  };
  const a=ancestry(source),b=ancestry(target);
  const common=a.find(d=>b.includes(d));
  if(common?.kind==="warp")throw Error("Transfer requires a shared affine frame");
  const branch=(chain:IkiDeformer[])=>chain.slice(0,common===undefined?chain.length:chain.indexOf(common));
  const store=new ParameterStore(model.parameters);
  const frame=(part:IkiPart,chain:IkiDeformer[])=>{
    const fixed=branch(chain).map(d=>{
      if(d.kind==="warp"||d.bindings?.length)throw Error("Independent moving or nonlinear transfer branch");
      return {...d,parent:d.parent===common?.id?undefined:d.parent};
    });
    const parent=placement(part,evaluateTransform(part.transform,undefined,store));
    const f=fixed.length?multiply(resolveDeformers(fixed,store).worlds.get(fixed[0].id)!,parent):parent;
    const det=f[0]*f[3]-f[1]*f[2],norm=Math.hypot(f[0],f[1],f[2],f[3]);
    if(!f.every(Number.isFinite)||!Number.isFinite(det)||det<=Number.EPSILON*norm*norm)throw Error("Singular or reflected transfer frame");
    return f;
  };
  return {source:frame(source,a),target:frame(target,b)};
}
