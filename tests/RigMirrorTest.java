package com.sbr.avatar;
import org.json.*;
public final class RigMirrorTest{
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 static JSONObject layer(int grid)throws Exception{return new JSONObject().put("grid",grid).put("x",0).put("y",0).put("w",100).put("h",100);}
 public static void main(String[] args)throws Exception{
  JSONObject a=layer(2),b=layer(4);IndexedMesh m=MeshPrecision.mesh(a),n=MeshPrecision.mesh(b);
  JSONArray off=RigKeyforms.channel(a,"yaw",1,true);
  for(int i=0;i<m.uv.length;i+=2){off.put(i,8*m.uv[i]);off.put(i+1,4*m.uv[i+1]);}
  RigMirror.transfer(a,b,"yaw",1,"yaw",-1,false);JSONArray next=RigKeyforms.channel(b,"yaw",-1,false);
  for(int i=0;i<n.uv.length;i+=2)check(Math.abs(next.getDouble(i)+8*(1-n.uv[i]))<1e-6&&Math.abs(next.getDouble(i+1)-4*n.uv[i+1])<1e-6);
  check(RigKeyforms.channel(b,"yaw",0,false).getDouble(0)==0);
  String before=b.toString();boolean denied=false;try{RigMirror.transfer(a,b,"yaw",1,"yaw",-1,false);}catch(Exception ex){denied=true;}check(denied&&before.equals(b.toString()));
  PairKeyform.setVertex(a,"yaw","pitch",1,-1,0,8,4);RigMirror.transferPair(a,b,"yaw","pitch",1,-1,-1,-1,false);JSONArray pair=PairKeyform.corner(b.getJSONObject("pairKeyform"),-1,-1);check(pair.getDouble(8)==-8&&pair.getDouble(9)==4);
  JSONObject triangle=new JSONObject().put("mesh",MeshPack.indexedJson(new IndexedMesh(new float[]{0,0,1,0,0,1},new short[]{0,1,2}))).put("x",0).put("y",0).put("w",10).put("h",10);RigKeyforms.channel(triangle,"yaw",1,true);
  denied=false;before=b.toString();try{RigMirror.transfer(triangle,b,"yaw",1,"pitch",1,false);}catch(Exception ex){denied=true;}check(denied&&before.equals(b.toString()));
  JSONObject model=new JSONObject(MeshPack.validate(BenchmarkFixture.model(24)));JSONObject l=model.getJSONArray("layers").getJSONObject(0);RigKeyforms.channel(l,"yaw",1,true).put(0,5);
  JSONObject op=new JSONObject().put("type","keyform.mirror").put("source_layer_id","layer0").put("layer_id","layer0").put("source_param","yaw").put("source_at",1).put("target_param","yaw").put("target_at",-1).put("replace",false);
  String result=HistoricalDraftExecutor.patch(model.toString(),new JSONObject(),new JSONArray().put(op));JSONObject edited=new JSONObject(result).getJSONArray("layers").getJSONObject(0);check(RigKeyforms.channel(edited,"yaw",-1,false)!=null&&RigKeyforms.channel(edited,"yaw",1,false).getDouble(0)==5);
  System.out.println("Mirror transfer across grids, pair corner, coverage rejection, overwrite guard and Connect routing");
 }
}
