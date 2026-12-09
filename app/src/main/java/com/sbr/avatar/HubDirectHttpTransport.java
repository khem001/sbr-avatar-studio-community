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
 private final Map<String,String> tags;
 /** Called only from future authenticated capability/lease negotiation, never from arbitrary JSON or UI input. */
 HubDirectHttpTransport(JSONObject credential,String capability,String session,long expiresSeconds,Map<String,String> expectedEtags)throws Exception{
  HubCredentials.validate(credential);
  long now=System.currentTimeMillis()/1000;
  if(!PROTOCOL.equals(capability)||!HubBootstrap.token(session)||expiresSeconds<=now||expiresSeconds-now>HubLocalCommands.MAX_TTL||expectedEtags==null||expectedEtags.isEmpty()||expectedEtags.size()>HubDirectTransferJob.MAX_FILES)throw new IOException("Direct session");
  Map<String,String> copy=new HashMap<>();
  for(Map.Entry<String,String> e:expectedEtags.entrySet()){
   if(e.getKey()==null||!e.getKey().matches("[A-Za-z0-9_-]{1,100}"))throw new IOException("Direct transfer identity");
   copy.put(e.getKey(),HubDirectHeaders.strongEtag(e.getValue()));
  }
  this.credential=new JSONObject(credential.toString());this.session=session;this.expiresSeconds=expiresSeconds;this.tags=Collections.unmodifiableMap(copy);
 }
 private static void check(BooleanSupplier p)throws InterruptedIOException{
  if(!p.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Direct cancelled");
 }
 @Override public JSONObject receive(HubDirectTransferJob.Asset a,HubDirectPngResponse.Range range,HubAssetInbox inbox,HubAssetInbox.PngDecoder decoder,BooleanSupplier permitted)throws Exception{
  if(a==null||range==null||inbox==null||decoder==null||permitted==null||range.total!=a.bytes)throw new IOException("Direct request");
  BooleanSupplier active=()->permitted.getAsBoolean()&&System.currentTimeMillis()/1000<expiresSeconds;
  check(active);HubCredentials.validate(credential);
  String etag=tags.get(a.transferId);if(etag==null)throw new IOException("Direct transfer not negotiated");
  // Transfer identifier is strictly path-safe; origin is compiled and validated by HubCredentials.
  HttpsURLConnection c=(HttpsURLConnection)new URL(HubBootstrap.ORIGIN+"/api/connect/avatar/transfers/"+a.transferId+"/content").openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestMethod("GET");
   c.setRequestProperty("Accept","image/png");c.setRequestProperty("Accept-Encoding","identity");
   c.setRequestProperty("OAI-Sites-Authorization","Bearer "+credential.getString("service_token"));
   c.setRequestProperty("Authorization","Bearer "+credential.getString("installation_token"));
   c.setRequestProperty(SESSION_HEADER,session);
   if(range.ranged){c.setRequestProperty("Range",range.requestHeader());c.setRequestProperty("If-Range",etag);}
   check(active);int status=c.getResponseCode();check(active);
   if(status!=(range.ranged?206:200))throw new IOException("Direct HTTP "+status);
   Map<String,List<String>> headers=c.getHeaderFields();HubDirectHeaders.requireNoTransferEncoding(headers);
   String type=HubDirectHeaders.single(headers,"Content-Type"),encoding=HubDirectHeaders.single(headers,"Content-Encoding"),length=HubDirectHeaders.single(headers,"Content-Length"),cr=HubDirectHeaders.single(headers,"Content-Range"),received=HubDirectHeaders.single(headers,"ETag");
   HubDirectPngResponse.validate(range,status,type,encoding,length,cr,received,etag);
   check(active);
   return inbox.receiveDirectResponse(a.hash,range,status,type,encoding,length,cr,received,etag,c.getInputStream(),active,decoder);
  }finally{c.disconnect();}
 }
}
