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
  check(HubWakePolicy.empty()==HubWakePolicy.WAIT);
  HubWakePolicy.ResourceWait resource=new HubWakePolicy.ResourceWait();
  check(HubWakePolicy.RESOURCE_WAIT<0&&HubWakePolicy.RESOURCE_WAIT!=HubWakePolicy.WAIT);
  check(resource.await(()->true,()->true));check(!resource.await(()->false,()->true));
  check(!resource.awaitUntil(()->true,()->true,()->0));
  check(resource.awaitUntil(()->true,()->true,()->1));
  check(!resource.awaitUntil(()->false,()->true,()->100));
  // Re-entry during Health must not discard an already offered lease.
  boolean[] available={false},grant={true};long[] remaining={100};
  int[] refreshes={0},waits={0};
  check(resource.readyLease(()->grant[0],()->available[0],()->remaining[0],false,
   ()->{if(++refreshes[0]==1)available[0]=false;return true;},
   ()->{waits[0]++;available[0]=true;}));
  check(refreshes[0]==2&&waits[0]==2);
  check(resource.readyLease(()->true,()->true,()->100,false,
   ()->{throw new AssertionError("Unnecessary Health");},()->{throw new AssertionError("Unnecessary wait");}));
  check(resource.readyLease(()->true,()->true,()->100,true,()->{refreshes[0]++;return true;},()->{throw new AssertionError("Unnecessary wait");}));
  check(refreshes[0]==3);
  check(!resource.readyLease(()->grant[0],()->true,()->remaining[0],true,()->{grant[0]=false;return true;},()->{}));
  grant[0]=true;
  check(!resource.readyLease(()->true,()->true,()->remaining[0],true,()->{remaining[0]=0;return true;},()->{}));
  check(!resource.readyLease(()->true,()->true,()->100,true,()->false,()->{}));
  check(!resource.readyLease(()->true,()->false,()->0,true,()->{throw new AssertionError("Expired Health");},()->{throw new AssertionError("Expired wait");}));
  check(HubWakePolicy.leaseRemaining(1100,1000000)==100000);
  check(HubWakePolicy.leaseRemaining(1100,1100000)==0);
  check(HubWakePolicy.leaseRemaining(1700,1000000)==0);
  JSONObject offered=new JSONObject().put("request",new JSONObject().put("expires_at",1600));
  check(HubWakePolicy.offeredDeadline(offered)==1600); // old server
  offered.put("lease_expires_at",1180);
  check(HubWakePolicy.offeredDeadline(offered)==1180);
  check(HubWakePolicy.leaseRemaining(HubWakePolicy.offeredDeadline(offered),1180000)==0);
  check(!resource.readyLease(()->true,()->true,()->HubWakePolicy.leaseRemaining(1180,1180000),false,
   ()->{throw new AssertionError("Expired offer");},()->{throw new AssertionError("Expired offer");}));
  offered.put("lease_expires_at",1700);check(HubWakePolicy.offeredDeadline(offered)==1600);
  for(Object invalid:new Object[]{"1180",0,-1,JSONObject.NULL}){
   offered.put("lease_expires_at",invalid);boolean rejected=false;
   try{HubWakePolicy.offeredDeadline(offered);}catch(java.io.IOException expected){rejected=true;}
   check(rejected);
  }
  check(HubWakePolicy.resourceReady("diagnostics.read",false));
  for(String operation:new String[]{"iki.create","iki.preview","iki.preview_batch","asset.fetch","asset.status","iki.agent_list","model.list","unknown"}){
   check(!HubWakePolicy.resourceReady(operation,false));check(HubWakePolicy.resourceReady(operation,true));
  }
  check(HubWakePolicy.availableScope(true,false).equals("avatar.read"));
  check(HubWakePolicy.availableScope(true,true).equals("avatar.creator"));
  check(HubWakePolicy.availableScope(false,true).equals("avatar.read"));
  java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean(false);
  java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1);
  java.util.concurrent.FutureTask<Boolean> resumed=new java.util.concurrent.FutureTask<>(()->resource.await(()->true,()->{entered.countDown();return ready.get();}));
  Thread waiting=new Thread(resumed);waiting.setDaemon(true);waiting.start();
  check(entered.await(2,java.util.concurrent.TimeUnit.SECONDS));check(!resumed.isDone());
  ready.set(true);resource.changed();check(resumed.get(2,java.util.concurrent.TimeUnit.SECONDS));
  java.util.concurrent.CountDownLatch cancelEntered=new java.util.concurrent.CountDownLatch(1);
  java.util.concurrent.FutureTask<Boolean> cancelled=new java.util.concurrent.FutureTask<>(()->{try{resource.await(()->true,()->{cancelEntered.countDown();return false;});return false;}catch(InterruptedException expected){return true;}});
  Thread cancelThread=new Thread(cancelled);cancelThread.setDaemon(true);cancelThread.start();
  check(cancelEntered.await(2,java.util.concurrent.TimeUnit.SECONDS));cancelThread.interrupt();check(cancelled.get(2,java.util.concurrent.TimeUnit.SECONDS));
  HubWakePolicy.EmptyWakeCache cache=new HubWakePolicy.EmptyWakeCache();
  check(!cache.reusable(true,"a","avatar.creator",1000));
  cache.record("a","avatar.creator",1000);
  check(cache.reusable(true,"a","avatar.creator",15999));
  check(!cache.reusable(true,"a","avatar.creator",16000));
  check(!cache.reusable(false,"a","avatar.creator",1001));
  check(!cache.reusable(true,"b","avatar.creator",1001));
  check(!cache.reusable(true,"a","avatar.read",1001));
  check(!cache.reusable(true,"a","avatar.creator",999));
  cache.clear();check(!cache.reusable(true,"a","avatar.creator",1001));
  HubWakePolicy.RegistrationAttempt registrationAttempt=new HubWakePolicy.RegistrationAttempt();
  check(registrationAttempt.take("avatar.creator")&&!registrationAttempt.take("avatar.creator"));
  check(registrationAttempt.take("avatar.read")&&!registrationAttempt.take("avatar.read"));
  registrationAttempt.clear();check(registrationAttempt.take("avatar.creator"));
  HubWakePolicy.SourceHandoff handoff=new HubWakePolicy.SourceHandoff();
  check(handoff.empty(false)==HubWakePolicy.WAIT);
  handoff.acknowledged("iki.source_verify",true);check(handoff.empty(false)==5);check(handoff.empty(false)==HubWakePolicy.WAIT);
  handoff.acknowledged("iki.source_verify",false);check(handoff.empty(false)==HubWakePolicy.WAIT);
  handoff.acknowledged("iki.source_verify",true);check(handoff.empty(true)==HubWakePolicy.WAIT);check(handoff.empty(false)==HubWakePolicy.WAIT);
  handoff.acknowledged("iki.source_verify",true);handoff.clear();check(handoff.empty(false)==HubWakePolicy.WAIT);
  handoff.acknowledged("iki.create",true);check(handoff.empty(false)==HubWakePolicy.WAIT);
  check(HubWakePolicy.afterDirect(true,true)==HubWakePolicy.WAIT);
  check(HubWakePolicy.afterDirect(true,false)==HubWakePolicy.WAIT);
  check(HubWakePolicy.afterDirect(false,false)==HubWakePolicy.WAIT);
  check(HubWakePolicy.afterDirect(false,true)==2);
  check(HubWakePolicy.idleStatus(false).contains("กดรับคำสั่งเอง"));
  check(HubWakePolicy.idleStatus(true).contains("FCM"));
  check(HubWakePolicy.retry(1)==10);check(HubWakePolicy.retry(3)==30);check(HubWakePolicy.retry(4)==-1);check(HubWakePolicy.retry(100)==-1);
  Map<String,String> data=new HashMap<>();data.put("protocol",HubWakePolicy.PROTOCOL);data.put("event","queue.changed");data.put("app_id","avatar");check(HubWakePolicy.wake(data));data.put("app_id","novelvault");check(!HubWakePolicy.wake(data));
  JSONObject health=new JSONObject();check(!HubWakePolicy.supported(health));health.put("avatar_push_protocol",HubWakePolicy.PROTOCOL);check(HubWakePolicy.supported(health));
  check(HubWakePolicy.scopeCurrent("avatar.creator",true)&&HubWakePolicy.scopeCurrent("avatar.read",false));
  check(!HubWakePolicy.scopeCurrent("avatar.creator",false)&&!HubWakePolicy.scopeCurrent("avatar.read",true)&&!HubWakePolicy.scopeCurrent(null,true));
  check(HubWakePolicy.needsRegistration("","","avatar.creator"));
  check(!HubWakePolicy.needsRegistration("abc123_abcdefghijk:012345","avatar.creator","avatar.creator"));
  check(HubWakePolicy.needsRegistration("abc123_abcdefghijk:012345","avatar.read","avatar.creator"));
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
  System.out.println("FCM wake, event-only idle, finite retry, registration and network recovery contract checks passed");
 }
}
