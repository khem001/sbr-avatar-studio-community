import test from "node:test";
import assert from "node:assert/strict";
import {createAgentTask,nextAgentStep,acceptNativeReceipt,recordVerifiedImage,decideAgentReview,reconcileAgentTask} from "./agent-task.mjs";
const hash="a".repeat(64),newHash="b".repeat(64),img="c".repeat(64);
const model={model_id:"Test.sbrmesh3",sha256:hash},caps={agent:true,write:true,publish:true};
const receipt=(p,result)=>({protocol:"sbr-avatar-local/1",source:"android-local",status:"ok",request_id:p.request_id,operation:p.operation,result});
const plan={agent_protocol:"sbr-iki-agent/1",model_id:model.model_id,model_sha256:hash,report:{ok:true,protocol:"sbr-agent-review/1",visualReview:"required",cases:[{name:"neutral",pose:{}},{name:"yaw_left",pose:{ParamAngleX:-30}}]},native_registry:{split_write_negotiated:true,publish_granted:true,edit_operations:["part.order"]}};
function review(geometry="passed",nativePlan=plan){
 let {task,request}=nextAgentStep(createAgentTask({id:"qa",model,capabilities:caps}));
 assert.throws(()=>nextAgentStep(task));assert.throws(()=>acceptNativeReceipt(task,{status:"ok"}));
 task=acceptNativeReceipt(task,receipt(request,nativePlan));
 ({task,request}=nextAgentStep(task));
 task=acceptNativeReceipt(task,receipt(request,{model_id:model.model_id,model_sha256:hash,report:{ok:true,protocol:"sbr-agent-review/1",geometry,testedPoses:85,visualReview:"required"}}));
 for(const c of plan.report.cases){
  ({task,request}=nextAgentStep(task));
  assert.deepEqual(request.args.pose,c.pose);
  const b={model_id:model.model_id,model_sha256:hash,mime_type:"image/png",sha256:img,total_bytes:100,pose:c.pose};
  task=acceptNativeReceipt(task,receipt(request,b));
  assert.throws(()=>recordVerifiedImage(task,{sha256:hash,bytes:100}));
  assert.equal(nextAgentStep(task).request,null);
  task=recordVerifiedImage(task,{sha256:img,bytes:100});
 }
 return task;
}
test("plan, geometry, verified previews, explicit visual decision",()=>{
 const task=review();assert.equal(task.phase,"visual_required");
 assert.equal(decideAgentReview(task,{accept:true}).task.phase,"reviewed");
 assert.throws(()=>decideAgentReview(review("issues"),{accept:true}));
});
test("bounded edit and immutable lineage; missing receipt never retries",()=>{
 const {task,request}=decideAgentReview(review(),{accept:false,edits:[{type:"part.order",id:"face",value:2}]});
 const base={checkpoint_protocol:"sbr-iki-agent-checkpoint/1",original_request_id:request.request_id,operation:request.operation,retry_authorized:false};
 const uncertain=reconcileAgentTask(task,{...base,state:"uncertain"});
 assert.throws(()=>nextAgentStep(uncertain));assert.equal(uncertain.pending.request_id,request.request_id);
 const output={model_id:"New.sbrmesh3",sha256:newHash,storage:"split",parent_model_id:model.model_id,parent_sha256:hash,active_model_changed:false,render_ready:true};
 assert.throws(()=>acceptNativeReceipt(task,receipt(request,{...output,parent_sha256:newHash})));
 const recovered=reconcileAgentTask(task,{...base,state:"native_completed",native_receipt:receipt(request,output)});
 assert.equal(recovered.phase,"plan");assert.equal(recovered.model.sha256,newHash);
 assert.equal(recovered.captures.length,0);assert.equal(recovered.round,1);
 assert.deepEqual(recovered.visualBaseline.model,model);
 assert.equal(recovered.visualBaseline.captures.length,2);
 assert.equal(recovered.visualBaseline.cases[1].name,"yaw_left");
 assert.throws(()=>decideAgentReview(review(),{accept:false,edits:[{type:"eval"}]}));
});
test("creation requires grants and matching source; checkpoint survives serialization",()=>{
 assert.throws(()=>createAgentTask({id:"qa",source_sha256:hash,capabilities:{agent:true}}));
 const {task,request}=nextAgentStep(createAgentTask({id:"qa",source_sha256:hash,capabilities:caps}));
 const saved=JSON.parse(JSON.stringify(task));
 const b={model_id:model.model_id,sha256:newHash,storage:"split",source_sha256:hash,render_ready:true,active_model_changed:false};
 assert.throws(()=>acceptNativeReceipt(saved,receipt(request,{...b,source_sha256:newHash})));
 assert.equal(acceptNativeReceipt(saved,receipt(request,b)).phase,"plan");
});

