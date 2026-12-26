package com.sbr.avatar;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.zip.*;

/** Strict native envelope for the same descriptor consumed by Iki runtime.
 * Full geometry schema, pose and rendering validation remain in Iki. */
final class IkiSplitModel implements Closeable {
 private final ZipFile zip;
 private final byte[] descriptor;
 private final Map<String,IkiSplitArchive.Page> pages;
 private boolean closed;
 private IkiSplitModel(ZipFile zip,byte[] descriptor,List<IkiSplitArchive.Page> entries){
  this.zip=zip;this.descriptor=descriptor;pages=new HashMap<>();for(IkiSplitArchive.Page p:entries)pages.put(p.hash,p);
 }
 static boolean isArchive(File f)throws IOException{
  try(InputStream in=new FileInputStream(f)){return in.read()==0x50&&in.read()==0x4b&&in.read()==3&&in.read()==4;}
 }
 static IkiSplitModel open(File f,BooleanSupplier stop)throws Exception{return open(f,stop,null,null);}
 static IkiSplitModel open(File f,BooleanSupplier stop,DiagnosticStore.ModelComplexity metrics)throws Exception{return open(f,stop,null,metrics);}
 /** For renderer admission only: reject a descriptor outside the selected
  * profile before streaming all PNGs. Non-renderer storage inspection keeps
  * the full archive envelope. */
 static IkiSplitModel openForDevice(File f,BooleanSupplier stop,boolean high)throws Exception{return open(f,stop,Boolean.valueOf(high),null);}
 private static IkiSplitModel open(File f,BooleanSupplier stop,Boolean high,DiagnosticStore.ModelComplexity metrics)throws Exception{
  if(!f.isFile()||f.length()<1||f.length()>IkiSplitArchive.MAX_ARCHIVE)throw new IOException("Split model size");
  ZipFile zip=new ZipFile(f);boolean ok=false;
  try{
   ZipEntry entry=zip.getEntry(IkiSplitArchive.DESCRIPTOR);
   if(entry==null||entry.isDirectory())throw new IOException("Missing descriptor");
   byte[] bytes=TextureArchive.read(zip,entry,IkiSplitArchive.MAX_DESCRIPTOR,stop);
   List<IkiSplitArchive.Page> pages=parse(bytes,metrics);
   if(high!=null){
    try(HubDiagnosticTrace.Span budget=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_MODEL_BUDGET)){
     if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Split archive cancelled");
     IkiSplitArchive.requireDeviceBudget(pages,high);budget.ok();
    }
   }
   IkiSplitArchive.verify(zip,bytes,pages,stop);
   IkiSplitModel model=new IkiSplitModel(zip,bytes,pages);ok=true;return model;
  }finally{if(!ok)zip.close();}
 }
 static List<IkiSplitArchive.Page> parse(byte[] bytes)throws IOException{return parse(bytes,null);}
 private static List<IkiSplitArchive.Page> parse(byte[] bytes,DiagnosticStore.ModelComplexity metrics)throws IOException{
  if(bytes==null||bytes.length<1||bytes.length>IkiSplitArchive.MAX_DESCRIPTOR)throw new IOException("Split descriptor size");
  try(JsonReader r=new JsonReader(new InputStreamReader(new ByteArrayInputStream(bytes),StandardCharsets.UTF_8.newDecoder()))){
   r.setLenient(false);r.beginObject();Set<String> fields=new HashSet<>();List<String> references=null;List<IkiSplitArchive.Page> entries=null;
   while(r.hasNext()){
    String name=r.nextName();if(!fields.add(name))throw new IOException("Duplicate split field");
    switch(name){
     case "format":if(r.peek()!=JsonToken.STRING||!"sbr-texture-model/1".equals(r.nextString()))throw new IOException("Split format");break;
     case "model":references=geometry(r,metrics);break;
     case "textures":entries=entries(r);break;
     default:throw new IOException("Unknown split field");
    }
   }
   r.endObject();
   if(fields.size()!=3||r.peek()!=JsonToken.END_DOCUMENT||entries==null||references==null||references.size()!=entries.size())throw new IOException("Split descriptor envelope");
   for(int i=0;i<entries.size();i++)if(!references.get(i).equals("sbr-texture:"+entries.get(i).hash))throw new IOException("Split texture order/identity");
   if(metrics!=null){metrics.textures=entries.size();metrics.textureBytes=0;for(IkiSplitArchive.Page page:entries){metrics.pixels+=(long)page.width*page.height;metrics.textureBytes+=page.bytes;}}
   return entries;
  }catch(IllegalStateException|IllegalArgumentException e){throw new IOException("Split descriptor JSON",e);}
 }
 private static List<String> geometry(JsonReader r,DiagnosticStore.ModelComplexity metrics)throws IOException{
  Set<String> fields=new HashSet<>();List<String> refs=null;r.beginObject();
  while(r.hasNext()){
   String field=r.nextName();if(!fields.add(field))throw new IOException("Duplicate model field");
   switch(field){
    case "canvas":IkiBackupGuard.canvas(r);break;
    case "parts":IkiBackupGuard.parts(r,metrics);break;
    case "parameters":int n=IkiBackupGuard.array(r,256,false);if(metrics!=null)metrics.parameters=n;break;
    case "textures":
     refs=new ArrayList<>();r.beginArray();
     while(r.hasNext()){
      if(refs.size()>=IkiSplitArchive.MAX_PAGES)throw new IOException("Texture count");
      r.beginObject();if(!r.hasNext()||!"source".equals(r.nextName())||r.peek()!=JsonToken.STRING)throw new IOException("Texture source");
      String source=r.nextString();if(!source.matches("sbr-texture:[a-f0-9]{64}")||r.hasNext())throw new IOException("Texture reference");
      r.endObject();refs.add(source);
     }
     r.endArray();break;
    default:IkiBackupGuard.optional(r,field,2,metrics);
   }
  }
  r.endObject();
  if(!fields.containsAll(Arrays.asList("canvas","parts","parameters","textures"))||refs==null||refs.isEmpty())throw new IOException("Split model envelope");
  return refs;
 }
 private static List<IkiSplitArchive.Page> entries(JsonReader r)throws IOException{
  List<IkiSplitArchive.Page> list=new ArrayList<>();Set<String> hashes=new HashSet<>();long pixels=0,total=0;
  r.beginArray();while(r.hasNext()){
   if(list.size()>=IkiSplitArchive.MAX_PAGES)throw new IOException("Split texture count");
   r.beginObject();Set<String> fields=new HashSet<>();String hash=null;long bytes=0,w=0,h=0;
   while(r.hasNext()){
    String field=r.nextName();if(!fields.add(field))throw new IOException("Duplicate texture field");
    if(field.equals("sha256")){if(r.peek()!=JsonToken.STRING)throw new IOException("Texture hash");hash=r.nextString();continue;}
    if(r.peek()!=JsonToken.NUMBER)throw new IOException("Texture number");
    long n=r.nextLong();
    switch(field){case "bytes":bytes=n;break;case "width":w=n;break;case "height":h=n;break;default:throw new IOException("Unknown texture field");}
   }
   r.endObject();
   if(fields.size()!=4||w<1||w>4096||h<1||h>4096)throw new IOException("Texture fields");
   IkiSplitArchive.Page p=new IkiSplitArchive.Page(hash,bytes,(int)w,(int)h);
   if(!hashes.add(p.hash)||(pixels+=w*h)>IkiSplitArchive.MAX_PIXELS||(total+=bytes)>IkiSplitArchive.MAX_ARCHIVE)throw new IOException("Texture identity/budget");
   list.add(p);
  }r.endArray();if(list.isEmpty())throw new IOException("Missing textures");return list;
 }
 void requireDeviceBudget(boolean high)throws IOException{
  IkiSplitArchive.requireDeviceBudget(pages.values(),high);
 }
 /** Only the bounded, validated descriptor; no PNG expansion or renderer. */
 synchronized org.json.JSONObject modelMetadata()throws Exception{
  if(closed)throw new IOException("Split session closed");
  return new org.json.JSONObject(new String(descriptor,StandardCharsets.UTF_8)).getJSONObject("model");
 }
 synchronized InputStream descriptor()throws IOException{
  if(closed)throw new IOException("Split session closed");return new ByteArrayInputStream(descriptor);
 }
 synchronized InputStream texture(String hash)throws IOException{
  if(closed)throw new IOException("Split session closed");
  IkiSplitArchive.Page page=pages.get(hash);if(page==null)throw new IOException("Texture not declared");
  ZipEntry entry=zip.getEntry(page.path());if(entry==null||entry.getSize()!=page.bytes)throw new IOException("Texture unavailable");
  return zip.getInputStream(entry);
 }
 @Override public synchronized void close()throws IOException{if(!closed){closed=true;zip.close();}}
}
