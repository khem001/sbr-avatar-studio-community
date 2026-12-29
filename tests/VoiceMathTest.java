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
  check(VoiceMath.resampledFrames(80000,48000,16000)==240000);
  check(VoiceMath.resampledFrames(64000,48000,16000)==192000);
  check(VoiceMath.resampledFrames(79999,40000,16000)==199997);
  check(VoiceMath.resampledFrames(16640,48000,16000)==49920);
  try{VoiceMath.resampledFrames(Integer.MAX_VALUE,48000,16000);throw new AssertionError("output count overflow");}catch(IllegalArgumentException expected){}
  float[] a=VoiceMath.upsample(new float[]{1,2,3,4},2,2,3);
  check(a.length==6&&a[0]==1&&a[2]==1&&a[4]==3);
  java.util.Arrays.fill(a,99);
  check(VoiceMath.upsample(a,new float[]{5,6,7,8},2,2,3)==a);
  check(java.util.Arrays.equals(a,new float[]{5,6,5,6,7,8}));
  check(VoiceMath.upsample(a,new float[]{5,6,7,8},2,2,4).length==8);
  try{VoiceMath.upsample(a,a,3,2,3);throw new AssertionError("feature alias");}catch(IllegalArgumentException expected){}
  try{
   java.util.concurrent.TimeUnit ms=java.util.concurrent.TimeUnit.MILLISECONDS;
   VoiceMath.LiveQueue<Integer> q=new VoiceMath.LiveQueue<>(2);
   check(!q.offerLatest(1)&&!q.offerLatest(2));
   check(q.poll(0,ms)==1&&!q.offerLatest(3));
   check(q.poll(0,ms)==2&&q.poll(0,ms)==3&&q.poll(0,ms)==null);
   check(!q.offerLatest(4)&&!q.offerLatest(5)&&q.offerLatest(6));
   check(q.poll(0,ms)==5&&q.poll(0,ms)==6);
   VoiceMath.LiveQueue<Integer> output=new VoiceMath.LiveQueue<>(1);
   check(!output.offerLatest(7)&&output.offerLatest(8)&&output.poll(0,ms)==8);
   java.util.concurrent.FutureTask<Integer> read=new java.util.concurrent.FutureTask<>(()->output.poll(1000,ms));
   Thread t=new Thread(read);t.start();
   check(!output.offerLatest(9)&&read.get(2,java.util.concurrent.TimeUnit.SECONDS)==9);t.join();
   check(!output.offerLatest(10));output.clear();check(output.poll(1,ms)==null);
   // Under concurrent consumption, every submitted item is either
   // consumed once or accounted for as a full-queue eviction.
   VoiceMath.LiveQueue<Integer> stress=new VoiceMath.LiveQueue<>(5);
   java.util.concurrent.atomic.AtomicInteger consumed=new java.util.concurrent.atomic.AtomicInteger();
   java.util.concurrent.FutureTask<Void> reader=new java.util.concurrent.FutureTask<>(()->{int last=-1;while(true){Integer v=stress.poll(2000,ms);if(v==null)throw new AssertionError("queue timeout");if(v==10000)break;if(v<=last)throw new AssertionError("queue order");last=v;consumed.incrementAndGet();}return null;});
   Thread worker=new Thread(reader);worker.start();int evicted=0;
   for(int i=0;i<=10000;i++)if(stress.offerLatest(i))evicted++;
   reader.get(3,java.util.concurrent.TimeUnit.SECONDS);worker.join();check(consumed.get()+evicted==10000);
  }catch(Exception e){throw new AssertionError("Live queue",e);}
  check(VoiceMath.pcm(Float.NaN)==0&&VoiceMath.pcm(2)==32767);
  check(VoiceMath.liveInputFresh(1500)&&!VoiceMath.liveInputFresh(1501)&&!VoiceMath.liveInputFresh(-1));
  check(VoiceMath.liveOutputFresh(2500)&&!VoiceMath.liveOutputFresh(2501));
   check(VoiceMath.livePendingMillis(0)==0&&VoiceMath.livePendingMillis(1)==1&&VoiceMath.livePendingMillis(4800)==100&&VoiceMath.livePendingMillis(-1)==-1);
   check(VoiceMath.liveOutputFresh(2400,4800)&&!VoiceMath.liveOutputFresh(2400,4801)&&VoiceMath.liveOutputFresh(2400,-1));
   check(VoiceMath.liveWriteAllowance(0,960)==960&&VoiceMath.liveWriteAllowance(9300,960)==300&&VoiceMath.liveWriteAllowance(9600,960)==0&&VoiceMath.liveWriteAllowance(-1,960)==960);
   check(VoiceMath.livePendingFrames(10000,5000,6000)==4000&&VoiceMath.livePendingFrames(10000,5000,4999)==-1&&VoiceMath.livePendingFrames(10000,5000,10001)==-1);
   check(VoiceMath.livePendingFrames(0x100000100L,0xfffffff0L,0x20L)==224);
  check(VoiceMath.livePressure(0,1001,1001,false)==1&&VoiceMath.livePressure(4,500,1600,false)==5);
  check(VoiceMath.livePressure(4,900,900,true)==5&&VoiceMath.livePressure(4,900,900,false)==0);
  check(VoiceMath.liveChunkMillis(500)==500&&VoiceMath.liveChunkMillis(1000)==1000&&VoiceMath.liveChunkMillis(250)==1000);
  check(VoiceMath.voicePadSamples(false,true)==4000&&VoiceMath.voicePadSamples(true,false)==4000&&VoiceMath.voicePadSamples(true,true)==1600);
  check(VoiceMath.liveInputCapacity(500)==2&&VoiceMath.liveInputCapacity(1000)==1&&VoiceMath.liveInputCapacity(250)==1);
  check(VoiceMath.liveInputCapacity(200)==5&&VoiceMath.liveInputCapacity(300)==3);
  for(int ms:new int[]{200,300,500,1000}){
   check(VoiceMath.liveChunkMillis(ms)==ms&&VoiceMath.liveChunkAt(VoiceMath.liveChunkIndex(ms))==ms);
   check(VoiceMath.liveCoreFrames(ms*48));
   check(VoiceMath.livePressure(0,ms+1,ms+1,false,ms)==1&&VoiceMath.livePressure(4,ms-1,ms-1,false,ms)==0);
  }
  check(!VoiceMath.liveCoreFrames(4800)&&VoiceMath.liveMinSamples()==3840);
  long[] times={90,20,70,40,30,10,60,50,80,100};
  check(VoiceMath.percentile(times,50)==50&&VoiceMath.percentile(times,95)==100&&times[0]==90);
  float[] sample={1,2,3,4};
  float[] first=VoiceMath.benchmarkWindow(sample,4,0);
  check(first.length==644&&first[639]==0&&first[640]==1&&first[643]==4);
  float[] wrapped=VoiceMath.benchmarkWindow(sample,4,644);
  check(wrapped[0]==1&&wrapped[639]==4&&wrapped[640]==1&&wrapped[643]==4);
  float[] wave=new float[1024];java.util.Arrays.fill(wave,.1f);
  float[] pitch=VoiceMath.swiftPitch(wave,new double[]{100,200,300,400},new float[]{1,1,0,1});
  check(pitch.length==6&&Math.abs(pitch[0]-100)<.01&&pitch[1]>100&&pitch[1]<200&&pitch[3]==0&&pitch[5]==400);
  java.util.Arrays.fill(wave,0);for(float p:VoiceMath.swiftPitch(wave,new double[]{100,200,300,400},new float[]{1,1,1,1}))check(p==0);
  try{VoiceMath.swiftPitch(wave,new double[]{100},new float[]{1});throw new AssertionError("bad pitch frame count");}catch(IllegalArgumentException expected){}

  // Exercise serial reuse, invalid/quiet transitions and changed shapes
  // against the independent original interpolation equations.
  VoiceMath.SwiftFrames workspace=new VoiceMath.SwiftFrames();
  java.util.Random rng=new java.util.Random(8872);
  for(int samples:new int[]{7040,7040,8640,8640,11840,11840,19840,19840,7040}){
   workspace.prepare(samples);
   double[] hz=workspace.hz;float[] confidence=workspace.confidence,voiced=workspace.voiced,out=workspace.out;
   float[] audio=new float[samples];
   for(int pass=0;pass<4;pass++){
    for(int k=0;k<audio.length;k++)audio[k]=pass==1?0:(rng.nextFloat()-.5f)*.2f;
    for(int j=0;j<hz.length;j++){hz[j]=j%7==0?Double.NaN:46+rng.nextDouble()*2100;confidence[j]=j%9==0?Float.NaN:rng.nextFloat();}
    float[] original=new float[hz.length],expected=new float[samples/160];
    for(int j=0;j<hz.length;j++){
     if(!Float.isFinite(confidence[j])||confidence[j]<.5f||!Double.isFinite(hz[j])||hz[j]<46.875||hz[j]>2093.75)continue;
     float peak=0;for(int k=j*256;k<(j+1)*256;k++)peak=Math.max(peak,Math.abs(audio[k]));
     if(peak>=.001f)original[j]=(float)hz[j];
    }
    for(int j=0;j<expected.length;j++){
     double pos=j*160.0/256;int a0=Math.min(hz.length-1,(int)pos),z=Math.min(hz.length-1,a0+1);double frac=Math.min(1,pos-a0);
     expected[j]=original[a0]>0&&original[z]>0?(float)Math.exp(Math.log(original[a0])*(1-frac)+Math.log(original[z])*frac):original[frac<.5?a0:z];
    }
    check(VoiceMath.swiftPitch(audio,hz,confidence,workspace)==out);
    check(workspace.hz==hz&&workspace.confidence==confidence&&workspace.voiced==voiced&&java.util.Arrays.equals(expected,out));
    check(java.util.Arrays.equals(expected,VoiceMath.swiftPitch(audio,hz,confidence)));
   }
  }
  float[] rawPitch={0,-1,Float.NaN,Float.POSITIVE_INFINITY,Float.MIN_VALUE,46.875f,50,123.456f,1100,2000,Float.MAX_VALUE};
  float[] shifted=new float[rawPitch.length];long[] coarse=new long[rawPitch.length];
  for(int semitones=-14;semitones<=14;semitones++){
   VoiceMath.synthPitch(rawPitch,semitones,shifted,coarse);
   for(int j=0;j<rawPitch.length;j++){
    float f=rawPitch[j],expected=!Float.isFinite(f)||f<=0?0:(float)Math.min(2000,f*Math.pow(2,Math.max(-12,Math.min(12,semitones))/12.0));
    double lo=Math.log1p(50.0/700),hi=Math.log1p(1100.0/700);
    long expectedCoarse=expected<=0?1:Math.max(1,Math.min(255,Math.round(1+254*(Math.log1p(expected/700.0)-lo)/(hi-lo))));
    check(Float.floatToIntBits(expected)==Float.floatToIntBits(shifted[j])&&expectedCoarse==coarse[j]);
   }
  }
  for(int rate:new int[]{32000,40000,48000}){
   check(VoiceMath.outputCropStart(1600,rate)==rate/10);
   check(VoiceMath.outputCropStart(4000,rate)==rate/4);
  }
  check(VoiceMath.livePressure(0,501,501,false,500)==1&&VoiceMath.livePressure(4,499,499,false,500)==0);
  check(VoiceMath.livePressure(4,900,900,false,1000)==0);
  check(VoiceMath.liveMeterDue(100,120)&&!VoiceMath.liveMeterDue(100,119)&&!VoiceMath.liveMeterDue(100,99));
  check(VoiceMath.livePlaybackWait(false,100,110)==50);
  check(VoiceMath.livePlaybackWait(true,100,100)==20&&VoiceMath.livePlaybackWait(true,100,119)==1);
  check(VoiceMath.livePlaybackWait(true,100,120)==1&&VoiceMath.livePlaybackWait(true,100,99)==20);
  for(int elapsed=0;elapsed<20;elapsed++)check(elapsed+VoiceMath.livePlaybackWait(true,100,100+elapsed)==20);
  check(!VoiceMath.liveMicStalled(0,2999)&&VoiceMath.liveMicStalled(0,3000)&&!VoiceMath.liveMicStalled(90000000,90000001));
  VoiceMath.LivePressureState pressure=new VoiceMath.LivePressureState();
  for(int n=0;n<4;n++){check(!pressure.observe(1100,1100,false,1000));check(!pressure.stop(true));}
  check(pressure.observe(1100,1100,false,1000)&&pressure.warning);
  check(pressure.stop(true)&&!pressure.stop(false));
  for(int n=0;n<20;n++)check(!pressure.observe(1200,1600,true,1000)&&pressure.warning&&!pressure.stop(false));
  check(!pressure.observe(500,500,false,1000)&&pressure.warning);
  check(!pressure.observe(500,500,false,1000)&&pressure.warning);
  check(pressure.observe(500,500,false,1000)&&!pressure.warning&&!pressure.stop(true));
  check(VoiceMath.stopForHeat(true,true)&&!VoiceMath.stopForHeat(true,false)&&!VoiceMath.stopForHeat(false,true));
  float[] padded=VoiceMath.paddedWaveform(null,new float[]{1,2,3},2);
  check(java.util.Arrays.equals(padded,new float[]{0,0,1,2,3,0,0}));
  java.util.Arrays.fill(padded,99);
  check(VoiceMath.paddedWaveform(padded,new float[]{4,5,6},2)==padded);
  check(java.util.Arrays.equals(padded,new float[]{0,0,4,5,6,0,0}));
  check(VoiceMath.paddedWaveform(padded,new float[]{1},2).length==5);
  try{
   float[] reusable={9,9,9};
   java.nio.FloatBuffer slice=java.nio.FloatBuffer.wrap(new float[]{99,1,2,3,99});slice.position(1);slice.limit(4);
   check(VoiceMath.copyFinite(slice,3,reusable)==reusable&&java.util.Arrays.equals(reusable,new float[]{1,2,3}));
   check(java.util.Arrays.equals(VoiceMath.copyFinite(java.nio.FloatBuffer.wrap(new float[]{7,8}),3,reusable),new float[]{7,8}));
   for(float invalid:new float[]{Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY}){
    try{VoiceMath.copyFinite(java.nio.FloatBuffer.wrap(new float[]{1,invalid,3}),3,reusable);throw new AssertionError("invalid tensor");}catch(java.io.IOException expected){}
   }
   check(VoiceMath.copyFinite(java.nio.FloatBuffer.wrap(new float[]{4,5,6}),3,reusable)==reusable&&java.util.Arrays.equals(reusable,new float[]{4,5,6}));
   try{VoiceMath.copyFinite(java.nio.FloatBuffer.wrap(new float[]{1,2}),1,reusable);throw new AssertionError("tensor budget");}catch(java.io.IOException expected){}
   try{VoiceMath.copyFinite(java.nio.FloatBuffer.allocate(0),3,reusable);throw new AssertionError("empty tensor");}catch(java.io.IOException expected){}
  }catch(java.io.IOException e){throw new AssertionError(e);}
  // Compare the single-window copy with the original full-copy/crop
  // semantics at every supported rate and live core size.
  try{
   for(int rate:new int[]{32000,40000,48000})for(int core:new int[]{200,300,500,1000}){
    int prefix=rate/10,expected=rate*(core+40)/1000;
    float[] all=new float[prefix+expected+prefix+2];
    for(int i=0;i<all.length;i++)all[i]=(i%211-105)/105f;
    java.nio.FloatBuffer input=java.nio.FloatBuffer.wrap(all);input.position(1);input.limit(all.length-1);
    float[] copied=VoiceMath.copySynthWindow(input,384000,prefix,expected,rate,true);
    check(java.util.Arrays.equals(copied,java.util.Arrays.copyOfRange(all,1+prefix,1+prefix+expected)));
    check(input.position()==1&&input.limit()==all.length-1);
    float[] other=VoiceMath.copySynthWindow(input,384000,prefix,expected,rate,true);check(copied!=other);
    all[1]=Float.NaN;
    try{VoiceMath.copySynthWindow(input,384000,prefix,expected,rate,true);throw new AssertionError("invalid discarded padding");}catch(java.io.IOException ok){}
    all[1]=0;all[all.length-2]=Float.POSITIVE_INFINITY;
    try{VoiceMath.copySynthWindow(input,384000,prefix,expected,rate,true);throw new AssertionError("invalid trailing padding");}catch(java.io.IOException ok){}
   }
   float[] truncated=new float[48000];
   check(VoiceMath.copySynthWindow(java.nio.FloatBuffer.wrap(truncated),384000,4800,48000,48000,true).length==43200);
   try{VoiceMath.copySynthWindow(java.nio.FloatBuffer.wrap(truncated),384000,4801,48000,48000,true);throw new AssertionError("short output accepted");}catch(java.io.IOException ok){}
   try{VoiceMath.copySynthWindow(java.nio.FloatBuffer.wrap(truncated),47999,0,48000,48000,true);throw new AssertionError("oversize output");}catch(java.io.IOException ok){}
  }catch(java.io.IOException e){throw new AssertionError(e);}
  VoiceMath.LiveUnderruns underrun=new VoiceMath.LiveUnderruns();
  check(underrun.sample(3,false)==0&&underrun.sample(8,false)==0&&!underrun.takeRecovery());
  check(underrun.sample(10,true)==2&&underrun.sample(11,true)==3&&underrun.takeRecovery()&&!underrun.takeRecovery());
  check(underrun.sample(11,true)==3&&!underrun.takeRecovery());
  check(underrun.sample(0,true)==3&&underrun.takeRecovery());
  check(underrun.sample(1,true)==4&&underrun.takeRecovery());
  check(underrun.sample(-1,true)==4&&!underrun.takeRecovery());
  System.out.println("Voice math tests passed");
 }
}
