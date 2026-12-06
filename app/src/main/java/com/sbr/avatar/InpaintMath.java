package com.sbr.avatar;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/** MI-GAN pipeline-v2 UINT8 RGB/keep-mask contract. No model execution. */
final class InpaintMath {
 static final String REV="1538c135034b8cfe7a8472f34d09c8a5a45b17a7";
 static final String SHA="6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b";
 static final String URL="https://huggingface.co/andraniksargsyan/migan/resolve/"+REV+"/migan_pipeline_v2.onnx";
 static boolean known(String role,String sha){return "inpaint".equals(role)&&SHA.equals(sha);}
 static byte[] hole(byte[] selection,int w,int h,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);if(selection==null||selection.length!=n)throw new IOException("Mask size mismatch");
  byte[] out=new byte[n];int count=0;
  for(int i=0;i<n;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);if((selection[i]&255)>=128){out[i]=(byte)255;count++;}}
  if(count==0)throw new IOException("พื้นที่ที่จะเติมว่าง");
  if(count>n/2)throw new IOException("เลือกพื้นที่เติมไม่เกิน 50% ของภาพ เพื่อให้มีบริบทเพียงพอ");
  return out;
 }
 static byte keep(byte hole){return (byte)(255-(hole&255));}
 static void rgb(byte[] dst,int n,int i,int pixel){
  int a=pixel>>>24;dst[i]=(byte)((((pixel>>>16)&255)*a+127)/255);
  dst[n+i]=(byte)((((pixel>>>8)&255)*a+127)/255);
  dst[2*n+i]=(byte)(((pixel&255)*a+127)/255);
 }
 static int composite(int original,byte hole,byte r,byte g,byte b){
  return (hole&255)==0?original:0xff000000|((r&255)<<16)|((g&255)<<8)|(b&255);
 }
 static boolean shape(long[] s,long... expected){
  if(s==null||s.length!=expected.length)return false;for(int i=0;i<s.length;i++)if(s[i]!=-1&&s[i]!=expected[i])return false;return true;
 }
}
