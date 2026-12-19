package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.Comparator;
import org.json.JSONObject;
public final class HubDirectJournalTest{
 static int checks;
 interface Action{void run()throws Exception;}
 static void ok(boolean b){if(!b)throw new AssertionError();checks++;}
 static void reject(Action a)throws Exception{try{a.run();}catch(Exception e){checks++;return;}throw new AssertionError("Accepted invalid journal transition");}
 static HubDirectSession.Session session(String id,String lease,String token,long epoch,boolean get)throws Exception{
  JSONObject a=new JSONObject().put("transfer_id",id).put("sha256","a".repeat(64)).put("total_bytes",118);
  if(!get)a.put("project_id","12345678-1234-1234-1234-123456789abc").put("revision",1);
  HubDirectSession.Request r=HubDirectSession.parse("install","req",lease,get?"asset.fetch":"draft.preview_upload",1100,a,1000);
  return HubDirectSession.negotiate(r,r.binding().put("session",token).put("permission_epoch",epoch).put("module_epoch",3).put("expires_at",1080),1100,1000);
 }
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("direct-journal").toFile();
  try{
   String lease="l".repeat(20),token="s".repeat(20);
   HubDirectSession.Session s=session("upload",lease,token,2,false);HubDirectJournal j=new HubDirectJournal(root);
   ok("absent".equals(j.state(s)));j.beginUpload(s);
   ok("intent".equals(new HubDirectJournal(root).state(s)));
   reject(()->new HubDirectJournal(root).beginUpload(s));reject(()->j.acknowledged(s));
   JSONObject r=new JSONObject().put("protocol","sbr-avatar-direct-upload/1").put("transfer_id","upload").put("sha256","a".repeat(64)).put("content_type","image/png").put("total_bytes",118).put("stored",true);
   reject(()->j.verifiedUpload(s,new JSONObject(r.toString()).put("stored",false)));
   j.verifiedUpload(s,r);ok("verified".equals(new HubDirectJournal(root).state(s)));
   reject(()->j.beginUpload(s));reject(()->j.state(session("upload","x".repeat(20),token,2,false)));
   reject(()->j.state(session("upload",lease,"x".repeat(20),2,false)));reject(()->j.state(session("upload",lease,token,3,false)));
   j.acknowledged(s);j.acknowledged(s);ok("acknowledged".equals(new HubDirectJournal(root).state(s)));
   HubDirectSession.Session g=session("download",lease,token,2,true);j.beginDownload(g);
   ok("intent".equals(new HubDirectJournal(root).state(g)));reject(()->j.beginDownload(g));reject(()->j.acknowledged(g));
   reject(()->j.state(session("download","x".repeat(20),token,2,true)));
   j.verifiedDownload(g);ok("verified".equals(new HubDirectJournal(root).state(g)));j.acknowledged(g);
   ok("acknowledged".equals(new HubDirectJournal(root).state(g)));reject(()->j.beginUpload(g));
   for(File file:root.listFiles())ok(!Files.readString(file.toPath()).contains(token));
   for(int i=2;i<72;i++)j.verifiedDownload(session("get"+i,lease,token,2,true));
   j.verifiedDownload(session("overflow",lease,token,2,true));
   HubDirectJournal full=new HubDirectJournal(root,()->LibraryStorage.RESERVE);
   reject(()->full.beginDownload(session("low-disk",lease,token,2,true)));
   // Migrate nothing automatically. A legacy acknowledged archive still
   // remains discoverable and keeps its original binding.
   File archive=new File(root,"acknowledged");ok(archive.mkdir());
   String archived=MeshRevision.hash(s.request.installation+"\n"+s.request.id)+".json";
   Files.move(new File(root,archived).toPath(),new File(archive,archived).toPath());
   HubDirectJournal later=new HubDirectJournal(root);
   later.beginDownload(session("next",lease,token,2,true));
   ok(new File(archive,archived).isFile());
   ok("acknowledged".equals(later.state(s)));ok("acknowledged".equals(later.state(g)));
   reject(()->later.beginUpload(s));
   reject(()->later.state(session("upload","x".repeat(20),token,2,false)));
   ok("intent".equals(later.state(session("next",lease,token,2,true))));
   System.out.println("Direct receipt journal: "+checks+" checks passed");
  }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){for(Path f:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(f);}}
 }
}
