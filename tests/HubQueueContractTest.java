package com.sbr.avatar;
import org.json.*;
public class HubQueueContractTest{
 static void check(boolean value){if(!value)throw new AssertionError();}
 static void reject(JSONObject v,String id)throws Exception{boolean rejected=false;try{HubQueueContract.lease(v,id,1000);}catch(Exception e){rejected=true;}check(rejected);}
 public static void main(String[] args)throws Exception{
  String id="device-qa",token="lease_abcdefghijklmnop";
  JSONObject health=new JSONObject().put("app_id","avatar").put("protocol","sbr-hub/1").put("installation_id",id).put("state","active");
  check(!HubQueueContract.supported(health,id));health.put("avatar_queue_protocol",HubQueueContract.CAPABILITY);check(HubQueueContract.supported(health,id));check(!HubQueueContract.supported(health,"other"));
  JSONObject reply=HubQueueContract.pollBody(id).put("state","empty");check(HubQueueContract.lease(reply,id,1000)==null);
  JSONObject req=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","qa-1").put("operation","model.list").put("expires_at",1100).put("args",new JSONObject());
  reply.put("state","leased").put("lease_id",token).put("request",req);
  HubQueueContract.Lease lease=HubQueueContract.lease(reply,id,1000);check(lease.request.id.equals("qa-1"));reject(reply,"wrong");
  reply.put("scope","avatar.write");reject(reply,id);reply.put("scope",HubQueueContract.SCOPE);
  req.put("operation","project.delete");reject(reply,id);req.put("operation","model.list");
  req.put("operation","iki.list").put("args",new JSONObject().put("offset",0));reject(reply,id);
  reply.put("scope",HubQueueContract.CREATOR);check(HubQueueContract.lease(reply,id,1000,HubQueueContract.CREATOR).request.op.equals("iki.list"));
  req.put("operation","model.list").put("args",new JSONObject());reply.put("scope",HubQueueContract.SCOPE);
  JSONObject failure=HubQueueContract.failure(lease),complete=HubQueueContract.completion(id,lease,failure);
  check(complete.getString("request_id").equals("qa-1"));check(!complete.toString().contains("token"));
  JSONObject ack=HubQueueContract.pollBody(id).put("request_id","qa-1").put("lease_id",token).put("state","completed");check(HubQueueContract.acknowledged(ack,id,lease));ack.put("lease_id","wrong");check(!HubQueueContract.acknowledged(ack,id,lease));
  System.out.println("Avatar queue negotiation, scope, lease and receipt guards passed");
 }
}
