package com.sbr.avatar;
/** Bounded envelope of submitted PCM indexed by actual AudioTrack playback head.
 * Not a phoneme recognizer or measured speaker-to-display latency.
 */
final class LiveVoiceMeter {
 private final short[] ring;
 private long written=0,lastHead=0,lastProgress=Long.MIN_VALUE;
 // One accepted unsigned counter shared by pending-frame and envelope reads.
 private long counterHead=0;
 private float lastLevel=0;
 LiveVoiceMeter(){this(true);}
 LiveVoiceMeter(boolean envelope){ring=envelope?new short[96000]:null;}
 static long unwrap(long previous,long raw){return VoiceMath.unwrapPlaybackHead(previous,raw);}
 boolean started(){return counterHead>0;}
 // Only the playback owner calls this. Keep sampling a submitted tail
 // and publish its final zero; idle/unlinked sessions keep the old wait.
 boolean envelopeActive(){return ring!=null&&(written>counterHead||lastLevel>0);}
 private long observeHead(long raw){
  long pending=VoiceMath.livePendingFrames(written,counterHead,raw);
  if(pending<0)return -1;
  counterHead=written-pending;
  return counterHead;
 }
 long pendingFrames(long raw){long head=observeHead(raw);return head<0?-1:written-head;}
 void append(short[] data,int from,int n){
  if(n<0||from<0||from>data.length-n)throw new IllegalArgumentException("PCM range");
  if(ring!=null){
   int kept=Math.min(n,ring.length),skip=n-kept;
   int start=(int)((written+skip)%ring.length),first=Math.min(kept,ring.length-start);
   System.arraycopy(data,from+skip,ring,start,first);
   System.arraycopy(data,from+skip+first,ring,0,kept-first);
  }
  written+=n;
 }
 float level(long raw,long now){
  long head=observeHead(raw);
  if(ring==null||head<=0||head<lastHead)return lastLevel=0;
  if(head>lastHead){lastHead=head;lastProgress=now;}
  if(lastProgress==Long.MIN_VALUE||now-lastProgress>120)return lastLevel=0;
  long start=Math.max(Math.max(0,written-ring.length),head-960);
  if(start>=head)return lastLevel=0;
  double sum=0;
  for(long i=start;i<head;i++){double v=ring[(int)(i%ring.length)]/32768.0;sum+=v*v;}
  return lastLevel=(float)Math.min(1,Math.max(0,(Math.sqrt(sum/(head-start))-.012)*6));
 }
}
