package com.sbr.avatar;
import java.io.IOException;
import java.util.Map;
import org.json.*;
/** Event-only queue; finite recovery attempts after a triggered failure. */
final class HubWakePolicy {
 static final String PROTOCOL="sbr-avatar-fcm/1";
 static final long WAIT=-1;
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
