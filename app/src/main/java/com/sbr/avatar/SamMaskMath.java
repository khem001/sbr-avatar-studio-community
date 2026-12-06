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
  final int w,h,originalW,originalH;
  Fit(int w,int h)throws IOException{ImageMaskEngine.count(w,h);originalW=w;originalH=h;double scale=SIDE/(double)Math.max(w,h);this.w=Math.max(1,(int)(w*scale+.5));this.h=Math.max(1,(int)(h*scale+.5));}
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
 static byte[] binary(float[] logits,int w,int h,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);if(logits==null||logits.length!=n)throw new IOException("Unexpected mask shape");byte[] out=new byte[n];int kept=0;
  for(int i=0;i<n;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);float f=logits[i];if(!Float.isFinite(f))throw new IOException("Invalid mask value");if(f>0){out[i]=(byte)255;kept++;}}
  if(kept==0)throw new IOException("AI ไม่พบพื้นที่ที่เลือก · เพิ่มจุดเก็บ");return out;
 }
}
