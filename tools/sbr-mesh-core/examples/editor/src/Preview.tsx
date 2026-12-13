import { IkiMotion, IkiPlayer, landParts, mixExpressionFrame, type ExpressionWeight } from "@ikijs/engine";
import { useEffect, useRef, useState, type MutableRefObject } from "react";

import { GridOverlay } from "./GridOverlay";
import { androidHost, bindSbrPlayer, sbrIsPaused } from "./sbr-native";
import { applyCanvasMeshEdit, meshDropDelta } from "./local-editor-commands";
import { modelToScreen, screenToModel } from "./overlay-math";
import { PivotOverlay } from "./PivotOverlay";
import { useEditorStore } from "./store";

interface PreviewProps {
  playerRef: MutableRefObject<IkiPlayer | null>;
}

/**
 * Owns the imperative WebGL preview: a `<canvas>` plus the {@link IkiPlayer}
 * lifecycle. It does NOT call `player.load()` — `useReloadPreview` is the
 * single load owner (including the initial load). Parameter sliders are folded
 * in here (no separate component); they appear once the first load resolves.
 */
export function Preview({ playerRef }: PreviewProps) {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const gridEditMode = useEditorStore((s) => s.gridEditMode);
  const setGridEditMode = useEditorStore((s) => s.setGridEditMode);
  const selectedDeformerId = useEditorStore((s) => s.selectedDeformerId);
  const doc = useEditorStore((s) => s.doc);
  // revision bumps on every in-place doc mutation (undo/redo/add/delete).
  // Subscribing here ensures idleBlocked recomputes from the live model after
  // any mutation — mirrors the pattern used by Inspector.tsx and GridOverlay.tsx.
  const revision = useEditorStore((s) => s.revision);
  void revision;
  const loadGeneration = useEditorStore((s) => s.loadGeneration);
  // Idle is ephemeral PREVIEW state — never the store. It drives the player
  // directly and must leave authoring `params` untouched.
  // Motion is opt-in; the retired sample loader is no longer needed.
  const [idleOn, setIdleOn] = useState(false);
  const [expressionMix,setExpressionMix]=useState<ExpressionWeight[]>([]);
  const [expressionChoice,setExpressionChoice]=useState("");
  const expressions=doc.getModel().expressions??[];
  const capture=useEditorStore(s=>s.capture);
  const importing=useEditorStore(s=>s.importing);
  const authorParams=useEditorStore(s=>s.params);
  const [meshMode,setMeshMode]=useState<"off"|"move"|"refine"|"coarsen">("off");
  const selectedPartId=useEditorStore(s=>s.selectedPartId);

  // True when idle must be blocked: grid-edit mode OR a matrix deformer is
  // selected (matrix deformer needs stable pose for the pivot gizmo; warp does
  // not — PivotOverlay no-ops for warp, so idle stays allowed there).
  const selectedDeformer = doc
    .getModel()
    .deformers?.find((x) => x.id === selectedDeformerId);
  const idleBlocked =
    gridEditMode || meshMode!=="off" ||
    (selectedDeformer !== undefined &&
      (selectedDeformer.kind === "matrix" ||
        selectedDeformer.kind === undefined));

  useEffect(() => {
    // Exactly ONE player per effect run, destroyed in this run's cleanup.
    // `IkiPlayer.destroy()` is NOT idempotent and a destroyed player cannot be
    // reused, so we must NOT carry a player across a StrictMode remount: under
    // React 18 dev double-mount the first effect creates+destroys a player and
    // the second effect creates a FRESH one.
    const player = new IkiPlayer(canvasRef.current!);
    playerRef.current = player;
    bindSbrPlayer(player,canvasRef.current);
    if (!sbrIsPaused()) player.start();

    return () => {
      bindSbrPlayer(null);
      player.destroy();
      if (playerRef.current === player) playerRef.current = null;
    };
  }, [playerRef]);

  // Force idle off whenever the stable-pose requirement kicks in (grid-edit or
  // matrix deformer selected). Mirrors the grid-edit precedent: idle is forced
  // off AND the checkbox is disabled so the user can't re-enable it.
  // revision is included so this re-evaluates after in-place doc mutations
  // (e.g. a selected deformer removed via undo must stop holding idle off).
  useEffect(() => {
    if (idleBlocked) setIdleOn(false);
  }, [idleBlocked, revision]);

  // Preview only. Never write expression values to authoring params or
  // serialized rig. Restore the latest author pose on cleanup.
  useEffect(()=>{setExpressionMix([]);setExpressionChoice("");},[doc,revision]);
  useEffect(()=>{if(idleBlocked||idleOn||capture||importing)setExpressionMix([]);},[idleBlocked,idleOn,capture,importing]);
  useEffect(()=>{
    const player=playerRef.current;
    if(!player||!loadGeneration||idleBlocked||idleOn||capture||importing||!expressionMix.length)return;
    const model=doc.getModel();
    if(expressionMix.some(w=>!model.expressions?.some(e=>e.id===w.id)))return;
    const physics=new Set([...(model.physics??[]).map(p=>p.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))]);
    const descriptors=player.getParameters(),defaults=new Map(descriptors.map(p=>[p.id,p.default]));
    const mixed=mixExpressionFrame(model.expressions,descriptors,expressionMix,id=>authorParams[id]??defaults.get(id)??0,term=>!physics.has(term.parameter));
    for(const [id,value] of mixed)player.setParameter(id,value);
    return ()=>{
      const state=useEditorStore.getState();
      for(const id of mixed.keys())player.setParameter(id,state.params[id]??defaults.get(id)??0);
    };
  },[doc,revision,loadGeneration,expressionMix,authorParams,idleBlocked,idleOn,capture,importing,playerRef]);

  // Idle loop, owned entirely by the preview. Never writes the store: the loop
  // calls `player.setParameter` directly, and cleanup restores the authored
  // pose by reading `params` imperatively (no `params` subscription so slider
  // edits don't re-arm this effect).
  useEffect(() => {
    const player = playerRef.current;
    if (!idleOn || gridEditMode || meshMode!=="off" || !player) return;

    const byId = new Map(player.getParameters().map((p) => [p.id, p]));

    // Ephemeral driver sink: writes the player but NOT the authoring store.
    // The drivers read the pose back off the player, so physics sees idle's
    // same-frame writes (and slider writes, which hit the same player). The
    // model is read imperatively so the rebuild on `loadGeneration` (deps)
    // picks up the current rigs and chains; an empty set is a no-op.
    const motion = new IkiMotion(
      useEditorStore.getState().doc.getModel(),
      (id) => player.getParameter(id),
      (id, value) => player.setParameter(id, value),
    );

    let frame = requestAnimationFrame(function tick() {
      if (!sbrIsPaused()) motion.update(performance.now());
      frame = requestAnimationFrame(tick);
    });

    return () => {
      cancelAnimationFrame(frame);
      // Restore the authored pose on the SAME player the loop drove, for every
      // parameter the drivers wrote. Only touch ids the loaded model declares —
      // never `.default` on an absent one.
      const { params } = useEditorStore.getState();
      for (const id of motion.drivenParameterIds) {
        const descriptor = byId.get(id);
        if (descriptor)
          player.setParameter(id, params[id] ?? descriptor.default);
      }
    };
    // Keyed on `loadGeneration` only. `revision` fires the instant the doc
    // mutates, ~200ms before the debounced reload lands, so keying on both tore
    // the drivers down TWICE per edit — and each rebuild makes a fresh
    // FixedStepClock, whose seed frame snaps both integrators back to rest.
    // The effect reads the model imperatively, so rebuilding when the reload
    // lands is both sufficient and the only moment the new descriptors exist.
  }, [idleOn, gridEditMode, meshMode, playerRef, loadGeneration]);

  return (
    <main
      style={{
        flex: 1,
        display: "flex",
        flexDirection: "column",
        background: "#14151a",
        minWidth: 0,
      }}
    >
      {/* Controls bar above the preview canvas */}
      <div
        style={{
          padding: "6px 12px",
          borderBottom: "1px solid #2a2b33",
          display: "flex",
          alignItems: "center",
          gap: 8,
        }}
      >
        <label
          style={{
            display: "flex",
            alignItems: "center",
            gap: 6,
            cursor: "pointer",
          }}
        >
          <input
            type="checkbox"
            checked={gridEditMode}
            onChange={(e) => {setMeshMode("off");setGridEditMode(e.currentTarget.checked);}}
          />
          <span style={{ fontSize: 12, color: "#9a9aa5" }}>Edit grid</span>
        </label>
        {androidHost&&<select aria-label="Mesh canvas mode" value={meshMode} onChange={e=>{setGridEditMode(false);setIdleOn(false);setMeshMode(e.currentTarget.value as typeof meshMode);}} style={{fontSize:12}}>
          <option value="off">Mesh: off</option><option value="move">Move point</option><option value="refine">Add interior point</option><option value="coarsen">Remove redundant point</option>
        </select>}
        <label
          style={{
            display: "flex",
            alignItems: "center",
            gap: 6,
            cursor: "pointer",
          }}
        >
          <input
            type="checkbox"
            checked={idleOn}
            disabled={idleBlocked||expressionMix.length>0}
            onChange={(e) => setIdleOn(e.currentTarget.checked)}
          />
          <span style={{ fontSize: 12, color: "#9a9aa5" }}>Idle</span>
        </label>
      </div>

      {expressions.length>0&&<details style={{padding:"4px 12px",fontSize:12}}>
        <summary>Expression mix preview</summary>
        <fieldset disabled={!loadGeneration||idleBlocked||idleOn||!!capture||importing} style={{border:0,margin:0,padding:"4px 0"}}>
          <small>Preview only · up to four expressions, applied in list order. Editing a parameter or rig clears the mix.</small>
          <div><select aria-label="SBR expression choice" value={expressionChoice} onChange={e=>setExpressionChoice(e.target.value)}>
            <option value="">Select expression</option>{expressions.filter(e=>!expressionMix.some(w=>w.id===e.id)).map(e=><option key={e.id} value={e.id}>{e.id}</option>)}
          </select> <button type="button" disabled={!expressionChoice||expressionMix.length>=4} onClick={()=>{if(expressions.some(e=>e.id===expressionChoice)&&!expressionMix.some(w=>w.id===expressionChoice)){setExpressionMix([...expressionMix,{id:expressionChoice,weight:1}]);setExpressionChoice("");}}}>Add expression</button></div>
          {expressionMix.map(w=><div key={w.id}><label>{w.id} <input aria-label={"SBR expression weight "+w.id} type="number" min={0} max={1} step=".05" value={w.weight} onChange={e=>{const v=Number(e.target.value);if(Number.isFinite(v)&&v>=0&&v<=1)setExpressionMix(expressionMix.map(x=>x.id===w.id?{...x,weight:v}:x));}}/></label> <button type="button" aria-label={"Remove expression "+w.id} onClick={()=>setExpressionMix(expressionMix.filter(x=>x.id!==w.id))}>Remove</button></div>)}
          {expressionMix.length>0&&<button type="button" onClick={()=>setExpressionMix([])}>Clear expression mix</button>}
        </fieldset>
      </details>}

      {/* The canvas is taken out of the flow: its pixel size, which the player
          sets, would otherwise hold this row open and push the sliders off
          the page instead of giving way to them. */}
      <div style={{ flex: 1, minHeight: 0, display: "flex" }}>
        {/* position:relative container so the overlay can sit absolutely over the canvas */}
        <div style={{ position: "relative", flex: 1, minWidth: 0 }}>
          <canvas
            ref={canvasRef}
            style={{
              position: "absolute",
              inset: 0,
              width: "100%",
              height: "100%",
              display: "block",
            }}
          />
          {gridEditMode && <GridOverlay canvasRef={canvasRef} />}
          {meshMode!=="off"&&selectedPartId&&<MeshCanvas key={selectedPartId+":"+meshMode} canvasRef={canvasRef} partId={selectedPartId} mode={meshMode}/> }
          {!gridEditMode && meshMode==="off" && !idleOn && selectedDeformerId !== null && (
            <PivotOverlay canvasRef={canvasRef} />
          )}
        </div>
      </div>
      {/* Idle rewrites the pose every frame, so a slider moved under it would
          seem dead: moving one hands the pose back to the author. */}
      <ParamSliders playerRef={playerRef} onEdit={() => {setIdleOn(false);setExpressionMix([]);}} />
    </main>
  );
}

