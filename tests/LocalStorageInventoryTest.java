package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.Comparator;
public final class LocalStorageInventoryTest {
 static void ok(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  Path root=Files.createTempDirectory("sbr-inventory");
  try{
   Files.createDirectories(root.resolve("models"));Files.write(root.resolve("models/a"),new byte[21]);
   Files.createDirectories(root.resolve("creator-projects-v1/p"));Files.write(root.resolve("creator-projects-v1/p/r.zip"),new byte[31]);
   Files.createDirectories(root.resolve("connect-assets-v1/p"));Files.write(root.resolve("connect-assets-v1/p/x.part"),new byte[7]);
   Files.createDirectories(root.resolve("private"));Files.write(root.resolve("private/credential"),new byte[80]);
   Files.createDirectories(root.resolve("rig-texture-projects-v2/p"));Files.write(root.resolve("rig-texture-projects-v2/p/r.zip"),new byte[51]);
   for(int i=6;i<LocalStorageInventory.ROOTS.length;i++){Path folder=root.resolve(LocalStorageInventory.ROOTS[i]);Files.createDirectories(folder);Files.write(folder.resolve("data"),new byte[i]);}
   LocalStorageInventory.Snapshot s=LocalStorageInventory.scan(root.toFile(),()->false);
   ok(s.bytes[0]==21&&s.bytes[1]==31&&s.bytes[2]==0&&s.bytes[3]==7&&s.bytes[4]==0&&s.bytes[5]==51);
   for(int i=6;i<s.bytes.length;i++)ok(s.bytes[i]==i);
   for(boolean b:s.complete)ok(b);
   Files.createSymbolicLink(root.resolve("models/link"),root.resolve("private"));
   s=LocalStorageInventory.scan(root.toFile(),()->false);ok(s.bytes[0]==21&&!s.complete[0]);
   try{LocalStorageInventory.scan(root.toFile(),()->true);throw new AssertionError();}catch(InterruptedIOException expected){}
   ok(Files.size(root.resolve("private/credential"))==80);
   // A large first root must not truncate its own total or later roots.
   Files.delete(root.resolve("models/link"));
   for(int i=0;i<20001;i++)Files.write(root.resolve("models/m-"+i),new byte[]{1});
   s=LocalStorageInventory.scan(root.toFile(),()->false);
   ok(s.bytes[0]==20022&&s.complete[0]&&s.bytes[1]==31&&s.complete[1]&&s.complete[s.complete.length-1]&&s.visited>20000);
   java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
   try{LocalStorageInventory.scan(root.toFile(),()->checks.incrementAndGet()>100);throw new AssertionError("scan did not cancel");}catch(InterruptedIOException expected){}
   System.out.println("LocalStorageInventoryTest passed");
  }finally{try(java.util.stream.Stream<Path> files=Files.walk(root)){for(Path x:(Iterable<Path>)files.sorted(Comparator.reverseOrder())::iterator)Files.delete(x);}}
 }
}
