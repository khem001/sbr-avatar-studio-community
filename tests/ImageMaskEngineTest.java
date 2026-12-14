package com.sbr.avatar;
import java.util.Arrays;
public final class ImageMaskEngineTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void call()throws Exception;}
 static void reject(Run r)throws Exception{try{r.call();}catch(java.io.IOException expected){return;}throw new AssertionError("accepted invalid input");}
 public static void main(String[] args)throws Exception{
  float[] rect={1,1,3,1,3,3,1,3};byte[] m=ImageMaskEngine.polygon(4,4,rect,false,0,()->false);
  for(int y=0;y<4;y++)for(int x=0;x<4;x++)ok((m[y*4+x]&255)==(x>=1&&x<3&&y>=1&&y<3?255:0));
  byte[] inv=ImageMaskEngine.polygon(4,4,rect,true,0,()->false);for(int i=0;i<m.length;i++)ok((m[i]&255)+(inv[i]&255)==255);
  byte[] f=ImageMaskEngine.polygon(4,4,rect,false,1,()->false);ok((f[0]&255)>0&&(f[0]&255)<(f[5]&255));ok((f[5]&255)<255);
  float[] concave={0,0,4,0,4,1,1,1,1,4,0,4};byte[] c=ImageMaskEngine.polygon(4,4,concave,false,0,()->false);ok((c[3]&255)==255&&(c[12]&255)==255&&(c[10]&255)==0);
  int[] original={0xff123456,0x80123456,0xffabcdef};int[] row=original.clone();ImageMaskEngine.applyRow(row,new byte[]{0,(byte)128,(byte)255},0,3);ok(row[0]==0&&row[1]==0x40123456&&row[2]==original[2]);ok(original[0]==0xff123456);
  ImageMaskEngine.maskRow(row,new byte[]{0,(byte)128,(byte)255},0,3);ok(Arrays.equals(row,new int[]{0xff000000,0xff808080,0xffffffff}));
  reject(()->ImageMaskEngine.polygon(4,4,new float[]{0,0,0,0,0,0},false,0,()->false));
  reject(()->ImageMaskEngine.polygon(4,4,new float[]{-1,0,2,0,2,2},false,0,()->false));
  reject(()->ImageMaskEngine.polygon(4,4,new float[]{Float.NaN,0,2,0,2,2},false,0,()->false));
  reject(()->ImageMaskEngine.polygon(4,4,rect,false,65,()->false));reject(()->ImageMaskEngine.polygon(4,4,rect,false,0,()->true));reject(()->ImageMaskEngine.count(2049,1));
  byte[] a={(byte)128,(byte)255,0};ImageMaskEngine.intersect(a,new byte[]{(byte)128,0,(byte)255},()->false);ok((a[0]&255)==64&&a[1]==0&&a[2]==0);
  reject(()->ImageMaskEngine.intersect(new byte[1],new byte[2],()->false));reject(()->ImageMaskEngine.intersect(new byte[1],new byte[1],()->true));
  ok(ImageMaskEngine.editorCount(4096,4096)==16777216);
  reject(()->ImageMaskEngine.editorCount(4097,1));reject(()->ImageMaskEngine.count(4096,4096));
  ok(Arrays.equals(ImageMaskEngine.aiCopySize(4096,3072),new int[]{2048,1536}));
  ok(Arrays.equals(ImageMaskEngine.aiCopySize(1,4096),new int[]{1,2048}));
  byte[] large=ImageMaskEngine.polygon(4096,4096,new float[]{0,0,4096,0,4096,4096,0,4096},false,64,()->false);
  ok(large.length==16777216&&(large[0]&255)==255&&(large[large.length-1]&255)==255);
  float[] many=new float[1024];for(int k=0;k<512;k++){double angle=k*Math.PI/256;many[k*2]=(float)(100+90*Math.cos(angle));many[k*2+1]=(float)(100+90*Math.sin(angle));}
  ok((ImageMaskEngine.polygon(200,200,many,false,64,()->false)[100*200+100]&255)>0);
  reject(()->ImageMaskEngine.polygon(200,200,new float[1026],false,0,()->false));
  // Reference two-pass clamped box, including radius greater than image size.
  for(int r:new int[]{1,16,64}){byte[] actual=ImageMaskEngine.polygon(4,4,rect,false,r,()->false);int[] horizontal=new int[16];int span=2*r+1;
   for(int y=0;y<4;y++)for(int x=0;x<4;x++){int sum=0;for(int k=-r;k<=r;k++)sum+=m[y*4+Math.max(0,Math.min(3,x+k))]&255;horizontal[y*4+x]=(sum+span/2)/span;}
   for(int y=0;y<4;y++)for(int x=0;x<4;x++){int sum=0;for(int k=-r;k<=r;k++)sum+=horizontal[Math.max(0,Math.min(3,y+k))*4+x];ok((actual[y*4+x]&255)==(sum+span/2)/span);}
  }
  System.out.println("Polygon, 4K manual editor, feather and legacy protocol bounds checks passed");
 }
}
