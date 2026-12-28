package com.sbr.avatar;
public class StreamVoiceMathTest{
 static float sample(int i,int c,int n){return ((i%127-63)/64f+(c/StreamVoiceMath.CORE)*.01f)*StreamVoiceMath.weight(i,c,n);}
 static void check(boolean x){if(!x)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  for(int n:new int[]{40000,StreamVoiceMath.CORE,StreamVoiceMath.CORE*2+200,StreamVoiceMath.CORE*3}){
   for(int i=0;i<n;i+=137){float w=0;for(int c=0;c<n;c+=StreamVoiceMath.CORE){int a=StreamVoiceMath.start(c),b=StreamVoiceMath.end(c,n);if(i>=a&&i<b)w+=StreamVoiceMath.weight(i,c,n);}check(Math.abs(w-1)<.001);}
  }
  short[] p=new short[480];java.util.Arrays.fill(p,(short)16384);float[] f=StreamVoiceMath.downsample(p);check(f.length==160&&Math.abs(f[80]-.5)<.001);
  check(StreamVoiceMath.interpolate(new float[]{0,1},.5)==.5f);
  check(StreamVoiceMath.interpolate(new float[]{1},2)==0);
  // Compare the new bounded mixer with the original whole-clip sum.
  for(int n:new int[]{24000,StreamVoiceMath.CORE-1,StreamVoiceMath.CORE,StreamVoiceMath.CORE+1,StreamVoiceMath.CORE+StreamVoiceMath.FADE-1,StreamVoiceMath.CORE*2+200,StreamVoiceMath.CORE*3,StreamVoiceMath.RATE*30}){
   float[] expected=new float[n];StreamVoiceMath.Mixer mixer=new StreamVoiceMath.Mixer();int[] position={0};
   for(int c=0;c<n;c+=StreamVoiceMath.CORE){
    int lo=StreamVoiceMath.start(c),hi=StreamVoiceMath.end(c,n);
    for(int i=lo;i<hi;i++)expected[i]+=sample(i,c,n);
   }
   for(int c=0;c<n;c+=StreamVoiceMath.CORE){
    int lo=StreamVoiceMath.start(c),hi=StreamVoiceMath.end(c,n);float[] chunk=new float[hi-lo];
    for(int i=lo;i<hi;i++)chunk[i-lo]+=sample(i,c,n);
    mixer.append(c,n,chunk,v->{check(position[0]<n);check(Float.floatToIntBits(v)==Float.floatToIntBits(expected[position[0]++]));});
   }
   check(position[0]==n&&mixer.written()==n);
  }
  check(StreamVoiceMath.MAX_SECONDS>12*3600);
  for(int seconds:new int[]{30,60,120,301}){
   long bytes=2L*StreamVoiceMath.RATE*seconds;
   check(StreamVoiceMath.validPcm(bytes)&&!StreamVoiceMath.validPcm(bytes-1));
   int total=StreamVoiceMath.RATE*seconds;
   StreamVoiceMath.Mixer mixer=new StreamVoiceMath.Mixer();int[] count={0};
   for(int c=0;c<total;c+=StreamVoiceMath.CORE){
    int lo=StreamVoiceMath.start(c),hi=StreamVoiceMath.end(c,total);float[] chunk=new float[hi-lo];
    for(int i=lo;i<hi;i++)chunk[i-lo]=StreamVoiceMath.weight(i,c,total);
    mixer.append(c,total,chunk,v->{check(Math.abs(v-1)<.001);count[0]++;});
   }
   check(count[0]==total&&mixer.written()==total);
   check(StreamVoiceMath.remainingBytes(10000000,1000000,bytes,true,true)>StreamVoiceMath.remainingBytes(10000000,1000000,bytes,true,false));
  }
  check(StreamVoiceMath.validPcm(48000)&&!StreamVoiceMath.validPcm(47998));
  long max=2L*StreamVoiceMath.RATE*(StreamVoiceMath.MAX_SECONDS+1);check(StreamVoiceMath.validPcm(max)&&!StreamVoiceMath.validPcm(max+2));
  check(StreamVoiceMath.durationSupported(301000001L)&&!StreamVoiceMath.durationSupported((StreamVoiceMath.MAX_SECONDS+2L)*1000000));
  long reserve=StreamVoiceMath.remainingBytes(10000000,100000000,3000000,true,true);
  check(StreamVoiceMath.canContinue(reserve,10000000,100000000,3000000,true,true)&&!StreamVoiceMath.canContinue(reserve-1,10000000,100000000,3000000,true,true));
  check(StreamVoiceMath.finalizationBytes(100000000,3000000,true)<reserve);
  check(StreamVoiceMath.remainingBytes(10000000,Long.MAX_VALUE,3000000,true,true)==Long.MAX_VALUE);
  for(int rate:new int[]{16000,32000,40000,48000}){
   for(int frame:new int[]{0,44100,44740,44741,48000,StreamVoiceMath.CORE,StreamVoiceMath.CORE+StreamVoiceMath.CONTEXT}){
    double expected=(long)frame*rate/(double)StreamVoiceMath.RATE;
    check(StreamVoiceMath.samplePosition(frame,rate,StreamVoiceMath.RATE)==expected);
   }
   int end=StreamVoiceMath.CORE+StreamVoiceMath.CONTEXT;
   int count=(int)((long)end*rate/StreamVoiceMath.RATE);
   StreamVoiceMath.requireCoverage(new float[count],rate,12000,end);
   try{StreamVoiceMath.requireCoverage(new float[count-1],rate,12000,end);throw new AssertionError("truncated long chunk");}catch(java.io.IOException expected){}
  }
  check(StreamVoiceMath.samplePosition(48000,48000,48000)==48000);
  check(StreamVoiceMath.samplePosition(144000,48000,48000)==144000);
  StreamVoiceMath.requireCoverage(new float[48000],48000,0,48000);
  StreamVoiceMath.requireCoverage(new float[16000],16000,1200,48000);
  try{StreamVoiceMath.requireCoverage(new float[47999],48000,0,48000);throw new AssertionError("short audio");}catch(java.io.IOException expected){}
  float[] invalid=new float[480];invalid[100]=Float.NaN;
  try{StreamVoiceMath.requireCoverage(invalid,48000,0,480);throw new AssertionError("nonfinite audio");}catch(java.io.IOException expected){}
  // Full and shortened overlap, sequence gaps, invalid core and nonfinite output.
  for(int rate:new int[]{32000,40000,48000}){
   int frames=(int)((long)(48000+1920)*rate/48000);
   float[] full=new float[frames];java.util.Arrays.fill(full,.25f);
   float[] next=new float[frames];java.util.Arrays.fill(next,.5f);
   short[] pcm=new short[48000];StreamVoiceMath.LiveMixer live=new StreamVoiceMath.LiveMixer();
   check(live.render(0,full,rate,pcm)==46080&&pcm[0]==0);
   check(live.contiguous(1)&&live.render(1,next,rate,pcm)==48000);
   check(pcm[0]==VoiceMath.pcm(.25f)&&pcm[1919]==VoiceMath.pcm(.5f));
   float[] shortTail=java.util.Arrays.copyOf(full,rate+rate/100);
   check(live.render(2,shortTail,rate,pcm)==48000);
   check(live.render(3,next,rate,pcm)==48000);
   check(pcm[0]==VoiceMath.pcm(.25f)&&pcm[479]==VoiceMath.pcm(.5f)&&pcm[1000]==VoiceMath.pcm(.5f));
   check(!live.contiguous(5)&&live.render(5,next,rate,pcm)==46080&&pcm[0]==0);
   try{live.render(6,new float[rate-1],rate,pcm);throw new AssertionError("missing live core");}catch(java.io.IOException expected){}
   check(live.contiguous(6));
   float[] bad=full.clone();bad[rate/2]=Float.NaN;
   try{live.render(6,bad,rate,pcm);throw new AssertionError("nonfinite live audio");}catch(java.io.IOException expected){}
   check(live.render(6,full,rate,pcm)==48000);
   // Consecutive source sequence after platform underrun: use only
   // fresh context, preserve duration and fade-in.
   check(live.render(7,next,rate,pcm,true)==48000);
   check(pcm[0]==0&&pcm[240]==VoiceMath.pcm(.5f)&&pcm[1919]==VoiceMath.pcm(.5f));
   check(live.render(8,full,rate,pcm,false)==48000);
   check(pcm[0]==VoiceMath.pcm(.5f)&&pcm[1919]==VoiceMath.pcm(.25f));
   check(live.render(10,next,rate,pcm,true)==46080&&pcm[0]==0);
  }
  for(int rate:new int[]{32000,40000,48000}){
   int core=24000,frames=(int)((long)(core+1920)*rate/48000);
   float[] full=new float[frames];java.util.Arrays.fill(full,.25f);
   float[] next=full.clone();java.util.Arrays.fill(next,.5f);
   short[] pcm=new short[core];StreamVoiceMath.LiveMixer live=new StreamVoiceMath.LiveMixer(core);
   check(live.render(0,full,rate,pcm)==core-1920);
   check(live.render(1,next,rate,pcm)==core&&pcm[0]==VoiceMath.pcm(.25f)&&pcm[1919]==VoiceMath.pcm(.5f));
   check(live.render(2,full,rate,pcm,true)==core&&pcm[0]==0);
   check(live.render(4,next,rate,pcm)==core-1920);
   check(StreamVoiceMath.liveAvailable(new float[rate/2],rate,core)==core);
   try{live.render(5,new float[rate/2-1],rate,pcm);throw new AssertionError("missing 500ms core");}catch(java.io.IOException expected){}
   check(live.render(5,full,rate,pcm)==core);
  }
  // Short core windows retain the existing overlap and exact timeline.
  for(int core:new int[]{9600,14400})for(int rate:new int[]{32000,40000,48000}){
   int frames=(int)((long)(core+StreamVoiceMath.LIVE_OVERLAP)*rate/48000);
   float[] full=new float[frames];java.util.Arrays.fill(full,.25f);
   short[] pcm=new short[core];StreamVoiceMath.LiveMixer mixer=new StreamVoiceMath.LiveMixer(core);
   check(mixer.render(0,full,rate,pcm)==core-1920);
   check(mixer.render(1,full,rate,pcm)==core);
   check(mixer.render(2,full,rate,pcm,true)==core);
   check(mixer.render(4,full,rate,pcm)==core-1920);
   try{mixer.render(5,new float[(int)((long)core*rate/48000)-1],rate,pcm);throw new AssertionError("short core accepted");}catch(java.io.IOException expected){}
  }
  // A core-only or single-sample tail cannot form a crossfade.
  // Match the emitted boundary, taper only its difference, and keep
  // the exact new context/core from frame 240 onward.
  for(int core:new int[]{9600,14400,24000,48000})for(int rate:new int[]{16000,32000,40000,48000}){
   int sourceCore=(int)((long)core*rate/48000);
   for(int extra:new int[]{0,1}){
    float[] first=new float[sourceCore+extra],next=new float[(int)((long)(core+1920)*rate/48000)];
    java.util.Arrays.fill(first,-.3f);java.util.Arrays.fill(next,.5f);
    int available=StreamVoiceMath.liveAvailable(first,rate,core);
    if(available-core>1)continue; // at lower rates one sample covers multiple 48kHz frames
    short[] pcm=new short[core];
    StreamVoiceMath.LiveMixer mixer=new StreamVoiceMath.LiveMixer(core);
    int count=mixer.render(0,first,rate,pcm);
    short boundary=pcm[count-1];
    check(count==core-1920&&mixer.render(1,next,rate,pcm)==core);
    check(pcm[0]==boundary&&mixer.alignmentFrames()==0);
    for(int k=1;k<240;k++)check(Math.abs(pcm[k]-pcm[k-1])<=112);
    check(pcm[240]==VoiceMath.pcm(.5f)&&pcm[1920]==VoiceMath.pcm(.5f)&&pcm[core-1]==VoiceMath.pcm(.5f));
    check(mixer.render(2,first,rate,pcm)==core);
    check(mixer.render(3,next,rate,pcm,true)==core&&pcm[0]==0&&pcm[240]==VoiceMath.pcm(.5f));
    check(mixer.render(5,first,rate,pcm)==core-1920&&pcm[0]==0);
   }
  }
  // Synthetic shifted harmonic speech-like overlap: find the known lag.
  int overlap=StreamVoiceMath.LIVE_OVERLAP;
  float[] reference=new float[overlap],shifted=new float[overlap];
  for(int k=0;k<overlap;k++){
   reference[k]=(float)(.25*Math.sin(k*.027)+.15*Math.sin(k*.043)+.1*Math.sin(k*.071));
   int t=k-96;
   shifted[k]=(float)(.25*Math.sin(t*.027)+.15*Math.sin(t*.043)+.1*Math.sin(t*.071));
  }
  check(StreamVoiceMath.liveAlignment(reference,overlap,shifted)==96);
  check(StreamVoiceMath.liveAlignment(reference,overlap,reference)==0);
  check(StreamVoiceMath.liveAlignment(new float[overlap],overlap,shifted)==0);
  check(StreamVoiceMath.liveAlignment(reference,480,shifted)==0);
  for(int core:new int[]{24000,48000}){
   StreamVoiceMath.LiveMixer aligned=new StreamVoiceMath.LiveMixer(core);
   float[] a=new float[core+overlap],b=new float[core+overlap];
   System.arraycopy(reference,0,a,core,overlap);
   System.arraycopy(shifted,0,b,0,overlap);
   java.util.Arrays.fill(b,overlap,core,.2f);
   short[] pcm=new short[core];
   check(aligned.render(0,a,48000,pcm)==core-overlap);
   check(aligned.render(1,b,48000,pcm)==core&&aligned.alignmentFrames()==96);
   check(pcm[overlap]==VoiceMath.pcm(.2f)&&pcm[core-1]==VoiceMath.pcm(.2f));
   check(aligned.render(2,b,48000,pcm,true)==core&&aligned.alignmentFrames()==0);
   check(aligned.render(4,b,48000,pcm)==core-overlap&&aligned.alignmentFrames()==0);
  }
  System.out.println("AI stream overlap, resampling, duration, output coverage, live continuity and storage tests passed");
 }
}
