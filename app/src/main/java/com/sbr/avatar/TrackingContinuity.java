package com.sbr.avatar;
/** Time-normalized pose smoothing; hold leaves the displayed target untouched. */
final class TrackingContinuity {
 static final String KEY="stayAtPose";
 static final long REFERENCE_MS=45,MIN_MS=8,MAX_MS=100;
 // Match the existing wire precision exactly. No new threshold, FPS
 // cap or pose prediction. Owned exclusively by the UI dispatch thread.
 static int wireValue(float value){return Math.round((Float.isFinite(value)?value:0f)*1000f);}
 static final class WirePose{
  private final int[] last=new int[52];
  private int length=-1;private boolean held;
  boolean changed(float[] pose,boolean hold){
   if(pose.length>last.length)throw new IllegalArgumentException("Pose packet length");
   boolean changed=length!=pose.length||held!=hold;
   for(int i=0;i<pose.length;i++){
    int v=wireValue(pose[i]);if(last[i]!=v)changed=true;last[i]=v;
   }
   length=pose.length;held=hold;return changed;
  }
  int value(int index){if(index<0||index>=length)throw new IllegalArgumentException("Pose packet index");return last[index];}
  String script(){
   if(length<0)throw new IllegalStateException("No pose packet");
   StringBuilder js=new StringBuilder("window.sbrApplyTrackingPose?window.sbrApplyTrackingPose(").append(held);
   for(int i=0;i<length;i++)js.append(',').append(last[i]/1000f);
   return js.append("):false").toString();
  }
  void clear(){length=-1;}
 }
 // Caller holds its existing delivery lock. Reuse only a pending array
 // that has never escaped; take transfers ownership permanently to UI.
 static final class PendingPose{
  private float[] pending;
  void replace(float[] source){
   if(pending==null||pending.length!=source.length)pending=new float[source.length];
   System.arraycopy(source,0,pending,0,source.length);
  }
  float[] take(){float[] result=pending;pending=null;return result;}
  void clear(){pending=null;}
 }
 // Camera frame identity is local to one analyzer generation. Compare sensor
 // timestamps only to each other; never mix their epoch with uptimeMillis.
 static final class CameraFrames{
  private long last=-1;private int width=-1,height=-1,rotation=-1;
  boolean accept(long timestamp){if(timestamp<0||timestamp<=last)return false;last=timestamp;return true;}
  boolean geometryChanged(int w,int h,int degrees){
   boolean changed=width!=-1&&(width!=w||height!=h||rotation!=degrees);
   width=w;height=h;rotation=degrees;return changed;
  }
 }
 // Each bit is one accepted MediaPipe category. A sum/difference is
 // evidence only when all of its contributing scores were observed.
 private static final int[] FACE_EVIDENCE={
  1<<0,1<<1,1<<2,(1<<3)|(1<<4),
  (1<<5)|(1<<6)|(1<<7)|(1<<8),
  (1<<9)|(1<<10)|(1<<11)|(1<<12),
  (1<<13)|(1<<14)|(1<<16),(1<<13)|(1<<15)|(1<<17),
  1<<18,1<<19
 };
 static void markMissingFaceChannels(float[] sample,int evidence){
  for(int i=0;i<FACE_EVIDENCE.length;i++)if((evidence&FACE_EVIDENCE[i])!=FACE_EVIDENCE[i])sample[i+3]=Float.NaN;
 }
 // Same existing 450ms freshness as upper tracking; retain measured
 // mapped targets only. An explicitly measured zero replaces old data.
 static void retainFaceChannels(TrackingFreshness fresh,float[] sample,long now){
  for(int i=3;i<=12;i++){
   fresh.observe(i,sample[i],now);
   sample[i]=fresh.value(i,now,0);
  }
 }
 static boolean hold(boolean enabled,boolean found){return enabled&&!found;}
 static boolean update(float[] smooth,float[] sample,boolean first,boolean hold){
  return update(smooth,sample,first,hold,REFERENCE_MS);
 }
 static float alpha(float reference,double ratio){return (float)(1-Math.pow(1.0-reference,ratio));}
 // The elapsed input is clamped to an integer 8..100 ms. The exact
 // float coefficients are immutable and shared across camera generations.
 private static final float[][] COEFFICIENTS=coefficients();
 private static float[][] coefficients(){
  float[][] table=new float[(int)(MAX_MS-MIN_MS+1)][7];
  for(int i=0;i<table.length;i++){
   double ratio=(MIN_MS+i)/(double)REFERENCE_MS;
   table[i]=new float[]{alpha(.40f,ratio),alpha(.65f,ratio),alpha(.82f,ratio),alpha(.94f,ratio),alpha(.86f,ratio),alpha(.88f,ratio),alpha(.75f,ratio)};
  }
  return table;
 }
 static long elapsed(long previous,long now,boolean wasHeld){return previous<=0||now<=previous||wasHeld?REFERENCE_MS:Math.max(MIN_MS,Math.min(MAX_MS,now-previous));}
 // Match the old response at 45 ms; use elapsed time, not the number of callbacks.
 // A long camera gap is bounded, and recovery from hold uses one ordinary step.
 static boolean update(float[] smooth,float[] sample,boolean first,boolean hold,long elapsedMs){
  if(hold)return first;
  float[] a0=COEFFICIENTS[(int)(Math.max(MIN_MS,Math.min(MAX_MS,elapsedMs))-MIN_MS)];
  float head=a0[0],gaze=a0[1],blink=a0[2],jawOpen=a0[3],jawClose=a0[4],mouth=a0[5],body=a0[6];
  for(int i=0;i<sample.length;i++){
   float v=sample[i];if(!Float.isFinite(v))continue;
   float a=i==5?(v>smooth[i]?jawOpen:jawClose):i==3||i==4?blink:i==11||i==12?mouth:i>=13?body:i==7||i==8?gaze:head;
   smooth[i]=first||!Float.isFinite(smooth[i])?v:smooth[i]+(v-smooth[i])*a;
  }
  return false;
 }
}
