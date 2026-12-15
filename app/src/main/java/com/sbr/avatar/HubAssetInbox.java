package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Private bounded content-addressed PNG staging. No arbitrary file names or URLs. */
final class HubAssetInbox {
 static final int CHUNK=4500, MAX_FILES=128, MAX_BYTES=PngLayer.MAX_BYTES;
 static final long RESERVE=128L*1024*1024,GLOBAL_MAX=256L*1024*1024;
 private static final Object LOCK=new Object();
 private final File root;
 HubAssetInbox(File parent,String installation)throws Exception{
  if(!HubBootstrap.identifier(installation))throw new IOException("Installation");
  root=new File(parent,MeshRevision.hash(installation));if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Asset inbox");
 }
 private File file(String hash,String suffix)throws IOException{
  if(!MeshRevision.validHash(hash))throw new IOException("Asset hash");
  return new File(root,hash+suffix);
 }
 private void check(BooleanSupplier permitted)throws IOException{if(!permitted.getAsBoolean())throw new InterruptedIOException("Permission");}
 private byte[] read(File f)throws Exception{
  if(!f.isFile()||f.length()<1||f.length()>MAX_BYTES)throw new IOException("Asset missing or size");
  return Files.readAllBytes(f.toPath());
 }
 private boolean ready(File f,String hash,int size)throws Exception{
  if(!f.isFile())return false;byte[] b=read(f);
  if(b.length!=size||!MeshRevision.hash(new ByteArrayInputStream(b)).equals(hash))throw new IOException("Asset integrity");
  PngLayer.inspect(b);return true;
 }
 JSONObject append(String hash,int total,int offset,String encoded,BooleanSupplier permitted)throws Exception{synchronized(LOCK){
  check(permitted);if(total<1||total>MAX_BYTES||offset<0||offset>=total||encoded==null||encoded.length()>((CHUNK+2)/3)*4)throw new IOException("Chunk bounds");
  byte[] bytes=Base64.getDecoder().decode(encoded);if(bytes.length<1||bytes.length>CHUNK||offset+bytes.length>total||!encoded.equals(Base64.getEncoder().encodeToString(bytes)))throw new IOException("Chunk encoding");
  return appendBytes(hash,total,offset,bytes,permitted,null);
 }}
 /** Candidate local raw-byte ingestion; not a queue operation or network endpoint.
  * Caller must authenticate and validate the complete HTTP response before supplying bytes.
  * Decoder is mandatory for direct ingress; caller must supply the native PNG decoder.
  */
 interface PngDecoder {void validate(byte[] png)throws Exception;}
 JSONObject acceptDirectRange(String hash,int total,int offset,byte[] bytes,BooleanSupplier permitted,PngDecoder decoder)throws Exception{synchronized(LOCK){
  check(permitted);
  if(decoder==null||total<1||total>MAX_BYTES||offset<0||offset>=total||bytes==null||bytes.length<1||bytes.length>total-offset)throw new IOException("Direct range bounds");
  return appendBytes(hash,total,offset,bytes,permitted,decoder);
 }}
 /** Future authenticated HTTP caller supplies expected metadata, a bounded body and a real decoder.
  * A partial/invalid HTTP response is never appended; earlier verified ranges remain resumable.
  */
 JSONObject receiveDirectResponse(String hash,HubDirectPngResponse.Range range,int status,String type,String encoding,String length,String contentRange,String etag,String expectedEtag,InputStream body,BooleanSupplier permitted,PngDecoder decoder)throws Exception{
  if(body==null)throw new IOException("Missing direct body");
  try{
   check(permitted);if(decoder==null||!MeshRevision.validHash(hash))throw new IOException("Direct identity");
   HubDirectPngResponse.validate(range,status,type,encoding,length,contentRange,etag,expectedEtag);
  }catch(Exception e){try{body.close();}catch(IOException close){e.addSuppressed(close);}throw e;}
  byte[] bytes=HubDirectPngResponse.read(range,body,permitted);
  return acceptDirectRange(hash,range.total,range.start,bytes,permitted,decoder);
 }
 private JSONObject appendBytes(String hash,int total,int offset,byte[] bytes,BooleanSupplier permitted,PngDecoder decoder)throws Exception{
  File dest=file(hash,".png"),stage=file(hash,".part");
  if(ready(dest,hash,total)){if(decoder!=null)decoder.validate(read(dest));check(permitted);return progress(hash,total,total,true);}
  // Expire abandoned transfers; never evict finished assets silently.
  File[] parts=root.listFiles((dir,n)->n.endsWith(".part"));if(parts!=null)for(File old:parts)if(System.currentTimeMillis()-old.lastModified()>86400000L)Files.deleteIfExists(old.toPath());
  File[] files=root.listFiles((dir,n)->n.endsWith(".png")||n.endsWith(".part"));
  if(!stage.exists()&&files!=null&&files.length>=MAX_FILES)throw new IOException("Asset inbox full");
  if(offset>stage.length())throw new IOException("Chunk gap");
  long extra=Math.max(0L,offset+bytes.length-stage.length());if(extra>0&&(root.getUsableSpace()<RESERVE+extra||used(root.getParentFile())>GLOBAL_MAX-extra))throw new IOException("Asset storage budget");
  try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.INBOX_WRITE)){
  try(RandomAccessFile out=new RandomAccessFile(stage,"rw")){
   long before=out.length();if(before>total)throw new IOException("Size conflict");
   int overlap=(int)Math.min(bytes.length,before-offset);
   out.seek(offset);for(int i=0;i<overlap;i++)if(out.read()!= (bytes[i]&255))throw new IOException("Chunk conflict");
   check(permitted);
   if(overlap<bytes.length){out.seek(offset+overlap);out.write(bytes,overlap,bytes.length-overlap);out.getFD().sync();}
  }
  span.bytes(bytes.length);span.ok();}
  int current=(int)stage.length();
  if(current==total){
   byte[] data=read(stage);
   try{
    try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.INBOX_HASH)){if(!MeshRevision.hash(new ByteArrayInputStream(data)).equals(hash))throw new IOException("Asset hash mismatch");span.bytes(data.length);span.ok();}
    try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.PNG_DECODE)){PngLayer.inspect(data);if(decoder!=null)decoder.validate(data);span.ok();}
   }catch(Exception e){Files.deleteIfExists(stage.toPath());throw e;}
   try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.INBOX_COMMIT)){check(permitted);Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);span.ok();}
   return progress(hash,total,total,true);
  }
  return progress(hash,total,current,false);
 }
 private static long used(File parent)throws IOException{
  long total=0;File[] dirs=parent.listFiles();if(dirs==null)return 0;for(File dir:dirs)if(dir.isDirectory()&&MeshRevision.validHash(dir.getName())&&dir.getCanonicalFile().getParentFile().equals(parent.getCanonicalFile())){File[] files=dir.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.(png|part)"));if(files!=null)for(File f:files)if(f.isFile())total+=f.length();}return total;
 }
 /** Read-only usage of the actual current inbox; no listing of user filenames. */
 JSONObject inventory(BooleanSupplier permitted)throws Exception{synchronized(LOCK){
  check(permitted);File[] files=root.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.(png|part)"));
  if(files==null)throw new IOException("Inbox inventory unavailable");
  int ready=0,partial=0;long bytes=0;
  for(File f:files){check(permitted);if(f.isFile()){if(f.getName().endsWith(".png"))ready++;else partial++;bytes+=f.length();}}
  long total=used(root.getParentFile());check(permitted);
  return new JSONObject().put("ready_files",ready).put("partial_files",partial).put("file_limit",MAX_FILES).put("installation_bytes",bytes)
    .put("global_bytes",total).put("global_limit_bytes",GLOBAL_MAX).put("free_bytes",root.getUsableSpace()).put("reserve_bytes",RESERVE);
 }}
 JSONObject release(String hash,BooleanSupplier permitted)throws Exception{synchronized(LOCK){check(permitted);boolean removed=Files.deleteIfExists(file(hash,".part").toPath());check(permitted);removed=Files.deleteIfExists(file(hash,".png").toPath())||removed;return new JSONObject().put("sha256",hash).put("released",true).put("removed",removed);}}
 static void clearAll(File parent)throws IOException{synchronized(LOCK){File[] dirs=parent.listFiles();if(dirs==null)return;for(File dir:dirs)if(dir.isDirectory()&&MeshRevision.validHash(dir.getName())&&dir.getCanonicalFile().getParentFile().equals(parent.getCanonicalFile())){File[] files=dir.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.(png|part)"));if(files!=null)for(File file:files)Files.deleteIfExists(file.toPath());dir.delete();}}}
 static JSONObject progress(String hash,int total,int next,boolean ready)throws Exception{return new JSONObject().put("sha256",hash).put("total_bytes",total).put("next_offset",next).put("ready",ready);}
 String png(String hash,BooleanSupplier permitted)throws Exception{synchronized(LOCK){
  check(permitted);byte[] b=read(file(hash,".png"));if(!hash.equals(MeshRevision.hash(new ByteArrayInputStream(b))))throw new IOException("Asset integrity");PngLayer.inspect(b);return PngLayer.PREFIX+Base64.getEncoder().encodeToString(b);
 }}
 /** Local candidate only: assemble immutable ready assets without new network commands. */
 void writeIkiBundle(File destination,Map<String,String> manifest,BooleanSupplier permitted)throws Exception{synchronized(LOCK){
  check(permitted);IkiLayerBundle.write(destination,manifest,hash->{check(permitted);return read(file(hash,".png"));},permitted);
 }}
 /** Assemble verified inbox bytes with explicit original-canvas frames. */
 void writeIkiFramedBundle(File destination,IkiLayerBundle.Framed manifest,BooleanSupplier permitted)throws Exception{synchronized(LOCK){
  check(permitted);IkiLayerBundle.writeFramed(destination,manifest,hash->{check(permitted);return read(file(hash,".png"));},permitted);
 }}
 /** Revalidate a ready asset (including decode) before skipping network; never trust status alone. */
 JSONObject directStatus(String hash,int total,BooleanSupplier permitted,PngDecoder decoder)throws Exception{synchronized(LOCK){
  check(permitted);if(decoder==null||total<1||total>MAX_BYTES)throw new IOException("Direct status bounds");
  File dest=file(hash,".png"),stage=file(hash,".part");
  if(ready(dest,hash,total)){decoder.validate(read(dest));check(permitted);return progress(hash,total,total,true);}
  if(stage.isFile()&&System.currentTimeMillis()-stage.lastModified()>86400000L){check(permitted);Files.deleteIfExists(stage.toPath());}
  long n=stage.length();if(n>total)throw new IOException("Size conflict");
  // A full staged file may remain after interruption before atomic commit.
  if(n==total){byte[] data=read(stage);try{if(!MeshRevision.hash(new ByteArrayInputStream(data)).equals(hash))throw new IOException("Asset hash mismatch");PngLayer.inspect(data);decoder.validate(data);}catch(Exception e){Files.deleteIfExists(stage.toPath());throw e;}
   check(permitted);Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);return progress(hash,total,total,true);}
  check(permitted);return progress(hash,total,(int)n,false);
 }}
 JSONObject status(String hash,int total)throws Exception{synchronized(LOCK){if(total<1||total>MAX_BYTES)throw new IOException("Size");File done=file(hash,".png");if(ready(done,hash,total))return progress(hash,total,total,true);long n=file(hash,".part").length();if(n>total)throw new IOException("Size conflict");return progress(hash,total,(int)n,false);}}
}
