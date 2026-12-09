package com.sbr.avatar;
import java.io.*;
import java.util.*;
import org.json.*;

/** Native validated PNGs are staged one at a time in a private cache session. */
final class RendererTexturePage {
 final String model;final RendererTextureSource source;final long pixels;
 private RendererTexturePage(String model,RendererTextureSource source,long pixels){this.model=model;this.source=source;this.pixels=pixels;}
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
 private static int dimension(byte[] b,int p){return ((b[p]&255)<<24)|((b[p+1]&255)<<16)|((b[p+2]&255)<<8)|(b[p+3]&255);}
 void close(){source.close();}
}
