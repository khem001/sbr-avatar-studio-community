import type {
  IkiGrid2DWarp,
  IkiDeformer,
  IkiModel,
  IkiOcclusion,
  IkiParameter,
  IkiPart,
  IkiWarp,
  IkiWarpDeformer,
} from "@ikijs/format";
import { ParameterStore,ParameterSnapshot } from "./parameter-store";
import {
  type Affine,
  multiply,
  rotate,
  scale,
  toMat3,
  translate,
} from "./affine";
import { evaluateTransform, resolveDeformers,type ResolvedDeformers } from "./deform";
import { occlusionAmount } from "./occlusion";
import { PoseDrawOrder } from "./draw-order";
import { checkedView, projectView, type IkiView } from "./view";
import { applyPartKeyforms } from "./warp";
import { applyWarpToChild, type ResolvedWarpGrid } from "./warp-grid";

/**
 * Alpha threshold used only during the stencil mask-write pass: a mask fragment
 * marks the stencil only where its coverage alpha is at least this. Keeps the
 * clip region to the mask's opaque body, not its anti-aliased fringe.
 */
const MASK_ALPHA_CUTOFF = 0.5;

/**
 * Outcome of {@link IkiPlayer.load}: the indices into `model.textures` that
 * failed to decode or upload (empty = every declared texture loaded). The model
 * is still swapped in and rendered; parts using a failed texture are skipped.
 * A host can inspect this to detect and report a partial load.
 */
export interface IkiLoadResult {
  failedTextures: number[];
  /**
   * True when a newer `load()` (or `cancelLoad()`, `destroy()`) superseded
   * this call before it adopted anything — the model was NOT loaded and
   * `failedTextures` is empty because nothing was attempted, not because
   * everything succeeded. Without this flag a caller awaiting the losing
   * promise cannot tell the two apart.
   */
  superseded: boolean;
}

/**
 * Engine-internal runtime representation of an uploaded mesh.
 *
 * `rest` is a copy of the authored vertices (Float32Array for direct GL upload);
 * `scratch` is a same-length preallocated buffer that the per-frame warp
 * pipeline writes morphed positions into before uploading.
 *
 * Index winding convention for an implicit-quad fixture: [0,1,2, 2,1,3]
 * (counter-clockwise from bottom-left). CULL_FACE is disabled, so winding
 * direction is not enforced, but mesh generators must match this.
 */
interface PartMesh {
  vao: WebGLVertexArrayObject;
  position: WebGLBuffer;
  uv: WebGLBuffer;
  index: WebGLBuffer;
  indexCount: number;
  rest: Float32Array;
  /**
   * Preallocated warp output buffer; only present when the part has `warps`
   * or a `warp2d`, or hangs off a warp deformer.
   */
  scratch?: Float32Array;
  /** Last synchronous frame that uploaded this mesh's dynamic positions. */
  uploadedFrame?: number;
  /** Exact inputs of the GPU position buffer, independent of view/material. */
  poseCache?:ParameterSnapshot;
  uploadedPart?:IkiPart;
  warps?: IkiWarp[];
  /** The part's two-parameter keyforms, summed with `warps`. */
  warp2d?: IkiGrid2DWarp;
  /** The warp deformer this mesh hangs off, if any (its part.deformer is kind:"warp"). */
  warpDeformer?: IkiWarpDeformer;
  /** Local-space scratch (same length as `rest`) for the per-frame warp pipeline. */
  local?: Float32Array;
  /** Local keyforms alone, independent of ancestor grids and baked TRS. */
  localPose?:ParameterSnapshot;
  localPart?:IkiPart;
}

/**
 * Drives a single `.iki` model on a WebGL2 canvas.
 *
 * v1 scope: parts are solid-color or atlas-sampled textured quads or meshes,
 * transformed each frame by their base transform plus the sum of their parameter
 * bindings. `load()` is async — it decodes and uploads textures before swapping
 * the model in. Mesh parts additionally carry per-vertex UV and optional warp
 * keyforms, interpolated each frame on the CPU into a dynamic vertex buffer.
 * The model's box is fitted and centred on the canvas unless the host frames
 * something else with {@link IkiPlayer.setView}.
 */
// Mesh position dependencies: local keyforms always; baked part TRS and
// every warp/matrix ancestor only for warp children. Affine-only part
// transforms are uniforms and do not invalidate a local position VBO.
function appendPositionDrivers(node:IkiPart|IkiDeformer,ids:Set<string>,bindings=true){
  if(bindings&&"bindings" in node)for(const b of node.bindings??[])ids.add(b.parameter);
  if("warps" in node)for(const w of node.warps??[])ids.add(w.parameter);
  if("warp2d" in node&&node.warp2d){ids.add(node.warp2d.parameter);ids.add(node.warp2d.parameterY);}
}
export class IkiPlayer {
  private readonly gl: WebGL2RenderingContext;
  private readonly program: WebGLProgram;
  private readonly quad: WebGLBuffer;
  private readonly quadVao:WebGLVertexArrayObject;
  private readonly uMatrix: WebGLUniformLocation;
  private readonly uColor: WebGLUniformLocation;
  private readonly uUseTexture: WebGLUniformLocation;
  private readonly uTex: WebGLUniformLocation;
  private readonly uUvOffset: WebGLUniformLocation;
  private readonly uUvScale: WebGLUniformLocation;
  private readonly uUseMeshUv: WebGLUniformLocation;
  private readonly uAlphaCutoff: WebGLUniformLocation;
  private readonly uMultiplyFactor: WebGLUniformLocation;
  private readonly aPos: number;
  private readonly aUv: number;
  /** True when the context granted a stencil buffer; clipping and occlusion need it. */
  private readonly stencilAvailable: boolean;
  private readonly stencilBits:number;

  private model?: IkiModel;
  private view?: IkiView;
  private parts: IkiPart[] = [];
  private poseDrawOrder?:PoseDrawOrder;
  private params = new ParameterStore([]);
  private rafId?: number;
  /** Uploaded textures, index-aligned with `model.textures`; `null` = unusable. */
  private textures: (WebGLTexture | null)[] = [];
  // Only the installed model's immutable image identities, never a global
  // cache. Local sources must resolve again before a Blob identity can match.
  private textureKeys=new Map<string|Blob,WebGLTexture>();
  /**
   * Bumped by every `load`, `cancelLoad` and `destroy`; lets a stale async
   * load bail.
   */
  private loadGeneration = 0;
  /** Release only the current load's unadopted textures, even during decode. */
  private discardPendingTextures?:()=>void;
  /** True from the moment `load()` is entered until it resolves or throws. */
  private loadPending = false;
  /** Latches the un-awaited-load report, so a repeat caller says it once. */
  private warnedLoadUnfinished = false;
  private destroyed = false;
  /**
   * Engine-internal mesh buffers, keyed by the part's INDEX in `this.parts`
   * (NOT by part id — duplicate ids must not swap buffers).
   */
  private partMeshes = new Map<number, PartMesh>();
  // Valid only inside a synchronous renderFrame call. Loads can change GL
  // bindings between frames, so never carry texture state across frames.
  private frameSerial = 0;
  private frameTexture: WebGLTexture | undefined;
  private frameVao?:WebGLVertexArrayObject;
  private frameUseTexture?:boolean;
  private frameUseMeshUv?:boolean;
  // Only valid within a synchronous frame, including stencil passes.
  private frameTransforms: ReturnType<typeof evaluateTransform>[]=[];
  private frameMatrices: Affine[]=[];
  private deformerPose?:ParameterSnapshot;
  private resolvedDeformers?:ResolvedDeformers;
  private readonly matrixUniform=new Float32Array(9);
  /**
   * Clip groups resolved once per `load()`: consumer part index (into `this.parts`)
   * → its mask part indices. A part absent from this map is unclipped.
   */
  private partClipGroups = new Map<number, number[]>();
  // Valid only inside one frame; any different stencil write replaces it.
  private frameClipCoverage: {indices:number[];nested:boolean}|undefined;
  // Low four bits belong to nested scratch. Remaining bits hold flat
  // unions across nonadjacent consumers, including occlusion. With fewer
  // than five stencil bits, use a single shared low bit as before.
  private readonly frameFlatCoverage:{indices:number[];bit:number}[]=[];
  private flatReplace=0;
  /**
   * Occlusion resolved once per `load()`: occluded part index → its occluders'
   * part indices and its field. Empty for a model without the field, and then
   * the frame loop does no per-part lookup.
   */
  private partOcclusions = new Map<
    number,
    { occluders: number[]; occlusion: IkiOcclusion }
  >();

