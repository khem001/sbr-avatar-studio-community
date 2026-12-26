package com.sbr.avatar;

import org.json.JSONObject;

/** Bounded latest-state projection, not an execution ledger or authorization. */
final class HubTaskProgress {
 static final String PROTOCOL="sbr-avatar-task-progress/1";
 static final long MAX_AGE=600, MAX_BYTES=268435456L;
 static final String[] STAGES={"initial_capacity","preflight","transfer","prepare_layers","source_verify","create","rig","motion","preview","complete","waiting","cancelled"};
 static final String[] STATES={"queued","processing","transferring","waiting_native","waiting_user","blocked","completed","cancelled","failed"};
 private static boolean oneOf(String s,String[] values){for(String v:values)if(v.equals(s))return true;return false;}
 private static long number(JSONObject o,String field)throws Exception{
  Object n=o.get(field);if(!(n instanceof Integer)&&!(n instanceof Long))throw new IllegalArgumentException(field);
  long v=((Number)n).longValue();if(v<0||v>9007199254740991L)throw new IllegalArgumentException(field);return v;
 }
 static boolean terminal(String state){return "completed".equals(state)||"cancelled".equals(state)||"failed".equals(state);}
 static final class Remote {
  final String job,stage,state,fileName,reason;final long revision,updated,done,total,bytes,byteTotal;
  Remote(String j,String p,String s,long r,long u,long d,long t,long b,long bt,String file,String why){job=j;stage=p;state=s;revision=r;updated=u;done=d;total=t;bytes=b;byteTotal=bt;fileName=file;reason=why;}
  boolean active(){return !terminal(state)&&!"blocked".equals(state)&&!"waiting_user".equals(state);}
  boolean fresh(long now){return updated<=now+60&&now-updated<=MAX_AGE;}
 }
 static Remote parse(JSONObject reply,JSONObject health,String installation,String scope,long now){
  try{
   if(health==null||!PROTOCOL.equals(health.optString("avatar_task_progress_protocol"))||!installation.equals(health.optString("installation_id"))||
      !"sbr-avatar-queue/1".equals(reply.optString("protocol"))||!installation.equals(reply.optString("installation_id"))||!scope.equals(reply.optString("scope")))return null;
   JSONObject o=reply.optJSONObject("task_progress");if(o==null||(o.length()<14||o.length()>16)||!PROTOCOL.equals(o.optString("protocol"))||!installation.equals(o.optString("installation_id"))||!scope.equals(o.optString("scope")))return null;
   if(number(o,"permission_epoch")!=number(health,"permission_epoch")||number(o,"module_epoch")!=number(health,"module_epoch"))return null;
   String job=o.getString("job_id"),stage=o.getString("stage"),state=o.getString("state");
   if(!job.matches("[A-Za-z0-9_-]{1,80}")||!oneOf(stage,STAGES)||!oneOf(state,STATES))return null;
   long rev=number(o,"revision"),updated=number(o,"updated_at"),done=number(o,"completed_layers"),total=number(o,"total_layers"),bytes=number(o,"transferred_bytes"),bt=number(o,"total_bytes");
   if(total>32||done>total||bt>MAX_BYTES||bytes>bt)return null;
   String file=o.optString("file_name",""),reason=o.optString("blocked_reason","");
   if(!file.matches("[\\p{L}\\p{N}_. -]{1,100}")||file.contains(".."))file="";
   if(!oneOf(reason,new String[]{"network","capacity","permission","receipt","offline","waiting_user","unknown"}))reason="";
   int expected=14+(o.has("file_name")?1:0)+(o.has("blocked_reason")?1:0);if(o.length()!=expected)return null;
   Remote value=new Remote(job,stage,state,rev,updated,done,total,bytes,bt,file,reason);return value.fresh(now)?value:null;
  }catch(Exception ignored){return null;}
 }
 static final class View {
  final String title,detail;final boolean visible,active;final long done,total,updated;
  View(String title,String detail,boolean visible,boolean active,long done,long total,long updated){this.title=title;this.detail=detail;this.visible=visible;this.active=active;this.done=done;this.total=total;this.updated=updated;}
  boolean determinate(){return total>0;}
  int percent(){return total>0?(int)(done*100/total):0;}
 }
 private Remote remote;
 // A local terminal review/preview round may contradict the last remote waiting snapshot.
 // Bind that observation to the exact snapshot, never mutate the remote ledger.
 private Remote localRemote,settledRemote;
 private long serial,ticket,done,total,updated;private String operation="",phase="",unit="";private boolean active;
 synchronized long begin(String op,long now){ticket=++serial;localRemote=remote;settledRemote=null;operation=op!=null&&op.matches("[a-zA-Z0-9_.-]{1,64}")?op:"unknown";phase="รับคำสั่ง";active=true;done=total=0;unit="";updated=now;return ticket;}
 synchronized boolean phase(long t,String value,long now){if(!active||t!=ticket)return false;phase=value;done=total=0;unit="";updated=now;return true;}
 synchronized boolean progress(long t,long d,long max,String u,long now){
  if(!active||t!=ticket||max<=0||max>MAX_BYTES||d<0||d>max||(!"bytes".equals(u)&&!"steps".equals(u)&&!"stored".equals(u)))return false;
  if(unit.equals(u)&&total==max&&d<done)return false;
  done=d;total=max;unit=u;updated=now;return true;
 }
 synchronized boolean finish(long t,String value,long now){if(!phase(t,value,now))return false;active=false;return true;}
 synchronized boolean finishFailed(long t,String value,long now){
  if(!finish(t,value,now))return false;
  if(localRemote!=null&&localRemote==remote&&"waiting_native".equals(remote.state)){
   boolean preview="preview".equals(remote.stage)&&("iki.preview".equals(operation)||"iki.preview_batch".equals(operation)||"iki.preview_read".equals(operation)||"iki.preview_upload".equals(operation));
   boolean motion="motion".equals(remote.stage)&&"iki.motion_review".equals(operation);
   if(preview||motion)settledRemote=remote;
  }
  return true;
 }
 synchronized boolean interrupt(long now){return active&&finishFailed(ticket,"รอบคำสั่งหยุด · ยังไม่ยืนยันผล",now);}
 synchronized boolean remote(Remote r){
  if(r==null)return false;
  if(remote!=null){if(r.job.equals(remote.job)){if(r.revision<=remote.revision||terminal(remote.state))return false;}else if(r.updated<remote.updated)return false;}
  remote=r;settledRemote=null;return true;
 }
 synchronized void clearRemote(){remote=null;localRemote=null;settledRemote=null;}
 synchronized View view(long now){
  boolean localVisible=!operation.isEmpty()&&(active||now-updated<=60);
  Remote r=remote;boolean rv=r!=null&&r.fresh(now),settled=rv&&r==settledRemote;
  if(!localVisible&&!rv)return new View("","",false,false,0,0,0);
  String title=rv?"งานจาก Hub · "+stageLabel(r.stage):operationLabel(operation);
  String detail=rv?stateLabel(r.state):"";
  if(rv&&"transfer".equals(r.stage)){
   if(r.total>0)detail+=" · "+r.done+"/"+r.total+" Layer ที่ยืนยันแล้ว";
   if(r.byteTotal>0)detail+=" · "+r.bytes+"/"+r.byteTotal+" ไบต์ที่ยืนยันแล้ว";
  }else if(rv&&r.total>0)detail+="\nภาพที่ Hub ยืนยันแล้ว "+r.done+"/"+r.total+" Layer";
  if(settled)detail="สถานะ Hub ล่าสุด: "+detail+" · รอบคำสั่งบนเครื่องสิ้นสุดแล้ว";
  if(rv&&!r.fileName.isEmpty())detail+="\nไฟล์: "+r.fileName;
  if(rv&&!r.reason.isEmpty()&&("blocked".equals(r.state)||"waiting_user".equals(r.state)))detail+=" · "+reasonLabel(r.reason);
  if(localVisible){if(!detail.isEmpty())detail+="\n";detail+="บนอุปกรณ์: "+operationLabel(operation)+" · "+phase;if(total>0)detail+=" · "+done+"/"+total+("steps".equals(unit)?" ขั้นตอน (ยังไม่ยืนยันผล)":"stored".equals(unit)?" ไบต์ใน Inbox":" ไบต์ผ่านสตรีม (ยังไม่ยืนยันผล)");}
  long d=0,t=0;
  if(active&&total>0){d=done;t=total;}else if(!active&&rv){if(r.byteTotal>0&&"transferring".equals(r.state)){d=r.bytes;t=r.byteTotal;}else if(r.total>0&&"transfer".equals(r.stage)){d=r.done;t=r.total;}}
  return new View(title,detail,true,active||(rv&&!settled&&r.active()),d,t,Math.max(localVisible?updated:0,rv?r.updated:0));
 }
 static String reasonLabel(String s){switch(s){case "network":return "รอเครือข่าย";case "capacity":return "พื้นที่ไม่พอ";case "permission":return "ตรวจสิทธิ์";case "receipt":return "ตรวจหลักฐานผลเดิม";case "offline":return "รออุปกรณ์";case "waiting_user":return "ต้องการการยืนยัน";default:return "ตรวจรายละเอียดบน Hub";}}
 static String operationLabel(String op){switch(op){
  case "iki.agent_list":return "ตรวจพื้นที่และคลังโมเดล";case "iki.prepare_layers":return "Prepare Layers";case "iki.source_verify":return "ตรวจภาพต้นฉบับ";case "iki.create":return "สร้างโมเดล";case "iki.edit":return "ปรับ Rig";case "iki.agent_plan":return "วางแผน Rig";case "iki.agent_review":return "ตรวจ Rig";case "iki.integrated_review":return "ตรวจ Rig และ Motion";case "iki.motion_review":return "ตรวจการเคลื่อนไหว";case "iki.motion_preview":return "ตัวอย่างการเคลื่อนไหว";case "iki.preview":return "สร้าง Preview";case "iki.preview_batch":return "สร้าง Preview เป็นชุด";case "iki.preview_read":return "อ่าน Preview";case "iki.preview_upload":return "ส่ง Preview";case "asset.direct_get":return "รับภาพ";case "asset.fetch_batch":return "รับ Layer เป็นชุด";case "asset.append":return "รับภาพ";case "asset.status":return "ตรวจ Inbox";case "iki.inbox_status":return "ตรวจ Layer ใน Inbox เป็นชุด";default:return op;}}
 static String stageLabel(String s){switch(s){case "initial_capacity":return "ตรวจพื้นที่";case "preflight":return "ตรวจความพร้อม";case "transfer":return "รับส่งภาพ";case "prepare_layers":return "Prepare Layers";case "source_verify":return "ตรวจภาพต้นฉบับ";case "create":return "สร้างโมเดล";case "rig":return "Auto Rig";case "motion":return "Motion";case "preview":return "Preview";case "complete":return "เสร็จสิ้น";case "cancelled":return "ยกเลิก";default:return "รอดำเนินการ";}}
 static String stateLabel(String s){switch(s){case "queued":return "รอคิว";case "processing":return "กำลังประมวลผล";case "transferring":return "กำลังรับส่ง";case "waiting_native":return "รอ Native ACK";case "waiting_user":return "รอผู้ใช้";case "blocked":return "งานติดขัด";case "completed":return "งานเสร็จแล้ว";case "cancelled":return "ยกเลิกแล้ว";case "failed":return "งานล้มเหลว";default:return "รอสถานะ";}}
}
