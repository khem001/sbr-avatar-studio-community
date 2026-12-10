package com.sbr.avatar;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Fixed-origin, negotiated Direct control exchange. */
final class HubDirectControlHttp implements HubDirectDispatch.Control{
 private final JSONObject credential;
 private final HubDirectSession.Request request;
 private final BooleanSupplier permitted;
 private final boolean receiptEnabled;
 HubDirectControlHttp(JSONObject health,JSONObject credential,HubDirectSession.Request request,BooleanSupplier permitted)throws Exception{
  if(request==null||permitted==null||!HubDirectSession.enabled(health,request.installation))throw new IOException("Direct capability absent");
  HubCredentials.validate(credential);
  if(!request.installation.equals(credential.getString("installation_id")))throw new IOException("Direct installation");
  this.credential=new JSONObject(credential.toString());this.request=request;this.permitted=permitted;this.receiptEnabled=HubDirectSession.receiptEnabled(health,request.installation);
 }
 private boolean active(long expires){return permitted.getAsBoolean()&&System.currentTimeMillis()/1000<Math.min(request.expiry,expires);}
 private JSONObject post(String suffix,JSONObject body,String token,long expires)throws Exception{
  BooleanSupplier allow=()->active(expires);HubDirectUploadJob.check(allow);
  try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(suffix.endsWith("/ack")?HubDiagnosticTrace.Phase.ACK:HubDiagnosticTrace.Phase.CONTROL)){JSONObject result=HubDirectDeadline.run(30_000,allow,guard->postBounded(suffix,body,token,guard));span.ok();return result;}
 }
 private JSONObject postBounded(String suffix,JSONObject body,String token,BooleanSupplier allow)throws Exception{
  HubDirectUploadJob.check(allow);HubCredentials.validate(credential);
  byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
  if(bytes.length>HubDirectSession.MAX_JSON)throw new IOException("Direct control request size");
  HttpsURLConnection c=(HttpsURLConnection)new URL(HubBootstrap.ORIGIN+"/api/connect/avatar/transfers/"+suffix).openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(bytes.length);
   c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Accept","application/json");c.setRequestProperty("Accept-Encoding","identity");
   c.setRequestProperty("OAI-Sites-Authorization","Bearer "+credential.getString("service_token"));c.setRequestProperty("Authorization","Bearer "+credential.getString("installation_token"));
   if(token!=null){if(!HubBootstrap.token(token))throw new IOException("Direct session token");c.setRequestProperty(HubDirectHttpTransport.SESSION_HEADER,token);}
   HubDirectUploadJob.check(allow);try(OutputStream out=c.getOutputStream()){out.write(bytes);}HubDirectUploadJob.check(allow);
   int code=c.getResponseCode();HubDirectUploadJob.check(allow);
   if(code!=200)throw new IOException("Direct control HTTP "+code);
   Map<String,List<String>> h=c.getHeaderFields();
   HubDirectHeaders.requireNoTransferEncoding(h);
   String type=HubDirectHeaders.single(h,"Content-Type"),encoding=HubDirectHeaders.single(h,"Content-Encoding"),length=HubDirectHeaders.single(h,"Content-Length");
   if(type==null||!type.matches("(?i)application/json(?:;\\s*charset=utf-8)?")||encoding!=null&&!"identity".equalsIgnoreCase(encoding)||length==null||!length.matches("[1-9][0-9]{0,3}"))throw new IOException("Direct control framing");
   int n=Integer.parseInt(length);if(n>HubDirectSession.MAX_JSON)throw new IOException("Direct control response size");
   byte[] raw=new byte[n];long started=System.nanoTime();
   try(InputStream in=c.getInputStream()){
    int pos=0;while(pos<n){HubDirectUploadJob.check(allow);if(System.nanoTime()-started>15000000000L)throw new InterruptedIOException("Direct control deadline");int got=in.read(raw,pos,n-pos);if(got<=0)throw new EOFException("Direct control truncated");pos+=got;}
    HubDirectUploadJob.check(allow);if(in.read()!=-1||System.nanoTime()-started>15000000000L)throw new IOException("Direct control length/deadline");
   }
   HubDirectUploadJob.check(allow);return HubDirectSession.bounded(TextureArchive.text(raw));
  }finally{c.disconnect();}
 }
 @Override public JSONObject negotiate(JSONObject binding)throws Exception{
  JSONObject expected=request.binding();if(binding.length()!=expected.length())throw new IOException("Direct binding");HubDirectSession.same(expected,binding);
  return post("negotiate",expected,null,request.expiry);
 }
 private void sameSession(HubDirectSession.Session s)throws Exception{
  if(s==null||s.request!=request)throw new IOException("Direct control session");
 }
 @Override public JSONObject status(HubDirectSession.Session s)throws Exception{
  sameSession(s);return post(request.id+"/status",s.statusRequest(),s.token,s.expiry);
 }
 @Override public JSONObject receipt(HubDirectSession.Session s)throws Exception{
  sameSession(s);
  if(!receiptEnabled||!HubDirectSession.PUT.equals(request.direction))throw new IOException("Direct receipt capability absent");
  return post(request.id+"/receipt",s.statusRequest(),s.token,s.expiry);
 }
 @Override public JSONObject acknowledge(HubDirectSession.Session s,JSONObject evidence)throws Exception{
  sameSession(s);JSONObject expected=HubDirectSession.nativeAck(s,true,System.currentTimeMillis()/1000);
  if(evidence.length()!=expected.length())throw new IOException("Direct ACK shape");HubDirectSession.same(expected,evidence);
  return post(request.id+"/ack",expected,s.token,s.expiry);
 }
}
