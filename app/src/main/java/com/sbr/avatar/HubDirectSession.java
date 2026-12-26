package com.sbr.avatar;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Direct PNG control plane; authenticated negotiated capability, no separate build profile. */
final class HubDirectSession {
 static final String PROTOCOL=HubQueueContract.DIRECT_PROTOCOL,GET="hub_to_android",PUT="android_to_hub",PNG="image/png";
 static final String RECEIPT_PROTOCOL="sbr-avatar-direct-receipt/1";
 static final String BATCH_GET_PROTOCOL="sbr-avatar-direct-get-batch/1",BATCH_GET_OP="asset.fetch_batch";
 static final String IKI_PREVIEW_PROTOCOL="sbr-iki-preview-direct/1",IKI_PREVIEW_OP="iki.preview_upload";
 static final int MAX_JSON=4096;
 static final long MAX_SAFE_INTEGER=9007199254740991L;
 private static void require(boolean ok)throws IOException{if(!ok)throw new IOException("Direct session contract");}
 static JSONObject bounded(String raw)throws Exception{
  require(raw!=null&&raw.getBytes(StandardCharsets.UTF_8).length<=MAX_JSON);
  return new JSONObject(raw);
 }
 private static String str(JSONObject j,String key,String pattern)throws Exception{
  Object v=j.get(key);require(v instanceof String&&((String)v).matches(pattern));return (String)v;
 }
 private static long integer(JSONObject j,String k,long min,long max)throws Exception{
  Object v=j.get(k);require(v instanceof Integer||v instanceof Long);long n=((Number)v).longValue();require(n>=min&&n<=max&&n<=MAX_SAFE_INTEGER);return n;
 }
 private static final String ID="[A-Za-z0-9_-]{1,100}",INSTALL="[A-Za-z0-9_-]{1,128}",LEASE="[A-Za-z0-9_-]{20,128}",HASH="[a-f0-9]{64}",PROJECT="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
 static final class Request {
  final String installation,request,lease,id,direction,hash,project;
  final int bytes;final long revision,expiry;
  private Request(String i,String r,String l,String t,String d,String h,int b,String p,long rev,long e){installation=i;request=r;lease=l;id=t;direction=d;hash=h;bytes=b;project=p;revision=rev;expiry=e;}
  JSONObject binding()throws Exception{
   return new JSONObject().put("protocol",PROTOCOL).put("installation_id",installation).put("scope","avatar.creator").put("request_id",request).put("lease_id",lease).put("transfer_id",id).put("direction",direction).put("sha256",hash).put("total_bytes",bytes).put("content_type",PNG).put("project_id",project==null?JSONObject.NULL:project).put("revision",revision);
  }
 }
 /** Inputs must be from the authenticated queue, never from arbitrary UI or model JSON. */
 static Request parse(String installation,String request,String lease,String op,long requestExpiry,JSONObject args,long now)throws Exception{
  require(installation!=null&&installation.matches(INSTALL)&&request!=null&&request.matches("[A-Za-z0-9_-]{1,80}")&&lease!=null&&lease.matches(LEASE)&&now>=0&&requestExpiry<=MAX_SAFE_INTEGER&&requestExpiry>now&&requestExpiry-now<=600);
  boolean get="asset.fetch".equals(op),iki=IKI_PREVIEW_OP.equals(op);require(get||uploadOperation(op));
  if(get)HubLocalCommands.keys(args,"transfer_id","sha256","total_bytes");
  else HubLocalCommands.keys(args,"transfer_id","sha256","total_bytes","project_id","revision");
  return new Request(installation,request,lease,str(args,"transfer_id",ID),get?GET:PUT,str(args,"sha256",HASH),(int)integer(args,"total_bytes",1,HubDirectPngResponse.MAX_BYTES),get?null:str(args,"project_id",iki?HASH:PROJECT),get?0:integer(args,"revision",1,iki?1:Long.MAX_VALUE),requestExpiry);
 }
 static boolean uploadOperation(String op){return "draft.preview_upload".equals(op)||IKI_PREVIEW_OP.equals(op);}
 static boolean candidateOperation(String op){return "asset.fetch".equals(op)||BATCH_GET_OP.equals(op)||uploadOperation(op);}
 static boolean batchGetEnabled(JSONObject health,String installation){
  return enabled(health,installation)&&HubLocalCommands.ikiAgentSupported(health,installation)&&BATCH_GET_PROTOCOL.equals(health.optString("avatar_direct_get_batch_protocol"));
 }
 /** One authenticated queue lease, distinct existing transfer identities.
  * Validate the complete manifest before any control or binary exchange. */
 static java.util.List<Request> parseBatchGet(JSONObject health,String installation,String request,String lease,long expiry,JSONObject args,long now)throws Exception{
  require(batchGetEnabled(health,installation));
  HubLocalCommands.keys(args,"batch_protocol","assets");
  require(BATCH_GET_PROTOCOL.equals(args.get("batch_protocol"))&&args.toString().getBytes(StandardCharsets.UTF_8).length<=MAX_JSON);
  JSONArray rows=args.getJSONArray("assets");
  require(rows.length()>=1&&rows.length()<=HubDirectTransferJob.MAX_FILES);
  java.util.List<Request> children=new java.util.ArrayList<>();
  java.util.Set<String> ids=new java.util.HashSet<>(),hashes=new java.util.HashSet<>();long bytes=0;
  for(int i=0;i<rows.length();i++){
   Request r=parse(installation,request,lease,"asset.fetch",expiry,rows.getJSONObject(i),now);
   require(ids.add(r.id)&&hashes.add(r.hash));bytes+=r.bytes;require(bytes<=HubDirectTransferJob.MAX_BATCH_BYTES);
   children.add(r);
  }
  return java.util.Collections.unmodifiableList(children);
 }
 interface Download{JSONObject run(Request request)throws Exception;}
 /** A child returns only after its existing dispatcher has verified the PNG,
  * persisted evidence and validated server completion. Never synthesize a
  * batch ACK or retry a failed child. The Hub closes the parent only after
  * all immutable manifest children are individually completed. */
 static JSONObject downloadBatch(JSONObject health,String installation,String request,String lease,long expiry,JSONObject args,java.util.function.BooleanSupplier permitted,java.util.function.LongSupplier clock,Download download,java.util.function.IntConsumer progress)throws Exception{
  require(download!=null&&clock!=null);
  HubDirectUploadJob.check(permitted);
  java.util.List<Request> children=parseBatchGet(health,installation,request,lease,expiry,args,clock.getAsLong());
  JSONArray completed=new JSONArray();
  try(HubDiagnosticTrace.Batch metrics=HubDiagnosticTrace.batch(HubDiagnosticTrace.Phase.DIRECT_GET_BATCH,children.size())){
  for(Request child:children){
   final int index=completed.length();long started=System.nanoTime();
   try{
   HubDirectUploadJob.check(permitted);require(clock.getAsLong()<expiry);
   JSONObject evidence=download.run(child);
   HubDirectUploadJob.check(permitted);
   require(clock.getAsLong()<expiry&&evidence!=null&&evidence.length()==17);
   same(child.binding(),evidence);
   require("native_stored".equals(evidence.get("state"))&&"android-local".equals(evidence.get("source")));
   integer(evidence,"permission_epoch",0,MAX_SAFE_INTEGER);integer(evidence,"module_epoch",0,MAX_SAFE_INTEGER);
   integer(evidence,"expires_at",1,expiry);
   completed.put(evidence.getString("transfer_id"));
   metrics.item(index,HubDiagnosticTrace.BatchState.VERIFIED,started,child.bytes,null);
   }catch(Exception|LinkageError|OutOfMemoryError e){metrics.item(index,HubDiagnosticTrace.BatchState.ERROR,started,-1,null);throw e;}
   if(progress!=null)progress.accept(completed.length());
  }
  HubDirectUploadJob.check(permitted);
  JSONObject summary=new JSONObject().put("batch_protocol",BATCH_GET_PROTOCOL).put("completed_transfers",completed).put("total",children.size());
  metrics.finish();return summary;
  }
 }
 static boolean ikiPreviewEnabled(JSONObject health,String installation){
  return enabled(health,installation)&&HubLocalCommands.ikiAgentSupported(health,installation)&&IKI_PREVIEW_PROTOCOL.equals(health.optString("avatar_iki_preview_direct_protocol"));
 }
 /** Cache keys are intentionally distinct: UUID for legacy drafts, hex SHA
  * for Iki model+revision identities. No cross-cache fallback. */
 static boolean ikiPreview(Request request){return request!=null&&PUT.equals(request.direction)&&request.project!=null&&request.project.matches(HASH);}
 static boolean requestAllowed(JSONObject health,Request request){
  return request!=null&&enabled(health,request.installation)&&(!PUT.equals(request.direction)||(ikiPreview(request)?ikiPreviewEnabled(health,request.installation):HubQueueContract.legacyCreatorSupported(health,request.installation)));
 }
 static boolean directAllowed(JSONObject health,String installation,String scope){return "avatar.creator".equals(scope)&&enabled(health,installation);}
 static boolean candidateLease(JSONObject reply){JSONObject r=reply==null?null:reply.optJSONObject("request");return r!=null&&candidateOperation(r.optString("operation"));}
 static boolean enabled(JSONObject health,String installation){
  return HubQueueContract.directSupported(health,installation);
 }
 static boolean receiptEnabled(JSONObject health,String installation){
  return enabled(health,installation)&&RECEIPT_PROTOCOL.equals(health.opt("avatar_direct_receipt_reconciliation_protocol"));
 }
 static boolean recoveryRequired(JSONObject reply){return reply!=null&&"empty".equals(reply.opt("state"))&&Boolean.TRUE.equals(reply.opt("recovery_required"));}
 static final class Session {
  final Request request;final String token;final long permissionEpoch,moduleEpoch,expiry;
  private Session(Request r,String t,long p,long m,long e){request=r;token=t;permissionEpoch=p;moduleEpoch=m;expiry=e;}
  JSONObject statusRequest()throws Exception{return request.binding().put("permission_epoch",permissionEpoch).put("module_epoch",moduleEpoch).put("expires_at",expiry);}
  JSONObject evidence(String state)throws Exception{return statusRequest().put("state",state);}
 }
 static void same(JSONObject expected,JSONObject actual)throws Exception{
  java.util.Iterator<String> it=expected.keys();
  while(it.hasNext()){String k=it.next();Object a=actual.get(k),e=expected.get(k);
   if(e instanceof Number){require((a instanceof Integer||a instanceof Long)&&((Number)a).longValue()==((Number)e).longValue());}
   else require(e.equals(a));
  }
 }
 static Session negotiate(Request r,JSONObject response,long credentialExpiry,long now)throws Exception{
  require(r!=null&&response!=null&&response.length()==r.binding().length()+4&&response.toString().getBytes(StandardCharsets.UTF_8).length<=MAX_JSON);
  same(r.binding(),response);
  long max=Math.min(r.expiry,credentialExpiry);
  require(now>=0&&max>now);
  long expiry=integer(response,"expires_at",now+1,Math.min(max,now>Long.MAX_VALUE-600?Long.MAX_VALUE:now+600));
  return new Session(r,str(response,"session","[A-Za-z0-9_-]{20,256}"),integer(response,"permission_epoch",0,Long.MAX_VALUE),integer(response,"module_epoch",0,Long.MAX_VALUE),expiry);
 }
 static JSONObject nativeAck(Session s,boolean verified,long now)throws Exception{
  require(s!=null&&verified&&now>=0&&now<s.expiry);
  return s.evidence(GET.equals(s.request.direction)?"native_stored":"server_stored_verified").put("source","android-local");
 }
 static String status(Session s,JSONObject reply,long now)throws Exception{
  require(s!=null&&reply!=null&&now>=0&&now<s.expiry);
  String state=str(reply,"state","prepared|stream|server_stored|completed|error|cancelled");
  JSONObject expected=s.evidence(state);
  require(reply.length()==expected.length()&&reply.toString().getBytes(StandardCharsets.UTF_8).length<=MAX_JSON);
  same(expected,reply);
  require(!GET.equals(s.request.direction)||!"server_stored".equals(state));
  return state;
 }
 /** One readback only after an ambiguous transport timeout on an actual ACK.
  * Never retransmit ACK/body here, extend expiry, or accept a non-completed status.
  * The caller has already persisted the exact verified local transfer. */
 interface AckExchange{JSONObject exchange()throws Exception;}
 static void completeAck(Session session,AckExchange send,AckExchange readback,java.util.function.BooleanSupplier permitted,java.util.function.LongSupplier clock)throws Exception{
  HubDirectUploadJob.check(permitted);
  require(session!=null&&clock.getAsLong()<session.expiry);
  JSONObject reply;
  try{reply=send.exchange();}
  catch(java.net.SocketTimeoutException timeout){
   // A failed or unavailable readback leaves the original timeout unresolved.
   try{
    HubDirectUploadJob.check(permitted);require(clock.getAsLong()<session.expiry);
    JSONObject proof=readback.exchange();HubDirectUploadJob.check(permitted);
    require("completed".equals(status(session,proof,clock.getAsLong())));return;
   }catch(Exception unavailable){if(unavailable!=timeout)timeout.addSuppressed(unavailable);throw timeout;}
  }
  HubDirectUploadJob.check(permitted);
  require("completed".equals(status(session,reply,clock.getAsLong())));
 }
 static JSONObject recoveredReceipt(Session s,JSONObject reply,long now)throws Exception{
  require(s!=null&&PUT.equals(s.request.direction)&&now>=0&&now<s.expiry&&reply!=null&&reply.length()==4&&reply.toString().getBytes(StandardCharsets.UTF_8).length<=MAX_JSON);
  require(RECEIPT_PROTOCOL.equals(reply.get("protocol")));
  str(reply,"state","server_stored|completed");
  JSONObject expected=s.statusRequest(),actual=reply.getJSONObject("binding");
  require(actual.length()==expected.length());same(expected,actual);
  return uploadReceipt(s.request,reply.getJSONObject("receipt"));
 }
 static JSONObject uploadReceipt(Request r,JSONObject receipt)throws Exception{
  require(r!=null&&PUT.equals(r.direction)&&receipt!=null&&receipt.length()==6&&receipt.toString().getBytes(StandardCharsets.UTF_8).length<=MAX_JSON);
  JSONObject expected=new JSONObject().put("protocol","sbr-avatar-direct-upload/1").put("transfer_id",r.id).put("sha256",r.hash).put("content_type",PNG).put("total_bytes",r.bytes).put("stored",true);
  same(expected,receipt);return expected;
 }
}
