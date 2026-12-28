package com.sbr.avatar;
import java.io.IOException;
import java.util.Arrays;
final class StreamVoiceMath {
 static final int RATE=48000, CORE=RATE*3, FADE=RATE/10, CONTEXT=RATE/4;
 // The existing offline mixer uses signed int sample positions. Reserve room
 // for its trailing context and loop increment. This is a representation limit,
 // not a preview duration choice; keep all recording paths within it.
 static final int MAX_SECONDS=(Integer.MAX_VALUE-2*CORE)/RATE-1;
 static final long RESERVE=300L*1024*1024;
 static boolean validPcm(long bytes){return bytes>=RATE&&bytes%2==0&&bytes<=2L*RATE*(MAX_SECONDS+1);}
 static boolean durationSupported(long micros){return micros>=100_000&&micros<=(MAX_SECONDS+1L)*1_000_000L;}
 // Remaining free space needed while recording. Already-written video/PCM
 // occupy disk, so reserve one future copy, not two copies of the existing file.
 // Include a short write-ahead allowance for VBR, raw audio, and finalization.
 static long remainingBytes(int bitrate,long videoBytes,long rawBytes,boolean mic,boolean ai){
  if(bitrate<=0||videoBytes<0||rawBytes<0||ai&&!mic)throw new IllegalArgumentException("recording settings");
  long nextVideo=((long)bitrate*10+7)/8*2; // ten seconds, 2x nominal bitrate
  long nextRaw=2L*RATE*10;
  long pcm=mic?sat(rawBytes,nextRaw):0;
  long free=sat(RESERVE,nextVideo);
  if(mic){free=sat(free,nextRaw);free=sat(free,sat(videoBytes,nextVideo));free=sat(free,sat(pcm/4,8L*1024*1024));}
  if(ai)free=sat(free,pcm);
  return free;
 }
 private static long sat(long a,long b){return a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b;}
 static boolean canContinue(long free,int bitrate,long video,long pcm,boolean mic,boolean ai){return free>=remainingBytes(bitrate,video,pcm,mic,ai);}
 // At finalization reserve actual output sizes; allow for AAC container overhead.
 static long finalizationBytes(long video,long pcm,boolean ai){
  if(video<0||pcm<0)throw new IllegalArgumentException("file size");
  long required=sat(RESERVE,sat(video,sat(pcm/4,8L*1024*1024)));
  return ai?sat(required,pcm):required;
 }
 static int start(int core){return Math.max(0,core-FADE);}
 static int end(int core,int total){return Math.min(total,core+CORE+FADE);}
 static float weight(int i,int core,int total){
  if(core>0&&i<core+FADE)return Math.max(0,Math.min(1,(i-(core-FADE))/(float)(2*FADE)));
  if(core+CORE<total&&i>=core+CORE-FADE)return Math.max(0,Math.min(1,(core+CORE+FADE-i)/(float)(2*FADE)));
  return 1;
 }
 interface SampleSink{void write(float value)throws IOException;}
 static final class Mixer{
  private int written;
  private float[] tail=new float[0];
  int written(){return written;}
  void append(int core,int total,float[] values,SampleSink sink)throws IOException{
   int lo=start(core),hi=end(core,total);
   if(core<0||core>=total||core%CORE!=0||written!=lo||values.length!=hi-lo||tail.length>values.length)throw new IOException("Invalid AI chunk timeline");
   for(int i=0;i<tail.length;i++)values[i]=tail[i]+values[i];
   int flush=core+CORE<total?start(core+CORE):total;
   for(int i=0;i<flush-lo;i++)sink.write(values[i]);
   tail=Arrays.copyOfRange(values,flush-lo,values.length);written=flush;
  }
 }
 /** Refuse a synthesized chunk that does not cover its real output window.
  * Padded context outside the window need not be retained. */
 // Widen before multiplying: 48 kHz * even one second of samples
 // can exceed Integer.MAX_VALUE. Shared by playback, mixing and validation.
 static double samplePosition(long frame,int outputRate,int inputRate){
  if(frame<0||outputRate<=0||inputRate<=0)throw new IllegalArgumentException("Audio sample position");
  return frame*(double)outputRate/inputRate;
 }
 static void requireCoverage(float[] samples,int sampleRate,int start,int end)throws IOException{
  if(samples==null||sampleRate<16000||sampleRate>48000||start<0||end<=start)throw new IOException("AI output range");
  double first=samplePosition(start,sampleRate,RATE),last=samplePosition(end-1,sampleRate,RATE);
  if(first<0||last>=samples.length)throw new IOException("ผลเสียง AI ไม่ครอบคลุมช่วงที่ต้องใช้");
  int lo=(int)first,hi=Math.min(samples.length-1,(int)Math.ceil(last));
  for(int i=lo;i<=hi;i++)if(!Float.isFinite(samples[i]))throw new IOException("ผลเสียง AI มีค่าผิดปกติ");
 }
 static float interpolate(float[] a,double pos){
  if(pos<0||pos>=a.length)return 0;int i=(int)pos;float f=(float)(pos-i),x=a[i],y=a[Math.min(i+1,a.length-1)];
  return Float.isFinite(x)&&Float.isFinite(y)?x+(y-x)*f:0;
 }
 // 40 ms preceding context; one second of new input. Retain only
 // real output samples for the next contiguous overlap.
 static final int LIVE_OVERLAP=1920;
 static int liveAvailable(float[] samples,int rate)throws IOException{return liveAvailable(samples,rate,RATE);}
 static int liveAvailable(float[] samples,int rate,int core)throws IOException{
  if(samples==null||rate<16000||rate>48000||(!VoiceMath.liveCoreFrames(core)&&core!=RATE*2))throw new IOException("Invalid live audio");
  int end=(int)Math.min(core+LIVE_OVERLAP,(long)samples.length*RATE/rate);
  if(end<core)throw new IOException("Live AI output missing core");
  requireCoverage(samples,rate,0,end);return end;
 }
 // Bounded SOLA-style alignment within the existing 40 ms overlap.
 // Search +/-5 ms using decimated zero-mean normalized correlation.
 // Never shift the non-overlap core or carry an offset into the next chunk.
 static final int LIVE_ALIGN_MAX=240;
 static double overlapCorrelation(float[] tail,int length,float[] incoming,int shift){
  int from=LIVE_ALIGN_MAX,to=Math.min(length,LIVE_OVERLAP-LIVE_ALIGN_MAX);
  if(to-from<480)return -2;
  double x=0,y=0,xx=0,yy=0,xy=0;int n=0;
  for(int k=from;k<to;k+=8){
   double a=tail[k],b=incoming[k+shift];
   x+=a;y+=b;xx+=a*a;yy+=b*b;xy+=a*b;n++;
  }
  double va=xx-x*x/n,vb=yy-y*y/n;
  if(va/n<1e-6||vb/n<1e-6)return -2;
  return (xy-x*y/n)/Math.sqrt(va*vb);
 }
 static int liveAlignment(float[] tail,int length,float[] incoming){
  if(length<960)return 0;
  double zero=overlapCorrelation(tail,length,incoming,0),best=zero;
  int offset=0;
  for(int shift=-LIVE_ALIGN_MAX;shift<=LIVE_ALIGN_MAX;shift+=8){
   double score=overlapCorrelation(tail,length,incoming,shift);
   if(score>best+1e-9||(Math.abs(score-best)<=1e-9&&Math.abs(shift)<Math.abs(offset))){best=score;offset=shift;}
  }
  return best>=.65&&best-zero>=.08?offset:0;
 }
 static final class LiveMixer{
  private final float[] tail=new float[LIVE_OVERLAP],incomingOverlap=new float[LIVE_OVERLAP];
  private int tailLength=0;
  // Last emitted PCM, not an extra retained audio segment.
  private short lastPcm;
  private long last=-1;
  private int alignment;
  int alignmentFrames(){return alignment;}
  private final int core;
  LiveMixer(){this(RATE);}
  LiveMixer(int core){
   if(!VoiceMath.liveCoreFrames(core))throw new IllegalArgumentException("Live core frames");
   this.core=core;
  }
  boolean contiguous(long sequence){return last>=0&&sequence==last+1;}
  int render(long sequence,float[] samples,int rate,short[] pcm)throws IOException{
   return render(sequence,samples,rate,pcm,false);
  }
  // A platform underrun interrupts even contiguous source sequences.
  // Preserve fresh context duration without blending a stale tail.
  int render(long sequence,float[] samples,int rate,short[] pcm,boolean resumed)throws IOException{
   if(sequence<0||sequence<=last||pcm.length<core)throw new IOException("Invalid live audio timeline");
   int available=liveAvailable(samples,rate,core),n=0;
   boolean consecutive=contiguous(sequence);
   alignment=0;
   if(consecutive){
    for(int k=0;k<LIVE_OVERLAP;k++)incomingOverlap[k]=interpolate(samples,samplePosition(k,rate,RATE));
    if(!resumed)alignment=liveAlignment(tail,tailLength,incomingOverlap);
    for(int k=0;k<LIVE_OVERLAP;k++){
     float incoming=incomingOverlap[k];
     if(resumed){pcm[n++]=VoiceMath.pcm(incoming*Math.min(1,k/240f));continue;}
     // A zero/one-sample tail cannot form a meaningful crossfade.
     // Decay only the boundary difference over the existing 5ms fade.
     // No repeated waveform, extra context, samples or time offset.
     if(tailLength<=1&&k<240){
      if(k==0){pcm[n++]=lastPcm;continue;}
      float correction=lastPcm/32767f-incomingOverlap[0];
      pcm[n++]=VoiceMath.pcm(incoming+correction*(1-k/240f));continue;
     }
     float f=k<tailLength?Math.min(1,k/(float)Math.max(1,tailLength-1)):1;
     // Fade the correction to zero before the original core boundary.
     // At the start the old tail dominates; the clamped offset cannot read outside the overlap.
     if(alignment!=0&&f<1){
      double pos=Math.max(0,Math.min(LIVE_OVERLAP-1,k+alignment*(1-f)));
      incoming=interpolate(incomingOverlap,pos);
     }
     pcm[n++]=VoiceMath.pcm(f==1?incoming:tail[k]*(1-f)+incoming*f);
    }
   }
   for(int k=LIVE_OVERLAP;k<core;k++){
    float value=interpolate(samples,samplePosition(k,rate,RATE));
    if(!consecutive&&k-LIVE_OVERLAP<240)value*=(k-LIVE_OVERLAP)/240f;
    pcm[n++]=VoiceMath.pcm(value);
   }
   tailLength=available-core;
   for(int k=0;k<tailLength;k++)tail[k]=interpolate(samples,samplePosition(core+k,rate,RATE));
   lastPcm=pcm[n-1];last=sequence;return n;
  }
 }
 static float[] downsample(short[] src){
  float[] out=new float[(src.length+2)/3];double[] filter=new double[31];double norm=0;
  for(int k=-15;k<=15;k++){double w=.5+.5*Math.cos(Math.PI*k/16),h=k==0?7.0/24:Math.sin(Math.PI*k*7/24)/(Math.PI*k);filter[k+15]=h*w;norm+=h*w;}
  for(int i=0;i<out.length;i++){double sum=0;for(int k=-15;k<=15;k++){int j=Math.max(0,Math.min(src.length-1,i*3+k));sum+=src[j]*filter[k+15];}out[i]=(float)(sum/(32768*norm));}
  return out;
 }
}