function ParamSliders({
  playerRef,
  onEdit,
}: PreviewProps & { onEdit: () => void }) {
  // A layer import or a create-from-scratch swaps the whole document, so the
  // descriptors change between loads. Keying on the load COUNT (not a boolean
  // "has loaded") re-renders these sliders after every completed load — a
  // boolean would already be true and write no state change.
  const loadGeneration = useEditorStore((s) => s.loadGeneration);
  const params = useEditorStore((s) => s.params);
  const setParam = useEditorStore((s) => s.setParam);

  if (loadGeneration === 0) return null;

  const descriptors = playerRef.current?.getParameters() ?? [];

  return (
    <div
      style={{
        borderTop: "1px solid #2a2b33",
        padding: "12px 16px",
        display: "flex",
        flexDirection: "column",
        gap: 8,
        overflowY: "auto",
        maxHeight: "40%",
      }}
    >
      {descriptors.map((param) => {
        const value = params[param.id] ?? param.default;
        return (
          <label
            key={param.id}
            style={{ display: "flex", alignItems: "center", gap: 8 }}
          >
            <span style={{ width: 90, fontSize: 12, color: "#9a9aa5" }}>
              {param.name ?? param.id}
            </span>
            <input
              type="range"
              min={param.min}
              max={param.max}
              step={(param.max - param.min) / 100}
              value={value}
              onChange={(e) => {
                const next = Number(e.target.value);
                onEdit();
                // loadGeneration > 0 guarantees playerRef.current is loaded.
                playerRef.current!.setParameter(param.id, next);
                setParam(param.id, next);
              }}
              style={{ flex: 1 }}
            />
            <span style={{ width: 40, fontSize: 12, textAlign: "right" }}>
              {value.toFixed(2)}
            </span>
          </label>
        );
      })}
    </div>
  );
}

