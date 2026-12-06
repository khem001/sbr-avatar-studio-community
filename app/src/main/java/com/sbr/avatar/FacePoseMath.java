package com.sbr.avatar;
/** Pixel-space, roll-compensated landmark ratios. Approximate 2D head pose, not 3D PnP. */
final class FacePoseMath {
 static float finiteClamp(float v,float min,float max){return Float.isFinite(v)?Math.max(min,Math.min(max,v)):0f;}
 static boolean estimate(float lx,float ly,float rx,float ry,float nx,float ny,float[] out){
  if(out==null||out.length<3)throw new IllegalArgumentException("pose output");
  if(!Float.isFinite(lx)||!Float.isFinite(ly)||!Float.isFinite(rx)||!Float.isFinite(ry)||!Float.isFinite(nx)||!Float.isFinite(ny))return false;
  double dx=(double)rx-lx,dy=(double)ry-ly,span=Math.hypot(dx,dy);
  if(span<8||!Double.isFinite(span)||dx<=0)return false;
  double x=nx-((double)lx+rx)/2,y=ny-((double)ly+ry)/2;
  // Project nose displacement onto unit eye axis and its perpendicular,
  // then normalize by eye span. A pure camera-plane rotation cannot mix yaw/pitch.
  double along=(x*dx+y*dy)/(span*span),down=(-x*dy+y*dx)/(span*span);
  if(!Double.isFinite(along)||!Double.isFinite(down)||Math.abs(along)>1.5||Math.abs(down)>1.5)return false;
  out[0]=finiteClamp((float)(along*95),-30,30);
  out[1]=finiteClamp((float)((down-.37)*65),-25,25);
  out[2]=finiteClamp((float)Math.toDegrees(Math.atan2(dy,dx)),-25,25);
  return true;
 }
}
