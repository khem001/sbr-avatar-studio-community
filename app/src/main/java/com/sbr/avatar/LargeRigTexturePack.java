package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Version 2 archive inspection validates one PNG at a time; no expanded Base64 model. */
final class LargeRigTexturePack {
 static final String FORMAT="sbr-rig-textures/2";
 static final class Info{
  final String meta,geometry,hash;final long uniqueBytes,logicalBytes,logicalPixels;final int textures,layers,maxWidth,maxHeight;final long maxImageBytes;final boolean legacyTextureBudget;
  Info(String meta,String geometry,LargeTextureBudget budget)throws Exception{
   this.meta=meta;this.geometry=geometry;hash=MeshRevision.hash(geometry);uniqueBytes=budget.uniqueBytes;logicalBytes=budget.logicalBytes;logicalPixels=budget.logicalPixels;textures=budget.uniqueCount();layers=budget.references;legacyTextureBudget=budget.legacyTextureBudget();maxWidth=budget.maxWidth;maxHeight=budget.maxHeight;maxImageBytes=budget.maxImageBytes;
  }
 }
 private static int dimension(byte[] b,int p){return ((b[p]&255)<<24)|((b[p+1]&255)<<16)|((b[p+2]&255)<<8)|(b[p+3]&255);}
 private static void check(BooleanSupplier stop)throws IOException{if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");}
 interface TextureVisitor{void accept(String hash,byte[] png,int width,int height)throws Exception;}
 static Info inspect(File file,BooleanSupplier stop)throws Exception{return inspect(file,stop,null);}
 static Info inspect(File file,BooleanSupplier stop,TextureVisitor visitor)throws Exception{
  check(stop);if(!file.isFile()||file.length()<1||file.length()>LargeTextureBudget.MAX_ARCHIVE)throw new IOException("Large pack size");
  String meta=null,geometry=null;LargeTextureBudget budget=new LargeTextureBudget();Set<String> names=new HashSet<>();
  try(ZipFile zip=new ZipFile(file)){
   if(zip.size()<3||zip.size()>LargeTextureBudget.MAX_TEXTURES+2)throw new IOException("Large pack entries");
   Enumeration<? extends ZipEntry> all=zip.entries();
   while(all.hasMoreElements()){
    check(stop);ZipEntry entry=all.nextElement();String name=entry.getName();
    if(entry.isDirectory()||!names.add(name))throw new IOException("Large pack path");
    if(TextureArchive.META.equals(name))meta=TextureArchive.text(TextureArchive.read(zip,entry,TextureArchive.MAX_META,stop));
    else if(TextureArchive.GEOMETRY.equals(name))geometry=TextureArchive.text(TextureArchive.read(zip,entry,TextureArchive.MAX_GEOMETRY,stop));
    else if(name.matches("textures/[a-f0-9]{64}\\.png")){
     if(entry.getSize()<1||entry.getSize()>PngLayer.CREATOR_MAX_BYTES||entry.getSize()>LargeTextureBudget.MAX_UNIQUE_BYTES-budget.uniqueBytes)throw new IOException("Large pack texture size");
     String hash=name.substring(9,73);byte[] bytes=TextureArchive.read(zip,entry,PngLayer.CREATOR_MAX_BYTES,stop);
     if(!hash.equals(MeshRevision.hashCreatorTexture(new ByteArrayInputStream(bytes))))throw new IOException("Large pack hash");
     PngLayer.inspectCreator(bytes);int w=dimension(bytes,16),h=dimension(bytes,20);budget.add(hash,bytes.length,w,h);if(visitor!=null){check(stop);visitor.accept(hash,bytes,w,h);}
    }else throw new IOException("Unexpected large pack entry");
   }
  }
  check(stop);if(meta==null||geometry==null)throw new IOException("Missing large pack metadata");
  JSONObject header=new JSONObject(geometry);if(header.length()!=2||!FORMAT.equals(header.getString("format")))throw new IOException("Large pack format");
  JSONObject m=new JSONObject(meta);if(m.getInt("version")!=1||!"sbr-rig-draft".equals(m.getString("type"))||m.getString("name").trim().isEmpty()||m.getString("name").length()>80)throw new IOException("Draft metadata");
  String clean=MeshPack.validateSplitDraft(header.getJSONObject("model").toString(),hash->{check(stop);budget.reference(hash);});budget.finish();
  check(stop);return new Info(meta,clean,budget);
 }
 /** Convert an existing validated small draft to the new portable format, without mutating it. */
 static void writeFromLegacy(File file,String meta,String mesh,BooleanSupplier stop)throws Exception{
  JSONObject model=new JSONObject(MeshPack.validateDraft(mesh));JSONArray layers=model.getJSONArray("layers");Map<String,byte[]> textures=new LinkedHashMap<>();
  for(int i=0;i<layers.length();i++){
   check(stop);JSONObject layer=layers.getJSONObject(i);byte[] bytes=Base64.getDecoder().decode(layer.getString("png").substring(PngLayer.PREFIX.length()));
   String hash=MeshRevision.hash(new ByteArrayInputStream(bytes));textures.putIfAbsent(hash,bytes);layer.remove("png");layer.put("texture_sha256",hash);
  }
  // Legacy-origin writer is intentionally bounded to the existing small archive limits.
  TextureArchive.write(file,meta,new JSONObject().put("format",FORMAT).put("model",model).toString(),textures,stop);
  inspect(file,stop);
 }
}
