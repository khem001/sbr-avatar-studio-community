package com.sbr.avatar;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Base64;
import org.json.*;
/** Review a validated immutable snapshot, not a second read from a mutable URI. */
final class MeshImportReview {
 final String name,validatedData,sha256;
 final int version,layers,vertices,triangles,masked,parameters;
 final long texels,pngBytes,fileBytes;
 private MeshImportReview(String name,String safe)throws Exception{
  this.name=name;validatedData=safe;byte[] data=safe.getBytes(StandardCharsets.UTF_8);fileBytes=data.length;
  sha256=MeshRevision.hash(safe);
  JSONObject model=new JSONObject(safe);version=model.getInt("version");JSONArray list=model.getJSONArray("layers");layers=list.length();
  int v=0,t=0,k=0;long pixels=0,bytes=0;
  for(int i=0;i<layers;i++){JSONObject layer=list.getJSONObject(i);if(layer.has("mesh")){JSONObject mesh=layer.getJSONObject("mesh");v+=mesh.getJSONArray("uv").length()/2;t+=mesh.getJSONArray("triangles").length()/3;}else if(version>=2){int grid=layer.getInt("grid");v+=(grid+1)*(grid+1);t+=2*grid*grid;}
   if(layer.has("mask"))k++;byte[] png=Base64.getDecoder().decode(layer.getString("png").substring(PngLayer.PREFIX.length()));pixels+=PngLayer.inspect(png);bytes+=png.length;
  }
  vertices=v;triangles=t;masked=k;texels=pixels;pngBytes=bytes;JSONArray custom=model.optJSONArray("parameters");parameters=13+(custom==null?0:custom.length());
 }
 static MeshImportReview prepare(String name,String raw)throws Exception{return new MeshImportReview(name,MeshPack.validate(raw));}
 String summary(){
  return "ชื่อ: "+name+"\nMesh V"+version+" · "+layers+" / "+MeshLimits.layers(version)+" เลเยอร์\n"+(version==1?"Vertex: เลือก Grid ตอนแสดงผล":String.format(Locale.US,"Vertex: %,d · Triangle: %,d",vertices,triangles))+"\nMask: "+masked+" · Parameter: "+parameters+String.format(Locale.US,"\nTexture: %,d / %,d texels\nPNG: %.2f / 3 MiB\nไฟล์ที่ตรวจแล้ว: %.2f / 4 MiB",texels,PngLayer.MAX_PIXELS,pngBytes/1048576.0,fileBytes/1048576.0)+"\nSHA-256 ของข้อมูลที่ตรวจแล้ว:\n"+sha256;
 }
}
