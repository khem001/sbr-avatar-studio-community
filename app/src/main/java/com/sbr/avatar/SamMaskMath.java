package com.sbr.avatar;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** MobileSAM resize-longest-side geometry and point prompts. No model inference here. */
final class SamMaskMath {
 static final int SIDE=1024,MAX_POINTS=32;
 static final String REV="110a69d4d334025870f6cc410e6fb6d56c549157";
 static final String ENC_SHA="580f5fb648ea1062c0aabc26217aed56921985f03f0cbbd852bba81d760cc749";
 static final String DEC_SHA="93915fc7c993ab9d59ab8c9ccd3bce37f7509c81ab4150a74abd4d2abbd8570d";
 static final String BASE="https://huggingface.co/Acly/MobileSAM/resolve/"+REV+"/";
 static final String ENC_URL=BASE+"mobile_sam_image_encoder.onnx",DEC_URL=BASE+"sam_mask_decoder_single.onnx";
 static boolean known(String role,String sha){return "prompt_mask".equals(role)&&(ENC_SHA.equals(sha)||DEC_SHA.equals(sha));}
 static final class Fit{
  final int w,h,originalW,originalH,maskW,maskH;
  Fit(int w,int h)throws IOException{this(w,h,false);}
  Fit(int w,int h,boolean originalPixels)throws IOException{
   if(originalPixels)ImageMaskEngine.editorCount(w,h);else ImageMaskEngine.count(w,h);
   originalW=w;originalH=h;
   double scale=SIDE/(double)Math.max(w,h);this.w=Math.max(1,(int)(w*scale+.5));this.h=Math.max(1,(int)(h*scale+.5));
   int[] size=ImageMaskEngine.aiCopySize(w,h);maskW=size[0];maskH=size[1];
  }
 }
 static final class Prompt{
  final float[] coordinates,labels;
  Prompt(Fit fit,float[] xy,float[] tags)throws IOException{
   if(xy==null||tags==null||tags.length<1||tags.length>MAX_POINTS||xy.length!=tags.length*2)throw new IOException("Invalid prompt count");
   coordinates=new float[(tags.length+1)*2];labels=new float[tags.length+1];boolean positive=false;
   for(int i=0;i<tags.length;i++){float x=xy[2*i],y=xy[2*i+1],t=tags[i];if(!Float.isFinite(x)||!Float.isFinite(y)||x<0||y<0||x>=fit.originalW||y>=fit.originalH||(t!=0&&t!=1))throw new IOException("Invalid prompt");
    coordinates[2*i]=x*fit.w/fit.originalW;coordinates[2*i+1]=y*fit.h/fit.originalH;labels[i]=t;positive|=t==1;
   }
   if(!positive)throw new IOException("ต้องมีจุดเก็บอย่างน้อยหนึ่งจุด");labels[tags.length]=-1;
  }
 }
 static void rgb(float[] dest,int x,int y,Fit fit,int pixel,boolean hwc){
  float a=(pixel>>>24)/255f;float r=((pixel>>>16)&255)*a,g=((pixel>>>8)&255)*a,b=(pixel&255)*a;
  if(hwc){int i=(y*fit.w+x)*3;dest[i]=r;dest[i+1]=g;dest[i+2]=b;}
  else{int i=y*SIDE+x,n=SIDE*SIDE;dest[i]=(r-123.675f)/58.395f;dest[i+n]=(g-116.28f)/57.12f;dest[i+2*n]=(b-103.53f)/57.375f;}
 }
 // Keep the decoder's existing output budget. Sample its signed logits
 // at original pixel centers before thresholding, not a resized RGB image
 // or a bilinearly blurred binary mask. No full-resolution float buffer.
 static byte[] originalMask(float[] logits,Fit fit,BooleanSupplier cancel)throws IOException{
  int sw=fit.maskW,sh=fit.maskH,w=fit.originalW,h=fit.originalH;
  if(sw==w&&sh==h)return binary(logits,w,h,cancel);
  int n=ImageMaskEngine.count(sw,sh),total=ImageMaskEngine.editorCount(w,h);
  if(logits==null||logits.length!=n)throw new IOException("Unexpected mask shape");
  for(int i=0;i<n;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);if(!Float.isFinite(logits[i]))throw new IOException("Invalid mask value");}
  byte[] out=new byte[total];int kept=0;
  int[] xs=new int[w],xe=new int[w];double[] fractions=new double[w];
  for(int x=0;x<w;x++){
   double q=Math.max(0,Math.min(sw-1,(x+.5)*sw/w-.5));
   xs[x]=(int)Math.floor(q);xe[x]=Math.min(sw-1,xs[x]+1);fractions[x]=q-xs[x];
  }
  for(int y=0;y<h;y++){
   ImageMaskEngine.check(cancel);
   double q=Math.max(0,Math.min(sh-1,(y+.5)*sh/h-.5));int y0=(int)Math.floor(q),y1=Math.min(sh-1,y0+1);double fy=q-y0;
   for(int x=0;x<w;x++){
    double fx=fractions[x],a=(1-fx)*logits[y0*sw+xs[x]]+fx*logits[y0*sw+xe[x]],b=(1-fx)*logits[y1*sw+xs[x]]+fx*logits[y1*sw+xe[x]];
    if((1-fy)*a+fy*b>0){out[y*w+x]=(byte)255;kept++;}
   }
  }
  if(kept==0)throw new IOException("AI ไม่พบพื้นที่ที่เลือก · เพิ่มจุดเก็บ");
  return out;
 }
 static byte[] binary(float[] logits,int w,int h,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);if(logits==null||logits.length!=n)throw new IOException("Unexpected mask shape");byte[] out=new byte[n];int kept=0;
  for(int i=0;i<n;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);float f=logits[i];if(!Float.isFinite(f))throw new IOException("Invalid mask value");if(f>0){out[i]=(byte)255;kept++;}}
  if(kept==0)throw new IOException("AI ไม่พบพื้นที่ที่เลือก · เพิ่มจุดเก็บ");return out;
 }
}
