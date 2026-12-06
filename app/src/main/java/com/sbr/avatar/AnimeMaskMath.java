package com.sbr.avatar;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/** ISNet export uses RGB [0,1], centered zero padding, NCHW float32. */
final class AnimeMaskMath {
 static final int SIDE=1024;
 static final String SHA="f15622d853e8260172812b657053460e20806f04b9e05147d49af7bed31a6e99";
 static final String REV="a0a563c41338cbe0d23dfb4bfc3e243c518e5768";
 static final String URL="https://huggingface.co/skytnt/anime-seg/resolve/"+REV+"/isnetis.onnx";
 static final class Fit {
  final int w,h,x,y;
  Fit(int width,int height)throws IOException{
   ImageMaskEngine.count(width,height);
   w=width>=height?SIDE:Math.max(1,(int)((long)SIDE*width/height));
   h=height>=width?SIDE:Math.max(1,(int)((long)SIDE*height/width));
   x=(SIDE-w)/2;y=(SIDE-h)/2;
  }
 }
 static boolean shape(long[] s,int channels,boolean input){
  return s!=null&&s.length==4&&(s[0]==1||(input&&s[0]==-1))&&s[1]==channels&&s[2]==SIDE&&s[3]==SIDE;
 }
 static void rgb(float[] dest,int index,int pixel){
  float alpha=(pixel>>>24)/255f;
  int plane=SIDE*SIDE;
  dest[index]=((pixel>>>16)&255)/255f*alpha;
  dest[plane+index]=((pixel>>>8)&255)/255f*alpha;
  dest[2*plane+index]=(pixel&255)/255f*alpha;
 }
 static byte[] resize(float[] raw,Fit fit,int w,int h,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);if(raw==null||raw.length!=SIDE*SIDE)throw new IOException("Unexpected mask shape");
  for(int i=0;i<raw.length;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);float v=raw[i];if(!Float.isFinite(v)||v<-.001f||v>1.001f)throw new IOException("Invalid mask probability");}
  byte[] out=new byte[n];
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);double py=Math.max(0,Math.min(fit.h-1,(y+.5)*fit.h/h-.5));int y0=(int)py,y1=Math.min(fit.h-1,y0+1);double fy=py-y0;
   for(int x=0;x<w;x++){double px=Math.max(0,Math.min(fit.w-1,(x+.5)*fit.w/w-.5));int x0=(int)px,x1=Math.min(fit.w-1,x0+1);double fx=px-x0;
    int a=(fit.y+y0)*SIDE+fit.x,b=(fit.y+y1)*SIDE+fit.x;
    double v=(raw[a+x0]*(1-fx)+raw[a+x1]*fx)*(1-fy)+(raw[b+x0]*(1-fx)+raw[b+x1]*fx)*fy;
    out[y*w+x]=(byte)Math.round(255*Math.max(0,Math.min(1,v)));
   }
  }
  return out;
 }
 static void intersect(byte[] a,byte[] b,BooleanSupplier cancel)throws IOException{
  if(a==null||b==null||a.length!=b.length)throw new IOException("Mask size mismatch");
  for(int i=0;i<a.length;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);a[i]=(byte)(((a[i]&255)*(b[i]&255)+127)/255);}
 }
}
