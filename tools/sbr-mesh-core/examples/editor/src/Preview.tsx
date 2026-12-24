import { IkiMotion, IkiPlayer, landParts, mixExpressionFrame, type ExpressionWeight } from "@ikijs/engine";
import type { IkiMotionClip, IkiMotionCurve } from "@ikijs/format";
import { useEffect, useRef, useState, type MutableRefObject } from "react";

import { GridOverlay } from "./GridOverlay";
import { androidHost, bindSbrPlayer, sbrIsPaused } from "./sbr-native";
import { applyCanvasMeshEdit, meshDropDelta, Reviewed, SetMotionClip, validateMotionDraft, sampleMotionPose, MotionRuntimeSession, reviewMotionRuntime, type MotionRuntimeOptions } from "./local-editor-commands";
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
  const [motionActive,setMotionActive]=useState(false);
  const [expressionMix,setExpressionMix]=useState<ExpressionWeight[]>([]);
  const [expressionChoice,setExpressionChoice]=useState("");
  const expressions=doc.getModel().expressions??[];
  const capture=useEditorStore(s=>s.capture);
  const importing=useEditorStore(s=>s.importing);
  const previewQuality=useEditorStore(s=>s.previewQuality);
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

  useEffect(()=>{setMotionActive(false);},[doc,revision,loadGeneration,idleBlocked,idleOn,capture,importing]);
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
    <main className="sbr-preview-panel"
      style={{
        flex: 1,
        display: "flex",
        flexDirection: "column",
        background: "#14151a",
        minWidth: 0,
      }}
    >
      {/* Controls bar above the preview canvas */}
      <div className="sbr-preview-toolbar"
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
            disabled={idleBlocked||expressionMix.length>0||motionActive}
            onChange={(e) => setIdleOn(e.currentTarget.checked)}
          />
          <span style={{ fontSize: 12, color: "#9a9aa5" }}>Idle</span>
        </label>
      </div>

      {expressions.length>0&&<details style={{padding:"4px 12px",fontSize:12}}>
        <summary>Expression mix preview</summary>
        <fieldset disabled={!loadGeneration||idleBlocked||idleOn||!!capture||importing||motionActive} style={{border:0,margin:0,padding:"4px 0"}}>
          <small>Preview only · up to four expressions, applied in list order. Editing a parameter or rig clears the mix.</small>
          <div><select aria-label="SBR expression choice" value={expressionChoice} onChange={e=>setExpressionChoice(e.target.value)}>
            <option value="">Select expression</option>{expressions.filter(e=>!expressionMix.some(w=>w.id===e.id)).map(e=><option key={e.id} value={e.id}>{e.id}</option>)}
          </select> <button type="button" disabled={!expressionChoice||expressionMix.length>=4} onClick={()=>{if(expressions.some(e=>e.id===expressionChoice)&&!expressionMix.some(w=>w.id===expressionChoice)){setExpressionMix([...expressionMix,{id:expressionChoice,weight:1}]);setExpressionChoice("");}}}>Add expression</button></div>
          {expressionMix.map(w=><div key={w.id}><label>{w.id} <input aria-label={"SBR expression weight "+w.id} type="number" min={0} max={1} step=".05" value={w.weight} onChange={e=>{const v=Number(e.target.value);if(Number.isFinite(v)&&v>=0&&v<=1)setExpressionMix(expressionMix.map(x=>x.id===w.id?{...x,weight:v}:x));}}/></label> <button type="button" aria-label={"Remove expression "+w.id} onClick={()=>setExpressionMix(expressionMix.filter(x=>x.id!==w.id))}>Remove</button></div>)}
          {expressionMix.length>0&&<button type="button" onClick={()=>setExpressionMix([])}>Clear expression mix</button>}
        </fieldset>
      </details>}

      {previewQuality?.revision===revision&&<details style={{padding:"4px 12px",fontSize:12}} data-testid="generated-pixel-review" data-checked={previewQuality.checked} data-capture-draws={previewQuality.captureDraws} data-restore-draws={previewQuality.restoreDraws}>
        <summary>Pixel review · {previewQuality.checked} poses · {previewQuality.issues.length} warnings · visual confirmation required</summary>
        {previewQuality.issues.map(issue=><div key={issue}>{issue}</div>)}
        {previewQuality.cases.map(row=><details key={row.name}>
          <summary>{row.name}: {row.visible} visible pixels · {row.edge} edge pixels</summary>
          {row.regions.map(region=><div key={region.name} data-review-region={region.name}>
            {region.name}: {region.pixels<16?"insufficient resolution":region.visible+" / "+region.pixels+" visible pixels"}{region.clipped?" · outside frame":""}{region.changed===undefined?"":" · "+region.changed+" changed pixels"}
          </div>)}
        </details>)}
        {previewQuality.orderFallback&&<div data-visual-order-fallback={previewQuality.orderFallback.applied?"applied":"proposed"}>Generated order fallback {previewQuality.orderFallback.applied?"applied":"proposed"}: {previewQuality.orderFallback.ids.join(" / ")} · {previewQuality.orderFallback.switchDifference} differing switch pixels · {previewQuality.orderFallback.matchedPoses} identical anchor poses · undo available after application</div>}
        {previewQuality.maskFallback&&<div data-visual-mask-fallback={previewQuality.maskFallback.applied?"applied":"proposed"}>Generated eye mask fallback {previewQuality.maskFallback.applied?"applied":"proposed"}: {previewQuality.maskFallback.id} / {previewQuality.maskFallback.pose} · {previewQuality.maskFallback.gained} recovered pixels · {previewQuality.maskFallback.matchedPoses} identical sampled poses · undo available after application</div>}
        {previewQuality.motionFallback&&<div data-visual-motion-fallback={previewQuality.motionFallback.applied?"applied":"proposed"}>Generated gaze fallback {previewQuality.motionFallback.applied?"applied":"proposed"}: {previewQuality.motionFallback.id} · {Math.round(previewQuality.motionFallback.strength*100)}% horizontal travel · {previewQuality.motionFallback.gained} recovered pixels · {previewQuality.motionFallback.matchedPoses} checked poses</div>}
        {previewQuality.transition&&<details data-transition-review={previewQuality.transition.state} data-transition-frames={previewQuality.transition.frames} data-transition-samples={previewQuality.transition.samples.length} data-physics-active={previewQuality.transition.physicsActive}>
          <summary>Mixed motion · {previewQuality.transition.state.replaceAll("_"," ")} · {previewQuality.transition.samples.length} rendered frames · {previewQuality.transition.elapsedMs} ms review</summary>
          <div>{previewQuality.transition.tracks.length} driven controls · {previewQuality.transition.physicsActive}/{previewQuality.transition.physicsOutputs} responsive physics outputs · peak {previewQuality.transition.peak.toFixed(3)} (parameter units)</div>
          {previewQuality.transition.geometryIssues.map((issue,i)=><div key={i}>{issue}</div>)}
          {previewQuality.transition.samples.map(row=><div key={row.frame}>Frame {row.frame} ({row.seconds.toFixed(2)} s): {row.visible} visible · {row.edge} edge{row.difference===undefined?"":" · "+row.difference+" changed pixels vs previous sample"}</div>)}
        </details>}
        {previewQuality.elapsedMs!==undefined&&<div>Review time: {previewQuality.elapsedMs} ms (not live FPS)</div>}
        {previewQuality.layers.length>0&&<details><summary>Layer visibility evidence · {previewQuality.layers.length} samples</summary>
          {previewQuality.layers.map(row=><div key={row.pose+"/"+row.id} data-layer-review={row.id} data-layer-pose={row.pose} data-raw={row.rawPixels} data-masked={row.maskedPixels} data-effect={row.effectPixels}>
            {row.pose} / {row.id}: {row.rawPixels} raw · {row.maskedPixels} after mask · {row.maskReducedPixels} reduced · {row.effectPixels} composited difference · {row.observation.replaceAll("_"," ")}
          </div>)}
        </details>}
        <small>Regions are composited pixels; layer evidence compares isolated and omitted draws. A matching color or intentional cover may yield no difference. Warnings require visual confirmation.</small>
      </details>}
      <MotionTimeline playerRef={playerRef} active={motionActive} setActive={setMotionActive} blocked={!loadGeneration||idleBlocked||idleOn||!!capture||importing||expressionMix.length>0} />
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
      <ParamSliders playerRef={playerRef} onEdit={() => {setIdleOn(false);setExpressionMix([]);setMotionActive(false);}} />
    </main>
  );
}

