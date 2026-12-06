package com.sbr.avatar;
public final class HubBrushMathTest{
 public static void main(String[] args)throws Exception{
  byte[] a=HubBrushMath.stroke(10,10,new float[]{2.5f,2.5f,7.5f,2.5f},1,()->false);
  if(a[2*10+5]==0||a[8*10+5]!=0||HubBrushMath.pixel(123,456,a[25],false)!=0||HubBrushMath.pixel(123,456,a[25],true)!=456||HubBrushMath.pixel(123,456,a[85],false)!=123)throw new AssertionError();
  boolean rejected=false;try{HubBrushMath.stroke(10,10,new float[]{-1,0},1,()->false);}catch(Exception e){rejected=true;}if(!rejected)throw new AssertionError();
  System.out.println("Brush segment coverage, erase/restore and bounds");
 }
}
