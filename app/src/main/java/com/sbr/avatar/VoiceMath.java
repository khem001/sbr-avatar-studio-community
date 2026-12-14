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
 static int liveChunkMillis(int ms){return ms==500?500:1000;}
 static int livePressure(int consecutive,long inferenceMs,long age,boolean dropped){
  return livePressure(consecutive,inferenceMs,age,dropped,1000);
 }
 static int livePressure(int consecutive,long inferenceMs,long age,boolean dropped,int coreMs){
  return inferenceMs>liveChunkMillis(coreMs)||!liveInputFresh(age)||dropped?Math.min(5,consecutive+1):0;
 }
 static boolean liveMicStalled(long last,long now){return now>=last&&now-last>=3000;}
 static boolean liveMeterDue(long last,long now){return now>=last&&now-last>=20;}
 static int profile(int p){return p>=0&&p<=2?p:1;}
 static int threads(int p,int available){return Math.max(1,Math.min(Math.max(1,available),new int[]{1,3,4}[profile(p)]));}
 static float shift(float f,int semitones){
  if(!Float.isFinite(f)||f<=0)return 0;
  return (float)Math.min(2000,f*Math.pow(2,Math.max(-12,Math.min(12,semitones))/12.0));
 }
 static long coarse(float f){
  if(!Float.isFinite(f)||f<=0)return 1;
  double lo=Math.log1p(50.0/700),hi=Math.log1p(1100.0/700);
  return Math.max(1,Math.min(255,Math.round(1+254*(Math.log1p(f/700.0)-lo)/(hi-lo))));
 }
 static int resampledFrames(int frames,int outputRate,int inputRate){
  if(frames<0||outputRate<=0||inputRate<=0)throw new IllegalArgumentException("Audio frame count");
  long n=(long)frames*outputRate/inputRate;
  if(n>Integer.MAX_VALUE)throw new IllegalArgumentException("Audio frame count exceeds limit");
  return (int)n;
 }
 static int frames(int audio,int units,int pitches){return Math.min(audio/160,Math.min(units*2,pitches));}
 static float[] upsample(float[] features,int units,int channels,int frames){
  if(units<=0||channels<=0||frames<=0||frames>units*2||features.length!=units*channels)throw new IllegalArgumentException("Feature shape");
  float[] out=new float[frames*channels];
  for(int t=0;t<frames;t++)System.arraycopy(features,(t/2)*channels,out,t*channels,channels);
  return out;
 }
 static short pcm(float v){if(!Float.isFinite(v))return 0;return (short)Math.round(Math.max(-1,Math.min(1,v))*32767);}
}
