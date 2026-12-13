package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
public final class LayerPromptPlanTest{
 static LayerPromptPlan parse(String s)throws Exception{return LayerPromptPlan.read(new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)),100,200);}
 static void reject(String s)throws Exception{try{parse(s);}catch(Exception expected){return;}throw new AssertionError("Invalid plan accepted");}
 public static void main(String[] args)throws Exception{
  String s="{\"format\":\"sbr-layer-prompts/1\",\"width\":100,\"height\":200,\"useBackground\":false,\"layers\":[";
  String[] roles={"body","face","eye_L","eye_R","mouth"};for(int i=0;i<roles.length;i++){if(i>0)s+=",";s+="{\"role\":\""+roles[i]+"\",\"points\":[[10,20,1],[5,5,0]]}";}s+="]}";
  LayerPromptPlan p=parse(s);if(p.layers.size()!=5||p.useBackground||p.layers.get(2).tags[0]!=1)throw new AssertionError();
  reject(s.replace("\"width\":100","\"width\":101"));
  reject(s.replace("eye_R","eye_L"));reject(s.replace("eye_R","eyer"));reject(s.replace("mouth","hair_front"));
  reject(s.replace("[10,20,1]","[10,20,0]"));reject(s.replace("[10,20,1]","[100,20,1]"));reject(s.replace("[10,20,1]","[10,20,2]"));
  reject(s.replace("\"useBackground\":false","\"useBackground\":\"false\""));
  reject(s.replace("\"width\":100","\"extra\":1,\"width\":100"));reject(s+"{}");
  reject(s.replace("\"useBackground\":false,",""));
  reject(s.replace("\"role\":\"body\"","\"extra\":\"body\""));
  reject(s.replace("\"role\":\"body\"","\"role\":\"body\",\"extra\":true"));
  LayerPromptPlan.keys(new org.json.JSONObject("{\"b\":2,\"a\":1}"),"a","b");
  System.out.println("Layer prompt roles, bounds, required parts, and schema passed");
 }
}
