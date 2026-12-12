package com.sbr.avatar;
import java.io.IOException;
import org.json.*;
/** New negotiated queue contract. No server support assumed. */
final class HubQueueContract {
 static final String CAPABILITY="sbr-avatar-queue/1",SCOPE="avatar.read",CREATOR="avatar.creator";
 static boolean supported(JSONObject health,String installation){
  return "active".equals(health.optString("state",health.optString("status","")))&&"avatar".equals(health.optString("app_id"))&&installation.equals(health.optString("installation_id"))&&"sbr-hub/1".equals(health.optString("protocol"))&&CAPABILITY.equals(health.optString("avatar_queue_protocol"));
 }
 static JSONObject pollBody(String installation)throws Exception{return pollBody(installation,SCOPE);}
 static JSONObject pollBody(String installation,String scope)throws Exception{if(!SCOPE.equals(scope)&&!CREATOR.equals(scope))throw new IOException("Invalid scope");return new JSONObject().put("protocol",CAPABILITY).put("installation_id",installation).put("scope",scope);}
 static JSONObject directPollBody(String installation,String scope,boolean recovery)throws Exception{
  if(!CREATOR.equals(scope))throw new IOException("Direct creator scope required");
  JSONObject body=pollBody(installation,scope).put("direct_protocol","sbr-avatar-direct-session/1");
  if(recovery)body.put("recovery_only",true);
  return body;
 }
 static final class Lease {
  final String id,scope;final HubLocalCommands.Request request;
  Lease(String i,HubLocalCommands.Request r,String s){id=i;request=r;scope=s;}
 }
 static Lease lease(JSONObject reply,String installation,long now)throws Exception{return lease(reply,installation,now,SCOPE);}
 static Lease lease(JSONObject reply,String installation,long now,String scope)throws Exception{
  if(!CAPABILITY.equals(reply.optString("protocol"))||!installation.equals(reply.optString("installation_id"))||!scope.equals(reply.optString("scope")))throw new IOException("Wrong queue binding");
  if("empty".equals(reply.optString("state"))){if(reply.has("request")||reply.has("lease_id"))throw new IOException("Unexpected command");return null;}
  if(!"leased".equals(reply.optString("state")))throw new IOException("Queue state");
  Object value=reply.get("lease_id");if(!(value instanceof String)||!((String)value).matches("[A-Za-z0-9_-]{20,128}"))throw new IOException("Invalid lease");
  HubLocalCommands.Request request=HubLocalCommands.parse(reply.getJSONObject("request").toString(),now);if((HubDraftCommands.allowed(request.op)||HubLocalCommands.ikiOperation(request.op))&&!CREATOR.equals(scope))throw new IOException("Creator scope required");return new Lease((String)value,request,scope);
 }
 static JSONObject completion(String installation,Lease lease,JSONObject result)throws Exception{
  if(!lease.request.id.equals(result.optString("request_id"))||!lease.request.op.equals(result.optString("operation"))||!HubLocalCommands.PROTOCOL.equals(result.optString("protocol"))||!"android-local".equals(result.optString("source")))throw new IOException("Wrong result");
  String status=result.optString("status");if(!"ok".equals(status)&&!"error".equals(status))throw new IOException("Invalid result status");
  if("ok".equals(status)&&!(result.opt("result") instanceof JSONObject)||"error".equals(status)&&!(result.opt("error") instanceof String))throw new IOException("Invalid result body");
  return pollBody(installation,lease.scope).put("lease_id",lease.id).put("request_id",lease.request.id).put("result",result);
 }
 static JSONObject failure(Lease lease)throws Exception{return new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",lease.request.id).put("operation",lease.request.op).put("source","android-local").put("status","error").put("error","local_command_failed");}
 static boolean acknowledged(JSONObject reply,String installation,Lease lease){return CAPABILITY.equals(reply.optString("protocol"))&&installation.equals(reply.optString("installation_id"))&&lease.request.id.equals(reply.optString("request_id"))&&lease.id.equals(reply.optString("lease_id"))&&"completed".equals(reply.optString("state"));}
}
