package com.sbr.avatar;
import org.json.*;
public class HubQueueContractTest{
 static void check(boolean value){if(!value)throw new AssertionError();}
 static void reject(JSONObject v,String id)throws Exception{boolean rejected=false;try{HubQueueContract.lease(v,id,1000);}catch(Exception e){rejected=true;}check(rejected);}
 public static void main(String[] args)throws Exception{
  String id="device-qa",token="lease_abcdefghijklmnop";
  JSONObject health=new JSONObject().put("app_id","avatar").put("protocol","sbr-hub/1").put("installation_id",id).put("state","active");
  check(!HubQueueContract.supported(health,id));health.put("avatar_queue_protocol",HubQueueContract.CAPABILITY);check(HubQueueContract.supported(health,id));check(!HubQueueContract.supported(health,"other"));
  check(!HubQueueContract.creatorSupported(health,id));
  JSONObject independent=new JSONObject(health.toString()).put("avatar_iki_protocol","sbr-iki-editor/1");
  check(HubQueueContract.creatorSupported(independent,id)&&!HubQueueContract.legacyCreatorSupported(independent,id));
  check(!HubQueueContract.creatorSupported(independent,"other"));
  JSONObject directOnly=new JSONObject(health.toString()).put("avatar_direct_session_protocol",HubQueueContract.DIRECT_PROTOCOL).put("avatar_direct_enabled",true);
  check(HubQueueContract.creatorSupported(directOnly,id)&&!HubQueueContract.ikiEditorSupported(directOnly,id));
  for(String op:new String[]{"asset.append","asset.status","asset.release"}){
   check(HubQueueContract.operationSupported(independent,id,op));
   check(!HubQueueContract.operationSupported(independent,"other",op));
   check(!HubQueueContract.operationSupported(health,id,op));
   check(!HubQueueContract.operationSupported(directOnly,id,op));
  }
  JSONObject legacy=new JSONObject(health.toString()).put("avatar_creator_protocol",HubDraftCommands.CAPABILITY);
  check(HubQueueContract.operationSupported(legacy,id,"asset.append"));
  // Retirement is deliberate; both old-only and mixed capability cannot
  // activate a legacy draft engine on the new Android build.
  JSONObject mixed=new JSONObject(independent.toString()).put("avatar_creator_protocol",HubDraftCommands.CAPABILITY);
  for(String retired:new String[]{"draft.create_asset","draft.create","draft.create_image","draft.get","draft.layer","draft.mesh_inspect","draft.pose_inspect","draft.quality_inspect","draft.creator_plan","draft.patch_check","draft.preview_suite","draft.texture","draft.graph","draft.preview","draft.preview_read","draft.validate","draft.publish","draft.patch","draft.restore","draft.export","model.inspect"}){
   check(!HubQueueContract.operationSupported(legacy,id,retired));
   check(!HubQueueContract.operationSupported(mixed,id,retired));
  }
  check(HubQueueContract.operationSupported(mixed,id,"iki.create"));
  for(String assetOp:new String[]{"asset.append","asset.status","asset.release"})check(HubQueueContract.operationSupported(mixed,id,assetOp));
  check(!HubQueueContract.operationSupported(independent,id,"draft.create_asset"));
  check(HubQueueContract.operationSupported(independent,id,"iki.prepare_layers"));
  check(!HubQueueContract.operationSupported(legacy,id,"iki.create"));
  check(!HubQueueContract.operationSupported(directOnly,id,"iki.create"));
  check(HubQueueContract.operationSupported(health,id,"model.list"));
  check(!HubQueueContract.operationSupported(new JSONObject(independent.toString()).put("state","revoked"),id,"asset.release"));
  check(!HubQueueContract.creatorSupported(directOnly.put("avatar_direct_enabled",false),id));
  JSONObject reply=HubQueueContract.pollBody(id).put("state","empty");check(HubQueueContract.lease(reply,id,1000)==null);
  JSONObject req=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","qa-1").put("operation","model.list").put("expires_at",1100).put("args",new JSONObject());
  reply.put("state","leased").put("lease_id",token).put("request",req);
  HubQueueContract.Lease lease=HubQueueContract.lease(reply,id,1000);check(lease.request.id.equals("qa-1"));reject(reply,"wrong");
  reply.put("scope","avatar.write");reject(reply,id);reply.put("scope",HubQueueContract.SCOPE);
  req.put("operation","project.delete");reject(reply,id);req.put("operation","model.list");
  req.put("operation","iki.list").put("args",new JSONObject().put("offset",0));reject(reply,id);
  reply.put("scope",HubQueueContract.CREATOR);check(HubQueueContract.lease(reply,id,1000,HubQueueContract.CREATOR).request.op.equals("iki.list"));
  req.put("operation","asset.release").put("args",new JSONObject().put("sha256","a".repeat(64)));
  check(HubQueueContract.lease(reply,id,1000,HubQueueContract.CREATOR).request.op.equals("asset.release"));
  reply.put("scope",HubQueueContract.SCOPE);reject(reply,id);
  req.put("operation","model.list").put("args",new JSONObject());reply.put("scope",HubQueueContract.SCOPE);
  JSONObject failure=HubQueueContract.failure(lease),complete=HubQueueContract.completion(id,lease,failure);
  check(complete.getString("request_id").equals("qa-1"));check(!complete.toString().contains("token"));
  JSONObject ack=HubQueueContract.pollBody(id).put("request_id","qa-1").put("lease_id",token).put("state","completed");check(HubQueueContract.acknowledged(ack,id,lease));ack.put("lease_id","wrong");check(!HubQueueContract.acknowledged(ack,id,lease));
  JSONObject mutation=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","qa-iki").put("operation","iki.create").put("expires_at",1100).put("args",new JSONObject().put("source_sha256","a".repeat(64)));
  JSONObject offered=HubQueueContract.pollBody(id,HubQueueContract.CREATOR).put("state","leased").put("lease_id",token).put("request",mutation);
  HubQueueContract.Lease ml=HubQueueContract.lease(offered,id,1000,HubQueueContract.CREATOR);
  check(!HubQueueContract.mutationBeginSupported(health,id));
  health.put("avatar_iki_mutation_begin_protocol",HubQueueContract.MUTATION_BEGIN).put("permission_epoch",3).put("module_epoch",0);
  offered.put("mutation_begin_protocol",HubQueueContract.MUTATION_BEGIN).put("permission_epoch",3).put("module_epoch",0).put("request_sha256",HubReplayCache.fingerprint(ml.scope,ml.request));
  JSONObject binding=HubQueueContract.mutationBinding(offered,health,id,ml);
  String draftBinding=HubQueueContract.recoveryDraftBinding(id,ml.request,binding);
  check(MeshRevision.validHash(draftBinding));
  check(!draftBinding.equals(HubQueueContract.recoveryDraftBinding("other",ml.request,binding)));
  check(!draftBinding.equals(HubQueueContract.recoveryDraftBinding(id,ml.request,new JSONObject(binding.toString()).put("permission_epoch",4))));
  check(!draftBinding.equals(HubQueueContract.recoveryDraftBinding(id,ml.request,new JSONObject(binding.toString()).put("module_epoch",1))));
  check(!draftBinding.equals(HubQueueContract.recoveryDraftBinding(id,ml.request,new JSONObject(binding.toString()).put("lease_id","other_abcdefghijklmnop"))));
  JSONObject otherRequest=new JSONObject(mutation.toString()).put("request_id","qa-other");
  HubQueueContract.Lease otherCreate=HubQueueContract.lease(new JSONObject(offered.toString()).put("request",otherRequest),id,1000,HubQueueContract.CREATOR);
  check(!draftBinding.equals(HubQueueContract.recoveryDraftBinding(id,otherCreate.request,binding)));
  check(!HubQueueContract.recoveryDraftSupported(health,id));
  JSONObject begin=HubQueueContract.beginBody(id,ml,binding);
  check(HubQueueContract.beginAcknowledged(new JSONObject(begin.toString()).put("state","started"),id,ml,binding));
  check(!HubQueueContract.beginAcknowledged(new JSONObject(begin.toString()).put("state","started").put("lease_id","wrong"),id,ml,binding));
  check(!HubQueueContract.beginAcknowledged(new JSONObject(begin.toString()).put("state","started").put("permission_epoch",4),id,ml,binding));
  boolean mismatch=false;try{HubQueueContract.mutationBinding(new JSONObject(offered.toString()).put("request_sha256","b".repeat(64)),health,id,ml);}catch(Exception e){mismatch=true;}check(mismatch);
  String slot=HubModelSlot.derive(id,"qa-iki");
  check(slot.equals("SBR Job e294a2ccb80d725ac40e3ebca1747a9de9649eee229e3f02a95197d3633575c2.sbrmesh3"));
  check(HubQueueContract.modelSlot(health,id,ml)==null);
  JSONObject slotted=new JSONObject(mutation.toString());slotted.getJSONObject("args").put("model_slot",slot);
  HubQueueContract.Lease scoped=HubQueueContract.lease(new JSONObject(offered.toString()).put("request",slotted),id,1000,HubQueueContract.CREATOR);
  boolean noCapability=false;try{HubQueueContract.modelSlot(health,id,scoped);}catch(java.io.IOException e){noCapability=true;}check(noCapability);
  health.put("avatar_iki_model_slot_protocol",HubModelSlot.PROTOCOL);
  check(slot.equals(HubQueueContract.modelSlot(health,id,scoped)));
  check(!HubReplayCache.fingerprint(ml.scope,ml.request).equals(HubReplayCache.fingerprint(scoped.scope,scoped.request)));
  boolean missing=false;try{HubQueueContract.modelSlot(health,id,ml);}catch(java.io.IOException e){missing=true;}check(missing);
  JSONObject wrong=new JSONObject(slotted.toString());wrong.getJSONObject("args").put("model_slot",HubModelSlot.derive(id,"other-request"));
  HubQueueContract.Lease wrongLease=HubQueueContract.lease(new JSONObject(offered.toString()).put("request",wrong),id,1000,HubQueueContract.CREATOR);
  boolean wrongSlot=false;try{HubQueueContract.modelSlot(health,id,wrongLease);}catch(java.io.IOException e){wrongSlot=true;}check(wrongSlot);
  JSONObject checkpoint=new JSONObject().put("original",mutation);check(HubLocalCommands.checkpointOriginal(checkpoint).id.equals("qa-iki"));
  JSONObject recoveryArgs=new JSONObject(checkpoint.toString()).put("recovery_review_sha256","c".repeat(64));
  check(HubLocalCommands.checkpointOriginal(recoveryArgs).id.equals("qa-iki"));
  for(JSONObject invalid:new JSONObject[]{new JSONObject(recoveryArgs.toString()).put("abort",true),new JSONObject(recoveryArgs.toString()).put("recovery_review_sha256","bad"),new JSONObject(recoveryArgs.toString()).put("original",new JSONObject(mutation.toString()).put("operation","iki.edit"))}){
   boolean refused=false;try{HubLocalCommands.checkpointOriginal(invalid);}catch(Exception e){refused=true;}check(refused);
  }
  JSONObject recoveryHealth=new JSONObject(health.toString()).put("avatar_iki_protocol","sbr-iki-editor/1").put("avatar_iki_agent_protocol",HubLocalCommands.AGENT_PROTOCOL).put("avatar_iki_agent_checkpoint_protocol",HubQueueContract.CHECKPOINT_V2).put("avatar_iki_recovery_draft_protocol",HubQueueContract.RECOVERY_DRAFT);
  check(HubQueueContract.recoveryDraftSupported(recoveryHealth,id));check(!HubQueueContract.recoveryReviewSupported(recoveryHealth,id));
  recoveryHealth.put("avatar_iki_recovery_review_protocol",HubQueueContract.RECOVERY_REVIEW);
  check(HubQueueContract.recoveryReviewSupported(recoveryHealth,id));check(!HubQueueContract.recoveryReviewSupported(recoveryHealth,"other"));
  check(!HubQueueContract.recoveryVisualPreviewSupported(recoveryHealth,id));
  recoveryHealth.put("avatar_iki_recovery_visual_preview_protocol",HubQueueContract.RECOVERY_VISUAL_PREVIEW);
  check(HubQueueContract.recoveryVisualPreviewSupported(recoveryHealth,id));check(!HubQueueContract.recoveryVisualPreviewSupported(recoveryHealth,"other"));
  JSONObject visual=new JSONObject().put("pose",new JSONObject().put("ParamAngleX",15));
  JSONObject visualArgs=new JSONObject(recoveryArgs.toString()).put("recovery_visual_preview",visual);
  check(HubLocalCommands.checkpointOriginal(visualArgs).id.equals("qa-iki"));
  JSONObject chunk=new JSONObject().put("preview_sha256","a".repeat(64)).put("offset",24000);
  check(HubLocalCommands.checkpointOriginal(new JSONObject(visualArgs.toString()).put("recovery_visual_preview",chunk)).id.equals("qa-iki"));
  for(JSONObject invalid:new JSONObject[]{new JSONObject(visualArgs.toString()).put("abort",true),new JSONObject(visualArgs.toString()).put("recovery_repair_preview",new JSONObject()),new JSONObject(checkpoint.toString()).put("recovery_visual_preview",visual),new JSONObject(visualArgs.toString()).put("recovery_visual_preview",new JSONObject(chunk.toString()).put("pose",new JSONObject())),new JSONObject(visualArgs.toString()).put("recovery_visual_preview",new JSONObject(chunk.toString()).put("offset",-1)),new JSONObject(visualArgs.toString()).put("recovery_visual_preview",new JSONObject().put("pose",new JSONObject().put("ParamAngleX",100001)))}){
   boolean refused=false;try{HubLocalCommands.checkpointOriginal(invalid);}catch(Exception e){refused=true;}check(refused);
  }
  JSONObject fold=new JSONObject().put("type","keyform.repair_local").put("id","recovery_fixture").put("parameter","SbrRecoveryProof");
  JSONObject previewArgs=new JSONObject(recoveryArgs.toString()).put("recovery_repair_preview",fold);
  check(HubLocalCommands.checkpointOriginal(previewArgs).id.equals("qa-iki"));
  for(JSONObject invalid:new JSONObject[]{new JSONObject(previewArgs.toString()).put("abort",true),new JSONObject(previewArgs.toString()).put("recovery_repair_preview",new JSONObject(fold.toString()).put("apply",true)),new JSONObject(previewArgs.toString()).put("recovery_repair_preview",new JSONObject(fold.toString()).put("type","mesh.point")),new JSONObject(checkpoint.toString()).put("recovery_repair_preview",fold)}){
   boolean refused=false;try{HubLocalCommands.checkpointOriginal(invalid);}catch(Exception e){refused=true;}check(refused);
  }
  check(!HubQueueContract.recoveryRepairPreviewSupported(recoveryHealth,id));
  recoveryHealth.put("avatar_iki_agent_write_protocol",HubLocalCommands.AGENT_WRITE_PROTOCOL).put("avatar_iki_fold_repair_protocol",HubLocalCommands.FOLD_REPAIR_PROTOCOL).put("avatar_iki_recovery_repair_preview_protocol",HubQueueContract.RECOVERY_REPAIR_PREVIEW);
  check(HubQueueContract.recoveryRepairPreviewSupported(recoveryHealth,id));check(!HubQueueContract.recoveryRepairPreviewSupported(recoveryHealth,"other"));
  check(!HubQueueContract.operationSupported(recoveryHealth,id,"iki.recovery_repair"));
  recoveryHealth.put("avatar_iki_recovery_repair_protocol",HubQueueContract.RECOVERY_REPAIR);
  check(HubQueueContract.operationSupported(recoveryHealth,id,"iki.recovery_repair"));
  check(!HubQueueContract.operationSupported(recoveryHealth,"other","iki.recovery_repair"));
  JSONObject repairArgs=new JSONObject().put("original",mutation).put("draft_sha256","c".repeat(64)).put("edit",fold);
  JSONObject repairRequest=new JSONObject(mutation.toString()).put("operation","iki.recovery_repair").put("request_id","repair-qa").put("args",repairArgs);
  check(HubLocalCommands.parse(repairRequest.toString(),1000).op.equals("iki.recovery_repair"));
  check(HubLocalCommands.checkpointOriginal(new JSONObject().put("original",repairRequest)).op.equals("iki.recovery_repair"));
  for(JSONObject invalid:new JSONObject[]{new JSONObject(repairRequest.toString()).put("request_id",mutation.getString("request_id")),new JSONObject(repairRequest.toString()).put("args",new JSONObject(repairArgs.toString()).put("draft_sha256","bad")),new JSONObject(repairRequest.toString()).put("args",new JSONObject(repairArgs.toString()).put("edit",new JSONObject(fold.toString()).put("apply",true)))}){boolean refused=false;try{HubLocalCommands.parse(invalid.toString(),1000);}catch(Exception e){refused=true;}check(refused);}
  check(HubLocalCommands.ikiRequiresPublish("iki.recovery_repair")&&!HubLocalCommands.ikiWritesModel("iki.recovery_repair"));
  JSONObject publishArgs=new JSONObject().put("original",slotted).put("draft_sha256","c".repeat(64)).put("visual_review_sha256","c".repeat(64)).put("model_slot",slot);
  JSONObject publishRequest=new JSONObject(mutation.toString()).put("operation","iki.recovery_publish").put("request_id","publish-qa").put("args",publishArgs);
  check(HubLocalCommands.parse(publishRequest.toString(),1000).op.equals("iki.recovery_publish"));
  check(HubLocalCommands.ikiRequiresPublish("iki.recovery_publish"));
  check(!HubQueueContract.operationSupported(recoveryHealth,id,"iki.recovery_publish"));
  recoveryHealth.put("avatar_iki_recovery_publish_protocol",HubQueueContract.RECOVERY_PUBLISH);
  check(HubQueueContract.operationSupported(recoveryHealth,id,"iki.recovery_publish"));
  HubQueueContract.Lease publishLease=HubQueueContract.lease(new JSONObject(offered.toString()).put("request",publishRequest),id,1000,HubQueueContract.CREATOR);
  check(slot.equals(HubQueueContract.modelSlot(recoveryHealth,id,publishLease)));
  for(JSONObject invalid:new JSONObject[]{new JSONObject(publishRequest.toString()).put("request_id",slotted.getString("request_id")),new JSONObject(publishRequest.toString()).put("args",new JSONObject(publishArgs.toString()).put("visual_review_sha256","d".repeat(64))),new JSONObject(publishRequest.toString()).put("args",new JSONObject(publishArgs.toString()).put("original",mutation)),new JSONObject(publishRequest.toString()).put("args",new JSONObject(publishArgs.toString()).put("model_slot",HubModelSlot.derive(id,"publish-qa")))}){
   boolean refused=false;try{HubLocalCommands.parse(invalid.toString(),1000);}catch(Exception e){refused=true;}check(refused);
  }
  JSONObject editorIdentity=new JSONObject().put("session","test-session").put("revision",4);
  JSONObject proof=new JSONObject().put("ok",true).put("localOnly",true).put("protocol","sbr-agent-review/1").put("operation","keyform.repair_local").put("session","test-session").put("revision",4).put("applied",false).put("id","recovery_fixture").put("parameter","SbrRecoveryProof").put("before",new JSONObject().put("issues",1).put("testedPoses",9)).put("after",new JSONObject().put("issues",0).put("testedPoses",9)).put("visualReview","required");
  HubLocalCommands.validateFoldRepairReceipt(fold,editorIdentity,proof,false);
  HubLocalCommands.validateFoldRepairReceipt(fold,editorIdentity,new JSONObject(proof.toString()).put("applied",true).put("revision",5),true);
  for(JSONObject bad:new JSONObject[]{new JSONObject(proof.toString()).put("applied",true),new JSONObject(proof.toString()).put("applied",JSONObject.NULL),new JSONObject(proof.toString()).put("revision",5),new JSONObject(proof.toString()).put("session","different"),new JSONObject(proof.toString()).put("parameter","different"),new JSONObject(proof.toString()).put("after",new JSONObject().put("issues",1).put("testedPoses",9))}){
   boolean refused=false;try{HubLocalCommands.validateFoldRepairReceipt(fold,editorIdentity,bad,false);}catch(Exception e){refused=true;}check(refused);
  }
  check(HubLocalCommands.checkpointOriginal(new JSONObject().put("original",slotted)).args.getString("model_slot").equals(slot));
  health.put("avatar_iki_agent_checkpoint_protocol",HubQueueContract.CHECKPOINT_V2).put("avatar_iki_scoped_abort_protocol","sbr-iki-scoped-abort/1");
  check(!HubQueueContract.scopedAbortSupported(health,id));
  health.put("avatar_iki_scoped_abort_protocol",HubQueueContract.SCOPED_ABORT);
  JSONObject readReq=new JSONObject(mutation.toString()).put("request_id","checkpoint-read").put("operation","iki.agent_checkpoint").put("expires_at",1300).put("args",new JSONObject().put("original",slotted));
  JSONObject readReply=HubQueueContract.pollBody(id,HubQueueContract.CREATOR).put("state","leased").put("lease_id","lease_checkpoint_123456").put("request",readReq);
  HubQueueContract.Lease readLease=HubQueueContract.lease(readReply,id,1150,HubQueueContract.CREATOR);
  check(HubQueueContract.abortAuthorization(readReply,health,id,readLease,scoped.request,1150)==null);
  JSONObject abortReq=new JSONObject(readReq.toString()).put("request_id","checkpoint-abort");abortReq.getJSONObject("args").put("abort",true);
  JSONObject abortReply=new JSONObject(readReply.toString()).put("request",abortReq);
  HubQueueContract.Lease abortLease=HubQueueContract.lease(abortReply,id,1150,HubQueueContract.CREATOR);
  JSONObject auth=new JSONObject().put("protocol",HubQueueContract.SCOPED_ABORT).put("installation_id",id).put("scope",HubQueueContract.CREATOR).put("checkpoint_request_id",abortLease.request.id).put("checkpoint_lease_id",abortLease.id).put("original_request_id",scoped.request.id).put("original_lease_id",scoped.id).put("request_sha256",HubReplayCache.fingerprint(scoped.scope,scoped.request)).put("permission_epoch",3).put("module_epoch",0).put("model_slot",slot).put("expires_at",1300).put("review_sha256","c".repeat(64));
  abortReply.put("scoped_abort_authorization",auth);
  check(HubQueueContract.abortAuthorization(abortReply,health,id,abortLease,scoped.request,1150)!=null);
  for(String field:new String[]{"installation_id","scope","checkpoint_request_id","checkpoint_lease_id","original_request_id","original_lease_id","request_sha256","model_slot","review_sha256","protocol"}){
   JSONObject bad=new JSONObject(abortReply.toString());bad.getJSONObject("scoped_abort_authorization").put(field,"wrong");
   boolean rejected=false;try{HubQueueContract.abortAuthorization(bad,health,id,abortLease,scoped.request,1150);}catch(Exception e){rejected=true;}check(rejected);
  }
  for(String field:new String[]{"permission_epoch","module_epoch","expires_at"}){
   JSONObject bad=new JSONObject(abortReply.toString());bad.getJSONObject("scoped_abort_authorization").put(field,99);
   boolean rejected=false;try{HubQueueContract.abortAuthorization(bad,health,id,abortLease,scoped.request,1150);}catch(Exception e){rejected=true;}check(rejected);
  }
  boolean absent=false;try{HubQueueContract.abortAuthorization(readReply,health,id,abortLease,scoped.request,1150);}catch(Exception e){absent=true;}check(absent);
  boolean unexpected=false;try{HubQueueContract.abortAuthorization(abortReply,health,id,readLease,scoped.request,1150);}catch(Exception e){unexpected=true;}check(unexpected);
  boolean expired=false;try{HubQueueContract.abortAuthorization(abortReply,health,id,abortLease,scoped.request,1300);}catch(Exception e){expired=true;}check(expired);
  JSONObject argsPrepare=new JSONObject().put("canvas",new JSONObject().put("width",16).put("height",16)).put("layers",new JSONArray().put(new JSONObject().put("name","face.png").put("sha256","a".repeat(64)).put("x",0).put("y",0).put("width",16).put("height",16)));
  JSONObject prep=new JSONObject(mutation.toString()).put("operation","iki.prepare_layers").put("request_id","prepare-late").put("args",argsPrepare);
  HubQueueContract.Lease pl=HubQueueContract.lease(HubQueueContract.pollBody(id,HubQueueContract.CREATOR).put("state","leased").put("lease_id",token).put("request",prep),id,1000,HubQueueContract.CREATOR);
  JSONObject success=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("source","android-local").put("request_id",pl.request.id).put("operation",pl.request.op).put("status","ok").put("result",new JSONObject());
  check(!HubQueueContract.latePrepareReceiptAllowed(health,id,pl,success,1101));
  health.put("avatar_iki_late_prepare_receipt_protocol",HubQueueContract.LATE_PREPARE_RECEIPT);
  check(HubQueueContract.latePrepareReceiptAllowed(health,id,pl,success,1101));
  check(!HubQueueContract.latePrepareReceiptAllowed(health,"other",pl,success,1101));
  check(!HubQueueContract.latePrepareReceiptAllowed(health,id,pl,success,1100+HubReplayCache.DURABLE_GRACE));
  check(!HubQueueContract.latePrepareReceiptAllowed(health,id,pl,new JSONObject(success.toString()).put("status","error"),1101));
  check(!HubQueueContract.latePrepareReceiptAllowed(health,id,ml,success,1101));
  System.out.println("Avatar queue negotiation, scope, lease and receipt guards passed");
 }
}
