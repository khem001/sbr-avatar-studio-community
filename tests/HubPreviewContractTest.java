package com.sbr.avatar;
import org.json.*;
import java.util.*;
public final class HubPreviewContractTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  String model=MeshPack.validate(BenchmarkFixture.model(24));
  JSONObject pose=new JSONObject().put("yaw",.5).put("pitch",-.4).put("jaw",.8);
  String code=HubPreviewContract.command(pose,model);check(code.startsWith("window.sbrCapturePose([15")&&code.contains("-10")&&code.contains("0.8"));
  boolean denied=false;try{HubPreviewContract.validate(new JSONObject().put("jaw",-1));}catch(Exception e){denied=true;}check(denied);
  denied=false;try{HubPreviewContract.command(new JSONObject().put("cp_missing",.5),model);}catch(Exception e){denied=true;}check(denied);
  HubPreviewContract.Cache cache=new HubPreviewContract.Cache();byte[] png=BenchmarkFixture.png(1);JSONObject result=cache.put("qa",4,png,100);
  check(Arrays.equals(png,Base64.getDecoder().decode(result.getString("base64"))));check(result.getInt("width")==BenchmarkFixture.SIZE&&result.getInt("height")==BenchmarkFixture.SIZE);
  denied=false;try{cache.read("qa",5,result.getString("sha256"),0,101);}catch(Exception e){denied=true;}check(denied);
  denied=false;try{cache.read("qa",4,result.getString("sha256"),0,400);}catch(Exception e){denied=true;}check(denied);
  cache.clear();String[] hashes=new String[4];for(int i=0;i<4;i++)hashes[i]=cache.put("qa",4,BenchmarkFixture.png(i+1),100+i).getString("sha256");
  for(int i=1;i<4;i++)check(cache.read("qa",4,hashes[i],0,104).getString("sha256").equals(hashes[i]));
  denied=false;try{cache.read("qa",4,hashes[0],0,104);}catch(Exception e){denied=true;}check(denied);
  cache.put("qa",5,png,105);denied=false;try{cache.read("qa",4,hashes[3],0,105);}catch(Exception e){denied=true;}check(denied);
  // Existing legacy expiry stays fixed. Iki retries cannot extend without progress.
  HubPreviewContract.Cache iki=new HubPreviewContract.Cache(true);
  JSONObject q=iki.put("qa",4,png,100);String h=q.getString("sha256");
  iki.read("qa",4,h,0,399);
  denied=false;try{iki.read("qa",4,h,0,400);}catch(Exception e){denied=true;}check(denied);
  iki.clear();
  // More than three small previews, across model revisions, retain exact identity.
  String[] newer=new String[5];for(int i=0;i<5;i++)newer[i]=iki.put("qa"+i,4,BenchmarkFixture.png(i+1),500+i).getString("sha256");
  for(int i=0;i<5;i++)check(iki.read("qa"+i,4,newer[i],0,506).getString("sha256").equals(newer[i]));
  denied=false;try{iki.read("qa0",5,newer[0],0,507);}catch(Exception e){denied=true;}check(denied);
  iki.delivered("qa0",4,newer[0]);check(iki.read("qa0",4,newer[0],0,508).getString("sha256").equals(newer[0]));
  iki.clear();
  String early=iki.put("old",1,png,100).getString("sha256");String late=iki.put("new",1,png,200).getString("sha256");iki.expire(400);
  denied=false;try{iki.read("old",1,early,0,400);}catch(Exception e){denied=true;}check(denied);check(iki.read("new",1,late,0,400).getString("sha256").equals(late));
  iki.clear();
  // Identical PNGs from different revisions or Create bindings must
  // never authorize cross-revision chunk reads.
  String binding="a".repeat(64),oldDraft="b".repeat(64),newDraft="c".repeat(64);
  String recoveryOld=HubPreviewContract.recoveryKey(binding,oldDraft),recoveryNew=HubPreviewContract.recoveryKey(binding,newDraft);
  String otherBinding=HubPreviewContract.recoveryKey("d".repeat(64),oldDraft);
  check(!recoveryOld.equals(recoveryNew)&&!recoveryOld.equals(otherBinding));
  String image=iki.put(recoveryOld,1,png,500).getString("sha256");
  for(String wrong:new String[]{recoveryNew,otherBinding,oldDraft}){
   denied=false;try{iki.read(wrong,1,image,0,501);}catch(java.io.IOException mismatch){denied=true;}check(denied);
  }
  check(Arrays.equals(png,Base64.getDecoder().decode(iki.read(recoveryOld,1,image,0,501).getString("base64"))));
  iki.delivered(recoveryOld,1,image);iki.clear();
  JSONArray poses=new JSONArray();for(int i=0;i<5;i++)poses.put(new JSONObject().put("name","pose_"+i).put("pose",new JSONObject().put("test",i)));
  int[] calls={0},progress={0};long[] clock={600};
  JSONObject batch=HubPreviewContract.batch(poses,"batch",iki,poseRow->{calls[0]++;int v=poseRow.getInt("test");if(v==1)throw new java.io.IOException("Iki preview unknown parameter");if(v==3)throw new java.io.IOException("Iki renderer crashed");return BenchmarkFixture.png(v+1);},()->true,()->clock[0],n->progress[0]=n);
  check(calls[0]==4&&progress[0]==4&&batch.getInt("captured")==2&&!batch.getBoolean("complete"));
  JSONArray rows=batch.getJSONArray("poses");
  check(rows.getJSONObject(1).getString("error").equals("iki_preview_pose_unknown"));
  check(rows.getJSONObject(4).getString("status").equals("not_run"));
  for(int i:new int[]{0,2}){JSONObject m=rows.getJSONObject(i).getJSONObject("preview");check(!m.has("base64"));check(iki.read("batch",1,m.getString("sha256"),0,600).getInt("total_bytes")==m.getInt("total_bytes"));}
  iki.clear();calls[0]=0;
  JSONObject all=HubPreviewContract.batch(poses,"batch",iki,poseRow->{calls[0]++;return BenchmarkFixture.png(poseRow.getInt("test")+1);},()->true,()->clock[0],null);
  check(calls[0]==5&&all.getBoolean("complete")&&all.getInt("captured")==5);
  boolean[] allowed={true};calls[0]=0;denied=false;
  try{HubPreviewContract.batch(poses,"batch",iki,poseRow->{calls[0]++;allowed[0]=false;return png;},()->allowed[0],()->clock[0],null);}catch(java.io.InterruptedIOException cancelled){denied=true;}check(denied&&calls[0]==1);
  JSONObject replayArgs=new JSONObject().put("model_id","Avatar.iki").put("sha256","a".repeat(64)).put("poses",poses);
  all.put("model_id","Avatar.iki").put("model_sha256","a".repeat(64));
  HubPreviewContract.requireBatchAvailable(replayArgs,all,"batch",iki,600);
  denied=false;try{HubPreviewContract.requireBatchAvailable(replayArgs,all,"batch",new HubPreviewContract.Cache(true),600);}catch(java.io.IOException missing){denied=true;}check(denied);
  denied=false;try{HubPreviewContract.requireBatchAvailable(replayArgs,all,"wrong",iki,600);}catch(java.io.IOException mismatch){denied=true;}check(denied);
  denied=false;try{HubPreviewContract.requireBatchAvailable(replayArgs,all,"batch",iki,900);}catch(java.io.IOException expiredReplay){denied=true;}check(denied);
  iki.clear();clock[0]=600;
  JSONObject expiry=HubPreviewContract.batch(poses,"batch",iki,poseRow->{clock[0]+=100;return BenchmarkFixture.png(poseRow.getInt("test")+1);},()->true,()->clock[0],null);
  check(!expiry.getBoolean("complete")&&expiry.getJSONArray("poses").getJSONObject(0).getString("error").equals("iki_preview_missing"));
  iki.clear();cache.clear();System.out.println("Pose validation, actual renderer units, revision-bound PNG chunks, batch and expiry");
 }
}
