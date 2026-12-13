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
  hints.put("height",100);try{GuidedLayerPlan.create(hints,100,100,hash,null,true);throw new AssertionError();}catch(IOException expected){}
  System.out.println("Guided landmark plan, role convention, source identity and cropped-body refusal passed");
 }
}
