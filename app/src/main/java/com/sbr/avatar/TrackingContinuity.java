package com.sbr.avatar;
/** Time-normalized pose smoothing; hold leaves the displayed target untouched. */
final class TrackingContinuity {
 static final String KEY="stayAtPose";
 static final long REFERENCE_MS=45,MIN_MS=8,MAX_MS=100;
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
