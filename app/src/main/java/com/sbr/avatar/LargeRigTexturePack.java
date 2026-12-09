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
 /** New creator project from an original PNG, including 4K. No legacy Base64. */
 static Info create(File dest,String name,byte[] png,BooleanSupplier stop)throws Exception{
  if(dest.exists()||name==null||name.trim().isEmpty()||name.length()>80)throw new IOException("New project name or file");
  check(stop);PngLayer.inspectCreator(png);String hash=MeshRevision.hashCreatorTexture(new ByteArrayInputStream(png));
  double[] placement=LayerOrganization.placement(dimension(png,16),dimension(png,20));
  JSONObject layer=new JSONObject().put("id","layer_1").put("kind","body").put("grid",4).put("x",placement[0]).put("y",placement[1]).put("w",placement[2]).put("h",placement[3]).put("texture_sha256",hash);
  String model=MeshPack.validateSplitDraft(new JSONObject().put("version",15).put("layers",new JSONArray().put(layer)).toString(),h->{if(!hash.equals(h))throw new IOException("Texture reference");});
  String meta=new JSONObject().put("version",1).put("type","sbr-rig-draft").put("name",name.trim()).put("selected",0).toString();
  boolean made=false,ok=false;
  try{
   if(!dest.createNewFile())throw new IOException("Output exists");made=true;
   try(FileOutputStream raw=new FileOutputStream(dest);ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(raw))){
    zip.setLevel(1);writeEntry(zip,TextureArchive.META,meta.getBytes(java.nio.charset.StandardCharsets.UTF_8),stop);
    writeEntry(zip,TextureArchive.GEOMETRY,new JSONObject().put("format",FORMAT).put("model",new JSONObject(model)).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),stop);
    writeEntry(zip,"textures/"+hash+".png",png,stop);zip.finish();zip.flush();raw.getFD().sync();
   }
   Info info=inspect(dest,stop);ok=true;return info;
  }finally{if(made&&!ok)dest.delete();}
 }
 /** Compatible playback bridge only: all original PNGs retained; never silently downsample. */
 static String playable(File source,String proposed,BooleanSupplier stop)throws Exception{
  Info original=inspect(source,stop);
  if(!original.legacyTextureBudget)throw new IOException("เกินงบ Renderer เล่นจริง · ใช้ V2 Editor ได้ แต่ยังไม่สามารถนำเข้าคลังเล่นจริงโดยคงภาพเดิม");
  JSONObject model=new JSONObject(editGeometry(original,proposed));JSONArray layers=model.getJSONArray("layers");
  try(ZipFile zip=new ZipFile(source)){
   Map<String,String> encoded=new HashMap<>();
   for(int i=0;i<layers.length();i++){
    check(stop);JSONObject row=layers.getJSONObject(i);String hash=row.getString("texture_sha256"),uri=encoded.get(hash);
    if(uri==null){
     ZipEntry entry=zip.getEntry("textures/"+hash+".png");if(entry==null)throw new IOException("Missing texture");
     byte[] png=TextureArchive.read(zip,entry,PngLayer.MAX_BYTES,stop);PngLayer.inspect(png);
     if(!hash.equals(MeshRevision.hash(new ByteArrayInputStream(png))))throw new IOException("Texture changed");
     uri=PngLayer.PREFIX+Base64.getEncoder().encodeToString(png);encoded.put(hash,uri);
    }
    row.remove("texture_sha256");row.put("png",uri);
   }
  }
  check(stop);return MeshPack.validate(model.toString());
 }
 /** Full model shape (not draft) for local split runtime. PNGs already checked by inspect. */
 static String runtimeGeometry(Info info,String proposed)throws Exception{
  return MeshPack.validateSplitPlayable(editGeometry(info,proposed),h->{});
 }
 static String runtimeHash(File file)throws Exception{
  if(!file.isFile()||file.length()<1||file.length()>LargeTextureBudget.MAX_ARCHIVE)throw new IOException("Runtime archive size");
  java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");long count=0,expected=file.length();
  try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted()||n<=0||n>expected-count)throw new IOException("Runtime archive changed");digest.update(b,0,n);count+=n;}}
  if(count!=expected)throw new IOException("Runtime archive changed");StringBuilder s=new StringBuilder();for(byte b:digest.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
 }
 /** Geometry edits may not change identity, order, or the texture references in this milestone. */
 static String editGeometry(Info original,String proposed)throws Exception{
  JSONObject before=new JSONObject(original.geometry),after=new JSONObject(MeshPack.validateSplitDraft(proposed,h->{}));
  JSONArray a=before.getJSONArray("layers"),b=after.getJSONArray("layers");
  if(before.getInt("version")!=after.getInt("version")||a.length()!=b.length())throw new IOException("Layer structure changed");
  JSONObject org=new JSONObject(original.meta).optJSONObject("organization");
  for(int i=0;i<a.length();i++){
   JSONObject x=a.getJSONObject(i),y=b.getJSONObject(i);String id=x.getString("id");
   if(!id.equals(y.getString("id"))||!x.getString("texture_sha256").equals(y.getString("texture_sha256")))throw new IOException("Layer identity changed");
   JSONArray info=org==null?null:org.optJSONArray(id);
   if(info!=null&&info.optBoolean(3)&&!x.toString().equals(y.toString()))throw new IOException("Layer locked");
  }
  return after.toString();
 }
 /** Copy to a NEW private file, preserving raw PNG bytes. Never writes the original archive. */
 static Info rewrite(File source,File destination,String proposed,BooleanSupplier stop)throws Exception{
  if(source.getCanonicalFile().equals(destination.getCanonicalFile())||destination.exists())throw new IOException("New output required");
  Info original=inspect(source,stop);String clean=editGeometry(original,proposed);
  boolean complete=false,created=false;
  try{
   if(!destination.createNewFile())throw new IOException("Output exists");created=true;
   try(ZipFile input=new ZipFile(source);FileOutputStream raw=new FileOutputStream(destination);ZipOutputStream output=new ZipOutputStream(new BufferedOutputStream(raw))){
    output.setLevel(1);
    byte[] meta=original.meta.getBytes(java.nio.charset.StandardCharsets.UTF_8),geometry=new JSONObject().put("format",FORMAT).put("model",new JSONObject(clean)).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    if(geometry.length>TextureArchive.MAX_GEOMETRY)throw new IOException("Geometry size");
    writeEntry(output,TextureArchive.META,meta,stop);writeEntry(output,TextureArchive.GEOMETRY,geometry,stop);
    Enumeration<? extends ZipEntry> entries=input.entries();
    while(entries.hasMoreElements()){
     check(stop);ZipEntry entry=entries.nextElement();String name=entry.getName();
     if(!name.startsWith("textures/"))continue;
     byte[] bytes=TextureArchive.read(input,entry,PngLayer.CREATOR_MAX_BYTES,stop);
     String hash=name.substring(9,73);if(!hash.equals(MeshRevision.hashCreatorTexture(new ByteArrayInputStream(bytes))))throw new IOException("Texture changed");
     writeEntry(output,name,bytes,stop);
    }
    check(stop);output.finish();output.flush();raw.getFD().sync();
   }
   Info result=inspect(destination,stop);
   if(!result.hash.equals(MeshRevision.hash(clean))||!result.meta.equals(original.meta)||result.uniqueBytes!=original.uniqueBytes||result.textures!=original.textures)throw new IOException("Pack verification failed");
   complete=true;return result;
  }finally{if(created&&!complete)destination.delete();}
 }
 /** Structural edits produce a separate verified archive; only unused PNG copies are omitted. */
 static Info modifyLayers(File source,File destination,String proposed,String action,int index,byte[] png,BooleanSupplier stop)throws Exception{
  if(source.getCanonicalFile().equals(destination.getCanonicalFile())||destination.exists())throw new IOException("New output required");
  Info original=inspect(source,stop);JSONObject model=new JSONObject(editGeometry(original,proposed)),meta=new JSONObject(original.meta);
  JSONArray layers=model.getJSONArray("layers");JSONObject organization=meta.optJSONObject("organization");
  String newHash=null;
  if("add".equals(action)||"replace".equals(action)){
   check(stop);PngLayer.inspectCreator(png);newHash=MeshRevision.hashCreatorTexture(new ByteArrayInputStream(png));
  }else if(!"delete".equals(action))throw new IOException("Layer action");
  if("add".equals(action)){
   String id="layer_"+UUID.randomUUID().toString().replace("-","");
   double[] placement=LayerOrganization.placement(dimension(png,16),dimension(png,20));
   layers.put(new JSONObject().put("id",id).put("kind","accessory").put("grid",2).put("x",placement[0]).put("y",placement[1]).put("w",placement[2]).put("h",placement[3]).put("texture_sha256",newHash));
   meta.put("selected",layers.length()-1);
  }else{
   if(index<0||index>=layers.length())throw new IOException("Layer index");
   JSONObject row=layers.getJSONObject(index);String id=row.getString("id");
   JSONArray info=organization==null?null:organization.optJSONArray(id);
   if(info!=null&&info.optBoolean(3))throw new IOException("Layer locked");
   if("replace".equals(action))row.put("texture_sha256",newHash);
   else{
    if(layers.length()<2)throw new IOException("Cannot delete last layer");
    for(int i=0;i<layers.length();i++)if(id.equals(layers.getJSONObject(i).optString("mask")))throw new IOException("Layer is a mask source");
    JSONArray remaining=new JSONArray();for(int i=0;i<layers.length();i++)if(i!=index)remaining.put(layers.getJSONObject(i));
    model.put("layers",remaining);if(organization!=null)organization.remove(id);
    int selected=meta.optInt("selected",0);meta.put("selected",Math.max(0,Math.min(remaining.length()-1,selected>index?selected-1:selected)));
   }
  }
  Set<String> needed=new HashSet<>();String clean=MeshPack.validateSplitDraft(model.toString(),needed::add);
  byte[] metaBytes=meta.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),geometry=new JSONObject().put("format",FORMAT).put("model",new JSONObject(clean)).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
  if(metaBytes.length>TextureArchive.MAX_META||geometry.length>TextureArchive.MAX_GEOMETRY)throw new IOException("Metadata size");
  boolean created=false,complete=false;long unique=0;Set<String> copied=new HashSet<>();
  try{
   if(!destination.createNewFile())throw new IOException("Output exists");created=true;
   try(ZipFile input=new ZipFile(source);FileOutputStream raw=new FileOutputStream(destination);ZipOutputStream output=new ZipOutputStream(new BufferedOutputStream(raw))){
    output.setLevel(1);writeEntry(output,TextureArchive.META,metaBytes,stop);writeEntry(output,TextureArchive.GEOMETRY,geometry,stop);
    Enumeration<? extends ZipEntry> entries=input.entries();
    while(entries.hasMoreElements()){
     check(stop);ZipEntry entry=entries.nextElement();String name=entry.getName();
     if(!name.matches("textures/[a-f0-9]{64}\\.png"))continue;
     String hash=name.substring(9,73);if(!needed.contains(hash))continue;
     if(entry.getSize()<1||entry.getSize()>LargeTextureBudget.MAX_UNIQUE_BYTES-unique)throw new IOException("Texture budget");
     byte[] bytes=TextureArchive.read(input,entry,PngLayer.CREATOR_MAX_BYTES,stop);
     if(!hash.equals(MeshRevision.hashCreatorTexture(new ByteArrayInputStream(bytes))))throw new IOException("Texture changed");
     PngLayer.inspectCreator(bytes);writeEntry(output,name,bytes,stop);copied.add(hash);unique+=bytes.length;
    }
    if(newHash!=null&&!copied.contains(newHash)){
     if(!needed.contains(newHash)||png.length>LargeTextureBudget.MAX_UNIQUE_BYTES-unique)throw new IOException("Texture budget");
     writeEntry(output,"textures/"+newHash+".png",png,stop);copied.add(newHash);
    }
    if(!copied.equals(needed))throw new IOException("Missing texture");
    check(stop);output.finish();output.flush();raw.getFD().sync();
   }
   Info verified=inspect(destination,stop);
   if(!verified.hash.equals(MeshRevision.hash(clean))||!verified.meta.equals(meta.toString()))throw new IOException("Structural verification");
   complete=true;return verified;
  }finally{if(created&&!complete)destination.delete();}
 }
 private static void writeEntry(ZipOutputStream out,String name,byte[] data,BooleanSupplier stop)throws IOException{
  check(stop);out.putNextEntry(new ZipEntry(name));for(int p=0;p<data.length;p+=65536){check(stop);out.write(data,p,Math.min(65536,data.length-p));}out.closeEntry();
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
