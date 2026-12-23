// Transport-neutral execution coordinator for the existing Android creator contract.
// Caller owns authenticated installation, durable storage, visual judgement and expiry.
// Never sends a mutation again after uncertainty. No networking or GPT API embedded.
import {nextAgentStep,acceptNativeReceipt,recordVerifiedImage,decideAgentReview,reconcileAgentTask,abandonCreatorRead,abandonUnverifiedPreview,nextCreatorStage} from "./agent-task.mjs";
const HASH=/^[a-f0-9]{64}$/, MAX=2097152, CHUNK=24000;
const copy=x=>JSON.parse(JSON.stringify(x));
function need(ok,msg){if(!ok)throw Error(msg);}
function matching(req,r){
 need(r?.protocol==="sbr-avatar-local/1"&&r.source==="android-local"&&r.status==="ok"&&r.request_id===req.request_id&&r.operation===req.operation&&r.result,"Native receipt not verified");
 return r.result;
}
function envelope(request,now){
 const t=now();need(Number.isSafeInteger(t)&&t>0,"Invalid clock");
 return {...copy(request),protocol:"sbr-avatar-local/1",expires_at:t+300};
}
function assertState(s){
 need(s?.version===1&&s.task?.version===1&&typeof s.task.id==="string","Invalid execution state");
 need(!!s.original===!!s.task.pending,"Pending envelope mismatch");
 if(s.original){
  const p=s.task.pending,o=s.original;
  need(o.protocol==="sbr-avatar-local/1"&&o.request_id===p.request_id&&o.operation===p.operation&&JSON.stringify(o.args)===JSON.stringify(p.args)&&Number.isSafeInteger(o.expires_at),"Original envelope conflict");
 }
}
export function executionState(task){
 need(!task.pending,"Cannot attach without original pending envelope");
 return {version:1,task:copy(task),original:null};
}
function checkIO(io){
 need(typeof io?.submit==="function"&&typeof io.persist==="function"&&typeof io.storeImage==="function"&&typeof io.now==="function","Authenticated transport, clock and durable evidence storage required");
}
async function commit(s,io){assertState(s);await io.persist(copy(s));return s;}
async function dispatch(s,request,io){
 const original=envelope(request,io.now);
 // If either the network or subsequent durable save fails, caller restores
 // the persisted original. This path must not be invoked on pending state.
 const pending=await commit({...s,original},io);
 const receipt=await io.submit(copy(original));
 const task=acceptNativeReceipt(pending.task,receipt);
 return commit({...pending,task,original:null},io);
}
async function digest(bytes){
 return Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",bytes)),v=>v.toString(16).padStart(2,"0")).join("");
}
function decodeChunk(s,n){
 need(typeof s==="string"&&s.length===4*Math.ceil(n/3)&&/^[A-Za-z0-9+/]*={0,2}$/.test(s),"Invalid base64 length");
 const raw=atob(s);need(raw.length===n&&btoa(raw)===s,"Invalid base64 encoding");
 return Uint8Array.from(raw,c=>c.charCodeAt(0));
}
function pngHeader(raw,w,h){
 const sig=[137,80,78,71,13,10,26,10];
 need(raw.length>=45&&sig.every((v,i)=>raw[i]===v),"Not PNG");
 const d=new DataView(raw.buffer,raw.byteOffset,raw.byteLength);
 need(d.getUint32(8)===13&&d.getUint32(12)===0x49484452&&d.getUint32(16)===w&&d.getUint32(20)===h,"PNG header mismatch");
 // Native PngLayer already checks full PNG framing and CRC; this client
 // verifies exact bytes/hash and basic framing, not a substitute decoder.
 need(d.getUint32(raw.length-12)===0&&d.getUint32(raw.length-8)===0x49454e44,"PNG end mismatch");
}
async function capture(s,io){
 const t=s.task,m=t.model,img=t.image;
 need(t.phase==="image_required"&&m&&img&&HASH.test(img.sha256)&&Number.isSafeInteger(img.bytes)&&img.bytes>0&&img.bytes<=MAX&&typeof img.request_id==="string","Missing preview identity");
 const bytes=new Uint8Array(img.bytes);let offset=0,first=null;
 while(offset<bytes.length){
  const req=envelope({request_id:img.request_id+"-p"+offset,operation:"iki.preview_read",args:{...m,preview_sha256:img.sha256,offset}},io.now);
  need(req.request_id.length<=80,"Chunk request identity too long");
  const b=matching(req,await io.submit(copy(req)));
  const end=Math.min(offset+CHUNK,bytes.length);
  need(b.model_id===m.model_id&&b.model_sha256===m.sha256&&b.sha256===img.sha256&&b.mime_type==="image/png"&&b.total_bytes===bytes.length&&b.offset===offset&&b.next_offset===end&&b.done===(end===bytes.length),"Preview chunk identity/offset mismatch");
  need(HASH.test(b.project_id)&&b.revision===1&&Number.isSafeInteger(b.width)&&Number.isSafeInteger(b.height)&&b.width>0&&b.height>0&&Math.max(b.width,b.height)<=1024,"Preview metadata mismatch");
  if(img.view)need(b.width===768&&b.height===768,"Framed preview dimensions");
  if(first)need(b.project_id===first.project_id&&b.width===first.width&&b.height===first.height,"Preview metadata changed");else first=b;
  bytes.set(decodeChunk(b.base64,end-offset),offset);offset=end;
 }
 pngHeader(bytes,first.width,first.height);
 need(await digest(bytes)===img.sha256,"Preview SHA-256 mismatch");
 // Must be durably saved before marking the image verified. Callback
 // receives the actual PNG bytes, not just a user assertion or thumbnail.
 await io.storeImage({taskId:t.id,model:copy(m),name:img.name,sha256:img.sha256,width:first.width,height:first.height,bytes});
 return commit({...s,task:recordVerifiedImage(t,{sha256:img.sha256,bytes:bytes.length})},io);
}
/** Drive existing plan/review/preview stages until explicit visual decision.
 * Caller must reload persisted state on exceptions; never reuse stale inputs.
 * One owner at a time; persistence and installation binding are external.
 */