/** Touch/mouse mesh overlay using the actual posed vertex landing. A drag is
 * only a ghost until release; all edits use the same revision/quality gate. */
function MeshCanvas({canvasRef,partId,mode}:{canvasRef:React.RefObject<HTMLCanvasElement|null>;partId:string;mode:"move"|"refine"|"coarsen"}){
 const doc=useEditorStore(s=>s.doc),revision=useEditorStore(s=>s.revision),params=useEditorStore(s=>s.params),capture=useEditorStore(s=>s.capture),importing=useEditorStore(s=>s.importing);
 const [size,setSize]=useState({w:0,h:0}),[ghost,setGhost]=useState<{sx:number;sy:number}|null>(null);
 const svg=useRef<SVGSVGElement>(null),drag=useRef<{point:number;pointer:number;revision:number;doc:typeof doc;params:typeof params;x:number;y:number;w:number;h:number}|null>(null);
 useEffect(()=>{const canvas=canvasRef.current;if(!canvas)return;const update=()=>setSize({w:canvas.clientWidth,h:canvas.clientHeight});update();const ro=new ResizeObserver(update);ro.observe(canvas);return()=>ro.disconnect();},[canvasRef]);
 const model=doc.getModel(),mesh=model.parts.find(p=>p.id===partId)?.mesh;
 if(!mesh||mesh.vertices.length>8192||mesh.indices.length>24576||!size.w||!size.h||capture||importing)return null;
 let points:Float32Array|undefined;try{points=landParts(model,params,[partId]).get(partId);}catch{return null;}
 if(!points||!points.every(Number.isFinite))return null;
 const pts=Array.from({length:points.length/2},(_,i)=>modelToScreen(points![i*2],points![i*2+1],size.w,size.h,model.canvas.width,model.canvas.height));
 const path=Array.from({length:mesh.indices.length/3},(_,i)=>{const [a,b,c]=mesh.indices.slice(i*3,i*3+3).map(j=>pts[j]);return "M"+a.sx+","+a.sy+"L"+b.sx+","+b.sy+"L"+c.sx+","+c.sy+"Z";}).join("");
 const coords=(e:React.PointerEvent<SVGSVGElement>)=>{const r=svg.current!.getBoundingClientRect();return {sx:e.clientX-r.left,sy:e.clientY-r.top};};
 const fail=(e:unknown)=>useEditorStore.getState().setExportError(String(e));
 const reset=()=>{drag.current=null;setGhost(null);};
 return <svg ref={svg} aria-label="SBR mesh canvas" viewBox={"0 0 "+size.w+" "+size.h} style={{position:"absolute",inset:0,width:"100%",height:"100%",touchAction:"none",cursor:mode==="move"?"crosshair":"cell"}}
 onPointerDown={e=>{
  if(drag.current||e.button!==0||sbrIsPaused())return;
  const q=coords(e);e.preventDefault();
  if(mode==="refine"){
   const cross=(a:typeof q,b:typeof q)=> (b.sx-a.sx)*(q.sy-a.sy)-(b.sy-a.sy)*(q.sx-a.sx);
   const hits:number[]=[];
   for(let i=0;i<mesh.indices.length;i+=3){const [a,b,c]=mesh.indices.slice(i,i+3).map(j=>pts[j]);const v=[cross(a,b),cross(b,c),cross(c,a)];if(v.every(x=>x>1e-5)||v.every(x=>x< -1e-5))hits.push(i/3);}
   if(hits.length!==1){fail("Select one unambiguous triangle interior");return;}
   try{applyCanvasMeshEdit(partId,revision,{type:"mesh.refine",triangle:hits[0]});}catch(err){fail(err);}return;
  }
  let point=-1,best=12;
  for(let i=0;i<pts.length;i++){const d=Math.hypot(pts[i].sx-q.sx,pts[i].sy-q.sy);if(d<best){point=i;best=d;}}
  if(point<0)return;
  if(mode==="coarsen"){try{applyCanvasMeshEdit(partId,revision,{type:"mesh.coarsen",point});}catch(err){fail(err);}return;}
  drag.current={point,pointer:e.pointerId,revision,doc,params,x:q.sx,y:q.sy,w:size.w,h:size.h};
  e.currentTarget.setPointerCapture(e.pointerId);setGhost(pts[point]);
 }}
 onPointerMove={e=>{const d=drag.current;if(!d||d.pointer!==e.pointerId)return;const q=coords(e);setGhost({sx:pts[d.point].sx+q.sx-d.x,sy:pts[d.point].sy+q.sy-d.y});}}
 onPointerUp={e=>{const d=drag.current;if(!d||d.pointer!==e.pointerId)return;try{
  const s=useEditorStore.getState();if(s.doc!==d.doc||s.revision!==d.revision||s.params!==d.params||size.w!==d.w||size.h!==d.h||s.capture||s.importing||sbrIsPaused())throw Error("Mesh pose changed during drag");
  const q=coords(e),a=screenToModel(d.x,d.y,size.w,size.h,model.canvas.width,model.canvas.height),b=screenToModel(q.sx,q.sy,size.w,size.h,model.canvas.width,model.canvas.height);
  if(Math.hypot(b.mx-a.mx,b.my-a.my)<.0001)return;
  const delta=meshDropDelta(model,params,partId,d.point,b.mx-a.mx,b.my-a.my);
  applyCanvasMeshEdit(partId,revision,{type:"mesh.point",point:d.point,...delta});
 }catch(err){fail(err);}finally{reset();try{e.currentTarget.releasePointerCapture(e.pointerId);}catch{}}}}
 onPointerCancel={reset} onLostPointerCapture={reset}>
 <path d={path} fill="none" stroke="#aa82ff" strokeWidth={.8} pointerEvents="none"/>
 {mode!=="refine"&&<path d={pts.map(p=>"M"+(p.sx-1)+","+p.sy+"h2").join("")} stroke="#eee6ff" strokeWidth={3} strokeLinecap="round" pointerEvents="none"/>}
 {ghost&&<circle cx={ghost.sx} cy={ghost.sy} r={5} fill="#e0baff" pointerEvents="none"/>}
 </svg>;
}
