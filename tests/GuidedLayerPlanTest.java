package com.sbr.avatar;
import java.io.*;
import org.json.*;
public class GuidedLayerPlanTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  String hash="a".repeat(64);float[] xy={20,30,32,30,26,28,26,32,80,30,68,30,74,28,74,32,40,65,60,65,50,63,50,67,50,50,50,10,50,85,10,50,90,50};
  JSONArray list=new JSONArray();for(int i=0;i<FaceHintMath.IDS.length;i++)list.put(new JSONObject().put("id",FaceHintMath.IDS[i]).put("xy",new JSONArray().put(xy[2*i]).put(xy[2*i+1])));
  JSONObject hints=new JSONObject().put("format","sbr-face-hints/1").put("width",100).put("height",160).put("source_sha256",hash).put("landmarks",list);
  LayerPromptPlan plan=GuidedLayerPlan.create(hints,100,160,hash,null,true);
  ok(plan.layers.size()==5&&plan.layers.get(2).role.equals("eye_R")&&plan.layers.get(3).role.equals("eye_L")&&plan.layers.get(0).xy[1]>85);
  ok(GuidedLayerPlan.create(hints,100,160,hash,null,false).layers.get(2).role.equals("eye_L"));
  try{GuidedLayerPlan.create(hints,100,160,"b".repeat(64),null,true);throw new AssertionError();}catch(IOException expected){}
  float[][] pose={{78,98},{22,98},{82,120},{18,120},{84,145},{16,145},{70,150},{30,150}};
  var seven=GuidedLayerPlan.create(hints,100,160,hash,null,true,pose);
  ok(seven.layers.size()==7&&seven.layers.get(5).role.equals("arm_R")&&seven.layers.get(6).role.equals("arm_L")&&seven.layers.get(0).xy[1]>98);
  ok(seven.layers.get(5).tags[seven.layers.get(5).tags.length-1]==1);
  JSONArray observed=new JSONArray();
  for(int i=0;i<BodyHintMath.IDS.length;i++)observed.put(new JSONObject().put("id",BodyHintMath.IDS[i]).put("xy",new JSONArray().put(pose[i][0]).put(pose[i][1])));
  hints.put("guided_plan_json",seven.boundJson(hash,null,null)).put("character_left_is_right",true).put("body_landmarks",observed);
  String evidence=GuidedLayerPlan.rigHints(hints.toString(),seven,hash,null,"b".repeat(64));
  ok(evidence!=null&&new JSONObject(evidence).getJSONObject("arms").getJSONObject("arm_L").getJSONArray("elbow").getDouble(0)==82);
  ok(new JSONObject(evidence).getJSONObject("hips").getJSONArray("left_image").getDouble(0)==30);
  ok(new JSONObject(evidence).getJSONObject("hips").getJSONArray("right_image").getDouble(0)==70);
  hints.put("guided_plan_json",plan.boundJson(hash,null,null));
  String hipOnly=GuidedLayerPlan.rigHints(hints.toString(),plan,hash,null,"b".repeat(64));
  ok(hipOnly!=null&&new JSONObject(hipOnly).getJSONObject("arms").length()==0&&new JSONObject(hipOnly).has("hips"));
  hints.put("guided_plan_json",seven.boundJson(hash,null,null));
  ok(GuidedLayerPlan.rigHints(hints.toString(),plan,hash,null,"b".repeat(64))==null);
  ok(GuidedLayerPlan.rigHints(hints.toString(),seven,"c".repeat(64),null,"b".repeat(64))==null);
  // Scale the same measured evidence to a 2400x3840 original.
  int scale=24,ow=2400,oh=3840;
  JSONObject originalHints=new JSONObject(hints.toString()).put("width",ow).put("height",oh);
  JSONArray originalRows=originalHints.getJSONArray("landmarks");
  for(int i=0;i<originalRows.length();i++){JSONArray v=originalRows.getJSONObject(i).getJSONArray("xy");v.put(0,v.getDouble(0)*scale);v.put(1,v.getDouble(1)*scale);}
  float[][] originalPose=new float[pose.length][];
  for(int i=0;i<pose.length;i++)originalPose[i]=new float[]{pose[i][0]*scale,pose[i][1]*scale};
  LayerPromptPlan full=GuidedLayerPlan.create(originalHints,ow,oh,hash,null,true,originalPose,true);
  ok(full.originalPixels()&&full.layers.size()==7&&full.width==ow&&full.height==oh);
  for(int i=0;i<seven.layers.size();i++){
   LayerPromptPlan.Layer a=seven.layers.get(i),b=full.layers.get(i);
   ok(a.role.equals(b.role)&&java.util.Arrays.equals(a.tags,b.tags)&&a.xy.length==b.xy.length);
   for(int k=0;k<a.xy.length;k++)ok(Math.abs(b.xy[k]-a.xy[k]*scale)<.01);
  }
  JSONArray originalBody=new JSONArray();
  for(int i=0;i<BodyHintMath.IDS.length;i++)originalBody.put(new JSONObject().put("id",BodyHintMath.IDS[i]).put("xy",new JSONArray().put(originalPose[i][0]).put(originalPose[i][1])));
  originalHints.put("guided_plan_json",full.boundJson(hash,null,null)).put("character_left_is_right",true).put("body_landmarks",originalBody);
  String originalEvidence=GuidedLayerPlan.rigHints(originalHints.toString(),full,hash,null,"b".repeat(64));
  ok(originalEvidence!=null&&new JSONObject(originalEvidence).getJSONObject("arms").getJSONObject("arm_L").getJSONArray("elbow").getDouble(0)==82*scale);
  try{GuidedLayerPlan.create(originalHints,ow,oh,hash,null,true,originalPose);throw new AssertionError("Legacy admission");}catch(IOException expected){}
  originalPose[4]=new float[]{50*scale,145*scale};ok(GuidedLayerPlan.create(originalHints,ow,oh,hash,null,true,originalPose,true).layers.size()==5);
  pose[4]=new float[]{50,145};ok(GuidedLayerPlan.create(hints,100,160,hash,null,true,pose).layers.size()==5);
  pose[4]=null;var single=GuidedLayerPlan.create(hints,100,160,hash,null,true,pose);
  ok(single.layers.size()==6&&single.layers.get(5).role.equals("arm_R"));
  JSONArray partial=new JSONArray();
  for(int i=0;i<BodyHintMath.IDS.length;i++)if(pose[i]!=null)partial.put(new JSONObject().put("id",BodyHintMath.IDS[i]).put("xy",new JSONArray().put(pose[i][0]).put(pose[i][1])));
  hints.put("guided_plan_json",single.boundJson(hash,null,null)).put("body_landmarks",partial);
  String singleEvidence=GuidedLayerPlan.rigHints(hints.toString(),single,hash,null,"b".repeat(64));
  ok(singleEvidence!=null&&new JSONObject(singleEvidence).getJSONObject("arms").length()==1&&new JSONObject(singleEvidence).getJSONObject("arms").has("arm_R"));
  hints.put("height",100);try{GuidedLayerPlan.create(hints,100,100,hash,null,true);throw new AssertionError();}catch(IOException expected){}
  System.out.println("Guided landmark plan, role convention, source identity and cropped-body refusal passed");
 }
}
