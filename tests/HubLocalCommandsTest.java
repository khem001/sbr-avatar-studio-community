package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public class HubLocalCommandsTest {
 static void check(boolean x){if(!x)throw new AssertionError();}
 static String req(String op,JSONObject args,long expiry)throws Exception{return new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","qa-1").put("operation",op).put("expires_at",expiry).put("args",args).toString();}
 static void reject(String raw)throws Exception{boolean rejected=false;try{HubLocalCommands.parse(raw,1000);}catch(Exception e){rejected=true;}check(rejected);}
 public static void main(String[] args)throws Exception{
  File temp=Files.createTempDirectory("hub-local-test").toFile();
  CreatorProjectStore images=new CreatorProjectStore(new File(temp,"images"),1024,8192),rigs=new CreatorProjectStore(new File(temp,"rigs"),1024,8192);
  String id=CreatorProjectStore.newId(),rig=CreatorProjectStore.newId();
  images.save(id,file->Files.write(file.toPath(),new byte[]{1,2,3}));images.save(id,file->Files.write(file.toPath(),new byte[]{4}));rigs.save(rig,file->Files.write(file.toPath(),new byte[]{5}));
  String mesh=BenchmarkFixture.model(24);HubLocalCommands.Models models=new HubLocalCommands.Models(){
   public List<String> ids(){return Collections.singletonList("QA.sbrmesh");}
   public MeshImportReview inspect(String id)throws Exception{return MeshImportReview.prepare(id,mesh);}
   public JSONObject iki(String op,JSONObject args,java.util.function.BooleanSupplier allowed)throws Exception{check(allowed.getAsBoolean());return new JSONObject().put("operation",op);}
  };
  try{
   JSONObject empty=new JSONObject();
   JSONObject list=HubLocalCommands.execute(HubLocalCommands.parse(req("project.list",empty,1100),1000),1001,images,rigs,models);
   check(list.getString("source").equals("android-local"));check(list.getJSONObject("result").getJSONArray("projects").length()==2);
   JSONObject revisions=HubLocalCommands.execute(HubLocalCommands.parse(req("project.revisions",new JSONObject().put("kind","image").put("project_id",id),1100),1000),1001,images,rigs,models);
   check(revisions.getJSONObject("result").getJSONArray("revisions").getJSONObject(0).getInt("revision")==2);
   JSONObject ml=HubLocalCommands.execute(HubLocalCommands.parse(req("model.list",empty,1100),1000),1001,images,rigs,models);
   check(ml.getJSONObject("result").getJSONArray("models").length()==1);
   JSONObject inspect=HubLocalCommands.execute(HubLocalCommands.parse(req("model.inspect",new JSONObject().put("model_id","QA.sbrmesh"),1100),1000),1001,images,rigs,models);
   check(inspect.getJSONObject("result").getInt("layers")==24);check(inspect.getJSONObject("result").getString("normalized_sha256").length()==64);check(!inspect.toString().contains("data:image"));check(!list.toString().contains(temp.getAbsolutePath()));
   JSONObject page=new JSONObject().put("offset",0);
   HubLocalCommands.Request iki=HubLocalCommands.parse(req("iki.list",page,1100),1000);
   boolean denied=false;try{HubLocalCommands.execute(iki,1001,images,rigs,models);}catch(IOException e){denied=true;}check(denied);
   check(HubLocalCommands.execute(iki,1001,images,rigs,models,"qa",true,()->true).getJSONObject("result").getString("operation").equals("iki.list"));
   reject(req("iki.list",new JSONObject().put("offset",-1),1100));
   JSONObject health=new JSONObject().put("state","active").put("app_id","avatar").put("installation_id","qa").put("protocol","sbr-hub/1").put("avatar_queue_protocol","sbr-avatar-queue/1").put("avatar_iki_protocol","sbr-iki-editor/1");
   check(!HubLocalCommands.ikiAgentSupported(health,"qa"));
   health.put("avatar_iki_agent_protocol","sbr-iki-agent/1");check(HubLocalCommands.ikiAgentSupported(health,"qa"));check(!HubLocalCommands.ikiAgentSupported(health,"other"));
   check(!HubLocalCommands.ikiAgentWriteSupported(health,"qa"));
   health.put("avatar_iki_agent_write_protocol","wrong");check(!HubLocalCommands.ikiAgentWriteSupported(health,"qa"));
   health.put("avatar_iki_agent_write_protocol",HubLocalCommands.AGENT_WRITE_PROTOCOL);
   check(HubLocalCommands.ikiAgentWriteSupported(health,"qa"));check(!HubLocalCommands.ikiAgentWriteSupported(health,"other"));
   check(!HubLocalCommands.ikiMotionPreviewSupported(health,"qa"));
   health.put("avatar_iki_motion_preview_protocol",HubLocalCommands.MOTION_PREVIEW_PROTOCOL);
   check(HubLocalCommands.ikiMotionPreviewSupported(health,"qa")&&!HubLocalCommands.ikiMotionPreviewSupported(health,"other"));
   check(!HubLocalCommands.ikiCapacitySupported(health,"qa"));
   health.put("avatar_iki_capacity_protocol",HubLocalCommands.CAPACITY_PROTOCOL);
   check(HubLocalCommands.ikiCapacitySupported(health,"qa")&&!HubLocalCommands.ikiCapacitySupported(health,"other"));
   check(!HubLocalCommands.ikiSourceProofSupported(health,"qa"));
   health.put("avatar_iki_source_proof_protocol",HubLocalCommands.SOURCE_PROOF_PROTOCOL);
   check(HubLocalCommands.ikiSourceProofSupported(health,"qa")&&!HubLocalCommands.ikiSourceProofSupported(health,"other"));
   check(!HubLocalCommands.ikiFramedSupported(health,"qa"));
   health.put("avatar_iki_framed_layers_protocol","wrong");check(!HubLocalCommands.ikiFramedSupported(health,"qa"));
   health.put("avatar_iki_framed_layers_protocol",HubLocalCommands.FRAMED_PROTOCOL);
   check(HubLocalCommands.ikiFramedSupported(health,"qa")&&!HubLocalCommands.ikiFramedSupported(health,"other"));
   check(HubLocalCommands.ikiEditTypes().length()==11);
   check(!HubLocalCommands.ikiAdvancedSupported(health,"qa"));
   health.put("avatar_iki_agent_rig_protocol","wrong");check(!HubLocalCommands.ikiAdvancedSupported(health,"qa"));
   health.put("avatar_iki_agent_rig_protocol",HubLocalCommands.AGENT_ADVANCED_PROTOCOL);
   check(HubLocalCommands.ikiAdvancedSupported(health,"qa"));check(!HubLocalCommands.ikiAdvancedSupported(health,"other"));
   check(HubLocalCommands.ikiEditTypes(true).length()==19);
   check(!HubLocalCommands.ikiDetailedSupported(health,"qa"));
   health.put("avatar_iki_agent_rig_protocol",HubLocalCommands.AGENT_DETAILED_PROTOCOL);
   check(HubLocalCommands.ikiAdvancedSupported(health,"qa")&&HubLocalCommands.ikiDetailedSupported(health,"qa"));
   check(!HubLocalCommands.ikiDetailedSupported(health,"other"));
   check(HubLocalCommands.ikiEditTypes(true,true).length()==22);
   check(!HubLocalCommands.ikiTransferSupported(health,"qa"));
   health.put("avatar_iki_agent_rig_protocol",HubLocalCommands.AGENT_TRANSFER_PROTOCOL);
   check(HubLocalCommands.ikiAdvancedSupported(health,"qa")&&HubLocalCommands.ikiDetailedSupported(health,"qa")&&HubLocalCommands.ikiTransferSupported(health,"qa"));
   check(!HubLocalCommands.ikiTransferSupported(health,"other"));check(HubLocalCommands.ikiEditTypes(true,true,true).length()==23);
   JSONArray transferEdits=new JSONArray().put(new JSONObject().put("type","keyform.transfer"));
   boolean noTransfer=false;try{HubLocalCommands.requireAdvancedCapability(transferEdits,true,true,false);}catch(IOException e){noTransfer=true;}check(noTransfer);
   HubLocalCommands.requireAdvancedCapability(transferEdits,true,true,true);
   check(!HubLocalCommands.ikiTemplateSupported(health,"qa"));
   health.put("avatar_iki_agent_rig_protocol",HubLocalCommands.AGENT_TEMPLATE_PROTOCOL);
   check(HubLocalCommands.ikiAdvancedSupported(health,"qa")&&HubLocalCommands.ikiDetailedSupported(health,"qa")&&HubLocalCommands.ikiTransferSupported(health,"qa")&&HubLocalCommands.ikiTemplateSupported(health,"qa"));
   check(!HubLocalCommands.ikiTemplateSupported(health,"other"));check(HubLocalCommands.ikiEditTypes(true,true,true,true).length()==25);
   JSONArray templateEdits=new JSONArray().put(new JSONObject().put("type","keyform.create"));
   boolean noTemplate=false;try{HubLocalCommands.requireAdvancedCapability(templateEdits,true,true,true,false);}catch(IOException e){noTemplate=true;}check(noTemplate);
   HubLocalCommands.requireAdvancedCapability(templateEdits,true,true,true,true);
   check(!HubLocalCommands.ikiPoseSupported(health,"qa"));
   health.put("avatar_iki_agent_rig_protocol",HubLocalCommands.AGENT_POSE_PROTOCOL);
   check(HubLocalCommands.ikiAdvancedSupported(health,"qa")&&HubLocalCommands.ikiDetailedSupported(health,"qa")&&HubLocalCommands.ikiTransferSupported(health,"qa")&&HubLocalCommands.ikiTemplateSupported(health,"qa")&&HubLocalCommands.ikiPoseSupported(health,"qa"));
   check(!HubLocalCommands.ikiPoseSupported(health,"other"));check(HubLocalCommands.ikiEditTypes(true,true,true,true,true).length()==28);
   JSONArray poseEdits=new JSONArray().put(new JSONObject().put("type","parameter.create"));
   boolean noPose=false;try{HubLocalCommands.requireAdvancedCapability(poseEdits,true,true,true,true,false);}catch(IOException e){noPose=true;}check(noPose);
   HubLocalCommands.requireAdvancedCapability(poseEdits,true,true,true,true,true);
   check(!HubLocalCommands.ikiPhysicsSupported(health,"qa"));
   health.put("avatar_iki_agent_rig_protocol",HubLocalCommands.AGENT_PHYSICS_PROTOCOL);
   check(HubLocalCommands.ikiPoseSupported(health,"qa")&&HubLocalCommands.ikiPhysicsSupported(health,"qa"));
   check(!HubLocalCommands.ikiPhysicsSupported(health,"other"));check(HubLocalCommands.ikiEditTypes(true,true,true,true,true,true).length()==29);
   JSONArray physicsEdits=new JSONArray().put(new JSONObject().put("type","physics.tune_batch"));
   boolean noPhysics=false;try{HubLocalCommands.requireAdvancedCapability(physicsEdits,true,true,true,true,true,false);}catch(IOException e){noPhysics=true;}check(noPhysics);
   HubLocalCommands.requireAdvancedCapability(physicsEdits,true,true,true,true,true,true);
   health.put("avatar_iki_agent_rig_protocol",HubLocalCommands.AGENT_DETAILED_PROTOCOL);
   JSONArray detailedEdits=new JSONArray().put(new JSONObject().put("type","mesh.smooth").put("id","face").put("points",new JSONArray().put(4)).put("strength",0.5));
   boolean noDetailed=false;try{HubLocalCommands.requireAdvancedCapability(detailedEdits,true,false);}catch(IOException e){noDetailed=true;}check(noDetailed);
   HubLocalCommands.requireAdvancedCapability(detailedEdits,true,true);
   health.put("avatar_iki_agent_rig_protocol",HubLocalCommands.AGENT_ADVANCED_PROTOCOL);
   JSONArray advancedEdits=new JSONArray().put(new JSONObject().put("type","part.blend").put("id","face").put("mode","screen"));
   boolean noAdvanced=false;try{HubLocalCommands.requireAdvancedCapability(advancedEdits,false);}catch(IOException e){noAdvanced=true;}check(noAdvanced);
   HubLocalCommands.requireAdvancedCapability(advancedEdits,true);
   health.put("avatar_iki_agent_write_protocol","wrong");check(!HubLocalCommands.ikiAdvancedSupported(health,"qa"));
   health.put("avatar_iki_agent_write_protocol",HubLocalCommands.AGENT_WRITE_PROTOCOL);
   check(!HubLocalCommands.ikiAgentCheckpointSupported(health,"qa"));
   health.put("avatar_iki_agent_checkpoint_protocol",HubLocalCommands.AGENT_CHECKPOINT_PROTOCOL);
   check(HubLocalCommands.ikiAgentCheckpointSupported(health,"qa"));check(!HubLocalCommands.ikiAgentCheckpointSupported(health,"other"));
   check(HubReplayCache.tracked("iki.create")&&HubReplayCache.tracked("iki.edit"));
   health.put("avatar_iki_agent_protocol","wrong");check(!HubLocalCommands.ikiAgentWriteSupported(health,"qa"));health.put("avatar_iki_agent_protocol",HubLocalCommands.AGENT_PROTOCOL);
   health.put("avatar_iki_protocol","wrong");check(!HubLocalCommands.ikiAgentSupported(health,"qa"));check(!HubLocalCommands.ikiAgentWriteSupported(health,"qa"));
   JSONObject identity=new JSONObject().put("model_id","SBR Avatar.sbrmesh3").put("sha256","a".repeat(64));
   for(String op:Arrays.asList("iki.agent_list","iki.agent_plan","iki.agent_review")){
    JSONObject arg=op.endsWith("list")?page:identity;
    HubLocalCommands.Request agent=HubLocalCommands.parse(req(op,arg,1100),1000);
    check(HubLocalCommands.ikiOperation(op)&&!HubLocalCommands.ikiWritesModel(op)&&!HubReplayCache.tracked(op));
    boolean noScope=false;try{HubLocalCommands.execute(agent,1001,images,rigs,models);}catch(IOException e){noScope=true;}check(noScope);
    boolean revoked=false;try{HubLocalCommands.execute(agent,1001,images,rigs,models,"qa",true,()->false);}catch(IOException e){revoked=true;}check(revoked);
    check(HubLocalCommands.execute(agent,1001,images,rigs,models,"qa",true,()->true).getJSONObject("result").getString("operation").equals(op));
    JSONObject extra=new JSONObject(arg.toString()).put("script","arbitrary");reject(req(op,extra,1100));
   }
   reject(req("iki.agent_review",new JSONObject().put("model_id","../bad.sbrmesh3").put("sha256","a".repeat(64)),1100));
   reject(req("iki.agent_plan",new JSONObject().put("model_id","SBR Avatar.sbrmesh3").put("sha256","bad"),1100));
   reject(req("iki.inspect",new JSONObject().put("model_id","../bad.iki").put("sha256","a".repeat(64)).put("offset",0),1100));
   JSONObject layer=new JSONObject().put("name","face.png").put("sha256","a".repeat(64));
   JSONObject input=new JSONObject().put("layers",new JSONArray().put(layer));
   check(HubLocalCommands.parse(req("iki.prepare_layers",input,1100),1000).op.equals("iki.prepare_layers"));
   reject(req("iki.prepare_layers",new JSONObject().put("layers",new JSONArray().put(layer).put(layer)),1100));
   JSONObject framedRow=new JSONObject(layer.toString()).put("x",489).put("y",176).put("width",133).put("height",112);
   JSONObject framed=new JSONObject().put("canvas",new JSONObject().put("width",1122).put("height",1402)).put("layers",new JSONArray().put(framedRow));
   check(HubLocalCommands.parse(req("iki.prepare_layers",framed,1100),1000).op.equals("iki.prepare_layers"));
   for(String field:Arrays.asList("x","y","width","height")){
    JSONObject invalid=new JSONObject(framed.toString());invalid.getJSONArray("layers").getJSONObject(0).put(field,-1);
    reject(req("iki.prepare_layers",invalid,1100));
   }
   JSONObject fractional=new JSONObject(framed.toString());fractional.getJSONArray("layers").getJSONObject(0).put("x",0.5);
   reject(req("iki.prepare_layers",fractional,1100));
   JSONObject duplicate=new JSONObject(framed.toString());duplicate.getJSONArray("layers").put(new JSONObject(framedRow.toString()).put("name","FACE.png"));
   reject(req("iki.prepare_layers",duplicate,1100));
   JSONObject over=new JSONObject(framed.toString());over.getJSONArray("layers").getJSONObject(0).put("x",1122);
   reject(req("iki.prepare_layers",over,1100));
   JSONObject many=new JSONObject(framed.toString());JSONArray crops=new JSONArray();
   for(int i=0;i<29;i++)crops.put(new JSONObject(framedRow.toString()).put("name","extra_body_"+i+".png"));
   many.put("layers",crops);check(IkiLayerBundle.framedManifest(many).frames.size()==29);
   many.getJSONObject("canvas").put("width",2048).put("height",2048);reject(req("iki.prepare_layers",many,1100));
   JSONObject create=new JSONObject().put("source_sha256","a".repeat(64));
   check(HubLocalCommands.parse(req("iki.create",create,1100),1000).op.equals("iki.create"));
   JSONObject original=new JSONObject(req("iki.create",create,900)).put("request_id","old-create");
   JSONObject checkpoint=new JSONObject().put("original",original);
   HubLocalCommands.Request recovery=HubLocalCommands.parse(req("iki.agent_checkpoint",checkpoint,1100),1000);
   check(HubLocalCommands.checkpointOriginal(recovery.args).id.equals("old-create"));
   check(!HubReplayCache.tracked(recovery.op)&&!HubLocalCommands.ikiWritesModel(recovery.op));
   boolean refused=false;try{HubLocalCommands.execute(recovery,1001,images,rigs,models);}catch(IOException e){refused=true;}check(refused);
   check(HubLocalCommands.execute(recovery,1001,images,rigs,models,"qa",true,()->true).getJSONObject("result").getString("operation").equals("iki.agent_checkpoint"));
   reject(req("iki.agent_checkpoint",new JSONObject().put("original",new JSONObject(req("iki.agent_list",page,900))),1100));
   reject(req("iki.agent_checkpoint",new JSONObject().put("original",new JSONObject(req("iki.agent_checkpoint",checkpoint,900))),1100));
   reject(req("iki.agent_checkpoint",new JSONObject().put("original",new JSONObject(req("iki.create",create,0))),1100));
   reject(req("iki.create",new JSONObject().put("source_sha256","bad"),1100));
   JSONObject clip=new JSONObject().put("description","QA").put("duration",1).put("fadeIn",0).put("fadeOut",0)
     .put("curves",new JSONArray().put(new JSONObject().put("parameter","ParamAngleX").put("interpolation","linear").put("keys",new JSONArray().put(new JSONArray().put(0).put(0)))));
   JSONObject motion=new JSONObject(identity.toString()).put("clip",clip).put("options",new JSONObject().put("repeat",1).put("loop","Idle").put("expression","").put("next",""));
   check(HubLocalCommands.parse(req("iki.motion_review",motion,1100),1000).op.equals("iki.motion_review"));
   motion.put("frame",60);check(HubLocalCommands.parse(req("iki.motion_preview",motion,1100),1000).op.equals("iki.motion_preview"));
   reject(req("iki.motion_preview",new JSONObject(motion.toString()).put("frame",3901),1100));
   reject(req("iki.motion_review",motion,1100));
   check(HubLocalCommands.parse(req("iki.source_verify",create,1100),1000).op.equals("iki.source_verify"));
   check(!HubReplayCache.tracked("iki.motion_preview")&&!HubReplayCache.tracked("iki.source_verify"));
   JSONObject preview=new JSONObject().put("model_id","Iki Avatar.iki").put("sha256","a".repeat(64)).put("pose",new JSONObject());
   check(HubLocalCommands.parse(req("iki.preview",preview,1100),1000).op.equals("iki.preview"));
   preview.getJSONObject("pose").put("AngleX","bad");reject(req("iki.preview",preview,1100));
   JSONObject edit=new JSONObject().put("model_id","Iki Avatar.iki").put("sha256","b".repeat(64)).put("edits",new JSONArray().put(new JSONObject().put("type","part.order").put("id","face").put("value",2)));
   check(HubLocalCommands.parse(req("iki.edit",edit,1100),1000).op.equals("iki.edit"));
   edit.put("model_id","SBR Avatar.sbrmesh3");check(HubLocalCommands.parse(req("iki.edit",edit,1100),1000).op.equals("iki.edit"));
   reject(req("iki.inspect",new JSONObject().put("model_id","../bad.sbrmesh3").put("sha256","a".repeat(64)).put("offset",0),1100));
   edit.put("edits",advancedEdits);check(HubLocalCommands.parse(req("iki.edit",edit,1100),1000).op.equals("iki.edit"));
   edit.put("edits",new JSONArray().put(new JSONObject().put("type","part.blend").put("id","face").put("mode","screen").put("script","bad")));reject(req("iki.edit",edit,1100));
   edit.put("edits",new JSONArray().put(new JSONObject().put("type","eval")));reject(req("iki.edit",edit,1100));
   reject(req("project.delete",empty,1100));reject(req("project.list",new JSONObject().put("path","/"),1100));reject(req("model.inspect",new JSONObject().put("model_id","../a.sbrmesh"),1100));
   reject(req("project.list",empty,1000));reject(req("project.list",empty,1601));reject("x".repeat(8193));
   HubLocalCommands.Request expired=HubLocalCommands.parse(req("project.list",empty,1100),1000);boolean rejected=false;try{HubLocalCommands.execute(expired,1100,images,rigs,models);}catch(Exception e){rejected=true;}check(rejected);
   check(images.revisions(id).size()==2&&rigs.revisions(rig).size()==1);
  }finally{images.delete(id);rigs.delete(rig);images.root.delete();rigs.root.delete();temp.delete();}
  System.out.println("Local Avatar read-only commands: real revision store, validated Mesh, expiry and allowlist passed");
 }
}
