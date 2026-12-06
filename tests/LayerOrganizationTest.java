package com.sbr.avatar;
import java.io.IOException;
public final class LayerOrganizationTest{
 static void ok(boolean v){if(!v)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("Invalid accepted");}
 public static void main(String[] args)throws Exception{
  LayerOrganization o=new LayerOrganization("Hair L","ผม",true,true);
  ok(o.matches("layer1","hairFront","HAIR l",null)&&o.matches("layer1","hairFront","ผม","ผม")&&!o.matches("layer1","hairFront","hair","face"));
  ok(new LayerOrganization("","",false,false).matches("layer2","body","BODY","body"));
  reject(()->new LayerOrganization("a".repeat(41),"",false,false));reject(()->new LayerOrganization("a\nb","",false,false));
  ok(LayerOrganization.safeLabel("a\nb").equals("ab"));
  LayerOrganization.batchCount(112,16,128);reject(()->LayerOrganization.batchCount(113,16,128));reject(()->LayerOrganization.batchCount(0,17,128));reject(()->LayerOrganization.batchCount(1,0,128));
  for(int[] wh:new int[][]{{1,2048},{2048,1},{100,200},{200,100}}){double[] r=LayerOrganization.placement(wh[0],wh[1]);ok(r[2]>=1&&r[3]>=1&&r[0]>=0&&r[1]>=0&&r[0]+r[2]<=260&&r[1]+r[3]<=330);}
  System.out.println("Layer organization search, label bounds, batch count and placement passed");
 }
}
