package com.sbr.avatar;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
/** Bounded in-session successful mutation receipts. Server remains authoritative across restarts. */
final class HubReplayCache {
 static final int MAX=64;
 private static final Set<String> MUTATIONS=new HashSet<>(Arrays.asList("draft.create","draft.create_image","draft.create_asset","draft.patch","draft.restore","draft.publish","asset.release"));
 private final LinkedHashMap<String,Entry> entries=new LinkedHashMap<>();
 private static final class Entry{
  final String fingerprint,result;final long expires;
  Entry(String f,String r,long e){fingerprint=f;result=r;expires=e;}
 }
 static boolean tracked(String op){return MUTATIONS.contains(op);}
 private static String fingerprint(String scope,HubLocalCommands.Request r)throws Exception{return MeshRevision.hash(scope+"\n"+r.op+"\n"+r.expires+"\n"+r.args.toString());}
 private void prune(long now){entries.entrySet().removeIf(e->e.getValue().expires<=now);}
 synchronized JSONObject find(String installation,String scope,HubLocalCommands.Request r,long now)throws Exception{
  prune(now);Entry e=entries.get(installation+":"+r.id);if(e==null)return null;
  if(!e.fingerprint.equals(fingerprint(scope,r)))throw new IOException("Request ID reused");return new JSONObject(e.result);
 }
 synchronized void remember(String installation,String scope,HubLocalCommands.Request r,JSONObject result,long now)throws Exception{
  if(!tracked(r.op)||r.expires<=now||!"ok".equals(result.optString("status")))return;
  prune(now);String value=result.toString();if(value.getBytes(StandardCharsets.UTF_8).length>4096)throw new IOException("Mutation receipt budget");
  String key=installation+":"+r.id,fp=fingerprint(scope,r);Entry old=entries.get(key);if(old!=null&&!old.fingerprint.equals(fp))throw new IOException("Request ID reused");
  if(old==null&&entries.size()>=MAX)entries.remove(entries.keySet().iterator().next());
  entries.put(key,new Entry(fp,value,r.expires));
 }
 synchronized void clear(){entries.clear();}
}
