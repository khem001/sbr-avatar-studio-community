package com.sbr.avatar;
import org.json.*;
public final class HubRigCommandsTest{
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 static JSONObject operation(String type)throws Exception{return new JSONObject().put("type",type).put("layer_id","layer0");}
 public static void main(String[] args)throws Exception{
  JSONObject model=new JSONObject(MeshPack.validate(BenchmarkFixture.model(24))).put("version",14);
  String original=MeshPack.validateDraft(model.toString());JSONObject meta=new JSONObject().put("organization",new JSONObject());
  JSONObject layer=new JSONObject(original).getJSONArray("layers").getJSONObject(0);int count=RigKeyforms.vertexCount(layer);
  JSONArray ops=new JSONArray().put(operation("keyform.vertices").put("param","yaw").put("at",1).put("vertices",new JSONArray().put(new JSONObject().put("index",0).put("dx",3).put("dy",-2)))).put(operation("mesh.indexed")).put(operation("mesh.refine").put("triangle",0));
  String result=HistoricalDraftExecutor.patch(original,meta,ops);
  JSONObject edited=new JSONObject(result).getJSONArray("layers").getJSONObject(0);check(RigKeyforms.vertexCount(edited)==count+1);
  JSONArray off=RigKeyforms.channel(edited,"yaw",1,false);check(off.length()==2*(count+1)&&off.getDouble(0)==3&&off.getDouble(1)==-2);check(RigKeyforms.channel(edited,"yaw",0,false).getDouble(0)==0);
  JSONObject affine=operation("keyform.affine").put("param","pitch").put("at",-1).put("pivot_x",130).put("pivot_y",165).put("tx",2).put("ty",-3).put("angle",0).put("sx",0).put("sy",0);
  String next=HistoricalDraftExecutor.patch(result,meta,new JSONArray().put(affine));
  edited=new JSONObject(next).getJSONArray("layers").getJSONObject(0);JSONArray moved=RigKeyforms.channel(edited,"pitch",-1,false);for(int i=0;i<moved.length();i+=2)check(Math.abs(moved.getDouble(i)-2)<1e-8&&Math.abs(moved.getDouble(i+1)+3)<1e-8);
  String cleared=HistoricalDraftExecutor.patch(next,meta,new JSONArray().put(operation("keyform.clear").put("param","pitch")));check(RigKeyforms.channel(new JSONObject(cleared).getJSONArray("layers").getJSONObject(0),"pitch",-1,false)==null);
  boolean denied=false;try{HistoricalDraftExecutor.patch(result,meta,new JSONArray().put(operation("keyform.vertices").put("param","yaw").put("at",0).put("vertices",new JSONArray().put(new JSONObject().put("index",0).put("dx",1).put("dy",1)))));}catch(Exception e){denied=true;}check(denied);
  System.out.println("Shared rig commands: sparse offsets, indexed conversion, topology refinement, affine and neutral invariant");
 }
}
