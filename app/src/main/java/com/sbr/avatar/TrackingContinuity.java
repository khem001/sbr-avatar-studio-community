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
  void clear(){length=-1;}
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
 static boolean hold(boolean enabled,boolean found){return enabled&&!found;}
 static boolean update(float[] smooth,float[] sample,boolean first,boolean hold){
  return update(smooth,sample,first,hold,REFERENCE_MS);
 }
 static float alpha(float reference,double ratio){return (float)(1-Math.pow(1.0-reference,ratio));}
 static long elapsed(long previous,long now,boolean wasHeld){return previous<=0||now<=previous||wasHeld?REFERENCE_MS:Math.max(MIN_MS,Math.min(MAX_MS,now-previous));}
 // Match the old response at 45 ms; use elapsed time, not the number of callbacks.
 // A long camera gap is bounded, and recovery from hold uses one ordinary step.
 static boolean update(float[] smooth,float[] sample,boolean first,boolean hold,long elapsedMs){
  if(hold)return first;
  double ratio=Math.max(MIN_MS,Math.min(MAX_MS,elapsedMs))/(double)REFERENCE_MS;
  float head=alpha(.40f,ratio),gaze=alpha(.65f,ratio),blink=alpha(.82f,ratio),jawOpen=alpha(.94f,ratio),jawClose=alpha(.86f,ratio),mouth=alpha(.88f,ratio),body=alpha(.75f,ratio);
  for(int i=0;i<sample.length;i++){
   float v=sample[i];if(!Float.isFinite(v))continue;
   float a=i==5?(v>smooth[i]?jawOpen:jawClose):i==3||i==4?blink:i==11||i==12?mouth:i>=13?body:i==7||i==8?gaze:head;
   smooth[i]=first||!Float.isFinite(smooth[i])?v:smooth[i]+(v-smooth[i])*a;
  }
  return false;
 }
}
