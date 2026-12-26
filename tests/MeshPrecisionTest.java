package com.sbr.avatar;
import org.json.*;
public final class MeshPrecisionTest{
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] a)throws Exception{
  JSONObject model=new JSONObject(MeshPack.validate(BenchmarkFixture.model(24))).put("version",14);
  String original=MeshPack.validateDraft(model.toString());JSONObject layer=new JSONObject(original).getJSONArray("layers").getJSONObject(0);int count=RigKeyforms.vertexCount(layer);
  JSONArray offsets=RigKeyforms.channel(layer,"yaw",1,true);offsets.put(0,3);offsets.put(1,-2);
  IndexedMesh m=MeshPrecision.mesh(layer);double u=m.uv[2],v=m.uv[3];MeshPrecision.uv(layer,new JSONArray().put(new JSONObject().put("index",1).put("u",u).put("v",v)));
  check(RigKeyforms.vertexCount(layer)==count&&RigKeyforms.channel(layer,"yaw",1,false).toString().equals(offsets.toString()));
  String before=layer.toString();boolean rejected=false;try{MeshPrecision.uv(layer,new JSONArray().put(new JSONObject().put("index",1).put("u",0).put("v",0)));}catch(Exception ex){rejected=true;}check(rejected&&before.equals(layer.toString()));
  check(MeshPrecision.inspect(layer).getInt("vertex_count")==count);
  IndexedMesh tri=new IndexedMesh(new float[]{0,0,1,0,0,1},new short[]{0,1,2});check(MeshPrecision.folded(tri,new float[]{0,0,10,0,0,10},new double[6])==0);check(MeshPrecision.folded(tri,new float[]{0,0,10,0,0,10},new double[]{0,0,-20,0,0,0})==1);
  JSONArray ops=new JSONArray().put(new JSONObject().put("type","mesh.uv").put("layer_id","layer0").put("vertices",new JSONArray().put(new JSONObject().put("index",1).put("u",u).put("v",v))));
  String result=HistoricalDraftExecutor.patch(original,new JSONObject(),ops);check(new JSONObject(result).getJSONArray("layers").getJSONObject(0).has("mesh"));
  System.out.println("Mesh precision: UV validation, preserved keys, fold checks and Connect routing");
 }
}
