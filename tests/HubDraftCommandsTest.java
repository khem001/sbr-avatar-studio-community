package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public final class HubDraftCommandsTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 static HubLocalCommands.Request req(String id,String op,JSONObject a,long now)throws Exception{return HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",id).put("operation",op).put("expires_at",now+120).put("args",a).toString(),now);}
 public static void main(String[] argv)throws Exception{
  File dir=Files.createTempDirectory("draft-cmd").toFile();CreatorProjectStore rigs=new CreatorProjectStore(dir,RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
  long now=System.currentTimeMillis()/1000;String mesh=MeshPack.validate(BenchmarkFixture.model(24));
  HubLocalCommands.Models models=new HubLocalCommands.Models(){public List<String> ids(){return Collections.singletonList("QA.sbrmesh");}public MeshImportReview inspect(String id)throws Exception{return MeshImportReview.prepare(id,mesh);}};
  JSONObject create=new JSONObject().put("model_id","QA.sbrmesh").put("base_sha256",MeshRevision.hash(mesh)).put("name","QA");
  HubLocalCommands.Request request=req("create-1","draft.create",create,now);JSONObject result=HistoricalDraftExecutor.execute(request,rigs,models,"device-qa",()->true);
  String id=result.getString("project_id");check(result.getLong("revision")==1);check(HistoricalDraftExecutor.execute(request,rigs,models,"device-qa",()->true).getLong("revision")==1);
  JSONObject args=new JSONObject().put("project_id",id).put("revision",1).put("operations",new JSONArray().put(new JSONObject().put("type","layer.set").put("layer_id","layer0").put("fields",new JSONObject().put("opacity",0.4))));
  HubLocalCommands.Request patch=req("patch-1","draft.patch",args,now);
  check(HistoricalDraftExecutor.execute(patch,rigs,models,"device-qa",()->true).getLong("revision")==2);check(HistoricalDraftExecutor.execute(patch,rigs,models,"device-qa",()->true).getLong("revision")==2);
  boolean conflict=false;try{HistoricalDraftExecutor.execute(req("patch-2","draft.patch",args,now),rigs,models,"device-qa",()->true);}catch(Exception e){conflict=true;}check(conflict&&rigs.revisions(id).size()==2);
  JSONObject read=new JSONObject().put("project_id",id).put("revision",2).put("layer_id","layer0").put("offset",0);
  JSONObject tex=HistoricalDraftExecutor.execute(req("read-1","draft.texture",read,now),rigs,models,"device-qa",()->true);check(Base64.getDecoder().decode(tex.getString("base64"))[0]==(byte)137);
  JSONObject restore=new JSONObject().put("project_id",id).put("revision",2).put("from_revision",1);
  check(HistoricalDraftExecutor.execute(req("restore-1","draft.restore",restore,now),rigs,models,"device-qa",()->true).getLong("revision")==3);
  boolean denied=false;try{HistoricalDraftExecutor.execute(req("deny","draft.restore",restore,now),rigs,models,"device-qa",()->false);}catch(Exception e){denied=true;}check(denied);
  rigs.delete(id);dir.delete();System.out.println("Creator draft commands: real store, patch, immutable restore, conflict, retry and texture read passed");
 }
}
