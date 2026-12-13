package com.sbr.avatar;
import java.io.IOException;
public final class AnimeMaskMathTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  AnimeMaskMath.Fit p=new AnimeMaskMath.Fit(400,800);ok(p.w==512&&p.h==1024&&p.x==256&&p.y==0);
  AnimeMaskMath.Fit l=new AnimeMaskMath.Fit(800,400);ok(l.w==1024&&l.h==512&&l.y==256&&l.x==0);
  ok(AnimeMaskMath.shape(new long[]{-1,3,1024,1024},3,true));ok(!AnimeMaskMath.shape(new long[]{1,1024,1024,3},3,true));ok(!AnimeMaskMath.shape(new long[]{-1,1,1024,1024},1,false));
  float[] rgb=new float[3*1024*1024];AnimeMaskMath.rgb(rgb,0,0x80ff8000);ok(Math.abs(rgb[0]-128/255f)<.001f);ok(Math.abs(rgb[1024*1024]-128/255f*128/255f)<.001f);ok(rgb[2*1024*1024]==0);
  float[] mask=new float[1024*1024];for(int y=0;y<1024;y++)for(int x=256;x<768;x++)mask[y*1024+x]=.5f;
  byte[] out=AnimeMaskMath.resize(mask,p,4,8,()->false);for(byte b:out)ok((b&255)==128);
  ImageMaskEngine.intersect(new byte[]{0},new byte[]{-1},()->false);
  byte[] a={(byte)128,(byte)255,0};ImageMaskEngine.intersect(a,new byte[]{(byte)128,0,(byte)255},()->false);ok((a[0]&255)==64&&a[1]==0&&a[2]==0);
  mask[0]=Float.NaN;try{AnimeMaskMath.resize(mask,p,4,8,()->false);throw new AssertionError("NaN accepted");}catch(IOException expected){}
  try{AnimeMaskMath.resize(new float[1],p,4,8,()->false);throw new AssertionError("wrong shape accepted");}catch(IOException expected){}
  System.out.println("Anime mask geometry, RGB normalization, probability and alpha checks passed");
 }
}
