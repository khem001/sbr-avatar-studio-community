package com.sbr.avatar;
import org.json.*;
public final class LiveMeshGeometryTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] a)throws Exception{
  LiveMeshGeometry grid=LiveMeshGeometry.read(new JSONObject().put("grid",4));ok(grid.uv.length==50&&grid.triangles.length==96);
  JSONObject layer=new JSONObject().put("mesh",new JSONObject().put("uv",new JSONArray("[0,0,1,0,0,1]")).put("triangles",new JSONArray("[0,1,2]"))).put("deformer","head").put("physics",new JSONObject().put("weight",1).put("stiffness",80).put("damping",12));
  LiveMeshGeometry indexed=LiveMeshGeometry.read(layer);ok(indexed.uv.length==6&&indexed.triangles.length==3&&"head".equals(indexed.deformer)&&indexed.physics.contains("80"));
  try{LiveMeshGeometry.read(new JSONObject().put("grid",13));throw new AssertionError();}catch(java.io.IOException expected){}
  layer.getJSONObject("mesh").put("triangles",new JSONArray("[0,1,3]"));try{LiveMeshGeometry.read(layer);throw new AssertionError();}catch(java.io.IOException expected){}
  LiveRigGraph graph=LiveRigGraph.read(new JSONObject().put("deformers",new JSONArray("[{\"id\":\"root\",\"parent\":\"\",\"param\":\"yaw\",\"x\":130,\"y\":100},{\"id\":\"hair\",\"parent\":\"root\",\"param\":\"roll\",\"x\":10,\"y\":10}]")));ok(graph.nodes.size()==2&&"root".equals(graph.nodes.get(1).parent)&&graph.nodes.get(0).x==130);
  try{LiveRigGraph.read(new JSONObject().put("deformers",new JSONArray("[{\"id\":\"bad\",\"parent\":\"missing\",\"param\":\"yaw\",\"x\":0,\"y\":0}]")));throw new AssertionError();}catch(java.io.IOException expected){}
  System.out.println("Live mesh and rig geometry checks passed");
 }
}
