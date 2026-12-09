package com.sbr.avatar;
import java.io.*;
import java.util.*;
import org.json.*;

/** Separate native-validated PNG bytes from the embedded page model. */
final class RendererTexturePage {
 final String model;
 final RendererTextureSource source;
 private RendererTexturePage(String model,RendererTextureSource source){this.model=model;this.source=source;}
 static RendererTexturePage draft(String raw)throws Exception{
  JSONObject model=new JSONObject(MeshPack.validateDraft(raw));JSONArray layers=model.getJSONArray("layers");Map<String,byte[]> pngs=new LinkedHashMap<>();
  for(int i=0;i<layers.length();i++){
   if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
   JSONObject layer=layers.getJSONObject(i);byte[] png=Base64.getDecoder().decode(layer.getString("png").substring(PngLayer.PREFIX.length()));
   String hash=MeshRevision.hash(new ByteArrayInputStream(png));pngs.putIfAbsent(hash,png);
   int w=dimension(png,16),h=dimension(png,20);
   layer.remove("png");layer.put("texture_sha256",hash).put("texture_width",w).put("texture_height",h);
  }
  String geometry=model.toString();
  return new RendererTexturePage(geometry,new RendererTextureSource(pngs));
 }
 private static int dimension(byte[] b,int p){return ((b[p]&255)<<24)|((b[p+1]&255)<<16)|((b[p+2]&255)<<8)|(b[p+3]&255);}
 void close(){source.close();}
}
