package com.sbr.avatar;
public final class ThumbnailKeyTest{
 public static void main(String[] args)throws Exception{
  String a=ThumbnailKey.of("{\"layers\":[]}"),b=ThumbnailKey.of("{\"layers\":[1]}");
  if(!ThumbnailKey.valid(a)||a.equals(b)||!a.equals(ThumbnailKey.of("{\"layers\":[]}")))throw new AssertionError("key");
  if(ThumbnailKey.valid("../x")||ThumbnailKey.valid(null)||ThumbnailKey.MAX_CACHE_BYTES!=6*1024*1024)throw new AssertionError("budget");
  java.nio.file.Path root=java.nio.file.Files.createTempDirectory("thumb-proof");
  try{
   for(int i=0;i<30;i++){
    java.io.File f=root.resolve(String.format("%064x.png",i)).toFile();
    try(java.io.RandomAccessFile out=new java.io.RandomAccessFile(f,"rw")){out.setLength(1024);}
    f.setLastModified(10000+i*1000);
   }
   ThumbnailKey.trim(root.toFile(),null);
   if(root.toFile().list().length!=30)throw new AssertionError("Artificial file count limit");
   java.nio.file.Path unknown=java.nio.file.Files.write(root.resolve("owner.txt"),new byte[]{1});
   java.io.File recent=root.resolve(String.format("%064x.png",0)).toFile();recent.setLastModified(1000000);
   java.io.File keep=null;
   for(int i=30;i<55;i++){
    keep=root.resolve(String.format("%064x.png",i)).toFile();
    try(java.io.RandomAccessFile out=new java.io.RandomAccessFile(keep,"rw")){out.setLength(ThumbnailKey.MAX_BYTES);}
    keep.setLastModified(200000+i*1000);
   }
   ThumbnailKey.trim(root.toFile(),keep);
   long sum=0;for(java.io.File f:root.toFile().listFiles())if(f.getName().endsWith(".png"))sum+=f.length();
   if(sum>ThumbnailKey.MAX_CACHE_BYTES||!keep.exists()||!recent.exists()||!java.nio.file.Files.exists(unknown))throw new AssertionError("Byte budget or LRU");
  }finally{try(java.util.stream.Stream<java.nio.file.Path> walk=java.nio.file.Files.walk(root)){for(java.nio.file.Path p:walk.sorted(java.util.Comparator.reverseOrder()).toArray(java.nio.file.Path[]::new))java.nio.file.Files.deleteIfExists(p);}}
  System.out.println("ThumbnailKeyTest passed");
 }
}
