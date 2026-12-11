package com.sbr.avatar;
/** Exact per-overlay ownership prevents a retired session from capturing for a new avatar. */
final class StudioVoiceLink {
 static boolean matches(String expected,String active,boolean running,boolean face){
  return expected!=null&&!expected.isEmpty()&&expected.equals(active)&&running&&face;
 }
}
