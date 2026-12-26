package com.sbr.avatar;
/** Exact per-overlay ownership prevents a retired session from capturing for a new avatar. */
final class StudioVoiceLink {
 /** Hold ownership until the old native workers have actually finished. */
 static final class Owner {
  private Object active;
  synchronized boolean acquire(Object candidate){if(candidate==null||active!=null)return false;active=candidate;return true;}
  synchronized boolean occupied(){return active!=null;}
  synchronized boolean owns(Object candidate){return candidate!=null&&active==candidate;}
  synchronized boolean release(Object candidate){if(!owns(candidate))return false;active=null;return true;}
 }

 /** Local authoring Activities may overlap during their existing handoff.
  * Identity ownership survives pause and drains before the last release. */
 static final class EditorOwners {
  private final java.util.Set<Object> active=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
  synchronized boolean enter(Object editor){return editor!=null&&active.add(editor);}
  synchronized boolean owns(Object editor){return active.contains(editor);}
  synchronized boolean occupied(){return !active.isEmpty();}
  synchronized boolean release(Object editor){return active.remove(editor);}
 }
 /** Main-thread pending foreground request. Cancel without dropping its identity
  * before Android delivers START, so that a late START cannot open the mic. */
 static final class PendingStart {
  final String id,link;private boolean cancelled;
  PendingStart(String id,String link){this.id=id;this.link=link==null?"":link;}
  boolean matches(String request){return id.equals(request);}
  boolean cancelLinked(String token){if(token==null||token.isEmpty()||!link.equals(token))return false;cancelled=true;return true;}
  void cancel(){cancelled=true;}
  boolean cancelled(){return cancelled;}
 }
 /** Atomic token + played level + timestamp; NaN means camera owns mouth. */
 static final class Playback {
  private String token="";
  private float level;
  private long at=-1;
  synchronized void begin(String next){token=next;level=0;at=-1;}
  synchronized boolean clear(){boolean linked=!token.isEmpty();begin("");return linked;}
  synchronized String token(){return token;}
  synchronized boolean update(String expected,float value,long now){
   if(token.isEmpty()||!token.equals(expected)||now<0||now<at)return false;
   level=Float.isFinite(value)?Math.max(0,Math.min(1,value)):0;at=now;return true;
  }
  synchronized float read(String expected,long now){
   if(token.isEmpty()||!token.equals(expected))return Float.NaN;
   return at>=0&&now>=at&&now-at<=200?level:0;
  }
 }
 // Preserve the unmodified camera sample for later replay or voice release.
 static float[] composeMouth(float[] camera,float played){
  if(!Float.isFinite(played)||camera.length<=5)return camera;
  float[] result=camera.clone();result[5]=played;
  if(result.length>12){result[11]=0;result[12]=0;}
  return result;
 }

 // The pending reservation has the same admission priority as a running scene.
 static boolean studioOccupied(boolean presentation,boolean running,boolean finalizing){return presentation||running||finalizing;}
 // A generic gaming/standalone voice request must not join a reserved scene.
 // A presentation request is allowed only with its currently claimed token.
 static boolean voiceModeAllowed(boolean reserved,boolean presentation,boolean valid){return reserved?presentation&&valid:!presentation;}

 // Only the exact one-time reserved Activity session may claim the live host.
 static boolean presentationClaim(String request,String reservation,boolean cancelled,boolean running,boolean finalizing){
  return !cancelled&&!running&&!finalizing&&request!=null&&!request.isEmpty()&&request.equals(reservation);
 }
 static boolean presentationStop(String expected,String reserved){
  return expected!=null&&!expected.isEmpty()&&expected.equals(reserved);
 }
 static boolean waitForLinkedAvatar(String expected,String active,boolean presentation){
  return expected!=null&&!expected.isEmpty()&&(expected.equals(active)||(!presentation&&(active==null||active.isEmpty())));
 }
 static boolean matches(String expected,String active,boolean running,boolean face){
  return expected!=null&&!expected.isEmpty()&&expected.equals(active)&&running&&face;
 }
}
