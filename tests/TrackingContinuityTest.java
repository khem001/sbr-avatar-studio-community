package com.sbr.avatar;
import java.util.Arrays;
public class TrackingContinuityTest {
 static void check(boolean x){if(!x)throw new AssertionError();}
 public static void main(String[] args){
  float[] pose=new float[20],sample=new float[20];sample[0]=-25;sample[2]=12;sample[5]=.7f;sample[13]=8;sample[19]=.8f;
  check(TrackingContinuity.update(pose,sample,true,true));check(pose[0]==0);
  check(!TrackingContinuity.update(pose,sample,true,false));check(Arrays.equals(pose,sample));
  float[] held=pose.clone(),zero=new float[20];
  for(int n=0;n<18000;n++)check(!TrackingContinuity.update(pose,zero,false,TrackingContinuity.hold(true,false)));
  check(Arrays.equals(pose,held));
  sample[0]=20;sample[5]=0;check(!TrackingContinuity.update(pose,sample,false,TrackingContinuity.hold(true,true)));
  check(pose[0]>-25&&pose[0]<20);check(pose[5]>0&&pose[5]<.7f);
  float prior=pose[0];TrackingContinuity.update(pose,zero,false,TrackingContinuity.hold(false,false));check(Math.abs(pose[0])<Math.abs(prior));
  // Same elapsed time and constant target should give the same filtered pose at different tracking rates.
  float[] fast=new float[20],slow=new float[20],normal=new float[20],target=new float[20];
  target[0]=25;target[2]=-15;target[3]=1;target[5]=.9f;target[7]=.6f;target[11]=.8f;target[14]=35;
  for(int n=0;n<6;n++)TrackingContinuity.update(fast,target,false,false,15);
  for(int n=0;n<2;n++)TrackingContinuity.update(normal,target,false,false,45);
  TrackingContinuity.update(slow,target,false,false,90);
  for(int i=0;i<20;i++){check(Math.abs(fast[i]-normal[i])<.0001f);check(Math.abs(slow[i]-normal[i])<.0001f);}
  check(TrackingContinuity.elapsed(100,1000000,true)==45);
  check(TrackingContinuity.elapsed(100,1000000,false)==100);
  check(TrackingContinuity.elapsed(100,101,false)==8);
  check(TrackingContinuity.elapsed(0,100,false)==45);
  float[] resume=new float[20],lastPose=new float[20];lastPose[0]=-25;resume[0]=lastPose[0];
  TrackingContinuity.update(resume,target,false,true,1000000);check(resume[0]==-25);
  TrackingContinuity.update(resume,target,false,false,TrackingContinuity.elapsed(100,1000000,true));
  check(Math.abs(resume[0]+5)<.001f);
  target[0]=Float.NaN;float previous=resume[0];TrackingContinuity.update(resume,target,false,false,45);check(resume[0]==previous);
  float[] closeA=new float[20],closeB=new float[20],closed=new float[20];closeA[5]=closeB[5]=1;
  for(int n=0;n<6;n++)TrackingContinuity.update(closeA,closed,false,false,15);
  TrackingContinuity.update(closeB,closed,false,false,90);
  check(Math.abs(closeA[5]-closeB[5])<.0001f);
  TrackingContinuity.WirePose wire=new TrackingContinuity.WirePose();
  float[] packet=new float[52];packet[0]=.1231f;
  check(wire.changed(packet,false));packet[0]=.1234f;check(!wire.changed(packet,false));
  packet[0]=.124f;check(wire.changed(packet,false));check(!wire.changed(packet,false));
  check(wire.changed(packet,true));check(!wire.changed(packet,true));
  packet[51]=Float.NaN;check(!wire.changed(packet,true));packet[51]=.001f;check(wire.changed(packet,true));
  check(wire.value(0)==124&&wire.value(51)==1);packet[0]=999;check(wire.value(0)==124);
  wire.clear();try{wire.value(0);throw new AssertionError("cleared wire");}catch(IllegalArgumentException expected){}
  check(wire.changed(packet,true));check(wire.changed(new float[20],true));
  for(float x:new float[]{-30,-.1235f,0,.1235f,1,Float.NaN,Float.POSITIVE_INFINITY})check(TrackingContinuity.wireValue(x)==Math.round((Float.isFinite(x)?x:0f)*1000f));
  TrackingContinuity.CameraFrames frames=new TrackingContinuity.CameraFrames();
  check(!frames.accept(-1)&&frames.accept(100)&&!frames.accept(100)&&!frames.accept(99)&&frames.accept(101));
  check(!frames.geometryChanged(640,480,0)&&!frames.geometryChanged(640,480,0));
  check(frames.geometryChanged(640,480,90)&&!frames.geometryChanged(640,480,90));
  check(frames.geometryChanged(480,360,90));
  check(!frames.accept(100)&&frames.accept(102));
  System.out.println("Tracking continuity: hold, recovery, time-normalized motion, jaw response and invalid values passed");
 }
}
