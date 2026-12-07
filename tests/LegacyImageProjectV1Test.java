package com.sbr.avatar;
public final class LegacyImageProjectV1Test {
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(java.io.IOException expected){return;}throw new AssertionError("accepted invalid archive metadata");}
 public static void main(String[] args)throws Exception{
  for(int mode=0;mode<=2;mode++)LegacyImageProjectV1.validatePrompts(new float[]{0,0,7,7},new float[]{1,0},8,8,mode);
  LegacyImageProjectV1.validatePrompts(new float[0],new float[0],8,8,0);
  reject(()->LegacyImageProjectV1.validatePrompts(new float[]{8,0},new float[]{1},8,8,1));
  reject(()->LegacyImageProjectV1.validatePrompts(new float[]{0,0},new float[]{2},8,8,1));
  reject(()->LegacyImageProjectV1.validatePrompts(new float[66],new float[33],8,8,1));
  reject(()->LegacyImageProjectV1.validatePrompts(new float[]{Float.NaN,0},new float[]{1},8,8,1));
  reject(()->LegacyImageProjectV1.validatePrompts(new float[0],new float[0],8,8,3));
  System.out.println("LegacyImageProjectV1Test passed");
 }
}