export async function driveCreator(state,io){
 checkIO(io);let s=copy(state);assertState(s);need(!s.original,"Reconcile pending original before advancing");
 for(let count=0;count<26;count++){
  if(s.task.phase==="image_required"){s=await capture(s,io);continue;}
  const {task,request}=nextAgentStep(s.task);
  if(!request)return s;
  s=await dispatch({...s,task},request,io);
 }
 // 1 create + plan + review + 12 preview + 12 capture = 27 steps;
 // explicit continuation is safe because no pending request remains.
 return s;
}
// Exact model, pose and PNG identities for an explicit visual review.
function visualManifest(s){
 assertState(s);const t=s.task;
 need(!s.original&&t.phase==="visual_required"&&t.model&&t.cases.length>0&&t.cases.length<=12&&t.captures.length===t.cases.length,"Visual review incomplete");
 const rows=t.cases.map((c,i)=>{
  const image=t.captures[i];
  need(c.name===image?.name&&HASH.test(image.sha256)&&Number.isSafeInteger(image.bytes)&&image.bytes>0&&image.bytes<=MAX,"Invalid captured pose");
  return {name:c.name,pose:copy(c.pose),sha256:image.sha256,bytes:image.bytes,...(image.view?{view:copy(image.view)}:{})};
 });
 return {taskId:t.id,sequence:t.sequence,model:copy(t.model),rows,...(t.visualBaseline?{baseline:copy(t.visualBaseline)}:{})};
}
function equalPose(a,b){
 const keys=Object.keys(a??{}).sort();
 return !!a&&!!b&&keys.length===Object.keys(b).length&&keys.every(k=>a[k]===b[k]);
}
async function readReviewImage(io,taskId,model,image){
 const b=await io.loadImage({taskId,model:copy(model),name:image.name,sha256:image.sha256});
 need(b instanceof Uint8Array&&b.byteLength===image.bytes&&b.byteLength>=45&&b.byteLength<=MAX,"Stored preview size mismatch");
 // Own the bytes handed to the reviewer; no shared mutable storage view.
 const raw=new Uint8Array(b);
 const d=new DataView(raw.buffer),width=d.getUint32(16),height=d.getUint32(20);
 need(width>0&&height>0&&Math.max(width,height)<=1024,"Stored preview dimensions");
 pngHeader(raw,width,height);
 need(await digest(raw)===image.sha256,"Stored preview SHA-256 mismatch");
 return {name:image.name,sha256:image.sha256,width,height,bytes:raw};
}
/** Read-only reviewer adapter. An explicitly supplied local/authorized
 * reviewer sees verified PNG pairs, one pose at a time. It is not an AI
 * service or an automatic acceptance mechanism. No network is added here.
 * The caller is responsible for current state, reviewer and storage. */
