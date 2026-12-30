package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
/** Scoped allowlisted local tool executor. Transport and user consent are separate. */
final class HubLocalCommands {
 static final String PROTOCOL="sbr-avatar-local/1";
 static final int MAX_REQUEST=8192,MAX_RESULT=65536;
 static final long MAX_TTL=600;
 interface Models {
  /** Local UI observation only; not part of the wire protocol. */
  default void patchStep(String type,String layer,int index,int total,boolean finished){}
  List<String> ids()throws Exception;
  default JSONObject iki(String op,JSONObject args,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Iki unavailable");}
  MeshImportReview inspect(String id)throws Exception;
  default String mesh(String id)throws Exception{return inspect(id).validatedData;}
  default String image(String project,long revision,String entry,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Image access unavailable");}
  default String mask(String png,float[] polygon,boolean invert,int feather,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Pixel engine unavailable");}
  default String asset(String hash,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Asset unavailable");}
  default JSONObject assetTransfer(String op,JSONObject args,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Asset transfer unavailable");}
  default String brush(String png,String original,float[] points,int radius,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Brush unavailable");}
  default JSONObject publish(String project,long revision,String mesh,String name,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Publication unavailable");}
  default JSONObject preview(String project,long revision,String mesh,JSONObject pose,boolean physics,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Preview unavailable");}
  default JSONObject previewRead(String project,long revision,String hash,int offset,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Preview unavailable");}
  default IndexedMesh adaptive(String png,int cap,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Adaptive pixel engine unavailable");}
  default String composite(String png,String replacement,float[] points,int feather,java.util.function.BooleanSupplier permitted)throws Exception{throw new IOException("Composite unavailable");}
 }
 static final class Request {
  final String id,op,kind,target;final long expires;final JSONObject args;
  private Request(String id,String op,String kind,String target,long expires,JSONObject args){this.id=id;this.op=op;this.kind=kind;this.target=target;this.expires=expires;this.args=args;}
 }
 static String string(JSONObject j,String key,int max)throws Exception{
  Object v=j.get(key);if(!(v instanceof String))throw new IOException("Invalid "+key);
  String s=(String)v;if(s.isEmpty()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw new IOException("Invalid "+key);return s;
 }
 static void keys(JSONObject j,String... expected)throws Exception{
  Set<String> actual=new HashSet<>();Iterator<String> it=j.keys();while(it.hasNext())actual.add(it.next());
  if(!actual.equals(new HashSet<>(Arrays.asList(expected))))throw new IOException("Unexpected fields");
 }
 static final String AGENT_PROTOCOL="sbr-iki-agent/1",AGENT_WRITE_PROTOCOL="sbr-iki-agent-write/1",AGENT_CHECKPOINT_PROTOCOL="sbr-iki-agent-checkpoint/1";
 private static final List<String> IKI_EDIT_TYPES=Collections.unmodifiableList(Arrays.asList("part.transform","part.width","part.height","part.order","deformer.transform","deformer.pivot","part.attach","deformer.parent","keyform.point","physics.segment","physics.chain"));
 static final String AGENT_ADVANCED_PROTOCOL="sbr-iki-agent-rig/1",AGENT_DETAILED_PROTOCOL="sbr-iki-agent-rig/2",AGENT_TRANSFER_PROTOCOL="sbr-iki-agent-rig/3",AGENT_TEMPLATE_PROTOCOL="sbr-iki-agent-rig/4",AGENT_POSE_PROTOCOL="sbr-iki-agent-rig/5",AGENT_PHYSICS_PROTOCOL="sbr-iki-agent-rig/6",AGENT_HAIR_CROP_PROTOCOL="sbr-iki-agent-rig/7",AGENT_HAIR_REPLACE_PROTOCOL="sbr-iki-agent-rig/8",AGENT_HAIR_OPTIMIZE_PROTOCOL="sbr-iki-agent-rig/9";
 private static final List<String> DETAILED_EDIT_TYPES=Collections.unmodifiableList(Arrays.asList("mesh.points","mesh.smooth","keyform.points"));
 private static final List<String> ADVANCED_EDIT_TYPES=Collections.unmodifiableList(Arrays.asList("mesh.refine_layer","keyform.rebuild","keyform.motion_weight","part.mask","part.blend","part.mask_group_order","part.attachment","part.sway"));
 static JSONArray ikiEditTypes(){return new JSONArray(IKI_EDIT_TYPES);}
 static JSONArray ikiEditTypes(boolean advanced){JSONArray out=ikiEditTypes();if(advanced)for(String type:ADVANCED_EDIT_TYPES)out.put(type);return out;}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed){JSONArray out=ikiEditTypes(advanced);if(advanced&&detailed)for(String type:DETAILED_EDIT_TYPES)out.put(type);return out;}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed,boolean transfer){JSONArray out=ikiEditTypes(advanced,detailed);if(advanced&&detailed&&transfer)out.put("keyform.transfer");return out;}
 static boolean templateEdit(String type){return "keyform.transfer_batch".equals(type)||"keyform.create".equals(type);}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed,boolean transfer,boolean template){JSONArray out=ikiEditTypes(advanced,detailed,transfer);if(advanced&&detailed&&transfer&&template)out.put("keyform.transfer_batch").put("keyform.create");return out;}
 static boolean poseEdit(String type){return "parameter.create".equals(type)||"keyform.create2d".equals(type)||"keyform.pose_batch".equals(type);}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose){JSONArray out=ikiEditTypes(advanced,detailed,transfer,template);if(advanced&&detailed&&transfer&&template&&pose)out.put("parameter.create").put("keyform.create2d").put("keyform.pose_batch");return out;}
 static boolean physicsEdit(String type){return "physics.tune_batch".equals(type);}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics){JSONArray out=ikiEditTypes(advanced,detailed,transfer,template,pose);if(advanced&&detailed&&transfer&&template&&pose&&physics)out.put("physics.tune_batch");return out;}
 static boolean hairCropEdit(String type){return "part.hair_crop".equals(type);}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop){JSONArray out=ikiEditTypes(advanced,detailed,transfer,template,pose,physics);if(advanced&&detailed&&transfer&&template&&pose&&physics&&crop)out.put("part.hair_crop");return out;}
 static boolean hairReplaceEdit(String type){return "part.hair_replace".equals(type);}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace){JSONArray out=ikiEditTypes(advanced,detailed,transfer,template,pose,physics,crop);if(advanced&&detailed&&transfer&&template&&pose&&physics&&crop&&replace)out.put("part.hair_replace");return out;}
 static boolean hairOptimizeEdit(String type){return "part.hair_optimize".equals(type);}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,boolean optimize){JSONArray out=ikiEditTypes(advanced,detailed,transfer,template,pose,physics,crop,replace);if(advanced&&detailed&&transfer&&template&&pose&&physics&&crop&&replace&&optimize)out.put("part.hair_optimize");return out;}
 // Independent capability, not another cumulative hair rig version.
 static final String FOLD_REPAIR_PROTOCOL="sbr-iki-fold-repair/1";
 static boolean foldRepairEdit(String type){return "keyform.repair_local".equals(type);}
 // The same receipt proof serves an actual editor edit and a dry run.
 // A dry run must have an explicit false applied flag and exact original revision.
 static void validateFoldRepairReceipt(JSONObject edit,JSONObject current,JSONObject r,boolean apply)throws Exception{
  JSONObject after=r.optJSONObject("after"),before=r.optJSONObject("before");
  if(!r.optBoolean("ok")||!Boolean.TRUE.equals(r.opt("localOnly"))||!"sbr-agent-review/1".equals(r.optString("protocol"))||!"keyform.repair_local".equals(r.optString("operation"))||
   !current.getString("session").equals(r.optString("session"))||!Boolean.valueOf(apply).equals(r.opt("applied"))||
   !edit.getString("id").equals(r.optString("id"))||!edit.getString("parameter").equals(r.optString("parameter"))||
   !edit.optString("parameterY").equals(r.optString("parameterY"))||!edit.optString("eyeSide").equals(r.optString("eyeSide"))||
   before==null||before.optInt("issues",0)<1||before.optInt("testedPoses",0)<1||after==null||after.optInt("issues",-1)!=0||after.optInt("testedPoses",0)<1||
   !"required".equals(r.optString("visualReview"))||r.optLong("revision",-1)!=current.getLong("revision")+(apply?1:0))throw new IOException("Repair receipt mismatch");
 }
 static boolean ikiFoldRepairSupported(JSONObject health,String installation){return ikiAgentWriteSupported(health,installation)&&FOLD_REPAIR_PROTOCOL.equals(health.optString("avatar_iki_fold_repair_protocol"));}
 static JSONArray ikiEditTypes(boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,boolean optimize,boolean repair){JSONArray out=ikiEditTypes(advanced,detailed,transfer,template,pose,physics,crop,replace,optimize);if(repair)out.put("keyform.repair_local");return out;}
 static boolean advancedEdit(String type){return foldRepairEdit(type)||ADVANCED_EDIT_TYPES.contains(type)||DETAILED_EDIT_TYPES.contains(type)||"keyform.transfer".equals(type)||templateEdit(type)||poseEdit(type)||physicsEdit(type)||hairCropEdit(type)||hairReplaceEdit(type)||hairOptimizeEdit(type);}
 // Known wire versions are cumulative only where the published contract says so.
 // Unknown future versions never become supported merely because their number is higher.
 static int ikiRigLevel(JSONObject health,String installation){
  if(!ikiAgentWriteSupported(health,installation))return 0;
  switch(health.optString("avatar_iki_agent_rig_protocol")){
   case AGENT_ADVANCED_PROTOCOL:return 1;
   case AGENT_DETAILED_PROTOCOL:return 2;
   case AGENT_TRANSFER_PROTOCOL:return 3;
   case AGENT_TEMPLATE_PROTOCOL:return 4;
   case AGENT_POSE_PROTOCOL:return 5;
   case AGENT_PHYSICS_PROTOCOL:return 6;
   case AGENT_HAIR_CROP_PROTOCOL:return 7;
   case AGENT_HAIR_REPLACE_PROTOCOL:return 8;
   case AGENT_HAIR_OPTIMIZE_PROTOCOL:return 9;
   default:return 0;
  }
 }
 static boolean ikiPhysicsSupported(JSONObject health,String installation){return ikiRigLevel(health,installation)>=6;}
 static boolean ikiPoseSupported(JSONObject health,String installation){return ikiRigLevel(health,installation)>=5;}
 static boolean ikiTemplateSupported(JSONObject health,String installation){return ikiRigLevel(health,installation)>=4;}
 static boolean ikiTransferSupported(JSONObject health,String installation){return ikiRigLevel(health,installation)>=3;}
 static boolean ikiDetailedSupported(JSONObject health,String installation){return ikiRigLevel(health,installation)>=2;}
 static boolean ikiAdvancedSupported(JSONObject health,String installation){return ikiRigLevel(health,installation)>=1;}
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated)throws Exception{
  requireAdvancedCapability(edits,negotiated,false);
 }
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed)throws Exception{requireAdvancedCapability(edits,negotiated,detailed,false);}
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed,boolean transfer)throws Exception{requireAdvancedCapability(edits,negotiated,detailed,transfer,false);}
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed,boolean transfer,boolean template)throws Exception{requireAdvancedCapability(edits,negotiated,detailed,transfer,template,false);}
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed,boolean transfer,boolean template,boolean pose)throws Exception{requireAdvancedCapability(edits,negotiated,detailed,transfer,template,pose,false);}
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics)throws Exception{
  requireAdvancedCapability(edits,negotiated,detailed,transfer,template,pose,physics,false);
 }
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop)throws Exception{
  requireAdvancedCapability(edits,negotiated,detailed,transfer,template,pose,physics,crop,false);
 }
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace)throws Exception{
  requireAdvancedCapability(edits,negotiated,detailed,transfer,template,pose,physics,crop,replace,false);
 }
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,boolean optimize)throws Exception{
  requireAdvancedCapability(edits,negotiated,detailed,transfer,template,pose,physics,crop,replace,optimize,false);
 }
 static void requireAdvancedCapability(JSONArray edits,boolean negotiated,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,boolean optimize,boolean repair)throws Exception{
  for(int i=0;i<edits.length();i++){
   String type=string(edits.getJSONObject(i),"type",40);
   if(foldRepairEdit(type)){if(!repair||edits.length()!=1)throw new IOException("Standalone fold repair capability not negotiated");continue;}
   if(advancedEdit(type)&&(!negotiated||(DETAILED_EDIT_TYPES.contains(type)&&!detailed)||("keyform.transfer".equals(type)&&(!detailed||!transfer))||(templateEdit(type)&&(!detailed||!transfer||!template))||(poseEdit(type)&&(!detailed||!transfer||!template||!pose))||(physicsEdit(type)&&(!detailed||!transfer||!template||!pose||!physics))||(hairCropEdit(type)&&(!detailed||!transfer||!template||!pose||!physics||!crop))||(hairReplaceEdit(type)&&(!detailed||!transfer||!template||!pose||!physics||!crop||!replace))||(hairOptimizeEdit(type)&&(!detailed||!transfer||!template||!pose||!physics||!crop||!replace||!optimize))))throw new IOException("Rig capability not negotiated");
  }
 }
 private static void validateTransferLinks(JSONObject edit)throws Exception{JSONArray links=edit.getJSONArray("links");if(links.length()>64)throw new IOException("Transfer links");for(int i=0;i<links.length();i++)keys(links.getJSONObject(i),"source","target","weight");}
 private static void validateAdvancedEdit(JSONObject edit,String type)throws Exception{
  // Exact transport shape; the shared JS command validates values, bounds,
  // model-specific eligibility, geometry, and rollback before mutation.
  switch(type){
   case "keyform.repair_local":{ArrayList<String> fields=new ArrayList<>(Arrays.asList("type","id","parameter"));if(edit.has("parameterY"))fields.add("parameterY");if(edit.has("eyeSide"))fields.add("eyeSide");keys(edit,fields.toArray(new String[0]));string(edit,"id",128);String x=string(edit,"parameter",128);if(edit.has("parameterY")&&x.equals(string(edit,"parameterY",128)))throw new IOException("Distinct repair axes required");if(edit.has("eyeSide")&&!Arrays.asList("L","R").contains(string(edit,"eyeSide",1)))throw new IOException("Repair eye side");break;}
   case "part.hair_optimize":keys(edit,"type","id","prune","swayScale");if(!string(edit,"id",128).matches("hair_back|hair_front|extra_hair_[A-Za-z0-9_]+"))throw new IOException("Hair optimization identity");Object prune=edit.get("prune"),scale=edit.get("swayScale");if(!(prune instanceof Boolean)||!(scale instanceof Number)||!Double.isFinite(((Number)scale).doubleValue())||((Number)scale).doubleValue()<0||((Number)scale).doubleValue()>1||(!(Boolean)prune&&((Number)scale).doubleValue()==1))throw new IOException("Hair optimization options");break;
   case "part.hair_replace":keys(edit,"type","id","asset_sha256","frame");if(!string(edit,"id",128).matches("hair_back|hair_front|extra_hair_[A-Za-z0-9_]+")||!MeshRevision.validHash(string(edit,"asset_sha256",64)))throw new IOException("Hair replacement identity");JSONObject frame=edit.getJSONObject("frame");keys(frame,"x","y","width","height");for(String side:Arrays.asList("x","y"))HubDraftCommands.integer(frame,side,0,4095);for(String side:Arrays.asList("width","height"))HubDraftCommands.integer(frame,side,1,4096);break;
   case "part.hair_crop":keys(edit,"type","id","margins");if(!string(edit,"id",128).matches("hair_back|hair_front|extra_hair_[A-Za-z0-9_]+"))throw new IOException("Hair crop part");JSONObject margins=edit.getJSONObject("margins");keys(margins,"left","top","right","bottom");int removed=0;for(String side:Arrays.asList("left","top","right","bottom")){HubDraftCommands.integer(margins,side,0,4095);removed+=margins.getInt(side);}if(removed==0)throw new IOException("Empty crop");break;
   case "physics.tune_batch":keys(edit,"type","jobs");JSONArray tuning=edit.getJSONArray("jobs");if(tuning.length()<1||tuning.length()>16)throw new IOException("Physics batch");for(int i=0;i<tuning.length();i++)keys(tuning.getJSONObject(i),"kind","id","segment","field","value");break;
   case "parameter.create":keys(edit,"type","id","name","min","max","default");break;
   case "keyform.create2d":keys(edit,"type","kind","id","parameterX","parameterY","stopsX","stopsY");JSONArray sx=edit.getJSONArray("stopsX"),sy=edit.getJSONArray("stopsY");if(sx.length()<2||sx.length()>9||sy.length()<2||sy.length()>9)throw new IOException("Lattice stops");break;
   case "keyform.pose_batch":keys(edit,"type","jobs");JSONArray poseJobs=edit.getJSONArray("jobs");if(poseJobs.length()<1||poseJobs.length()>8)throw new IOException("Pose batch");int count=0;for(int i=0;i<poseJobs.length();i++){JSONObject job=poseJobs.getJSONObject(i);keys(job,"target","frame","changes");keys(job.getJSONObject("target"),"kind","id","axis");JSONArray pc=job.getJSONArray("changes");count+=pc.length();if(pc.length()<1||pc.length()>64||count>128)throw new IOException("Pose changes");for(int j=0;j<pc.length();j++)keys(pc.getJSONObject(j),"component","value");}break;
   case "keyform.transfer":keys(edit,"type","source","target","parameter","mode","links","strength","replace");validateTransferLinks(edit);break;
   case "keyform.transfer_batch":keys(edit,"type","jobs");JSONArray jobs=edit.getJSONArray("jobs");if(jobs.length()<1||jobs.length()>8)throw new IOException("Transfer batch");for(int i=0;i<jobs.length();i++){JSONObject job=jobs.getJSONObject(i);keys(job,"source","target","parameter","mode","links","strength","replace");validateTransferLinks(job);}break;
   case "keyform.create":keys(edit,"type","id","parameter","stops");JSONArray stops=edit.getJSONArray("stops");if(stops.length()<2||stops.length()>16)throw new IOException("Keyform stops");break;
   case "mesh.points":keys(edit,"type","id","moves");JSONArray moves=edit.getJSONArray("moves");if(moves.length()<1||moves.length()>64)throw new IOException("Mesh moves");for(int i=0;i<moves.length();i++)keys(moves.getJSONObject(i),"point","dx","dy");break;
   case "mesh.smooth":keys(edit,"type","id","points","strength");JSONArray points=edit.getJSONArray("points");if(points.length()<1||points.length()>64)throw new IOException("Smooth points");break;
   case "keyform.points":keys(edit,"type","target","frame","changes");keys(edit.getJSONObject("target"),"kind","id","axis");JSONArray changes=edit.getJSONArray("changes");if(changes.length()<1||changes.length()>64)throw new IOException("Keyform changes");for(int i=0;i<changes.length();i++)keys(changes.getJSONObject(i),"component","value");break;
   case "mesh.refine_layer":keys(edit,"type","id");break;
   case "keyform.rebuild":keys(edit,"type","target","operation","strength");keys(edit.getJSONObject("target"),"kind","id","axis");break;
   case "keyform.motion_weight":keys(edit,"type","target","point","radius","strength","paired");keys(edit.getJSONObject("target"),"kind","id","axis");break;
   case "part.mask":keys(edit,"type","id","mode","sources","parameter","amounts","replace");break;
   case "part.blend":keys(edit,"type","id","mode");break;
   case "part.mask_group_order":keys(edit,"type","id","direction","grouped");break;
   case "part.attachment":keys(edit,"type","id","parent","strength","weighted","replace");break;
   case "part.sway":keys(edit,"type","id","root","strength");break;
   default:throw new IOException("Advanced rig edit");
  }
 }
 static boolean ikiAgentWriteSupported(JSONObject health,String installation){return ikiAgentSupported(health,installation)&&AGENT_WRITE_PROTOCOL.equals(health.optString("avatar_iki_agent_write_protocol"));}
 static final String FRAMED_PROTOCOL="sbr-iki-framed-layers/1",CAPACITY_PROTOCOL="sbr-iki-capacity/1";
 static final String MOTION_PREVIEW_PROTOCOL="sbr-iki-motion-preview/1",SOURCE_PROOF_PROTOCOL="sbr-iki-source-proof/1",INTEGRATED_REVIEW_PROTOCOL="sbr-iki-integrated-review/1";
 static boolean ikiIntegratedReviewSupported(JSONObject health,String installation){return ikiMotionPreviewSupported(health,installation)&&INTEGRATED_REVIEW_PROTOCOL.equals(health.optString("avatar_iki_integrated_review_protocol"));}
 static final String REVIEW_VIEW_PROTOCOL="sbr-iki-review-view/1",PREVIEW_BATCH_PROTOCOL="sbr-iki-preview-batch/1";
 static final int PREVIEW_BATCH_MAX=12;
 static final String INBOX_BATCH_PROTOCOL="sbr-iki-inbox-batch/1";
 static boolean ikiInboxBatchSupported(JSONObject health,String installation){return ikiAgentSupported(health,installation)&&INBOX_BATCH_PROTOCOL.equals(health.optString("avatar_iki_inbox_batch_protocol"));}
 static boolean ikiPreviewBatchSupported(JSONObject health,String installation){return ikiAgentSupported(health,installation)&&PREVIEW_BATCH_PROTOCOL.equals(health.optString("avatar_iki_preview_batch_protocol"));}
 static boolean ikiReviewViewSupported(JSONObject health,String installation){return ikiAgentSupported(health,installation)&&REVIEW_VIEW_PROTOCOL.equals(health.optString("avatar_iki_review_view_protocol"));}
 static void validateReviewView(JSONObject view)throws Exception{
  keys(view,"x","y","width","height");
  for(String k:Arrays.asList("x","y","width","height")){
   Object raw=view.get(k);if(!(raw instanceof Number))throw new IOException("Review view number");
   double v=((Number)raw).doubleValue();
   if(!Double.isFinite(v)||Math.abs(v)>131072||(("width".equals(k)||"height".equals(k))&&v<0.01))throw new IOException("Review view bounds");
  }
 }
 static boolean ikiMotionPreviewSupported(JSONObject health,String installation){
  return ikiAgentSupported(health,installation)&&MOTION_PREVIEW_PROTOCOL.equals(health.optString("avatar_iki_motion_preview_protocol"));
 }
 static boolean ikiSourceProofSupported(JSONObject health,String installation){
  return ikiAgentSupported(health,installation)&&SOURCE_PROOF_PROTOCOL.equals(health.optString("avatar_iki_source_proof_protocol"));
 }
 static boolean ikiCapacitySupported(JSONObject health,String installation){
  return ikiAgentSupported(health,installation)&&CAPACITY_PROTOCOL.equals(health.optString("avatar_iki_capacity_protocol"));
 }
 static boolean ikiFramedSupported(JSONObject health,String installation){
  return ikiAgentSupported(health,installation)&&FRAMED_PROTOCOL.equals(health.optString("avatar_iki_framed_layers_protocol"));
 }
 static boolean ikiAgentCheckpointSupported(JSONObject health,String installation){
  if(!ikiAgentSupported(health,installation))return false;
  String protocol=health.optString("avatar_iki_agent_checkpoint_protocol");
  return AGENT_CHECKPOINT_PROTOCOL.equals(protocol)||HubQueueContract.CHECKPOINT_V2.equals(protocol)&&HubQueueContract.mutationBeginSupported(health,installation);
 }
 static boolean ikiAgentOperation(String op){return "iki.agent_checkpoint".equals(op)||"iki.agent_list".equals(op)||"iki.agent_plan".equals(op)||"iki.agent_review".equals(op)||"iki.integrated_review".equals(op);}
 static boolean ikiAgentSupported(JSONObject health,String installation){return health!=null&&HubQueueContract.supported(health,installation)&&"sbr-iki-editor/1".equals(health.optString("avatar_iki_protocol"))&&AGENT_PROTOCOL.equals(health.optString("avatar_iki_agent_protocol"));}
 static boolean ikiOperation(String op){return ikiAgentOperation(op)||"iki.list".equals(op)||"iki.inspect".equals(op)||"iki.prepare_layers".equals(op)||"iki.inbox_status".equals(op)||ikiRequiresPublish(op)||"iki.preview".equals(op)||"iki.preview_batch".equals(op)||"iki.preview_read".equals(op)||"iki.motion_preview".equals(op)||"iki.motion_review".equals(op)||"iki.source_verify".equals(op);}
 static boolean ikiWritesModel(String op){return "iki.create".equals(op)||"iki.edit".equals(op);}
 static boolean ikiWritesRecovery(String op){return "iki.recovery_repair".equals(op);}
 static boolean ikiPublishesRecovery(String op){return "iki.recovery_publish".equals(op);}
 static boolean ikiRequiresPublish(String op){return ikiWritesModel(op)||ikiWritesRecovery(op)||ikiPublishesRecovery(op);}
 static Request recoveryPublishOriginal(JSONObject args)throws Exception{
  keys(args,"original","draft_sha256","visual_review_sha256","model_slot");
  String hash=string(args,"draft_sha256",64),slot=string(args,"model_slot",100);
  if(!MeshRevision.validHash(hash)||!hash.equals(string(args,"visual_review_sha256",64))||!HubModelSlot.valid(slot))throw new IOException("Recovery publication identity");
  JSONObject original=args.getJSONObject("original");
  if(!"iki.create".equals(string(original,"operation",40)))throw new IOException("Recovery publication requires original Create");
  Request create=checkpointOriginal(new JSONObject().put("original",original));
  if(!slot.equals(create.args.optString("model_slot")))throw new IOException("Original Create slot required");
  return create;
 }
 static Request recoveryRepairOriginal(JSONObject args)throws Exception{
  keys(args,"original","draft_sha256","edit");
  if(!MeshRevision.validHash(string(args,"draft_sha256",64)))throw new IOException("Recovery repair hash");
  JSONObject original=args.getJSONObject("original");
  if(!"iki.create".equals(string(original,"operation",40)))throw new IOException("Recovery repair requires original Create");
  JSONObject edit=args.getJSONObject("edit");String type=string(edit,"type",40);
  if(!foldRepairEdit(type))throw new IOException("Recovery repair requires local fold repair");
  validateAdvancedEdit(edit,type);
  return checkpointOriginal(new JSONObject().put("original",original));
 }
 private static void ikiIdentity(JSONObject args)throws Exception{
  String name=string(args,"model_id",100);
  if(!name.matches("[\\p{L}\\p{M}\\p{N}_ .()-]{1,90}\\.(?:iki|sbrmesh3)")||name.startsWith(".")||!MeshRevision.validHash(string(args,"sha256",64)))throw new IOException("Iki identity");
 }
 private static int offset(JSONObject args)throws Exception{
  Object v=args.get("offset");if(!(v instanceof Integer)||((Integer)v)<0||((Integer)v)>10000)throw new IOException("Offset");return (Integer)v;
 }
 static void validateRecoveryVisualPreview(JSONObject visual)throws Exception{
  if(visual.has("pose")){
   if(visual.has("view")){keys(visual,"pose","view");validateReviewView(visual.getJSONObject("view"));}
   else keys(visual,"pose");
   validateIkiPose(visual.getJSONObject("pose"));
  }else{
   keys(visual,"preview_sha256","offset");
   if(!MeshRevision.validHash(string(visual,"preview_sha256",64)))throw new IOException("Recovery preview hash");
   Object pos=visual.get("offset");
   if(!(pos instanceof Integer)||((Integer)pos)<0||((Integer)pos)>2*1024*1024)throw new IOException("Preview offset");
  }
 }
 static Request checkpointOriginal(JSONObject args)throws Exception{
  if(args.has("abort")){keys(args,"original","abort");if(!Boolean.TRUE.equals(args.get("abort")))throw new IOException("Invalid abort intent");}
  else if(args.has("recovery_review_sha256")){
   if(args.has("recovery_repair_preview")){
    keys(args,"original","recovery_review_sha256","recovery_repair_preview");
    JSONObject edit=args.getJSONObject("recovery_repair_preview");
    String type=string(edit,"type",40);
    if(!foldRepairEdit(type))throw new IOException("Recovery preview requires local fold repair");
    validateAdvancedEdit(edit,type);
   }else if(args.has("recovery_visual_preview")){
    keys(args,"original","recovery_review_sha256","recovery_visual_preview");
    validateRecoveryVisualPreview(args.getJSONObject("recovery_visual_preview"));
   }else keys(args,"original","recovery_review_sha256");
   if(!MeshRevision.validHash(string(args,"recovery_review_sha256",64)))throw new IOException("Recovery review identity");
  }
  else keys(args,"original");JSONObject original=args.getJSONObject("original");
  String op=string(original,"operation",40);
  if(args.has("recovery_review_sha256")&&!"iki.create".equals(op))throw new IOException("Recovery review requires Create");
  if(!"iki.prepare_layers".equals(op)&&!ikiRequiresPublish(op))throw new IOException("Checkpoint operation");
  Object expiry=original.get("expires_at");
  if(!(expiry instanceof Integer)&&!(expiry instanceof Long))throw new IOException("Checkpoint expiry");
  long exp=((Number)expiry).longValue();if(exp<1)throw new IOException("Checkpoint expiry");
  // Validate original identity and exact args, without granting permission to
  // execute an expired request. Actual retention is checked in the ledger.
  Request r=parse(original.toString(),exp-1);if(args.has("abort")&&(!ikiWritesModel(r.op)||!r.args.has("model_slot")))throw new IOException("Abort requires scoped model mutation");return r;
 }
 private static void validateMotion(String op,JSONObject args)throws Exception{
  boolean frame="iki.motion_preview".equals(op);
  if(frame)keys(args,"model_id","sha256","clip","options","frame");else keys(args,"model_id","sha256","clip","options");
  ikiIdentity(args);if(frame)HubDraftCommands.integer(args,"frame",0,3900);
  JSONObject clip=args.getJSONObject("clip"),options=args.getJSONObject("options");
  keys(clip,"description","duration","fadeIn","fadeOut","curves");keys(options,"repeat","loop","expression","next");
  HubDraftCommands.integer(options,"repeat",1,3);
  JSONArray curves=clip.getJSONArray("curves");if(curves.length()<1||curves.length()>12)throw new IOException("Motion track budget");
  int total=0;for(int i=0;i<curves.length();i++){
   JSONObject curve=curves.getJSONObject(i);keys(curve,"parameter","interpolation","keys");
   JSONArray stops=curve.getJSONArray("keys");if(stops.length()<1||stops.length()>32||(total+=stops.length())>128)throw new IOException("Motion key budget");
   for(int k=0;k<stops.length();k++)if(stops.getJSONArray(k).length()!=2)throw new IOException("Motion key shape");
  }
  if(new JSONObject().put("clip",clip).put("options",options).put("frame",frame?args.getInt("frame"):0).toString().getBytes(StandardCharsets.UTF_8).length>7000)throw new IOException("Motion request budget");
 }
 static void validateIkiPose(JSONObject pose)throws Exception{if(pose.length()>32)throw new IOException("Pose count");Iterator<String> namesPose=pose.keys();while(namesPose.hasNext()){String id=namesPose.next();if(!id.matches("[A-Za-z0-9_.:-]{1,128}"))throw new IOException("Parameter ID");Object value=pose.get(id);if(!(value instanceof Number)||!Double.isFinite(((Number)value).doubleValue())||Math.abs(((Number)value).doubleValue())>100000)throw new IOException("Pose value");}}
 private static void validateIki(String op,JSONObject args)throws Exception{
  switch(op){
   case "iki.list":case "iki.agent_list":keys(args,"offset");offset(args);break;
   case "iki.agent_plan":case "iki.agent_review":keys(args,"model_id","sha256");ikiIdentity(args);break;
   case "iki.agent_checkpoint":checkpointOriginal(args);break;
   case "iki.recovery_repair":recoveryRepairOriginal(args);break;
   case "iki.recovery_publish":recoveryPublishOriginal(args);break;
   case "iki.inspect":keys(args,"model_id","sha256","offset");offset(args);String name=string(args,"model_id",100);if(!name.matches("[\\p{L}\\p{M}\\p{N}_ .()-]{1,90}\\.(?:iki|sbrmesh3)")||name.startsWith(".")||!MeshRevision.validHash(string(args,"sha256",64)))throw new IOException("Iki identity");break;
   case "iki.motion_preview":case "iki.motion_review":case "iki.integrated_review":validateMotion(op,args);break;
   case "iki.inbox_status":keys(args,"assets");HubAssetInbox.validateStatusBatch(args.getJSONArray("assets"));break;
   case "iki.source_verify":keys(args,"source_sha256");if(!MeshRevision.validHash(string(args,"source_sha256",64)))throw new IOException("Source hash");break;
   case "iki.preview":if(args.has("view")){keys(args,"model_id","sha256","pose","view");validateReviewView(args.getJSONObject("view"));}else keys(args,"model_id","sha256","pose");ikiIdentity(args);validateIkiPose(args.getJSONObject("pose"));break;
   case "iki.preview_batch":
    if(args.has("view")){keys(args,"model_id","sha256","poses","view");validateReviewView(args.getJSONObject("view"));}else keys(args,"model_id","sha256","poses");
    ikiIdentity(args);JSONArray batch=args.getJSONArray("poses");if(batch.length()<1||batch.length()>PREVIEW_BATCH_MAX)throw new IOException("Preview batch count");
    Set<String> batchNames=new HashSet<>();for(int i=0;i<batch.length();i++){JSONObject row=batch.getJSONObject(i);keys(row,"name","pose");String poseName=string(row,"name",64);if(!poseName.matches("[A-Za-z0-9_-]{1,64}")||!batchNames.add(poseName))throw new IOException("Preview batch name");validateIkiPose(row.getJSONObject("pose"));}break;
   case "iki.preview_read":keys(args,"model_id","sha256","preview_sha256","offset");ikiIdentity(args);if(!MeshRevision.validHash(string(args,"preview_sha256",64)))throw new IOException("Preview hash");Object pos=args.get("offset");if(!(pos instanceof Integer)||((Integer)pos)<0||((Integer)pos)>2*1024*1024)throw new IOException("Preview offset");break;
   case "iki.create":if(args.has("model_slot")){keys(args,"source_sha256","model_slot");if(!HubModelSlot.valid(string(args,"model_slot",100)))throw new IOException("Model slot");}else keys(args,"source_sha256");if(!MeshRevision.validHash(string(args,"source_sha256",64)))throw new IOException("Source hash");break;
   case "iki.edit":if(args.has("model_slot")){keys(args,"model_id","sha256","edits","model_slot");if(!HubModelSlot.valid(string(args,"model_slot",100)))throw new IOException("Model slot");}else keys(args,"model_id","sha256","edits");ikiIdentity(args);
    JSONArray edits=args.getJSONArray("edits");if(edits.length()<1||edits.length()>16)throw new IOException("Edit count");
    for(int i=0;i<edits.length();i++){JSONObject edit=edits.getJSONObject(i);String type=string(edit,"type",40);if(foldRepairEdit(type)&&edits.length()!=1)throw new IOException("Standalone fold repair required");if(advancedEdit(type))validateAdvancedEdit(edit,type);else if(!IKI_EDIT_TYPES.contains(type))throw new IOException("Iki edit type");}break;
   case "iki.prepare_layers":
    if(args.has("canvas")){IkiLayerBundle.framedManifest(args);break;}
    keys(args,"layers");JSONArray list=args.getJSONArray("layers");if(list.length()<1||list.length()>32)throw new IOException("Layer count");
    Set<String> names=new HashSet<>();for(int i=0;i<list.length();i++){JSONObject row=list.getJSONObject(i);keys(row,"name","sha256");String n=string(row,"name",84);if(!n.matches("[A-Za-z0-9_]{1,80}\\.png")||!names.add(n.toLowerCase(Locale.ROOT))||!MeshRevision.validHash(string(row,"sha256",64)))throw new IOException("Layer identity");}break;
   default:throw new IOException("Iki operation");
  }
 }
 private static boolean validTime(long expires,long now){return now>=0&&expires>now&&expires-now<=MAX_TTL;}
 static Request parse(String raw,long now)throws Exception{
  if(raw==null||raw.getBytes(StandardCharsets.UTF_8).length>MAX_REQUEST)throw new IOException("Request size");
  JSONObject j=new JSONObject(raw);keys(j,"protocol","request_id","operation","expires_at","args");
  if(!PROTOCOL.equals(string(j,"protocol",40)))throw new IOException("Protocol");
  String id=string(j,"request_id",80);if(!id.matches("[A-Za-z0-9_-]{1,80}"))throw new IOException("Request ID");
  Object expiry=j.get("expires_at");if(!(expiry instanceof Integer)&&!(expiry instanceof Long))throw new IOException("Expiry");
  long exp=((Number)expiry).longValue();if(!validTime(exp,now))throw new IOException("Expired request");
  String op=string(j,"operation",40),kind="",target="";JSONObject args=j.getJSONObject("args");
  switch(op){
   case "project.list":case "model.list":keys(args);break;
   case HubRemoteDiagnostics.OP:HubRemoteDiagnostics.validate(args);break;
   case "iki.agent_checkpoint":case "iki.agent_list":case "iki.agent_plan":case "iki.agent_review":case "iki.list":case "iki.inspect":case "iki.prepare_layers":case "iki.create":case "iki.edit":case "iki.recovery_repair":case "iki.recovery_publish":case "iki.preview":case "iki.preview_batch":case "iki.inbox_status":case "iki.preview_read":case "iki.motion_preview":case "iki.motion_review":case "iki.integrated_review":case "iki.source_verify":validateIki(op,args);break;
   case "project.revisions":keys(args,"kind","project_id");kind=string(args,"kind",20);
    if(!kind.equals("image")&&!kind.equals("rig"))throw new IOException("Project kind");
    target=string(args,"project_id",36);if(!target.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IOException("Project ID");break;
   case "model.inspect":keys(args,"model_id");target=string(args,"model_id",220);
    if(!target.endsWith(".sbrmesh")||target.startsWith("builtin:")||target.contains("/")||target.contains("\\")||target.contains(".."))throw new IOException("Model ID");break;
   default:if(!HubDraftCommands.allowed(op))throw new IOException("Operation not allowed");HubDraftCommands.validateArgs(op,args);break;
  }
  if((ikiWritesRecovery(op)||ikiPublishesRecovery(op))&&id.equals(args.getJSONObject("original").getString("request_id")))throw new IOException("Distinct recovery request required");
  return new Request(id,op,kind,target,exp,args);
 }
 private static JSONObject revision(CreatorProjectStore.Revision r,String kind)throws Exception{
  return new JSONObject().put("kind",kind).put("project_id",r.id).put("revision",r.number).put("archive_bytes",r.file.length());
 }
 static JSONObject execute(Request r,long now,CreatorProjectStore images,CreatorProjectStore rigs,Models models)throws Exception{
  return execute(r,now,images,rigs,models,"",false,()->false);
 }
 static JSONObject execute(Request r,long now,CreatorProjectStore images,CreatorProjectStore rigs,Models models,String installation,boolean creator,java.util.function.BooleanSupplier permitted)throws Exception{
  if(r==null||!validTime(r.expires,now))throw new IOException("Expired request");
  JSONObject body=new JSONObject();JSONArray list=new JSONArray();
  switch(r.op){
   case "project.list":
    for(CreatorProjectStore.Revision rev:images.projects())list.put(revision(rev,"image"));
    for(CreatorProjectStore.Revision rev:rigs.projects())list.put(revision(rev,"rig"));
    body.put("projects",list);break;
   case "project.revisions":
    List<CreatorProjectStore.Revision> revs=(r.kind.equals("image")?images:rigs).revisions(r.target);
    if(revs.isEmpty())throw new IOException("Project not found");
    for(CreatorProjectStore.Revision rev:revs)list.put(revision(rev,r.kind));body.put("revisions",list);break;
   case "model.list":
    for(String id:models.ids())list.put(new JSONObject().put("model_id",id));
    body.put("models",list);break;
   case "model.inspect":
    if(!models.ids().contains(r.target))throw new IOException("Model not found");
    MeshImportReview m=models.inspect(r.target);
    body.put("model_id",r.target).put("mesh_version",m.version).put("layers",m.layers).put("vertices",m.vertices).put("triangles",m.triangles).put("masked",m.masked).put("parameters",m.parameters).put("texels",m.texels).put("png_bytes",m.pngBytes).put("normalized_bytes",m.fileBytes).put("normalized_sha256",m.sha256);break;
   case "iki.agent_checkpoint":case "iki.agent_list":case "iki.agent_plan":case "iki.agent_review":case "iki.list":case "iki.inspect":case "iki.prepare_layers":case "iki.create":case "iki.edit":case "iki.recovery_repair":case "iki.recovery_publish":case "iki.preview":case "iki.preview_batch":case "iki.inbox_status":case "iki.preview_read":case "iki.motion_preview":case "iki.motion_review":case "iki.integrated_review":case "iki.source_verify":
    if(!creator||!permitted.getAsBoolean())throw new IOException("Creator scope required");body=models.iki(r.op,r.args,permitted);if(!permitted.getAsBoolean())throw new IOException("Creator permission revoked");break;
   case "asset.append":case "asset.status":case "asset.release":
    if(!creator||!permitted.getAsBoolean()||installation.isEmpty())throw new IOException("Creator permission");
    body=models.assetTransfer(r.op,r.args,permitted);break;
   default:throw new IOException("Legacy Draft execution retired; use negotiated Iki operations");
  }
  JSONObject result=new JSONObject().put("protocol",PROTOCOL).put("request_id",r.id).put("operation",r.op).put("source","android-local").put("status","ok").put("result",body);
  if(result.toString().getBytes(StandardCharsets.UTF_8).length>MAX_RESULT)throw new IOException("Result size");
  return result;
 }
}
