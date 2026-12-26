package com.sbr.avatar;
public final class StudioVoiceLinkTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args){
  for(int bits=0;bits<8;bits++){
   boolean reserved=(bits&1)!=0,running=(bits&2)!=0,finalizing=(bits&4)!=0;
   check(StudioVoiceLink.studioOccupied(reserved,running,finalizing)==(bits!=0));
   check(StudioVoiceLink.voiceModeAllowed(reserved,running,finalizing)==(reserved?running&&finalizing:!running));
  }
  check(StudioVoiceLink.matches("a","a",true,true));
  check(!StudioVoiceLink.matches("a","b",true,true));
  check(!StudioVoiceLink.matches("a","a",false,true));
  check(!StudioVoiceLink.matches("a","a",true,false));
  check(!StudioVoiceLink.matches("","",true,true));
  check(StudioVoiceLink.presentationClaim("one","one",false,false,false));
  check(!StudioVoiceLink.presentationClaim("old","one",false,false,false));
  check(!StudioVoiceLink.presentationClaim("one","one",true,false,false));
  check(!StudioVoiceLink.presentationClaim("one","one",false,true,false));
  check(!StudioVoiceLink.presentationClaim("one","one",false,false,true));
  check(!StudioVoiceLink.presentationClaim("","",false,false,false));
  check(!StudioVoiceLink.presentationClaim(null,"one",false,false,false));
  check(StudioVoiceLink.presentationStop("one","one"));
  check(!StudioVoiceLink.presentationStop("old","one"));
  check(!StudioVoiceLink.presentationStop("",""));
  check(!StudioVoiceLink.presentationStop(null,"one"));
  check(!StudioVoiceLink.presentationStop("one",null));
  check(StudioVoiceLink.waitForLinkedAvatar("one","one",true));
  check(!StudioVoiceLink.waitForLinkedAvatar("one","",true));
  check(!StudioVoiceLink.waitForLinkedAvatar("one","other",true));
  check(StudioVoiceLink.waitForLinkedAvatar("one","",false));
  check(!StudioVoiceLink.waitForLinkedAvatar("one","other",false));
  check(!StudioVoiceLink.waitForLinkedAvatar("","",false));
  StudioVoiceLink.PendingStart pending=new StudioVoiceLink.PendingStart("request-a","scene-a");
  check(pending.matches("request-a")&&!pending.matches("request-b")&&!pending.cancelled());
  check(!pending.cancelLinked("scene-b")&&!pending.cancelled());
  check(pending.cancelLinked("scene-a")&&pending.cancelled()&&pending.matches("request-a"));
  StudioVoiceLink.PendingStart standalone=new StudioVoiceLink.PendingStart("request-b",null);
  check(!standalone.cancelLinked("")&&!standalone.cancelLinked("scene-a")&&!standalone.cancelled());
  standalone.cancel();check(standalone.cancelled()&&standalone.matches("request-b"));
  StudioVoiceLink.Owner owner=new StudioVoiceLink.Owner();Object old=new Object(),next=new Object();
  check(!owner.occupied());
  check(owner.acquire(old)&&owner.occupied()&&owner.owns(old)&&!owner.acquire(next));
  check(!owner.release(next)&&owner.owns(old));
  check(owner.release(old)&&owner.acquire(next)&&!owner.release(old)&&owner.owns(next));
  check(owner.release(next)&&!owner.owns(next)&&!owner.occupied());
  StudioVoiceLink.EditorOwners editors=new StudioVoiceLink.EditorOwners();Object image=new Object(),creator=new Object(),stale=new Object();
  check(!editors.occupied()&&!editors.enter(null)&&!editors.release(stale));
  check(editors.enter(image)&&editors.occupied()&&editors.owns(image));
  check(!editors.enter(image)&&editors.enter(creator)&&editors.owns(creator));
  check(!editors.release(stale)&&editors.occupied());
  check(editors.release(image)&&!editors.owns(image)&&editors.occupied());
  check(!editors.release(image)&&editors.owns(creator));
  check(editors.release(creator)&&!editors.occupied());
  check(editors.enter(image)&&!editors.release(creator)&&editors.owns(image));
  check(editors.release(image)&&!editors.occupied());
  StudioVoiceLink.Playback playback=new StudioVoiceLink.Playback();
  check(Float.isNaN(playback.read("a",0)));playback.begin("a");
  check(playback.read("a",1)==0&&Float.isNaN(playback.read("b",1)));
  check(playback.update("a",.8f,100)&&playback.read("a",300)==.8f&&playback.read("a",301)==0);
  check(!playback.update("b",1,101)&&!playback.update("a",1,99));
  check(playback.read("a",101)==.8f);check(playback.clear());
  check(!playback.update("a",1,102)&&Float.isNaN(playback.read("a",102)));
  playback.begin("b");check(!playback.update("a",1,103)&&playback.read("b",103)==0);
  check(playback.update("b",Float.NaN,104)&&playback.read("b",104)==0);
  float[] camera=new float[52];camera[0]=12;camera[5]=.3f;camera[11]=.4f;camera[12]=.5f;
  float[] voice=StudioVoiceLink.composeMouth(camera,.8f);check(voice!=camera&&voice[0]==12&&voice[5]==.8f&&voice[11]==0&&voice[12]==0);
  check(camera[5]==.3f&&camera[11]==.4f&&camera[12]==.5f);
  float[] nextMouthPose=StudioVoiceLink.composeMouth(camera,.2f);check(nextMouthPose[5]==.2f&&voice[5]==.8f);
  check(StudioVoiceLink.composeMouth(camera,Float.NaN)==camera);
  check(StudioVoiceLink.composeMouth(new float[6],.5f)[5]==.5f);
  LiveVoiceMeter m=new LiveVoiceMeter();short[] a=new short[1920];java.util.Arrays.fill(a,960,1920,(short)12000);
  m.append(a,0,a.length);
  check(m.level(0,0)==0);check(m.level(960,20)==0);check(m.level(1920,40)>.5f);check(m.level(1920,200)==0);
  check(m.level(2000,220)==0);
  check(LiveVoiceMeter.unwrap(0xffffffffL,0)==0x100000000L);
  check(LiveVoiceMeter.unwrap(0x100000000L,960)==0x1000003c0L);
  check(LiveVoiceMeter.unwrap(100,90)==90);
  LiveVoiceMeter silent=new LiveVoiceMeter(false);
  silent.append(a,0,a.length);check(!silent.started());
  check(silent.pendingFrames(960)==960&&silent.started());
  check(silent.pendingFrames(959)==-1&&silent.pendingFrames(1921)==-1);
  check(silent.pendingFrames(1920)==0&&silent.level(1920,100)==0);
  // Pending queries update the monotonic counter even without envelope sampling.
  LiveVoiceMeter linked=new LiveVoiceMeter();
  linked.append(a,0,a.length);check(linked.pendingFrames(1920)==0);
  check(linked.level(1919,20)==0&&linked.level(1920,40)>.5f);
  // Large writes retain the newest two seconds, including physical ring wrap.
  short[] large=new short[96017];java.util.Arrays.fill(large,large.length-960,large.length,(short)12000);
  linked.append(large,0,large.length);
  check(linked.level(1920+large.length,60)>.5f);
  check(linked.level(1920+large.length,181)==0);
  System.out.println("Linked voice ownership and played-PCM meter passed");
 }
}