test("advanced agent edits require the explicit native rig capability and existing write grants",()=>{
 const edit={type:"part.blend",id:"face",mode:"screen"};
 const nativePlan=advanced=>({...plan,native_registry:{...plan.native_registry,advanced_rig_negotiated:advanced,edit_operations:["part.order","part.blend","eval"]}});
 assert.throws(()=>decideAgentReview(review("passed",nativePlan(false)),{accept:false,edits:[edit]}));
 const {request}=decideAgentReview(review("passed",nativePlan(true)),{accept:false,edits:[edit]});
 assert.equal(request.operation,"iki.edit");assert.deepEqual(request.args.edits,[edit]);
 assert.throws(()=>decideAgentReview(review("passed",nativePlan(true)),{accept:false,edits:[{type:"eval"}]}));
 for(const key of ["split_write_negotiated","publish_granted"]){
  const noGrant=nativePlan(true);noGrant.native_registry[key]=false;
  assert.throws(()=>decideAgentReview(review("passed",noGrant),{accept:false,edits:[edit]}));
 }
});

test("transfer requires all three native rig capability levels",()=>{
 const edit={type:"keyform.transfer",source:"face",target:"hair",parameter:"p",mode:"surface",links:[],strength:1,replace:false};
 const nativePlan=(a,d,t)=>({...plan,native_registry:{...plan.native_registry,advanced_rig_negotiated:a,detailed_rig_negotiated:d,transfer_rig_negotiated:t,edit_operations:["keyform.transfer"]}});
 for(const [a,d,t] of [[true,true,false],[true,false,true],[false,true,true]])assert.throws(()=>decideAgentReview(review("passed",nativePlan(a,d,t)),{accept:false,edits:[edit]}));
 assert.deepEqual(decideAgentReview(review("passed",nativePlan(true,true,true)),{accept:false,edits:[edit]}).request.args.edits,[edit]);
});

test("template operations require all prior capability levels and explicit template gate",()=>{
 const edit={type:"keyform.create",id:"face",parameter:"p",stops:[-1,0,1]};
 const nativePlan=t=>({...plan,native_registry:{...plan.native_registry,advanced_rig_negotiated:true,detailed_rig_negotiated:true,transfer_rig_negotiated:true,template_rig_negotiated:t,edit_operations:["keyform.create","keyform.transfer_batch"]}});
 assert.throws(()=>decideAgentReview(review("passed",nativePlan(false)),{accept:false,edits:[edit]}));
 assert.deepEqual(decideAgentReview(review("passed",nativePlan(true)),{accept:false,edits:[edit]}).request.args.edits,[edit]);
});

test("coordinated pose tools require explicit pose capability",()=>{
 const edit={type:"parameter.create",id:"SbrCustom_Proof",name:"Proof",min:-1,max:1,default:0};
 const nativePlan=p=>({...plan,native_registry:{...plan.native_registry,advanced_rig_negotiated:true,detailed_rig_negotiated:true,transfer_rig_negotiated:true,template_rig_negotiated:true,pose_rig_negotiated:p,edit_operations:["parameter.create","keyform.create2d","keyform.pose_batch"]}});
 assert.throws(()=>decideAgentReview(review("passed",nativePlan(false)),{accept:false,edits:[edit]}));
 assert.deepEqual(decideAgentReview(review("passed",nativePlan(true)),{accept:false,edits:[edit]}).request.args.edits,[edit]);
});

test("physics batch requires explicit negotiated capability",()=>{
 const edit={type:"physics.tune_batch",jobs:[{kind:"spring",id:"spring",segment:-1,field:"damping",value:8}]};
 const nativePlan=p=>({...plan,native_registry:{...plan.native_registry,advanced_rig_negotiated:true,detailed_rig_negotiated:true,transfer_rig_negotiated:true,template_rig_negotiated:true,pose_rig_negotiated:true,physics_rig_negotiated:p,edit_operations:["physics.tune_batch"]}});
 assert.throws(()=>decideAgentReview(review("passed",nativePlan(false)),{accept:false,edits:[edit]}));
 assert.deepEqual(decideAgentReview(review("passed",nativePlan(true)),{accept:false,edits:[edit]}).request.args.edits,[edit]);
});

