package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public final class HubCreatorAssistTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void call()throws Exception;}
 static void reject(Run r)throws Exception{try{r.call();throw new AssertionError("accepted invalid operation");}catch(Exception expected){}}
 static JSONObject patchArgs(String id,long rev,JSONObject op)throws Exception{return new JSONObject().put("project_id",id).put("revision",rev).put("operations",new JSONArray().put(op));}
 static JSONObject read(CreatorProjectStore rigs,String id,long rev)throws Exception{for(CreatorProjectStore.Revision r:rigs.revisions(id))if(r.number==rev)return new JSONObject(RigDraftArchive.load(r.file).mesh);throw new AssertionError();}
 public static void main(String[] argv)throws Exception{
  String raw=MeshPack.validate(SmartRigPlannerTest.fixture().toString());long now=System.currentTimeMillis()/1000;
  File dir=Files.createTempDirectory("assist").toFile();CreatorProjectStore rigs=new CreatorProjectStore(dir,RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
  HubLocalCommands.Models models=new HubLocalCommands.Models(){public List<String> ids(){return Collections.singletonList("QA.sbrmesh");}public MeshImportReview inspect(String id)throws Exception{return MeshImportReview.prepare(id,raw);}};
  JSONObject create=new JSONObject().put("model_id","QA.sbrmesh").put("base_sha256",MeshRevision.hash(raw)).put("name","Assist QA");
  String id=HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("create","draft.create",create,now),rigs,models,"test",()->true).getString("project_id");
  try{
   JSONObject qa=new JSONObject().put("project_id",id).put("revision",1).put("offset",0);
   HubLocalCommands.Request quality=HubDraftCommandsTest.req("quality","draft.quality_inspect",qa,now);
   reject(()->HubLocalCommands.execute(quality,now,rigs,rigs,models,"test",false,()->true));
   // The current dispatcher rejects retired Draft operations regardless of scope.
   reject(()->HubLocalCommands.execute(quality,now,rigs,rigs,models,"test",true,()->true));
   // Historical quality review is tested in the fixture, including permission.
   reject(()->HistoricalDraftExecutor.execute(quality,rigs,models,"test",()->false));
   reject(()->HistoricalDraftExecutor.execute(quality,rigs,models,"",()->true));
   JSONObject report=HistoricalDraftExecutor.execute(quality,rigs,models,"test",()->true);
   ok(report.getInt("layers")==10&&!report.getBoolean("rendered")&&report.getInt("blockers")==0&&rigs.revisions(id).size()==1);
   JSONObject smart=patchArgs(id,1,new JSONObject().put("type","rig.smart_setup"));
   HubLocalCommands.Request sr=HubDraftCommandsTest.req("smart","draft.patch",smart,now);
   ok(HistoricalDraftExecutor.execute(sr,rigs,models,"test",()->true).getLong("revision")==2);
   ok(HistoricalDraftExecutor.execute(sr,rigs,models,"test",()->true).getLong("revision")==2);
   reject(()->HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("stale","draft.patch",smart,now),rigs,models,"test",()->true));
   JSONObject group=patchArgs(id,2,new JSONObject().put("type","physics.group_set").put("layer_id","hairFront__a").put("stiffness",140).put("damping",18).put("weight",.4));
   ok(HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("group","draft.patch",group,now),rigs,models,"test",()->true).getLong("revision")==3);
   JSONObject current=read(rigs,id,3);
   ok(PhysicsGroupEditTest.find(current,"hairFront__b").getJSONObject("physics").getDouble("stiffness")==140);
   JSONObject insert=patchArgs(id,3,new JSONObject().put("type","keyform.insert").put("layer_id","face").put("param","yaw").put("at",.5));
   ok(HistoricalDraftExecutor.execute(HubDraftCommandsTest.req("insert","draft.patch",insert,now),rigs,models,"test",()->true).getLong("revision")==4);
   ok(KeyformSheet.keys(PhysicsGroupEditTest.find(read(rigs,id,4),"face"),"yaw").length()==2);
   JSONObject locked=new JSONObject().put("organization",new JSONObject().put("hairFront__b",new JSONArray().put("").put("").put(false).put(true)));
   reject(()->HistoricalDraftExecutor.patch(current.toString(),locked,group.getJSONArray("operations")));
   JSONObject mixed=smart.getJSONArray("operations").getJSONObject(0);reject(()->HistoricalDraftExecutor.patch(raw,new JSONObject(),new JSONArray().put(mixed).put(mixed)));
   reject(()->HubCreatorAssist.quality(raw,120,()->true));reject(()->HubCreatorAssist.quality(raw,0,()->false));
   ok(rigs.revisions(id).get(0).number==4);
  }finally{rigs.delete(id);dir.delete();}
  System.out.println("Creator assist: real revision store, read-only quality, permission, smart rig, group edit, key insertion, conflicts and retry passed");
 }
}
