package com.sbr.avatar;
import java.io.IOException;
import org.json.*;
/** New negotiated queue contract. No server support assumed. */
final class HubQueueContract {
 static final String CAPABILITY="sbr-avatar-queue/1",SCOPE="avatar.read",CREATOR="avatar.creator";
 static final String DIRECT_PROTOCOL="sbr-avatar-direct-session/1";
 static final String MUTATION_BEGIN="sbr-iki-mutation-begin/1",CHECKPOINT_V2="sbr-iki-agent-checkpoint/2";
 static final String SCOPED_ABORT="sbr-iki-scoped-abort/2";
 static final String RECOVERY_DRAFT="sbr-iki-recovery-draft/1";
 static boolean recoveryDraftSupported(JSONObject health,String installation){
  return mutationBeginSupported(health,installation)&&CHECKPOINT_V2.equals(health.optString("avatar_iki_agent_checkpoint_protocol"))&&RECOVERY_DRAFT.equals(health.optString("avatar_iki_recovery_draft_protocol"))&&HubLocalCommands.ikiAgentCheckpointSupported(health,installation);
 }
 static final String RECOVERY_REVIEW="sbr-iki-recovery-review/1";
 static boolean recoveryReviewSupported(JSONObject health,String installation){
  return recoveryDraftSupported(health,installation)&&RECOVERY_REVIEW.equals(health.optString("avatar_iki_recovery_review_protocol"));
 }
 static final String RECOVERY_REPAIR_PREVIEW="sbr-iki-recovery-repair-preview/1";
 static boolean recoveryRepairPreviewSupported(JSONObject health,String installation){
  return recoveryReviewSupported(health,installation)&&HubLocalCommands.ikiFoldRepairSupported(health,installation)&&RECOVERY_REPAIR_PREVIEW.equals(health.optString("avatar_iki_recovery_repair_preview_protocol"));
 }
 static final String RECOVERY_REPAIR="sbr-iki-recovery-repair/1";
 static boolean recoveryRepairSupported(JSONObject health,String installation){
  return recoveryRepairPreviewSupported(health,installation)&&RECOVERY_REPAIR.equals(health.optString("avatar_iki_recovery_repair_protocol"));
 }
 static final String RECOVERY_VISUAL_PREVIEW="sbr-iki-recovery-visual-preview/1";
 static boolean recoveryVisualPreviewSupported(JSONObject health,String installation){
  return recoveryReviewSupported(health,installation)&&RECOVERY_VISUAL_PREVIEW.equals(health.optString("avatar_iki_recovery_visual_preview_protocol"));
 }
 static final String RECOVERY_PUBLISH="sbr-iki-recovery-publish/1";
 static boolean recoveryPublishSupported(JSONObject health,String installation){
  return recoveryVisualPreviewSupported(health,installation)&&HubLocalCommands.ikiAgentWriteSupported(health,installation)&&HubModelSlot.PROTOCOL.equals(health.optString("avatar_iki_model_slot_protocol"))&&RECOVERY_PUBLISH.equals(health.optString("avatar_iki_recovery_publish_protocol"));
 }
 static String recoveryDraftBinding(String installation,HubLocalCommands.Request original,JSONObject binding)throws Exception{
  if(!"iki.create".equals(original.op)||installation==null||installation.isEmpty()||!MeshRevision.validHash(original.args.getString("source_sha256")))throw new IOException("Recovery Create identity");
  String fingerprint=HubReplayCache.fingerprint(CREATOR,original);
  validateMutationBinding(binding,fingerprint);
  // JSON tuple avoids ambiguous delimiter concatenation. No raw identity
  // or lease credential is added to the private draft pointer.
  return MeshRevision.hash(new JSONArray().put(RECOVERY_DRAFT).put(installation).put(original.id).put(fingerprint).put(binding.getString("lease_id")).put(epoch(binding,"permission_epoch")).put(epoch(binding,"module_epoch")).toString());
 }
 static final String DISK_CAPACITY="sbr-iki-disk-capacity/1",NATIVE_READINESS="sbr-iki-native-readiness/1";
 static boolean diskCapacitySupported(JSONObject health,String installation){return HubLocalCommands.ikiCapacitySupported(health,installation)&&DISK_CAPACITY.equals(health.optString("avatar_iki_disk_capacity_protocol"));}
 static boolean nativeReadinessSupported(JSONObject health,String installation){return HubLocalCommands.ikiAgentSupported(health,installation)&&NATIVE_READINESS.equals(health.optString("avatar_iki_native_readiness_protocol"));}
 static boolean scopedAbortSupported(JSONObject health,String installation){return mutationBeginSupported(health,installation)&&HubModelSlot.PROTOCOL.equals(health.optString("avatar_iki_model_slot_protocol"))&&SCOPED_ABORT.equals(health.optString("avatar_iki_scoped_abort_protocol"));}
 /** Health is support only; the exact authenticated queue lease must carry owner-reviewed authorization. */
 static final class AbortAuthorization {
  final String installation,originalId,originalLease,fingerprint,slot,checkpointId,checkpointLease,review;
  final long permission,module,expires;
  private AbortAuthorization(JSONObject a)throws Exception{
   installation=a.getString("installation_id");originalId=a.getString("original_request_id");originalLease=a.getString("original_lease_id");fingerprint=a.getString("request_sha256");slot=a.getString("model_slot");
   checkpointId=a.getString("checkpoint_request_id");checkpointLease=a.getString("checkpoint_lease_id");review=a.getString("review_sha256");
   permission=epoch(a,"permission_epoch");module=epoch(a,"module_epoch");expires=epoch(a,"expires_at");
  }
  boolean matches(String device,String scope,HubLocalCommands.Request original,JSONObject binding,long now)throws Exception{
   return installation.equals(device)&&CREATOR.equals(scope)&&originalId.equals(original.id)&&now>=original.expires&&now<expires&&permission==epoch(binding,"permission_epoch")&&module==epoch(binding,"module_epoch")&&originalLease.equals(binding.getString("lease_id"))&&fingerprint.equals(binding.getString("request_sha256"))&&slot.equals(original.args.optString("model_slot"))&&slot.equals(HubModelSlot.derive(device,original.id));
  }
  JSONObject evidence()throws Exception{return new JSONObject().put("checkpoint_request_id",checkpointId).put("checkpoint_lease_id",checkpointLease).put("review_sha256",review);}
 }
 static AbortAuthorization abortAuthorization(JSONObject reply,JSONObject health,String installation,Lease checkpoint,HubLocalCommands.Request original,long now)throws Exception{
  boolean requested=Boolean.TRUE.equals(checkpoint.request.args.opt("abort"));
  if(!requested){if(reply.has("scoped_abort_authorization"))throw new IOException("Unexpected abort authorization");return null;}
  if(!scopedAbortSupported(health,installation)||!CHECKPOINT_V2.equals(health.optString("avatar_iki_agent_checkpoint_protocol"))||!CREATOR.equals(checkpoint.scope)||!"iki.agent_checkpoint".equals(checkpoint.request.op)||!HubLocalCommands.ikiWritesModel(original.op)||!original.args.has("model_slot"))throw new IOException("Scoped abort not negotiated");
  JSONObject a=reply.getJSONObject("scoped_abort_authorization");
  HubLocalCommands.keys(a,"protocol","installation_id","scope","checkpoint_request_id","checkpoint_lease_id","original_request_id","original_lease_id","request_sha256","permission_epoch","module_epoch","model_slot","expires_at","review_sha256");
  AbortAuthorization auth=new AbortAuthorization(a);
  if(!SCOPED_ABORT.equals(a.getString("protocol"))||!installation.equals(auth.installation)||!CREATOR.equals(a.getString("scope"))||!checkpoint.request.id.equals(auth.checkpointId)||!checkpoint.id.equals(auth.checkpointLease)||!original.id.equals(auth.originalId)||original.id.equals(auth.checkpointId)||!auth.originalLease.matches("[A-Za-z0-9_-]{20,128}")||auth.originalLease.equals(auth.checkpointLease)||!HubReplayCache.fingerprint(checkpoint.scope,original).equals(auth.fingerprint)||!HubModelSlot.derive(installation,original.id).equals(auth.slot)||!auth.slot.equals(original.args.getString("model_slot"))||auth.slot.equals(original.args.optString("model_id"))||!MeshRevision.validHash(auth.review)||auth.permission!=epoch(health,"permission_epoch")||auth.module!=epoch(health,"module_epoch")||auth.expires!=checkpoint.request.expires||now<original.expires||now>=auth.expires||now-original.expires>=HubReplayCache.DURABLE_GRACE)throw new IOException("Scoped abort binding");
  return auth;
 }
 static boolean mutationBeginSupported(JSONObject health,String installation){
  return health!=null&&supported(health,installation)&&MUTATION_BEGIN.equals(health.optString("avatar_iki_mutation_begin_protocol"));
 }
 /** Slot is part of exact native args, hence the existing durable fingerprint.
  * Old unscoped checkpoints remain readable; never downgrade a scoped write. */
 static String modelSlot(JSONObject health,String installation,Lease lease)throws Exception{
  if(HubLocalCommands.ikiPublishesRecovery(lease.request.op)){
   if(!recoveryPublishSupported(health,installation)||!CREATOR.equals(lease.scope))throw new IOException("Recovery publication not negotiated");
   HubLocalCommands.Request original=HubLocalCommands.recoveryPublishOriginal(lease.request.args);
   String expected=HubModelSlot.derive(installation,original.id);
   if(!expected.equals(lease.request.args.getString("model_slot")))throw new IOException("Recovery publication slot mismatch");
   return expected;
  }
  if(!HubLocalCommands.ikiWritesModel(lease.request.op))return null;
  boolean negotiated=mutationBeginSupported(health,installation)&&HubModelSlot.PROTOCOL.equals(health.optString("avatar_iki_model_slot_protocol"));
  if(!lease.request.args.has("model_slot")){if(negotiated)throw new IOException("Negotiated model slot required");return null;}
  if(!negotiated||!CREATOR.equals(lease.scope))throw new IOException("Model slot not negotiated");
  String expected=HubModelSlot.derive(installation,lease.request.id);
  if(!expected.equals(lease.request.args.getString("model_slot"))||expected.equals(lease.request.args.optString("model_id")))throw new IOException("Model slot binding mismatch");
  return expected;
 }
 static final String LATE_PREPARE_RECEIPT="sbr-iki-late-prepare-receipt/1";
 static boolean latePrepareReceiptAllowed(JSONObject health,String installation,Lease lease,JSONObject result,long now){
  return mutationBeginSupported(health,installation)&&LATE_PREPARE_RECEIPT.equals(health.optString("avatar_iki_late_prepare_receipt_protocol"))&&CREATOR.equals(lease.scope)&&"iki.prepare_layers".equals(lease.request.op)&&lease.request.args.has("canvas")&&"ok".equals(result.optString("status"))&&lease.request.id.equals(result.optString("request_id"))&&lease.request.op.equals(result.optString("operation"))&&"android-local".equals(result.optString("source"))&&HubLocalCommands.PROTOCOL.equals(result.optString("protocol"))&&now>=lease.request.expires&&now-lease.request.expires<HubReplayCache.DURABLE_GRACE;
 }
 static long epoch(JSONObject value,String field)throws Exception{
  Object v=value.get(field);if(!(v instanceof Integer)&&!(v instanceof Long))throw new IOException("Mutation epoch");
  long n=((Number)v).longValue();if(n<0||n>9007199254740991L)throw new IOException("Mutation epoch");return n;
 }
 static void validateMutationBinding(JSONObject binding,String fingerprint)throws Exception{
  if(binding.length()!=4||!MeshRevision.validHash(fingerprint)||!fingerprint.equals(binding.getString("request_sha256"))||!binding.getString("lease_id").matches("[A-Za-z0-9_-]{20,128}"))throw new IOException("Mutation binding");
  epoch(binding,"permission_epoch");epoch(binding,"module_epoch");
 }
 static JSONObject mutationBinding(JSONObject reply,JSONObject health,String installation,Lease lease)throws Exception{
  if(!mutationBeginSupported(health,installation)||!HubReplayCache.durableOperation(lease.request.op)||!CREATOR.equals(lease.scope)||!MUTATION_BEGIN.equals(reply.optString("mutation_begin_protocol")))throw new IOException("Mutation begin not negotiated");
  modelSlot(health,installation,lease);
  long permission=epoch(reply,"permission_epoch"),module=epoch(reply,"module_epoch");
  if(permission!=epoch(health,"permission_epoch")||module!=epoch(health,"module_epoch"))throw new IOException("Mutation epoch changed");
  JSONObject binding=new JSONObject().put("lease_id",lease.id).put("permission_epoch",permission).put("module_epoch",module).put("request_sha256",reply.getString("request_sha256"));
  validateMutationBinding(binding,HubReplayCache.fingerprint(lease.scope,lease.request));return binding;
 }
 static JSONObject beginBody(String installation,Lease lease,JSONObject binding)throws Exception{
  validateMutationBinding(binding,HubReplayCache.fingerprint(lease.scope,lease.request));
  if(!CREATOR.equals(lease.scope)||!lease.id.equals(binding.getString("lease_id"))||!HubReplayCache.durableOperation(lease.request.op))throw new IOException("Mutation lease binding");
  return pollBody(installation,lease.scope).put("mutation_begin_protocol",MUTATION_BEGIN).put("lease_id",lease.id).put("request_id",lease.request.id).put("permission_epoch",binding.getLong("permission_epoch")).put("module_epoch",binding.getLong("module_epoch")).put("request_sha256",binding.getString("request_sha256"));
 }
 static boolean beginAcknowledged(JSONObject reply,String installation,Lease lease,JSONObject binding)throws Exception{
  return CAPABILITY.equals(reply.optString("protocol"))&&MUTATION_BEGIN.equals(reply.optString("mutation_begin_protocol"))&&installation.equals(reply.optString("installation_id"))&&lease.scope.equals(reply.optString("scope"))&&lease.id.equals(reply.optString("lease_id"))&&lease.request.id.equals(reply.optString("request_id"))&&"started".equals(reply.optString("state"))&&binding.getString("request_sha256").equals(reply.optString("request_sha256"))&&epoch(reply,"permission_epoch")==binding.getLong("permission_epoch")&&epoch(reply,"module_epoch")==binding.getLong("module_epoch");
 }
 static boolean supported(JSONObject health,String installation){
  return "active".equals(health.optString("state",health.optString("status","")))&&"avatar".equals(health.optString("app_id"))&&installation.equals(health.optString("installation_id"))&&"sbr-hub/1".equals(health.optString("protocol"))&&CAPABILITY.equals(health.optString("avatar_queue_protocol"));
 }
 // Creator scope is shared by independently negotiated wire contracts.
 static boolean legacyCreatorSupported(JSONObject health,String installation){
  return health!=null&&supported(health,installation)&&HubDraftCommands.CAPABILITY.equals(health.optString("avatar_creator_protocol"));
 }
 static boolean ikiEditorSupported(JSONObject health,String installation){
  return health!=null&&supported(health,installation)&&"sbr-iki-editor/1".equals(health.optString("avatar_iki_protocol"));
 }
 static boolean directSupported(JSONObject health,String installation){
  return health!=null&&supported(health,installation)&&DIRECT_PROTOCOL.equals(health.optString("avatar_direct_session_protocol"))&&Boolean.TRUE.equals(health.opt("avatar_direct_enabled"));
 }
 static boolean creatorSupported(JSONObject health,String installation){
  return legacyCreatorSupported(health,installation)||ikiEditorSupported(health,installation)||directSupported(health,installation);
 }
 /** Shared inbox commands are part of the existing Iki source workflow as
  * well as legacy Draft. Direct alone does not advertise the chunk contract.
  * Scope, actual request validation and per-operation capability checks remain
  * independent; no capability is inferred from an APK version. */
 static boolean operationSupported(JSONObject health,String installation,String op){
  if(health==null||!supported(health,installation)||op==null)return false;
  if("asset.append".equals(op)||"asset.status".equals(op)||"asset.release".equals(op))
   return legacyCreatorSupported(health,installation)||ikiEditorSupported(health,installation);
  // Legacy Draft requests remain parseable for a bound failure receipt,
  // but no longer execute on the installed Iki runtime.
  if(HubDraftCommands.allowed(op)||"model.inspect".equals(op))return false;
  if("iki.integrated_review".equals(op))return HubLocalCommands.ikiIntegratedReviewSupported(health,installation);
  if("iki.preview_batch".equals(op))return HubLocalCommands.ikiPreviewBatchSupported(health,installation);
  if("iki.inbox_status".equals(op))return HubLocalCommands.ikiInboxBatchSupported(health,installation);
  if(HubLocalCommands.ikiWritesRecovery(op))return recoveryRepairSupported(health,installation);
  if(HubLocalCommands.ikiPublishesRecovery(op))return recoveryPublishSupported(health,installation);
  if(HubLocalCommands.ikiOperation(op))return ikiEditorSupported(health,installation);
  return true; // Existing non-creator operations are checked by the parser.
 }
 static JSONObject pollBody(String installation)throws Exception{return pollBody(installation,SCOPE);}
 static JSONObject pollBody(String installation,String scope)throws Exception{if(!SCOPE.equals(scope)&&!CREATOR.equals(scope))throw new IOException("Invalid scope");return new JSONObject().put("protocol",CAPABILITY).put("installation_id",installation).put("scope",scope);}
 static JSONObject directPollBody(String installation,String scope,boolean recovery)throws Exception{
  if(!CREATOR.equals(scope))throw new IOException("Direct creator scope required");
  JSONObject body=pollBody(installation,scope).put("direct_protocol",DIRECT_PROTOCOL);
  if(recovery)body.put("recovery_only",true);
  return body;
 }
 static final class Lease {
  final String id,scope;final HubLocalCommands.Request request;
  Lease(String i,HubLocalCommands.Request r,String s){id=i;request=r;scope=s;}
 }
 static Lease lease(JSONObject reply,String installation,long now)throws Exception{return lease(reply,installation,now,SCOPE);}
 static Lease lease(JSONObject reply,String installation,long now,String scope)throws Exception{
  if(!CAPABILITY.equals(reply.optString("protocol"))||!installation.equals(reply.optString("installation_id"))||!scope.equals(reply.optString("scope")))throw new IOException("Wrong queue binding");
  if("empty".equals(reply.optString("state"))){if(reply.has("request")||reply.has("lease_id"))throw new IOException("Unexpected command");return null;}
  if(!"leased".equals(reply.optString("state")))throw new IOException("Queue state");
  Object value=reply.get("lease_id");if(!(value instanceof String)||!((String)value).matches("[A-Za-z0-9_-]{20,128}"))throw new IOException("Invalid lease");
  HubLocalCommands.Request request=HubLocalCommands.parse(reply.getJSONObject("request").toString(),now);if((HubDraftCommands.allowed(request.op)||HubLocalCommands.ikiOperation(request.op))&&!CREATOR.equals(scope))throw new IOException("Creator scope required");return new Lease((String)value,request,scope);
 }
 static JSONObject completion(String installation,Lease lease,JSONObject result)throws Exception{
  if(!lease.request.id.equals(result.optString("request_id"))||!lease.request.op.equals(result.optString("operation"))||!HubLocalCommands.PROTOCOL.equals(result.optString("protocol"))||!"android-local".equals(result.optString("source")))throw new IOException("Wrong result");
  String status=result.optString("status");if(!"ok".equals(status)&&!"error".equals(status))throw new IOException("Invalid result status");
  if("ok".equals(status)&&!(result.opt("result") instanceof JSONObject)||"error".equals(status)&&!(result.opt("error") instanceof String))throw new IOException("Invalid result body");
  return pollBody(installation,lease.scope).put("lease_id",lease.id).put("request_id",lease.request.id).put("result",result);
 }
 static JSONObject failure(Lease lease)throws Exception{return failure(lease,"local_command_failed");}
 static JSONObject failure(Lease lease,String code)throws Exception{
  if(!"local_command_failed".equals(code)&&(!"iki.source_verify".equals(lease.request.op)||!("iki_source_absent".equals(code)||"iki_source_unverifiable".equals(code))))throw new IOException("Invalid failure code");
  return new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",lease.request.id).put("operation",lease.request.op).put("source","android-local").put("status","error").put("error",code);
 }
 static boolean acknowledged(JSONObject reply,String installation,Lease lease){return CAPABILITY.equals(reply.optString("protocol"))&&installation.equals(reply.optString("installation_id"))&&lease.request.id.equals(reply.optString("request_id"))&&lease.id.equals(reply.optString("lease_id"))&&"completed".equals(reply.optString("state"));}
}
