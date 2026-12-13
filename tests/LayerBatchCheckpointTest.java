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
  }finally{LayerBatchCheckpoint.discard(root);}
  System.out.println("Layer checkpoint restart, exact plan, orphan retry, cancellation, corruption and discard passed");
 }
}
