package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
public final class LayerBatchCheckpointTest {
 interface Op{void run()throws Exception;}
 static void reject(Op op)throws Exception{try{op.run();}catch(IOException expected){return;}throw new AssertionError("Expected refusal");}
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static LayerPromptPlan plan(int x)throws Exception{
  String s="{\"format\":\"sbr-layer-prompts/1\",\"width\":8,\"height\":8,\"useBackground\":false,\"layers\":[";
  String[] roles={"body","face","eye_L","eye_R","mouth"};for(int i=0;i<roles.length;i++){if(i>0)s+=",";s+="{\"role\":\""+roles[i]+"\",\"points\":[["+x+",3,1]]}";}s+="]}";
  return LayerPromptPlan.read(new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)),8,8);
 }
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("layer-recovery-proof").toFile();String hash="a".repeat(64),other="b".repeat(64);
  try{
   LayerBatchCheckpoint cp=LayerBatchCheckpoint.open(root,plan(2),hash,null,()->false);
   byte[] png=PngLayerTest.png(8,8);
   ok(cp.load("body",()->false)==null);cp.save("body",png,()->false);
   LayerPromptPlan restored=LayerBatchCheckpoint.readPlan(root,8,8);restored.bind(hash,null,null);
   LayerBatchCheckpoint reopened=LayerBatchCheckpoint.open(root,restored,hash,null,()->false);
   ok(Arrays.equals(reopened.load("body",()->false),png));
   Files.write(new File(root,"face.png").toPath(),png);ok(reopened.load("face",()->false)==null);
   reopened.save("face",png,()->false);ok(Arrays.equals(reopened.load("face",()->false),png));
   reject(()->LayerBatchCheckpoint.open(root,plan(3),hash,null,()->false));
   reject(()->LayerBatchCheckpoint.open(root,plan(2),other,null,()->false));
   reject(()->reopened.save("mouth",PngLayerTest.png(9,8),()->false));
   reject(()->reopened.save("mouth",png,()->true));ok(reopened.load("mouth",()->false)==null);
   byte[] corrupt=png.clone();corrupt[20]^=1;Files.write(new File(root,"body.png").toPath(),corrupt);
   reject(()->reopened.load("body",()->false));
   LayerBatchCheckpoint.discard(root);ok(!LayerBatchCheckpoint.exists(root));
   LayerBatchCheckpoint fresh=LayerBatchCheckpoint.open(root,plan(3),other,null,()->false);ok(fresh.load("face",()->false)==null);
   LayerPromptPlan prior=plan(3);
   String base=prior.boundJson(other,null,null);
   String extended=base.substring(0,base.length()-2)+",{\"role\":\"nose\",\"points\":[[4,4,1]]}]}";
   extended=extended.replace("\"parent_bundle_sha256\":null","\"parent_bundle_sha256\":\""+hash+"\"");
   LayerPromptPlan extension=LayerPromptPlan.read(new ByteArrayInputStream(extended.getBytes(StandardCharsets.UTF_8)),8,8);
   File extra=Files.createTempDirectory("extension-recovery-proof").toFile();
   try{
    reject(()->LayerBatchCheckpoint.open(extra,extension,other,null,()->false));
    reject(()->LayerBatchCheckpoint.openExtension(extra,extension,prior,other,other,null,()->false));
    LayerBatchCheckpoint ex=LayerBatchCheckpoint.openExtension(extra,extension,prior,hash,other,null,()->false);
    ok(ex.tracks("nose")&&!ex.tracks("face"));reject(()->ex.save("face",png,()->false));
    ex.save("nose",png,()->false);
    LayerPromptPlan saved=LayerBatchCheckpoint.readPlan(extra,8,8);
    LayerBatchCheckpoint resumed=LayerBatchCheckpoint.openExtension(extra,saved,prior,hash,other,null,()->false);
    ok(Arrays.equals(resumed.load("nose",()->false),png));
    reject(()->LayerBatchCheckpoint.openExtension(extra,saved,plan(2),hash,other,null,()->false));
   }finally{LayerBatchCheckpoint.discard(extra);}
  }finally{LayerBatchCheckpoint.discard(root);}
  File highRoot=Files.createTempDirectory("original-layer-checkpoint").toFile();
  try{
   String json=plan(2).boundJson(hash,null,null).replace("\"width\":8","\"width\":4096");
   LayerPromptPlan high=LayerPromptPlan.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)),4096,8,true);
   byte[] png=PngLayerTest.png(4096,8);
   LayerBatchCheckpoint first=LayerBatchCheckpoint.open(highRoot,high,hash,null,()->false);
   first.save("body",png,()->false);
   LayerPromptPlan restored=LayerBatchCheckpoint.readPlan(highRoot,4096,8);
   ok(restored.originalPixels());
   LayerBatchCheckpoint second=LayerBatchCheckpoint.open(highRoot,restored,hash,null,()->false);
   ok(Arrays.equals(second.load("body",()->false),png));
   reject(()->second.save("face",PngLayerTest.png(2048,8),()->false));
   byte[] crop=PngLayerTest.png(8,4);int[] frame={3000,2,8,4};
   second.save("face",crop,frame,()->false);
   LayerBatchCheckpoint.Entry entry=second.loadEntry("face",()->false);
   ok(Arrays.equals(entry.png,crop)&&Arrays.equals(entry.frame,frame));
   reject(()->second.save("face",crop,new int[]{3001,2,8,4},()->false));
   reject(()->second.save("mouth",crop,new int[]{4090,2,8,4},()->false));
   File marker=new File(highRoot,"face.sha256");
   String originalMarker=Files.readString(marker.toPath());Files.writeString(marker.toPath(),originalMarker.replace(":3000:",":3001:"));
   reject(()->second.loadEntry("face",()->false));Files.writeString(marker.toPath(),originalMarker);
   ok(Arrays.equals(second.loadEntry("face",()->false).frame,frame));
   reject(()->LayerBatchCheckpoint.open(highRoot,restored,other,null,()->false));
  }finally{LayerBatchCheckpoint.discard(highRoot);}
  System.out.println("Layer checkpoint restart, exact plan, orphan retry, cancellation, corruption and discard passed");
 }
}
