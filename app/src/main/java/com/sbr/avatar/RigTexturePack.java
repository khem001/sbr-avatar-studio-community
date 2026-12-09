package com.sbr.avatar;

import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Versioned portable split representation; legacy canonical model remains the authority. */
final class RigTexturePack {
 static final String FORMAT="sbr-rig-textures/1";
 static void write(File file,String meta,String mesh,BooleanSupplier stop)throws Exception{
  String clean=MeshPack.validateDraft(mesh);JSONObject model=new JSONObject(clean);JSONArray layers=model.getJSONArray("layers");Map<String,byte[]> textures=new LinkedHashMap<>();
  for(int i=0;i<layers.length();i++){
   if(stop.getAsBoolean())throw new InterruptedIOException("Cancelled");
   JSONObject layer=layers.getJSONObject(i);byte[] png=Base64.getDecoder().decode(layer.getString("png").substring(PngLayer.PREFIX.length()));
   String hash=MeshRevision.hash(new ByteArrayInputStream(png));textures.putIfAbsent(hash,png);layer.remove("png");layer.put("texture_sha256",hash);
  }
  String geometry=new JSONObject().put("format",FORMAT).put("mesh_sha256",MeshRevision.hash(clean)).put("model",model).toString();
  TextureArchive.write(file,meta,geometry,textures,stop);
 }
 static RigDraftArchive.Data load(File file,BooleanSupplier stop)throws Exception{
  TextureArchive.Data data=TextureArchive.load(file,stop);JSONObject header=new JSONObject(data.geometry);
  if(header.length()!=3||!FORMAT.equals(header.getString("format"))||!MeshRevision.validHash(header.getString("mesh_sha256")))throw new IOException("Texture pack format");
  JSONObject model=header.getJSONObject("model");JSONArray layers=model.getJSONArray("layers");MeshLimits.count(model.getInt("version"),layers.length(),true);
  Set<String> used=new HashSet<>();PngLayer.Budget budget=new PngLayer.Budget(MeshLimits.layers(model.getInt("version")));
  for(int i=0;i<layers.length();i++){
   if(stop.getAsBoolean())throw new InterruptedIOException("Cancelled");
   JSONObject layer=layers.getJSONObject(i);if(layer.has("png"))throw new IOException("Embedded texture in split pack");
   String hash=layer.getString("texture_sha256");byte[] png=data.textures.get(hash);if(png==null)throw new IOException("Missing texture");used.add(hash);
   layer.remove("texture_sha256");layer.put("png",budget.accept(PngLayer.PREFIX+Base64.getEncoder().encodeToString(png)));
  }
  if(!used.equals(data.textures.keySet()))throw new IOException("Unreferenced texture");
  String clean=MeshPack.validateDraft(model.toString());if(!header.getString("mesh_sha256").equals(MeshRevision.hash(clean)))throw new IOException("Mesh identity mismatch");
  return new RigDraftArchive.Data(data.meta,clean);
 }
}