function MotionTimeline({playerRef,active,setActive,blocked}:PreviewProps&{active:boolean;setActive:(v:boolean)=>void;blocked:boolean}){
 const doc=useEditorStore(s=>s.doc),revision=useEditorStore(s=>s.revision),generation=useEditorStore(s=>s.loadGeneration);
 const model=doc.getModel();
 const [name,setName]=useState(""),[description,setDescription]=useState(""),[duration,setDuration]=useState("2"),[fadeIn,setFadeIn]=useState("0"),[fadeOut,setFadeOut]=useState("0");
 const [curves,setCurves]=useState<IkiMotionCurve[]>([]),[parameter,setParameter]=useState(""),[time,setTime]=useState(0),[value,setValue]=useState("0"),[interpolation,setInterpolation]=useState<"linear"|"smooth">("smooth");
 const [playing,setPlaying]=useState(false),[message,setMessage]=useState("");
 const [runtime,setRuntime]=useState<{clip:IkiMotionClip;options:MotionRuntimeOptions}|null>(null);
 const [repeat,setRepeat]=useState(1),[loop,setLoop]=useState("Idle"),[expression,setExpression]=useState(""),[nextClip,setNextClip]=useState("");
 const [runtimeProgress,setRuntimeProgress]=useState(""),[runtimeReport,setRuntimeReport]=useState<ReturnType<typeof reviewMotionRuntime>|null>(null);
 const options=():MotionRuntimeOptions=>({repeat,loop,expression,next:nextClip});
 const group="sbr_"+name,track=curves.find(c=>c.parameter===parameter),length=Number(duration);
 const physics=new Set([...(model.physics??[]).map(p=>p.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))]);
 const available=model.parameters.filter(p=>!physics.has(p.id)),descriptor=available.find(p=>p.id===parameter);
 const draft=():IkiMotionClip=>({description,duration:length,fadeIn:Number(fadeIn),fadeOut:Number(fadeOut),curves});
 const validLength=Number.isFinite(length)&&length>=.1&&length<=30;
 const stop=()=>{setPlaying(false);setRuntime(null);setActive(false);};
 useEffect(()=>{stop();setCurves([]);setParameter("");setName("");setDescription("");setDuration("2");setFadeIn("0");setFadeOut("0");setTime(0);},[doc]);
 useEffect(()=>{if(blocked||!active){setPlaying(false);setRuntime(null);}},[blocked,active]);
 useEffect(()=>{setPlaying(false);setRuntime(null);setRuntimeReport(null);},[revision,generation]);
 // Playback is raw authored curve review; it does not compose runtime idle or physics.
 useEffect(()=>{
  if(!active||blocked||!validLength||!playing||runtime)return;
  let raf=0,last:number|undefined,t=time;
  function tick(now:number){
   if(!sbrIsPaused()&&last!==undefined)t=Math.min(length,t+Math.min(.1,(now-last)/1000));
   last=now;setTime(t);
   if(t>=length){setPlaying(false);return;}raf=requestAnimationFrame(tick);
  }
  raf=requestAnimationFrame(tick);return()=>cancelAnimationFrame(raf);
 },[active,blocked,playing,length,runtime]);
 useEffect(()=>{
  const player=playerRef.current;if(!active||blocked||!player||runtime)return;
  const ids=curves.map(c=>c.parameter),defaults=new Map(player.getParameters().map(p=>[p.id,p.default]));
  return()=>{const state=useEditorStore.getState();for(const id of ids)if(defaults.has(id))player.setParameter(id,state.params[id]??defaults.get(id)!);};
 },[active,blocked,curves,playerRef,generation,revision,runtime]);
 useEffect(()=>{
  const player=playerRef.current;if(!active||blocked||!player||runtime||sbrIsPaused())return;
  try{for(const [id,v] of Object.entries(sampleMotionPose(validateMotionDraft(model,draft()),time)))player.setParameter(id,v);}
  catch(e){setMessage(String(e));stop();}
 },[active,blocked,curves,time,duration,description,fadeIn,fadeOut,generation,revision,playerRef,runtime]);
 useEffect(()=>{
  const player=playerRef.current;if(!runtime||!active||blocked||!player)return;
  let frame=0,last:number|undefined,lastReport=-1;
  const defaults=new Map(player.getParameters().map(p=>[p.id,p.default]));
  const restore=()=>{if(playerRef.current!==player)return;const state=useEditorStore.getState();for(const [id,value] of defaults)player.setParameter(id,state.params[id]??value);};
  try{
   const run=new MotionRuntimeSession(model,runtime.clip,runtime.options,(id,value)=>player.setParameter(id,value));
   function tick(now:number){
    try{
     if(sbrIsPaused()){last=undefined;frame=requestAnimationFrame(tick);return;}
     run.step(last===undefined?0:now-last);last=now;
     if(run.done||run.elapsed-lastReport>=.2){lastReport=run.elapsed;setRuntimeProgress(run.completed+" clips · "+run.elapsed.toFixed(1)+" s");}
     if(run.done){setMessage("Runtime preview completed · author pose restored");stop();return;}
     frame=requestAnimationFrame(tick);
    }catch(e){setMessage(String(e));stop();}
   }
   frame=requestAnimationFrame(tick);
  }catch(e){setMessage(String(e));stop();}
  return()=>{cancelAnimationFrame(frame);restore();};
 },[runtime,active,blocked,doc,revision,generation,playerRef]);
 function startRuntime(){
  try{const clip=validateMotionDraft(model,draft()),o=options();new MotionRuntimeSession(model,clip,o);setPlaying(false);setRuntimeReport(null);setRuntimeProgress("Starting runtime");setRuntime({clip,options:o});setActive(true);setMessage("");}
  catch(e){setMessage(String(e));stop();}
 }
 function checkRuntime(){
  try{stop();setRuntimeReport(reviewMotionRuntime(model,validateMotionDraft(model,draft()),options()));setMessage("Runtime sampled · visual review required");}
  catch(e){setRuntimeReport(null);setMessage(String(e));}
 }
 function load(g:string){
  stop();const clip=model.motions?.[g]?.[0];if(!clip)return;
  setName(g.startsWith("sbr_")?g.slice(4):"");setDescription(clip.description);setDuration(String(clip.duration));setFadeIn(String(clip.fadeIn??Math.min(.4,clip.duration/2)));setFadeOut(String(clip.fadeOut??Math.min(.4,clip.duration/2)));
  setCurves(clip.curves.map(c=>({...structuredClone(c),interpolation:c.interpolation??"smooth"})));setTime(0);setParameter("");setMessage("");
 }
 function addKey(){
  try{
   stop();const t=Math.round(time*1000)/1000,v=Number(value);
   if(!descriptor||!validLength||!value.trim()||!Number.isFinite(v)||v<descriptor.min||v>descriptor.max||t<0||t>length)throw Error("Invalid key");
   const keys:[number,number][]=[...(track?.keys??[]).filter(k=>Math.abs(k[0]-t)>=.001),[t,v] as [number,number]].sort((a,b)=>a[0]-b[0]);
   const next=[...curves.filter(c=>c.parameter!==parameter),{parameter,interpolation,keys}];
   if(next.length>12||keys.length>32||next.reduce((n,c)=>n+c.keys.length,0)>128)throw Error("Track/key budget");
   setCurves(next);setMessage("");
  }catch(e){setMessage(String(e));}
 }
 function preview(play:boolean){try{setRuntime(null);validateMotionDraft(model,draft());if(play&&time>=length)setTime(0);setActive(true);setPlaying(play);setMessage("");}catch(e){setMessage(String(e));stop();}}
 function save(remove=false){
  try{
   stop();const exists=!!model.motions?.[group];if((remove||exists)&&!window.confirm("Change custom motion? Undo restores previous clip."))return;
   const clip=remove?undefined:validateMotionDraft(model,draft());
   const state=useEditorStore.getState();
   if(!state.runCommand(new Reviewed(new SetMotionClip(group,clip,exists),[],false)))throw Error(useEditorStore.getState().editError??"Motion rejected");
   setMessage(remove?"Deleted":"Saved · visual review required");
   if(remove)setCurves([]);
  }catch(e){setMessage(String(e));}
 }
 return <details style={{padding:"4px 12px",fontSize:12,maxHeight:"36%",overflowY:"auto"}} onToggle={e=>{if(!e.currentTarget.open)stop();}}>
  <summary>Motion timeline</summary>
  <fieldset disabled={blocked} style={{border:0,padding:0,margin:0}}>
   <small>Author keyframes on existing parameters. Raw curve preview and separate runtime playback use the same engine.</small>
   <select aria-label="SBR motion load" value="" onChange={e=>load(e.target.value)}><option value="">Load clip / copy preset</option>{Object.entries(model.motions??{}).filter(([,v])=>v.length===1).map(([g])=><option key={g} value={g}>{g}</option>)}</select>
   <div style={{display:"flex",gap:6,flexWrap:"wrap"}}><label>Name sbr_<input aria-label="SBR motion name" value={name} onChange={e=>{stop();setName(e.target.value);}}/></label><label>Description<input aria-label="SBR motion description" value={description} onChange={e=>{stop();setDescription(e.target.value);}}/></label></div>
   <div style={{display:"flex",gap:6,flexWrap:"wrap"}}><label>Duration s<input aria-label="SBR motion duration" type="number" min=".1" max="30" step=".1" value={duration} onChange={e=>{stop();setDuration(e.target.value);setTime(0);}}/></label><label>Fade in<input type="number" min="0" step=".1" value={fadeIn} onChange={e=>{stop();setFadeIn(e.target.value);}}/></label><label>Fade out<input type="number" min="0" step=".1" value={fadeOut} onChange={e=>{stop();setFadeOut(e.target.value);}}/></label></div>
   <label>Time {time.toFixed(3)} s <input aria-label="SBR motion time" type="range" min={0} max={validLength?length:1} step=".001" value={Math.min(time,validLength?length:1)} onChange={e=>{if(runtime)stop();setPlaying(false);setTime(Number(e.target.value));}} style={{width:"65%"}}/></label>
   <div style={{display:"flex",gap:4,flexWrap:"wrap"}}><button type="button" onClick={()=>preview(false)}>Preview frame</button><button type="button" onClick={()=>preview(true)}>Play motion</button><button type="button" onClick={stop}>Stop motion</button></div>
   <details onToggle={e=>{if(!e.currentTarget.open&&runtime)stop();}}>
    <summary>Runtime playback and review</summary>
    <small>Plays with real IkiMotion idle, fades, expressions and physics. Repeat is preview-only, not a saved loop. Follow-up starts after the previous one-shot completes.</small>
    <label>Repeat <select aria-label="SBR runtime repeat" value={repeat} onChange={e=>{stop();setRuntimeReport(null);setRepeat(Number(e.target.value));}}>{[1,2,3].map(n=><option key={n} value={n}>{n}</option>)}</select></label>
    <label>Idle loop <select aria-label="SBR runtime loop" value={loop} onChange={e=>{stop();setRuntimeReport(null);setLoop(e.target.value);}}>{[...new Set(["Idle",...Object.keys(model.loops??{})])].map(n=><option key={n} value={n}>{n}</option>)}</select></label>
    <label>Expression <select aria-label="SBR runtime expression" value={expression} onChange={e=>{stop();setRuntimeReport(null);setExpression(e.target.value);}}><option value="">None</option>{(model.expressions??[]).map(e=><option key={e.id} value={e.id}>{e.id}</option>)}</select></label>
    <label>Next clip <select aria-label="SBR runtime next" value={nextClip} onChange={e=>{stop();setRuntimeReport(null);setNextClip(e.target.value);}}><option value="">None</option>{Object.keys(model.motions??{}).map(g=><option key={g} value={g}>{g}</option>)}</select></label>
    <div><button type="button" onClick={startRuntime}>Play runtime</button><button type="button" onClick={stop}>Stop runtime</button><button type="button" onClick={checkRuntime}>Review runtime</button></div>
    <div aria-label="SBR runtime progress">{runtimeProgress}</div>
    {runtimeReport&&<div aria-label="SBR runtime report">{runtimeReport.geometry} · {runtimeReport.frames} frames · {runtimeReport.testedPoses} sampled poses · {runtimeReport.completedClips} clips · {runtimeReport.physicsOutputs} physics outputs · visual review required{runtimeReport.issues.map(s=><div key={s}>{s}</div>)}</div>}
   </details>
   <select aria-label="SBR motion parameter" value={parameter} onChange={e=>{stop();setParameter(e.target.value);const p=available.find(p=>p.id===e.target.value);setValue(String(p?useEditorStore.getState().params[p.id]??p.default:0));setInterpolation(curves.find(c=>c.parameter===e.target.value)?.interpolation??"smooth");}}><option value="">Select parameter</option>{available.map(p=><option key={p.id} value={p.id}>{p.name??p.id}</option>)}</select>
   <input aria-label="SBR motion key value" type="number" min={descriptor?.min} max={descriptor?.max} step="any" value={value} onChange={e=>setValue(e.target.value)}/>
   <select aria-label="SBR motion interpolation" value={interpolation} onChange={e=>{stop();setInterpolation(e.target.value as typeof interpolation);}}><option value="smooth">Smooth</option><option value="linear">Linear</option></select>
   <button type="button" disabled={!descriptor} onClick={()=>{if(descriptor)setValue(String(useEditorStore.getState().params[descriptor.id]??descriptor.default));}}>Capture slider value</button><button type="button" disabled={!descriptor} onClick={addKey}>Set key at playhead</button>
   {curves.map(c=><div key={c.parameter}><strong>{c.parameter}</strong> {c.interpolation} {c.keys.map(([t,v])=><span key={t}><button type="button" onClick={()=>{stop();setParameter(c.parameter);setTime(t);setValue(String(v));setInterpolation(c.interpolation??"smooth");}}>{t.toFixed(2)}s: {v.toFixed(2)}</button><button type="button" aria-label={"Remove motion key "+c.parameter+" "+t} onClick={()=>{stop();setCurves(curves.flatMap(x=>x.parameter!==c.parameter?[x]:x.keys.length===1?[]:[{...x,keys:x.keys.filter(k=>k[0]!==t)}]));}}>×</button></span>)}</div>)}
   <button type="button" onClick={()=>save()}>Save custom motion</button><button type="button" disabled={!model.motions?.[group]} onClick={()=>save(true)}>Delete custom motion</button>
   <div role="status">{message}</div>
  </fieldset>
 </details>;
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
    <div className="sbr-parameter-sliders"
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
