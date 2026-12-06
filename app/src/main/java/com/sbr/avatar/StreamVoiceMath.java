package com.sbr.avatar;
import java.io.IOException;
import java.util.Arrays;
final class StreamVoiceMath {
 static final int RATE=48000, CORE=RATE*3, FADE=RATE/10, CONTEXT=RATE/4, LIMIT=120;
 static int duration(int option){return option==1?60:option==2?120:30;}
 static boolean validPcm(long bytes,int seconds){return (seconds==30||seconds==60||seconds==120)&&bytes>=RATE&&bytes%2==0&&bytes<=2L*RATE*(seconds+1);}
 // Reserve two video files during remux, raw/converted PCM, AAC, and margin.
 static long storageBytes(int bitrate,int seconds,boolean mic,boolean ai){
  if(bitrate<=0||seconds<1||seconds>300||ai&&!mic)throw new IllegalArgumentException("recording settings");
  long video=((long)bitrate*seconds+7)/8;
  long pcm=2L*RATE*(seconds+1),aac=12000L*(seconds+1);
  return 300L*1024*1024+video*(mic?2:1)+(mic?pcm+aac+8L*1024*1024:0)+(ai?pcm:0);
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
 static float interpolate(float[] a,double pos){
  if(pos<0||pos>=a.length)return 0;int i=(int)pos;float f=(float)(pos-i),x=a[i],y=a[Math.min(i+1,a.length-1)];
  return Float.isFinite(x)&&Float.isFinite(y)?x+(y-x)*f:0;
 }
 static float[] downsample(short[] src){
  float[] out=new float[(src.length+2)/3];double[] filter=new double[31];double norm=0;
  for(int k=-15;k<=15;k++){double w=.5+.5*Math.cos(Math.PI*k/16),h=k==0?7.0/24:Math.sin(Math.PI*k*7/24)/(Math.PI*k);filter[k+15]=h*w;norm+=h*w;}
  for(int i=0;i<out.length;i++){double sum=0;for(int k=-15;k<=15;k++){int j=Math.max(0,Math.min(src.length-1,i*3+k));sum+=src[j]*filter[k+15];}out[i]=(float)(sum/(32768*norm));}
  return out;
 }
}
