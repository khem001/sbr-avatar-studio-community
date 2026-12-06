package com.sbr.avatar;
/** Pixel budget and placement are independent of tracking/render cadence. */
final class OverlayGeometry {
 static int clamp(int n,int lo,int hi){return Math.max(lo,Math.min(Math.max(lo,hi),n));}
 static float unit(float v){return Float.isFinite(v)?Math.max(0,Math.min(1,v)):0;}
 static int[] size(int sw,int sh,int percent,double aspect){
  int oldW=Math.max(1,Math.min(sw*clamp(percent,20,40)/100,(int)(sh*.62*260/330)));
  int oldH=Math.max(1,oldW*330/260);
  if(!Double.isFinite(aspect)||aspect<.45||aspect>2.4)return new int[]{oldW,oldH};
  double ratio=Math.max(.65,Math.min(1.65,aspect));
  long area=(long)oldW*oldH;
  int h=Math.max(1,Math.min((int)(sh*.62), (int)Math.sqrt(area/ratio)));
  int w=Math.max(1,Math.min(sw,(int)(h*ratio)));
  if((long)w*h>area)w=Math.max(1,(int)(area/h));
  return new int[]{w,h};
 }
 static int maxX(int sw,int w){return Math.max(0,sw-w);}
 static int maxY(int sh,int h,int handle){return Math.max(0,sh-Math.min(h,Math.max(handle,(int)Math.ceil(h*.45))));}
 static int bottomY(int sh,int h,double bottom,int handle){
  double b=Double.isFinite(bottom)?Math.max(.45,Math.min(1,bottom)):1;
  return clamp(sh-(int)Math.round(h*b),0,maxY(sh,h,handle));
 }
 static int[] reflow(int sw,int sh,int w,int h,int handle,float fx,float fy,boolean dock,double bottom){return new int[]{restore(fx,maxX(sw,w)),dock?bottomY(sh,h,bottom,handle):restore(fy,maxY(sh,h,handle))};}
 static int restore(float f,int max){return Math.round(unit(f)*Math.max(0,max));}
 static float fraction(int pos,int max){return unit(pos/(float)Math.max(1,max));}
}
