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
  String side=",{\"role\":\"hair_side_L\",\"points\":[[10,20,1]]}";
  String pose=",{\"role\":\"forearm_pose_R\",\"points\":[[10,20,1]]}";
  reject(s.substring(0,s.length()-2)+side+"]}");
  reject(s.substring(0,s.length()-2)+pose+"]}");
  if(parse(s.substring(0,s.length()-2)+side+side.replace("hair_side_L","hair_front")+"]}").layers.size()!=7)throw new AssertionError("Valid hair prerequisites");
  if(parse(s.substring(0,s.length()-2)+pose+pose.replace("forearm_pose_R","arm_R")+"]}").layers.size()!=7)throw new AssertionError("Valid arm prerequisites");
  String h="a".repeat(64),pHash="b".repeat(64);
  String v2=s.replace("sbr-layer-prompts/1","sbr-layer-prompts/2").replace("\"layers\":[","\"source_sha256\":\""+h+"\",\"background_sha256\":null,\"parent_bundle_sha256\":null,\"layers\":[");
  LayerPromptPlan bound=parse(v2);bound.bind(h,null,null);
  try{bound.bind(pHash,null,null);throw new AssertionError("wrong source");}catch(IOException expected){}
  try{bound.bind(h,null,pHash);throw new AssertionError("wrong parent");}catch(IOException expected){}
  reject(v2.replace("\"useBackground\":false","\"useBackground\":true"));
  reject(v2.replace(h,"bad"));
  String canonical=bound.boundJson(h,null,null);LayerPromptPlan roundtrip=parse(canonical);
  if(!canonical.equals(roundtrip.boundJson(h,null,null)))throw new AssertionError("Plan identity not stable");
  roundtrip.bind(h,null,null);
  StringBuilder extra=new StringBuilder();for(int n=0;n<27;n++)extra.append(",{\"role\":\"extra_body_piece_").append(n).append("\",\"points\":[[10,20,1]]}");
  String expanded=v2.substring(0,v2.length()-2)+extra+"]}";
  LayerPromptPlan full=parse(expanded);
  if(full.layers.size()!=32||full.needsHighResources())throw new AssertionError("Expanded plan");
  reject(expanded.substring(0,expanded.length()-2)+",{\"role\":\"extra_body_over\",\"points\":[[10,20,1]]}]}");
  String linked=expanded.replace("\"parent_bundle_sha256\":null","\"parent_bundle_sha256\":\""+pHash+"\"");
  LayerPromptPlan add=parse(linked);
  if(!add.extensionOf(bound,pHash)||bound.extensionOf(bound,pHash))throw new AssertionError("Extension detection");
  try{full.extensionOf(bound,pHash);throw new AssertionError("Unbound extension");}catch(IOException expected){}
  try{parse(linked.replace("[10,20,1],[5,5,0]","[11,20,1],[5,5,0]")).extensionOf(bound,pHash);throw new AssertionError("Changed prior prompts");}catch(IOException expected){}
  try{bound.extensionOf(add,pHash);throw new AssertionError("Removed roles");}catch(IOException expected){}
  String high=expanded.replace("\"width\":100","\"width\":1400").replace("\"height\":200","\"height\":1400");
  LayerPromptPlan highPlan=LayerPromptPlan.read(new ByteArrayInputStream(high.getBytes(StandardCharsets.UTF_8)),1400,1400);
  if(!highPlan.needsHighResources()||highPlan.pixels()!=62_720_000L)throw new AssertionError("High pixel budget");
  String tooHigh=high.replace("1400","1500");
  try{LayerPromptPlan.read(new ByteArrayInputStream(tooHigh.getBytes(StandardCharsets.UTF_8)),1500,1500);throw new AssertionError("Pixel cap");}catch(IOException expected){}
  String original=v2.replace("\"width\":100","\"width\":4096").replace("\"height\":200","\"height\":3072");
  LayerPromptPlan originalPlan=LayerPromptPlan.read(new ByteArrayInputStream(original.getBytes(StandardCharsets.UTF_8)),4096,3072,true);
  if(!originalPlan.originalPixels()||!originalPlan.needsHighResources()||originalPlan.pixels()!=62_914_560L||originalPlan.pngBytes()!=PngLayer.CREATOR_MAX_BYTES)throw new AssertionError("Original profile");
  try{LayerPromptPlan.read(new ByteArrayInputStream(original.getBytes(StandardCharsets.UTF_8)),4096,3072);throw new AssertionError("Legacy gate changed");}catch(IOException expected){}
  String unbound=s.replace("\"width\":100","\"width\":4096").replace("\"height\":200","\"height\":3072");
  try{LayerPromptPlan.read(new ByteArrayInputStream(unbound.getBytes(StandardCharsets.UTF_8)),4096,3072,true);throw new AssertionError("Unbound original accepted");}catch(IOException expected){}
  String square=original.replace("\"height\":3072","\"height\":4096");
  LayerPromptPlan squarePlan=LayerPromptPlan.read(new ByteArrayInputStream(square.getBytes(StandardCharsets.UTF_8)),4096,4096,true);
  if(squarePlan.pixels()!=83_886_080L)throw new AssertionError("Framed square work");
  String tooMany=expanded.replace("\"width\":100","\"width\":4096").replace("\"height\":200","\"height\":4096");
  try{LayerPromptPlan.read(new ByteArrayInputStream(tooMany.getBytes(StandardCharsets.UTF_8)),4096,4096,true);throw new AssertionError("Virtual work budget bypassed");}catch(IOException expected){}
  System.out.println("Layer prompt roles, expanded budget, additive revisions and schema passed");
 }
}