  constructor(private readonly canvas: HTMLCanvasElement) {
    const gl = canvas.getContext("webgl2", {
      alpha: true,
      // The whole pipeline is premultiplied-alpha: textures are uploaded
      // premultiplied, the fragment shader keeps them so, the blend function
      // is ONE / ONE_MINUS_SRC_ALPHA, and the page compositor reads the
      // framebuffer as premultiplied. Straight-alpha (`premultipliedAlpha: false`) cannot
      // be made consistent with SRC_ALPHA-style blending: semi-transparent
      // pixels over a transparent background come out premultiplied anyway
      // and composite too dark.
      premultipliedAlpha: true,
      // Stencil buffer backs clip masks (a part rendered only inside its masks'
      // coverage) and occlusion (a part hidden inside its occluders'). Granted by every modern browser; the load() guard reports if not.
      stencil: true,
    });
    if (!gl) throw new Error("WebGL2 is not available in this browser");
    this.gl = gl;
    this.stencilAvailable = gl.getContextAttributes()?.stencil ?? false;
    this.stencilBits=Number(gl.getParameter(gl.STENCIL_BITS))||0;

    this.program = createProgram(gl, VERTEX_SHADER, FRAGMENT_SHADER);
    this.uMatrix = getUniform(gl, this.program, "u_matrix");
    this.uColor = getUniform(gl, this.program, "u_color");
    this.uUseTexture = getUniform(gl, this.program, "u_useTexture");
    this.uTex = getUniform(gl, this.program, "u_tex");
    this.uUvOffset = getUniform(gl, this.program, "u_uvOffset");
    this.uUvScale = getUniform(gl, this.program, "u_uvScale");
    this.uUseMeshUv = getUniform(gl, this.program, "u_useMeshUv");
    this.uAlphaCutoff = getUniform(gl, this.program, "u_alphaCutoff");
    this.uMultiplyFactor = getUniform(gl, this.program, "u_multiplyFactor");
    // Attribute locations are fixed for this program. Capture them once in
    // the quad and mesh VAOs, not repeatedly during painter/stencil passes.
    this.aPos = gl.getAttribLocation(this.program, "a_pos");
    this.aUv = gl.getAttribLocation(this.program, "a_uv");

    this.quad = createUnitQuad(gl);
    const quadVao=gl.createVertexArray();
    if(!quadVao){gl.deleteBuffer(this.quad);gl.deleteProgram(this.program);throw Error("Iki: failed to allocate quad vertex array");}
    this.quadVao=quadVao;
    gl.bindVertexArray(quadVao);
    gl.bindBuffer(gl.ARRAY_BUFFER,this.quad);
    gl.enableVertexAttribArray(this.aPos);
    gl.vertexAttribPointer(this.aPos,2,gl.FLOAT,false,0,0);
    gl.disableVertexAttribArray(this.aUv);
    gl.bindVertexArray(null);

    gl.enable(gl.BLEND);
    // Premultiplied-alpha "over": the shader already multiplied rgb by alpha.
    // (See the premultipliedAlpha context note above — SRC_ALPHA blending into
    // a straight-alpha canvas darkens semi-transparent parts.)
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
  }

  /**
   * Load a model and reset parameters to their defaults. All textures are
   * decoded and uploaded before the model is swapped in — the swap is atomic,
   * so you never see a partially-textured frame. `start()` may be called any
   * time, but nothing renders until the first `load()` resolves. For an
   * embedded `data:` atlas this is near-instant.
   *
   * Individual texture decode/upload failures are non-fatal: they are logged
   * via `console.error`, the affected parts are skipped, and `load()` still
   * resolves — the returned {@link IkiLoadResult} lists the indices of any
   * textures that failed, so a host can detect and report a partial load. The
   * model is assumed already validated by `@ikijs/format`.
   *
   * Mesh buffer allocation failure IS fatal (unlike per-texture skip) because
   * textures have an `IkiLoadResult.failedTextures` reporting surface and mesh
   * buffers have none — there is no partial-mesh concept in the format.
   *
   * AWAIT THIS before reading {@link getParameters}. The swap happens after
   * texture decoding, so an un-awaited `load()` leaves the parameter store
   * empty for the rest of the tick; `getParameters` reports that case rather
   * than letting a host conclude the model drives nothing.
   */
  async load(model: IkiModel, resolveLocalTexture?: (source: string, index: number) => Promise<Blob>): Promise<IkiLoadResult> {
    // `finally` rather than a reset before each `return`: a fatal mesh-buffer
    // throw must not latch this on and make every later getParameters() a
    // false alarm.
    const generation=++this.loadGeneration;
    this.releasePendingTextures();
    this.loadPending = true;
    try {
      return await this.adoptModel(model, resolveLocalTexture,generation);
    } finally {
      if(generation===this.loadGeneration){
        this.loadPending = false;
        this.discardPendingTextures=undefined;
      }
    }
  }

  /**
   * Supersede any in-flight {@link load} as a newer one would: it resolves
   * `{ superseded: true, failedTextures: [] }` and adopts nothing. The
   * installed model stays and keeps rendering. For a host whose next request
   * failed before it reached `load()` (its fetch errored), which would
   * otherwise let the older load land after it. A no-op with no load pending.
   */
  cancelLoad(): void {
    ++this.loadGeneration;
    this.releasePendingTextures();
    this.loadPending=false;
  }

  private releasePendingTextures():void{
    const discard=this.discardPendingTextures;
    this.discardPendingTextures=undefined;
    discard?.();
  }