test("hair crop requires explicit negotiated level seven",()=>{
 const edit={type:"part.hair_crop",id:"hair_back",margins:{left:0,top:0,right:0,bottom:100}};
 const registry={...plan.native_registry,advanced_rig_negotiated:true,detailed_rig_negotiated:true,transfer_rig_negotiated:true,template_rig_negotiated:true,pose_rig_negotiated:true,physics_rig_negotiated:true,hair_crop_negotiated:true,edit_operations:[edit.type]};
 for(const key of ["hair_crop_negotiated","physics_rig_negotiated","split_write_negotiated","publish_granted"])assert.throws(()=>decideAgentReview(review("passed",{...plan,native_registry:{...registry,[key]:false}}),{accept:false,edits:[edit]}));
 assert.deepEqual(decideAgentReview(review("passed",{...plan,native_registry:registry}),{accept:false,edits:[edit]}).request.args.edits,[edit]);
});

test("hair replacement requires negotiated level eight",()=>{
 const edit={type:"part.hair_replace",id:"hair_back",asset_sha256:hash,frame:{x:8,y:2,width:120,height:90}};
 const registry={...plan.native_registry,advanced_rig_negotiated:true,detailed_rig_negotiated:true,transfer_rig_negotiated:true,template_rig_negotiated:true,pose_rig_negotiated:true,physics_rig_negotiated:true,hair_crop_negotiated:true,hair_replace_negotiated:true,edit_operations:[edit.type]};
 for(const key of ["hair_replace_negotiated","hair_crop_negotiated","split_write_negotiated","publish_granted"])assert.throws(()=>decideAgentReview(review("passed",{...plan,native_registry:{...registry,[key]:false}}),{accept:false,edits:[edit]}));
 assert.deepEqual(decideAgentReview(review("passed",{...plan,native_registry:registry}),{accept:false,edits:[edit]}).request.args.edits,[edit]);
});

test("hair optimization requires negotiated level nine",()=>{
 const edit={type:"part.hair_optimize",id:"hair_back",prune:true,swayScale:.5};
 const registry={...plan.native_registry,advanced_rig_negotiated:true,detailed_rig_negotiated:true,transfer_rig_negotiated:true,template_rig_negotiated:true,pose_rig_negotiated:true,physics_rig_negotiated:true,hair_crop_negotiated:true,hair_replace_negotiated:true,hair_optimize_negotiated:true,edit_operations:[edit.type]};
 for(const key of ["hair_optimize_negotiated","hair_replace_negotiated","split_write_negotiated","publish_granted"])assert.throws(()=>decideAgentReview(review("passed",{...plan,native_registry:{...registry,[key]:false}}),{accept:false,edits:[edit]}));
 assert.deepEqual(decideAgentReview(review("passed",{...plan,native_registry:registry}),{accept:false,edits:[edit]}).request.args.edits,[edit]);
});

test("expired read can be abandoned without resetting sequence or allowing mutation retry",async()=>{
 const {abandonCreatorRead}=await import("./agent-task.mjs");
 const first=nextAgentStep(createAgentTask({id:"qa",model,capabilities:caps}));
 const cleared=abandonCreatorRead(first.task),next=nextAgentStep(cleared);
 assert.equal(next.request.operation,"iki.agent_plan");
 assert.notEqual(next.request.request_id,first.request.request_id);
 assert.equal(cleared.events.at(-1).type,"expired_read_abandoned");
 assert.throws(()=>abandonCreatorRead(nextAgentStep(createAgentTask({id:"qa",source_sha256:hash,capabilities:caps})).task),/pending creator read/);
 assert.throws(()=>abandonCreatorRead({...first.task,sequence:48}),/Step budget/);
});

