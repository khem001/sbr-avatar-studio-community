package com.sbr.avatar;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Fixed-origin authenticated HTTPS. Queue routes require negotiated capability at caller. No redirects or token logging. */
final class HubTransport {
 static final int MAX_REPLY=64*1024;
 // A short poll may lose a committed lease on a slow network. Permit bounded
 // response time for transport only; command expiry is never extended.
 static int readTimeout(String route){
  if("/api/connect/avatar/poll".equals(route)||"/api/connect/avatar/complete".equals(route))return 30000;
  if("/api/connect/health".equals(route)||"/api/connect/avatar/push/register".equals(route))return 20000;
  return 15000;
 }
 static JSONObject pair(JSONObject bootstrap,String deviceName)throws Exception{
  JSONObject body=new JSONObject().put("app_id",HubBootstrap.APP).put("code",bootstrap.getString("pairing_code")).put("name",deviceName);
  JSONObject result=post("/api/connect/pair",bootstrap.getString("service_token"),null,body);
  JSONObject credential=new JSONObject().put("origin",HubBootstrap.ORIGIN).put("app_id",result.getString("app_id")).put("protocol",HubBootstrap.PROTOCOL)
    .put("installation_id",result.getString("installation_id")).put("installation_token",result.getString("installation_token"))
    .put("service_token",bootstrap.getString("service_token")).put("expires_at",result.getLong("expires_at"));
  HubCredentials.validate(credential);return credential;
 }
 static JSONObject health(JSONObject credential)throws Exception{return health(credential,()->true);}
 static JSONObject health(JSONObject credential,java.util.function.BooleanSupplier permit)throws Exception{
  HubCredentials.validate(credential);
  JSONObject reply=post("/api/connect/health",credential.getString("service_token"),credential.getString("installation_token"),new JSONObject(),permit);
  if(reply.has("app_id")&&!HubBootstrap.APP.equals(reply.getString("app_id")))throw new IOException("Wrong app");
  if(reply.has("installation_id")&&!credential.getString("installation_id").equals(reply.getString("installation_id")))throw new IOException("Wrong installation");
  if(reply.has("protocol")&&!HubBootstrap.PROTOCOL.equals(reply.getString("protocol")))throw new IOException("Wrong protocol");
  if(reply.has("error")||reply.has("ok")&&!reply.optBoolean("ok",false))throw new IOException("Health rejected");
  return reply;
 }
 static byte[] read(InputStream raw,int max)throws IOException{
  if(raw==null)throw new IOException("Missing stream");try(InputStream in=raw;ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(n>max-out.size())throw new IOException("Input too large");out.write(b,0,n);}return out.toByteArray();
  }
 }
 static JSONObject poll(JSONObject credential,String scope)throws Exception{return poll(credential,scope,()->true);}
 static JSONObject poll(JSONObject credential,String scope,java.util.function.BooleanSupplier permit)throws Exception{
  HubCredentials.validate(credential);
  return post("/api/connect/avatar/poll",credential.getString("service_token"),credential.getString("installation_token"),HubQueueContract.pollBody(credential.getString("installation_id"),scope),permit);
 }
 static JSONObject directPoll(JSONObject credential,String scope,boolean recovery)throws Exception{return directPoll(credential,scope,recovery,()->true);}
 static JSONObject directPoll(JSONObject credential,String scope,boolean recovery,java.util.function.BooleanSupplier permit)throws Exception{
  HubCredentials.validate(credential);
  return post("/api/connect/avatar/poll",credential.getString("service_token"),credential.getString("installation_token"),HubQueueContract.directPollBody(credential.getString("installation_id"),scope,recovery),permit);
 }
 static JSONObject diagnosticsPoll(JSONObject credential,String scope,boolean direct,boolean recovery,boolean granted)throws Exception{return diagnosticsPoll(credential,scope,direct,recovery,granted,()->true);}
 static JSONObject diagnosticsPoll(JSONObject credential,String scope,boolean direct,boolean recovery,boolean granted,java.util.function.BooleanSupplier permit)throws Exception{
  HubCredentials.validate(credential);
  JSONObject body=direct?HubQueueContract.directPollBody(credential.getString("installation_id"),scope,recovery):HubQueueContract.pollBody(credential.getString("installation_id"),scope);
  return post("/api/connect/avatar/poll",credential.getString("service_token"),credential.getString("installation_token"),HubRemoteDiagnostics.advertise(body,granted),permit);
 }
 static JSONObject beginMutation(JSONObject credential,HubQueueContract.Lease lease,JSONObject binding,java.util.function.BooleanSupplier permit)throws Exception{
  HubCredentials.validate(credential);
  return post("/api/connect/avatar/begin",credential.getString("service_token"),credential.getString("installation_token"),HubQueueContract.beginBody(credential.getString("installation_id"),lease,binding),permit);
 }
 static JSONObject completeDiagnostics(JSONObject credential,HubQueueContract.Lease lease,JSONObject result,java.util.function.BooleanSupplier permit)throws Exception{
  HubCredentials.validate(credential);HubRemoteDiagnostics.check(permit);
  return post("/api/connect/avatar/complete",credential.getString("service_token"),credential.getString("installation_token"),HubQueueContract.completion(credential.getString("installation_id"),lease,result),permit);
 }
 static JSONObject complete(JSONObject credential,HubQueueContract.Lease lease,JSONObject result)throws Exception{return complete(credential,lease,result,()->true);}
 static JSONObject complete(JSONObject credential,HubQueueContract.Lease lease,JSONObject result,java.util.function.BooleanSupplier permit)throws Exception{
  HubCredentials.validate(credential);
  return post("/api/connect/avatar/complete",credential.getString("service_token"),credential.getString("installation_token"),HubQueueContract.completion(credential.getString("installation_id"),lease,result),permit);
 }
 static JSONObject registerPush(JSONObject credential,String token,String scope)throws Exception{return registerPush(credential,token,scope,()->true);}
 static JSONObject registerPush(JSONObject credential,String token,String scope,java.util.function.BooleanSupplier permit)throws Exception{
  HubCredentials.validate(credential);
  return post("/api/connect/avatar/push/register",credential.getString("service_token"),credential.getString("installation_token"),HubWakePolicy.registration(credential.getString("installation_id"),token,scope),permit);
 }
 private static JSONObject post(String route,String service,String installation,JSONObject body)throws Exception{return post(route,service,installation,body,()->true);}
 private static JSONObject post(String route,String service,String installation,JSONObject body,java.util.function.BooleanSupplier permit)throws Exception{
  HubRemoteDiagnostics.check(permit);
  if(!HubBootstrap.enabled())throw new IOException("Connect not configured");
  boolean queue=route.equals("/api/connect/avatar/poll")||route.equals("/api/connect/avatar/complete")||route.equals("/api/connect/avatar/begin")||route.equals("/api/connect/avatar/push/register");
  if(!queue&&!route.equals("/api/connect/pair")&&!route.equals("/api/connect/health"))throw new IOException("Route not allowed");
  if(queue&&installation==null)throw new IOException("Installation required");
  if(!HubBootstrap.token(service)||(installation!=null&&!HubBootstrap.token(installation)))throw new IOException("Invalid authentication");
  byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>(queue?HubLocalCommands.MAX_RESULT+4096:4096))throw new IOException("Request too large");
  HttpsURLConnection c=(HttpsURLConnection)new URL(HubBootstrap.ORIGIN+route).openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(readTimeout(route));c.setUseCaches(false);c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(bytes.length);
   c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Accept","application/json");c.setRequestProperty("OAI-Sites-Authorization","Bearer "+service);
   if(installation!=null)c.setRequestProperty("Authorization","Bearer "+installation);
   HubRemoteDiagnostics.check(permit);try(OutputStream out=c.getOutputStream()){for(int offset=0;offset<bytes.length;){HubRemoteDiagnostics.check(permit);int n=Math.min(4096,bytes.length-offset);out.write(bytes,offset,n);offset+=n;}HubRemoteDiagnostics.check(permit);}
   int code=c.getResponseCode();HubRemoteDiagnostics.check(permit);if(code<200||code>=300)throw new IOException("Hub HTTP "+code);
   String contentType=c.getContentType();if(contentType==null||!contentType.toLowerCase(java.util.Locale.ROOT).startsWith("application/json"))throw new IOException("Hub did not return JSON");
   JSONObject result=new JSONObject(new String(read(c.getInputStream(),MAX_REPLY),StandardCharsets.UTF_8));HubRemoteDiagnostics.check(permit);if(result.has("error")||result.has("ok")&&!result.optBoolean("ok",false))throw new IOException("Hub rejected request");
   return result;
  }finally{c.disconnect();}
 }
}