  private async adoptModel(model: IkiModel, resolveLocalTexture: ((source: string,index:number)=>Promise<Blob>)|undefined,generation:number): Promise<IkiLoadResult> {
    const { gl } = this;
    if(this.destroyed)return {failedTextures:[],superseded:true};
    if(model.parts.some(p=>p.clip?.nested)&&(!this.stencilAvailable||this.stencilBits<4))
      throw new Error("Nested masks require four stencil bits");

    const sources = model.textures ?? [];
    const uploaded: (WebGLTexture | null)[] = [];
    const nextKeys=new Map<string|Blob,WebGLTexture>();
    const installed=new Set(this.textures.filter((t):t is WebGLTexture=>t!==null));
    const previousKeys=this.textureKeys;
    // A stale load can only release textures it created, not borrowed
    // installed handles (which a newer load may already have retired).
    const discard=()=>{
      deleteUploadedTextures(gl,uploaded,installed);
      // The stale coroutine may finish later. Empty its own staging tables
      // now so neither its final cleanup nor a new load retires them twice.
      uploaded.length=0;
      nextKeys.clear();
    };
    this.discardPendingTextures=discard;
    const superseded = () => generation !== this.loadGeneration || this.destroyed;

    // Queried once per load, not per texture: a GL parameter read is a driver
    // round-trip and this bound is constant for the context's lifetime.
    // `getParameter` yields null on a LOST context — reachable here, because
    // load() awaits decoding — and `width > null` coerces to `width > 0`, which
    // would reject every texture and blame a "nullpx limit". Skip the bound
    // instead when it is unavailable; the upload path below reports the real
    // failure.
    const maxTextureSizeRaw: unknown = gl.getParameter(gl.MAX_TEXTURE_SIZE);
    const maxTextureSize =
      typeof maxTextureSizeRaw === "number" ? maxTextureSizeRaw : undefined;
    if (maxTextureSize === undefined) {
      // A non-number here has one cause: the context is gone. Report it, because
      // the drain below consumes the single CONTEXT_LOST_WEBGL the spec
      // guarantees, and a model of implicit quads would otherwise adopt cleanly
      // and blame "textures failed to load".
      console.error("Iki: WebGL context lost during load()");
    }

    // [7] getError returns the OLDEST latched error and says nothing about which
    // call produced it, so anything the render loop left pending during the
    // await would be pinned on the first texture. Start from a clean slate.
    drainGlErrors(gl);

    // Upload one decoded page at a time, then close its bitmap before the
    // next decode. Preserve index alignment and atomic adoption.
    const upload = (bitmap: ImageBitmap, i: number): WebGLTexture | null => {
      // An atlas wider than the driver's limit uploads as a GL error and leaves
      // a non-null but unsamplable texture, which would then render as black
      // rather than being reported. Reject it up front instead.
      if (
        maxTextureSize !== undefined &&
        (bitmap.width > maxTextureSize || bitmap.height > maxTextureSize)
      ) {
        console.error(
          `Iki: textures[${i}] is ${bitmap.width}x${bitmap.height}, over this device's ${maxTextureSize}px limit`,
        );
        bitmap.close();
        return null;
      }

      const texture = gl.createTexture();
      if (!texture) {
        bitmap.close();
        console.error(`Iki: failed to allocate GL texture for textures[${i}]`);
        return null;
      }
      try {
      gl.bindTexture(gl.TEXTURE_2D, texture);
      // Upload PREMULTIPLIED so LINEAR filtering happens on premultiplied
      // texels. Sampled straight, a texel at an alpha edge blends its rgb with
      // whatever rgb its transparent neighbour happens to carry — black, or
      // the palette entry a quantized atlas stored there — and a part whose
      // edge sits on skin (the nose cut out of the face) drew a one-pixel
      // outline of that colour; hair strands got a speckled fringe the same
      // way. Premultiplied, a transparent texel contributes nothing.
      gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
      // Clear again so the check after texImage2D can only reflect texImage2D.
      drainGlErrors(gl);
      gl.texImage2D(
        gl.TEXTURE_2D,
        0,
        gl.RGBA,
        gl.RGBA,
        gl.UNSIGNED_BYTE,
        bitmap,
      );
      // Out-of-memory and other upload failures surface only here; without the
      // check the slot stays non-null and is reported as a successful load.
      const uploadError = gl.getError();
      if (uploadError !== gl.NO_ERROR) {
        gl.deleteTexture(texture);
        console.error(
          `Iki: failed to upload textures[${i}] (GL error 0x${uploadError.toString(16)})`,
        );
        return null;
      }
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      return texture;
      } catch (error) { gl.deleteTexture(texture); throw error; }
      finally { bitmap.close(); }
    };
    try {
      for (let i = 0; i < sources.length; i++) {
        if (superseded()) break;
        let bitmap: ImageBitmap | null = null,key:string|Blob|undefined;
        try {
          const source=sources[i].source;
          if(source.startsWith("data:"))key=source;
          else if(/^sbr-texture:[a-f0-9]{64}$/.test(source)&&resolveLocalTexture)key=await resolveLocalTexture(source,i);
          else console.warn("Iki: external texture sources are unsupported in v1; skipping",source.slice(0,32));
          if(superseded())break;
          const reused=key!==undefined&&!gl.isContextLost()?(nextKeys.get(key)??previousKeys.get(key)):undefined;
          if(reused&&key!==undefined){uploaded.push(reused);nextKeys.set(key,reused);continue;}
          if(key!==undefined){
            const blob=typeof key==="string"?await(await fetch(key)).blob():key;
            if(superseded())break;
            bitmap=await decodeTexture(blob);
          }
        } catch (error) {
          if (!superseded()) console.error(`Iki: failed to decode textures[${i}]`, error);
        }
        if (superseded()) { bitmap?.close(); break; }
        const texture=bitmap?upload(bitmap,i):null;
        uploaded.push(texture);
        if(texture&&key!==undefined)nextKeys.set(key,texture);
      }
    } catch (error) {
      discard();
      throw error;
    }
    if (superseded()) {
      discard();
      return { failedTextures: [], superseded: true };
    }

    // Build the new model's render state into LOCAL variables BEFORE adopting
    // anything. Do NOT read this.parts here — it still points at the PREVIOUS
    // model until the adoption swap below; reading it would build buffers for
    // old parts keyed by the new loop's indices.
    const nextParts = [...model.parts].sort((a, b) => a.order - b.order);
    const nextPartMeshes = new Map<number, PartMesh>();
    const deformerById=new Map((model.deformers??[]).map(d=>[d.id,d]));
    const deformerDrivers=new Set<string>();
    for(const d of deformerById.values())appendPositionDrivers(d,deformerDrivers);
    const nextDeformerPose=new ParameterSnapshot(deformerDrivers);
    const currentPartBuffers:WebGLBuffer[]=[];
    let currentVao:WebGLVertexArrayObject|null=null;
    try{
    for (let i = 0; i < nextParts.length; i++) {
      const part = nextParts[i];
      if (!part.mesh) continue;

      const { mesh } = part;
      // Collect buffers as they are created so we can clean up on partial failure.
      const positionBuf = gl.createBuffer();
      if (!positionBuf) {
        throw new Error("Iki: failed to allocate mesh buffer");
      }
      currentPartBuffers.push(positionBuf);

      const uvBuf = gl.createBuffer();
      if (!uvBuf) {
        throw new Error("Iki: failed to allocate mesh buffer");
      }
      currentPartBuffers.push(uvBuf);

      const indexBuf = gl.createBuffer();
      if (!indexBuf) {
        throw new Error("Iki: failed to allocate mesh buffer");
      }

      currentPartBuffers.push(indexBuf);
      // All three buffers allocated — upload data into an isolated VAO.
      currentVao=gl.createVertexArray();
      if(!currentVao)throw Error("Iki: failed to allocate mesh vertex array");
      gl.bindVertexArray(currentVao);
      const rest = new Float32Array(mesh.vertices);
      // A mesh part whose `deformer` references a kind:"warp" deformer is a warp
      // child: it morphs every frame (bind→sample against the grid) even with no
      // part-local warps, so it also needs DYNAMIC_DRAW + scratch.
      const warpDeformer =
        part.deformer !== undefined
          ? model.deformers?.find(
              (d): d is IkiWarpDeformer =>
                d.kind === "warp" && d.id === part.deformer,
            )
          : undefined;
      const isWarpChild = warpDeformer !== undefined;
      // Only allocate scratch and use DYNAMIC_DRAW when this part has warps or a
      // warp2d, or is a warp child; the rest never morph and skip per-frame upload.
      const hasWarps =
        (part.warps?.length ?? 0) > 0 || part.warp2d !== undefined;
      const dynamic = hasWarps || isWarpChild;
      const scratch = dynamic
        ? new Float32Array(mesh.vertices.length)
        : undefined;
      // Only warp children with local keyforms need a second scratch.
      // Otherwise the authored Float32 rest vertices are already the input.
      const local = isWarpChild && hasWarps
        ? new Float32Array(mesh.vertices.length)
        : undefined;

      // Clear first so the check after uploads and attribute setup reflects only them.
      drainGlErrors(gl);

      gl.bindBuffer(gl.ARRAY_BUFFER, positionBuf);
      gl.bufferData(
        gl.ARRAY_BUFFER,
        rest,
        dynamic ? gl.DYNAMIC_DRAW : gl.STATIC_DRAW,
      );

      gl.bindBuffer(gl.ARRAY_BUFFER, uvBuf);
      gl.bufferData(
        gl.ARRAY_BUFFER,
        new Float32Array(mesh.uvs),
        gl.STATIC_DRAW,
      );

      // Vertex count is validator-capped at 65536, so Uint16 cannot wrap.
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, indexBuf);
      gl.bufferData(
        gl.ELEMENT_ARRAY_BUFFER,
        new Uint16Array(mesh.indices),
        gl.STATIC_DRAW,
      );

      // VAO captures attribute pointers, enable flags and element buffer.
      // ARRAY_BUFFER itself is not VAO state; dynamic uploads still bind it.
      gl.bindBuffer(gl.ARRAY_BUFFER,positionBuf);
      gl.enableVertexAttribArray(this.aPos);
      gl.vertexAttribPointer(this.aPos,2,gl.FLOAT,false,0,0);
      gl.bindBuffer(gl.ARRAY_BUFFER,uvBuf);
      gl.enableVertexAttribArray(this.aUv);
      gl.vertexAttribPointer(this.aUv,2,gl.FLOAT,false,0,0);

      // Allocation was checked above, but `bufferData` can still raise
      // OUT_OF_MEMORY and leave a valid-but-EMPTY buffer, which draws garbage or
      // nothing at all. The contract on this class calls a mesh-buffer failure
      // fatal precisely because it has no `failedTextures`-style reporting
      // surface — which only holds if the failure is detected here.
      const meshUploadError = gl.getError();
      if (meshUploadError !== gl.NO_ERROR) {
        throw new Error(
          `Iki: failed to upload mesh buffers for part "${part.id}" (GL error 0x${meshUploadError.toString(16)})`,
        );
      }

      let poseCache:ParameterSnapshot|undefined,localPose:ParameterSnapshot|undefined;
      if(local){
        const ids=new Set<string>();
        appendPositionDrivers(part,ids,false);
        localPose=new ParameterSnapshot(ids);
      }
      if(dynamic){
        const ids=new Set<string>();
        appendPositionDrivers(part,ids,isWarpChild);
        const visited=new Set<string>();
        let ancestor:IkiDeformer|undefined=warpDeformer;
        while(ancestor&&!visited.has(ancestor.id)){
          visited.add(ancestor.id);appendPositionDrivers(ancestor,ids);
          ancestor=ancestor.parent===undefined?undefined:deformerById.get(ancestor.parent);
        }
        poseCache=new ParameterSnapshot(ids);
      }
      nextPartMeshes.set(i, {
        vao:currentVao,
        position: positionBuf,
        uv: uvBuf,
        index: indexBuf,
        indexCount: mesh.indices.length,
        rest,
        scratch,
        warps: part.warps,
        warp2d: part.warp2d,
        warpDeformer,
        local,
        localPose,
        poseCache,
      });
      currentPartBuffers.length=0;
      currentVao=null;
    }
    gl.bindVertexArray(null);

    // Resolve clip groups once: consumer part index → mask part indices. The
    // model is already validated (every mask id maps to a unique mesh part), so
    // this is a plain id→index lookup, not a per-frame reconstruction.
    const nextClipGroups = new Map<number, number[]>();
    const indexById = new Map<string, number>();
    for (let i = 0; i < nextParts.length; i++) {
      indexById.set(nextParts[i].id, i);
    }
    for (let i = 0; i < nextParts.length; i++) {
      const clip = nextParts[i].clip;
      if (!clip) continue;
      const maskIndices = clip.masks
        .map((maskId) => indexById.get(maskId))
        .filter((mi): mi is number => mi !== undefined);
      if (maskIndices.length > 0) nextClipGroups.set(i, maskIndices);
    }
    const nextOcclusions = new Map<
      number,
      { occluders: number[]; occlusion: IkiOcclusion }
    >();
    for (let i = 0; i < nextParts.length; i++) {
      const occlusion = nextParts[i].occlusion;
      if (!occlusion) continue;
      const occluders = occlusion.by
        .map((id) => indexById.get(id))
        .filter((oi): oi is number => oi !== undefined);
      if (occluders.length > 0) {
        nextOcclusions.set(i, { occluders, occlusion });
      }
    }
    if (nextClipGroups.size > 0 && !this.stencilAvailable) {
      console.error(
        "Iki: model uses clip masks but this WebGL2 context has no stencil buffer; rendering unclipped",
      );
    }
    if (nextOcclusions.size > 0 && !this.stencilAvailable) {
      console.error(
        "Iki: model uses occlusion but this WebGL2 context has no stencil buffer; rendering unhidden",
      );
    }

    // Atomic adoption: release the previous model's part-mesh buffers and textures,
    // then adopt the new model's state in a single block so the render loop
    // never sees a half-adopted model.
    const nextParams=new ParameterStore(model.parameters);
    deletePartMeshBuffers(gl, this.partMeshes);
    deleteUploadedTextures(gl,this.textures,new Set(uploaded.filter((t):t is WebGLTexture=>t!==null)));

    this.model = model;
    this.params = nextParams;
    this.parts = nextParts;
    this.poseDrawOrder=nextParts.some(p=>p.orderTrack)?new PoseDrawOrder(nextParts):undefined;
    this.partMeshes = nextPartMeshes;
    this.frameFlatCoverage.length=0;this.frameClipCoverage=undefined;
    this.deformerPose=nextDeformerPose;this.resolvedDeformers=undefined;
    this.partClipGroups = nextClipGroups;
    this.partOcclusions = nextOcclusions;
    this.textures = uploaded;
    this.textureKeys=nextKeys;
    // Ownership has moved to the installed model. Cancellation must no
    // longer treat these handles as staged (even before load finally runs).
    this.discardPendingTextures=undefined;
    this.frameTexture=undefined;this.frameVao=undefined;
    this.frameTransforms.length=0;this.frameMatrices.length=0;

    return {
      failedTextures: uploaded.flatMap((t, i) => (t === null ? [i] : [])),
      superseded: false,
    };
    }catch(error){
      gl.bindVertexArray(null);
      if(currentVao)gl.deleteVertexArray(currentVao);
      for(const b of currentPartBuffers)gl.deleteBuffer(b);
      deletePartMeshBuffers(gl,nextPartMeshes);discard();throw error;
    }
  }

  /**
   * Start the render loop. Safe to call more than once, and a no-op after
   * {@link destroy} — the program and buffers the loop draws with are gone, so
   * restarting would only spray GL errors.
   */
  start(): void {
    if (this.rafId !== undefined || this.destroyed) return;
    const loop = (): void => {
      this.renderFrame();
      this.rafId = requestAnimationFrame(loop);
    };
    this.rafId = requestAnimationFrame(loop);
  }

  stop(): void {
    if (this.rafId === undefined) return;
    cancelAnimationFrame(this.rafId);
    this.rafId = undefined;
  }

  /**
   * Set a parameter value (clamped to its range). Unknown ids and non-finite
   * values are ignored — see {@link ParameterStore.set}.
   */
  setParameter(id: string, value: number): void {
    this.params.set(id, value);
  }

  /**
   * Frame the canvas on `view` (centre and size in model units) instead of the
   * model's box, which is the default. Pass a wider view for a full body whose
   * raised arms leave the box (how much room is the host's call: a combined
   * pose sets the reach), or a smaller one for a face crop. Parts clip at the
   * canvas's edge, never at the view. The view survives `load()`; `setView()`
   * with no argument restores the default. Throws on a non-finite centre or a
   * non-positive size.
   */
  setView(view?: IkiView): void {
    this.view = view ? checkedView(view) : undefined;
  }
  /** Copy the host view for temporary evidence rendering, not model data. */
  getView(): IkiView | undefined {
    return this.view ? {...this.view} : undefined;
  }

  /**
   * Current value of a parameter, or 0 for an unknown id.
   *
   * Hosts need this to avoid shadowing the engine's state: the motion drivers
   * read the live pose to compute the next one, and without a read accessor
   * every host has to keep its own mirror of what it last wrote — and keep that
   * mirror's clamping in step with {@link ParameterStore} by hand.
   */
  getParameter(id: string): number {
    return this.params.get(id);
  }

  /**
   * The model's parameter descriptors, for building UI or host wiring.
   *
   * Empty until the first {@link load} resolves. Reaching it through an
   * un-awaited `load()` is the one mistake in this class that produces no
   * error and no motion: the caller gets `[]`, concludes the model has no
   * parameters, and drives nothing — so that case is reported instead of
   * being indistinguishable from a model that really declares none. A
   * reload is deliberately NOT reported: those parameters are stale rather
   * than absent, and warning there would fire on legitimate concurrent reads.
   */
  getParameters(): IkiParameter[] {
    if (
      this.loadPending &&
      this.model === undefined &&
      !this.warnedLoadUnfinished
    ) {
      this.warnedLoadUnfinished = true;
      console.error(
        "Iki: getParameters() ran before load() finished, so it returned an empty list — await load() before reading parameters.",
      );
    }
    return this.params.list();
  }

  destroy(): void {
    if(this.destroyed)return;
    this.stop();
    // Invalidate any in-flight load so it bails before touching GL state.
    this.destroyed = true;
    ++this.loadGeneration;
    this.releasePendingTextures();
    const { gl } = this;
    deleteUploadedTextures(gl,this.textures);
    this.textures = [];
    this.textureKeys.clear();this.loadPending=false;
    this.frameTexture = undefined;this.frameVao=undefined;
    this.frameTransforms.length=0;this.frameMatrices.length=0;
    this.frameFlatCoverage.length=0;this.frameClipCoverage=undefined;
    deletePartMeshBuffers(gl, this.partMeshes);
    this.partMeshes = new Map();
    this.deformerPose=undefined;this.resolvedDeformers=undefined;
    this.partClipGroups.clear();
    this.partOcclusions.clear();
    this.parts = [];
    this.poseDrawOrder=undefined;
    this.model = undefined;
    this.params = new ParameterStore([]);
    gl.bindVertexArray(null);
    gl.deleteVertexArray(this.quadVao);
    gl.deleteBuffer(this.quad);
    gl.deleteProgram(this.program);
  }

  /** Synchronous diagnostic draw into the same canvas. No model mutation,
   * texture reload or persistent layer filter. The caller must restore the
   * normal frame after reading it in the same JS turn. Mask-source draws
   * remain available even when their normal color draw is omitted. */
  renderLayerReview(size:{width:number;height:number},id:string,mode:"isolated"|"raw"|"omit"):void {
    const index=this.parts.findIndex(p=>p.id===id);
    if(this.destroyed||!this.model||this.loadPending||index<0||!["isolated","raw","omit"].includes(mode))throw Error("Layer review unavailable");
    if(this.gl.isContextLost())throw Error("Layer review context lost");
    if(this.parts[index].blendMode&&this.parts[index].blendMode!=="normal")throw Error("Layer review requires normal blend");
    this.renderFrame(size,{index,mode});
  }

  /** Review-only comparison of an adjacent generated pair in its base
   * painter order, without changing model fields or other tracks. */
  renderStaticPairReview(size:{width:number;height:number},ids:readonly [string,string]):void{
    const a=this.parts.findIndex(p=>p.id===ids[0]),b=this.parts.findIndex(p=>p.id===ids[1]);
    if(this.destroyed||!this.model||this.loadPending||this.gl.isContextLost()||a<0||b!==a+1||
       !this.parts[a].orderTrack||!this.parts[b].orderTrack)throw Error("Static pair review unavailable");
    this.renderFrame(size,undefined,[a,b]);
  }

  /** Review-only same-eye fallback for a leaf nested pupil. Reuse the
   * ordinary flat stencil path without editing the loaded model or graph. */
  renderEyeMaskReview(size:{width:number;height:number},id:string,mode:"isolated"|"full"):void{
    const side=/^pupil_([LR])$/.exec(id)?.[1],index=this.parts.findIndex(p=>p.id===id);
    const iris=this.parts.findIndex(p=>p.id==="iris_"+side),eye=this.parts.findIndex(p=>p.id==="eye_"+side);
    if(this.destroyed||!this.model||this.loadPending||this.gl.isContextLost()||!this.stencilAvailable||
       !side||index<0||iris<0||eye<0||!["isolated","full"].includes(mode))throw Error("Eye mask review unavailable");
    const target=this.parts[index],source=this.parts[iris],white=this.parts[eye];
    if(target.clip?.nested!==true||target.clip.masks.length!==1||target.clip.masks[0]!==source.id||
       source.clip?.nested||source.clip?.masks.length!==1||source.clip.masks[0]!==white.id||
       white.clip||white.occlusion||target.occlusion||source.occlusion||target.blendMode&&target.blendMode!=="normal"||
       this.parts.some(p=>p.clip?.masks.includes(id)||p.occlusion?.by.includes(id)))throw Error("Unsupported eye mask review");
    this.renderFrame(size,mode==="isolated"?{index,mode:"isolated"}:undefined,undefined,{index,mask:eye});
  }

  /** Temporary same-eye horizontal binding candidate; no model adoption. */
  renderGazeReview(size:{width:number;height:number},updates:readonly {id:string;bindings:NonNullable<IkiPart["bindings"]>}[],layer?:{id:string;mode:"isolated"|"raw"|"omit"}):void{
    if(this.destroyed||!this.model||this.loadPending||this.gl.isContextLost()||!this.stencilAvailable||!updates.length||updates.length>3||new Set(updates.map(u=>u.id)).size!==updates.length)throw Error("Gaze review unavailable");
    const side=/^(?:iris|pupil|highlight)_([LR])$/.exec(updates[0].id)?.[1];
    const originals=updates.map(u=>{
      const index=this.parts.findIndex(p=>p.id===u.id),p=this.parts[index];
      if(!side||!new RegExp("^(?:iris|pupil|highlight)_"+side+"$").test(u.id)||!p?.bindings||p.bindings.length!==u.bindings.length||
        p.bindings.some((b,i)=>{const n=u.bindings[i];return b.parameter!==n.parameter||b.channel!==n.channel||!Number.isFinite(n.from)||!Number.isFinite(n.to)||
          (b.parameter==="ParamEyeBallX"&&b.channel==="translateX"?(n.from!==-n.to||Math.abs(n.to)>Math.abs(b.to)||n.to*b.to<0):(b.from!==n.from||b.to!==n.to));}))throw Error("Unsupported gaze diagnostic");
      return {index,part:p,bindings:u.bindings};
    });
    const index=layer?this.parts.findIndex(p=>p.id===layer.id):-1;
    if(layer&&(index<0||!["isolated","raw","omit"].includes(layer.mode)))throw Error("Gaze review layer unavailable");
    try{
      for(const row of originals)this.parts[row.index]={...row.part,bindings:row.bindings};
      this.renderFrame(size,layer?{index,mode:layer.mode}:undefined);
    }finally{for(const row of originals)this.parts[row.index]=row.part;}
  }

  private renderFrame(captureSize?: {width:number;height:number},review?:{index:number;mode:"isolated"|"raw"|"omit"},staticPair?:readonly [number,number],eyeMask?:{index:number;mask:number}): void {
    const { gl, canvas } = this;

    // Optional synchronous review capture, independent of responsive UI.
    // Ordinary animation frames keep their original device-pixel sizing.
    if(captureSize&&(!Number.isSafeInteger(captureSize.width)||!Number.isSafeInteger(captureSize.height)||captureSize.width<1||captureSize.height<1||captureSize.width>1024||captureSize.height>1024))throw Error("Invalid review capture size");
    const dpr = window.devicePixelRatio || 1;
    const width = captureSize?.width ?? Math.max(1, Math.floor(canvas.clientWidth * dpr));
    const height = captureSize?.height ?? Math.max(1, Math.floor(canvas.clientHeight * dpr));
    if (canvas.width !== width || canvas.height !== height) {
      canvas.width = width;
      canvas.height = height;
    }

    gl.viewport(0, 0, width, height);
    gl.clearColor(0, 0, 0, 0);
    gl.stencilMask(0xff);
    gl.clearStencil(0);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.STENCIL_BUFFER_BIT);

    if (!this.model) return;

    // Fit the view into the drawing buffer, preserving aspect, and convert
    // model units to clip space. Unset, the view is the model's box: the fit
    // the player always had.
    const { width: modelW, height: modelH } = this.model.canvas;
    const project = projectView(
      width,
      height,
      this.view ?? { x: 0, y: 0, width: modelW, height: modelH },
    );

    gl.useProgram(this.program);
    ++this.frameSerial;
    this.frameTexture = undefined;
    // Reset across frames: model loads and canvas resizes may change GL state.
    this.frameVao=undefined;this.frameUseTexture=undefined;this.frameUseMeshUv=undefined;
    this.frameClipCoverage = undefined;
    this.frameFlatCoverage.length=0;this.flatReplace=0;
    this.frameTransforms.length=0;this.frameMatrices.length=0;
    gl.activeTexture(gl.TEXTURE0);
    gl.uniform1i(this.uTex, 0);

    // Every deformer for this frame: matrix worlds, and warp grids (grid
    // keyforms + parent matrix affine). Warp-child mesh parts sample the grids
    // instead of riding the affine dWorld·TRS chain.
    if(this.model.deformers?.length&&(!this.resolvedDeformers||!this.deformerPose?.matches(this.params))){
      this.resolvedDeformers=resolveDeformers(this.model.deformers,this.params);
      this.deformerPose?.record(this.params);
    }
    const deformerWorlds = this.resolvedDeformers?.worlds;
    const warpGrids = this.resolvedDeformers?.grids;

    // u_alphaCutoff defaults to 0 (no fragment is discarded) for normal parts;
    // the mask-write pass raises it temporarily (see drawClipped).
    gl.uniform1f(this.uAlphaCutoff, 0);
    gl.uniform1i(this.uMultiplyFactor, 0);
    let drawOrder=this.poseDrawOrder?.resolve(this.params);
    if(staticPair&&drawOrder){
      const [a,b]=staticPair,ai=drawOrder.indexOf(a),bi=drawOrder.indexOf(b);
      if(ai<0||bi<0||Math.abs(ai-bi)!==1)throw Error("Review pair is not adjacent");
      if(ai>bi){const copy=[...drawOrder];copy[bi]=a;copy[ai]=b;drawOrder=copy;}
    }
    for (let slot = 0; slot < this.parts.length; slot++) {
      const index=drawOrder?.[slot]??slot;
      if(review){
        if(review.mode==="omit"?index===review.index:index!==review.index)continue;
        if(review.mode==="raw"){
          this.drawPart(index,project,deformerWorlds,warpGrids);
          continue;
        }
      }
      const override=eyeMask?.index===index;
      const maskIndices = override?[eyeMask!.mask]:this.partClipGroups.get(index);
      if (maskIndices && this.stencilAvailable) {
        this.drawClipped(
          index,
          maskIndices,
          project,
          deformerWorlds,
          warpGrids,
          override?false:undefined,
        );
      } else {
        const occlusion =
          this.partOcclusions.size > 0
            ? this.partOcclusions.get(index)
            : undefined;
        const amount =
          occlusion && this.stencilAvailable
            ? occlusionAmount(
                occlusion.occlusion,
                this.params.get(occlusion.occlusion.parameter),
              )
            : 0;
        if (occlusion && amount > 0) {
          this.drawOccluded(
            index,
            occlusion.occluders,
            amount,
            project,
            deformerWorlds,
            warpGrids,
          );
        } else {
          // Unclipped (or stencil unavailable — load() already reported it).
          this.drawPart(index, project, deformerWorlds, warpGrids);
        }
      }
    }
  }

  /**
   * Draw an occluded part: stencil the union of its occluders' coverage (as a
   * mask's, colour-free, at the half-opaque contour), then draw the part once
   * outside it at full strength and, when the amount is under 1, once inside
   * it at `1 − amount`. Each sample gets exactly one copy, so there is no seam
   * and nothing of the part shows through an occluder's translucent pixels.
   * Restores the same state as {@link drawClipped}.
   */
  private drawOccluded(
    index: number,
    occluderIndices: number[],
    amount: number,
    project: Affine,
    deformerWorlds: Map<string, Affine> | undefined,
    warpGrids: Map<string, ResolvedWarpGrid> | undefined,
  ): void {
    const { gl } = this;

    gl.enable(gl.STENCIL_TEST);
    try{
      const bit=this.flatCoverage(occluderIndices,project,deformerWorlds,warpGrids);
      gl.uniform1f(this.uAlphaCutoff,0);
      gl.colorMask(true,true,true,true);
      gl.stencilMask(0);
      gl.stencilOp(gl.KEEP,gl.KEEP,gl.KEEP);
      gl.stencilFunc(gl.NOTEQUAL,bit,bit);
      this.drawPart(index,project,deformerWorlds,warpGrids);
      if(amount<1){
        gl.stencilFunc(gl.EQUAL,bit,bit);
        this.drawPart(index,project,deformerWorlds,warpGrids,1-amount);
      }
    }finally{this.restoreCoverageState();}
  }

  private restoreCoverageState():void{
    const gl=this.gl;
    gl.uniform1f(this.uAlphaCutoff,0);
    gl.colorMask(true,true,true,true);
    gl.disable(gl.STENCIL_TEST);
    gl.stencilMask(0xff);
    gl.stencilFunc(gl.ALWAYS,0,0xff);
    gl.stencilOp(gl.KEEP,gl.KEEP,gl.KEEP);
  }

  /**
   * Draw a clipped part: stencil the union of its masks' alpha coverage, then
   * draw the part only where the stencil was written. The mask parts also draw
   * normally in their own `order` slot — this is an EXTRA, color-free pass over
   * the same per-frame deformed geometry. All stencil/colorMask state the pass
   * touches is restored before returning so later parts are unaffected.
   */
  private drawClipped(
    index: number,
    maskIndices: number[],
    project: Affine,
    deformerWorlds: Map<string, Affine> | undefined,
    warpGrids: Map<string, ResolvedWarpGrid> | undefined,
    nestedOverride?:boolean,
  ): void {
    const { gl } = this;

    const nested=nestedOverride??(this.parts[index].clip?.nested===true);
    const prior=this.frameClipCoverage;
    const reuse=prior!==undefined&&prior.nested===nested&&prior.indices.length===maskIndices.length&&prior.indices.every((v,i)=>v===maskIndices[i]);
    // Opt-in nested coverage uses one scratch bit per recursion level.
    // Independent flat masks retain the original single-bit path.
    if(nested){
      gl.enable(gl.STENCIL_TEST);
      gl.colorMask(false,false,false,false);
      gl.uniform1f(this.uAlphaCutoff,MASK_ALPHA_CUTOFF);
      try{
        if(!reuse){
          this.frameClipCoverage=undefined;
          // Low-bit fallback shares nested scratch and cannot survive it.
          if(this.stencilBits<5){this.frameFlatCoverage.length=0;this.flatReplace=0;}
          this.writeNestedUnion(maskIndices,0,project,deformerWorlds,warpGrids);
          this.frameClipCoverage={indices:maskIndices,nested};
        }
        gl.uniform1f(this.uAlphaCutoff,0);
        gl.colorMask(true,true,true,true);
        gl.stencilMask(0);
        gl.stencilOp(gl.KEEP,gl.KEEP,gl.KEEP);
        gl.stencilFunc(gl.EQUAL,1,1);
        this.drawPart(index,project,deformerWorlds,warpGrids);
      }finally{this.restoreCoverageState();}
      return;
    }

    gl.enable(gl.STENCIL_TEST);
    try{
      const bit=this.flatCoverage(maskIndices,project,deformerWorlds,warpGrids);
      gl.uniform1f(this.uAlphaCutoff,0);
      gl.colorMask(true,true,true,true);
      gl.stencilMask(0);
      gl.stencilFunc(gl.EQUAL,bit,bit);
      gl.stencilOp(gl.KEEP,gl.KEEP,gl.KEEP);
      this.drawPart(index,project,deformerWorlds,warpGrids);
    }finally{this.restoreCoverageState();}
  }

  /** Exact flat alpha union. Only the selected bit is cleared on eviction;
   * other unions and nested scratch are unaffected. No cross-frame state
   * or framebuffer/texture allocation. FIFO replacement is bounded by
   * the actual context stencil bit count (at most four high bits). */
  private flatCoverage(indices:number[],project:Affine,deformerWorlds:Map<string,Affine>|undefined,warpGrids:Map<string,ResolvedWarpGrid>|undefined):number{
    const slots=this.frameFlatCoverage;
    const prior=slots.find(s=>s.indices.length===indices.length&&s.indices.every((v,i)=>v===indices[i]));
    if(prior)return prior.bit;
    const gl=this.gl,high=this.stencilBits>=5;
    const capacity=high?Math.min(4,this.stencilBits-4):1;
    const replace=slots.length>=capacity;
    const slot=replace?this.flatReplace:slots.length;
    const bit=1<<(high?slot+4:0);
    gl.stencilMask(bit);
    // Fresh high bits are zero from the frame's full clear. The low bit
    // may contain nested scratch even after its cached entry was dropped.
    if(replace||!high){
      gl.clearStencil(0);gl.clear(gl.STENCIL_BUFFER_BIT);
    }
    if(!high)this.frameClipCoverage=undefined;
    gl.colorMask(false,false,false,false);
    gl.stencilFunc(gl.ALWAYS,bit,bit);
    gl.stencilOp(gl.KEEP,gl.KEEP,gl.REPLACE);
    gl.uniform1f(this.uAlphaCutoff,MASK_ALPHA_CUTOFF);
    for(const index of indices)this.drawPart(index,project,deformerWorlds,warpGrids,1,true);
    slots[slot]={indices,bit};
    if(replace)this.flatReplace=(slot+1)%capacity;
    return bit;
  }

  /** Build the union at bit 2^depth. Each clipped source intersects its
   * own alpha coverage with the recursively built child union. Clearing only
   * the current scratch bit preserves earlier siblings and ancestor unions.
   */
  private writeNestedUnion(indices:number[],depth:number,project:Affine,deformerWorlds:Map<string,Affine>|undefined,warpGrids:Map<string,ResolvedWarpGrid>|undefined):void{
    if(depth>=4)throw new Error("Nested mask depth exceeded");
    const gl=this.gl,bit=1<<depth,childBit=bit<<1;
    gl.stencilMask(bit);
    gl.clearStencil(0);
    gl.clear(gl.STENCIL_BUFFER_BIT);
    for(const index of indices){
      const children=this.partClipGroups.get(index);
      if(children?.length)this.writeNestedUnion(children,depth+1,project,deformerWorlds,warpGrids);
      gl.stencilMask(bit);
      if(children?.length)gl.stencilFunc(gl.EQUAL,bit|childBit,childBit);
      else gl.stencilFunc(gl.ALWAYS,bit,bit);
      gl.stencilOp(gl.KEEP,gl.KEEP,gl.REPLACE);
      this.drawPart(index,project,deformerWorlds,warpGrids,1,true);
    }
  }

  /**
   * Draw a single part with its full per-part material + geometry state. Shared
   * by the normal pass, the stencil coverage-write passes (clip masks and
   * occluders), the masked consumer draw and the occluded draws — so every path
   * prepares the SAME complete uniform/texture/VBO state (the caller only sets
   * stencil/colorMask/u_alphaCutoff around it). `fade` scales the part's alpha
   * (an occluded part inside its coverage draws at `1 − amount`).
   */
  private drawPart(
    index: number,
    project: Affine,
    deformerWorlds: Map<string, Affine> | undefined,
    warpGrids: Map<string, ResolvedWarpGrid> | undefined,
    fade = 1,
    coverageOnly = false,
  ): void {
    const { gl } = this;
    const part = this.parts[index];
    const texture = part.texture
      ? this.textures[part.texture.index]
      : undefined;
    // A textured part whose slot is null (skipped/failed) draws nothing.
    if (part.texture && !texture) return;

    const t = this.frameTransforms[index]??(this.frameTransforms[index]=this.evaluate(part));
    // Warp-child mesh parts bypass the affine dWorld·TRS chain entirely: their
    // vertices are computed by the per-frame grid pipeline below (which bakes
    // part TRS into model-space positions), so u_matrix carries ONLY the view
    // projection.
    const warpChild = this.partMeshes.get(index)?.warpDeformer;
    // clip <- project <- [deformer?] <- translate <- rotate <- scale(size)
    let m=this.frameMatrices[index];
    if(!m){
    if (warpChild) {
      m = project;
    } else if (part.deformer !== undefined) {
      const dWorld = deformerWorlds!.get(part.deformer);
      if (!dWorld) {
        throw new Error(
          `part "${part.id}" references unknown deformer "${part.deformer}"`,
        );
      }
      m = multiply(multiply(project, dWorld), translate(t.x, t.y));
      m = multiply(m, rotate(t.rotation));
      m = multiply(m, scale(part.width * t.scaleX, part.height * t.scaleY));
    } else {
      m = multiply(project, translate(t.x, t.y));
      m = multiply(m, rotate(t.rotation));
      m = multiply(m, scale(part.width * t.scaleX, part.height * t.scaleY));
    }
    this.frameMatrices[index]=m;
    }

    // Coverage-only stencil writes never run color material passes.
    const mode=coverageOnly?"normal":part.blendMode??"normal";
    const [r, g, b, a] = part.color;
    gl.uniformMatrix3fv(this.uMatrix, false, toMat3(m,this.matrixUniform));
    gl.uniform4f(this.uColor, r, g, b, a * t.opacity * fade);

    const textured=!!(part.texture&&texture),meshUv=!!part.mesh;
    if(this.frameUseTexture!==textured){
      gl.uniform1i(this.uUseTexture,textured?1:0);this.frameUseTexture=textured;
    }
    if(this.frameUseMeshUv!==meshUv){
      gl.uniform1i(this.uUseMeshUv,meshUv?1:0);this.frameUseMeshUv=meshUv;
    }
    if (part.texture && texture) {
      if (this.frameTexture !== texture) {
        gl.bindTexture(gl.TEXTURE_2D, texture);
        this.frameTexture = texture;
      }
      // The mesh shader branch reads a_uv, never the quad atlas rectangle.
      if(!meshUv){
        const {uv}=part.texture;
        gl.uniform2f(this.uUvOffset, uv.x, uv.y);
        gl.uniform2f(this.uUvScale, uv.width, uv.height);
      }
    }

    if (part.mesh) {
      // --- Mesh draw path ---
      const pm = this.partMeshes.get(index);
      if (!pm) {
        // Impossible after the fatal-allocation rule in load(); throwing rather
        // than skipping matches the existing unknown-deformer-parent throw in
        // deform.ts and ensures engine bugs are never silently hidden.
        throw new Error(`Iki: mesh buffers missing for part "${part.id}"`);
      }

      // For warped meshes, compute morphed positions and upload to the
      // DYNAMIC_DRAW VBO. Warp-less meshes skip this — their VBO already
      // holds `rest` from load().
      const firstUse=pm.scratch!==undefined&&pm.uploadedFrame!==this.frameSerial;
      // Temporary gaze diagnostics replace the part reference: force a
      // recalculation on that candidate and again after restoration.
      const updatePositions=firstUse&&(pm.uploadedPart!==part||!pm.poseCache?.matches(this.params));
      if (pm.warpDeformer && updatePositions) {
        // --- Warp-deformer (group warp) child pipeline ---
        // Coordinate invariant (top bug risk): BIND against the RAW rest grid
        // (warpDeformer.grid — no keyform offsets, no parent affine), SAMPLE
        // against the RESOLVED grid (resolveDeformers' grids: offsets added,
        // THEN parent affine). Never bind against a resolved/deformed grid.
        const warpDef = pm.warpDeformer;
        const grid = warpGrids!.get(warpDef.id)!;
        // 1. Apply part-local mesh keyforms only when present.
        // The grid sampler reads the input without modifying it.
        // An ancestor or TRS change may require a new world VBO even
        // though this part's local keyform inputs are identical. Reuse
        // the existing scratch, not another vertex buffer. Invalidate on
        // temporary diagnostic part substitution just as for the VBO.
        if(pm.local&&(pm.localPart!==part||!pm.localPose?.matches(this.params))){
          applyPartKeyforms(pm.rest,pm.warps,pm.warp2d,this.params,pm.local);
          pm.localPose?.record(this.params);
          pm.localPart=part;
        }
        // 2. live part TRS (eye/mouth open etc.), baked into the vertices.
        // Already evaluated above for this same draw.
        const trs = t;
        const partAffine = multiply(
          multiply(translate(trs.x, trs.y), rotate(trs.rotation)),
          scale(part.width * trs.scaleX, part.height * trs.scaleY),
        );
        // 2b+3+4. transform each local vertex by partAffine, rebind to the RAW
        // rest grid, and sample the RESOLVED (deformed) grid.
        applyWarpToChild(
          pm.local ?? pm.rest,
          partAffine,
          warpDef.grid,
          grid,
          pm.scratch!,
        );
        gl.bindBuffer(gl.ARRAY_BUFFER, pm.position);
        gl.bufferSubData(gl.ARRAY_BUFFER, 0, pm.scratch!);
      } else if (!pm.warpDeformer && updatePositions &&
                 ((pm.warps && pm.warps.length > 0) || pm.warp2d)) {
        // scratch is always allocated for such a part (see load())
        applyPartKeyforms(
          pm.rest,
          pm.warps,
          pm.warp2d,
          this.params,
          pm.scratch!,
        );
        gl.bindBuffer(gl.ARRAY_BUFFER, pm.position);
        gl.bufferSubData(gl.ARRAY_BUFFER, 0, pm.scratch!);
      }
      if(updatePositions){pm.poseCache?.record(this.params);pm.uploadedPart=part;}
      if(firstUse)pm.uploadedFrame=this.frameSerial;

      // VAO keeps the original mesh pointers across position-buffer updates.
      // Consecutive passes over this same geometry need no state switch.
      if(this.frameVao!==pm.vao){gl.bindVertexArray(pm.vao);this.frameVao=pm.vao;}
      this.drawMaterial(mode,()=>gl.drawElements(gl.TRIANGLES, pm.indexCount, gl.UNSIGNED_SHORT, 0));
    } else {
      // The quad VAO has a_uv disabled; switching from a mesh cannot leak it.
      if(this.frameVao!==this.quadVao){gl.bindVertexArray(this.quadVao);this.frameVao=this.quadVao;}

      this.drawMaterial(mode,()=>gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4));
    }
  }

  /** Alpha-correct premultiplied multiply, without allocating a framebuffer.
   * Cs*Cd + Cd*(1-As) + Cs*(1-Ad). The first pass multiplies destination RGB
   * by (1-As+Cs), leaving destination alpha intact. The second adds Cs*(1-Ad)
   * and updates alpha by source-over. Both use the same mesh and stencil.
   * As with other mesh materials, authored triangles should not overlap.
   */
  private drawMaterial(mode:NonNullable<IkiPart["blendMode"]>,draw:()=>void):void{
    const gl=this.gl;
    if(mode==="normal"){draw();return;}
    try{
      if(mode==="screen"){
        gl.blendFuncSeparate(gl.ONE,gl.ONE_MINUS_SRC_COLOR,gl.ONE,gl.ONE_MINUS_SRC_ALPHA);
        draw();
      }else{
        gl.uniform1i(this.uMultiplyFactor,1);
        gl.blendFuncSeparate(gl.ZERO,gl.SRC_COLOR,gl.ZERO,gl.ONE);
        draw();
        gl.uniform1i(this.uMultiplyFactor,0);
        gl.blendFuncSeparate(gl.ONE_MINUS_DST_ALPHA,gl.ONE,gl.ONE,gl.ONE_MINUS_SRC_ALPHA);
        draw();
      }
    }finally{
      gl.uniform1i(this.uMultiplyFactor,0);
      gl.blendFunc(gl.ONE,gl.ONE_MINUS_SRC_ALPHA);
    }
  }

  /** Resolve a part's effective transform from its base plus active bindings. */
  private evaluate(part: IkiPart): ReturnType<typeof evaluateTransform> {
    return evaluateTransform(part.transform, part.bindings, this.params);
  }
}

