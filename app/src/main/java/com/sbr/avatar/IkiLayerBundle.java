package com.sbr.avatar;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Bounded local handoff for already aligned PNGs. No new transport or rig engine. */
final class IkiLayerBundle {
 static final long MAX=44L*1024*1024,PIXELS=32_000_000L;
 interface Reader{byte[] read(String hash)throws Exception;}
 static void write(File destination,Map<String,String> manifest,Reader reader,BooleanSupplier allowed)throws Exception{
  write(destination,manifest,reader,allowed,false);
 }
 // Only the local batch path can explicitly request the larger envelope.
 // Remote callers retain the original pixel budget.
 static void write(File destination,Map<String,String> manifest,Reader reader,BooleanSupplier allowed,boolean high)throws Exception{
  if(manifest==null||manifest.isEmpty()||manifest.size()>32||!allowed.getAsBoolean())throw new IOException("Layer count or permission");
  File dir=destination.getAbsoluteFile().getParentFile();
  if(!dir.isDirectory()||dir.getUsableSpace()<CreatorProjectStore.RESERVE+MAX)throw new IOException("Bundle storage");
  File temp=File.createTempFile("iki-bundle-",".tmp",dir);
  int w=0,h=0;long pixels=0,encoded=0;boolean first=true;
  try{
   try(FileOutputStream out=new FileOutputStream(temp);BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(out,StandardCharsets.UTF_8))){
    writer.write("{\"format\":\"sbrlayers/1\",\"layers\":[");
    for(Map.Entry<String,String> e:manifest.entrySet()){
     if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");
     String name=e.getKey(),hash=e.getValue();
     if(name==null||!name.matches("[A-Za-z0-9_]{1,80}\\.png")||!MeshRevision.validHash(hash))throw new IOException("Layer name or hash");
     byte[] png=reader.read(hash);
     long px=PngLayer.inspect(png);
     if(!hash.equals(MeshRevision.hash(new ByteArrayInputStream(png))))throw new IOException("Layer hash mismatch");
     ByteBuffer b=ByteBuffer.wrap(png);int pw=b.getInt(16),ph=b.getInt(20);
     if(w==0){w=pw;h=ph;}else if(pw!=w||ph!=h)throw new IOException("Layer canvases differ");
     if((pixels+=px)>(high?64_000_000L:PIXELS))throw new IOException("Layer pixel budget");
     String data=Base64.getEncoder().encodeToString(png);if((encoded+=data.length())>MAX-65536)throw new IOException("Bundle budget");
     if(!first)writer.write(',');first=false;
     writer.write("{\"name\":"+JSONObject.quote(name)+",\"png\":\"");writer.write(data);writer.write("\"}");
    }
    writer.write("],\"warnings\":[]}");writer.flush();out.getFD().sync();
   }
   if(temp.length()>MAX||!allowed.getAsBoolean())throw new IOException("Bundle size or permission");
   Files.move(temp.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
  }finally{temp.delete();}
 }
 /** Identify by bytes, never the provider's display name or MIME type. */
 static boolean isPsd(BufferedInputStream in)throws IOException{
  in.mark(4);
  try{
   return in.read()=='8'&&in.read()=='B'&&in.read()=='P'&&in.read()=='S';
  }finally{in.reset();}
 }
 /** Stage a user-selected prepared layer bundle without a whole-file heap copy.
  * The shared Creator parser remains authoritative for JSON, PNG, roles and rig quality.
  * Destination must be a private temporary file owned by the caller. */
 static void stagePrepared(BufferedInputStream in,File dest,BooleanSupplier allowed)throws IOException{
  boolean success=false;
  try{
   if(!allowed.getAsBoolean())throw new InterruptedIOException("Cancelled");
   in.mark(4096);int first=-1;
   for(int i=0;i<4096;i++){first=in.read();if(first!=' '&&first!='\t'&&first!='\r'&&first!='\n')break;}
   in.reset();
   if(first!='{')throw new IOException("Expected PSD or .sbrlayers JSON");
   long total=0;
   try(FileOutputStream out=new FileOutputStream(dest)){
    byte[] buf=new byte[65536];int n;
    while((n=in.read(buf))!=-1){
     if(!allowed.getAsBoolean())throw new InterruptedIOException("Cancelled");
     if((total+=n)>MAX)throw new IOException("Layer bundle exceeds budget");
     out.write(buf,0,n);
    }
    if(total<2||!allowed.getAsBoolean())throw new IOException("Empty bundle or cancelled");
    out.getFD().sync();
   }
   success=true;
  }finally{if(!success)dest.delete();}
 }
 /** Store original converted layer bytes by content hash; deduplicate revisions. */
 static synchronized String retain(File root,File source)throws Exception{
  if(!source.isFile()||source.length()<1||source.length()>MAX)throw new IOException("Source bundle size");
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Source archive unavailable");
  String hash=MeshRevision.hashIkiSource(new FileInputStream(source));File dest=new File(root,hash+".json");
  if(dest.isFile()){if(!hash.equals(MeshRevision.hashIkiSource(new FileInputStream(dest))))throw new IOException("Stored source corrupt");return hash;}
  long used=0;File[] files=root.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.json"));if(files!=null)for(File f:files)used+=f.length();
  if(used+source.length()>2L*1024*1024*1024||root.getUsableSpace()<CreatorProjectStore.RESERVE+source.length())throw new IOException("Source archive budget");
  File temp=File.createTempFile("iki-source-",".tmp",root);
  try{
   Files.copy(source.toPath(),temp.toPath(),StandardCopyOption.REPLACE_EXISTING);
   if(!hash.equals(MeshRevision.hashIkiSource(new FileInputStream(temp))))throw new IOException("Source changed");
   try(RandomAccessFile sync=new RandomAccessFile(temp,"rw")){sync.getFD().sync();}
   Files.move(temp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
   return hash;
  }finally{temp.delete();}
 }
 static File verified(File root,String hash)throws Exception{
  if(!MeshRevision.validHash(hash))throw new IOException("Source hash");
  File f=new File(root,hash+".json");if(!f.isFile()||f.length()<1||f.length()>MAX||!hash.equals(MeshRevision.hashIkiSource(new FileInputStream(f))))throw new IOException("Source archive unavailable or corrupt");
  return f;
 }
}
