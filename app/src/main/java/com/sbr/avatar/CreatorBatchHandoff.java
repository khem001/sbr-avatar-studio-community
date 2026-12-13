package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.UUID;
import java.util.function.BooleanSupplier;
/** Private single-use transport, not a model publication or remote permission. */
final class CreatorBatchHandoff {
 static final String TOKEN="guided_batch_token",SOURCE="guided_batch_source",MODEL_HASH="guided_model_sha256";
 static final long MAX=44L*1024*1024;
 static boolean validToken(String s){return s!=null&&s.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}");}
 static File file(File cache,String token)throws IOException{
  if(!validToken(token))throw new IOException("Invalid Creator handoff token");
  return new File(cache,"iki-guided-"+token+".json");
 }
 static void requireSource(String expected,String actual)throws IOException{
  if(!MeshRevision.validHash(expected)||!expected.equals(actual))throw new IOException("Creator source identity mismatch");
 }
 static void requireReceipt(String token,String source,String returnedToken,String returnedSource,String returnedHash)throws IOException{
  if(!validToken(token)||!token.equals(returnedToken)||!MeshRevision.validHash(returnedHash))throw new IOException("Creator result identity mismatch");
  requireSource(source,returnedSource);
 }
 static File verified(File cache,String token,String hash)throws Exception{
  File f=file(cache,token);
  if(!f.isFile()||f.length()<1||f.length()>MAX)throw new IOException("Creator handoff missing");
  requireSource(hash,MeshRevision.hashIkiSource(new FileInputStream(f)));return f;
 }
 static String stage(File cache,File input,String hash,BooleanSupplier cancel)throws Exception{
  if(!MeshRevision.validHash(hash)||!input.isFile()||input.length()<1||input.length()>MAX)throw new IOException("Creator source unavailable");
  if(cache.getUsableSpace()<MAX+128L*1024*1024)throw new IOException("Creator handoff storage budget");
  String token=UUID.randomUUID().toString();File dest=file(cache,token),tmp=File.createTempFile("iki-guided-stage-",".tmp",cache);
  boolean success=false;
  try{
   try(InputStream in=new BufferedInputStream(new FileInputStream(input));FileOutputStream out=new FileOutputStream(tmp)){
    byte[] b=new byte[65536];long total=0;int n;
    while((n=in.read(b))!=-1){check(cancel);if(n>MAX-total)throw new IOException("Creator source budget");out.write(b,0,n);total+=n;}
    out.getFD().sync();
   }
   requireSource(hash,MeshRevision.hashIkiSource(new FileInputStream(tmp)));check(cancel);
   Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
   success=true;return token;
  }finally{tmp.delete();if(!success)dest.delete();}
 }
 private static void check(BooleanSupplier cancel)throws InterruptedIOException{if(cancel.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled Creator handoff");}
}