export async function reviewCreatorVisuals(state,io,inspectImage){
 need(typeof io?.loadImage==="function"&&typeof inspectImage==="function","Preview readback and reviewer required");
 const s=copy(state),manifest=visualManifest(s),t=s.task,baseline=t.visualBaseline;
 const observations=[];
 for(const row of manifest.rows){
  const current=await readReviewImage(io,t.id,t.model,row);
  let previous=null;
  if(baseline){
   const index=baseline.cases.findIndex(c=>c.name===row.name&&equalPose(c.pose,row.pose));
   const old=baseline.captures[index];
   if(index>=0&&old?.name===row.name&&HASH.test(old.sha256)&&Number.isSafeInteger(old.bytes)&&old.bytes>0&&old.bytes<=MAX){
    // A legacy pair is usable for qualitative review, but is not aligned.
    if(!row.view&&!old.view||row.view&&old.view&&equalPose(row.view,old.view))previous=await readReviewImage(io,t.id,baseline.model,old);
   }
  }
  const aligned=!!(previous&&row.view&&current.width===768&&current.height===768&&previous.width===768&&previous.height===768);
  if(row.view)need(current.width===768&&current.height===768&&(!previous||aligned),"Stored framed preview dimensions");
  const observation=await inspectImage({model:copy(t.model),name:row.name,pose:copy(row.pose),current,previous,previousModel:previous?copy(baseline.model):null,aligned,view:row.view??null});
  need(typeof observation==="string"&&observation.trim().length>0&&new TextEncoder().encode(observation).length<=2048,"Invalid visual observation");
  observations.push({name:row.name,sha256:row.sha256,previous_sha256:previous?.sha256??null,aligned,observation});
 }
 const binding=await digest(new TextEncoder().encode(JSON.stringify(manifest)));
 return {binding,manifest,observations,geometry:t.geometry,registry:copy(t.registry),reviewEvidence:copy(t.reviewEvidence??null),planEvidence:copy(t.planEvidence??null)};
}
/** Explicit decision against the exact inspected revision. The binding
 * prevents stale UI/reviewer submissions, not a proof of AI judgement.
 * Reuse existing permission checks and pending-write reconciliation. */
export async function applyCreatorVisualDecision(state,review,decision,io){
 const manifest=visualManifest(state),binding=await digest(new TextEncoder().encode(JSON.stringify(manifest)));
 need(review?.binding===binding&&JSON.stringify(review.manifest)===JSON.stringify(manifest)&&Array.isArray(review.observations)&&review.observations.length===manifest.rows.length&&review.observations.every((o,i)=>o?.name===manifest.rows[i].name&&o.sha256===manifest.rows[i].sha256&&typeof o.observation==="string"&&o.observation.trim().length>0&&new TextEncoder().encode(o.observation).length<=2048),"Stale or incomplete visual review");
 return applyCreatorDecision(state,decision,io);
}
export async function applyCreatorDecision(state,decision,io){
 checkIO(io);assertState(state);need(!state.original,"Pending original");
 const {task,request}=decideAgentReview(state.task,decision);
 const next={...copy(state),task};
 return request?dispatch(next,request,io):commit(next,io);
}
/** Only reconciles a write via its original exact protocol envelope.
 * Missing/expired/uncertain stays blocked; no automatic retry.
 * Read failures likewise remain blocked for owner-directed recovery.
 */
export async function reconcileCreator(state,checkpoint,io){
 checkIO(io);assertState(state);need(state.original,"No original to reconcile");
 const task=reconcileAgentTask(state.task,checkpoint);
 return commit({...copy(state),task,original:task.pending?state.original:null},io);
}

// Explicit call after expiry. Does not issue network traffic; the next
// deliberate drive may issue a fresh read of the same immutable model.
// Mutations remain subject to the existing native checkpoint protocol.
export async function recoverExpiredCreatorRead(state,io){
 checkIO(io);assertState(state);
 const now=io.now();
 need(state.original&&Number.isSafeInteger(now)&&now>state.original.expires_at,"Original read has not expired");
 const task=abandonCreatorRead(state.task);
 return commit({...copy(state),task,original:null},io);
}

/** Read-only preview recovery after a failed capture. Explicit caller decision;
 * never skip an image check and never reuse an uncertain mutation. */
export async function recoverCreatorPreview(state,io){
 checkIO(io);assertState(state);need(!state.original,"Pending original");
 return commit({...copy(state),task:abandonUnverifiedPreview(state.task)},io);
}
/** Archive the complete settled stage before resetting its bounded budget.
 * archiveStage must durably retain exact bytes and return the readback hash.
 * A failed archive leaves the original persisted state untouched. */
export async function continueCreatorStage(state,io){
 checkIO(io);assertState(state);need(!state.original&&typeof io.archiveStage==="function","Settled stage and durable archive required");
 const raw=new TextEncoder().encode(JSON.stringify(state));
 const sha256=await digest(raw);
 const next=nextCreatorStage(state.task,sha256);
 const proof=await io.archiveStage({taskId:state.task.id,stage:state.task.stage??0,sha256,bytes:raw});
 need(proof?.sha256===sha256&&proof?.bytes===raw.length,"Stage archive readback mismatch");
 return commit({...copy(state),task:next},io);
}
