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
  private static final long IDLE_SECONDS=300,MAX_READ_SECONDS=1200;
  private final boolean renewReads;
  Cache(){this(false);}
  Cache(boolean renewReads){this.renewReads=renewReads;}
  private static final class Entry{
   final byte[] bytes;final long created;long expires;int highWater;
   Entry(byte[] b,long now){bytes=b.clone();created=now;expires=now+IDLE_SECONDS;}
  }
  private final LinkedHashMap<String,Entry> entries=new LinkedHashMap<>();private String project="";private long revision;
  synchronized JSONObject put(String project,long revision,byte[] png,long now)throws Exception{
   PngLayer.inspect(png);if(!this.project.equals(project)||this.revision!=revision){entries.clear();this.project=project;this.revision=revision;}
   entries.entrySet().removeIf(e->now>=e.getValue().expires);String hash=MeshRevision.hash(new ByteArrayInputStream(png));entries.remove(hash);
   while(entries.size()>=MAX_ENTRIES)entries.remove(entries.keySet().iterator().next());
   entries.put(hash,new Entry(png,now));return read(project,revision,hash,0,now);
  }
  synchronized JSONObject read(String project,long revision,String hash,int offset,long now)throws Exception{
   entries.entrySet().removeIf(e->now>=e.getValue().expires);Entry e=entries.get(hash);
   if(e==null||!this.project.equals(project)||this.revision!=revision||offset<0||offset>e.bytes.length)throw new IOException("Preview missing or expired");
   byte[] bytes=e.bytes;int end=Math.min(bytes.length,offset+24000);
   // Only forward progress renews an Iki read; retries cannot pin memory forever.
   if(renewReads&&offset<=e.highWater&&end>e.highWater){e.highWater=end;e.expires=Math.min(e.created+MAX_READ_SECONDS,Math.max(e.expires,now+IDLE_SECONDS));}
   return new JSONObject().put("project_id",project).put("revision",revision).put("sha256",hash).put("mime_type","image/png").put("width",dimension(bytes,16)).put("height",dimension(bytes,20)).put("total_bytes",bytes.length).put("offset",offset).put("next_offset",end).put("done",end==bytes.length).put("base64",Base64.getEncoder().encodeToString(Arrays.copyOfRange(bytes,offset,end)));
  }
  /** Candidate direct upload source, bound to the actual cached preview revision and raw hash. */
  synchronized byte[] directPng(String project,long revision,String hash,long now,java.util.function.BooleanSupplier permitted)throws Exception{
   if(!permitted.getAsBoolean())throw new InterruptedIOException("Preview permission");
   entries.entrySet().removeIf(e->now>=e.getValue().expires);Entry e=entries.get(hash);
   if(e==null||!this.project.equals(project)||this.revision!=revision)throw new IOException("Preview missing or expired");
   byte[] raw=e.bytes.clone();PngLayer.inspect(raw);
   if(!hash.equals(MeshRevision.hash(new ByteArrayInputStream(raw))))throw new IOException("Preview integrity");
   if(!permitted.getAsBoolean())throw new InterruptedIOException("Preview permission");return raw;
  }
  synchronized void clear(){entries.clear();project="";revision=0;}
 }
 private static int dimension(byte[] b,int p){return ((b[p]&255)<<24)|((b[p+1]&255)<<16)|((b[p+2]&255)<<8)|(b[p+3]&255);}
}
