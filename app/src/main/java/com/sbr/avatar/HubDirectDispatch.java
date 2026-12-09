package com.sbr.avatar;
import java.io.*;
import java.util.Collections;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Candidate dispatch bridge. No production caller or capability advertisement until Site agrees. */
final class HubDirectDispatch {
 interface Control {
  /** Authenticated, fixed-origin control exchange; token must never enter logs or queue args. */
  JSONObject negotiate(JSONObject binding)throws Exception;
  JSONObject status(HubDirectSession.Session session)throws Exception;
  JSONObject acknowledge(HubDirectSession.Session session,JSONObject actualEvidence)throws Exception;
 }
 private static void check(BooleanSupplier p)throws IOException{HubDirectUploadJob.check(p);}
 static JSONObject run(JSONObject health,JSONObject credential,HubDirectSession.Request request,Control control,HubAssetInbox inbox,HubPreviewContract.Cache previews,File cache,BooleanSupplier permitted)throws Exception{
  if(request==null||control==null||permitted==null||!HubDirectSession.enabled(health,request.installation))throw new IOException("Direct QA not negotiated");
  HubCredentials.validate(credential);
  if(!request.installation.equals(credential.getString("installation_id")))throw new IOException("Direct installation");
  check(permitted);
  HubDirectSession.Session session=HubDirectSession.negotiate(request,control.negotiate(request.binding()),credential.getLong("expires_at"),System.currentTimeMillis()/1000);
  BooleanSupplier active=()->permitted.getAsBoolean()&&System.currentTimeMillis()/1000<session.expiry;
  check(active);
  String status=HubDirectSession.status(session,control.status(session),System.currentTimeMillis()/1000);
  if("error".equals(status)||"cancelled".equals(status))throw new IOException("Direct transfer stopped");
  if(HubDirectSession.GET.equals(request.direction)){
   if(inbox==null)throw new IOException("Direct inbox missing");
   if(!"completed".equals(status)){
    HubDirectTransferJob.Asset asset=new HubDirectTransferJob.Asset(request.id,request.hash,request.bytes);
    HubDirectHttpTransport transport=new HubDirectHttpTransport(credential,HubDirectHttpTransport.PROTOCOL,session.token,session.expiry,Collections.singletonList(new HubDirectHttpTransport.Binding(asset,"\""+request.hash+"\"")));
    HubDirectInboxTransfer.run(inbox,Collections.singletonList(asset),HubDirectPngResponse.MAX_BYTES,transport,null,active);
   }
   // Even a completed server status is not proof that this device still has verified pixels.
   JSONObject ready=inbox.directStatus(request.hash,request.bytes,active,HubCreatorPixels::validateDirectPng);
   if(!request.hash.equals(ready.getString("sha256"))||ready.getInt("total_bytes")!=request.bytes||ready.getInt("next_offset")!=request.bytes||!ready.getBoolean("ready"))throw new IOException("Direct inbox not ready");
  }else{
   // This bridge never silently re-uploads a body after server storage or process restart.
   if("completed".equals(status)||"server_stored".equals(status))throw new IOException("Direct upload needs durable receipt reconciliation");
   if(!"prepared".equals(status))throw new IOException("Direct upload requires explicit recovery");
   if(previews==null||cache==null)throw new IOException("Direct preview source missing");
   byte[] bytes=previews.directPng(request.project,request.revision,request.hash,System.currentTimeMillis()/1000,active);
   if(bytes.length!=request.bytes)throw new IOException("Direct preview size mismatch");
   HubDirectUploadJob.Binding b=new HubDirectUploadJob.Binding(request.id,request.hash,HubDirectUploadJob.PNG,request.bytes);
   HubDirectUploadHttpTransport transport=new HubDirectUploadHttpTransport(credential,HubDirectUploadHttpTransport.PROTOCOL,session.token,session.expiry,b);
   HubDirectUploadJob.run(cache,b,()->new ByteArrayInputStream(bytes),HubDirectUploadSource::validate,transport,null,active);
  }
  check(active);
  JSONObject evidence=HubDirectSession.nativeAck(session,true,System.currentTimeMillis()/1000);
  JSONObject ack=control.acknowledge(session,evidence);check(active);
  if(!"completed".equals(HubDirectSession.status(session,ack,System.currentTimeMillis()/1000)))throw new IOException("Direct native ACK not committed");
  return evidence;
 }
}
