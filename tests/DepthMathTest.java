package com.sbr.avatar;
import java.io.*;
import java.util.Arrays;
public class DepthMathTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  DepthMath.Fit fit=new DepthMath.Fit(200,100);ok(fit.w==518&&fit.h==259&&fit.y==129&&fit.x==0);
  ok(DepthMath.inputShape(new long[]{-1,3,-1,-1})&&!DepthMath.inputShape(new long[]{1,3,512,512}));
  ok(DepthMath.outputShape(new long[]{-1,-1,-1},true)&&!DepthMath.outputShape(new long[]{-1,518,518},false));
  float[] input=new float[3*DepthMath.N];DepthMath.rgb(input,0,0xffffffff);ok(Math.abs(input[0]-(1-.485)/.229)<.0001);DepthMath.rgb(input,0,0x00ffffff);ok(input[0]==0&&input[DepthMath.N]==0);
  float[] raw=new float[DepthMath.N];Arrays.fill(raw,10000);
  for(int y=0;y<fit.h;y++)for(int x=0;x<fit.w;x++)raw[(fit.y+y)*DepthMath.SIDE+x]=x;
  byte[] result=DepthMath.resize(raw,fit,200,100,()->false);ok(result.length==20000&&(result[0]&255)==0&&(result[199]&255)==255&&(result[100]&255)>100&&(result[100]&255)<150);
  DepthMath.Fit high=new DepthMath.Fit(4096,2048,true);
  ok(high.w==fit.w&&high.h==fit.h&&high.y==fit.y);
  byte[] projected=DepthMath.resize(raw,high,4096,2048,true,()->false);
  ok(projected.length==4096*2048&&(projected[0]&255)==0&&(projected[4095]&255)==255&&(projected[2048]&255)>100&&(projected[2048]&255)<150);
  try{new DepthMath.Fit(4096,2048);throw new AssertionError();}catch(IOException expected){}
  try{DepthMath.resize(raw,high,4096,2048,()->false);throw new AssertionError();}catch(IOException expected){}
  Arrays.fill(raw,1);try{DepthMath.resize(raw,fit,200,100,()->false);throw new AssertionError();}catch(IOException expected){}
  raw[0]=Float.NaN;try{DepthMath.resize(raw,fit,200,100,()->false);throw new AssertionError();}catch(IOException expected){}
  try{DepthMath.resize(raw,fit,200,100,()->true);throw new AssertionError();}catch(InterruptedIOException expected){}
  System.out.println("Depth fixed square contract, crop alignment, normalization and cancellation passed");
 }
}
