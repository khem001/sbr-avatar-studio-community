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
   public JSONObject preview(String id,long rev,String mesh,JSONObject pose,boolean physics,java.util.function.BooleanSupplier permit)throws Exception{return cache.put(id,rev,BenchmarkFixture.png(++draws[0]),now);}
  };
  JSONObject create=new JSONObject().put("model_id","QA.sbrmesh").put("base_sha256",MeshRevision.hash(raw)).put("name","Workflow QA");
  String id=HubDraftCommands.execute(HubDraftCommandsTest.req("create","draft.create",create,now),rigs,models,"test",()->true).getString("project_id");
  try{
   JSONObject plan=HubDraftCommands.execute(HubDraftCommandsTest.req("plan","draft.creator_plan",args(id,1),now),rigs,models,"test",()->true);
   ok(plan.getBoolean("final_schema_valid")&&plan.getInt("adaptive_candidate_count")==2&&plan.getJSONArray("pose_cases").length()==6&&!plan.getBoolean("device_certified"));
   JSONObject op=new JSONObject().put("type","mesh.adaptive").put("layer_id","body"),patch=args(id,1).put("operations",new JSONArray().put(op));
   JSONObject dry=HubDraftCommands.execute(HubDraftCommandsTest.req("dry","draft.patch_check",patch,now),rigs,models,"test",()->true);
   ok(!dry.getBoolean("persisted")&&rigs.revisions(id).size()==1);
   JSONObject saved=HubDraftCommands.execute(HubDraftCommandsTest.req("apply","draft.patch",patch,now),rigs,models,"test",()->true);
   ok(saved.getLong("revision")==2&&saved.getString("normalized_sha256").equals(dry.getString("candidate_sha256")));
   JSONObject smart=args(id,2).put("operations",new JSONArray().put(new JSONObject().put("type","rig.smart_setup")));
   ok(HubDraftCommands.execute(HubDraftCommandsTest.req("rig","draft.patch",smart,now),rigs,models,"test",()->true).getLong("revision")==3);
   JSONObject warp=new JSONObject().put("type","warp.control_set").put("id",SmartRigPlanner.HEAD).put("size",5).put("index",12).put("dx",3).put("dy",-2);
   JSONObject warped=args(id,3).put("operations",new JSONArray().put(warp));
   ok(HubDraftCommands.execute(HubDraftCommandsTest.req("warp","draft.patch",warped,now),rigs,models,"test",()->true).getLong("revision")==4);
   JSONObject current=HubCreatorAssistTest.read(rigs,id,4);
   ok(current.getJSONArray("deformers").getJSONObject(0).getJSONObject("warp").getInt("size")==5);
   JSONObject locked=new JSONObject().put("organization",new JSONObject().put("face",new JSONArray().put("").put("").put(false).put(true)));
   reject(()->HubDraftCommands.patch(current.toString(),locked,new JSONArray().put(warp)));
   JSONArray poses=new JSONArray().put(plan.getJSONArray("pose_cases").getJSONObject(0)).put(plan.getJSONArray("pose_cases").getJSONObject(1)).put(plan.getJSONArray("pose_cases").getJSONObject(3));
   JSONObject result=HubDraftCommands.execute(HubDraftCommandsTest.req("suite","draft.preview_suite",args(id,4).put("cases",poses).put("physics",false),now),rigs,models,"test",()->true);
   ok(draws[0]==3&&result.getJSONArray("captures").length()==3&&result.getBoolean("visual_review_required"));
   for(int i=0;i<3;i++){JSONObject r=result.getJSONArray("captures").getJSONObject(i);ok(!r.has("base64")&&cache.read(id,4,r.getString("sha256"),0,now).has("base64"));}
   JSONArray invalid=new JSONArray().put(poses.getJSONObject(0)).put(new JSONObject().put("name","bad").put("pose",new JSONObject().put("cp_missing",1)));
   reject(()->HubCreatorAssist.suite(models,id,4,current.toString(),invalid,false,()->true));ok(draws[0]==3);
   reject(()->HubDraftCommands.execute(HubDraftCommandsTest.req("stale","draft.patch_check",patch,now),rigs,models,"test",()->true));
   ok(rigs.revisions(id).get(0).number==4);
  }finally{rigs.delete(id);dir.delete();}
  System.out.println("Creator workflow plan, dry run, mesh, warp, locked member, preview orchestration and revisions passed (fake pixel and capture adapter; Android QA separate)");
 }
}
