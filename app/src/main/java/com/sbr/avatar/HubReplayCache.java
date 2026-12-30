package com.sbr.avatar;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Private restart-safe mutation intent/receipt ledger. Never execute again after uncertain commit.
 * Single Android process; server remains authoritative beyond the bounded retention period.
 */
final class HubReplayCache {
 static final int MAX_RECORD=8192, MAX_RECEIPT=7168;
 static final long GRACE=600, DURABLE_GRACE=7L*24*60*60;
 static boolean durableOperation(String op){return "iki.prepare_layers".equals(op)||"iki.create".equals(op)||"iki.edit".equals(op)||HubLocalCommands.ikiWritesRecovery(op)||HubLocalCommands.ikiPublishesRecovery(op);}
 private static final Set<String> MUTATIONS=new HashSet<>(Arrays.asList("draft.create","draft.create_image","draft.create_asset","draft.patch","draft.restore","draft.publish","asset.release","iki.prepare_layers","iki.create","iki.edit","iki.recovery_repair","iki.recovery_publish"));
 private final File root;private final java.util.function.LongSupplier freeBytes;
 private long lastMaintenance=-1;
 /** One bounded in-memory successful read result, retained only until ACK or expiry.
  * Never use the durable mutation ledger for a read. Motion preview has image-cache
  * dependencies and is deliberately not eligible. No disk writes or extra wake. */
 static final class MotionReceipt {
  private String key="",body="";
  void clear(){key="";body="";}
  private String binding(String installation,HubQueueContract.Lease lease,long permission,long module,long now)throws Exception{
   if(!"iki.motion_review".equals(lease.request.op)||!HubQueueContract.CREATOR.equals(lease.scope)||permission<0||module<0||now<0||now>=lease.request.expires)return "";
   return MeshRevision.hash(installation+"\n"+lease.request.id+"\n"+permission+"\n"+module+"\n"+fingerprint(lease.scope,lease.request));
  }
  JSONObject get(String installation,HubQueueContract.Lease lease,long permission,long module,long now)throws Exception{
   String identity=binding(installation,lease,permission,module,now);
   if(identity.isEmpty()||!identity.equals(key))return null;
   return new JSONObject(body);
  }
  void remember(String installation,HubQueueContract.Lease lease,long permission,long module,long now,JSONObject result)throws Exception{
   String identity=binding(installation,lease,permission,module,now);
   if(identity.isEmpty()||!"ok".equals(result.optString("status")))return;
   JSONObject data=result.optJSONObject("result");
   if(!HubLocalCommands.PROTOCOL.equals(result.optString("protocol"))||!lease.request.id.equals(result.optString("request_id"))||!lease.request.op.equals(result.optString("operation"))||!"android-local".equals(result.optString("source"))||data==null||!lease.request.args.getString("model_id").equals(data.optString("model_id"))||!lease.request.args.getString("sha256").equals(data.optString("model_sha256")))throw new IOException("Motion receipt identity");
   String encoded=result.toString();if(encoded.getBytes(StandardCharsets.UTF_8).length>HubLocalCommands.MAX_RESULT)throw new IOException("Motion receipt size");
   key=identity;body=encoded;
  }
  void acknowledged(String installation,HubQueueContract.Lease lease,long permission,long module,long now)throws Exception{
   if(!key.isEmpty()&&key.equals(binding(installation,lease,permission,module,now)))clear();
  }
 }
 private final MotionReceipt motionReceipt=new MotionReceipt();
 MotionReceipt motionReceipt(){return motionReceipt;}
 HubReplayCache(File root){this(root,root::getUsableSpace);}
 HubReplayCache(File root,java.util.function.LongSupplier freeBytes){this.root=root;this.freeBytes=freeBytes;}
 static boolean tracked(String op){return MUTATIONS.contains(op);}
 static final class Uncertain extends IOException{Uncertain(){super("Mutation outcome uncertain");}}
 private static String canonical(Object value)throws Exception{
  if(value instanceof JSONObject){JSONObject o=(JSONObject)value;ArrayList<String> keys=new ArrayList<>();o.keys().forEachRemaining(keys::add);Collections.sort(keys);StringBuilder s=new StringBuilder("{");for(String k:keys){if(s.length()>1)s.append(',');s.append(JSONObject.quote(k)).append(':').append(canonical(o.get(k)));}return s.append('}').toString();}
  if(value instanceof JSONArray){JSONArray a=(JSONArray)value;StringBuilder s=new StringBuilder("[");for(int i=0;i<a.length();i++){if(i>0)s.append(',');s.append(canonical(a.get(i)));}return s.append(']').toString();}
  if(value instanceof String)return JSONObject.quote((String)value);
  if(value==JSONObject.NULL||value==null)return "null";
  if(value instanceof Number||value instanceof Boolean)return value.toString();
  throw new IOException("Unsupported request value");
 }
 static String fingerprint(String scope,HubLocalCommands.Request r)throws Exception{return MeshRevision.hash(scope+"\n"+r.op+"\n"+r.expires+"\n"+canonical(r.args));}
 private File path(String installation,HubLocalCommands.Request r)throws Exception{
  if(installation==null||!installation.matches("[A-Za-z0-9_-]{1,128}")||r==null)throw new IOException("Mutation identity");
  return new File(root,MeshRevision.hash(installation+"\n"+r.id)+".json");
 }
 private void prepare()throws IOException{
  if(!root.exists()&&!root.mkdirs()&&!root.isDirectory())throw new IOException("Mutation storage unavailable");
  if(!root.isDirectory()||Files.isSymbolicLink(root.toPath()))throw new IOException("Mutation storage unavailable");
 }
 private static JSONObject read(File f)throws Exception{
  if(!Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS)||f.length()<1||f.length()>MAX_RECORD)throw new IOException("Mutation journal invalid");
  JSONObject j=new JSONObject(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));
  if(!MeshRevision.validHash(j.getString("fingerprint"))||j.getLong("expires")<=0)throw new IOException("Mutation journal invalid");
  String state=j.getString("state");
  if(j.has("preview_binding")){
   if(j.has("binding"))throw new IOException("Preview journal conflict");
   HubQueueContract.validateMutationBinding(j.getJSONObject("preview_binding"),j.getString("fingerprint"));
   if("pending".equals(state)&&j.length()==4||"done".equals(state)&&j.length()==5&&j.opt("result") instanceof JSONObject)return j;
   throw new IOException("Preview journal invalid");
  }
  boolean durable=j.has("binding");
  if(durable)HubQueueContract.validateMutationBinding(j.getJSONObject("binding"),j.getString("fingerprint"));
  int extra=durable?1:0;
  if("pending".equals(state)||durable&&"offered".equals(state)){
   boolean candidate=durable&&"pending".equals(state)&&j.opt("candidate") instanceof JSONObject;
   if(j.length()!=3+extra+(candidate?1:0))throw new IOException("Mutation journal invalid");
  }
  else if(durable&&"aborted".equals(state)){
   if(j.length()!=4+(j.has("abort")?1:0)||j.has("candidate"))throw new IOException("Mutation journal invalid");
   if(j.has("abort")){JSONObject a=j.getJSONObject("abort");HubLocalCommands.keys(a,"checkpoint_request_id","checkpoint_lease_id","review_sha256");if(!a.getString("checkpoint_request_id").matches("[A-Za-z0-9_-]{1,80}")||!a.getString("checkpoint_lease_id").matches("[A-Za-z0-9_-]{20,128}")||!MeshRevision.validHash(a.getString("review_sha256")))throw new IOException("Abort journal invalid");}
  }
  else if("done".equals(state)||durable&&"failed".equals(state)){if(j.length()!=4+extra||!(j.get("result") instanceof JSONObject))throw new IOException("Mutation journal invalid");}
  else throw new IOException("Mutation journal invalid");
  return j;
 }
 private static void write(File target,JSONObject value)throws Exception{
  byte[] bytes=value.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_RECORD)throw new IOException("Mutation journal budget");
  File tmp=new File(target.getParentFile(),target.getName()+".tmp");
  if(Files.isSymbolicLink(tmp.toPath()))throw new IOException("Mutation journal path");
  try{
   try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);out.getFD().sync();}
   Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
  }finally{Files.deleteIfExists(tmp.toPath());}
 }
 // Maintenance runs only on real new work. It is not an admission quota.
 // A corrupt unrelated record is retained; only its own request fails closed.
 // Durable unsettled evidence must survive even after the current proof window.
 private void admit(long now)throws Exception{
  if(lastMaintenance<0||now<lastMaintenance||now-lastMaintenance>=60){
   try(DirectoryStream<Path> files=Files.newDirectoryStream(root.toPath())){for(Path path:files){
    String name=path.getFileName().toString();
    if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))continue;
    if(name.matches("[a-f0-9]{64}\\.json\\.tmp")){Files.deleteIfExists(path);continue;}
    if(!name.matches("[a-f0-9]{64}\\.json"))continue;
    JSONObject row;try{row=read(path.toFile());}catch(Exception unreadable){continue;}
    long expires=row.getLong("expires");
    boolean durable=row.has("binding"),settled="done".equals(row.getString("state"))||"aborted".equals(row.getString("state"))||"failed".equals(row.getString("state"));
    if((!durable||settled)&&now>=expires&&now-expires>=(durable?DURABLE_GRACE:GRACE))Files.deleteIfExists(path);
   }}
   lastMaintenance=now;
  }
  // Reserve a full record and the atomic replacement scratch space from
  // real free disk. Existing evidence can still be finalized under pressure.
  if(!LibraryStorage.enough(freeBytes.getAsLong(),2L*MAX_RECORD))throw new IOException("Mutation journal storage");
 }
 /** A pre-admission rejection may be reported only if no existing local
  * evidence is present. Inaccessible or invalid storage is not absence. */
 boolean noIntent(String installation,HubLocalCommands.Request r)throws Exception{
  if(!tracked(r.op))return true;
  synchronized(HubReplayCache.class){
   File f=path(installation,r);
   if(Files.notExists(root.toPath(),LinkOption.NOFOLLOW_LINKS))return true;
   if(!Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))return false;
   return Files.notExists(f.toPath(),LinkOption.NOFOLLOW_LINKS)&&
      Files.notExists(new File(root,f.getName()+".tmp").toPath(),LinkOption.NOFOLLOW_LINKS);
  }
 }
 /** Return the exact previous successful result or persist an intent before permitting execution.
  * Pending (including process restart) and conflicts must not execute or fabricate a receipt.
  */
 JSONObject begin(String installation,String scope,HubLocalCommands.Request r,long now)throws Exception{
  if(!tracked(r.op))return null;
  synchronized(HubReplayCache.class){
   if(now<0||r.expires<=now||r.expires-now>HubLocalCommands.MAX_TTL)throw new IOException("Mutation expired");
   prepare();File f=path(installation,r);String fp=fingerprint(scope,r);
   if(f.exists()){
    JSONObject j=read(f);if(!fp.equals(j.getString("fingerprint"))||j.has("binding"))throw new IOException("Mutation identity conflict");
    if(!"done".equals(j.getString("state")))throw new Uncertain();
    JSONObject result=j.getJSONObject("result");validateResult(r,result);return result;
   }
   admit(now);
   write(f,new JSONObject().put("fingerprint",fp).put("expires",r.expires).put("state","pending"));
   return null;
  }
 }
 /** Read an existing mutation intent/receipt without starting or replaying it.
  * Missing/expired evidence never authorizes repeating a mutation. */
 JSONObject checkpoint(String installation,String scope,HubLocalCommands.Request r,long now)throws Exception{
  if(!tracked(r.op)||now<0)throw new IOException("Checkpoint identity");
  synchronized(HubReplayCache.class){
   File f=path(installation,r);
   JSONObject report=new JSONObject().put("original_request_id",r.id).put("operation",r.op).put("original_expires_at",r.expires).put("retry_authorized",false);
   if(r.expires>now&&r.expires-now>HubLocalCommands.MAX_TTL)throw new IOException("Checkpoint expiry");
   if(now>=r.expires&&now-r.expires>=GRACE)return report.put("state","expired");
   if(!root.exists())return report.put("state","missing");
   if(!root.isDirectory()||Files.isSymbolicLink(root.toPath()))throw new IOException("Mutation storage unavailable");
   if(!Files.exists(f.toPath(),LinkOption.NOFOLLOW_LINKS))return report.put("state","missing");
   JSONObject j=read(f);
   if(!fingerprint(scope,r).equals(j.getString("fingerprint")))throw new IOException("Mutation identity conflict");
   // A downgraded health contract must not bypass bound epoch evidence.
   if(j.has("binding")||!"done".equals(j.getString("state")))return report.put("state","uncertain");
   JSONObject result=j.getJSONObject("result");validateResult(r,result);
   return report.put("state","native_completed").put("native_receipt",result);
  }
 }
 /** Read-only batch preview uses this same keyed journal, not the mutation
  * begin/checkpoint protocol. Exact original lease, epochs and request only. */
 private static JSONObject previewBinding(HubQueueContract.Lease lease,long permission,long module)throws Exception{
  if(lease==null||!HubQueueContract.CREATOR.equals(lease.scope)||!"iki.preview_batch".equals(lease.request.op))throw new IOException("Preview journal operation");
  String fp=fingerprint(lease.scope,lease.request);
  JSONObject binding=new JSONObject().put("lease_id",lease.id).put("permission_epoch",permission).put("module_epoch",module).put("request_sha256",fp);
  HubQueueContract.validateMutationBinding(binding,fp);return binding;
 }
 private static void checkPreviewRow(JSONObject row,JSONObject binding,long expiry)throws Exception{
  if(!row.has("preview_binding")||row.getLong("expires")!=expiry||!binding.getString("request_sha256").equals(row.getString("fingerprint"))||!canonical(binding).equals(canonical(row.getJSONObject("preview_binding"))))throw new IOException("Preview receipt binding conflict");
 }
 private static void validatePreviewReceipt(HubQueueContract.Lease lease,JSONObject result)throws Exception{
  HubQueueContract.completion("preview-validation",lease,result);
  if(result.length()!=6||result.toString().getBytes(StandardCharsets.UTF_8).length>MAX_RECEIPT)throw new IOException("Preview receipt budget");
  if("ok".equals(result.optString("status")))validateResult(lease.request,result);
  else if(!"local_command_failed".equals(result.optString("error")))throw new IOException("Preview receipt error");
 }
 JSONObject beginPreviewBatch(String installation,HubQueueContract.Lease lease,long permission,long module,long now)throws Exception{
  JSONObject binding=previewBinding(lease,permission,module);HubLocalCommands.Request request=lease.request;
  if(now<0||request.expires<=now||request.expires-now>HubLocalCommands.MAX_TTL)throw new IOException("Preview request expired");
  synchronized(HubReplayCache.class){
   prepare();File f=path(installation,request);
   if(!Files.notExists(f.toPath(),LinkOption.NOFOLLOW_LINKS)){
    JSONObject row=read(f);checkPreviewRow(row,binding,request.expires);
    if(!"done".equals(row.getString("state")))throw new Uncertain();
    JSONObject result=row.getJSONObject("result");validatePreviewReceipt(lease,result);return result;
   }
   if(!Files.notExists(new File(root,f.getName()+".tmp").toPath(),LinkOption.NOFOLLOW_LINKS))throw new Uncertain();
   admit(now);
   write(f,new JSONObject().put("fingerprint",binding.getString("request_sha256")).put("expires",request.expires).put("preview_binding",binding).put("state","pending"));
   return null;
  }
 }
 void completePreviewBatch(String installation,HubQueueContract.Lease lease,long permission,long module,JSONObject result)throws Exception{
  JSONObject binding=previewBinding(lease,permission,module);validatePreviewReceipt(lease,result);
  synchronized(HubReplayCache.class){
   File f=path(installation,lease.request);JSONObject row=read(f);checkPreviewRow(row,binding,lease.request.expires);
   if(!"pending".equals(row.getString("state")))throw new IOException("Preview journal conflict");
   row.put("state","done").put("result",result);write(f,row);
  }
 }
 /** Persist an authenticated offer before the server begin exchange. */
 JSONObject offer(String installation,HubQueueContract.Lease lease,JSONObject binding,long now)throws Exception{
  return offer(installation,lease,binding,now,null);
 }
 /** A repeated exact lease may reconcile its own write-ahead candidate.
  * No writer is admitted unless the original offer is still unstarted. */
 JSONObject offer(String installation,HubQueueContract.Lease lease,JSONObject binding,long now,CommitProof proof)throws Exception{
  HubLocalCommands.Request r=lease.request;
  if(!durableOperation(r.op)||now<0||r.expires<=now||r.expires-now>HubLocalCommands.MAX_TTL)throw new IOException("Mutation expired or unsupported");
  synchronized(HubReplayCache.class){
   String fp=fingerprint(lease.scope,r);HubQueueContract.validateMutationBinding(binding,fp);
   if(!lease.id.equals(binding.getString("lease_id")))throw new IOException("Mutation lease conflict");
   prepare();File f=path(installation,r);
   if(f.exists()){
    JSONObject j=read(f);
    if(!fp.equals(j.getString("fingerprint"))||!j.has("binding")||!canonical(binding).equals(canonical(j.getJSONObject("binding"))))throw new IOException("Mutation binding conflict");
    if("done".equals(j.getString("state"))){JSONObject result=j.getJSONObject("result");validateResult(r,result);return result;}
    if("failed".equals(j.getString("state"))){JSONObject result=j.getJSONObject("result");validateFailure(r,result);return result;}
    if("pending".equals(j.getString("state"))&&j.has("candidate")){
     JSONObject recovered=reconcileCandidate(installation,r,f,j,proof);
     if(recovered!=null)return recovered;
    }
    if(!"offered".equals(j.getString("state")))throw new Uncertain();
    return null;
   }
   admit(now);
   write(f,new JSONObject().put("fingerprint",fp).put("expires",r.expires).put("binding",binding).put("state","offered"));
   return null;
  }
 }
 /** Called only after an exact acknowledged server begin, before local writes. */
 void startOffered(String installation,HubQueueContract.Lease lease,JSONObject binding,long now)throws Exception{
  HubLocalCommands.Request r=lease.request;
  if(!durableOperation(r.op)||now<0||r.expires<=now||r.expires-now>HubLocalCommands.MAX_TTL)throw new IOException("Mutation expired or unsupported");
  synchronized(HubReplayCache.class){
   String fp=fingerprint(lease.scope,r);HubQueueContract.validateMutationBinding(binding,fp);
   File f=path(installation,r);JSONObject j=read(f);
   if(!lease.id.equals(binding.getString("lease_id"))||!fp.equals(j.getString("fingerprint"))||!j.has("binding")||!canonical(binding).equals(canonical(j.getJSONObject("binding")))||!"offered".equals(j.getString("state")))throw new IOException("Mutation start conflict");
   j.put("state","pending");write(f,j);
  }
 }
 /** Missing or expired evidence is unknown, not proof of nonexecution.
  * Legacy rows cannot acquire a new lease binding retroactively.
  */
 @FunctionalInterface interface CommitProof {boolean verified(JSONObject result,String marker)throws Exception;}
 private static String commitMarker(String installation,HubLocalCommands.Request r,JSONObject row,JSONObject candidate)throws Exception{
  return MeshRevision.hash(installation+"\n"+r.id+"\n"+row.getString("fingerprint")+"\n"+canonical(row.getJSONObject("binding"))+"\n"+canonical(candidate));
 }
 /** Persist exact native-generated candidate before resource commit. This is
  * intent, not completion; it never permits another execution. */
 String stageCommit(String installation,String scope,HubLocalCommands.Request r,JSONObject candidate)throws Exception{
  if(!durableOperation(r.op))throw new IOException("Unsupported commit intent");
  synchronized(HubReplayCache.class){
   validateResult(r,candidate);File f=path(installation,r);JSONObject j=read(f);
   if(!fingerprint(scope,r).equals(j.getString("fingerprint"))||!j.has("binding")||!"pending".equals(j.getString("state"))||j.has("candidate"))throw new IOException("Mutation commit intent conflict");
   j.put("candidate",new JSONObject(candidate.toString()));write(f,j);
   return commitMarker(installation,r,j,candidate);
  }
 }
 /** Shared readback and ledger finalization for exact-lease delivery and
  * checkpoint. Caller holds the existing journal lock and validates binding.
  * Null means not proven, never permission to execute the writer. */
 private static JSONObject reconcileCandidate(String installation,HubLocalCommands.Request r,File file,JSONObject row,CommitProof proof)throws Exception{
  if(proof==null)return null;
  JSONObject candidate=row.getJSONObject("candidate");validateResult(r,candidate);
  if(!proof.verified(new JSONObject(candidate.toString()),commitMarker(installation,r,row,candidate)))return null;
  row.remove("candidate");row.put("state","done").put("result",candidate);write(file,row);
  return candidate;
 }
 JSONObject checkpointDurable(String installation,String scope,HubLocalCommands.Request r,long now,long permissionEpoch,long moduleEpoch)throws Exception{
  return checkpointDurable(installation,scope,r,now,permissionEpoch,moduleEpoch,null);
 }
 @FunctionalInterface interface SlotProof {boolean unused(String slot)throws Exception;}
 JSONObject checkpointDurable(String installation,String scope,HubLocalCommands.Request r,long now,long permissionEpoch,long moduleEpoch,CommitProof proof)throws Exception{
  return checkpointDurable(installation,scope,r,now,permissionEpoch,moduleEpoch,proof,null,null);
 }
 // Only the scoped write-ahead contract permits negative commit proof. The
 // journal must be present, exact, expired, and have no candidate; the reserved
 // output and metadata must be absent. Caller serializes with native writes.
 JSONObject checkpointDurable(String installation,String scope,HubLocalCommands.Request r,long now,long permissionEpoch,long moduleEpoch,CommitProof proof,HubQueueContract.AbortAuthorization abort,SlotProof unused)throws Exception{
  if(!durableOperation(r.op)||now<0||permissionEpoch<0||moduleEpoch<0)throw new IOException("Checkpoint identity");
  synchronized(HubReplayCache.class){
   JSONObject report=new JSONObject().put("original_request_id",r.id).put("operation",r.op).put("original_expires_at",r.expires).put("retry_authorized",false);
   if(r.expires>now&&r.expires-now>HubLocalCommands.MAX_TTL)throw new IOException("Checkpoint expiry");
   File f=path(installation,r);
   if(!root.exists())return report.put("state","unknown");
   if(!root.isDirectory()||Files.isSymbolicLink(root.toPath()))throw new IOException("Mutation storage unavailable");
   if(!Files.exists(f.toPath(),LinkOption.NOFOLLOW_LINKS))return report.put("state","unknown");
   JSONObject j=read(f);
   if(!fingerprint(scope,r).equals(j.getString("fingerprint")))throw new IOException("Mutation identity conflict");
   if(!j.has("binding")||now>=r.expires&&now-r.expires>=DURABLE_GRACE)return report.put("state","unknown");
   JSONObject binding=j.getJSONObject("binding");
   if(binding.getLong("permission_epoch")!=permissionEpoch||binding.getLong("module_epoch")!=moduleEpoch)return report.put("state","unknown");
   if(abort!=null&&!abort.matches(installation,scope,r,binding,now))throw new IOException("Abort journal binding mismatch");
   report.put("binding",binding);
   String state=j.getString("state");
   if("offered".equals(state))return report.put("state","never_started");
   if("aborted".equals(state))return j.has("abort")?report.put("state","failed_before_commit").put("model_slot",r.args.getString("model_slot")).put("proof_protocol",HubQueueContract.SCOPED_ABORT).put("abort_evidence",j.getJSONObject("abort")):report.put("state","started");
   if("pending".equals(state)||"failed".equals(state)){
    if(!j.has("candidate")){
     if(abort!=null&&unused!=null&&now>=r.expires&&HubQueueContract.CREATOR.equals(scope)&&HubLocalCommands.ikiWritesModel(r.op)&&r.args.has("model_slot")){
      String slot=HubModelSlot.derive(installation,r.id);
      if(slot.equals(r.args.getString("model_slot"))&&!slot.equals(r.args.optString("model_id"))&&unused.unused(slot)){
       j.remove("result");j.put("state","aborted").put("abort",abort.evidence());write(f,j);
       return report.put("state","failed_before_commit").put("model_slot",slot).put("proof_protocol",HubQueueContract.SCOPED_ABORT).put("abort_evidence",j.getJSONObject("abort"));
      }
     }
     return report.put("state","started");
    }
    if(reconcileCandidate(installation,r,f,j,proof)==null)return report.put("state","started");
   }
   JSONObject result=j.getJSONObject("result");validateResult(r,result);
   return report.put("state","completed").put("native_receipt",result);
  }
 }
 /** A terminal, verified pre-commit failure can supply the recovery
  * publication origin immediately. An unresolved pending Create must
  * still expire first. Neither path authorizes replay or alters that
  * journal. The separate publication must verify an unused slot. */
 JSONObject recoveryPublicationOrigin(String installation,String scope,HubLocalCommands.Request r,long now,long permissionEpoch,long moduleEpoch)throws Exception{
  if(!"iki.create".equals(r.op)||!HubQueueContract.CREATOR.equals(scope)||now<0||permissionEpoch<0||moduleEpoch<0||(now<r.expires?r.expires-now>HubLocalCommands.MAX_TTL:now-r.expires>=DURABLE_GRACE)||!HubModelSlot.derive(installation,r.id).equals(r.args.optString("model_slot")))throw new IOException("Recovery publication origin unavailable");
  synchronized(HubReplayCache.class){
   File f=path(installation,r);
   if(!root.isDirectory()||Files.isSymbolicLink(root.toPath())||!Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Original Create journal unavailable");
   JSONObject j=read(f);
   if(!fingerprint(scope,r).equals(j.getString("fingerprint"))||!j.has("binding")||j.has("candidate"))throw new IOException("Original Create commit uncertain or already resolved");
   JSONObject binding=j.getJSONObject("binding");
   HubQueueContract.validateMutationBinding(binding,fingerprint(scope,r));
   if(binding.getLong("permission_epoch")!=permissionEpoch||binding.getLong("module_epoch")!=moduleEpoch)throw new IOException("Recovery publication origin revoked");
   String state=j.getString("state");
   if("failed".equals(state)){
    // Only failBeforeCommit's existing exact error receipt is terminal.
    // Exact redelivery returns that receipt; stageCommit refuses it.
    validateFailure(r,j.getJSONObject("result"));
   }else if(!"pending".equals(state)||now<r.expires)throw new IOException("Original Create commit uncertain or already resolved");
   return new JSONObject(binding.toString());
  }
 }
 /** Only a fresh serialized scoped execution with no write-ahead candidate
  * and a verified unused slot can record a local error. Never reinterpret a
  * restarted pending mutation as a failure. */
 JSONObject failBeforeCommit(String installation,HubQueueContract.Lease lease,SlotProof unused)throws Exception{
  HubLocalCommands.Request r=lease.request;
  if(!HubLocalCommands.ikiWritesModel(r.op)||!HubQueueContract.CREATOR.equals(lease.scope)||unused==null||!r.args.has("model_slot"))throw new Uncertain();
  synchronized(HubReplayCache.class){
   File f=path(installation,r);JSONObject j=read(f);
   String slot=HubModelSlot.derive(installation,r.id);
   if(!slot.equals(r.args.getString("model_slot"))||slot.equals(r.args.optString("model_id"))||!fingerprint(lease.scope,r).equals(j.getString("fingerprint"))||!j.has("binding")||!lease.id.equals(j.getJSONObject("binding").getString("lease_id"))||!"pending".equals(j.getString("state"))||j.has("candidate")||!unused.unused(slot))throw new Uncertain();
   JSONObject result=HubQueueContract.failure(lease);validateFailure(r,result);
   j.put("state","failed").put("result",result);write(f,j);
   return result;
  }
 }
 private static void validateFailure(HubLocalCommands.Request r,JSONObject result)throws Exception{
  if(!HubLocalCommands.ikiWritesModel(r.op)||!HubLocalCommands.PROTOCOL.equals(result.optString("protocol"))||!r.id.equals(result.optString("request_id"))||!r.op.equals(result.optString("operation"))||!"android-local".equals(result.optString("source"))||!"error".equals(result.optString("status"))||!"local_command_failed".equals(result.optString("error"))||result.length()!=6)throw new IOException("Mutation failure receipt invalid");
 }
 private static void validateResult(HubLocalCommands.Request r,JSONObject result)throws Exception{
  if(result==null||!HubLocalCommands.PROTOCOL.equals(result.optString("protocol"))||!r.id.equals(result.optString("request_id"))||!r.op.equals(result.optString("operation"))||!"android-local".equals(result.optString("source"))||!"ok".equals(result.optString("status"))||!(result.opt("result") instanceof JSONObject)||result.toString().getBytes(StandardCharsets.UTF_8).length>MAX_RECEIPT)throw new IOException("Mutation receipt invalid");
  if(r.args.has("model_slot")&&!r.args.getString("model_slot").equals(result.getJSONObject("result").optString("model_id")))throw new IOException("Mutation model slot mismatch");
 }
 void complete(String installation,String scope,HubLocalCommands.Request r,JSONObject result)throws Exception{
  if(!tracked(r.op))return;
  synchronized(HubReplayCache.class){
   validateResult(r,result);File f=path(installation,r);JSONObject old=read(f);
   if(!fingerprint(scope,r).equals(old.getString("fingerprint"))||!"pending".equals(old.getString("state")))throw new IOException("Mutation journal conflict");
   if(old.has("candidate")&&!canonical(old.getJSONObject("candidate")).equals(canonical(result)))throw new IOException("Mutation result differs from commit intent");
   old.remove("candidate");old.put("state","done").put("result",result);write(f,old);
  }
 }
}
