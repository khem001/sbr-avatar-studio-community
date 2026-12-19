package com.sbr.avatar;
public final class StudioVoiceLinkTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args){
  check(StudioVoiceLink.matches("a","a",true,true));
  check(!StudioVoiceLink.matches("a","b",true,true));
  check(!StudioVoiceLink.matches("a","a",false,true));
  check(!StudioVoiceLink.matches("a","a",true,false));
  check(!StudioVoiceLink.matches("","",true,true));
  StudioVoiceLink.Owner owner=new StudioVoiceLink.Owner();Object old=new Object(),next=new Object();
  check(owner.acquire(old)&&owner.owns(old)&&!owner.acquire(next));
  check(!owner.release(next)&&owner.owns(old));
  check(owner.release(old)&&owner.acquire(next)&&!owner.release(old)&&owner.owns(next));
  check(owner.release(next)&&!owner.owns(next));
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