// --- WebGL plumbing ---------------------------------------------------------
const VERTEX_SHADER = `#version 300 es
in vec2 a_pos;
in vec2 a_uv;
uniform mat3 u_matrix;
uniform vec2 u_uvOffset;
uniform vec2 u_uvScale;
uniform bool u_useMeshUv;
// centroid: the context is multisampled (antialias defaults on), and a pixel
// that a triangle only partly covers is otherwise shaded at its centre even
// when that lies outside the triangle — v_uv then extrapolates past the
// part's inset atlas rect into the neighbouring region's gutter, which holds
// ANOTHER part's extruded edge. One real model drew a 1 px cream line along
// its back hair's top edge from the body packed above it. Centroid moves the
// evaluation inside the covered samples, so v_uv stays inside the rect.
centroid out vec2 v_uv;
void main() {
  if (u_useMeshUv) {
    // Mesh path: UVs are already top-left atlas-space; pass straight through,
    // no flip (the only flip in the pipeline lives in the quad branch below).
    v_uv = a_uv;
  } else {
    // Quad path: a_pos corners are +/-0.5; lift to 0..1 (y-up), then map into
    // the atlas sub-rect with a single V flip so the result is top-left UVs.
    vec2 uvLocal = a_pos + 0.5;
    v_uv = vec2(
      u_uvOffset.x + uvLocal.x * u_uvScale.x,
      u_uvOffset.y + (1.0 - uvLocal.y) * u_uvScale.y
    );
  }
  vec3 p = u_matrix * vec3(a_pos, 1.0);
  gl_Position = vec4(p.xy, 0.0, 1.0);
}`;

