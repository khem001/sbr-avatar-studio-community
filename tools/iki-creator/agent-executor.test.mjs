import test from "node:test";
import assert from "node:assert/strict";
import {createHash} from "node:crypto";
import {createAgentTask} from "./agent-task.mjs";
import {executionState,driveCreator,applyCreatorDecision,reconcileCreator} from "./agent-executor.mjs";
const sha="a".repeat(64),model={model_id:"Test.iki",sha256:sha};
const png=Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a7h8AAAAASUVORK5CYII=","base64");
const hash=createHash("sha256").update(png).digest("hex");
const receipt=(q,result)=>({protocol:"sbr-avatar-local/1",source:"android-local",request_id:q.request_id,operation:q.operation,status:"ok",result});
const caps={agent:true,write:true,publish:true};
function fixture({corrupt=false,lost=false,cases=2}={}){
 let persisted,images=[],requests=[];
 const poses=Array.from({length:cases},(_,i)=>({name:i?"pose_"+i:"neutral",pose:i?{ParamAngleX:i}: {}}));
 const io={now:()=>1000,persist:async s=>{persisted=s;},storeImage:async i=>{assert.deepEqual(Buffer.from(i.bytes),png);images.push(i);},submit:async q=>{
  requests.push(q);const base={model_id:model.model_id,model_sha256:sha};
  if(q.operation==="iki.agent_plan")return receipt(q,{...base,agent_protocol:"sbr-iki-agent/1",report:{ok:true,protocol:"sbr-agent-review/1",visualReview:"required",cases:poses},native_registry:{split_write_negotiated:true,publish_granted:true,edit_operations:["part.order"]}});
  if(q.operation==="iki.agent_review")return receipt(q,{...base,report:{ok:true,protocol:"sbr-agent-review/1",geometry:"passed",testedPoses:85,visualReview:"required",issues:[]}});
  if(q.operation==="iki.preview")return receipt(q,{...base,mime_type:"image/png",sha256:hash,total_bytes:png.length,pose:q.args.pose});
  if(q.operation==="iki.preview_read"){const b=Buffer.from(png);if(corrupt)b[30]^=1;return receipt(q,{...base,project_id:sha,revision:1,sha256:hash,mime_type:"image/png",width:1,height:1,total_bytes:b.length,offset:0,next_offset:b.length,done:true,base64:b.toString("base64")});}
  if(q.operation==="iki.edit"&&lost)throw Error("lost ACK");
  throw Error("unexpected "+q.operation);
 }};
 return {io,images,requests,get state(){return persisted;}};
}
const initial=()=>executionState(createAgentTask({id:"qa",model,capabilities:caps}));
test("exact bytes stored before verified and review remains explicit",async()=>{
 const f=fixture();let s=await driveCreator(initial(),f.io);
 assert.equal(s.task.phase,"visual_required");assert.equal(f.images.length,2);assert.equal(s.task.reviewEvidence.testedPoses,85);
 s=await applyCreatorDecision(s,{accept:true},f.io);assert.equal(s.task.phase,"reviewed");
 assert.equal(f.requests.filter(q=>q.operation==="iki.edit").length,0);
});
test("corrupt bytes never recorded as verified",async()=>{
 const f=fixture({corrupt:true});await assert.rejects(driveCreator(initial(),f.io),/SHA-256/);
 assert.equal(f.state.task.phase,"image_required");assert.equal(f.images.length,0);
});
test("lost mutation persists original; reconciliation never resubmits",async()=>{
 const f=fixture({lost:true});const s=await driveCreator(initial(),f.io);
 await assert.rejects(applyCreatorDecision(s,{accept:false,edits:[{type:"part.order",id:"face",value:2}]},f.io),/lost ACK/);
 const pending=f.state;assert.equal(pending.original.operation,"iki.edit");assert.equal(pending.original.expires_at,1300);
 await assert.rejects(driveCreator(pending,f.io),/Reconcile/);
 const checkpoint={checkpoint_protocol:"sbr-iki-agent-checkpoint/1",original_request_id:pending.original.request_id,operation:"iki.edit",retry_authorized:false,state:"uncertain"};
 const blocked=await reconcileCreator(pending,checkpoint,f.io);assert.deepEqual(blocked.original,pending.original);
 const output={model_id:"New.iki",sha256:"b".repeat(64),storage:"split",parent_model_id:model.model_id,parent_sha256:sha,active_model_changed:false,render_ready:true};
 const recovered=await reconcileCreator(blocked,{...checkpoint,state:"native_completed",native_receipt:receipt(pending.original,output)},f.io);
 assert.equal(recovered.task.phase,"plan");assert.equal(recovered.original,null);assert.equal(f.requests.filter(q=>q.operation==="iki.edit").length,1);
});
test("maximum pose count, safe resumable continuation and read-only grant",async()=>{
 const f=fixture({cases:12});let s=await driveCreator(executionState(createAgentTask({id:"readonly",model,capabilities:{agent:true}})),f.io);
 if(s.task.phase!=="visual_required")s=await driveCreator(s,f.io);
 assert.equal(s.task.captures.length,12);assert.equal(s.task.phase,"visual_required");
 await assert.rejects(applyCreatorDecision(s,{accept:false,edits:[{type:"part.order",id:"face",value:2}]},f.io),/capability/);
});

