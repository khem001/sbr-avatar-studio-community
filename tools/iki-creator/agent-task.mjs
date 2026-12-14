// Pure client-side task planner for the negotiated native Iki contract.
// Persistence and authenticated transport remain the Hub owner's responsibility.
const HASH=/^[a-f0-9]{64}$/;
const ID=/^[A-Za-z0-9_-]{1,64}$/;
const WRITES=new Set(["iki.prepare_layers","iki.create","iki.edit"]);
const EDITS=new Set(["part.transform","part.width","part.height","part.order","deformer.transform","deformer.pivot","part.attach","deformer.parent","keyform.point","physics.segment","physics.chain"]);
const ADVANCED_EDITS=new Set(["mesh.refine_layer","keyform.rebuild","keyform.motion_weight","part.mask","part.blend","part.mask_group_order","part.attachment","part.sway"]);
const DETAILED_EDITS=new Set(["mesh.points","mesh.smooth","keyform.points"]);
const copy=x=>JSON.parse(JSON.stringify(x));
function requireThat(ok,message){if(!ok)throw Error(message);}
function modelRef(model){requireThat(model&&typeof model.model_id==="string"&&model.model_id.length<=100&&model.model_id.length>0&&HASH.test(model.sha256),"Invalid model identity");return {model_id:model.model_id,sha256:model.sha256};}
export function createAgentTask({id,model,source_sha256,capabilities}){
 requireThat(ID.test(id)&&typeof id==="string"&&capabilities?.agent===true,"Agent unavailable");
 requireThat(!!model!==!!source_sha256,"Choose one input");
 if(source_sha256)requireThat(HASH.test(source_sha256)&&capabilities.write===true&&capabilities.publish===true,"Creation unavailable");
 return {version:1,id,input:source_sha256?{source_sha256}:modelRef(model),model:model?modelRef(model):null,phase:model?"plan":"create",writeAllowed:capabilities.write===true&&capabilities.publish===true,sequence:0,round:0,pending:null,events:[],cases:[],captures:[],registry:[],geometry:null};
}
function event(s,type,detail={}){requireThat(s.events.length<160,"Task event budget");s.events.push({type,...detail});}
function command(s,operation,args){
 requireThat(!s.pending&&s.sequence<48,"Pending command or step budget");
 const request={request_id:s.id+"-"+(++s.sequence),operation,args:copy(args)};
 s.pending=request;event(s,"submitted",{request_id:request.request_id,operation});
 return {task:s,request:copy(request)};
}
export function nextAgentStep(task){
 const s=copy(task);requireThat(!s.pending,"Reconcile pending request before advancing");
 switch(s.phase){
 case "create":return command(s,"iki.create",s.input);
 case "plan":return command(s,"iki.agent_plan",s.model);
 case "review":return command(s,"iki.agent_review",s.model);
 case "preview":{
  const c=s.cases[s.captures.length];requireThat(c,"No pending pose");
  return command(s,"iki.preview",{...s.model,pose:c.pose});
 }
 default:return {task:s,request:null};
 }
}
function validCases(cases){
 requireThat(Array.isArray(cases)&&cases.length>=1&&cases.length<=12,"Invalid pose plan");
 const names=new Set();
 for(const c of cases){
  requireThat(c&&typeof c.name==="string"&&/^[a-z0-9_]{1,40}$/.test(c.name)&&!names.has(c.name)&&c.pose&&typeof c.pose==="object"&&!Array.isArray(c.pose)&&Object.keys(c.pose).length<=32,"Invalid pose");
  names.add(c.name);for(const [id,v] of Object.entries(c.pose))requireThat(/^[A-Za-z0-9_.:-]{1,128}$/.test(id)&&Number.isFinite(v)&&Math.abs(v)<=100000,"Invalid pose value");
 }
 requireThat(cases[0].name==="neutral"&&Object.keys(cases[0].pose).length===0,"Missing neutral pose");
 return copy(cases);
}
function bind(b,m){requireThat(b.model_id===m.model_id&&b.model_sha256===m.sha256,"Model receipt conflict");}
function samePose(a,b){const keys=Object.keys(a??{}).sort();return !!a&&!!b&&keys.length===Object.keys(b).length&&keys.every(k=>a[k]===b[k]);}
export function acceptNativeReceipt(task,receipt){
 const s=copy(task),p=s.pending;requireThat(p&&receipt?.protocol==="sbr-avatar-local/1"&&receipt.source==="android-local"&&receipt.status==="ok"&&receipt.request_id===p.request_id&&receipt.operation===p.operation&&receipt.result,"Missing matching native success");
 const b=receipt.result;
 switch(p.operation){
 case "iki.create":
 case "iki.edit":{
  requireThat(b.active_model_changed===false&&b.render_ready===true&&b.storage==="split","Invalid split write receipt");
  if(p.operation==="iki.create")requireThat(b.source_sha256===s.input.source_sha256,"Source identity conflict");
  else requireThat(b.parent_model_id===s.model.model_id&&b.parent_sha256===s.model.sha256&&b.model_id!==s.model.model_id,"Parent identity conflict");
  s.model=modelRef(b);s.phase="plan";s.cases=[];s.captures=[];s.registry=[];s.geometry=null;delete s.reviewEvidence;delete s.planEvidence;break;
 }
 case "iki.agent_plan":{
  bind(b,s.model);requireThat(b.agent_protocol==="sbr-iki-agent/1"&&b.report?.ok===true&&b.report.protocol==="sbr-agent-review/1"&&b.report.visualReview==="required","Invalid plan receipt");
  s.cases=validCases(b.report.cases);
  s.planEvidence=copy(b.report);requireThat(new TextEncoder().encode(JSON.stringify(s.planEvidence)).length<=65536,"Plan evidence budget");
  const r=b.native_registry;
  s.registry=s.writeAllowed===true&&r?.split_write_negotiated===true&&r.publish_granted===true&&Array.isArray(r.edit_operations)?r.edit_operations.filter(x=>EDITS.has(x)||(r.advanced_rig_negotiated===true&&(ADVANCED_EDITS.has(x)||(r.detailed_rig_negotiated===true&&(DETAILED_EDITS.has(x)||(r.transfer_rig_negotiated===true&&(x==="keyform.transfer"||(r.template_rig_negotiated===true&&(["keyform.transfer_batch","keyform.create"].includes(x)||(r.pose_rig_negotiated===true&&(["parameter.create","keyform.create2d","keyform.pose_batch"].includes(x)||(r.physics_rig_negotiated===true&&x==="physics.tune_batch")))))))))))):[];
  s.phase="review";break;
 }
 case "iki.agent_review":
  bind(b,s.model);requireThat(b.report?.ok===true&&b.report.protocol==="sbr-agent-review/1"&&["passed","issues"].includes(b.report.geometry)&&Number.isSafeInteger(b.report.testedPoses)&&b.report.testedPoses>0&&b.report.visualReview==="required","Invalid review receipt");
  s.geometry=b.report.geometry;s.reviewEvidence=copy(b.report);requireThat(new TextEncoder().encode(JSON.stringify(s.reviewEvidence)).length<=65536,"Review evidence budget");s.phase="preview";break;
 case "iki.preview":{
  bind(b,s.model);
  requireThat(b.mime_type==="image/png"&&HASH.test(b.sha256)&&Number.isSafeInteger(b.total_bytes)&&b.total_bytes>0&&b.total_bytes<=2097152&&samePose(b.pose,p.args.pose),"Invalid preview receipt");
  // A receipt is not a visual judgement. The caller must assemble and hash
  // the actual PNG before recording evidence; no bytes are retained here.
  s.phase="image_required";s.image={name:s.cases[s.captures.length].name,sha256:b.sha256,bytes:b.total_bytes,request_id:p.request_id};break;
 }
 default:throw Error("Unexpected operation");
 }
 event(s,"native_completed",{request_id:p.request_id,operation:p.operation});s.pending=null;return s;
}
// Use only after the caller has read the complete actual PNG and independently verified its SHA-256.
export function recordVerifiedImage(task,{sha256,bytes}){
 const s=copy(task);requireThat(s.phase==="image_required"&&s.image?.sha256===sha256&&s.image.bytes===bytes,"Preview evidence conflict");
 s.captures.push(s.image);event(s,"image_verified",{name:s.image.name,sha256});delete s.image;
 s.phase=s.captures.length===s.cases.length?"visual_required":"preview";return s;
}
export function decideAgentReview(task,{accept,edits=[]}){
 const s=copy(task);requireThat(!s.pending&&s.phase==="visual_required"&&typeof accept==="boolean","Visual review incomplete");
 if(accept){requireThat(s.geometry==="passed"&&edits.length===0,"Geometry issues remain");s.phase="reviewed";event(s,"visual_accepted");return {task:s,request:null};}
 if(!edits.length||s.round>=2){s.phase="manual_review";event(s,"manual_review_required");return {task:s,request:null};}
 requireThat(s.writeAllowed===true&&Array.isArray(edits)&&edits.length<=16&&edits.every(e=>e&&s.registry.includes(e.type)),"Edit capability unavailable");
 requireThat(new TextEncoder().encode(JSON.stringify(edits)).length<=6000,"Edit budget");
 s.round++;s.phase="edit";return command(s,"iki.edit",{...s.model,edits});
}
// Explicit owner-directed recovery for an expired read, never a mutation.
 // The executor checks the original envelope expiry before using this.
