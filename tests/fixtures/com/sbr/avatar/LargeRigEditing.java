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
 static void applyCanvas(JSONObject layer,int version,LargeMeshDrag drag,String axis,double at)throws Exception{
  if(!drag.changed())return;
  if(drag.rig){
   if(!KeyformSheet.valid(axis,at)||drag.values.length!=2*RigKeyforms.vertexCount(layer))throw new IOException("Keyform bounds");
   if(RigKeyforms.channel(layer,axis,at,false)==null)KeyformSheet.insert(layer,axis,at);
   RigKeyforms.writeOffsets(layer,axis,at,drag.result());
  }else{
   indexed(layer,version);JSONArray changes=new JSONArray();float[] next=drag.result();
   for(int i=0;i<next.length/2;i++)if(next[2*i]!=drag.initial[2*i]||next[2*i+1]!=drag.initial[2*i+1])changes.put(new JSONObject().put("index",i).put("u",next[2*i]).put("v",next[2*i+1]));
   MeshPrecision.uv(layer,changes);
  }
 }
 static void offset(JSONObject layer,String axis,double at,int vertex,double x,double y)throws Exception{
  if(!KeyformSheet.valid(axis,at)||vertex<0||vertex>=RigKeyforms.vertexCount(layer)||!Double.isFinite(x)||!Double.isFinite(y)||Math.abs(x)>40||Math.abs(y)>40)throw new IOException("Keyform bounds");
  if(RigKeyforms.channel(layer,axis,at,false)==null)KeyformSheet.insert(layer,axis,at);
  float[] values=RigKeyforms.readOffsets(layer,axis,at);values[2*vertex]=(float)x;values[2*vertex+1]=(float)y;RigKeyforms.writeOffsets(layer,axis,at,values);
 }
}
