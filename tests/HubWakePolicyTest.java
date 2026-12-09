package com.sbr.avatar;
import java.util.*;
import org.json.*;
public final class HubWakePolicyTest{
 static void check(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  check(HubWakePolicy.deliveryLabel(false,true,HubWakePolicy.Delivery.REGISTERED,true).contains("ไม่เปิด FCM"));
  check(HubWakePolicy.deliveryLabel(true,false,HubWakePolicy.Delivery.REGISTERED,true).contains("เปิดเชื่อมต่อ"));
  check(HubWakePolicy.deliveryLabel(true,true,HubWakePolicy.Delivery.HUB_NOT_READY,false).contains("ฝั่งเว็บยังไม่พร้อม"));
  check(HubWakePolicy.deliveryLabel(true,true,HubWakePolicy.Delivery.REGISTERED,false).contains("รอทดสอบ"));
  check(HubWakePolicy.deliveryLabel(true,true,HubWakePolicy.Delivery.REGISTERED,true).contains("ได้รับสัญญาณ"));
  check(HubWakePolicy.deliveryLabel(true,true,HubWakePolicy.Delivery.ERROR,false).contains("ไม่สำเร็จ"));
  check(HubWakePolicy.empty(false)==-1);check(HubWakePolicy.empty(true)==60);
  check(HubWakePolicy.idleStatus(false,false).contains("กดรับคำสั่งเอง"));
  check(HubWakePolicy.idleStatus(false,true).contains("ตรวจคิวสำรอง"));
  check(HubWakePolicy.idleStatus(true,false).contains("FCM"));
  check(HubWakePolicy.empty(false)==HubWakePolicy.WAIT); // manual mode never schedules idle polling
  check(HubWakePolicy.retry(1,false)==10);check(HubWakePolicy.retry(3,false)==30);check(HubWakePolicy.retry(4,false)==-1);check(HubWakePolicy.retry(4,true)==60);
  Map<String,String> data=new HashMap<>();data.put("protocol",HubWakePolicy.PROTOCOL);data.put("event","queue.changed");data.put("app_id","avatar");check(HubWakePolicy.wake(data));data.put("app_id","novelvault");check(!HubWakePolicy.wake(data));
  JSONObject health=new JSONObject();check(!HubWakePolicy.supported(health));health.put("avatar_push_protocol",HubWakePolicy.PROTOCOL);check(HubWakePolicy.supported(health));
  JSONObject registration=HubWakePolicy.registration("device-qa","abc123_abcdefghijk:012345");check(registration.getString("scope").equals("avatar.read"));check(!HubWakePolicy.validToken("bad"));check(!HubWakePolicy.validToken("invalid token with spaces"));
  JSONObject ack=new JSONObject().put("push_protocol",HubWakePolicy.PROTOCOL).put("installation_id","device-qa").put("state","registered");check(HubWakePolicy.registered(ack,"device-qa"));check(!HubWakePolicy.registered(ack,"other"));
  HubWakePolicy.NetworkRecovery recovery=new HubWakePolicy.NetworkRecovery();
  check(!recovery.changed("wifi",true)); // startup already wakes
  check(!recovery.changed("wifi",true)); // no idle wake
  check(!recovery.changed("wifi",false));
  check(recovery.changed("wifi",true)); // validation restored
  check(!recovery.changed("wifi",true));
  check(recovery.changed("mobile",true)); // default network changed
  recovery.lost("wifi"); // stale loss must not invalidate current
  check(!recovery.changed("mobile",true));
  recovery.lost("mobile");
  check(recovery.changed("mobile",true));
  check(!recovery.changed(null,true));
  HubWakePolicy.NetworkRecovery offline=new HubWakePolicy.NetworkRecovery();
  check(!offline.changed("wifi",false));check(offline.changed("wifi",true));
  System.out.println("FCM wake, opt-in fallback, finite retry, registration and network recovery contract checks passed");
 }
}
