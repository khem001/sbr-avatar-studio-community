package com.sbr.avatar;
public final class ThumbnailKeyTest{
 public static void main(String[] args)throws Exception{
  String a=ThumbnailKey.of("{\"layers\":[]}"),b=ThumbnailKey.of("{\"layers\":[1]}");
  if(!ThumbnailKey.valid(a)||a.equals(b)||!a.equals(ThumbnailKey.of("{\"layers\":[]}")))throw new AssertionError("key");
  if(ThumbnailKey.valid("../x")||ThumbnailKey.valid(null)||ThumbnailKey.MAX_FILES*ThumbnailKey.MAX_BYTES!=6*1024*1024)throw new AssertionError("budget");
  System.out.println("ThumbnailKeyTest passed");
 }
}
