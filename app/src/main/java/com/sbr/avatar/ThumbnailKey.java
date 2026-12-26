package com.sbr.avatar;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
final class ThumbnailKey {
 static final int MAX_BYTES=256*1024,SIDE=256;
 // Preserve the old 24 * 256 KiB maximum, but charge actual file bytes.
 static final long MAX_CACHE_BYTES=6L*1024*1024;
 private ThumbnailKey(){}
 /** Derived cache only. Preserve unknown files and symlinks. */
 static void trim(java.io.File root,java.io.File keep)throws java.io.IOException{
  java.io.File[] entries=root.listFiles((d,n)->n.endsWith(".png")&&valid(n.substring(0,n.length()-4)));
  if(entries==null)return;
  java.util.ArrayList<java.io.File> owned=new java.util.ArrayList<>();long total=0;
  for(java.io.File f:entries)if(java.nio.file.Files.isRegularFile(f.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)){
   owned.add(f);total+=f.length();
  }
  if(total<=MAX_CACHE_BYTES)return;
  owned.sort(java.util.Comparator.comparingLong(java.io.File::lastModified).thenComparing(java.io.File::getName));
  for(java.io.File f:owned){
   if(total<=MAX_CACHE_BYTES)break;
   if(f.equals(keep))continue;
   long bytes=f.length();if(java.nio.file.Files.deleteIfExists(f.toPath()))total-=bytes;
  }
 }
 static String ofIki(String modelHash)throws Exception{
  if(!valid(modelHash))throw new java.io.IOException("Invalid Iki model hash");
  byte[] digest=MessageDigest.getInstance("SHA-256").digest(("sbr-iki-neutral-v1\n"+modelHash).getBytes(StandardCharsets.UTF_8));
  StringBuilder s=new StringBuilder(64);for(byte b:digest){int n=b&255;s.append(Character.forDigit(n>>>4,16)).append(Character.forDigit(n&15,16));}return s.toString();
 }
 static boolean valid(String key){return key!=null&&key.matches("[0-9a-f]{64}");}
}
