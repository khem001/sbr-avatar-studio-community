package com.sbr.avatar;
import java.io.IOException;
import java.util.Map;
import org.json.*;
/** Event-only by default; bounded retries and explicit fallback. */
final class HubWakePolicy {
 static final String PROTOCOL="sbr-avatar-fcm/1";
 static final long WAIT=-1, FALLBACK_SECONDS=60;
 static boolean wake(Map<String,String> data){return PROTOCOL.equals(data.get("protocol"))&&"queue.changed".equals(data.get("event"))&&"avatar".equals(data.get("app_id"));}
 static boolean supported(JSONObject health){return PROTOCOL.equals(health.optString("avatar_push_protocol"));}
 static boolean validToken(String token){return token!=null&&token.length()>=20&&token.length()<=4096&&token.matches("[A-Za-z0-9:_-]+");}
 static JSONObject registration(String installation,String token)throws Exception{return registration(installation,token,HubQueueContract.SCOPE);}
 static JSONObject registration(String installation,String token,String scope)throws Exception{
  if(!validToken(token))throw new IOException("Invalid FCM token");
  return HubQueueContract.pollBody(installation,scope).put("push_protocol",PROTOCOL).put("fcm_token",token);
 }
 static boolean registered(JSONObject reply,String installation){return PROTOCOL.equals(reply.optString("push_protocol"))&&installation.equals(reply.optString("installation_id"))&&"registered".equals(reply.optString("state"));}
 static String idleStatus(boolean pushReady,boolean fallback){return pushReady?"Connect รอสัญญาณ FCM":fallback?"Connect · ตรวจคิวสำรอง":"Connect พร้อม · กดรับคำสั่งเอง";}
 static long empty(boolean fallback){return fallback?FALLBACK_SECONDS:WAIT;}
 static long retry(int failures,boolean fallback){return failures<=3?Math.min(60,10L*Math.max(1,failures)):empty(fallback);}
}
