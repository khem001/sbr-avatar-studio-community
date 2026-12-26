package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public final class CreatorWorkflowTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void call()throws Exception;}
 static void reject(Run r)throws Exception{try{r.call();throw new AssertionError("accepted invalid operation");}catch(Exception expected){}}
 static JSONObject args(String id,long rev)throws Exception{return new JSONObject().put("project_id",id).put("revision",rev);}
 public static void main(String[] argv)throws Exception{
  String raw=MeshPack.validate(SmartRigPlannerTest.fixture().toString());long now=System.currentTimeMillis()/1000;
  File dir=Files.createTempDirectory("workflow").toFile();CreatorProjectStore rigs=new CreatorProjectStore(dir,RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
  final int[] draws={0};HubPreviewContract.Cache cache=new HubPreviewContract.Cache();
  HubLocalCommands.Models models=new HubLocalCommands.Models(){
   public List<String> ids(){return Collections.singletonList("QA.sbrmesh");}
   public MeshImportReview inspect(String id)throws Exception{return MeshImportReview.prepare(id,raw);}
   public IndexedMesh adaptive(String png,int cap,java.util.function.BooleanSupplier permitted)throws Exception{return AdaptiveAlphaMesh.build(16,16,cap,12,(y,row)->{for(int x=0;x<16;x++)row[x]=x<4?0xff000000:0;},()->!permitted.getAsBoolean()).mesh;}
   public String asset(String hash,java.util.function.BooleanSupplier permit)throws Exception{if(!permit.getAsBoolean())throw new IOException("Creator permission");byte[] png=BenchmarkFixture.png(1);ok(hash.equals(MeshRevision.hash(new ByteArrayInputStream(png))));return PngLayer.PREFIX+Base64.getEncoder().encodeToString(png);}
   public JSONObject preview(String id,long rev,String mesh,JSONObject pose,boolean physics,java.util.function.BooleanSupplier permit)throws Exception{ok(permit.getAsBoolean());MeshPack.validateDraft(mesh);return cache.put(id,rev,BenchmarkFixture.png(++draws[0]),now);}
  };
  JSONObject create=new JSONObject().put("model_id","QA.sbrmesh").put("base_sha256",MeshRevision.hash(raw)).put("name","Workflow QA");
  String id=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("create","draft.create",create,now),rigs,models,"test",()->true).getString("project_id");
  try{
   JSONObject plan=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("plan","draft.creator_plan",args(id,1),now),rigs,models,"test",()->true);
   ok(plan.getBoolean("final_schema_valid")&&plan.getInt("adaptive_candidate_count")==2&&plan.getJSONArray("pose_cases").length()==6&&!plan.getBoolean("device_certified"));
   JSONObject op=new JSONObject().put("type","mesh.adaptive").put("layer_id","body"),patch=args(id,1).put("operations",new JSONArray().put(op));
   JSONObject dry=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("dry","draft.patch_check",patch,now),rigs,models,"test",()->true);
   ok(!dry.getBoolean("persisted")&&rigs.revisions(id).size()==1);
   JSONObject saved=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("apply","draft.patch",patch,now),rigs,models,"test",()->true);
   ok(saved.getLong("revision")==2&&saved.getString("normalized_sha256").equals(dry.getString("candidate_sha256")));
   JSONObject smart=args(id,2).put("operations",new JSONArray().put(new JSONObject().put("type","rig.smart_setup")));
   ok(HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("rig","draft.patch",smart,now),rigs,models,"test",()->true).getLong("revision")==3);
   JSONObject warp=new JSONObject().put("type","warp.control_set").put("id",SmartRigPlanner.HEAD).put("size",5).put("index",12).put("dx",3).put("dy",-2);
   JSONObject warped=args(id,3).put("operations",new JSONArray().put(warp));
   ok(HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("warp","draft.patch",warped,now),rigs,models,"test",()->true).getLong("revision")==4);
   JSONObject current=HubCreatorAssistTest.read(rigs,id,4);
   ok(current.getJSONArray("deformers").getJSONObject(0).getJSONObject("warp").getInt("size")==5);
   JSONObject locked=new JSONObject().put("organization",new JSONObject().put("face",new JSONArray().put("").put("").put(false).put(true)));
   reject(()->HistoricalDraftExecutor.patch(current.toString(),locked,new JSONArray().put(warp)));
   JSONArray poses=new JSONArray().put(plan.getJSONArray("pose_cases").getJSONObject(0)).put(plan.getJSONArray("pose_cases").getJSONObject(1)).put(plan.getJSONArray("pose_cases").getJSONObject(3));
   JSONObject result=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("suite","draft.preview_suite",args(id,4).put("cases",poses).put("physics",false),now),rigs,models,"test",()->true);
   ok(draws[0]==3&&result.getJSONArray("captures").length()==3&&result.getBoolean("visual_review_required"));
   for(int i=0;i<3;i++){JSONObject r=result.getJSONArray("captures").getJSONObject(i);ok(!r.has("base64")&&cache.read(id,4,r.getString("sha256"),0,now).has("base64"));}
   JSONArray invalid=new JSONArray().put(poses.getJSONObject(0)).put(new JSONObject().put("name","bad").put("pose",new JSONObject().put("cp_missing",1)));
   reject(()->HubCreatorAssist.suite(models,id,4,current.toString(),invalid,false,()->true));ok(draws[0]==3);
   reject(()->HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("stale","draft.patch_check",patch,now),rigs,models,"test",()->true));
   ok(rigs.revisions(id).get(0).number==4);
   byte[] source=BenchmarkFixture.png(1);String sha=MeshRevision.hash(new ByteArrayInputStream(source));
   JSONObject one=new JSONObject().put("name","Draft QA").put("sha256",sha).put("layer_id","body").put("kind","body");
   String draft=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("single-create","draft.create_asset",one,now),rigs,models,"test",()->true).getString("project_id");
   try{
    String original=HubCreatorAssistTest.read(rigs,draft,1).toString();String originalHash=MeshRevision.hash(MeshPack.validateDraft(original));
    JSONObject partialPlan=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("single-plan","draft.creator_plan",args(draft,1),now),rigs,models,"test",()->true);
    ok(!partialPlan.getBoolean("final_schema_valid")&&partialPlan.getJSONObject("quality").getInt("layers")==1);
    reject(()->MeshPack.validate(original));
    JSONObject still=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("single-preview","draft.preview",args(draft,1).put("pose",new JSONObject()).put("physics",false),now),rigs,models,"test",()->true);
    ok(draws[0]==4&&still.getString("project_id").equals(draft)&&still.getLong("revision")==1);
    JSONArray two=new JSONArray().put(poses.getJSONObject(0)).put(poses.getJSONObject(1));
    JSONObject suite=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("single-suite","draft.preview_suite",args(draft,1).put("cases",two).put("physics",false),now),rigs,models,"test",()->true);
    ok(draws[0]==6&&suite.getString("normalized_sha256").equals(originalHash)&&suite.getJSONArray("captures").length()==2);
    for(int i=0;i<2;i++){JSONObject r=suite.getJSONArray("captures").getJSONObject(i);String h=r.getString("sha256");byte[] bytes=cache.directPng(draft,1,h,now,()->true);ok(h.equals(MeshRevision.hash(new ByteArrayInputStream(bytes))));reject(()->cache.directPng(draft,2,h,now,()->true));reject(()->cache.directPng(draft,1,h,now,()->false));}
    reject(()->HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("single-publish","draft.publish",args(draft,1).put("base_sha256",originalHash).put("name","Draft QA"),now),rigs,models,"test",()->true));
    reject(()->HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("single-preview-denied","draft.preview",args(draft,1).put("pose",new JSONObject()).put("physics",false),now),rigs,models,"test",()->false));
    ok(rigs.revisions(draft).size()==1&&MeshRevision.hash(MeshPack.validateDraft(HubCreatorAssistTest.read(rigs,draft,1).toString())).equals(originalHash));
   }finally{rigs.delete(draft);}
  }finally{rigs.delete(id);dir.delete();}
  System.out.println("Creator workflow plan, dry run, mesh, warp, locked member, preview orchestration and revisions passed (fake pixel and capture adapter; Android QA separate)");
 }
}
