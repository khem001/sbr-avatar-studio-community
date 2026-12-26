package com.sbr.avatar;
import java.io.IOException;
import java.util.Map;
import org.json.*;
/** Event-only queue; finite recovery attempts after a triggered failure. */
final class HubWakePolicy {
 static final String PROTOCOL="sbr-avatar-fcm/1";
 static final long WAIT=-1,RESOURCE_WAIT=-2;
 /** Suspend only an already-triggered drain; no periodic network request.
  * Lifecycle notifications release the wait immediately. A local fallback
  * covers missed notifications and external resource flag changes. */
 static final class ResourceWait {
  synchronized void changed(){notifyAll();}
  interface Refresh {boolean run()throws Exception;}
  /** Keep the already offered lease across repeated busy transitions.
   * Refresh runs outside the wait monitor; no queue poll or deadline extension. */
  boolean readyLease(java.util.function.BooleanSupplier permitted,java.util.function.BooleanSupplier ready,
                     java.util.function.LongSupplier remaining,boolean refreshRequired,
                     Refresh refresh,Runnable waiting)throws Exception{
   while(permitted.getAsBoolean()&&remaining.getAsLong()>0){
    if(!ready.getAsBoolean()){
     waiting.run();
     if(!awaitUntil(permitted,ready,remaining))return false;
     refreshRequired=true;
    }
    if(!permitted.getAsBoolean()||remaining.getAsLong()<=0)return false;
    if(refreshRequired){
     if(!refresh.run())return false;
     refreshRequired=false;
     continue; // Studio can become occupied during Health.
    }
    if(ready.getAsBoolean())return permitted.getAsBoolean()&&remaining.getAsLong()>0;
   }
   return false;
  }
  synchronized boolean await(java.util.function.BooleanSupplier permitted,java.util.function.BooleanSupplier ready)throws InterruptedException{
   return awaitUntil(permitted,ready,()->Long.MAX_VALUE);
  }
  synchronized boolean awaitUntil(java.util.function.BooleanSupplier permitted,java.util.function.BooleanSupplier ready,java.util.function.LongSupplier remaining)throws InterruptedException{
   while(permitted.getAsBoolean()&&remaining.getAsLong()>0&&!ready.getAsBoolean()){
    long left=remaining.getAsLong();if(left<=0)return false;
    wait(Math.min(30000L,left));
   }
   return permitted.getAsBoolean()&&remaining.getAsLong()>0&&ready.getAsBoolean();
  }
 }
 enum Delivery {OFF,CHECKING,HUB_NOT_READY,REGISTERING,REGISTERED,ERROR}
 static String deliveryLabel(boolean enabled,boolean running,Delivery state,boolean received){
  if(!enabled)return "FCM: APK นี้ไม่เปิด FCM";
  if(!running||state==Delivery.OFF)return "FCM: เปิดเชื่อมต่อเพื่อเริ่ม";
  switch(state){
   case CHECKING:return "FCM: กำลังตรวจความพร้อม Hub";
   case HUB_NOT_READY:return "FCM: ฝั่งเว็บยังไม่พร้อม · ใช้รับคำสั่งด้วยตนเองได้";
   case REGISTERING:return "FCM: กำลังตรวจการลงทะเบียน";
   case REGISTERED:return received?"FCM: ลงทะเบียนแล้ว · ได้รับสัญญาณในเซสชันนี้":"FCM: ลงทะเบียนแล้ว · รอทดสอบรับสัญญาณจริง";
   default:return "FCM: ตรวจสอบไม่สำเร็จ · เปิดการตั้งค่าเพิ่มเติมเพื่อตรวจใหม่";
  }
 }
 static boolean wake(Map<String,String> data){return PROTOCOL.equals(data.get("protocol"))&&"queue.changed".equals(data.get("event"))&&"avatar".equals(data.get("app_id"));}
 static boolean supported(JSONObject health){return PROTOCOL.equals(health.optString("avatar_push_protocol"));}
 static boolean validToken(String token){return token!=null&&token.length()>=20&&token.length()<=4096&&token.matches("[A-Za-z0-9:_-]+");}
 static JSONObject registration(String installation,String token)throws Exception{return registration(installation,token,HubQueueContract.SCOPE);}
 static JSONObject registration(String installation,String token,String scope)throws Exception{
  if(!validToken(token))throw new IOException("Invalid FCM token");
  return HubQueueContract.pollBody(installation,scope).put("push_protocol",PROTOCOL).put("fcm_token",token);
 }
 static boolean scopeCurrent(String scope,boolean creator){return (creator?HubQueueContract.CREATOR:HubQueueContract.SCOPE).equals(scope);}
 static String availableScope(boolean creator,boolean creatorAvailable){return creator&&creatorAvailable?HubQueueContract.CREATOR:HubQueueContract.SCOPE;}
 /** Use the authenticated outer lease deadline for admission when supplied.
  * Older Hubs omit it; retain the original request deadline without inventing a TTL.
  * Never rewrite the immutable request or its mutation fingerprint. */
 static long offeredDeadline(JSONObject reply)throws Exception{
  Object raw=reply.getJSONObject("request").get("expires_at");
  if(!(raw instanceof Integer||raw instanceof Long)||((Number)raw).longValue()<=0)throw new IOException("Expiry");
  long command=((Number)raw).longValue();
  if(!reply.has("lease_expires_at"))return command;
  Object offer=reply.get("lease_expires_at");
  if(!(offer instanceof Integer||offer instanceof Long)||((Number)offer).longValue()<=0)throw new IOException("Lease expiry");
  return Math.min(command,((Number)offer).longValue());
 }
 /** Only the bounded, separately consented log read is independent of Studio/Voice.
  * Other reads can touch model files or the renderer and keep their resource guard. */
 static boolean resourceReady(String operation,boolean idle){
  return idle||HubRemoteDiagnostics.OP.equals(operation);
 }
 static long leaseRemaining(long expiry,long nowMs){
  if(nowMs<0||expiry<=0||expiry>Long.MAX_VALUE/1000)return 0;
  long left=expiry*1000-nowMs;
  return left>0&&left<=HubLocalCommands.MAX_TTL*1000?left:0;
 }
 static boolean needsRegistration(String registeredToken,String registeredScope,String scope){return !validToken(registeredToken)||!scope.equals(registeredScope);}
 static boolean registered(JSONObject reply,String installation){return PROTOCOL.equals(reply.optString("push_protocol"))&&installation.equals(reply.optString("installation_id"))&&"registered".equals(reply.optString("state"));}
 /** Tracks validated default-network edges; first observation is handled by startup wake. */
 static final class NetworkRecovery {
  private Object current; private boolean observed,validated;
  synchronized boolean changed(Object network,boolean ready){
   if(network==null)return false;
   boolean wake=observed&&ready&&(!validated||!network.equals(current));
   current=network;observed=true;validated=ready;return wake;
  }
  synchronized void lost(Object network){if(network!=null&&network.equals(current)){validated=false;current=null;}}
 }
 static String idleStatus(boolean pushReady){return pushReady?"Connect รอสัญญาณ FCM":"Connect พร้อม · กดรับคำสั่งเอง";}
 static long empty(){return WAIT;}
 /** A recent Health snapshot followed by a verified empty queue can avoid
  * a duplicate push/view round trip. A leased request still requires fresh Health. */
 static final class EmptyWakeCache {
  private static final long WINDOW_MS=15000;
  private long verified=-1;private String installation="",scope="";
  void clear(){verified=-1;installation="";scope="";}
  void record(String id,String currentScope,long healthVerifiedMs){
   clear();if(id==null||id.isEmpty()||currentScope==null||healthVerifiedMs<0)return;
   installation=id;scope=currentScope;verified=healthVerifiedMs;
  }
  boolean reusable(boolean wake,String id,String currentScope,long monotonicMs){
   return wake&&verified>=0&&monotonicMs>=verified&&monotonicMs-verified<WINDOW_MS&&installation.equals(id)&&scope.equals(currentScope);
  }
 }
 /** Registration failures must not repeatedly delay an authenticated drain. */
 static final class RegistrationAttempt {
  private String attemptedScope="";
  void clear(){attemptedScope="";}
  boolean take(String scope){if(scope==null||scope.isEmpty()||scope.equals(attemptedScope))return false;attemptedScope=scope;return true;}
 }
 /** A single bounded follow-up after a verified source ACK closes the asynchronous
  * Coordinator handoff race. Never arms on startup, empty queue or failed work. */
 static final class SourceHandoff {
  private boolean pending;
  void acknowledged(String operation,boolean ok){pending=ok&&"iki.source_verify".equals(operation);}
  void clear(){pending=false;}
  long empty(boolean recoveryOnly){boolean follow=pending&&!recoveryOnly;clear();return follow?5:WAIT;}
 }
 // An explicit receipt lookup is never a general queue drain. Stop
 // after its first direct result, even when the ACK was successful.
 static long afterDirect(boolean recoveryOnly,boolean permitted){return recoveryOnly||!permitted?WAIT:2;}
 static long retry(int failures){return failures<=3?Math.min(60,10L*Math.max(1,failures)):WAIT;}
}
