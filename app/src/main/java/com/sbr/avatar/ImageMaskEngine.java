package com.sbr.avatar;

import java.io.*;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/** Pixel-center even/odd polygon fill, bounded separable feather and alpha intersection. */
final class ImageMaskEngine {
 static final int MAX_SIDE=2048,MAX_PIXELS=4*1024*1024,MAX_POINTS=128,MAX_FEATHER=16;
 static int count(int w,int h)throws IOException{
  if(w<1||h<1||w>MAX_SIDE||h>MAX_SIDE||(long)w*h>MAX_PIXELS)throw new IOException("ขนาดภาพเกิน 2048 × 2048");return w*h;
 }
 static void check(BooleanSupplier cancel)throws InterruptedIOException{if(cancel.getAsBoolean())throw new InterruptedIOException("ยกเลิกแล้ว");}
 static byte[] polygon(int w,int h,float[] xy,boolean invert,int feather,BooleanSupplier cancel)throws IOException{
  int n=count(w,h);if(xy==null||xy.length<6||(xy.length&1)!=0||xy.length>MAX_POINTS*2||feather<0||feather>MAX_FEATHER)throw new IOException("Polygon หรือ Feather ไม่ถูกต้อง");
  for(int i=0;i<xy.length;i+=2)if(!Float.isFinite(xy[i])||!Float.isFinite(xy[i+1])||xy[i]<0||xy[i]>w||xy[i+1]<0||xy[i+1]>h)throw new IOException("จุดอยู่นอกภาพ");
  byte[] mask=new byte[n];double[] cross=new double[xy.length/2];boolean covered=false;
  for(int y=0;y<h;y++){check(cancel);double py=y+.5;int k=0;
   for(int i=0,j=xy.length-2;i<xy.length;j=i,i+=2){double a=xy[j+1],b=xy[i+1];if((a>py)!=(b>py))cross[k++]=xy[j]+(py-a)*(xy[i]-xy[j])/(b-a);}
   Arrays.sort(cross,0,k);
   for(int i=0;i+1<k;i+=2){int lo=Math.max(0,(int)Math.ceil(cross[i]-.5)),hi=Math.min(w,(int)Math.ceil(cross[i+1]-.5));if(lo<hi){Arrays.fill(mask,y*w+lo,y*w+hi,(byte)255);covered=true;}}
  }
  if(!covered)throw new IOException("พื้นที่เลือกว่าง");
  if(feather>0)mask=blur(mask,w,h,feather,cancel);
  if(invert)for(int i=0;i<n;i++)mask[i]=(byte)(255-(mask[i]&255));
  check(cancel);return mask;
 }
 private static byte[] blur(byte[] input,int w,int h,int r,BooleanSupplier cancel)throws IOException{
  byte[] temp=new byte[input.length],out=new byte[input.length];int span=2*r+1;
  // Clamp to image edge: feather is an approximate box filter, not Gaussian.
  for(int y=0;y<h;y++){check(cancel);int off=y*w,sum=0;for(int x=-r;x<=r;x++)sum+=input[off+Math.max(0,Math.min(w-1,x))]&255;
   for(int x=0;x<w;x++){temp[off+x]=(byte)((sum+span/2)/span);sum+=(input[off+Math.min(w-1,x+r+1)]&255)-(input[off+Math.max(0,x-r)]&255);}}
  for(int x=0;x<w;x++){check(cancel);int sum=0;for(int y=-r;y<=r;y++)sum+=temp[Math.max(0,Math.min(h-1,y))*w+x]&255;
   for(int y=0;y<h;y++){out[y*w+x]=(byte)((sum+span/2)/span);sum+=(temp[Math.min(h-1,y+r+1)*w+x]&255)-(temp[Math.max(0,y-r)*w+x]&255);}}
  return out;
 }
 /** Intersect imported and authored alpha masks, preserving partial alpha. */
 static void intersect(byte[] a,byte[] b,BooleanSupplier cancel)throws IOException{
  if(a==null||b==null||a.length!=b.length)throw new IOException("Mask size mismatch");
  for(int i=0;i<a.length;i++){if((i&65535)==0)check(cancel);a[i]=(byte)(((a[i]&255)*(b[i]&255)+127)/255);}
 }
 /** Input row is copied from the original bitmap. Transparent pixels are canonicalized. */
 static void applyRow(int[] row,byte[] mask,int offset,int width){
  for(int x=0;x<width;x++){int p=row[x],a=((p>>>24)*(mask[offset+x]&255)+127)/255;row[x]=a==0?0:((p&0x00ffffff)|(a<<24));}
 }
 /** Import opaque grayscale or explicitly selected alpha; never infer channel from image content. */
 static void importMaskRow(int[] row,byte[] mask,int offset,int width,boolean alpha)throws IOException{
  if(row==null||mask==null||width<0||width>row.length||offset<0||offset>mask.length-width)throw new IOException("Invalid mask row");
  for(int x=0;x<width;x++){
   int p=row[x],a=p>>>24,r=(p>>>16)&255,g=(p>>>8)&255,b=p&255;
   if(!alpha&&(a!=255||r!=g||r!=b))throw new IOException("Grayscale mask must be opaque and neutral");
   mask[offset+x]=(byte)(alpha?a:r);
  }
 }
 static void maskRow(int[] row,byte[] mask,int offset,int width){for(int x=0;x<width;x++){int a=mask[offset+x]&255;row[x]=0xff000000|(a<<16)|(a<<8)|a;}}
}
