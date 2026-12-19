package com.sbr.avatar;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.function.BooleanSupplier;

/** Read-only local byte inventory. No file content, names, credentials or network access. */
final class LocalStorageInventory {
 static final String[] ROOTS={"models","creator-projects-v1","rig-drafts-v1","connect-assets-v1","diagnostics-v1","rig-texture-projects-v2","iki-source-v1","iki-rig-draft-v1","layer-batch-recovery-v1","layer-extension-recovery-v1"};
 // Explicit, cancellable inventory: no global entry quota across roots.
 static final int MAX_DEPTH=12;
 static final class Snapshot {
  final long[] bytes=new long[ROOTS.length];
  final boolean[] complete=new boolean[ROOTS.length];
  final long free;
  long visited;
  Snapshot(long free){this.free=free;}
 }
 static Snapshot scan(File files,BooleanSupplier stop)throws IOException{
  Path root=files.getCanonicalFile().toPath();
  Snapshot s=new Snapshot(files.getUsableSpace());
  for(int i=0;i<ROOTS.length;i++){
   check(stop);
   Path dir=root.resolve(ROOTS[i]);
   try{
    BasicFileAttributes a=Files.readAttributes(dir,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
    if(!a.isDirectory()||a.isSymbolicLink()){s.complete[i]=false;continue;}
    s.complete[i]=walk(dir,0,i,s,stop);
   }catch(NoSuchFileException e){s.complete[i]=true;}
   catch(InterruptedIOException e){throw e;}
   catch(IOException|SecurityException e){s.complete[i]=false;}
  }
  return s;
 }
 private static void check(BooleanSupplier stop)throws InterruptedIOException{
  if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
 }
 private static boolean walk(Path dir,int depth,int i,Snapshot s,BooleanSupplier stop)throws IOException{
  if(depth>=MAX_DEPTH)return false;
  boolean complete=true;
  try(DirectoryStream<Path> children=Files.newDirectoryStream(dir)){
   for(Path child:children){
    check(stop);
    s.visited++;
    try{
     BasicFileAttributes a=Files.readAttributes(child,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
     if(a.isSymbolicLink()){complete=false;continue;}
     if(a.isDirectory()){if(!walk(child,depth+1,i,s,stop))complete=false;}
     else if(a.isRegularFile()){long n=a.size();if(n<0||s.bytes[i]>Long.MAX_VALUE-n)return false;s.bytes[i]+=n;}
     else complete=false;
    }catch(InterruptedIOException e){throw e;}
    catch(IOException|SecurityException e){complete=false;}
   }
  }catch(DirectoryIteratorException e){return false;}
  return complete;
 }
}
