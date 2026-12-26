package com.sbr.avatar;
public final class HubEventWakeTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  for(String k:new String[]{HubEventWake.START,HubEventWake.PUSH,HubEventWake.MANUAL,HubEventWake.RECOVER,HubEventWake.REFRESH,HubEventWake.VIEW}){
   ok(HubEventWake.allowed("session","session",k));ok(!HubEventWake.allowed("other","session",k));ok(!HubEventWake.allowed("","",k));ok(!HubEventWake.allowed(null,"session",k));
  }
  ok(!HubEventWake.allowed("session","session","draft.publish"));ok(!HubEventWake.allowed("session","session",null));
  ok(HubEventWake.manual(HubEventWake.RECOVER)==2&&HubEventWake.manual(HubEventWake.PUSH)==0);
  ok(HubEventWake.refresh(HubEventWake.PUSH)&&HubEventWake.refresh(HubEventWake.REFRESH));
  ok(HubEventWake.cacheEligible(HubEventWake.PUSH)&&HubEventWake.cacheEligible(HubEventWake.VIEW));
  ok(!HubEventWake.refresh(HubEventWake.VIEW)&&!HubEventWake.refreshRegistration(HubEventWake.VIEW));
  ok(!HubEventWake.cacheEligible(HubEventWake.MANUAL)&&!HubEventWake.cacheEligible(HubEventWake.RECOVER));
  ok(!HubEventWake.coalesce("session",HubEventWake.PUSH,"session",HubEventWake.VIEW));
  ok(HubEventWake.queueDelay(1000,1042)==42);
  ok(HubEventWake.queueDelay(1000,1000)==0);
  ok(HubEventWake.queueDelay(-1,1042)==-1);
  ok(HubEventWake.queueDelay(1042,1000)==-1);
  ok(HubEventWake.queueDelay(0,Long.MAX_VALUE)==Long.MAX_VALUE);
  ok(!HubEventWake.refreshRegistration(HubEventWake.PUSH)&&!HubEventWake.refreshRegistration(HubEventWake.MANUAL)&&HubEventWake.refreshRegistration(HubEventWake.REFRESH));
  ok(HubEventWake.coalesce("session",HubEventWake.PUSH,"session",HubEventWake.PUSH));
  ok(!HubEventWake.coalesce("session",HubEventWake.PUSH,"old",HubEventWake.PUSH));
  ok(!HubEventWake.coalesce("session",HubEventWake.PUSH,"session",HubEventWake.RECOVER));
  ok(!HubEventWake.coalesce("session",HubEventWake.REFRESH,"session",HubEventWake.PUSH));
  ok(!HubEventWake.coalesce("",HubEventWake.PUSH,"",HubEventWake.PUSH));
  ok(HubEventWake.recoveryOnly(HubEventWake.RECOVER));
  for(String k:new String[]{HubEventWake.START,HubEventWake.PUSH,HubEventWake.MANUAL,HubEventWake.REFRESH,null})ok(!HubEventWake.recoveryOnly(k));
  System.out.println("Event wake generation, revoke, kind allowlist and explicit recovery passed");
 }
}
