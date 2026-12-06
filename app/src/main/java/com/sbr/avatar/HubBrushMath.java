package com.sbr.avatar;
import java.io.*;
import java.util.function.BooleanSupplier;
/** Bounded hard brush stroke rasterization: distance to connected segments at pixel centers. */
final class HubBrushMath {
 static byte[] stroke(int w,int h,float[] xy,int radius,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);if(xy==null||xy.length<2||xy.length>256||(xy.length&1)!=0||radius<1||radius>128)throw new IOException("Brush bounds");
  for(int i=0;i<xy.length;i+=2)if(!Float.isFinite(xy[i])||!Float.isFinite(xy[i+1])||xy[i]<0||xy[i]>w||xy[i+1]<0||xy[i+1]>h)throw new IOException("Brush point");
  byte[] mask=new byte[n];long work=0;
  for(int i=0;i<xy.length;i+=2){double ax=xy[Math.max(0,i-2)],ay=xy[Math.max(1,i-1)],bx=xy[i],by=xy[i+1],dx=bx-ax,dy=by-ay,len=dx*dx+dy*dy;
   int x0=Math.max(0,(int)Math.floor(Math.min(ax,bx)-radius)),x1=Math.min(w,(int)Math.ceil(Math.max(ax,bx)+radius)),y0=Math.max(0,(int)Math.floor(Math.min(ay,by)-radius)),y1=Math.min(h,(int)Math.ceil(Math.max(ay,by)+radius));
   if((work+=(long)(x1-x0)*(y1-y0))>32_000_000L)throw new IOException("Brush work budget");
   for(int y=y0;y<y1;y++){ImageMaskEngine.check(cancel);for(int x=x0;x<x1;x++){double t=len==0?0:Math.max(0,Math.min(1,((x+.5-ax)*dx+(y+.5-ay)*dy)/len)),u=x+.5-ax-t*dx,v=y+.5-ay-t*dy;if(u*u+v*v<=radius*radius)mask[y*w+x]=(byte)255;}}
  }
  return mask;
 }
 static int pixel(int current,int original,byte selected,boolean restore){return selected==0?current:restore?original:0;}
}