const FRAGMENT_SHADER = `#version 300 es
precision mediump float;
uniform vec4 u_color;
uniform bool u_useTexture;
uniform sampler2D u_tex;
uniform float u_alphaCutoff;
uniform bool u_multiplyFactor;
centroid in vec2 v_uv;
out vec4 outColor;
void main() {
  // Texels are premultiplied (see the upload); the untextured fill is opaque
  // white, premultiplied or not.
  vec4 base = u_useTexture ? texture(u_tex, v_uv) : vec4(1.0);
  vec4 tinted = base * u_color;
  // 0 for normal draws (no-op); raised during the stencil mask-write pass so
  // only opaque mask coverage marks the stencil (the transparent fringe is cut).
  if (tinted.a < u_alphaCutoff) discard;
  // The blend function and the canvas compositing contract (premultipliedAlpha:
  // true) both expect rgb already scaled by alpha. base.rgb is; the tint's own
  // alpha still has to scale it (base.a is already folded into base.rgb).
  vec3 premul = tinted.rgb * u_color.a;
  outColor = u_multiplyFactor ? vec4(vec3(1.0-tinted.a)+premul,tinted.a) : vec4(premul,tinted.a);
}`;

/**
 * Decode a texture source into an ImageBitmap, or `null` for an unsupported
 * (non-`data:`) source. v1 fetches `data:` URIs only — never arbitrary URLs.
 */
