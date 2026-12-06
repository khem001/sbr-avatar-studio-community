package com.sbr.avatar;
public class VoiceMathTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  long mb=1024L*1024;
  if(!VoiceMath.memoryAllowed(1024*mb,256*mb,false,256*mb)||VoiceMath.memoryAllowed(1024*mb-1,256*mb,false,256*mb)||VoiceMath.memoryAllowed(4096*mb,256*mb,true,0)||VoiceMath.memoryAllowed(100*mb,256*mb,false,0)||VoiceMath.memoryAllowed(4096*mb,256*mb,false,Long.MAX_VALUE))throw new AssertionError("memory guard boundaries");
  if(VoiceMath.threads(0,8)!=1||VoiceMath.threads(1,8)!=3||VoiceMath.threads(2,8)!=4||VoiceMath.threads(2,2)!=2||VoiceMath.threads(-1,8)!=3||VoiceMath.threads(2,0)!=1)throw new AssertionError("CPU profile bounds");
  check(Math.abs(VoiceMath.shift(100,12)-200)<.01);check(VoiceMath.shift(0,12)==0);
  check(VoiceMath.coarse(0)==1&&VoiceMath.coarse(50)==1&&VoiceMath.coarse(1100)==255);
  check(VoiceMath.frames(16000,49,100)==98);
  float[] a=VoiceMath.upsample(new float[]{1,2,3,4},2,2,3);
  check(a.length==6&&a[0]==1&&a[2]==1&&a[4]==3);
  check(VoiceMath.pcm(Float.NaN)==0&&VoiceMath.pcm(2)==32767);
  System.out.println("Voice math tests passed");
 }
}
