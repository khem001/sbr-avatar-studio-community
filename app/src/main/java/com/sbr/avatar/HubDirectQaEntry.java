package com.sbr.avatar;
import android.content.Context;
import java.io.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Explicit isolated QA entry for an already authenticated leased command.
 * Invoked only by explicit manual wake in opt-in private QA builds; no legacy completion.
 */
final class HubDirectQaEntry{
 static JSONObject run(Context context,JSONObject health,JSONObject credential,JSONObject lease,HubPreviewContract.Cache previews,BooleanSupplier permitted)throws Exception{
  if(context==null||health==null||credential==null||lease==null||permitted==null)throw new IOException("Direct QA input");
  HubCredentials.validate(credential);String installation=credential.getString("installation_id");
  if(!HubDirectSession.qaAllowed(BuildConfig.DIRECT_QA_ENABLED,health,installation,HubQueueContract.CREATOR)||!HubQueueContract.CAPABILITY.equals(lease.optString("protocol"))||!installation.equals(lease.optString("installation_id"))||!HubQueueContract.CREATOR.equals(lease.optString("scope"))||!"leased".equals(lease.optString("state")))throw new IOException("Direct QA lease");
  JSONObject r=lease.getJSONObject("request");HubLocalCommands.keys(r,"protocol","request_id","operation","expires_at","args");
  if(!HubLocalCommands.PROTOCOL.equals(r.optString("protocol"))||!(r.get("request_id") instanceof String)||!(r.get("operation") instanceof String)||!(lease.get("lease_id") instanceof String))throw new IOException("Direct QA request");
  Object e=r.get("expires_at");if(!(e instanceof Long)&&!(e instanceof Integer))throw new IOException("Direct QA expiry");
  HubDirectSession.Request request=HubDirectSession.parse(installation,r.getString("request_id"),lease.getString("lease_id"),r.getString("operation"),((Number)e).longValue(),r.getJSONObject("args"),System.currentTimeMillis()/1000);
  HubCredentials current=new HubCredentials(context);
  BooleanSupplier active=()->{if(!permitted.getAsBoolean()||!current.creatorGranted())return false;try{return installation.equals(current.read().getString("installation_id"));}catch(Exception ex){return false;}};
  HubDirectControlHttp control=new HubDirectControlHttp(health,credential,request,active);
  return HubDirectDispatch.run(health,credential,request,control,new HubAssetInbox(new File(context.getFilesDir(),"connect-assets-v1"),installation),previews,context.getCacheDir(),new HubDirectJournal(new File(context.getNoBackupFilesDir(),"hub-direct-receipts-v1")),active);
 }
}
