package com.sbr.avatar;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Dormant candidate upload engine: bounded immutable snapshot, one attempt, exact receipt. */
final class HubDirectUploadJob {
 static final String PNG="image/png",V2="application/zip";
 static final long MAX_ARCHIVE=24L*1048576,RESERVE=128L*1048576;
 private static final long STALE=86400000L;
 static final class Binding{
  final String id,hash,type;final long bytes;
  Binding(String id,String hash,String type,long bytes)throws IOException{
   long max=PNG.equals(type)?HubDirectPngResponse.MAX_BYTES:V2.equals(type)?MAX_ARCHIVE:0;
   if(id==null||!id.matches("[A-Za-z0-9_-]{1,100}")||!MeshRevision.validHash(hash)||bytes<1||bytes>max)throw new IOException("Upload identity");
   this.id=id;this.hash=hash;this.type=type;this.bytes=bytes;
  }
  boolean matches(Binding other){return other!=null&&id.equals(other.id)&&hash.equals(other.hash)&&type.equals(other.type)&&bytes==other.bytes;}
 }
 static final class Receipt{
  final Binding binding;final boolean stored;final String actualJson;
  Receipt(Binding binding,boolean stored){this(binding,stored,null);}
  Receipt(Binding binding,boolean stored,String actualJson){this.binding=binding;this.stored=stored;this.actualJson=actualJson;}
 }
 interface Source{InputStream open()throws Exception;}
 interface Validate{void check(File snapshot,Binding binding,BooleanSupplier permitted)throws Exception;}
 interface Transport{Receipt send(Binding binding,Body body,BooleanSupplier permitted)throws Exception;}
 interface Progress{void bytes(long sent,long total);}
 static void check(BooleanSupplier permitted)throws InterruptedIOException{
  if(permitted==null||!permitted.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Upload cancelled");
 }
 private static String hex(byte[] hash){StringBuilder s=new StringBuilder(64);for(byte b:hash)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
 private static void copy(InputStream in,OutputStream out,Binding binding,BooleanSupplier permit,Progress progress)throws Exception{
  if(in==null||out==null)throw new IOException("Upload stream");
  MessageDigest digest=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[65536];long total=0;
  while(total<binding.bytes){
   check(permit);int n=in.read(buffer,0,(int)Math.min(buffer.length,binding.bytes-total));check(permit);
   if(n<=0)throw new EOFException("Upload truncated");
   digest.update(buffer,0,n);out.write(buffer,0,n);total+=n;
   if(progress!=null)progress.bytes(total,binding.bytes);
  }
  check(permit);if(in.read()!=-1||!binding.hash.equals(hex(digest.digest())))throw new IOException("Upload content mismatch");check(permit);
 }
 /** Body may be consumed only once. Completion means exact bytes written, not a remote acknowledgement. */
 static final class Body{
  private final File snapshot;private final Binding binding;private final BooleanSupplier permit;private final Progress progress;
  private boolean used,complete;
  private Body(File snapshot,Binding binding,BooleanSupplier permit,Progress progress){this.snapshot=snapshot;this.binding=binding;this.permit=permit;this.progress=progress;}
  synchronized void writeTo(OutputStream out)throws Exception{
   if(used)throw new IOException("Upload already attempted");used=true;check(permit);
   try(InputStream in=new FileInputStream(snapshot)){copy(in,out,binding,permit,progress);}
   check(permit);complete=true;
  }
  synchronized boolean complete(){return complete;}
 }
 private static Path stage(File cache,long bytes)throws IOException{
  Path root=cache.getCanonicalFile().toPath().resolve("direct-upload-v1");Files.createDirectories(root);
  if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("Upload cache root");
  int count=0;long now=System.currentTimeMillis();
  try(DirectoryStream<Path> files=Files.newDirectoryStream(root)){
   for(Path f:files){
    if(++count>8)throw new IOException("Upload cache limit");
    if(f.getFileName().toString().matches("upload-[0-9]+\\.tmp")&&Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)&&now-Files.getLastModifiedTime(f,LinkOption.NOFOLLOW_LINKS).toMillis()>STALE)Files.deleteIfExists(f);
   }
  }
  try(DirectoryStream<Path> files=Files.newDirectoryStream(root)){if(files.iterator().hasNext())throw new IOException("Previous upload staging retained");}
  if(root.toFile().getUsableSpace()<RESERVE+bytes)throw new IOException("Upload storage reserve");
  return Files.createTempFile(root,"upload-",".tmp");
 }
 static Receipt run(File cache,Binding binding,Source source,Validate validator,Transport transport,Progress progress,BooleanSupplier permit)throws Exception{
  if(cache==null||binding==null||source==null||validator==null||transport==null)throw new IOException("Upload input");
  check(permit);if(!HubDirectTransferJob.acquire())throw new IOException("Direct transfer busy");
  Path snapshot=null;
  try{
   snapshot=stage(cache,binding.bytes);
   try(InputStream in=source.open();FileOutputStream out=new FileOutputStream(snapshot.toFile())){copy(in,out,binding,permit,null);out.getFD().sync();}
   check(permit);validator.check(snapshot.toFile(),binding,permit);check(permit);
   Body body=new Body(snapshot.toFile(),binding,permit,progress);
   Receipt receipt=transport.send(binding,body,permit);check(permit);
   if(!body.complete()||receipt==null||!receipt.stored||!binding.matches(receipt.binding))throw new IOException("Upload receipt mismatch");
   return receipt;
  }finally{try{if(snapshot!=null)Files.deleteIfExists(snapshot);}finally{HubDirectTransferJob.release();}}
 }
}
