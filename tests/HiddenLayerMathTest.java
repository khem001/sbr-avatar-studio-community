package com.sbr.avatar;
import java.io.*;
import java.util.Arrays;
public class HiddenLayerMathTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  int w=20,h=20;byte[] a=new byte[w*h],b=new byte[w*h];
  for(int y=5;y<15;y++){Arrays.fill(a,y*w+5,y*w+12,(byte)255);Arrays.fill(b,y*w+11,y*w+16,(byte)255);}
  a[10*w+12]=1;
  byte[] hole=HiddenLayerMath.candidate(a,b,w,h,2,()->false);
  ok(HiddenLayerMath.count(hole)==19&&(hole[10*w+12]&255)==0&&(hole[10*w+13]&255)==255&&(hole[10*w+14]&255)==0);
  // A nearby but detached occluder must not be filled across a blank gap.
  byte[] islands=new byte[w*h];
  for(int y=5;y<15;y++){islands[y*w+12]=(byte)255;islands[y*w+14]=(byte)255;}
  byte[] connected=HiddenLayerMath.candidate(a,islands,w,h,3,()->false);
  ok(HiddenLayerMath.count(connected)==9);
  for(int y=5;y<15;y++)ok(connected[y*w+14]==0);
  HiddenLayerMath.verifyRow(new int[]{0xff112233,0},new int[]{0xff112233,0xffaabbcc},new byte[]{0,(byte)255},0);
  try{HiddenLayerMath.verifyRow(new int[]{0xff112233,0},new int[]{0xff112234,0xffaabbcc},new byte[]{0,(byte)255},0);throw new AssertionError();}catch(IOException expected){}
  try{HiddenLayerMath.candidate(a,new byte[w*h],w,h,2,()->false);throw new AssertionError();}catch(IOException expected){}
  try{HiddenLayerMath.candidate(a,b,w,h,2,()->true);throw new AssertionError();}catch(InterruptedIOException expected){}
  // Local repair must keep absolute offsets, every selected pixel and
  // enough context. Small images and widely separated holes stay full-size.
  int cw=512,ch=384;byte[] full=new byte[cw*ch];
  for(int y=150;y<160;y++)Arrays.fill(full,y*cw+200,y*cw+220,(byte)255);
  int[] region=HiddenLayerMath.inferenceRegion(full,cw,ch,()->false);
  ok(Arrays.equals(region,new int[]{104,54,316,256}));
  byte[] local=HiddenLayerMath.regionMask(full,cw,ch,region,()->false);
  int rw=region[2]-region[0],rh=region[3]-region[1];
  ok(local.length==rw*rh&&HiddenLayerMath.count(local)==200);
  for(int y=0;y<rh;y++)for(int x=0;x<rw;x++)ok(local[y*rw+x]==full[(y+region[1])*cw+x+region[0]]);
  ok(Arrays.equals(HiddenLayerMath.inferenceRegion(hole,w,h,()->false),new int[]{0,0,w,h}));
  full[0]=(byte)255;full[full.length-1]=(byte)255;
  ok(Arrays.equals(HiddenLayerMath.inferenceRegion(full,cw,ch,()->false),new int[]{0,0,cw,ch}));
  byte[] edge=new byte[cw*ch];edge[0]=(byte)255;
  int[] edgeRegion=HiddenLayerMath.inferenceRegion(edge,cw,ch,()->false);
  ok(Arrays.equals(edgeRegion,new int[]{0,0,97,97}));
  ok(HiddenLayerMath.count(HiddenLayerMath.regionMask(edge,cw,ch,edgeRegion,()->false))==1);
  try{HiddenLayerMath.inferenceRegion(new byte[cw*ch],cw,ch,()->false);throw new AssertionError();}catch(IOException expected){}
  try{HiddenLayerMath.inferenceRegion(full,cw,ch,()->true);throw new AssertionError();}catch(InterruptedIOException expected){}
  System.out.println("Hidden candidate adjacency, alpha preservation, contextual inference regions, bounds and cancellation passed");
 }
}
