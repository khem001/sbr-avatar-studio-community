package com.sbr.avatar;
public final class StudioVoiceLinkTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args){
  check(StudioVoiceLink.matches("a","a",true,true));
  check(!StudioVoiceLink.matches("a","b",true,true));
  check(!StudioVoiceLink.matches("a","a",false,true));
  check(!StudioVoiceLink.matches("a","a",true,false));
  check(!StudioVoiceLink.matches("","",true,true));
  LiveVoiceMeter m=new LiveVoiceMeter();short[] a=new short[1920];java.util.Arrays.fill(a,960,1920,(short)12000);
  m.append(a,0,a.length);
  check(m.level(0,0)==0);check(m.level(960,20)==0);check(m.level(1920,40)>.5f);check(m.level(1920,200)==0);
  check(m.level(2000,220)==0);
  System.out.println("Linked voice ownership and played-PCM meter passed");
 }
}
