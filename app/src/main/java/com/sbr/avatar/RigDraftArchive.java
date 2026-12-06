package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Fixed two-entry, CRC-checked archive. JSON semantics checked separately by MeshPack. */
final class RigDraftArchive {
 static final int MAX_META=65536,MAX_MESH=4*1024*1024;
 static final long MAX_ARCHIVE=MAX_META+MAX_MESH+65536L;
 static final class Data{
  final String meta,mesh;
  Data(String meta,String mesh){this.meta=meta;this.mesh=mesh;}
 }
 private static void entry(ZipOutputStream z,String name,String text,int max)throws IOException{
  byte[] b=text.getBytes(StandardCharsets.UTF_8);if(b.length<1||b.length>max)throw new IOException("Draft entry size");
  z.putNextEntry(new ZipEntry(name));z.write(b);z.closeEntry();
 }
 static void save(File f,String meta,String mesh)throws IOException{
  try(FileOutputStream raw=new FileOutputStream(f);ZipOutputStream z=new ZipOutputStream(new BufferedOutputStream(raw))){
   z.setLevel(1);entry(z,"draft.json",meta,MAX_META);entry(z,"mesh.json",mesh,MAX_MESH);z.finish();z.flush();raw.getFD().sync();
  }
  if(f.length()>MAX_ARCHIVE)throw new IOException("Draft archive size");
 }
 private static String read(ZipFile z,ZipEntry e,int max)throws IOException{
  if(e==null||e.getSize()<1||e.getSize()>max||e.getCrc()<0)throw new IOException("Invalid draft entry");
  try(InputStream in=z.getInputStream(e);ByteArrayOutputStream out=new ByteArrayOutputStream((int)Math.min(e.getSize(),65536))){
   CRC32 crc=new CRC32();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(n>max-out.size())throw new IOException("Draft entry exceeds budget");out.write(b,0,n);crc.update(b,0,n);}
   if(out.size()!=e.getSize()||crc.getValue()!=e.getCrc())throw new IOException("Draft integrity check failed");
   return out.toString("UTF-8");
  }
 }
 static Data load(File f)throws IOException{
  if(!f.isFile()||f.length()<1||f.length()>MAX_ARCHIVE)throw new IOException("Invalid draft file size");
  try(ZipFile z=new ZipFile(f)){
   if(z.size()!=2)throw new IOException("Unexpected draft entries");
   HashSet<String> names=new HashSet<>();Enumeration<? extends ZipEntry> all=z.entries();while(all.hasMoreElements()){
    ZipEntry e=all.nextElement();if(e.isDirectory()||!names.add(e.getName())||(!e.getName().equals("draft.json")&&!e.getName().equals("mesh.json")))throw new IOException("Unexpected draft path");
   }
   return new Data(read(z,z.getEntry("draft.json"),MAX_META),read(z,z.getEntry("mesh.json"),MAX_MESH));
  }
 }
}
