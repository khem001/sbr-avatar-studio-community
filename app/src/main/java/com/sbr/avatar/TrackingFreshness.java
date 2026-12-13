package com.sbr.avatar;
import java.util.Arrays;
/** Last observed values with per-channel expiry, independent of inference scheduling. */
final class TrackingFreshness {
 static final long HOLD_MS=450;
 private final float[] values;private final long[] observed;
 TrackingFreshness(int n){values=new float[n];observed=new long[n];Arrays.fill(observed,-1);}
 void observe(int i,float value,long now){if(Float.isFinite(value)&&now>=0&&now>=observed[i]){values[i]=value;observed[i]=now;}}
 boolean fresh(int i,long now){return observed[i]>=0&&now>=observed[i]&&now-observed[i]<=HOLD_MS;}
 float value(int i,long now,float fallback){return fresh(i,now)?values[i]:fallback;}
 void clear(){Arrays.fill(observed,-1);}
}
