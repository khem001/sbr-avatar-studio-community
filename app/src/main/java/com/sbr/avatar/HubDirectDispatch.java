package com.sbr.avatar;
import java.io.*;
import java.util.Collections;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Direct transfer dispatcher for authenticated, capability-negotiated queue leases. */
final class HubDirectDispatch {
 enum Stage {NEGOTIATE,STATUS,GET,VERIFY,PUT,JOURNAL,ACK}
 interface Control {
  /** Authenticated, fixed-origin control exchange; token must never enter logs or queue args. */
  JSONObject negotiate(JSONObject binding)throws Exception;
  JSONObject status(HubDirectSession.Session session)throws Exception;
  JSONObject acknowledge(HubDirectSession.Session session,JSONObject actualEvidence)throws Exception;
  default JSONObject receipt(HubDirectSession.Session session)throws Exception{throw new IOException("Direct receipt unavailable");}
 }
 private static void check(BooleanSupplier p)throws IOException{HubDirectUploadJob.check(p);}
 static synchronized JSONObject run(JSONObject health,JSONObject credential,HubDirectSession.Request request,Control control,HubAssetInbox inbox,HubPreviewContract.Cache previews,File cache,HubDirectJournal journal,BooleanSupplier permitted)throws Exception{
  return run(health,credential,request,control,inbox,previews,cache,journal,permitted,stage->{});
 }
 static synchronized JSONObject run(JSONObject health,JSONObject credential,HubDirectSession.Request request,Control control,HubAssetInbox inbox,HubPreviewContract.Cache previews,File cache,HubDirectJournal journal,BooleanSupplier permitted,java.util.function.Consumer<Stage> trace)throws Exception{
  return run(health,credential,request,control,inbox,previews,cache,journal,permitted,trace,false);
 }
 static synchronized JSONObject run(JSONObject health,JSONObject credential,HubDirectSession.Request request,Control control,HubAssetInbox inbox,HubPreviewContract.Cache previews,File cache,HubDirectJournal journal,BooleanSupplier permitted,java.util.function.Consumer<Stage> trace,boolean reconcile)throws Exception{
  return run(health,credential,request,control,inbox,previews,cache,journal,permitted,trace,reconcile,null);
 }
 static synchronized JSONObject run(JSONObject health,JSONObject credential,HubDirectSession.Request request,Control control,HubAssetInbox inbox,HubPreviewContract.Cache previews,File cache,HubDirectJournal journal,BooleanSupplier permitted,java.util.function.Consumer<Stage> trace,boolean reconcile,HubDirectUploadJob.Progress progress)throws Exception{
  if(request==null||control==null||journal==null||permitted==null||!HubDirectSession.requestAllowed(health,request))throw new IOException("Direct not negotiated");
  if(reconcile&&(!HubDirectSession.PUT.equals(request.direction)||!HubDirectSession.receiptEnabled(health,request.installation)))throw new IOException("Direct receipt reconciliation unavailable");
  HubCredentials.validate(credential);
  if(!request.installation.equals(credential.getString("installation_id")))throw new IOException("Direct installation");
  check(permitted);
  trace.accept(Stage.NEGOTIATE);
  HubDirectSession.Session session=HubDirectSession.negotiate(request,control.negotiate(request.binding()),credential.getLong("expires_at"),System.currentTimeMillis()/1000);
  BooleanSupplier active=()->permitted.getAsBoolean()&&System.currentTimeMillis()/1000<session.expiry;
  check(active);
  trace.accept(Stage.JOURNAL);
  String state=journal.state(session);
  trace.accept(Stage.STATUS);
  String status=HubDirectSession.status(session,control.status(session),System.currentTimeMillis()/1000);
  if("error".equals(status)||"cancelled".equals(status))throw new IOException("Direct transfer stopped");
  if(HubDirectSession.GET.equals(request.direction)){
   if(inbox==null)throw new IOException("Direct inbox missing");
   // Inspect and decode durable local data before any possible GET. Once an intent exists,
   // only an already verified complete local file may proceed to ACK; no automatic body replay.
   trace.accept(Stage.VERIFY);
   JSONObject existing=inbox.directStatus(request.hash,request.bytes,active,HubCreatorPixels::validateDirectPng);
   JSONObject ready=existing;
   if(!"completed".equals(status)&&!existing.getBoolean("ready")){
    if(!"absent".equals(state))throw new IOException("Direct download needs reconciliation");
    trace.accept(Stage.JOURNAL);
    journal.beginDownload(session);
    HubDirectTransferJob.Asset asset=new HubDirectTransferJob.Asset(request.id,request.hash,request.bytes);
    HubDirectHttpTransport transport=new HubDirectHttpTransport(credential,HubDirectHttpTransport.PROTOCOL,session.token,session.expiry,Collections.singletonList(new HubDirectHttpTransport.Binding(asset,"\""+request.hash+"\"")),progress);
    trace.accept(Stage.GET);
    HubDirectInboxTransfer.run(inbox,Collections.singletonList(asset),HubDirectPngResponse.MAX_BYTES,transport,null,active);
    // A fresh write requires final durable verification. An already verified
    // ready file needs no second decode in this serialized operation.
    trace.accept(Stage.VERIFY);
    ready=inbox.directStatus(request.hash,request.bytes,active,HubCreatorPixels::validateDirectPng);
   }
   check(active);
   // A completed server status alone is never proof of local pixels.
   if(!request.hash.equals(ready.getString("sha256"))||ready.getInt("total_bytes")!=request.bytes||ready.getInt("next_offset")!=request.bytes||!ready.getBoolean("ready"))throw new IOException("Direct inbox not ready");
   trace.accept(Stage.JOURNAL);
   journal.verifiedDownload(session);
  }else{
   boolean verified="verified".equals(state)||"acknowledged".equals(state);
   if(reconcile){
    if((!verified&&!"intent".equals(state))||(!"server_stored".equals(status)&&!"completed".equals(status)))throw new IOException("Direct receipt reconciliation requires existing stored upload");
    trace.accept(Stage.STATUS);
    JSONObject receipt=HubDirectSession.recoveredReceipt(session,control.receipt(session),System.currentTimeMillis()/1000);
    check(active);
    trace.accept(Stage.JOURNAL);
    if("intent".equals(state))journal.verifiedUpload(session,receipt);
    else journal.verifyExistingUpload(session,receipt);
   }else if(verified){
    if(!"server_stored".equals(status)&&!"completed".equals(status))throw new IOException("Direct upload server state conflict");
   }else{
    if(!"absent".equals(state)||!"prepared".equals(status))throw new IOException("Direct upload needs explicit receipt reconciliation; no body replay");
    if(previews==null||cache==null)throw new IOException("Direct preview source missing");
    trace.accept(Stage.VERIFY);
    byte[] bytes=previews.directPng(request.project,request.revision,request.hash,System.currentTimeMillis()/1000,active);
    if(bytes.length!=request.bytes)throw new IOException("Direct preview size mismatch");
    HubDirectUploadJob.Binding b=new HubDirectUploadJob.Binding(request.id,request.hash,HubDirectUploadJob.PNG,request.bytes);
    HubDirectUploadHttpTransport transport=new HubDirectUploadHttpTransport(credential,HubDirectUploadHttpTransport.PROTOCOL,session.token,session.expiry,b,progress);
    // Record intent before any possible network PUT, even if preparation later fails.
    trace.accept(Stage.JOURNAL);
    journal.beginUpload(session);
    trace.accept(Stage.PUT);
    HubDirectUploadJob.Receipt receipt=HubDirectUploadJob.run(cache,b,()->new ByteArrayInputStream(bytes),HubDirectUploadSource::validate,transport,null,active);
    if(receipt.actualJson==null)throw new IOException("Missing actual PUT receipt");
    trace.accept(Stage.JOURNAL);
    journal.verifiedUpload(session,HubDirectSession.bounded(receipt.actualJson));
   }
  }
  check(active);
  JSONObject evidence=HubDirectSession.nativeAck(session,true,System.currentTimeMillis()/1000);
  // A completed GET status is exact server ACK evidence. Local PNG has
  // already been revalidated and journaled above; avoid a duplicate ACK.
  if(!HubDirectSession.GET.equals(request.direction)||!"completed".equals(status)){
   trace.accept(Stage.ACK);
   HubDirectSession.completeAck(session,()->control.acknowledge(session,evidence),()->control.status(session),active,()->System.currentTimeMillis()/1000);
  }
  check(active);
  trace.accept(Stage.JOURNAL);
  journal.acknowledged(session);
  if(HubDirectSession.PUT.equals(request.direction)&&previews!=null)previews.delivered(request.project,request.revision,request.hash);
  return evidence;
 }
}
