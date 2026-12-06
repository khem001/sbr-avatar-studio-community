package com.sbr.avatar;
public class StreamAudioMathTest{
 static void check(boolean x){if(!x)throw new AssertionError();}
 public static void main(String[] a){
  check(StreamAudioMath.samples(250_000_000L)==12000);check(StreamAudioMath.samples(-250_000_000L)==-12000);
  check(StreamAudioMath.pts(48000)==1000000);check(StreamAudioMath.sourceIndex(0,12000)==-12000);check(StreamAudioMath.sourceIndex(12000,12000)==0);
  check(StreamAudioMath.gain((short)20000,200)==32767);check(StreamAudioMath.gain((short)-20000,200)==-32768);check(StreamAudioMath.gain((short)20000,0)==0);check(StreamAudioMath.gain((short)10000,50)==5000);
  System.out.println("Stream audio timeline/gain tests passed");
 }
}
