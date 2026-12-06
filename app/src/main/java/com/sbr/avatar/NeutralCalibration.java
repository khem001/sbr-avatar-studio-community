package com.sbr.avatar;
import java.util.Arrays;
/** Consecutive stable neutral samples only; no face image storage. */
final class NeutralCalibration {
 private static final long WINDOW=1200,MAX_GAP=350;
 private static final float[] RANGE={6,5,5,.07f,.035f};
 private final float[] min=new float[5],max=new float[5],sum=new float[5],value=new float[5];
 private int count;private long start,last;
 void reset(){count=0;start=last=0;Arrays.fill(sum,0);}
 boolean sample(long now,boolean found,float[] q,float gap){
  if(!found||q==null||q.length<6||!Float.isFinite(gap)||gap<0||gap>.16f||!Float.isFinite(q[5])||q[5]<0||q[5]>.25f){reset();return false;}
  for(int i=0;i<3;i++){if(!Float.isFinite(q[i])){reset();return false;}value[i]=q[i];}
  value[3]=q[5];value[4]=gap;
  if(count>0){
   boolean stable=now>last&&now-last<=MAX_GAP;
   for(int i=0;i<5;i++)if(Math.max(max[i],value[i])-Math.min(min[i],value[i])>RANGE[i])stable=false;
   if(!stable)reset();
  }
  if(count==0){start=now;System.arraycopy(value,0,min,0,5);System.arraycopy(value,0,max,0,5);}
  for(int i=0;i<5;i++){sum[i]+=value[i];min[i]=Math.min(min[i],value[i]);max[i]=Math.max(max[i],value[i]);}
  count++;last=now;return now-start>=WINDOW&&count>=5;
 }
 void copyMean(float[] out){if(count==0||out.length<5)throw new IllegalStateException("no calibration");for(int i=0;i<5;i++)out[i]=sum[i]/count;}
}