async function decodeTexture(blob:Blob):Promise<ImageBitmap> {
  // Premultiplied HERE, not (only) at upload: for an ImageBitmap source the
  // bitmap's own premultiplication is what texImage2D takes, and the
  // UNPACK_PREMULTIPLY_ALPHA_WEBGL flag alone left the texels straight — with
  // the shader no longer premultiplying, every semi-transparent strand then
  // blended additively and the whole character washed out to white.
  return createImageBitmap(blob, {
    imageOrientation: "none",
    premultiplyAlpha: "premultiply",
  });
}

/** Create the shared unit-quad position VBO (centered, triangle-strip). */
function createUnitQuad(gl: WebGL2RenderingContext): WebGLBuffer {
  const buffer = gl.createBuffer();
  if (!buffer) throw new Error("failed to allocate quad buffer");
  gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
  // Unit square centered on the origin, as a triangle strip.
  gl.bufferData(
    gl.ARRAY_BUFFER,
    new Float32Array([-0.5, -0.5, 0.5, -0.5, -0.5, 0.5, 0.5, 0.5]),
    gl.STATIC_DRAW,
  );
  // The constructor captures the attribute pointer in the quad VAO.
  return buffer;
}

/**
 * Clear every latched GL error so the next `getError()` reflects only the call
 * that follows this one. A lost context reports CONTEXT_LOST_WEBGL once and
 * NO_ERROR after, so this terminates.
 */
