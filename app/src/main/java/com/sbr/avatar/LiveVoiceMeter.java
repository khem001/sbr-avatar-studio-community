package com.sbr.avatar;
/** Bounded envelope of submitted PCM indexed by actual AudioTrack playback head.
 * Not a phoneme recognizer or measured speaker-to-display latency.
 */
final class LiveVoiceMeter {
 private final short[] ring=new short[96000];
 private long written=0,lastHead=0,lastProgress=Long.MIN_VALUE;
 // AudioTrack playback head is an unsigned 32-bit frame counter.
 private long headEpoch=0,lastRaw=0;
 static long unwrap(long previous,long raw){return VoiceMath.unwrapPlaybackHead(previous,raw);}
 boolean started(){return lastHead>0;}
 long pendingFrames(long raw){return VoiceMath.livePendingFrames(written,headEpoch+lastRaw,raw);}
 void append(short[] data,int from,int n){
  if(n<0||from<0||from>data.length-n)throw new IllegalArgumentException("PCM range");
  for(int i=0;i<n;i++)ring[(int)((written+i)%ring.length)]=data[from+i];
  written+=n;
 }
 float level(long raw,long now){
  if(raw<0||raw>0xffffffffL)return 0;
  long head=unwrap(headEpoch+lastRaw,raw);
  if(head<=0||head>written||head<lastHead)return 0;
  headEpoch=head&~0xffffffffL;lastRaw=raw;
  if(head>lastHead){lastHead=head;lastProgress=now;}
  if(lastProgress==Long.MIN_VALUE||now-lastProgress>120)return 0;
  long start=Math.max(Math.max(0,written-ring.length),head-960);
  if(start>=head)return 0;
  double sum=0;
  for(long i=start;i<head;i++){double v=ring[(int)(i%ring.length)]/32768.0;sum+=v*v;}
  return (float)Math.min(1,Math.max(0,(Math.sqrt(sum/(head-start))-.012)*6));
 }
}
