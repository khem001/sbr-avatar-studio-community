package com.sbr.avatar;
import java.io.*;
import java.util.*;
import org.json.*;

/** Native validated PNGs are staged one at a time in a private cache session. */
final class RendererTexturePage {
 final String model;final RendererTextureSource source;final long pixels;final LargeRigTexturePack.Info original;
 private RendererTexturePage(String model,RendererTextureSource source,long pixels){this(model,source,pixels,null);}
 private RendererTexturePage(String model,RendererTextureSource source,long pixels,LargeRigTexturePack.Info original){this.model=model;this.source=source;this.pixels=pixels;this.original=original;}
 static RendererTexturePage draft(String raw,File cache)throws Exception{
  JSONObject model=new JSONObject(MeshPack.validateDraft(raw));JSONArray layers=model.getJSONArray("layers");
  RendererTextureSource source=new RendererTextureSource(cache);boolean success=false;long pixels=0;
  try{
   for(int i=0;i<layers.length();i++){
    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
    JSONObject layer=layers.getJSONObject(i);byte[] png=Base64.getDecoder().decode(layer.getString("png").substring(PngLayer.PREFIX.length()));
    String hash=MeshRevision.hash(new ByteArrayInputStream(png));source.put(hash,png);
    int w=dimension(png,16),h=dimension(png,20);pixels+=(long)w*h;
    layer.remove("png");layer.put("texture_sha256",hash).put("texture_width",w).put("texture_height",h);
   }
   RendererTexturePage result=new RendererTexturePage(model.toString(),source,pixels);success=true;return result;
  }finally{if(!success)source.close();}
 }
 /** Private, read-only preview from a selected V2 archive. No Base64 conversion. */
 static RendererTexturePage large(File pack,File cache,java.util.function.BooleanSupplier stop)throws Exception{
  RendererTextureSource source=new RendererTextureSource(cache,true);boolean success=false;
  try{
   Map<String,int[]> dimensions=new HashMap<>();
   LargeRigTexturePack.Info info=LargeRigTexturePack.inspect(pack,stop,(hash,png,w,h)->{source.put(hash,png);dimensions.put(hash,new int[]{w,h});});
   JSONObject model=new JSONObject(info.geometry);JSONArray layers=model.getJSONArray("layers");
   for(int i=0;i<layers.length();i++){
    if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
    JSONObject row=layers.getJSONObject(i);int[] size=dimensions.get(row.getString("texture_sha256"));
    if(size==null)throw new IOException("Missing texture");row.put("texture_width",size[0]).put("texture_height",size[1]);
   }
   RendererTexturePage result=new RendererTexturePage(model.toString(),source,info.logicalPixels,info);success=true;return result;
  }finally{if(!success)source.close();}
 }
 String renderEdited(String proposed)throws Exception{
  if(original==null)throw new IOException("Not V2");
  JSONObject model=new JSONObject(LargeRigTexturePack.editGeometry(original,proposed));
  JSONArray rows=model.getJSONArray("layers"),base=new JSONObject(this.model).getJSONArray("layers");
  for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i),old=base.getJSONObject(i);row.put("texture_width",old.getInt("texture_width")).put("texture_height",old.getInt("texture_height"));}
  return model.toString();
 }
 private static int dimension(byte[] b,int p){return ((b[p]&255)<<24)|((b[p+1]&255)<<16)|((b[p+2]&255)<<8)|(b[p+3]&255);}
 void close(){source.close();}
}
