package com.sbr.avatar;
import java.io.*;
public class SemanticLayerPlanTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static void rect(byte[] a,int w,int x,int y,int ww,int hh,int k){for(int j=y;j<y+hh;j++)for(int i=x;i<x+ww;i++)a[j*w+i]=(byte)k;}
 public static void main(String[] args)throws Exception{
  int w=100,h=140;byte[] map=new byte[w*h];String hash="a".repeat(64);
  rect(map,w,15,5,70,30,3);rect(map,w,20,30,60,55,2);
  rect(map,w,25,40,15,10,4);rect(map,w,60,40,15,10,5);
  rect(map,w,43,65,14,9,9);rect(map,w,35,85,30,20,1);rect(map,w,15,105,70,30,10);
  LayerPromptPlan plan=SemanticLayerPlan.create(map,w,h,hash,null,true,true,()->false);
  ok(plan.layers.size()==7&&plan.layers.get(2).role.equals("eye_R")&&plan.layers.get(5).role.equals("hair_front")&&plan.layers.get(6).role.equals("extra_body_clothes"));
  ok(plan.layers.get(0).xy[1]>85&&plan.sourceHash.equals(hash));
  // Positive support stays inside the original solid semantic component;
  // broad hair and clothes have additional separated prompts.
  for(int index:new int[]{0,5,6}){
   LayerPromptPlan.Layer layer=plan.layers.get(index);int cls=index==0?1:index==5?3:10,positives=0;
   for(int j=0;j<layer.tags.length;j++)if(layer.tags[j]==1){
    int x=(int)layer.xy[j*2],y=(int)layer.xy[j*2+1];positives++;
    for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)ok(map[(y+dy)*w+x+dx]==cls);
   }
   ok(positives>=1&&positives<=3);if(index!=0)ok(positives>=2);
  }
  ok(SemanticLayerPlan.create(map,w,h,hash,null,false,false,()->false).layers.size()==6);
  for(int i=0;i<SemanticLayerPlan.PALETTE.length;i++)ok(SemanticLayerPlan.label(0xff000000|SemanticLayerPlan.PALETTE[i])==i);
  try{SemanticLayerPlan.label(0xff123456);throw new AssertionError();}catch(IOException expected){}
  try{SemanticLayerPlan.label(0x00ff0000);throw new AssertionError();}catch(IOException expected){}
  // Disconnected fragments must not pull the face or eye prompt off its object.
  byte[] noisy=map.clone();rect(noisy,w,1,1,8,8,4);
  LayerPromptPlan clean=SemanticLayerPlan.create(noisy,w,h,hash,null,true,true,()->false);
  ok(clean.layers.get(2).xy[0]>=25&&clean.layers.get(2).xy[0]<40);
  byte[] ambiguous=map.clone();rect(ambiguous,w,1,1,15,10,4);
  try{SemanticLayerPlan.create(ambiguous,w,h,hash,null,true,true,()->false);throw new AssertionError();}catch(IOException expected){}
  // A detached side island of exposed skin must not replace the torso.
  byte[] lateral=map.clone();rect(lateral,w,0,87,6,50,1);
  LayerPromptPlan centered=SemanticLayerPlan.create(lateral,w,h,hash,null,true,true,()->false);
  ok(centered.layers.get(0).xy[0]>=35&&centered.layers.get(0).xy[0]<65);
  map[0]=99;try{SemanticLayerPlan.create(map,w,h,hash,null,true,true,()->false);throw new AssertionError();}catch(IOException expected){}map[0]=0;
  rect(map,w,25,40,15,10,2);try{SemanticLayerPlan.create(map,w,h,hash,null,true,true,()->false);throw new AssertionError();}catch(IOException expected){}
  System.out.println("Semantic palette, supported points, optional clothing/hair, source binding and refusal passed");
 }
}
