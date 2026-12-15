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