function drainGlErrors(gl: WebGL2RenderingContext): void {
  // Bounded: the spec guarantees this terminates (a lost context reports
  // CONTEXT_LOST_WEBGL once, then NO_ERROR), but this is the one file with no
  // unit coverage, and an unbounded driver loop would hang the tab with no
  // stack against a wedged or mocked context.
  for (let i = 0; i < 32 && gl.getError() !== gl.NO_ERROR; i++) {
    /* discard */
  }
}

/** Delete all position/uv/index buffers stored in a PartMesh map. */
function deletePartMeshBuffers(
  gl: WebGL2RenderingContext,
  meshes: Map<number, PartMesh>,
): void {
  for (const pm of meshes.values()) {
    gl.deleteVertexArray(pm.vao);
    gl.deleteBuffer(pm.position);
    gl.deleteBuffer(pm.uv);
    gl.deleteBuffer(pm.index);
  }
}

/** Delete all non-null textures from an uploaded texture array. */
function deleteUploadedTextures(
  gl: WebGL2RenderingContext,
  textures: (WebGLTexture | null)[],
  retain:ReadonlySet<WebGLTexture>=new Set(),
): void {
  for (const texture of new Set(textures)) {
    if (texture&&!retain.has(texture)) gl.deleteTexture(texture);
  }
}

