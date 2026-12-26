package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Private bounded content-addressed PNG staging. No arbitrary file names or URLs. */
final class HubAssetInbox {
 static final int CHUNK=4500, MAX_FILES=128, MAX_BYTES=PngLayer.MAX_BYTES, STATUS_BATCH_MAX=32;
 static final long RESERVE=128L*1024*1024,GLOBAL_MAX=256L*1024*1024;
 private static final Object LOCK=new Object();
 private final File root;private final boolean diskCapacity;
 HubAssetInbox(File parent,String installation)throws Exception{this(parent,installation,false);}
 HubAssetInbox(File parent,String installation,boolean diskCapacity)throws Exception{
  this.diskCapacity=diskCapacity;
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
 // Decode the exact byte array whose hash was verified, not a second disk read.
 private byte[] verifiedBytes(File f,String hash,int size)throws Exception{
  if(!f.isFile())return null;byte[] b=read(f);
  if(b.length!=size||!MeshRevision.hash(new ByteArrayInputStream(b)).equals(hash))throw new IOException("Asset integrity");
  PngLayer.inspect(b);return b;
 }
 private boolean ready(File f,String hash,int size)throws Exception{return verifiedBytes(f,hash,size)!=null;}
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
  byte[] existing=verifiedBytes(dest,hash,total);
  if(existing!=null){if(decoder!=null)decoder.validate(existing);check(permitted);return progress(hash,total,total,true);}
  // Recheck the specific partial, not the entire directory on each chunk.
  // Expired unverified partials may be removed; verified PNGs never auto-evict.
  if(stage.isFile()&&System.currentTimeMillis()-stage.lastModified()>86400000L){check(permitted);Files.deleteIfExists(stage.toPath());}
  if(!diskCapacity&&!stage.exists()){
   int count=0;try(DirectoryStream<Path> files=Files.newDirectoryStream(root.toPath())){for(Path path:files){
    String n=path.getFileName().toString();if(!n.matches("[a-f0-9]{64}\\.(png|part)"))continue;
    if(n.endsWith(".part")&&System.currentTimeMillis()-Files.getLastModifiedTime(path,LinkOption.NOFOLLOW_LINKS).toMillis()>86400000L){check(permitted);Files.deleteIfExists(path);continue;}
    count++;
   }}
   if(count>=MAX_FILES)throw new IOException("Asset inbox full");
  }
  if(offset>stage.length())throw new IOException("Chunk gap");
  long extra=Math.max(0L,offset+bytes.length-stage.length());
  if(extra>0&&(root.getUsableSpace()<RESERVE+extra||!diskCapacity&&used(root.getParentFile())>GLOBAL_MAX-extra))throw new IOException("Asset storage budget");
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
  long total=0;try(DirectoryStream<Path> dirs=Files.newDirectoryStream(parent.toPath())){for(Path dir:dirs){
   if(!MeshRevision.validHash(dir.getFileName().toString())||!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))continue;
   try(DirectoryStream<Path> files=Files.newDirectoryStream(dir)){for(Path f:files)if(f.getFileName().toString().matches("[a-f0-9]{64}\\.(png|part)")&&Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS))total+=Files.size(f);}
  }}return total;
 }
 /** Read-only usage of the actual current inbox; no listing of user filenames. */
 JSONObject inventory(BooleanSupplier permitted)throws Exception{synchronized(LOCK){
  check(permitted);int ready=0,partial=0;long bytes=0;
  try(DirectoryStream<Path> files=Files.newDirectoryStream(root.toPath())){for(Path f:files){check(permitted);String name=f.getFileName().toString();if(name.matches("[a-f0-9]{64}\\.(png|part)")&&Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)){if(name.endsWith(".png"))ready++;else partial++;bytes+=Files.size(f);}}}
  long total=used(root.getParentFile()),free=root.getUsableSpace();check(permitted);
  return new JSONObject().put("ready_files",ready).put("partial_files",partial).put("file_limit",diskCapacity?Integer.MAX_VALUE:MAX_FILES).put("installation_bytes",bytes)
    .put("global_bytes",total).put("global_limit_bytes",diskCapacity?diskLimit(total,free):GLOBAL_MAX).put("free_bytes",free).put("reserve_bytes",RESERVE);
 }}
 // Capacity is a point-in-time upper bound on additional bytes in the same
 // filesystem. Both inbox and source share free space; never add the limits.
 static long diskLimit(long used,long free){return Math.min(9007199254740991L,used+Math.max(0L,free-RESERVE));}
 JSONObject release(String hash,BooleanSupplier permitted)throws Exception{synchronized(LOCK){check(permitted);boolean removed=Files.deleteIfExists(file(hash,".part").toPath());check(permitted);removed=Files.deleteIfExists(file(hash,".png").toPath())||removed;return new JSONObject().put("sha256",hash).put("released",true).put("removed",removed);}}
 static void clearAll(File parent)throws IOException{synchronized(LOCK){File[] dirs=parent.listFiles();if(dirs==null)return;for(File dir:dirs)if(dir.isDirectory()&&MeshRevision.validHash(dir.getName())&&dir.getCanonicalFile().getParentFile().equals(parent.getCanonicalFile())){File[] files=dir.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.(png|part)"));if(files!=null)for(File file:files)Files.deleteIfExists(file.toPath());dir.delete();}}}
 static JSONObject progress(String hash,int total,int next,boolean ready)throws Exception{return new JSONObject().put("sha256",hash).put("total_bytes",total).put("next_offset",next).put("ready",ready);}
 byte[] verifiedPngBytes(String hash,BooleanSupplier permitted)throws Exception{synchronized(LOCK){
  check(permitted);byte[] b=read(file(hash,".png"));if(!hash.equals(MeshRevision.hash(new ByteArrayInputStream(b))))throw new IOException("Asset integrity");PngLayer.inspect(b);check(permitted);return b;
 }}
 String png(String hash,BooleanSupplier permitted)throws Exception{return PngLayer.PREFIX+Base64.getEncoder().encodeToString(verifiedPngBytes(hash,permitted));}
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
  byte[] existing=verifiedBytes(dest,hash,total);
  if(existing!=null){decoder.validate(existing);check(permitted);return progress(hash,total,total,true);}
  if(stage.isFile()&&System.currentTimeMillis()-stage.lastModified()>86400000L){check(permitted);Files.deleteIfExists(stage.toPath());}
  long n=stage.length();if(n>total)throw new IOException("Size conflict");
  // A full staged file may remain after interruption before atomic commit.
  if(n==total){byte[] data=read(stage);try{if(!MeshRevision.hash(new ByteArrayInputStream(data)).equals(hash))throw new IOException("Asset hash mismatch");PngLayer.inspect(data);decoder.validate(data);}catch(Exception e){Files.deleteIfExists(stage.toPath());throw e;}
   check(permitted);Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);return progress(hash,total,total,true);}
  check(permitted);return progress(hash,total,(int)n,false);
 }}
 /** Validate all requested identities before touching any files. No discovery
  * of unrelated assets, no automatic cleanup or transfer admission. */
 static void validateStatusBatch(JSONArray assets)throws Exception{
  if(assets.length()<1||assets.length()>STATUS_BATCH_MAX)throw new IOException("Inbox batch count");
  Set<String> seen=new HashSet<>();
  for(int n=0;n<assets.length();n++){
   JSONObject row=assets.getJSONObject(n);HubLocalCommands.keys(row,"sha256","total_bytes");
   Object hash=row.get("sha256"),size=row.get("total_bytes");
   if(!(hash instanceof String)||!MeshRevision.validHash((String)hash)||!seen.add((String)hash)||!(size instanceof Integer)||((Integer)size)<1||((Integer)size)>MAX_BYTES)throw new IOException("Inbox batch identity");
  }
 }
 /** Report a point-in-time, installation-scoped snapshot. A partial file
  * is not evidence of valid content, even if its length equals the total.
  * Direct ingress still verifies original metadata, ranges, hash and PNG. */
 JSONObject statusBatch(JSONArray assets,BooleanSupplier permitted,PngDecoder decoder,java.util.function.IntConsumer progress)throws Exception{synchronized(LOCK){
  check(permitted);validateStatusBatch(assets);if(decoder==null)throw new IOException("Inbox decoder required");
  JSONArray rows=new JSONArray();int ready=0,missing=0,partial=0,finalize=0,blocked=0;long readyBytes=0,totalBytes=0;
  for(int n=0;n<assets.length();n++){
   check(permitted);JSONObject asset=assets.getJSONObject(n);String hash=asset.getString("sha256");int total=asset.getInt("total_bytes");totalBytes+=total;
   JSONObject row=new JSONObject().put("sha256",hash).put("total_bytes",total);
   try{
    File done=file(hash,".png"),stage=file(hash,".part");
    if(!Files.notExists(done.toPath(),LinkOption.NOFOLLOW_LINKS)){
     if(!Files.isRegularFile(done.toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Asset path");
     byte[] bytes=verifiedBytes(done,hash,total);if(bytes==null)throw new IOException("Asset unavailable");
     decoder.validate(bytes);check(permitted);
     row.put("status","ready").put("next_offset",total);ready++;readyBytes+=total;
    }else if(Files.notExists(stage.toPath(),LinkOption.NOFOLLOW_LINKS)){
     row.put("status","missing").put("next_offset",0);missing++;
    }else{
     if(!Files.isRegularFile(stage.toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Asset path");
     long length=Files.size(stage.toPath());
     if(length>total)throw new IOException("Size conflict");
     if(System.currentTimeMillis()-Files.getLastModifiedTime(stage.toPath(),LinkOption.NOFOLLOW_LINKS).toMillis()>86400000L){
      row.put("status","expired_partial");blocked++;
     }else if(length==total){row.put("status","needs_finalize").put("next_offset",total);finalize++;}
     else{row.put("status","partial").put("next_offset",length);partial++;}
    }
   }catch(InterruptedIOException cancelled){throw cancelled;}
   catch(Exception invalid){check(permitted);row.put("status","blocked").put("error","inbox_unverified");blocked++;}
   check(permitted);rows.put(row);if(progress!=null)progress.accept(n+1);
  }
  check(permitted);
  return new JSONObject().put("inbox_batch_protocol",HubLocalCommands.INBOX_BATCH_PROTOCOL).put("assets",rows).put("total",assets.length()).put("ready",ready).put("missing",missing).put("partial",partial).put("needs_finalize",finalize).put("blocked",blocked).put("ready_bytes",readyBytes).put("total_bytes",totalBytes).put("all_ready",ready==assets.length()).put("transfer_authorized",false);
 }}
 JSONObject status(String hash,int total)throws Exception{synchronized(LOCK){if(total<1||total>MAX_BYTES)throw new IOException("Size");File done=file(hash,".png");if(ready(done,hash,total))return progress(hash,total,total,true);long n=file(hash,".part").length();if(n>total)throw new IOException("Size conflict");return progress(hash,total,(int)n,false);}}
}
