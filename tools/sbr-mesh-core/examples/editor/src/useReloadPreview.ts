import type { IkiPlayer } from "@ikijs/engine";
import { IkiFormatError } from "@ikijs/format";
import { SetPartOrderTrack,SetPartBindings } from "@ikijs/editor";
import {reviewRigQuality} from "./sbr-bounded-rig";
import { SetPartMask,ReplaceAndRefine } from "./local-editor-commands";
import { useCallback, useEffect, useRef, type MutableRefObject } from "react";

import { useEditorStore } from "./store";
import { markSbrPreview,reviewGeneratedPreview } from "./sbr-native";

/** No-further-change quiet window before an edit triggers a reload. */
const RELOAD_DEBOUNCE_MS = 200;

/**
 * The SINGLE owner of `player.load()`. `Preview` only creates/destroys the
 * player; it never loads. This hook performs the INITIAL load on mount and
 * every edit-driven reload through the SAME `reload()` routine (debounced on the
 * store `revision`).
 *
 * `reload()` is parameterless and always derives the model via
 * `doc.toIkiModel()` inside its own try/catch (B9 — never accept a pre-parsed
 * model). An `IkiFormatError` (or any export failure) is surfaced via
 * `setExportError` and the load is skipped.
 *
 * A generation counter guards against a superseded reload racing a newer one:
 * only the latest in-flight reload re-applies the pose and flips
 * `loaded`. The engine also bails stale GL loads internally; this keeps the
 * app-side pose-reapply from racing too.
 */
