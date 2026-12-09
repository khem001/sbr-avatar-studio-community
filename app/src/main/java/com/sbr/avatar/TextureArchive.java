package com.sbr.avatar;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import java.util.function.BooleanSupplier;

/** Portable local archive, never extracts paths and never modifies original projects. */
final class TextureArchive {
 static final int MAX_META=65536,MAX_GEOMETRY=4*1024*1024,MAX_TEXTURES=320;
 static final long MAX_ARCHIVE=8L*1024*1024;
 static final String META="draft.json",GEOMETRY="geometry.json";
 static final class Data {
  final String meta,geometry;final Map<String,byte[]> textures;
  Data(String meta,String geometry,Map<String,byte[]> textures){this.meta=meta;this.geometry=geometry;this.textures=textures;}
 }
 private static void check(BooleanSupplier stop)throws IOException{
  if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Texture archive cancelled");
 }
 private static byte[] utf8(String text,int max)throws IOException{
  if(text==null)throw new IOException("Missing archive metadata");byte[] b=text.getBytes(StandardCharsets.UTF_8);
  if(b.length<1||b.length>max)throw new IOException("Archive metadata size");return b;
 }
 private static String text(byte[] bytes)throws IOException{
  return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
 }
 private static void validate(String hash,byte[] png)throws Exception{
  if(!MeshRevision.validHash(hash)||png==null||!hash.equals(MeshRevision.hash(new ByteArrayInputStream(png))))throw new IOException("Texture hash mismatch");
  PngLayer.inspect(png);
 }
 private static void entry(ZipOutputStream zip,String name,byte[] bytes,BooleanSupplier stop)throws IOException{
  check(stop);zip.putNextEntry(new ZipEntry(name));for(int pos=0;pos<bytes.length;pos+=65536){check(stop);zip.write(bytes,pos,Math.min(65536,bytes.length-pos));}zip.closeEntry();
 }
 static void write(File file,String meta,String geometry,Map<String,byte[]> textures,BooleanSupplier stop)throws Exception{
  byte[] m=utf8(meta,MAX_META),g=utf8(geometry,MAX_GEOMETRY);
  if(textures==null||textures.isEmpty()||textures.size()>MAX_TEXTURES)throw new IOException("Texture count");
  long total=0;for(Map.Entry<String,byte[]> e:textures.entrySet()){check(stop);validate(e.getKey(),e.getValue());total+=e.getValue().length;if(total>PngLayer.MAX_TOTAL_BYTES)throw new IOException("Texture archive budget");}
  check(stop);
  try(FileOutputStream raw=new FileOutputStream(file);ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(raw))){
   zip.setLevel(1);entry(zip,META,m,stop);entry(zip,GEOMETRY,g,stop);
   for(String hash:new TreeSet<>(textures.keySet()))entry(zip,"textures/"+hash+".png",textures.get(hash),stop);
   check(stop);zip.finish();zip.flush();raw.getFD().sync();
  }
  if(file.length()>MAX_ARCHIVE)throw new IOException("Texture archive size");
 }
 private static byte[] read(ZipFile zip,ZipEntry e,int max,BooleanSupplier stop)throws IOException{
  if(e.getSize()<1||e.getSize()>max||e.getCrc()<0)throw new IOException("Texture entry size");
  try(InputStream in=zip.getInputStream(e);ByteArrayOutputStream out=new ByteArrayOutputStream((int)e.getSize())){
   CRC32 crc=new CRC32();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){check(stop);if(n<=0||n>e.getSize()-out.size())throw new IOException("Texture entry overflow");out.write(b,0,n);crc.update(b,0,n);}
   if(out.size()!=e.getSize()||crc.getValue()!=e.getCrc())throw new IOException("Texture entry CRC");return out.toByteArray();
  }
 }
 static Data load(File file,BooleanSupplier stop)throws Exception{
  check(stop);if(!file.isFile()||file.length()<1||file.length()>MAX_ARCHIVE)throw new IOException("Texture archive size");
  String meta=null,geometry=null;Map<String,byte[]> textures=new LinkedHashMap<>();Set<String> names=new HashSet<>();long total=0;
  try(ZipFile zip=new ZipFile(file)){
   if(zip.size()<3||zip.size()>MAX_TEXTURES+2)throw new IOException("Texture archive entries");
   Enumeration<? extends ZipEntry> entries=zip.entries();
   while(entries.hasMoreElements()){
    check(stop);ZipEntry e=entries.nextElement();String name=e.getName();
    if(e.isDirectory()||!names.add(name))throw new IOException("Texture archive path");
    if(META.equals(name))meta=text(read(zip,e,MAX_META,stop));
    else if(GEOMETRY.equals(name))geometry=text(read(zip,e,MAX_GEOMETRY,stop));
    else if(name.matches("textures/[a-f0-9]{64}\\.png")){
     if(e.getSize()<1||e.getSize()>PngLayer.MAX_BYTES||e.getSize()>PngLayer.MAX_TOTAL_BYTES-total)throw new IOException("Texture archive budget");
     String hash=name.substring(9,73);byte[] png=read(zip,e,PngLayer.MAX_BYTES,stop);validate(hash,png);textures.put(hash,png);total+=png.length;
    }else throw new IOException("Unexpected texture archive path");
   }
  }
  check(stop);if(meta==null||geometry==null||textures.isEmpty())throw new IOException("Missing texture archive entries");
  return new Data(meta,geometry,textures);
 }
}
