package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Session-scoped private disk PNG source; no network or arbitrary file paths. */
final class RendererTextureSource {
 static final String ORIGIN="https://sbr.invalid",PREFIX=ORIGIN+"/__sbr_texture/";
 static final int MAX_SESSIONS=8,MAX_OPEN=2;
 static final long RESERVE=128L*1024*1024,STALE_MS=24L*60*60*1000;
 private static final Object ROOT_LOCK=new Object();
 private static final Set<Path> ACTIVE=new HashSet<>();
 private final Path directory;private final boolean large;
 private final Map<String,Integer> sizes=new HashMap<>();
 private final Set<GuardedStream> streams=new HashSet<>();
 private long total;private boolean closed;
 RendererTextureSource(File cache)throws IOException{this(cache,false);}
 RendererTextureSource(File cache,boolean large)throws IOException{
  this.large=large;
  synchronized(ROOT_LOCK){
   Path root=cache.getCanonicalFile().toPath().resolve("renderer-textures-v1");
   Files.createDirectories(root);if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("Texture cache root");
   // Limit live cache sessions, not abandoned or unrelated directory entries.
   // Cleanup is bounded to known stale temporary directories and never follows links.
   long now=System.currentTimeMillis();
   try(DirectoryStream<Path> children=Files.newDirectoryStream(root)){
    for(Path child:children){
     if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Texture cache cancelled");
     if(!ACTIVE.contains(child)&&child.getFileName().toString().matches("session-[0-9]+")&&Files.isDirectory(child,LinkOption.NOFOLLOW_LINKS)){
      try{if(now-Files.getLastModifiedTime(child,LinkOption.NOFOLLOW_LINKS).toMillis()>STALE_MS)deleteSession(child);}catch(NoSuchFileException ignored){}
     }
    }
   }
   if(ACTIVE.size()>=MAX_SESSIONS)throw new IOException("Texture cache active sessions full");
   if(root.toFile().getUsableSpace()<RESERVE+byteLimit())throw new IOException("Texture disk space");
   directory=Files.createTempDirectory(root,"session-");ACTIVE.add(directory);
  }
 }
 /** Only removes known temporary texture paths; never recursively follows directories. */
 private static void deleteSession(Path dir){
  if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))return;
  try(DirectoryStream<Path> files=Files.newDirectoryStream(dir)){
   int count=0;for(Path f:files){
    if(++count>321)return;
    if(f.getFileName().toString().matches("[a-f0-9]{64}\\.png")&&Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(f);
   }
  }catch(IOException|SecurityException ignored){}
  try{Files.deleteIfExists(dir);}catch(IOException|SecurityException ignored){}
 }
 private long byteLimit(){return large?LargeTextureBudget.MAX_UNIQUE_BYTES:PngLayer.MAX_TOTAL_BYTES;}
 private String hash(InputStream in)throws Exception{return large?MeshRevision.hashCreatorTexture(in):MeshRevision.hash(in);}
 synchronized void put(String hash,byte[] png)throws Exception{
  if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Texture closed");
  if(png==null||!MeshRevision.validHash(hash)||!hash.equals(hash(new ByteArrayInputStream(png))))throw new IOException("Texture identity");
  if(large)PngLayer.inspectCreator(png);else PngLayer.inspect(png);if(sizes.containsKey(hash))return;
  if(sizes.size()>=320||png.length>byteLimit()-total||directory.toFile().getUsableSpace()<RESERVE+png.length)throw new IOException("Texture cache budget");
  Path file=directory.resolve(hash+".png");
  try(OutputStream out=Files.newOutputStream(file,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){out.write(png);}
  catch(IOException|RuntimeException e){Files.deleteIfExists(file);throw e;}
  sizes.put(hash,png.length);total+=png.length;
 }
 synchronized long storedBytes(){return total;}
 static String url(String hash)throws IOException{if(!MeshRevision.validHash(hash))throw new IOException("Texture identity");return PREFIX+hash+".png";}
 static String hashFor(String method,String url,boolean mainFrame){
  if(mainFrame||!"GET".equals(method)||url==null||!url.matches("https://sbr\\.invalid/__sbr_texture/[a-f0-9]{64}\\.png"))return null;
  return url.substring(PREFIX.length(),PREFIX.length()+64);
 }
 static final class Body {
  final int length;final InputStream stream;
  Body(int length,InputStream stream){this.length=length;this.stream=stream;}
 }
 private final class GuardedStream extends InputStream{
  private final InputStream raw;private final BooleanSupplier permitted;private int remaining;private boolean ended,eof;
  GuardedStream(InputStream raw,int size,BooleanSupplier permitted){this.raw=raw;remaining=size;this.permitted=permitted;}
  private void check()throws IOException{if((ended&&!eof)||closed||!permitted.getAsBoolean()){finish();throw new InterruptedIOException("Texture closed");}}
  private void finish()throws IOException{if(!ended){ended=true;streams.remove(this);raw.close();}}
  @Override public int read()throws IOException{synchronized(RendererTextureSource.this){check();if(remaining==0)return -1;int n=raw.read();if(n<0){finish();throw new EOFException("Texture truncated");}remaining--;if(remaining==0){eof=true;finish();}return n;}}
  @Override public int read(byte[] dst,int off,int len)throws IOException{synchronized(RendererTextureSource.this){check();if(dst==null||off<0||len<0||off>dst.length-len)throw new IndexOutOfBoundsException();if(len==0)return 0;if(remaining==0)return -1;int n=raw.read(dst,off,Math.min(len,remaining));if(n<=0){finish();throw new EOFException("Texture truncated");}remaining-=n;if(remaining==0){eof=true;finish();}return n;}}
  @Override public void close()throws IOException{synchronized(RendererTextureSource.this){eof=false;finish();}}
 }
 synchronized Body open(String method,String url,boolean mainFrame,BooleanSupplier permitted){
  String hash=hashFor(method,url,mainFrame);
  if(closed||hash==null||permitted==null||!permitted.getAsBoolean()||streams.size()>=MAX_OPEN)return null;
  Integer size=sizes.get(hash);if(size==null)return null;Path file=directory.resolve(hash+".png");InputStream raw=null;
  try{
   if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)!=size)return null;
   // Recheck bytes on each open. Private file is never mutated by this class after creation.
   if(!hash.equals(hash(Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)))||!permitted.getAsBoolean())return null;
   raw=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS);
   GuardedStream stream=new GuardedStream(raw,size,permitted);streams.add(stream);raw=null;return new Body(size,stream);
  }catch(Exception e){if(raw!=null)try{raw.close();}catch(IOException ignored){}return null;}
 }
 synchronized void close(){
  if(closed)return;closed=true;
  for(GuardedStream stream:new ArrayList<>(streams))try{stream.finish();}catch(IOException ignored){}
  sizes.clear();total=0;
  synchronized(ROOT_LOCK){deleteSession(directory);ACTIVE.remove(directory);}
 }
}