export function abandonCreatorRead(task){
 const s=copy(task),p=s.pending;
 const readPhase={"iki.agent_plan":"plan","iki.agent_review":"review","iki.preview":"preview"};
 requireThat(p&&Object.hasOwn(readPhase,p.operation)&&s.phase===readPhase[p.operation]&&s.model,"Only a pending creator read may be abandoned");
 requireThat(s.sequence<48,"Step budget exhausted");
 event(s,"expired_read_abandoned",{request_id:p.request_id,operation:p.operation});
 s.pending=null;return s;
}
// For lost write acknowledgement: the existing ledger is authoritative.
// No new request ID for the uncertain original mutation.
export function reconcileAgentTask(task,checkpoint){
 const p=task.pending;requireThat(p&&WRITES.has(p.operation)&&checkpoint?.checkpoint_protocol==="sbr-iki-agent-checkpoint/1"&&checkpoint.original_request_id===p.request_id&&checkpoint.operation===p.operation&&checkpoint.retry_authorized===false,"Checkpoint identity conflict");
 if(checkpoint.state==="native_completed")return acceptNativeReceipt(task,checkpoint.native_receipt);
 requireThat(["uncertain","missing","expired"].includes(checkpoint.state),"Unknown checkpoint state");
 const s=copy(task);s.recovery=checkpoint.state;return s;
}
