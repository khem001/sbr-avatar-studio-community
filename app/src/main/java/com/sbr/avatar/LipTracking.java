package com.sbr.avatar;
final class LipTracking {
 static float clamp(float v,float lo,float hi){return Float.isFinite(v)?Math.max(lo,Math.min(hi,v)):lo;}
 static float open(float jaw,float gap,float neutralJaw,float neutralGap,float sensitivity){
  float a=Math.max(0,clamp(jaw,0,1)-clamp(neutralJaw,0,.25f)-.012f);
  float b=Math.max(0,clamp(gap,0,1)-clamp(neutralGap,0,.16f)-.018f);
  return clamp(Math.max(a,b*1.3f)*clamp(sensitivity,.5f,4f),0,1);
 }
}
