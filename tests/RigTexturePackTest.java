package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public final class RigTexturePackTest {
 static void ok(boolean v){if(!v)throw new AssertionError();}
 static JSONObject layer(String id,String png)throws Exception{return new JSONObject().put("id",id).put("kind","accessory").put("grid",2).put("x",0).put("y",0).put("w",10).put("h",10).put("png",png);}
 public static void main(String[] args)throws Exception{
  Path dir=Files.createTempDirectory("sbr-rig-split");File file=dir.resolve("pack.zip").toFile();
  try{
   byte[] png=TextureArchiveTest.png(0xffaabbcc);
   String uri=PngLayer.PREFIX+Base64.getEncoder().encodeToString(png);
   String model=MeshPack.validateDraft(new JSONObject().put("version",14).put("layers",new JSONArray().put(layer("a",uri)).put(layer("b",uri))).toString());
   String meta="{\"version\":1,\"type\":\"sbr-rig-draft\",\"name\":\"QA\",\"selected\":0,\"param\":\"jaw\",\"endpoint\":1}";
   RigTexturePack.write(file,meta,model,()->false);TextureArchive.Data split=TextureArchive.load(file,()->false);
   ok(split.textures.size()==1);ok(!split.geometry.contains(PngLayer.PREFIX));
   RigDraftArchive.Data restored=RigTexturePack.load(file,()->false);ok(restored.meta.equals(meta)&&MeshRevision.hash(restored.mesh).equals(MeshRevision.hash(model)));
   JSONObject geometry=new JSONObject(split.geometry);geometry.put("mesh_sha256","0".repeat(64));
   TextureArchive.write(file,meta,geometry.toString(),split.textures,()->false);
   boolean rejected=false;try{RigTexturePack.load(file,()->false);}catch(IOException expected){rejected=true;}ok(rejected);
   geometry=new JSONObject(split.geometry);geometry.getJSONObject("model").getJSONArray("layers").getJSONObject(0).put("texture_sha256","0".repeat(64));
   TextureArchive.write(file,meta,geometry.toString(),split.textures,()->false);
   rejected=false;try{RigTexturePack.load(file,()->false);}catch(IOException expected){rejected=true;}ok(rejected);
   System.out.println("RigTexturePackTest: roundtrip/dedup/hash/missing reference passed");
  }finally{Files.deleteIfExists(file.toPath());Files.deleteIfExists(dir);}
 }
}
