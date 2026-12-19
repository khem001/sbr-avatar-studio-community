package com.sbr.avatar;
/** Exact per-overlay ownership prevents a retired session from capturing for a new avatar. */
final class StudioVoiceLink {
 /** Hold ownership until the old native workers have actually finished. */
 static final class Owner {
  private Object active;
  synchronized boolean acquire(Object candidate){if(candidate==null||active!=null)return false;active=candidate;return true;}
  synchronized boolean owns(Object candidate){return candidate!=null&&active==candidate;}
  synchronized boolean release(Object candidate){if(!owns(candidate))return false;active=null;return true;}
 }

 static boolean matches(String expected,String active,boolean running,boolean face){
  return expected!=null&&!expected.isEmpty()&&expected.equals(active)&&running&&face;
 }
}
