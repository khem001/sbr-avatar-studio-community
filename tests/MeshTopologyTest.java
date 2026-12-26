package com.sbr.avatar;
import org.json.*;
import java.util.*;
public final class MeshTopologyTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  IndexedMesh original=new IndexedMesh(new float[]{0,0,1,0,0,1},new short[]{0,1,2});
  JSONObject l=new JSONObject().put("mesh",MeshPack.indexedJson(original)).put("x",0).put("y",0).put("w",100).put("h",100);
  JSONArray off=RigKeyforms.channel(l,"yaw",1,true);off.put(2,8);off.put(5,12);
  MeshRefinement inserted=MeshRefinement.insert(original,0,.25,.25);RigKeyforms.refine(l,inserted);
  JSONArray after=RigKeyforms.channel(l,"yaw",1,false);check(after.length()==8&&Math.abs(after.getDouble(6)-2)<1e-6&&Math.abs(after.getDouble(7)-3)<1e-6);
  MeshTopology.removeInterior(l,3);check(RigKeyforms.vertexCount(l)==3&&RigKeyforms.channel(l,"yaw",1,false).toString().equals(off.toString()));
  String before=l.toString();boolean denied=false;try{MeshTopology.removeInterior(l,0);}catch(Exception e){denied=true;}check(denied&&before.equals(l.toString()));
  denied=false;try{MeshRefinement.insert(original,0,.9,.9);}catch(Exception e){denied=true;}check(denied);
  int[] selected=MeshSelection.lasso(new float[]{0,0,2,2,8,8,10,10},new float[]{-1,-1,5,-1,5,5,-1,5});check(Arrays.equals(selected,new int[]{0,1}));
  String mesh=MeshPack.validateDraft(new JSONObject(MeshPack.validate(BenchmarkFixture.model(24))).put("version",14).toString());
  JSONObject layer=new JSONObject(mesh).getJSONArray("layers").getJSONObject(0);IndexedMesh mm=MeshPrecision.mesh(layer);int a=2*mm.triangles[0],b=2*mm.triangles[1],c=2*mm.triangles[2];double u=((double)mm.uv[a]+mm.uv[b]+mm.uv[c])/3,v=((double)mm.uv[a+1]+mm.uv[b+1]+mm.uv[c+1])/3;
  JSONArray ops=new JSONArray().put(new JSONObject().put("type","mesh.insert").put("layer_id","layer0").put("triangle",0).put("u",u).put("v",v)).put(new JSONObject().put("type","mesh.remove_interior").put("layer_id","layer0").put("index",mm.uv.length/2));
  String edited=HistoricalDraftExecutor.patch(mesh,new JSONObject(),ops);check(RigKeyforms.vertexCount(new JSONObject(edited).getJSONArray("layers").getJSONObject(0))==mm.uv.length/2);
  System.out.println("Lasso, interior insertion/removal, keyform interpolation and Connect topology routing");
 }
}
