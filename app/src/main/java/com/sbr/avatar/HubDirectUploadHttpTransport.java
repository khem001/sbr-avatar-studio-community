package com.sbr.avatar;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Proposed PUT contract only. No queue registration, negotiation or capability advertisement. */
final class HubDirectUploadHttpTransport implements HubDirectUploadJob.Transport {
 static final String PROTOCOL="sbr-avatar-direct-upload/1";
 private final JSONObject credential;
 private final String session;private final long expiry;
 private final HubDirectUploadJob.Binding expected;
 private final HubDirectUploadJob.Progress progress;
 HubDirectUploadHttpTransport(JSONObject credentials,String capability,String session,long expiry,HubDirectUploadJob.Binding expected)throws Exception{this(credentials,capability,session,expiry,expected,null);}
 HubDirectUploadHttpTransport(JSONObject credentials,String capability,String session,long expiry,HubDirectUploadJob.Binding expected,HubDirectUploadJob.Progress progress)throws Exception{
  this.progress=progress;
  HubCredentials.validate(credentials);long now=System.currentTimeMillis()/1000;
  if(!PROTOCOL.equals(capability)||!HubBootstrap.token(session)||expiry<=now||expiry-now>HubLocalCommands.MAX_TTL||expected==null||!HubDirectUploadJob.PNG.equals(expected.type))throw new IOException("Upload not negotiated");
  this.credential=new JSONObject(credentials.toString());this.session=session;this.expiry=Math.min(expiry,this.credential.getLong("expires_at"));this.expected=expected;
 }
 @Override public HubDirectUploadJob.Receipt send(HubDirectUploadJob.Binding binding,HubDirectUploadJob.Body body,BooleanSupplier permitted)throws Exception{
  BooleanSupplier active=()->permitted.getAsBoolean()&&System.currentTimeMillis()/1000<expiry;
  HubDirectUploadJob.check(active);HubCredentials.validate(credential);
  if(!expected.matches(binding))throw new IOException("Upload not negotiated");
  // Consume the verified one-shot snapshot on the queue worker before starting network I/O.
  // An abandoned network worker has only immutable bounded bytes, not the staging file.
  ByteArrayOutputStream snapshot=new ByteArrayOutputStream((int)binding.bytes);
  body.writeTo(snapshot);
  byte[] payload=snapshot.toByteArray();
  if(payload.length!=binding.bytes)throw new IOException("Upload content mismatch");
  HubDirectUploadJob.check(active);
  return HubDirectDeadline.run(45_000,active,allow->sendBounded(binding,payload,allow));
 }
 private HubDirectUploadJob.Receipt sendBounded(HubDirectUploadJob.Binding binding,byte[] payload,BooleanSupplier active)throws Exception{
  HubDirectUploadJob.check(active);
  String stage="Direct PUT body";
  HttpsURLConnection c=(HttpsURLConnection)new URL(HubBootstrap.ORIGIN+"/api/connect/avatar/transfers/"+binding.id+"/content").openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestMethod("PUT");c.setDoOutput(true);c.setFixedLengthStreamingMode(binding.bytes);
   c.setRequestProperty("Content-Type",binding.type);c.setRequestProperty("Accept","application/json");c.setRequestProperty("Accept-Encoding","identity");
   c.setRequestProperty("OAI-Sites-Authorization","Bearer "+credential.getString("service_token"));c.setRequestProperty("Authorization","Bearer "+credential.getString("installation_token"));
   c.setRequestProperty(HubDirectHttpTransport.SESSION_HEADER,session);c.setRequestProperty("X-SBR-Content-SHA256",binding.hash);
   try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.PUT_BODY)){
   HubDirectUploadJob.check(active);try(OutputStream out=c.getOutputStream()){
    for(int offset=0;offset<payload.length;){HubDirectUploadJob.check(active);int n=Math.min(65536,payload.length-offset);out.write(payload,offset,n);offset+=n;HubDirectUploadJob.check(active);if(progress!=null)progress.bytes(offset,binding.bytes);}
   }
   span.bytes(payload.length);span.ok();}
   stage="Direct PUT response";
   int status;try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.PUT_HEADERS)){HubDirectUploadJob.check(active);status=c.getResponseCode();span.http(status);HubDirectUploadJob.check(active);span.ok();}
   if(status!=200&&status!=201)throw new IOException("Direct PUT HTTP "+status);
   stage="Direct PUT framing";
   int size;try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.PUT_FRAMING)){
   Map<String,List<String>> headers=c.getHeaderFields();HubDirectHeaders.requireNoTransferEncoding(headers);
   String type=HubDirectHeaders.single(headers,"Content-Type"),encoding=HubDirectHeaders.single(headers,"Content-Encoding"),length=HubDirectHeaders.single(headers,"Content-Length");
   if(type==null||!type.matches("(?i)application/json(?:;\\s*charset=utf-8)?")||encoding!=null&&!"identity".equalsIgnoreCase(encoding)||length==null||!length.matches("[1-9][0-9]{0,3}"))throw new IOException("Upload receipt headers");
   size=Integer.parseInt(length);if(size>4096)throw new IOException("Upload receipt size");span.ok();}
   byte[] bytes=new byte[size];
   stage="Direct PUT receipt";
   try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.PUT_RECEIPT)){
   try(InputStream in=c.getInputStream()){
    int pos=0;while(pos<size){HubDirectUploadJob.check(active);int n=in.read(bytes,pos,size-pos);if(n<=0)throw new EOFException("Upload receipt truncated");pos+=n;}
    HubDirectUploadJob.check(active);if(in.read()!=-1)throw new IOException("Upload receipt length");
   }
   JSONObject receipt=new JSONObject(TextureArchive.text(bytes));
   Object total=receipt.get("total_bytes");if(!(total instanceof Integer)&&!(total instanceof Long))throw new IOException("Upload receipt size type");
   for(String field:new String[]{"protocol","transfer_id","sha256","content_type"})if(!(receipt.get(field) instanceof String))throw new IOException("Upload receipt field type");
   if(receipt.length()!=6||!PROTOCOL.equals(receipt.getString("protocol"))||!Boolean.TRUE.equals(receipt.get("stored")))throw new IOException("Upload receipt contract");
   HubDirectUploadJob.Binding acknowledged=new HubDirectUploadJob.Binding(receipt.getString("transfer_id"),receipt.getString("sha256"),receipt.getString("content_type"),receipt.getLong("total_bytes"));
   if(!binding.matches(acknowledged))throw new IOException("Upload receipt mismatch");
   HubDirectUploadJob.check(active);span.bytes(bytes.length);span.ok();return new HubDirectUploadJob.Receipt(acknowledged,true,receipt.toString());}
  }catch(InterruptedIOException e){throw e;}
  catch(IOException e){if(e.getMessage()!=null&&e.getMessage().matches("Direct PUT HTTP [1-5][0-9]{2}"))throw e;throw new IOException(stage,e);}
  finally{c.disconnect();}
 }
}
