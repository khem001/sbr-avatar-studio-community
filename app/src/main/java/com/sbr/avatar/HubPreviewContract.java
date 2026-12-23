package com.sbr.avatar;
import java.io.*;
import java.util.*;
import org.json.*;
/** Normalized pose input, actual renderer units, revision-bound chunked PNG output. */
final class HubPreviewContract {
 static final String[] BUILTIN={"yaw","pitch","roll","blinkL","blinkR","jaw","smile","gazeX","gazeY","browL","browR","pucker","funnel"};
 static boolean signed(int i){return i<3||i>=7&&i<=10;}
 static void validate(JSONObject pose)throws Exception{
  if(pose.length()>160)throw new IOException("Pose count");
  Iterator<String> keys=pose.keys();while(keys.hasNext()){String key=keys.next();int i=Arrays.asList(BUILTIN).indexOf(key);if(i<0&&!CustomParameters.validId(key))throw new IOException("Parameter name");Object o=pose.get(key);if(!(o instanceof Number))throw new IOException("Pose number");double n=((Number)o).doubleValue();if(!Double.isFinite(n)||n>1||n<(i<0||signed(i)?-1:0))throw new IOException("Pose range");}
 }
 static String command(JSONObject pose,String mesh)throws Exception{
  validate(pose);JSONObject model=new JSONObject(mesh);JSONArray custom=model.optJSONArray("parameters");if(custom==null)custom=new JSONArray();
  Set<String> allowed=new HashSet<>(Arrays.asList(BUILTIN));JSONArray base=new JSONArray(),manual=new JSONArray();
  for(int i=0;i<BUILTIN.length;i++)base.put(pose.optDouble(BUILTIN[i],0)*(i==0?30:i<3?25:1));
  for(int i=0;i<custom.length();i++){String id=custom.getJSONObject(i).getString("id");allowed.add(id);manual.put(pose.has(id)?pose.get(id):JSONObject.NULL);}
  Iterator<String> keys=pose.keys();while(keys.hasNext())if(!allowed.contains(keys.next()))throw new IOException("Unknown custom parameter");
  return "window.sbrCapturePose("+base.toString()+","+manual.toString()+")";
 }
 static final class Cache{
  static final int MAX_ENTRIES=3;
  private static final long IDLE_SECONDS=300;
  // Same worst-case PNG memory budget as the previous three-entry cache.
  static final long IKI_BYTES=(long)MAX_ENTRIES*PngLayer.MAX_BYTES;
  private final boolean renewReads;
  Cache(){this(false);}
  Cache(boolean renewReads){this.renewReads=renewReads;}
  private static final class Entry{
   final byte[] bytes;long expires;int highWater;boolean delivered;
   Entry(byte[] b,long now){bytes=b.clone();expires=now+IDLE_SECONDS;}
  }
  private final LinkedHashMap<String,Entry> entries=new LinkedHashMap<>();private String project="";private long revision;
  private String key(String project,long revision,String hash){return renewReads?project+"\n"+revision+"\n"+hash:hash;}
  synchronized void expire(long now){entries.entrySet().removeIf(e->now>=e.getValue().expires);}
  synchronized JSONObject put(String project,long revision,byte[] png,long now)throws Exception{
   PngLayer.inspect(png);if(!renewReads&&(!this.project.equals(project)||this.revision!=revision)){entries.clear();this.project=project;this.revision=revision;}
   expire(now);String hash=MeshRevision.hash(new ByteArrayInputStream(png)),key=key(project,revision,hash);
   if(renewReads){
    // Pending previews cannot be evicted merely because another revision was rendered.
    Entry prior=entries.get(key);long used=0;for(Entry e:entries.values())used+=e.bytes.length;
    if(prior!=null)used-=prior.bytes.length;
    if(used+png.length>IKI_BYTES){
     long reclaim=0;for(Map.Entry<String,Entry> row:entries.entrySet())if(!row.getKey().equals(key)&&row.getValue().delivered)reclaim+=row.getValue().bytes.length;
     if(used+png.length-reclaim>IKI_BYTES)throw new IOException("Iki preview cache awaiting delivery");
     Iterator<Map.Entry<String,Entry>> it=entries.entrySet().iterator();
     while(used+png.length>IKI_BYTES&&it.hasNext()){Map.Entry<String,Entry> row=it.next();if(!row.getKey().equals(key)&&row.getValue().delivered){used-=row.getValue().bytes.length;it.remove();}}
    }
    entries.put(key,new Entry(png,now));
   }else{
    entries.remove(key);while(entries.size()>=MAX_ENTRIES)entries.remove(entries.keySet().iterator().next());entries.put(key,new Entry(png,now));
   }
   return read(project,revision,hash,0,now);
  }
  // Only after authenticated delivery ACK. Remain readable until expiry or pressure.
  synchronized void delivered(String project,long revision,String hash){if(renewReads){Entry e=entries.get(key(project,revision,hash));if(e!=null)e.delivered=true;}}

  synchronized JSONObject read(String project,long revision,String hash,int offset,long now)throws Exception{
   expire(now);Entry e=entries.get(key(project,revision,hash));
   if(e==null||!renewReads&&(!this.project.equals(project)||this.revision!=revision)||offset<0||offset>e.bytes.length)throw new IOException("Preview missing or expired");
   byte[] bytes=e.bytes;int end=Math.min(bytes.length,offset+24000);
   // Only forward progress renews an Iki read; retries cannot pin memory forever.
   if(renewReads&&offset<=e.highWater&&end>e.highWater){e.highWater=end;e.expires=Math.max(e.expires,now+IDLE_SECONDS);}
   return new JSONObject().put("project_id",project).put("revision",revision).put("sha256",hash).put("mime_type","image/png").put("width",dimension(bytes,16)).put("height",dimension(bytes,20)).put("total_bytes",bytes.length).put("offset",offset).put("next_offset",end).put("done",end==bytes.length).put("base64",Base64.getEncoder().encodeToString(Arrays.copyOfRange(bytes,offset,end)));
  }
  /** Candidate direct upload source, bound to the actual cached preview revision and raw hash. */
  synchronized byte[] directPng(String project,long revision,String hash,long now,java.util.function.BooleanSupplier permitted)throws Exception{
   if(!permitted.getAsBoolean())throw new InterruptedIOException("Preview permission");
   expire(now);Entry e=entries.get(key(project,revision,hash));
   if(e==null||!renewReads&&(!this.project.equals(project)||this.revision!=revision))throw new IOException("Preview missing or expired");
   byte[] raw=e.bytes.clone();PngLayer.inspect(raw);
   if(!hash.equals(MeshRevision.hash(new ByteArrayInputStream(raw))))throw new IOException("Preview integrity");
   if(!permitted.getAsBoolean())throw new InterruptedIOException("Preview permission");return raw;
  }
  synchronized void clear(){entries.clear();project="";revision=0;}
 }
 private static int dimension(byte[] b,int p){return ((b[p]&255)<<24)|((b[p+1]&255)<<16)|((b[p+2]&255)<<8)|(b[p+3]&255);}
}