export function useReloadPreview(
  playerRef: MutableRefObject<IkiPlayer | null>,
): void {
  // Incrementing generation: a reload is "latest" only while it matches.
  const generationRef = useRef(0);

  const reload = useCallback(async (): Promise<void> => {
    const player = playerRef.current;
    if (!player) return;

    const store = useEditorStore.getState();

    // Advance the generation BEFORE validation so that an invalid edit
    // (toIkiModel throws) still supersedes any older in-flight valid load.
    // Only the no-player guard above is allowed to return without bumping.
    const generation = ++generationRef.current;
    player.cancelLoad();

    let model;
    try {
      model = store.doc.toIkiModel();
    } catch (e) {
      store.setExportError(e instanceof IkiFormatError ? e.message : String(e));
      return;
    }
    store.setExportError(null);

    try {
      markSbrPreview(-1);
      const result = await player.load(model,async source=>{
        const asset=store.doc.localTexture(source);if(!asset)throw Error("Missing local PNG");return asset.blob;
      });
      if (result.superseded || result.failedTextures.length) throw Error("Preview texture load failed");
    } catch (e) {
      // load() rejects on fatal mesh-buffer allocation failure. Callers invoke
      // this as `void reload()`, so without this catch the rejection goes
      // unhandled and the stale preview stays on screen with nothing said.
      //
      // Same generation guard as the success path below: a reload that has
      // already been superseded must not post its failure over the newer one's
      // state, or a stale banner outlives the edit that fixed it.
      if (generation !== generationRef.current) return;
      if (playerRef.current !== player) return;
      store.setExportError(
        `preview load failed: ${e instanceof Error ? e.message : String(e)}`,
      );
      return;
    }

    // A newer reload (or unmount) superseded us, or the player was replaced
    // by a StrictMode remount — skip the app-side pose-reapply + setLoaded.
    if (generation !== generationRef.current) return;
    if (playerRef.current !== player) return;

    // On the first successful load seed the pose from the model's parameter
    // defaults if nothing has been posed yet.
    const afterGuard = useEditorStore.getState();
    if (Object.keys(afterGuard.params).length === 0) {
      for (const param of player.getParameters())
        afterGuard.setParam(param.id, param.default);
    }

    // One getState() at reapply time — intentionally reads the latest live
    // pose after the await, since load() reset params to defaults.
    const { params, setLoaded } = useEditorStore.getState();
    for (const [id, value] of Object.entries(params))
      player.setParameter(id, value);

    const current=useEditorStore.getState();
    if(current.doc===store.doc&&current.revision===store.revision){
      if(current.generatedReviewRevision===store.revision&&current.previewQuality?.revision!==store.revision){
        // One bounded, undoable fallback per generated document. The
        // old preview is not marked ready until normal reload/review of
        // the accepted revision completes. Never re-run a repair loop.
        const previous=current.previewQuality?.orderFallback;
        const carried=previous?.applied&&current.previewQuality?.revision===store.revision-1?previous:undefined;
        const maskPrevious=current.previewQuality?.maskFallback;
        const carriedMask=maskPrevious?.applied&&current.previewQuality?.revision===store.revision-1?maskPrevious:undefined;
        const motionPrevious=current.previewQuality?.motionFallback;
        const carriedMotion=motionPrevious?.applied&&current.previewQuality?.revision===store.revision-1?motionPrevious:undefined;
        const report=reviewGeneratedPreview(player,model,store.revision,!carried&&!carriedMask&&!carriedMotion);
        if(carriedMotion)report.motionFallback=carriedMotion;
        if(carried)report.orderFallback=carried;
        if(carriedMask)report.maskFallback=carriedMask;
        const proposal=report.orderFallback;
        if(!carried&&proposal&&!current.importing&&!current.capture){
          if(current.runCommand(new SetPartOrderTrack(proposal.ids,undefined))){
            proposal.applied=true;
            useEditorStore.setState({generatedReviewRevision:store.revision+1,previewQuality:report});
            return;
          }
          report.issues.push("Visual order fallback rejected; original order retained");
        }
        const mask=report.maskFallback;
        if(!carried&&!carriedMask&&!proposal&&mask&&!current.importing&&!current.capture){
          try{
            const candidate={...model,parts:model.parts.map(p=>p.id===mask.id?{...p,clip:{masks:[mask.mask]}}:p)};
            current.doc.validateCandidate(candidate);
            if(current.runCommand(new SetPartMask(mask.id,"clip",[mask.mask]))){
              mask.applied=true;
              useEditorStore.setState({generatedReviewRevision:store.revision+1,previewQuality:report});
              return;
            }
          }catch{/* Leave the original nested clip intact. */}
          report.issues.push("Visual mask fallback rejected; original mask retained");
        }
        const motion=report.motionFallback;
        if(!carried&&!carriedMask&&!carriedMotion&&!proposal&&!mask&&motion&&!current.importing&&!current.capture){
          const unchanged=()=>{
            const now=useEditorStore.getState();
            if(generation!==generationRef.current||playerRef.current!==player||now.doc!==store.doc||now.revision!==store.revision||now.importSeq!==store.importSeq||now.capture||now.importing)throw Error("Generated review changed");
          };
          try{
            const candidate=current.doc.validateCandidate({...model,parts:model.parts.map(p=>{const u=motion.updates.find(x=>x.id===p.id);return u?{...p,bindings:u.bindings}:p;})});
            const reviewed=await reviewRigQuality(candidate,unchanged);
            unchanged();
            if(!reviewed.issues.length&&current.runCommand(new ReplaceAndRefine(motion.updates.map(u=>new SetPartBindings(u.id,u.bindings)),"Repair generated gaze"))){
              motion.applied=true;
              useEditorStore.setState({generatedReviewRevision:store.revision+1,previewQuality:report});
              return;
            }
          }catch{/* Reject incomplete or stale evidence. */}
          try{unchanged();}catch{return;}
          report.issues.push("Visual gaze fallback rejected; original motion retained");
        }
        useEditorStore.setState({previewQuality:report});
      }
      markSbrPreview(store.revision);
    }
    setLoaded();
  }, [playerRef]);

  // Initial load: the player is created in Preview's effect, which may run after
  // this one on the first tick. Poll on animation frames until the player exists
  // (or this effect is cleaned up), then load exactly once.
  useEffect(() => {
    let cancelled = false;
    let rafId = 0;

    const waitForPlayer = (): void => {
      if (cancelled) return;
      if (playerRef.current) {
        void reload();
        return;
      }
      rafId = requestAnimationFrame(waitForPlayer);
    };
    waitForPlayer();

    return () => {
      cancelled = true;
      if (rafId) cancelAnimationFrame(rafId);
      // Invalidate any in-flight reload's app-side work.
      ++generationRef.current;
    };
  }, [playerRef, reload]);

  // Edit-driven reload: keyed on the store `revision` (bumped by every
  // edit/undo/redo). Each change (re)arms a debounce timer; the timer's cleanup
  // cancels it if another edit lands inside the quiet window, so `reload()` runs
  // only after ~RELOAD_DEBOUNCE_MS of no further change. The run for the initial
  // `revision` is skipped (and re-skipped on a StrictMode remount, since the
  // value is unchanged) so it never duplicates the initial load above.
  const revision = useEditorStore((s) => s.revision);
  const lastReloadedRevisionRef = useRef(revision);
  useEffect(() => {
    if (revision === lastReloadedRevisionRef.current) return;
    const timeoutId = setTimeout(() => {
      lastReloadedRevisionRef.current = revision;
      void reload();
    }, RELOAD_DEBOUNCE_MS);
    return () => clearTimeout(timeoutId);
  }, [revision, reload]);
}
