package com.sbr.avatar;
import java.io.*;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
/** Pinned small relative-depth model, fixed-square pilot with letterbox. */
final class DepthMath {
 static final int SIDE=518,N=SIDE*SIDE;
 static final String SHA="afb6a5c28f3b6bf1618c6e43f02073ef9dfdc70e937502d51603e57b0a1df10c";
 static final String REV="f7421df0cc30f121782ab050d42f0a423291dcde";
 static final String URL="https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/"+REV+"/onnx/model.onnx";
 static final class Fit{
  final int w,h,x,y;
  Fit(int width,int height)throws IOException{this(width,height,false);}
  Fit(int width,int height,boolean original)throws IOException{
   if(original)ImageMaskEngine.editorCount(width,height);else ImageMaskEngine.count(width,height);
   double scale=SIDE/(double)Math.max(width,height);
   w=Math.max(1,(int)Math.round(width*scale));h=Math.max(1,(int)Math.round(height*scale));x=(SIDE-w)/2;y=(SIDE-h)/2;
  }
 }
 static boolean inputShape(long[] s){return s!=null&&s.length==4&&(s[0]==1||s[0]==-1)&&s[1]==3&&(s[2]==SIDE||s[2]==-1)&&(s[3]==SIDE||s[3]==-1);}
 static boolean outputShape(long[] s,boolean metadata){return s!=null&&s.length==3&&(s[0]==1||metadata&&s[0]==-1)&&(s[1]==SIDE||metadata&&s[1]==-1)&&(s[2]==SIDE||metadata&&s[2]==-1);}
 static void rgb(float[] dest,int i,int argb){
  float a=(argb>>>24)/255f;
  // Neutral ImageNet mean padding and transparent pixels, not black edges.
  dest[i]=((((argb>>>16)&255)/255f-.485f)/.229f)*a;
  dest[N+i]=((((argb>>>8)&255)/255f-.456f)/.224f)*a;
  dest[2*N+i]=(((argb&255)/255f-.406f)/.225f)*a;
 }
 static byte[] resize(float[] raw,Fit fit,int w,int h,BooleanSupplier cancel)throws IOException{
  return resize(raw,fit,w,h,false,cancel);
 }
 static byte[] resize(float[] raw,Fit fit,int w,int h,boolean original,BooleanSupplier cancel)throws IOException{
  int n=original?ImageMaskEngine.editorCount(w,h):ImageMaskEngine.count(w,h);if(raw==null||raw.length!=N)throw new IOException("Depth tensor shape");
  for(int i=0;i<N;i++){if((i&8191)==0)ImageMaskEngine.check(cancel);if(!Float.isFinite(raw[i]))throw new IOException("Nonfinite depth");}
  float[] visible=new float[fit.w*fit.h];int at=0;
  for(int y=0;y<fit.h;y++){ImageMaskEngine.check(cancel);System.arraycopy(raw,(fit.y+y)*SIDE+fit.x,visible,at,fit.w);at+=fit.w;}
  Arrays.sort(visible);double lo=visible[(int)((visible.length-1)*.02)],hi=visible[(int)((visible.length-1)*.98)];
  if(hi-lo<=Math.max(1e-6,Math.max(Math.abs(lo),Math.abs(hi))*1e-6))throw new IOException("Depth มีช่วงค่าไม่เพียงพอ");
  byte[] out=new byte[n];
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);double py=Math.max(0,Math.min(fit.h-1,(y+.5)*fit.h/h-.5));int y0=(int)py,y1=Math.min(fit.h-1,y0+1);double fy=py-y0;
   for(int x=0;x<w;x++){double px=Math.max(0,Math.min(fit.w-1,(x+.5)*fit.w/w-.5));int x0=(int)px,x1=Math.min(fit.w-1,x0+1);double fx=px-x0;
    int a=(fit.y+y0)*SIDE+fit.x,b=(fit.y+y1)*SIDE+fit.x;double v=(raw[a+x0]*(1-fx)+raw[a+x1]*fx)*(1-fy)+(raw[b+x0]*(1-fx)+raw[b+x1]*fx)*fy;
    out[y*w+x]=(byte)Math.round(255*Math.max(0,Math.min(1,(v-lo)/(hi-lo))));
   }
  }
  return out;
 }
}
