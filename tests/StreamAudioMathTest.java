package com.sbr.avatar;
public class StreamAudioMathTest{
 static void check(boolean x){if(!x)throw new AssertionError();}
 public static void main(String[] a){
  check(StreamAudioMath.samples(250_000_000L)==12000);check(StreamAudioMath.samples(-250_000_000L)==-12000);
  check(StreamAudioMath.pts(48000)==1000000);check(StreamAudioMath.sourceIndex(0,12000)==-12000);check(StreamAudioMath.sourceIndex(12000,12000)==0);
  check(StreamAudioMath.gain((short)20000,200)==32767);check(StreamAudioMath.gain((short)-20000,200)==-32768);check(StreamAudioMath.gain((short)20000,0)==0);check(StreamAudioMath.gain((short)10000,50)==5000);
  StreamAudioMath.Alignment late=new StreamAudioMath.Alignment(48000,36000,12000);
  check(late.lead==12000&&late.overlap==36000&&late.tail==0&&late.usable()&&!late.padded());
  StreamAudioMath.Alignment early=new StreamAudioMath.Alignment(48000,36000,-12000);
  check(early.lead==0&&early.overlap==24000&&early.tail==24000&&early.padded()&&early.padMillis()==500);
  check(!new StreamAudioMath.Alignment(48000,100,0).usable());
  check(StreamAudioMath.durationMatches(1_000_000,1_150_000,150_000)&&!StreamAudioMath.durationMatches(1_000_000,1_150_001,150_000));
  StreamAudioMath.MicClock clock=new StreamAudioMath.MicClock();long origin=10_000_000_000L;
  clock.fallback(origin+20_000_000L,960);check(clock.origin()==origin&&!clock.hardware());
  clock.observe(48000,origin+1_000_000_000L,origin+1_010_000_000L);check(clock.hardware()&&clock.origin()==origin);
  clock.observe(96000,origin+2_300_000_000L,origin+2_310_000_000L);
  clock.observe(144000,origin+3_300_000_000L,origin+3_310_000_000L);check(!clock.unstable());
  clock.observe(192000,origin+4_300_000_000L,origin+4_310_000_000L);check(clock.unstable());
  clock.observe(240000,origin+5_000_000_000L,origin+5_010_000_000L);check(!clock.unstable());
  clock.observe(1,origin+6_000_000_000L,origin+6_010_000_000L);check(clock.origin()==origin&&!clock.unstable());
  System.out.println("Stream audio timeline/gain, overlap, duration and timestamp tests passed");
 }
}
