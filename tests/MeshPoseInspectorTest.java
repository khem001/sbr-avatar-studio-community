package com.sbr.avatar;
import org.json.*;
public final class MeshPoseInspectorTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  IndexedMesh m=new IndexedMesh(new float[]{0,0,1,0,0,1},new short[]{0,1,2});
  JSONObject l=new JSONObject().put("mesh",MeshPack.indexedJson(m)).put("x",0).put("y",0).put("w",10).put("h",10);
  RigKeyforms.channel(l,"yaw",1,true).put(2,-6);RigKeyforms.channel(l,"pitch",1,true).put(2,-6);
  check(MeshPrecision.inspect(l).getInt("folded_triangle_samples")==0);
  JSONObject auto=MeshPoseInspector.inspect(l,null,null,()->true);
  check(auto.getInt("samples")==9&&auto.getInt("folded_triangle_samples")==1&&auto.getJSONObject("worst").getJSONArray("folded_triangle_ids").getInt(0)==0);
  JSONArray poses=new JSONArray().put(new JSONObject().put("yaw",.5).put("pitch",.5)).put(new JSONObject().put("yaw",1).put("pitch",1));
  JSONObject explicit=MeshPoseInspector.inspect(l,null,poses,()->true);check(explicit.getInt("folded_triangle_samples")==1&&explicit.getInt("samples")==2);
  JSONObject customLayer=new JSONObject().put("mesh",MeshPack.indexedJson(m)).put("x",0).put("y",0).put("w",10).put("h",10);
  RigKeyforms.channel(customLayer,"cp_Test",1,true).put(2,-12);
  JSONArray custom=new JSONArray().put(new JSONObject().put("id","cp_Test").put("source","yaw").put("gain",1));
  check(MeshPoseInspector.inspect(customLayer,custom,new JSONArray().put(new JSONObject().put("yaw",1)),()->true).getInt("folded_triangle_samples")==1);
  check(MeshPoseInspector.inspect(customLayer,custom,new JSONArray().put(new JSONObject().put("yaw",1).put("cp_Test",0)),()->true).getInt("folded_triangle_samples")==0);
  boolean denied=false;try{MeshPoseInspector.inspect(l,null,null,()->false);}catch(Exception e){denied=true;}check(denied);
  denied=false;try{MeshPoseInspector.inspect(l,null,new JSONArray().put(new JSONObject().put("cp_Missing",1)),()->true);}catch(Exception e){denied=true;}check(denied);
  System.out.println("Combined keyform sampling, interpolation, fold ID, custom mapping, cancellation");
 }
}
