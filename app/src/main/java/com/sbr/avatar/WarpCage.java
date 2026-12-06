package com.sbr.avatar;
import java.io.IOException;

/** Bounded 3/5/7/9 square bilinear displacement cage. No additional mesh vertices. */
final class WarpCage {
 final double x,y,w,h;final int size;final double[] offsets;
 static boolean supported(int n){return n==3||n==5||n==7||n==9;}
 WarpCage(double x,double y,double w,double h,double[] offsets)throws IOException{this(x,y,w,h,3,offsets);}
 WarpCage(double x,double y,double w,double h,int size,double[] offsets)throws IOException{
  this.x=range(x,0,260);this.y=range(y,0,330);this.w=range(w,20,260);this.h=range(h,20,330);
  if(!supported(size)||x+w>260.001||y+h>330.001||offsets==null||offsets.length!=2*size*size)throw new IOException("Invalid warp bounds or control count");
  this.size=size;this.offsets=offsets.clone();for(double v:this.offsets)range(v,-20,20);
  int steps=size-1;
  for(int k=0;k<2;k++){
   double dx=0,dy=0;
   for(int j=0;j<size;j++)for(int i=0;i<size;i++){int a=2*(j*size+i)+k;
    if(i<steps)dx=Math.max(dx,Math.abs(this.offsets[a+2]-this.offsets[a])*steps/w);
    if(j<steps)dy=Math.max(dy,Math.abs(this.offsets[a+2*size]-this.offsets[a])*steps/h);
   }
   if(dx+dy>.8+1e-12)throw new IOException("Warp slope too steep · reduce neighbouring offsets");
  }
 }
 private static double range(double n,double lo,double hi)throws IOException{if(!Double.isFinite(n)||n<lo||n>hi)throw new IOException("Warp value out of range");return n;}
 private static double clamp(double n,double lo,double hi){return Math.max(lo,Math.min(hi,n));}
 private double sample(double u,double v,int component){
  int steps=size-1;u=clamp(u*steps,0,steps);v=clamp(v*steps,0,steps);
  int i=Math.min(steps-1,(int)u),j=Math.min(steps-1,(int)v),k=2*(j*size+i),stride=size*2;double s=u-i,t=v-j;
  return (1-t)*((1-s)*offsets[k+component]+s*offsets[k+2+component])+t*((1-s)*offsets[k+stride+component]+s*offsets[k+stride+2+component]);
 }
 double[] apply(double px,double py,double value){
  double u=(px-x)/w,v=(py-y)/h,a=clamp(value,-1,1);
  return new double[]{px+a*sample(u,v,0),py+a*sample(u,v,1)};
 }
 WarpCage resample(int target)throws IOException{
  if(!supported(target))throw new IOException("Warp grid size");
  if(target==size)return this;
  double[] next=new double[2*target*target];for(int j=0;j<target;j++)for(int i=0;i<target;i++)for(int k=0;k<2;k++)next[2*(j*target+i)+k]=sample((double)i/(target-1),(double)j/(target-1),k);
  return new WarpCage(x,y,w,h,target,next);
 }
}
