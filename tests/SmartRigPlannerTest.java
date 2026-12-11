package com.sbr.avatar;
import java.io.*;
import java.util.*;
import org.json.*;
public final class SmartRigPlannerTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static JSONObject layer(String id,String kind,double x,double y,double w,double h,String png)throws Exception{
  return new JSONObject().put("id",id).put("kind",kind).put("x",x).put("y",y).put("w",w).put("h",h).put("grid",4).put("png",png);
 }
 static JSONObject fixture()throws Exception{
  String png=PngLayerTest.uri(PngLayerTest.png(16,16));
  JSONArray a=new JSONArray();
  a.put(layer("hairBack","hairBack",50,35,140,180,png));
  a.put(layer("body","body",50,160,160,150,png));
  a.put(layer("neck","neck",110,150,40,35,png));
  a.put(layer("face","face",80,50,100,100,png));
  a.put(layer("eyeL","eyeL",95,80,20,12,png));
  a.put(layer("irisL","irisL",100,82,10,8,png).put("mask","eyeL"));
  a.put(layer("eyeR","eyeR",145,80,20,12,png));
  a.put(layer("mouth","mouth",120,125,20,12,png));
  a.put(layer("hairFront__a","hairFront",70,30,70,50,png));
  a.put(layer("hairFront__b","hairFront",130,30,50,40,png));
  return new JSONObject().put("version",14).put("layers",a);
 }
 interface Run{void call()throws Exception;}
 static void reject(Run r)throws Exception{try{r.call();throw new AssertionError("accepted unsafe rig");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
  JSONObject raw=fixture();String before=raw.toString();
  SmartRigPlanner.Plan p=SmartRigPlanner.plan(before,Collections.emptySet(),()->false);
  ok(raw.toString().equals(before)&&p.headParts==8&&p.hairParts==3&&p.physicsGroups==2);
  ok(p.pivotX==130&&p.pivotY==150&&Math.abs(p.tx)<=12&&Math.abs(p.ty)<=12);
  JSONArray old=raw.getJSONArray("layers"),out=p.model.getJSONArray("layers");
  ok(out.length()==old.length()&&p.model.getJSONArray("deformers").length()==1);
  JSONObject node=p.model.getJSONArray("deformers").getJSONObject(0);ok(node.getDouble("angle")==0&&node.getDouble("sx")==0&&node.getDouble("sy")==0);
  for(int i=0;i<old.length();i++){
   JSONObject a=old.getJSONObject(i),b=out.getJSONObject(i);for(String k:new String[]{"id","kind","x","y","w","h","grid","png"})ok(a.get(k).toString().equals(b.get(k).toString())||a.get(k) instanceof Number&&a.getDouble(k)==b.getDouble(k));
   ok(b.has("deformer")==(!a.getString("kind").equals("body")&&!a.getString("kind").equals("neck")));
  }
  ok(out.getJSONObject(5).getString("mask").equals("eyeL"));
  ok(out.getJSONObject(8).getJSONObject("physics").getString("group").equals(out.getJSONObject(9).getJSONObject("physics").getString("group")));
  ok(out.getJSONObject(0).getJSONObject("physics").getDouble("weight")==1);
  ok(out.getJSONObject(9).getJSONObject("physics").getDouble("weight")>=.65);
  reject(()->SmartRigPlanner.plan(p.model.toString(),Collections.emptySet(),()->false));
  reject(()->SmartRigPlanner.plan(before,Collections.singleton("face"),()->false));
  reject(()->SmartRigPlanner.plan(before,Collections.emptySet(),()->true));
  JSONObject cross=fixture();cross.getJSONArray("layers").getJSONObject(5).put("mask","body");
  reject(()->SmartRigPlanner.plan(cross.toString(),Collections.emptySet(),()->false));
  JSONObject incomplete=fixture();incomplete.getJSONArray("layers").remove(7);
  reject(()->SmartRigPlanner.plan(incomplete.toString(),Collections.emptySet(),()->false));
  JSONObject physics=fixture();physics.getJSONArray("layers").getJSONObject(0).put("physics",new JSONObject().put("weight",1).put("stiffness",85).put("damping",9));
  reject(()->SmartRigPlanner.plan(physics.toString(),Collections.emptySet(),()->false));
  SmartRigPlanner.Plan lite=SmartRigPlanner.planAuthored(before,Collections.emptySet(),()->false);
  ok(lite.model.getInt("version")==15&&lite.model.getJSONArray("deformers").length()==4);
  ok(lite.model.getJSONArray("parameters").length()==4&&lite.physicsGroups==0);
  ok(lite.pivotX==130&&lite.pivotY==150);
  JSONArray ll=lite.model.getJSONArray("layers");
  for(int i=0;i<ll.length();i++){JSONObject l=ll.getJSONObject(i);ok(l.getBoolean("authoredMotion")&&!l.has("physics"));ok(l.getString("png").equals(old.getJSONObject(i).getString("png")));}
  ok(ll.getJSONObject(3).getJSONObject("pairKeyform").getJSONArray("corners").length()==4);
  ok(ll.getJSONObject(5).getString("mask").equals("eyeL"));
  ok(ll.getJSONObject(5).getJSONArray("keyforms").length()==3);
  ok(ll.getJSONObject(7).getJSONArray("keyforms").length()==2);
  JSONObject round=new JSONObject(MeshPack.validate(lite.model.toString()));
  ok(round.getJSONArray("layers").getJSONObject(0).getBoolean("authoredMotion"));
  reject(()->SmartRigPlanner.planAuthored(before,Collections.singleton("face"),()->false));
  reject(()->SmartRigPlanner.planAuthored(lite.model.toString(),Collections.emptySet(),()->false));
  JSONObject noMask=fixture();noMask.getJSONArray("layers").getJSONObject(5).remove("mask");
  reject(()->SmartRigPlanner.planAuthored(noMask.toString(),Collections.emptySet(),()->false));
  System.out.println("Lite Rig: model-relative hierarchy, authored channels, pair corners, masks, preservation and safety checks passed");
  System.out.println("Smart Rig: anchors, grouping, neutral correction, source preservation and safety checks passed");
 }
}