function createProgram(
  gl: WebGL2RenderingContext,
  vertexSrc: string,
  fragmentSrc: string,
): WebGLProgram {
  const program = gl.createProgram();
  if (!program) throw new Error("failed to allocate WebGL program");
  const shaders: WebGLShader[] = [];
  let linked = false;
  try {
    shaders.push(compileShader(gl, gl.VERTEX_SHADER, vertexSrc));
    shaders.push(compileShader(gl, gl.FRAGMENT_SHADER, fragmentSrc));
    for (const shader of shaders) gl.attachShader(program, shader);
    gl.linkProgram(program);
    if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
      throw new Error(`program link failed: ${gl.getProgramInfoLog(program)}`);
    }
    linked = true;
    return program;
  } finally {
    // A linked program retains its executable, not the shader objects.
    // Also release the first shader/program if the second compile fails.
    if (linked) for (const shader of shaders) gl.detachShader(program, shader);
    else gl.deleteProgram(program);
    for (const shader of shaders) gl.deleteShader(shader);
  }
}

function compileShader(
  gl: WebGL2RenderingContext,
  type: number,
  source: string,
): WebGLShader {
  const shader = gl.createShader(type);
  if (!shader) throw new Error("failed to allocate shader");
  gl.shaderSource(shader, source);
  gl.compileShader(shader);
  if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
    const log = gl.getShaderInfoLog(shader);
    gl.deleteShader(shader);
    throw new Error(`shader compile failed: ${log}`);
  }
  return shader;
}

function getUniform(
  gl: WebGL2RenderingContext,
  program: WebGLProgram,
  name: string,
): WebGLUniformLocation {
  const loc = gl.getUniformLocation(program, name);
  if (!loc) throw new Error(`uniform not found: ${name}`);
  return loc;
}
