package com.sbr.avatar;

import java.io.*;
import java.net.URL;
import java.util.*;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Candidate fixed-origin binary GET. Unwired: server must agree to the proposed session contract. */
final class HubDirectHttpTransport implements HubDirectInboxTransfer.Transport {
 static final String PROTOCOL="sbr-avatar-direct-png/1",SESSION_HEADER="X-SBR-Transfer-Session";
 private final JSONObject credential;
 private final String session;
 private final long expiresSeconds;
 private final HubDirectUploadJob.Progress progress;
 static final class Binding {
  final HubDirectTransferJob.Asset asset;final String etag;
  Binding(HubDirectTransferJob.Asset asset,String etag)throws IOException{
   if(asset==null)throw new IOException("Direct asset binding");this.asset=asset;this.etag=HubDirectHeaders.pngEtag(asset.hash,etag);
  }
 }
 private final Map<String,Binding> bindings;
 private final long credentialExpiry;
 /** Called only from future authenticated capability/lease negotiation, never from arbitrary JSON or UI input. */
 HubDirectHttpTransport(JSONObject credential,String capability,String session,long expiresSeconds,List<Binding> expected)throws Exception{this(credential,capability,session,expiresSeconds,expected,null);}
 HubDirectHttpTransport(JSONObject credential,String capability,String session,long expiresSeconds,List<Binding> expected,HubDirectUploadJob.Progress progress)throws Exception{
  this.progress=progress;
  HubCredentials.validate(credential);
  long now=System.currentTimeMillis()/1000;
  if(!PROTOCOL.equals(capability)||!HubBootstrap.token(session)||expiresSeconds<=now||expiresSeconds-now>HubLocalCommands.MAX_TTL||expected==null||expected.isEmpty()||expected.size()!=1)throw new IOException("Direct session");
  Map<String,Binding> copy=new HashMap<>();
  for(Binding e:expected){
   if(e==null||copy.putIfAbsent(e.asset.transferId,e)!=null)throw new IOException("Duplicate direct binding");
  }
  this.credential=new JSONObject(credential.toString());this.session=session;this.expiresSeconds=expiresSeconds;this.bindings=Collections.unmodifiableMap(copy);
  this.credentialExpiry=this.credential.getLong("expires_at");
 }
 private static void check(BooleanSupplier p)throws InterruptedIOException{
  if(!p.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Direct cancelled");
 }
 @Override public JSONObject receive(HubDirectTransferJob.Asset a,HubDirectPngResponse.Range range,HubAssetInbox inbox,HubAssetInbox.PngDecoder decoder,BooleanSupplier permitted)throws Exception{
  if(a==null||range==null||inbox==null||decoder==null||permitted==null||range.total!=a.bytes)throw new IOException("Direct request");
  BooleanSupplier active=()->permitted.getAsBoolean()&&System.currentTimeMillis()/1000<Math.min(expiresSeconds,credentialExpiry);
  check(active);HubCredentials.validate(credential);
  Binding bound=bindings.get(a.transferId);if(bound==null||!bound.asset.hash.equals(a.hash)||bound.asset.bytes!=a.bytes)throw new IOException("Direct transfer not negotiated");String etag=bound.etag;
  // Only the network worker owns the HTTP connection and byte buffer. No late inbox writes.
  byte[] bytes=HubDirectDeadline.run(45_000,active,allow->readResponse(a,range,etag,allow));
  check(active);
  try{return inbox.acceptDirectRange(a.hash,range.total,range.start,bytes,active,decoder);}
  catch(InterruptedIOException e){throw e;}
  catch(Exception e){throw new IOException("Direct GET storage or PNG validation",e);}
 }
 private byte[] readResponse(HubDirectTransferJob.Asset a,HubDirectPngResponse.Range range,String etag,BooleanSupplier active)throws Exception{
  String stage="Direct GET response";
  // Transfer identifier is strictly path-safe; origin is compiled and validated by HubCredentials.
  HttpsURLConnection c=(HttpsURLConnection)new URL(HubBootstrap.ORIGIN+"/api/connect/avatar/transfers/"+a.transferId+"/content").openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestMethod("GET");
   c.setRequestProperty("Accept","image/png");c.setRequestProperty("Accept-Encoding","identity");
   c.setRequestProperty("OAI-Sites-Authorization","Bearer "+credential.getString("service_token"));
   c.setRequestProperty("Authorization","Bearer "+credential.getString("installation_token"));
   c.setRequestProperty(SESSION_HEADER,session);
   if(range.ranged){c.setRequestProperty("Range",range.requestHeader());c.setRequestProperty("If-Range",etag);}
   int status;try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.GET_HEADERS)){check(active);status=c.getResponseCode();span.http(status);check(active);span.ok();}
   if(status!=(range.ranged?206:200))throw new IOException("Direct GET HTTP "+status);
   stage="Direct GET framing";
   try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.GET_FRAMING)){
   Map<String,List<String>> headers=c.getHeaderFields();HubDirectHeaders.requireNoTransferEncoding(headers);
   String type=HubDirectHeaders.single(headers,"Content-Type"),encoding=HubDirectHeaders.single(headers,"Content-Encoding"),length=HubDirectHeaders.single(headers,"Content-Length"),cr=HubDirectHeaders.single(headers,"Content-Range"),received=HubDirectHeaders.single(headers,"ETag");
   HubDirectPngResponse.validate(range,status,type,encoding,length,cr,received,etag);span.ok();}
   check(active);
   stage="Direct GET body";
   try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.GET_BODY)){byte[] bytes=HubDirectPngResponse.read(range,c.getInputStream(),active,progress==null?null:pos->{if(active.getAsBoolean())progress.bytes(pos,range.total);});span.bytes(bytes.length);span.ok();return bytes;}
  }catch(InterruptedIOException e){throw e;}
  catch(IOException e){if(e.getMessage()!=null&&e.getMessage().matches("Direct GET HTTP [1-5][0-9]{2}"))throw e;throw new IOException(stage,e);}
  finally{c.disconnect();}
 }
}
