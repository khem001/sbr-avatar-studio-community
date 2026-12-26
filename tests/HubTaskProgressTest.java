package com.sbr.avatar;
import org.json.JSONObject;
public final class HubTaskProgressTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  HubTaskProgress p=new HubTaskProgress();check(!p.view(100).visible);
  long t=p.begin("iki.prepare_layers",100);check(p.view(100).active&&!p.view(100).determinate());
  check(p.progress(t,50,100,"bytes",101));check(p.view(101).percent()==50);check(!p.progress(t,49,100,"bytes",101));check(!p.progress(t,101,100,"bytes",101));
  check(p.phase(t,"รอ ACK",102));check(!p.view(102).determinate());check(p.finish(t,"Hub รับผลคำสั่ง",103));check(!p.view(103).active);check(!p.progress(t,100,100,"bytes",104));check(!p.view(164).visible);
  long next=p.begin("iki.create",165);check(!p.phase(t,"old",165));check(p.interrupt(166));check(!p.view(166).active);check(!p.finish(next,"late",167));
  JSONObject h=new JSONObject().put("avatar_task_progress_protocol",HubTaskProgress.PROTOCOL).put("installation_id","device").put("permission_epoch",3).put("module_epoch",0);
  JSONObject x=new JSONObject().put("protocol",HubTaskProgress.PROTOCOL).put("installation_id","device").put("scope","avatar.creator").put("permission_epoch",3).put("module_epoch",0).put("job_id","job1").put("stage","transfer").put("state","transferring").put("revision",1).put("updated_at",200).put("completed_layers",2).put("total_layers",6).put("transferred_bytes",20).put("total_bytes",100);
  JSONObject reply=new JSONObject().put("protocol","sbr-avatar-queue/1").put("installation_id","device").put("scope","avatar.creator").put("task_progress",x);
  HubTaskProgress.Remote remote=HubTaskProgress.parse(reply,h,"device","avatar.creator",200);check(remote!=null&&p.remote(remote));check(p.view(200).active&&p.view(200).percent()==20);
  x.put("file_name","eye_L.png").put("blocked_reason","network");check(HubTaskProgress.parse(reply,h,"device","avatar.creator",200).fileName.equals("eye_L.png"));x.put("file_name","../secret");check(HubTaskProgress.parse(reply,h,"device","avatar.creator",200).fileName.isEmpty());x.remove("file_name");x.remove("blocked_reason");
  check(!p.remote(remote));check(HubTaskProgress.parse(reply,h,"other","avatar.creator",200)==null);check(HubTaskProgress.parse(reply,h,"device","avatar.read",200)==null);check(HubTaskProgress.parse(reply,h,"device","avatar.creator",801)==null);
  x.put("permission_epoch",4);check(HubTaskProgress.parse(reply,h,"device","avatar.creator",200)==null);x.put("permission_epoch",3);
  x.put("completed_layers",7);check(HubTaskProgress.parse(reply,h,"device","avatar.creator",200)==null);x.put("completed_layers",6).put("transferred_bytes",100).put("revision",2).put("state","completed").put("stage","complete");
  check(p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",200)));check(!p.view(200).active);check(!p.remote(remote));p.clearRemote();check(!p.view(800).visible);
  x.put("job_id","job2").put("revision",1).put("updated_at",300).put("stage","preview").put("state","waiting_native");
  check(p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",300)));
  long preview=p.begin("iki.preview",301);check(p.view(301).active);
  check(p.finishFailed(preview,"คำสั่งล้มเหลว · Hub รับผลแล้ว",302));
  check(!p.view(302).active&&p.view(302).detail.contains("สถานะ Hub ล่าสุด")&&p.view(302).detail.contains("คำสั่งล้มเหลว"));
  check(!p.view(370).active); // remote snapshot remains, local terminal line expires
  check(!p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",302)));
  x.put("revision",2).put("updated_at",303);
  check(p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",303))&&p.view(303).active);
  long other=p.begin("iki.agent_list",304);check(p.finishFailed(other,"failed",305)&&p.view(305).active);
  long old=p.begin("iki.preview",306);x.put("revision",3).put("updated_at",307);
  check(p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",307)));
  check(p.finishFailed(old,"failed",308)&&p.view(308).active);
  long interrupted=p.begin("iki.preview",309);check(p.interrupt(310)&&!p.view(310).active);
  check(!p.finishFailed(interrupted,"late",311));
  x.put("job_id","job3").put("revision",1).put("updated_at",400).put("stage","motion").put("state","waiting_native");
  check(p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",400)));
  long motion=p.begin("iki.motion_review",401);
  check(p.view(401).active&&!p.view(401).determinate());
  check(p.view(401).detail.contains("ตรวจการเคลื่อนไหว")&&p.view(401).detail.contains("ภาพที่ Hub ยืนยันแล้ว 6/6 Layer")&&!p.view(401).detail.contains("ไบต์"));
  check(p.finishFailed(motion,"ตรวจการเคลื่อนไหวแล้ว · Hub ปฏิเสธผล (400)",402));
  check(!p.view(402).active&&p.view(402).detail.contains("สถานะ Hub ล่าสุด")&&p.view(402).detail.contains("400"));
  check(!p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",402)));
  x.put("revision",2).put("updated_at",403);
  check(p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",403))&&p.view(403).active);
  long unrelated=p.begin("iki.agent_list",404);
  check(p.finishFailed(unrelated,"failed",405)&&p.view(405).active);
  long oldMotion=p.begin("iki.motion_review",406);x.put("revision",3).put("updated_at",407);
  check(p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",407)));
  check(p.finishFailed(oldMotion,"failed",408)&&p.view(408).active);
  x.put("revision",4).put("updated_at",409).put("stage","cancelled").put("state","cancelled");
  check(p.remote(HubTaskProgress.parse(reply,h,"device","avatar.creator",409))&&!p.view(409).active);
  System.out.println("HubTaskProgressTest passed");
 }
}
