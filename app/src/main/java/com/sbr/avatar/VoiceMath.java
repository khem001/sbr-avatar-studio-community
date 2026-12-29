package com.sbr.avatar;
final class VoiceMath {
 static boolean memoryAllowed(long available,long threshold,boolean low,long modelBytes){
  // Conservative starting heuristic: model file sizes twice plus a 256 MiB
  // reserve above the OS low-memory threshold; actual native usage varies.
  if(low||available<0||threshold<0||modelBytes<0||modelBytes>1536L*1024*1024)return false;
  return available>=threshold&&available-threshold>=256L*1024*1024+2*modelBytes;
 }
 // Queue age is measured from completion of microphone capture, not end-to-end latency.
 static boolean liveInputFresh(long age){return age>=0&&age<=1500;}
 static boolean liveOutputFresh(long age){return age>=0&&age<=2500;}
 static final int LIVE_MAX_LEAD_FRAMES=9600;
 static long livePendingMillis(long frames){return frames<0?-1:(frames/48)+(frames%48==0?0:1);}
 static boolean liveOutputFresh(long age,long pendingFrames){
  long pending=livePendingMillis(pendingFrames);
  return liveOutputFresh(age)&&(pending<0||pending<=2500-age);
 }
 static int liveWriteAllowance(long pendingFrames,int requested){
  if(requested<0)throw new IllegalArgumentException("PCM request");
  return pendingFrames<0?requested:(int)Math.min(requested,Math.max(0,LIVE_MAX_LEAD_FRAMES-pendingFrames));
 }
 static long unwrapPlaybackHead(long previous,long raw){long base=previous&~0xffffffffL,old=previous&0xffffffffL;return base+raw+(old>0xf0000000L&&raw<0x10000000L?0x100000000L:0);}
 static long livePendingFrames(long written,long previousHead,long raw){
  if(written<0||previousHead<0||raw<0||raw>0xffffffffL)return -1;
  long head=unwrapPlaybackHead(previousHead,raw);
  return head>=previousHead&&head<=written?written-head:-1;
 }
 static int liveChunkMillis(int ms){return ms==200||ms==300||ms==500?ms:1000;}
 static int liveChunkIndex(int ms){switch(liveChunkMillis(ms)){case 500:return 1;case 300:return 2;case 200:return 3;default:return 0;}}
 static int liveChunkAt(int index){return index==1?500:index==2?300:index==3?200:1000;}
 static boolean liveCoreFrames(int n){return n==9600||n==14400||n==24000||n==48000;}
 static int liveMinSamples(){return 3200+640;}
 static long percentile(long[] measurements,int percent){
  if(measurements.length==0||percent<1||percent>100)throw new IllegalArgumentException("Timing samples");
  long[] sorted=measurements.clone();java.util.Arrays.sort(sorted);
  return sorted[(int)(((long)percent*sorted.length+99)/100)-1];
 }
 // Repeat the consented recording only for the local compute benchmark.
 // Retain preceding samples when the sample wraps; never read out of range.
 static float[] benchmarkWindow(float[] speech,int length,long offset){
  if(speech.length==0||length<1||offset<0)throw new IllegalArgumentException("Benchmark window");
  float[] out=new float[length+640];
  for(int k=0;k<out.length;k++){
   long at=offset+k-640;
   if(at>=0)out[k]=speech[(int)(at%speech.length)];
  }
  return out;
 }
 static final String SHORT_CONTEXT="liveVoiceShortContext", ECHO_CANCEL="liveVoiceEchoCancel", NOISE_SUPPRESS="liveVoiceNoiseSuppress";
 static int voicePadSamples(boolean live,boolean shortContext){return live&&shortContext?1600:4000;}
 static final String SWIFT_PITCH="liveVoiceSwiftPitch", INT8_CONTENT="liveVoiceInt8Content";
 // SwiftF0 v0.3.0 timestamps start at zero, hop 256 at 16 kHz.
 // Preserve unvoiced spans; interpolate only across adjacent voiced frames.
 static float[] swiftPitch(float[] waveform,double[] hz,float[] confidence){
  SwiftFrames frames=new SwiftFrames();
  frames.prepare(waveform.length);
  return swiftPitch(waveform,hz,confidence,frames);
 }
 // The serial SwiftF0 analysis owner may reuse these arrays. Neither the
 // raw pitch nor the mapped F0 escapes to the independently owned audio.
 static final class SwiftFrames{
  double[] hz;
  float[] confidence,voiced,out;
  void prepare(int samples){
   int n=samples/256,m=samples/160;
   if(n<1)throw new IllegalArgumentException("SwiftF0 frame count");
   if(hz==null||hz.length!=n){hz=new double[n];confidence=new float[n];voiced=new float[n];}
   if(out==null||out.length!=m)out=new float[m];
  }
 }
 static float[] swiftPitch(float[] waveform,double[] hz,float[] confidence,SwiftFrames frames){
  int n=waveform.length/256;
  if(n<1||hz.length!=n||confidence.length!=n)throw new IllegalArgumentException("SwiftF0 frame count");
  frames.prepare(waveform.length);
  float[] voiced=frames.voiced;
  java.util.Arrays.fill(voiced,0f);
  for(int j=0;j<n;j++){
   if(!Float.isFinite(confidence[j])||confidence[j]<.5f||!Double.isFinite(hz[j])||hz[j]<46.875||hz[j]>2093.75)continue;
   float peak=0;for(int k=j*256;k<(j+1)*256;k++)peak=Math.max(peak,Math.abs(waveform[k]));
   if(peak>=.001f)voiced[j]=(float)hz[j];
  }
  float[] out=frames.out;
  for(int j=0;j<out.length;j++){
   double pos=j*160.0/256;
   int a=Math.min(n-1,(int)pos),z=Math.min(n-1,a+1);
   double frac=Math.min(1,pos-a);
   if(voiced[a]>0&&voiced[z]>0)out[j]=(float)Math.exp(Math.log(voiced[a])*(1-frac)+Math.log(voiced[z])*frac);
   else out[j]=voiced[frac<.5?a:z];
  }
  return out;
 }
 static int liveInputCapacity(int ms){return 1000/liveChunkMillis(ms);}
 // Single-producer/single-consumer bounded FIFO. Eviction and insertion
 // share the same lock as dequeue: no poll of a second chunk after a
 // consumer already made space. No processing under the queue lock.
 static final class LiveQueue<T>{
  private final int capacity;
  private final java.util.ArrayDeque<T> entries;
  LiveQueue(int capacity){
   if(capacity<1||capacity>5)throw new IllegalArgumentException("Live queue capacity");
   this.capacity=capacity;entries=new java.util.ArrayDeque<>(capacity);
  }
  synchronized boolean offerLatest(T value){
   java.util.Objects.requireNonNull(value);
   boolean dropped=entries.size()==capacity;
   if(dropped)entries.removeFirst();
   entries.addLast(value);notifyAll();return dropped;
  }
  synchronized T poll(long timeout,java.util.concurrent.TimeUnit unit)throws InterruptedException{
   long remaining=unit.toNanos(timeout),start=System.nanoTime();
   while(entries.isEmpty()){
    if(remaining<=0)return null;
    java.util.concurrent.TimeUnit.NANOSECONDS.timedWait(this,remaining);
    remaining=unit.toNanos(timeout)-(System.nanoTime()-start);
   }
   return entries.removeFirst();
  }
  synchronized void clear(){entries.clear();}
 }
 static int outputCropStart(int padSamples,int rate){return resampledFrames(padSamples,rate,16000);}
 static int livePressure(int consecutive,long inferenceMs,long age,boolean dropped){
  return livePressure(consecutive,inferenceMs,age,dropped,1000);
 }
 static int livePressure(int consecutive,long inferenceMs,long age,boolean dropped,int coreMs){
  return inferenceMs>liveChunkMillis(coreMs)||!liveInputFresh(age)||dropped?Math.min(5,consecutive+1):0;
 }
 static final String STOP_ON_PRESSURE="liveVoiceStopOnPressure",STOP_ON_HEAT="liveVoiceStopOnHeat";
 // Pressure policy is independent of stale/invalid PCM validation.
 static final class LivePressureState {
  int consecutive,good;boolean warning;
  boolean observe(long inferenceMs,long age,boolean dropped,int coreMs){
   consecutive=livePressure(consecutive,inferenceMs,age,dropped,coreMs);
   good=consecutive==0?Math.min(3,good+1):0;
   boolean previous=warning;
   if(consecutive>=5)warning=true;else if(good>=3)warning=false;
   return warning!=previous;
  }
  boolean stop(boolean requested){return requested&&consecutive>=5;}
 }
 static boolean stopForHeat(boolean severe,boolean requested){return severe&&requested;}
 static boolean liveMicStalled(long last,long now){return now>=last&&now-last>=3000;}
 static boolean liveMeterDue(long last,long now){return now>=last&&now-last>=20;}
 // Align the existing blocking queue wait with the next meter deadline
 // only while a linked envelope has audio or a nonzero tail to retire.
 static long livePlaybackWait(boolean envelopeActive,long last,long now){
  if(!envelopeActive)return 50;
  if(now<last)return 20;
  return Math.max(1,20-Math.min(20,now-last));
 }
 static int profile(int p){return p>=0&&p<=2?p:1;}
 static int threads(int p,int available){return Math.max(1,Math.min(Math.max(1,available),new int[]{1,3,4}[profile(p)]));}
 static double shiftRatio(int semitones){return Math.pow(2,Math.max(-12,Math.min(12,semitones))/12.0);}
 static float shift(float f,int semitones){return shiftWithRatio(f,shiftRatio(semitones));}
 private static float shiftWithRatio(float f,double ratio){
  if(!Float.isFinite(f)||f<=0)return 0;
  return (float)Math.min(2000,f*ratio);
 }
 private static final double COARSE_LO=Math.log1p(50.0/700),COARSE_HI=Math.log1p(1100.0/700);
 static long coarse(float f){
  if(!Float.isFinite(f)||f<=0)return 1;
  return Math.max(1,Math.min(255,Math.round(1+254*(Math.log1p(f/700.0)-COARSE_LO)/(COARSE_HI-COARSE_LO))));
 }
 static void synthPitch(float[] f0,int semitones,float[] pitchf,long[] pitchc){
  if(pitchf.length!=pitchc.length||pitchf.length>f0.length||pitchf==f0)throw new IllegalArgumentException("Pitch shape");
  double ratio=shiftRatio(semitones);
  for(int j=0;j<pitchf.length;j++){pitchf[j]=shiftWithRatio(f0[j],ratio);pitchc[j]=coarse(pitchf[j]);}
 }
 static int resampledFrames(int frames,int outputRate,int inputRate){
  if(frames<0||outputRate<=0||inputRate<=0)throw new IllegalArgumentException("Audio frame count");
  long n=(long)frames*outputRate/inputRate;
  if(n>Integer.MAX_VALUE)throw new IllegalArgumentException("Audio frame count exceeds limit");
  return (int)n;
 }
 // The session worker is the sole owner; no tensor is alive when a later
 // invocation overwrites its reusable input. Always restore quiet padding.
 static float[] paddedWaveform(float[] reuse,float[] speech,int pad){
  if(pad<0||pad>(Integer.MAX_VALUE-speech.length)/2||reuse==speech)throw new IllegalArgumentException("Waveform padding");
  int size=speech.length+2*pad;
  float[] out=reuse!=null&&reuse.length==size?reuse:new float[size];
  java.util.Arrays.fill(out,0,pad,0f);
  System.arraycopy(speech,0,out,pad,speech.length);
  java.util.Arrays.fill(out,pad+speech.length,size,0f);
  return out;
 }
 static int frames(int audio,int units,int pitches){return Math.min(audio/160,Math.min(units*2,pitches));}
 static float[] upsample(float[] features,int units,int channels,int frames){return upsample(null,features,units,channels,frames);}
 static float[] upsample(float[] reuse,float[] features,int units,int channels,int frames){
  if(units<=0||channels<=0||frames<=0||frames>(long)units*2||features.length!=(long)units*channels||(long)frames*channels>Integer.MAX_VALUE||reuse==features)throw new IllegalArgumentException("Feature shape");
  int length=frames*channels;
  float[] out=reuse!=null&&reuse.length==length?reuse:new float[length];
  for(int t=0;t<frames;t++)System.arraycopy(features,(t/2)*channels,out,t*channels,channels);
  return out;
 }
 // Own the returned float array, independent of the ONNX result lifetime.
 static float[] copyFinite(java.nio.FloatBuffer source,int max,float[] reuse)throws java.io.IOException{
  if(source==null||source.remaining()<1||source.remaining()>max)throw new java.io.IOException("output มีขนาดไม่รองรับ");
  int n=source.remaining();
  float[] out=reuse!=null&&reuse.length==n?reuse:new float[n];
  source.get(out);
  for(float value:out)if(!Float.isFinite(value))throw new java.io.IOException("AI output มี NaN หรือ Infinity");
  return out;
 }
 // Preserve validation of the whole Synth output, including discarded
 // padding. Allocate only the playback-owned window, never a reusable
 // output array that could be overwritten while another worker plays it.
 static float[] copySynthWindow(java.nio.FloatBuffer source,int max,int cropStart,int expected,int rate,boolean live)throws java.io.IOException{
  if(source==null||source.remaining()<1||source.remaining()>max||cropStart<0||expected<1||rate<=0)throw new java.io.IOException("output มีขนาดไม่รองรับ");
  int base=source.position(),total=source.remaining(),start=Math.min(total,cropStart),length=Math.min(total-start,expected);
  // Scan exactly the original output, not only the audible portion.
  for(int i=base;i<source.limit();i++)if(!Float.isFinite(source.get(i)))throw new java.io.IOException("AI output มี NaN หรือ Infinity");
  if(length<(live?Math.min(expected,rate/5):rate/4))throw new java.io.IOException("เสียงผลลัพธ์สั้นผิดปกติ");
  if(length<expected-rate/10)throw new java.io.IOException("ผลลัพธ์เสียงสั้นเกิน 100 ms");
  float[] out=new float[length];
  java.nio.FloatBuffer window=source.duplicate();window.position(base+start);window.get(out);
  return out;
 }
 // The platform counts underruns even before the first converted audio.
 // Record the speech-period delta, keeping recovery pending until the
 // next actual render. A counter reset must not subtract past failures.
 static final class LiveUnderruns{
  private int previous=-1,total;private boolean recovery;
  int sample(int raw,boolean speechStarted){
   if(raw<0)return total;
   if(speechStarted&&previous>=0){
    if(raw>previous){total=(int)Math.min(Integer.MAX_VALUE,(long)total+raw-previous);recovery=true;}
    else if(raw<previous)recovery=true;
   }
   previous=raw;return total;
  }
  boolean takeRecovery(){boolean result=recovery;recovery=false;return result;}
 }
 static short pcm(float v){if(!Float.isFinite(v))return 0;return (short)Math.round(Math.max(-1,Math.min(1,v))*32767);}
}
