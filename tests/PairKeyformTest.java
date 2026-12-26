package com.sbr.avatar;
import org.json.*;
public final class PairKeyformTest{
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  JSONObject model=new JSONObject(MeshPack.validate(BenchmarkFixture.model(24))).put("version",15);JSONObject l=model.getJSONArray("layers").getJSONObject(0);
  PairKeyform.setVertex(l,"yaw","pitch",1,-1,1,8,-4);JSONObject pair=l.getJSONObject("pairKeyform");double[] off=new double[2*RigKeyforms.vertexCount(l)];PairKeyform.add(pair,.5,-.5,off);check(off[2]==2&&off[3]==-1);PairKeyform.add(pair,0,-1,off);check(off[2]==2);
  String clean=MeshPack.validate(model.toString());check(new JSONObject(clean).getJSONArray("layers").getJSONObject(0).has("pairKeyform"));
  boolean denied=false;try{MeshPack.validate(model.put("version",14).toString());}catch(Exception e){denied=true;}check(denied);model.put("version",15);
  IndexedMesh mesh=MeshPrecision.mesh(l);int n=mesh.uv.length/2;RigKeyforms.refine(l,MeshRefinement.split(mesh,0));check(PairKeyform.corner(l.getJSONObject("pairKeyform"),1,-1).length()==(n+1)*2);MeshTopology.removeInterior(l,n);check(PairKeyform.corner(l.getJSONObject("pairKeyform"),1,-1).length()==n*2);
  JSONObject op=new JSONObject().put("type","keyform.pair_set").put("layer_id","layer0").put("a","yaw").put("b","pitch").put("x",1).put("y",-1).put("vertices",new JSONArray().put(new JSONObject().put("index",0).put("dx",5).put("dy",1)));
  String changed=HistoricalDraftExecutor.patch(MeshPack.validate(BenchmarkFixture.model(24)),new JSONObject(),new JSONArray().put(op));check(new JSONObject(changed).getInt("version")==15);
  System.out.println("V15 pair residual, legacy rejection, topology remap and Connect routing");
 }
}
