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
  System.out.println("Hidden candidate adjacency, alpha preservation, bounds and cancellation passed");
 }
}
