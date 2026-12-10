package com.sbr.avatar;
import java.io.IOException;
import org.json.*;
public final class HubDirectSessionTest{
 static int checks;
 interface Action{void run()throws Exception;}
 static void ok(boolean v){if(!v)throw new AssertionError();checks++;}
 static void reject(Action a)throws Exception{try{a.run();}catch(Exception e){checks++;return;}throw new AssertionError("Direct contract accepted bad value");}
 public static void main(String[] a)throws Exception{
  long now=1000;String lease="l".repeat(20),hash="a".repeat(64);
  JSONObject args=new JSONObject().put("transfer_id","file-1").put("sha256",hash).put("total_bytes",118);
  HubDirectSession.Request r=HubDirectSession.parse("install","req",lease,"asset.fetch",1100,args,now);
  ok(r.bytes==118&&r.project==null&&r.direction.equals(HubDirectSession.GET));
  reject(()->HubDirectSession.parse("install","req",lease,"asset.fetch",1100,new JSONObject(args.toString()).put("url","https://example.org"),now));
  reject(()->HubDirectSession.parse("install","req",lease,"asset.fetch",1100,new JSONObject(args.toString()).put("total_bytes",2097153),now));
  reject(()->HubDirectSession.parse("install","req",lease,"asset.fetch",1100,new JSONObject(args.toString()).put("total_bytes","118"),now));
  reject(()->HubDirectSession.parse("install","req",lease,"asset.fetch",1601,args,now));
  reject(()->HubDirectSession.parse("install","req",lease,"unknown",1100,args,now));
  JSONObject response=r.binding().put("session","s".repeat(20)).put("permission_epoch",2).put("module_epoch",3).put("expires_at",1080);
  HubDirectSession.Session s=HubDirectSession.negotiate(r,response,1090,now);
  ok(s.expiry==1080&&s.permissionEpoch==2);
  reject(()->HubDirectSession.negotiate(r,response,1079,now));
  reject(()->HubDirectSession.negotiate(r,new JSONObject(response.toString()).put("installation_id","other"),1090,now));
  reject(()->HubDirectSession.negotiate(r,new JSONObject(response.toString()).put("url","https://example.org"),1090,now));
  reject(()->HubDirectSession.negotiate(r,new JSONObject(response.toString()).put("sha256","b".repeat(64)),1090,now));
  reject(()->HubDirectSession.negotiate(r,new JSONObject(response.toString()).put("permission_epoch","2"),1090,now));
  reject(()->HubDirectSession.nativeAck(s,false,now));reject(()->HubDirectSession.nativeAck(s,true,1080));
  JSONObject ack=HubDirectSession.nativeAck(s,true,now);
  ok("native_stored".equals(ack.getString("state"))&&!ack.has("session"));
  ok("completed".equals(HubDirectSession.status(s,s.evidence("completed"),now)));
  reject(()->HubDirectSession.status(s,s.evidence("server_stored"),now));
  reject(()->HubDirectSession.status(s,s.evidence("completed").put("module_epoch",4),now));
  reject(()->HubDirectSession.status(s,s.evidence("completed").put("lease_id","x".repeat(20)),now));
  JSONObject health=new JSONObject().put("state","active").put("app_id","avatar").put("installation_id","install").put("protocol","sbr-hub/1").put("avatar_queue_protocol","sbr-avatar-queue/1").put("avatar_creator_protocol","sbr-avatar-creator/1");
  ok(!HubDirectSession.enabled(health,"install"));health.put("avatar_direct_session_protocol",HubDirectSession.PROTOCOL).put("avatar_direct_qa_enabled",true);ok(HubDirectSession.enabled(health,"install"));ok(!HubDirectSession.enabled(health,"other"));
  health.put("avatar_direct_qa_enabled","true");ok(!HubDirectSession.enabled(health,"install"));
  health.put("avatar_direct_qa_enabled",true);
  ok(HubDirectSession.qaAllowed(true,health,"install","avatar.creator"));
  ok(!HubDirectSession.qaAllowed(false,health,"install","avatar.creator"));
  ok(!HubDirectSession.qaAllowed(true,health,"install","avatar.read"));
  ok(!HubDirectSession.qaAllowed(true,health,"other","avatar.creator"));
  ok(HubDirectSession.candidateLease(new JSONObject().put("request",new JSONObject().put("operation","asset.fetch"))));
  ok(!HubDirectSession.candidateLease(new JSONObject().put("request",new JSONObject().put("operation","draft.get"))));
  ok(!HubDirectSession.candidateLease(new JSONObject()));
  JSONObject upload=new JSONObject(args.toString()).put("project_id","12345678-1234-1234-1234-123456789abc").put("revision",1);
  HubDirectSession.Request u=HubDirectSession.parse("install","req",lease,"draft.preview_upload",1100,upload,now);
  ok(u.revision==1&&u.direction.equals(HubDirectSession.PUT));
  reject(()->HubDirectSession.parse("install","req",lease,"draft.preview_upload",1100,new JSONObject(upload.toString()).put("revision",9007199254740992L),now));
  reject(()->HubDirectSession.negotiate(r,new JSONObject(response.toString()).put("module_epoch",9007199254740992L),1090,now));
  ok(s.statusRequest().length()==15&&r.binding().length()==12&&ack.length()==17);
  reject(()->HubDirectSession.parse("install","req",lease,"draft.preview_upload",1100,new JSONObject(upload.toString()).put("path","/data/test"),now));
  JSONObject receipt=new JSONObject().put("protocol","sbr-avatar-direct-upload/1").put("transfer_id",u.id).put("sha256",hash).put("content_type","image/png").put("total_bytes",118).put("stored",true);
  ok(HubDirectSession.uploadReceipt(u,receipt).getBoolean("stored"));
  reject(()->HubDirectSession.uploadReceipt(u,new JSONObject(receipt.toString()).put("stored","true")));
  reject(()->HubDirectSession.uploadReceipt(u,new JSONObject(receipt.toString()).put("total_bytes","118")));
  reject(()->HubDirectSession.uploadReceipt(u,new JSONObject(receipt.toString()).put("extra",true)));
  HubDirectSession.Session us=HubDirectSession.negotiate(u,u.binding().put("session","s".repeat(20)).put("permission_epoch",2).put("module_epoch",3).put("expires_at",1080),1090,now);
  JSONObject envelope=new JSONObject().put("protocol",HubDirectSession.RECEIPT_PROTOCOL).put("binding",us.statusRequest()).put("state","server_stored").put("receipt",receipt);
  ok(!HubDirectSession.receiptEnabled(health,"install"));
  health.put("avatar_direct_receipt_reconciliation_protocol",HubDirectSession.RECEIPT_PROTOCOL);
  ok(HubDirectSession.receiptEnabled(health,"install"));ok(!HubDirectSession.receiptEnabled(health,"other"));
  ok(HubDirectSession.recoveredReceipt(us,envelope,now).getBoolean("stored"));
  ok(HubDirectSession.recoveredReceipt(us,new JSONObject(envelope.toString()).put("state","completed"),now).getBoolean("stored"));
  reject(()->HubDirectSession.recoveredReceipt(us,envelope,1080));
  reject(()->HubDirectSession.recoveredReceipt(s,envelope,now));
  reject(()->HubDirectSession.recoveredReceipt(us,new JSONObject(envelope.toString()).put("state","stream"),now));
  reject(()->HubDirectSession.recoveredReceipt(us,new JSONObject(envelope.toString()).put("extra",true),now));
  reject(()->HubDirectSession.recoveredReceipt(us,new JSONObject(envelope.toString()).put("protocol","other"),now));
  reject(()->HubDirectSession.recoveredReceipt(us,new JSONObject(envelope.toString()).put("binding",us.statusRequest().put("permission_epoch",99)),now));
  reject(()->HubDirectSession.recoveredReceipt(us,new JSONObject(envelope.toString()).put("receipt",new JSONObject(receipt.toString()).put("sha256","b".repeat(64))),now));
  ok(HubDirectSession.recoveryRequired(new JSONObject().put("state","empty").put("recovery_required",true)));
  ok(!HubDirectSession.recoveryRequired(new JSONObject().put("state","empty").put("recovery_required","true")));
  ok(!HubDirectSession.recoveryRequired(new JSONObject().put("state","leased").put("recovery_required",true)));
  System.out.println("Direct session proposal: "+checks+" contract checks passed");
 }
}
