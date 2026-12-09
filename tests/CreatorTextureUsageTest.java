package com.sbr.avatar;
public final class CreatorTextureUsageTest{
 static void ok(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args){
  String p=PngLayer.PREFIX;
  ok(CreatorTextureUsage.encodedPngBytes(p+"AA==")==1);
  ok(CreatorTextureUsage.encodedPngBytes(p+"AAA=")==2);
  ok(CreatorTextureUsage.encodedPngBytes(p+"AAAA")==3);
  ok(CreatorTextureUsage.encodedPngBytes(p+"A")==-1);
  ok(CreatorTextureUsage.encodedPngBytes("invalid")==-1);
  ok(CreatorTextureUsage.mib(1048576).equals("1.00"));
  ok(CreatorTextureUsage.modelSummary(100,1048576,2097152,true).contains("1.00/3.00"));
  ok(CreatorTextureUsage.modelSummary(100,0,0,false).contains("อย่างน้อย"));
  System.out.println("CreatorTextureUsageTest passed");
 }
}
