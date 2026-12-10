package com.sbr.avatar;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Proposed Site/Android control plane. Not part of the live 27-operation allowlist. */
final class HubDirectSession {
 static final String PROTOCOL="sbr-avatar-direct-session/1",GET="hub_to_android",PUT="android_to_hub",PNG="image/png";
 static final String RECEIPT_PROTOCOL="sbr-avatar-direct-receipt/1";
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
  boolean get="asset.fetch".equals(op);require(get||"draft.preview_upload".equals(op));
  if(get)HubLocalCommands.keys(args,"transfer_id","sha256","total_bytes");
  else HubLocalCommands.keys(args,"transfer_id","sha256","total_bytes","project_id","revision");
  return new Request(installation,request,lease,str(args,"transfer_id",ID),get?GET:PUT,str(args,"sha256",HASH),(int)integer(args,"total_bytes",1,HubDirectPngResponse.MAX_BYTES),get?null:str(args,"project_id",PROJECT),get?0:integer(args,"revision",1,Long.MAX_VALUE),requestExpiry);
 }
 static boolean candidateOperation(String op){return "asset.fetch".equals(op)||"draft.preview_upload".equals(op);}
 static boolean qaAllowed(boolean build,JSONObject health,String installation,String scope){return build&&"avatar.creator".equals(scope)&&enabled(health,installation);}
 static boolean candidateLease(JSONObject reply){JSONObject r=reply==null?null:reply.optJSONObject("request");return r!=null&&candidateOperation(r.optString("operation"));}
 static boolean enabled(JSONObject health,String installation){
  return health!=null&&HubQueueContract.supported(health,installation)&&HubDraftCommands.CAPABILITY.equals(health.optString("avatar_creator_protocol"))&&PROTOCOL.equals(health.optString("avatar_direct_session_protocol"))&&Boolean.TRUE.equals(health.opt("avatar_direct_qa_enabled"));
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
