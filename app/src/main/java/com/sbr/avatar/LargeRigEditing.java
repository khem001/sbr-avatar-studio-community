package com.sbr.avatar;
import java.io.IOException;
import org.json.*;
/** Reuses the existing mesh/keyform algorithms on split geometry, without accessing textures. */
final class LargeRigEditing {
 static void indexed(JSONObject layer,int version)throws Exception{
  if(version<4)throw new IOException("Indexed mesh requires V4");
  RigKeyforms.indexed(layer);
 }
 static void split(JSONObject layer,int version,int face)throws Exception{
  indexed(layer,version);RigKeyforms.refine(layer,MeshRefinement.split(MeshPrecision.mesh(layer),face));
 }
 static void remove(JSONObject layer,int version,int vertex)throws Exception{
  indexed(layer,version);MeshTopology.removeInterior(layer,vertex);
 }
 static void uv(JSONObject layer,int version,int vertex,double u,double v)throws Exception{
  indexed(layer,version);MeshPrecision.uv(layer,new JSONArray().put(new JSONObject().put("index",vertex).put("u",u).put("v",v)));
 }
 static void offset(JSONObject layer,String axis,double at,int vertex,double x,double y)throws Exception{
  if(!KeyformSheet.valid(axis,at)||vertex<0||vertex>=RigKeyforms.vertexCount(layer)||!Double.isFinite(x)||!Double.isFinite(y)||Math.abs(x)>40||Math.abs(y)>40)throw new IOException("Keyform bounds");
  if(RigKeyforms.channel(layer,axis,at,false)==null)KeyformSheet.insert(layer,axis,at);
  float[] values=RigKeyforms.readOffsets(layer,axis,at);values[2*vertex]=(float)x;values[2*vertex+1]=(float)y;RigKeyforms.writeOffsets(layer,axis,at,values);
 }
}
