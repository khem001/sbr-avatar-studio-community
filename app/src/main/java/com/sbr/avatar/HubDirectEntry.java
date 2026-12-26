package com.sbr.avatar;
import android.content.Context;
import java.io.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Direct entry for an authenticated, capability-negotiated lease; uses native ACK, not legacy completion. */
final class HubDirectEntry{
 static JSONObject run(Context context,JSONObject health,JSONObject credential,JSONObject lease,HubPreviewContract.Cache previews,BooleanSupplier permitted,boolean reconcile)throws Exception{return run(context,health,credential,lease,previews,permitted,reconcile,null,null);}
 static JSONObject run(Context context,JSONObject health,JSONObject credential,JSONObject lease,HubPreviewContract.Cache previews,BooleanSupplier permitted,boolean reconcile,java.util.function.Consumer<String> display,HubDirectUploadJob.Progress progress)throws Exception{
  if(context==null||health==null||credential==null||lease==null||permitted==null)throw new IOException("Direct input");
  HubCredentials.validate(credential);String installation=credential.getString("installation_id");
  if(!HubDirectSession.directAllowed(health,installation,HubQueueContract.CREATOR)||!HubQueueContract.CAPABILITY.equals(lease.optString("protocol"))||!installation.equals(lease.optString("installation_id"))||!HubQueueContract.CREATOR.equals(lease.optString("scope"))||!"leased".equals(lease.optString("state")))throw new IOException("Direct lease");
  JSONObject r=lease.getJSONObject("request");HubLocalCommands.keys(r,"protocol","request_id","operation","expires_at","args");
  if(!HubLocalCommands.PROTOCOL.equals(r.optString("protocol"))||!(r.get("request_id") instanceof String)||!(r.get("operation") instanceof String)||!(lease.get("lease_id") instanceof String))throw new IOException("Direct request");
  Object expiry=r.get("expires_at");if(!(expiry instanceof Long)&&!(expiry instanceof Integer))throw new IOException("Direct expiry");
  String operation=r.getString("operation");
  long requestExpiry=((Number)expiry).longValue();
  HubCredentials current=new HubCredentials(context);
  BooleanSupplier active=()->{if(!permitted.getAsBoolean()||!current.creatorGranted())return false;try{return installation.equals(current.read().getString("installation_id"));}catch(Exception ex){return false;}};
  if(HubDirectSession.BATCH_GET_OP.equals(operation)){
   if(reconcile)throw new IOException("Direct GET batch is not PUT reconciliation");
   return HubDirectSession.downloadBatch(health,installation,r.getString("request_id"),lease.getString("lease_id"),requestExpiry,r.getJSONObject("args"),active,()->System.currentTimeMillis()/1000,
    child->runChild(context,health,credential,child,previews,active,false,display,progress),
    done->{if(display!=null)display.accept("ยืนยันไฟล์ในชุด "+done+"/"+r.optJSONObject("args").optJSONArray("assets").length());});
  }
  HubDirectSession.Request request=HubDirectSession.parse(installation,r.getString("request_id"),lease.getString("lease_id"),operation,requestExpiry,r.getJSONObject("args"),System.currentTimeMillis()/1000);
  return runChild(context,health,credential,request,previews,active,reconcile,display,progress);
 }
 private static JSONObject runChild(Context context,JSONObject health,JSONObject credential,HubDirectSession.Request request,HubPreviewContract.Cache previews,BooleanSupplier active,boolean reconcile,java.util.function.Consumer<String> display,HubDirectUploadJob.Progress progress)throws Exception{
  if(!HubDirectSession.requestAllowed(health,request))throw new IOException("Direct capability not negotiated");
  String installation=request.installation;
  HubDirectControlHttp control=new HubDirectControlHttp(health,credential,request,active);
  DiagnosticLog log=DiagnosticLog.get(context);
  final DiagnosticLog.Event[] currentStage={null};
  java.util.function.Consumer<HubDirectDispatch.Stage> trace=stage->{
   if(currentStage[0]!=null)log.event(currentStage[0],DiagnosticLog.Outcome.OK);
   currentStage[0]=event(stage);log.event(currentStage[0],DiagnosticLog.Outcome.START);
   if(display!=null)display.accept(stageLabel(stage));
  };
  try{
   JSONObject result=HubDirectDispatch.run(health,credential,request,control,new HubAssetInbox(new File(context.getFilesDir(),"connect-assets-v1"),installation,HubQueueContract.diskCapacitySupported(health,installation)),previews,context.getCacheDir(),new HubDirectJournal(new File(context.getNoBackupFilesDir(),"hub-direct-receipts-v1")),active,trace,reconcile,progress);
   if(currentStage[0]!=null)log.event(currentStage[0],DiagnosticLog.Outcome.OK);
   return result;
  }catch(Exception e){if(currentStage[0]!=null)log.hubError(currentStage[0],e);throw e;}
  catch(OutOfMemoryError e){if(currentStage[0]!=null)log.event(currentStage[0],DiagnosticLog.Outcome.OOM);throw e;}
 }
 private static String stageLabel(HubDirectDispatch.Stage stage){switch(stage){case GET:return "กำลังรับไฟล์";case PUT:return "กำลังส่งไฟล์";case VERIFY:return "ตรวจความถูกต้องของไฟล์";case ACK:return "รอ Hub ยืนยัน";case NEGOTIATE:return "ตรวจสิทธิ์การรับส่ง";case STATUS:return "ตรวจสถานะเดิม";default:return "บันทึกหลักฐานการรับส่ง";}}
 private static DiagnosticLog.Event event(HubDirectDispatch.Stage stage){
  switch(stage){case NEGOTIATE:return DiagnosticLog.Event.HUB_DIRECT_NEGOTIATE;case STATUS:return DiagnosticLog.Event.HUB_DIRECT_STATUS;case GET:return DiagnosticLog.Event.HUB_DIRECT_GET;case VERIFY:return DiagnosticLog.Event.HUB_DIRECT_VERIFY;case PUT:return DiagnosticLog.Event.HUB_DIRECT_PUT;case JOURNAL:return DiagnosticLog.Event.HUB_DIRECT_JOURNAL;case ACK:return DiagnosticLog.Event.HUB_DIRECT_ACK;default:throw new IllegalArgumentException("Direct stage");}
 }
}
