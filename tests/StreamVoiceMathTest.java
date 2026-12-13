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
  StreamVoiceMath.requireCoverage(new float[48000],48000,0,48000);
  StreamVoiceMath.requireCoverage(new float[16000],16000,1200,48000);
  try{StreamVoiceMath.requireCoverage(new float[47999],48000,0,48000);throw new AssertionError("short audio");}catch(java.io.IOException expected){}
  float[] invalid=new float[480];invalid[100]=Float.NaN;
  try{StreamVoiceMath.requireCoverage(invalid,48000,0,480);throw new AssertionError("nonfinite audio");}catch(java.io.IOException expected){}
  System.out.println("AI stream overlap, resampling, duration, output coverage and storage tests passed");
 }
}
