package com.sbr.avatar;
import java.io.IOException;
/** Authoring-only constrained drag, preserving all other controls. */
final class WarpControlEdit {
 static WarpCage move(WarpCage base,int index,double dx,double dy)throws IOException{
  if(index<0||index>=base.size*base.size||!Double.isFinite(dx)||!Double.isFinite(dy))throw new IOException("Invalid control");
  dx=Math.max(-20,Math.min(20,dx));dy=Math.max(-20,Math.min(20,dy));
  double[] offsets=base.offsets.clone();double x=offsets[2*index],y=offsets[2*index+1];
  WarpCage valid=base;double lo=0,hi=1;
  for(int i=0;i<15;i++){
   double t=i==0?1:(lo+hi)*.5;offsets[2*index]=x+(dx-x)*t;offsets[2*index+1]=y+(dy-y)*t;
   try{valid=new WarpCage(base.x,base.y,base.w,base.h,base.size,offsets);lo=t;if(t==1)return valid;}
   catch(IOException e){hi=t;}
  }
  return valid;
 }
}