test("edit partition preserves order and rejects oversized single ops or unknown types",async()=>{
 const {planCreatorEditBatches}=await import("./agent-task.mjs");
 const task=review(),edits=Array.from({length:65},(_,i)=>({type:"part.order",id:"part_"+i,value:i}));
 const batches=planCreatorEditBatches(task,edits);
 assert.deepEqual(batches.flat(),edits);assert.deepEqual(batches.map(x=>x.length),[16,16,16,16,1]);
 assert.throws(()=>planCreatorEditBatches(task,[{type:"eval"}]),/capability/);
 assert.throws(()=>planCreatorEditBatches(task,[{type:"part.order",id:"x".repeat(7000),value:1}]),/budget/);
 const large=Array.from({length:12},(_,i)=>({type:"part.order",id:"x".repeat(700)+i,value:i}));
 assert.ok(planCreatorEditBatches(task,large).length>1);
});
test("settled stage rollover preserves model and monotonic request identity",async()=>{
 const {nextCreatorStage}=await import("./agent-task.mjs");
 const task=review(),continued=nextCreatorStage({...task,sequence:48},hash);
 assert.equal(continued.stageStart,48);assert.equal(continued.round,0);assert.deepEqual(continued.model,task.model);
 assert.equal(continued.captures.length,0);assert.equal(continued.geometry,null);
 assert.equal(nextAgentStep(continued).request.request_id,"qa-49");
 assert.throws(()=>nextCreatorStage({...task,pending:{operation:"iki.edit"}},hash),/settled/);
 assert.throws(()=>nextCreatorStage(task,"bad"),/archive/);
});

test("local fold repair is independently negotiated and sent as a standalone mutation",()=>{
 const edit={type:"keyform.repair_local",id:"iris_L",parameter:"ParamAngleX",parameterY:"ParamAngleY",eyeSide:"L"};
 const registry={...plan.native_registry,advanced_rig_negotiated:false,hair_crop_negotiated:false,hair_replace_negotiated:false,hair_optimize_negotiated:false,fold_repair_negotiated:true,edit_operations:[edit.type]};
 for(const key of ["fold_repair_negotiated","split_write_negotiated","publish_granted"])assert.throws(()=>decideAgentReview(review("issues",{...plan,native_registry:{...registry,[key]:false}}),{accept:false,edits:[edit]}));
 const task=review("issues",{...plan,native_registry:registry});
 assert.deepEqual(decideAgentReview(task,{accept:false,edits:[edit]}).request.args.edits,[edit]);
 assert.throws(()=>decideAgentReview(task,{accept:false,edits:[edit,edit]}),/Standalone/);
});

test("framed review retains the parent's camera and requires exact native view receipt",()=>{
 const view={x:10,y:20,width:800,height:900};
 let {task,request}=nextAgentStep(createAgentTask({id:"qa",model,capabilities:caps}));
 const framedPlan={...plan,report:{...plan.report,reviewView:view},native_registry:{...plan.native_registry,review_view_protocol:"sbr-iki-review-view/1"}};
 task=acceptNativeReceipt(task,receipt(request,framedPlan));
 ({task,request}=nextAgentStep(task));task=acceptNativeReceipt(task,receipt(request,{model_id:model.model_id,model_sha256:hash,report:{ok:true,protocol:"sbr-agent-review/1",geometry:"passed",testedPoses:85,visualReview:"required"}}));
 for(const c of plan.report.cases){
  ({task,request}=nextAgentStep(task));assert.deepEqual(request.args.view,view);
  const b={model_id:model.model_id,model_sha256:hash,mime_type:"image/png",sha256:img,total_bytes:100,pose:c.pose,view,width:768,height:768,review_view_protocol:"sbr-iki-review-view/1"};
  assert.throws(()=>acceptNativeReceipt(task,receipt(request,{...b,view:{...view,x:11}})),/Framed/);
  task=recordVerifiedImage(acceptNativeReceipt(task,receipt(request,b)),{sha256:img,bytes:100});
 }
 ({task,request}=decideAgentReview(task,{accept:false,edits:[{type:"part.order",id:"face",value:2}]}));
 task=acceptNativeReceipt(task,receipt(request,{model_id:"New.sbrmesh3",sha256:newHash,storage:"split",parent_model_id:model.model_id,parent_sha256:hash,active_model_changed:false,render_ready:true}));
 ({task,request}=nextAgentStep(task));task=acceptNativeReceipt(task,receipt(request,{...framedPlan,model_id:"New.sbrmesh3",model_sha256:newHash,report:{...framedPlan.report,reviewView:{...view,x:99}}}));
 assert.deepEqual(task.reviewView,view);assert.deepEqual(task.visualBaseline.captures[0].view,view);
});
