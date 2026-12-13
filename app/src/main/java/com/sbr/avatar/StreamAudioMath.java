package com.sbr.avatar;
/** PCM math and monotonic capture alignment. No model or external dependencies. */
final class StreamAudioMath {
 static final int RATE=48000;
 static long samples(long nanos){return Math.round(nanos*(RATE/1_000_000_000.0));}
 static long pts(long frames){return frames*1_000_000L/RATE;}
 static short gain(short sample,int pct){return (short)Math.max(-32768,Math.min(32767,Math.round(sample*Math.max(0,Math.min(200,pct))/100f)));}
 static long sourceIndex(long videoFrame,long firstMicFrame){return videoFrame-firstMicFrame;}
 static final long MIN_OVERLAP=RATE/10,MAX_DRIFT_NS=250_000_000L;
 static final class Alignment{
  final long count,available,offset,lead,overlap,tail;
  Alignment(long count,long available,long offset){
   if(count<1||available<1||count>Integer.MAX_VALUE||available>Integer.MAX_VALUE||offset< -available||offset>count)throw new IllegalArgumentException("Audio alignment range");
   this.count=count;this.available=available;this.offset=offset;
   lead=Math.max(0,offset);long skip=Math.max(0,-offset);
   overlap=Math.max(0,Math.min(count-lead,available-skip));tail=count-lead-overlap;
  }
  boolean usable(){return overlap>=Math.min(MIN_OVERLAP,count);}
  boolean padded(){return lead+tail>RATE/4;}
  long padMillis(){return pts(lead+tail)/1000;}
 }
 static boolean durationMatches(long expected,long actual,long tolerance){
  return expected>0&&actual>0&&tolerance>=0&&Math.abs(expected-actual)<=tolerance;
 }
 /** Hardware recording origin, sampled against the same monotonic clock as video.
  * Fallback is an estimate, never advertised as hardware-verified. */
 static final class MicClock{
  private long origin=Long.MIN_VALUE,lastPosition=-1,lastStamp=Long.MIN_VALUE;
  private boolean hardware=false;private int drift=0;
  void fallback(long now,int count){if(origin==Long.MIN_VALUE&&count>0)origin=now-count*1_000_000_000L/RATE;}
  void observe(long position,long stamp,long now){
   if(origin==Long.MIN_VALUE||position<0||position>Integer.MAX_VALUE||stamp<=0||stamp>now+100_000_000L||now-stamp>2_000_000_000L||position<=lastPosition||stamp<=lastStamp)return;
   long estimate=stamp-position*1_000_000_000L/RATE;
   if(!hardware){
    if(Math.abs(estimate-origin)>2_000_000_000L)return;
    origin=estimate;hardware=true;
   }else if(Math.abs(estimate-origin)>MAX_DRIFT_NS)drift++;else drift=0;
   lastPosition=position;lastStamp=stamp;
  }
  long origin(){return origin;}
  boolean hardware(){return hardware;}
  boolean unstable(){return drift>=3;}
 }
}
