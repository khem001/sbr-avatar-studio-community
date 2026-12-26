package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public final class HubPublishPolicyTest{
 static void check(boolean v){if(!v)throw new AssertionError();}
 static HubLocalCommands.Request request(String op,JSONObject a,long now)throws Exception{return HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","publish-test").put("operation",op).put("expires_at",now+120).put("args",a).toString(),now);}
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("publish-qa").toFile();CreatorProjectStore rigs=new CreatorProjectStore(root,RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
  String mesh=MeshPack.validate(BenchmarkFixture.model(24));String id=CreatorProjectStore.newId();
  String meta=new JSONObject().put("version",1).put("type","sbr-rig-draft").put("name","QA").toString();rigs.saveExpected(id,0,f->RigDraftArchive.save(f,meta,mesh));
  long now=System.currentTimeMillis()/1000;int[] calls={0};
  HubLocalCommands.Models models=new HubLocalCommands.Models(){
   public List<String> ids(){return Collections.emptyList();}
   public MeshImportReview inspect(String i)throws Exception{throw new IOException();}
   public JSONObject publish(String project,long revision,String clean,String title,java.util.function.BooleanSupplier p)throws Exception{if(!p.getAsBoolean())throw new IOException();calls[0]++;check(clean.equals(mesh)&&title.equals("QA model"));return new JSONObject().put("model_id","QA.sbrmesh");}
  };
  JSONObject a=new JSONObject().put("project_id",id).put("revision",1);
  JSONObject valid=HistoricalDraftExecutor.execute(request("draft.validate",a,now),rigs,models,"qa",()->true);check(valid.getBoolean("ready")&&valid.getInt("layers")==24&&calls[0]==0);
  a.put("name","QA model").put("base_sha256",valid.getString("normalized_sha256"));
  check(HistoricalDraftExecutor.execute(request("draft.publish",a,now),rigs,models,"qa",()->true).getString("model_id").equals("QA.sbrmesh")&&calls[0]==1);
  boolean denied=false;try{HistoricalDraftExecutor.execute(request("draft.publish",a,now),rigs,models,"qa",()->false);}catch(Exception e){denied=true;}check(denied&&calls[0]==1);
  a.put("base_sha256","0".repeat(64));denied=false;try{HistoricalDraftExecutor.execute(request("draft.publish",a,now),rigs,models,"qa",()->true);}catch(Exception e){denied=true;}check(denied&&calls[0]==1);
  a.put("base_sha256",valid.getString("normalized_sha256"));rigs.saveExpected(id,1,f->RigDraftArchive.save(f,meta,mesh));denied=false;try{HistoricalDraftExecutor.execute(request("draft.publish",a,now),rigs,models,"qa",()->true);}catch(Exception e){denied=true;}check(denied&&calls[0]==1);
  denied=false;try{HubPublishPolicy.rights(" ");}catch(Exception e){denied=true;}check(denied);
  rigs.delete(id);root.delete();System.out.println("Publication contract: final validation, exact revision and hash, permission, no stale publication");
 }
}
