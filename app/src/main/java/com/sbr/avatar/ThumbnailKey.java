package com.sbr.avatar;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
final class ThumbnailKey {
 static final int MAX_FILES=24,MAX_BYTES=256*1024,SIDE=256;
 private ThumbnailKey(){}
 static String of(String normalizedMesh)throws Exception{
  byte[] digest=MessageDigest.getInstance("SHA-256").digest(("sbr-neutral-v1\n"+normalizedMesh).getBytes(StandardCharsets.UTF_8));
  StringBuilder s=new StringBuilder(64);for(byte b:digest){int n=b&255;s.append(Character.forDigit(n>>>4,16)).append(Character.forDigit(n&15,16));}return s.toString();
 }
 static boolean valid(String key){return key!=null&&key.matches("[0-9a-f]{64}");}
}