test("expired read recovery is explicit, durable and does not resubmit the original",async()=>{
 const {recoverExpiredCreatorRead}=await import("./agent-executor.mjs");
 const f=fixture(),submit=f.io.submit;let failed=false;
 f.io.submit=async q=>{if(!failed){failed=true;throw Error("lost read");}return submit(q);};
 await assert.rejects(driveCreator(initial(),f.io),/lost read/);
 const pending=f.state;
 await assert.rejects(recoverExpiredCreatorRead(pending,f.io),/not expired/);
 f.io.now=()=>1301;
 const cleared=await recoverExpiredCreatorRead(pending,f.io);
 assert.equal(cleared.original,null);assert.equal(cleared.task.phase,"plan");assert.equal(f.requests.length,0);
 assert.deepEqual(f.state,cleared);
 const done=await driveCreator(cleared,f.io);
 assert.equal(done.task.phase,"visual_required");assert.notEqual(f.requests[0].request_id,pending.original.request_id);
 const lost=fixture({lost:true});const ready=await driveCreator(initial(),lost.io);
 await assert.rejects(applyCreatorDecision(ready,{accept:false,edits:[{type:"part.order",id:"face",value:2}]},lost.io),/lost ACK/);
 lost.io.now=()=>1301;
 await assert.rejects(recoverExpiredCreatorRead(lost.state,lost.io),/pending creator read/);
});

test("lost preview can be recaptured without bypassing image verification",async()=>{
 const {recoverCreatorPreview}=await import("./agent-executor.mjs");
 const f=fixture(),submit=f.io.submit;let fail=true;
 f.io.submit=async q=>{if(q.operation==="iki.preview_read"&&fail){fail=false;throw Error("cache lost");}return submit(q);};
 await assert.rejects(driveCreator(initial(),f.io),/cache lost/);
 const old=f.state.task.image.request_id;
 const recovered=await recoverCreatorPreview(f.state,f.io);assert.equal(recovered.task.phase,"preview");
 assert.equal(recovered.task.captures.length,0);
 const done=await driveCreator(recovered,f.io);assert.equal(done.task.phase,"visual_required");
 assert.notEqual(done.task.captures[0].request_id,old);assert.equal(f.images.length,2);
});
test("stage archive must be verified before rollover",async()=>{
 const {continueCreatorStage}=await import("./agent-executor.mjs");
 const f=fixture(),s=await driveCreator(initial(),f.io);
 f.io.archiveStage=async()=>({sha256:"bad",bytes:0});
 await assert.rejects(continueCreatorStage(s,f.io),/readback/);assert.deepEqual(f.state,s);
 f.io.archiveStage=async a=>({sha256:createHash("sha256").update(a.bytes).digest("hex"),bytes:a.bytes.length});
 const next=await continueCreatorStage(s,f.io);
 assert.equal(next.task.stage,1);assert.equal(next.task.sequence,s.task.sequence);
 assert.equal(next.task.phase,"plan");assert.equal(next.task.captures.length,0);
 assert.equal((await driveCreator(next,f.io)).task.phase,"visual_required");
});


test("reviewer receives readback PNGs and exact pose identity; only explicit decision can edit",async()=>{
 const {reviewCreatorVisuals,applyCreatorVisualDecision}=await import("./agent-executor.mjs");
 const f=fixture(),s=await driveCreator(initial(),f.io);
 f.io.loadImage=async key=>f.images.find(i=>i.name===key.name&&i.sha256===key.sha256&&i.model.sha256===key.model.sha256).bytes;
 const calls=[];const inspect=async r=>{calls.push(r.name);assert.deepEqual(Buffer.from(r.current.bytes),png);assert.equal(r.previous,null);return "checked "+r.name;};
 const review=await reviewCreatorVisuals(s,f.io,inspect);
 assert.deepEqual(calls,["neutral","pose_1"]);assert.equal(review.observations.length,2);
 assert.equal(review.geometry,"passed");assert.equal(f.state.task.phase,"visual_required");
 assert.equal(f.requests.filter(q=>q.operation==="iki.edit").length,0);
 await assert.rejects(applyCreatorVisualDecision({...s,task:{...s.task,sequence:s.task.sequence+1}},review,{accept:true},f.io),/Stale/);
 await assert.rejects(applyCreatorVisualDecision(s,{...review,observations:[]},{accept:true},f.io),/incomplete/);
 const result=await applyCreatorVisualDecision(s,review,{accept:true},f.io);assert.equal(result.task.phase,"reviewed");
});
test("visual readback rejects corrupt bytes and pairs only identical parent poses",async()=>{
 const {reviewCreatorVisuals}=await import("./agent-executor.mjs");
 const f=fixture(),s=await driveCreator(initial(),f.io);
 f.io.loadImage=async()=>{const b=Buffer.from(png);b[30]^=1;return b;};
 await assert.rejects(reviewCreatorVisuals(s,f.io,async()=>{throw Error("must not inspect");}),/SHA-256/);
 f.io.loadImage=async()=>png;
 const baseline={model:{model_id:"Before.iki",sha256:"b".repeat(64)},cases:[{name:"neutral",pose:{}},{name:"pose_1",pose:{ParamAngleX:2}}],captures:s.task.captures};
 const compared=await reviewCreatorVisuals({...s,task:{...s.task,visualBaseline:baseline}},f.io,async r=>{
  if(r.name==="neutral"){assert.ok(r.previous);assert.equal(r.previousModel.sha256,baseline.model.sha256);assert.equal(r.aligned,false);}
  else assert.equal(r.previous,null);
  return "checked";
 });
 assert.equal(compared.observations[0].previous_sha256,hash);assert.equal(compared.observations[1].previous_sha256,null);
 assert.equal(f.requests.filter(q=>q.operation==="iki.edit").length,0);
});
