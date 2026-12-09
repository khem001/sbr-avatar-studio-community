package com.sbr.avatar;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Read-only, page-scoped PNG source. No external URL, filesystem access or network. */
final class RendererTextureSource {
 static final String ORIGIN="https://sbr.invalid",PREFIX=ORIGIN+"/__sbr_texture/";
 private final Map<String,byte[]> bytes=new HashMap<>();
 private boolean closed;
 RendererTextureSource(Map<String,byte[]> input)throws Exception{
  if(input==null||input.isEmpty()||input.size()>320)throw new IOException("Texture count");
  long total=0;for(Map.Entry<String,byte[]> e:input.entrySet()){
   byte[] b=e.getValue();if(b==null||!MeshRevision.validHash(e.getKey()))throw new IOException("Texture identity");
   PngLayer.inspect(b);if(!e.getKey().equals(MeshRevision.hash(new ByteArrayInputStream(b))))throw new IOException("Texture hash");
   total+=b.length;if(total>PngLayer.MAX_TOTAL_BYTES)throw new IOException("Texture source budget");bytes.put(e.getKey(),b.clone());
  }
 }
 static String url(String hash)throws IOException{if(!MeshRevision.validHash(hash))throw new IOException("Texture identity");return PREFIX+hash+".png";}
 static String hashFor(String method,String url,boolean mainFrame){
  if(mainFrame||!"GET".equals(method)||url==null||!url.matches("https://sbr\\.invalid/__sbr_texture/[a-f0-9]{64}\\.png"))return null;
  return url.substring(PREFIX.length(),PREFIX.length()+64);
 }
 static final class Body {
  final int length;final InputStream stream;
  Body(byte[] b,BooleanSupplier allowed){length=b.length;stream=new InputStream(){
   private final ByteArrayInputStream raw=new ByteArrayInputStream(b);
   private boolean ended;
   private void check()throws IOException{if(ended||!allowed.getAsBoolean())throw new InterruptedIOException("Texture closed");}
   @Override public synchronized int read()throws IOException{check();return raw.read();}
   @Override public synchronized int read(byte[] dst,int off,int len)throws IOException{check();return raw.read(dst,off,len);}
   @Override public synchronized void close(){ended=true;}
  };}
 }
 synchronized Body open(String method,String url,boolean mainFrame,BooleanSupplier permitted){
  String hash=hashFor(method,url,mainFrame);if(closed||hash==null||permitted==null||!permitted.getAsBoolean())return null;
  byte[] b=bytes.get(hash);if(b==null)return null;
  return new Body(b,()->isOpen()&&permitted.getAsBoolean());
 }
 private synchronized boolean isOpen(){return !closed;}
 synchronized void close(){closed=true;bytes.clear();}
}
