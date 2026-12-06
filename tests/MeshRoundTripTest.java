package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.*;
public final class MeshRoundTripTest {
 static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
 static void rejected(JSONObject model)throws Exception{
  try{MeshPack.validate(model.toString());}catch(Exception expected){return;}throw new AssertionError("Invalid pack accepted");
 }
 static JSONObject copy(String s){return new JSONObject(s);}
 public static void main(String[] args)throws Exception{
  for(int n:new int[]{24,64,128,198,262,320}){
   String source=BenchmarkFixture.model(n);
   MeshImportReview r=MeshImportReview.prepare("QA "+n,source);
   String again=MeshPack.validate(r.validatedData);
   check(r.validatedData.equals(again),"Round trip changed normalized payload "+n);
   check(r.sha256.equals(MeshRevision.hash(again)),"Hash changed "+n);
   check(r.layers==n&&r.vertices==BenchmarkFixture.vertices(n)&&r.triangles==BenchmarkFixture.triangles(n)&&r.masked==BenchmarkFixture.maskCount(n),"Geometry changed "+n);
   check(r.texels==(long)n*BenchmarkFixture.SIZE*BenchmarkFixture.SIZE,"Texture dimensions "+n);
   check(r.fileBytes<=MeshPack.MAX&&r.pngBytes<=PngLayer.MAX_TOTAL_BYTES,"Byte budget "+n);
   JSONObject original=copy(source),result=copy(again);JSONArray before=original.getJSONArray("layers"),after=result.getJSONArray("layers");
   for(int i=0;i<n;i++){
    JSONObject a=before.getJSONObject(i),b=after.getJSONObject(i);
    check(a.getString("id").equals(b.getString("id"))&&a.getString("png").equals(b.getString("png")),"Layer order or image changed "+i);
    check(a.optString("mask").equals(b.optString("mask"))&&a.optBoolean("reverseMask")==b.optBoolean("reverseMask"),"Mask changed "+i);
    if(a.has("mesh"))check(a.getJSONObject("mesh").similar(b.getJSONObject("mesh")),"Indexed mesh changed");
   }
   if(n==320){
    Files.writeString(Paths.get(args[0],"roundtrip-v14.sbrmesh"),again,StandardCharsets.UTF_8);
    JSONObject tooMany=copy(again);tooMany.getJSONArray("layers").put(copy(after.getJSONObject(0).toString()).put("id","overflow"));rejected(tooMany);
    JSONObject oldVersion=copy(again).put("version",13);rejected(oldVersion);
    JSONObject duplicate=copy(again);duplicate.getJSONArray("layers").getJSONObject(1).put("id",after.getJSONObject(0).getString("id"));rejected(duplicate);
    JSONObject badMask=copy(again);badMask.getJSONArray("layers").getJSONObject(1).put("mask","layer319");rejected(badMask);
    JSONObject badImage=copy(again);badImage.getJSONArray("layers").getJSONObject(0).put("png","https://example.invalid/image.png");rejected(badImage);
    JSONObject tooManyVertices=copy(again);JSONArray list=tooManyVertices.getJSONArray("layers");for(int i=0;i<list.length();i++){JSONObject l=list.getJSONObject(i);l.remove("mesh");l.put("grid",5);}rejected(tooManyVertices);
   }
   System.out.println("Mesh round trip "+n+" layers: "+r.vertices+" vertices, "+r.triangles+" triangles, "+r.masked+" masks");
  }
  // Legacy V2 export with keyforms and physics: no silent format promotion.
  JSONObject legacy=copy(BenchmarkFixture.model(24)).put("version",2);
  JSONObject first=legacy.getJSONArray("layers").getJSONObject(0);
  JSONArray neutral=new JSONArray(),positive=new JSONArray();int coords=2*(first.getInt("grid")+1)*(first.getInt("grid")+1);
  for(int i=0;i<coords;i++){neutral.put(0);positive.put(i%2==0?1:0);}
  first.put("keyforms",new JSONArray().put(new JSONObject().put("param","yaw").put("keys",new JSONArray().put(new JSONObject().put("at",0).put("offsets",neutral)).put(new JSONObject().put("at",1).put("offsets",positive)))));
  first.put("physics",new JSONObject().put("weight",1).put("stiffness",85).put("damping",9));
  MeshImportReview review=MeshImportReview.prepare("Legacy",legacy.toString());
  check(review.version==2&&review.validatedData.equals(MeshPack.validate(review.validatedData)),"Legacy version changed");
  JSONObject saved=copy(review.validatedData).getJSONArray("layers").getJSONObject(0);
  check(saved.getJSONArray("keyforms").getJSONObject(0).getJSONArray("keys").getJSONObject(1).getJSONArray("offsets").getDouble(0)==1,"Keyform changed");
  check(saved.getJSONObject("physics").getDouble("stiffness")==85,"Physics changed");
  System.out.println("Legacy V2 keyforms and physics round trip passed");
 }
}
