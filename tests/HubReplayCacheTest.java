package com.sbr.avatar;
import org.json.*;
public final class HubReplayCacheTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 static HubLocalCommands.Request request(String id,String name,long now)throws Exception{return HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",id).put("operation","draft.create_asset").put("expires_at",now+120).put("args",new JSONObject().put("sha256","a".repeat(64)).put("name",name).put("layer_id","face").put("kind","face")).toString(),now);}
 public static void main(String[] args)throws Exception{
  HubReplayCache cache=new HubReplayCache();long now=1000;HubLocalCommands.Request r=request("a","QA",now);
  JSONObject receipt=new JSONObject().put("status","ok").put("result",new JSONObject().put("revision",1));
  check(cache.find("device","avatar.creator",r,now)==null);
  cache.remember("device","avatar.creator",r,receipt,now);check(cache.find("device","avatar.creator",r,now+1).getJSONObject("result").getInt("revision")==1);
  check(cache.find("other","avatar.creator",r,now+1)==null);
  boolean denied=false;try{cache.find("device","avatar.creator",request("a","Changed",now),now+1);}catch(Exception e){denied=true;}check(denied);
  check(cache.find("device","avatar.creator",r,now+120)==null);
  for(int i=0;i<=HubReplayCache.MAX;i++)cache.remember("device","avatar.creator",request("id"+i,"QA",now),receipt,now);
  check(cache.find("device","avatar.creator",request("id0","QA",now),now)==null);cache.clear();check(cache.find("device","avatar.creator",request("id64","QA",now),now)==null);
  System.out.println("Bounded replay cache: retry, immutable ID binding, expiry, installation isolation, eviction");
 }
}
