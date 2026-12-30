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
 // Domain-separated from library model previews; exact original binding
 // and exact archive revision are required for every image chunk.
 static String recoveryKey(String binding,String draftHash)throws Exception{
  if(!MeshRevision.validHash(binding)||!MeshRevision.validHash(draftHash))throw new IOException("Recovery preview identity");
  return MeshRevision.hash("sbr-iki-recovery-visual-preview/1\n"+binding+"\n"+draftHash);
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
  synchronized JSONObject put(String project,long revision,byte[] png,long now)throws Exception{return read(project,revision,store(project,revision,png,now),0,now);}
  // Batch receipts carry only metadata; do not allocate base64 or advance delivery.
  synchronized JSONObject putMetadata(String project,long revision,byte[] png,long now)throws Exception{
   if(!renewReads)throw new IOException("Iki preview cache required");return metadata(project,revision,store(project,revision,png,now),now);
  }
  private String store(String project,long revision,byte[] png,long now)throws Exception{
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
   return hash;
  }
  // Only after authenticated delivery ACK. Remain readable until expiry or pressure.
  synchronized void delivered(String project,long revision,String hash){if(renewReads){Entry e=entries.get(key(project,revision,hash));if(e!=null)e.delivered=true;}}

  synchronized JSONObject metadata(String project,long revision,String hash,long now)throws Exception{
   expire(now);Entry e=entries.get(key(project,revision,hash));
   if(e==null||!renewReads&&(!this.project.equals(project)||this.revision!=revision))throw new IOException("Preview missing or expired");
   return new JSONObject().put("project_id",project).put("revision",revision).put("sha256",hash).put("mime_type","image/png").put("width",dimension(e.bytes,16)).put("height",dimension(e.bytes,20)).put("total_bytes",e.bytes.length);
  }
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
 /** One renderer owner supplies sequential actual PNGs. Only deterministic
  * per-pose rejection can continue; renderer/cache failure stops remaining work.
  * No extra cache budget, body replay or automatic approval. */
 interface Capture{byte[] render(JSONObject pose)throws Exception;}
 static JSONObject batch(JSONArray poses,String project,Cache cache,Capture capture,java.util.function.BooleanSupplier permit,java.util.function.LongSupplier clock,java.util.function.IntConsumer progress)throws Exception{
  JSONArray rows=new JSONArray();boolean stopped=false;int captured=0;
  try(HubDiagnosticTrace.Batch metrics=HubDiagnosticTrace.batch(HubDiagnosticTrace.Phase.IKI_PREVIEW_BATCH,poses.length())){
  for(int i=0;i<poses.length();i++){
   HubDirectUploadJob.check(permit);JSONObject item=poses.getJSONObject(i),row=new JSONObject().put("name",item.getString("name"));
   long started=System.nanoTime();
   if(stopped){rows.put(row.put("status","not_run"));metrics.item(i,HubDiagnosticTrace.BatchState.NOT_RUN,started,-1,null);continue;}
   try{
    byte[] png=capture.render(item.getJSONObject("pose"));HubDirectUploadJob.check(permit);
    JSONObject info=cache.putMetadata(project,1,png,clock.getAsLong());
    row.put("status","captured").put("preview",info);captured++;
    metrics.item(i,HubDiagnosticTrace.BatchState.VERIFIED,started,png.length,null);
   }catch(InterruptedIOException cancelled){metrics.item(i,HubDiagnosticTrace.BatchState.CANCELLED,started,-1,null);throw cancelled;}
   catch(Exception failure){
    HubDirectUploadJob.check(permit);
    String error=HubDiagnosticTrace.ikiError(failure.getMessage());
    if(error==null||!error.startsWith("iki_preview_"))error="iki_preview_render";
    row.put("status","error").put("error",error);
    metrics.item(i,HubDiagnosticTrace.BatchState.ERROR,started,-1,error);
    stopped=!("iki_preview_pose_unknown".equals(error)||"iki_preview_pose_range".equals(error)||"iki_preview_pose_invalid".equals(error));
   }
   rows.put(row);if(progress!=null)progress.accept(i+1);
  }
  // A long batch must not advertise images that already expired before delivery.
  long now=clock.getAsLong();
  for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(!"captured".equals(row.getString("status")))continue;
   try{cache.metadata(project,1,row.getJSONObject("preview").getString("sha256"),now);}
   catch(IOException expired){row.remove("preview");row.put("status","error").put("error","iki_preview_missing");captured--;metrics.item(i,HubDiagnosticTrace.BatchState.EXPIRED,System.nanoTime(),-1,"iki_preview_missing");}
  }
  HubDirectUploadJob.check(permit);
  JSONObject summary=new JSONObject().put("preview_batch_protocol",HubLocalCommands.PREVIEW_BATCH_PROTOCOL).put("poses",rows).put("captured",captured).put("total",poses.length()).put("complete",captured==poses.length()).put("physics_simulated",false).put("active_model_changed",false);
  metrics.finish();return summary;
  }
 }
 /** Replay only an exact receipt whose captured PNGs are still available.
  * A persisted report is not proof that volatile pixels survived a restart. */
 static void requireBatchAvailable(JSONObject args,JSONObject body,String project,Cache cache,long now)throws Exception{
  if(body==null||!HubLocalCommands.PREVIEW_BATCH_PROTOCOL.equals(body.optString("preview_batch_protocol"))||
     !args.getString("model_id").equals(body.optString("model_id"))||!args.getString("sha256").equals(body.optString("model_sha256")))throw new IOException("Preview batch identity");
  JSONArray requested=args.getJSONArray("poses"),rows=body.getJSONArray("poses");
  if(rows.length()!=requested.length()||body.getInt("total")!=rows.length())throw new IOException("Preview batch count");
  int count=0;
  for(int i=0;i<rows.length();i++){
   JSONObject row=rows.getJSONObject(i);
   if(!requested.getJSONObject(i).getString("name").equals(row.getString("name")))throw new IOException("Preview batch name");
   String status=row.getString("status");
   if("captured".equals(status)){
    JSONObject expected=row.getJSONObject("preview");
    JSONObject actual=cache.metadata(project,1,expected.getString("sha256"),now);
    if(expected.length()!=actual.length())throw new IOException("Preview batch metadata");
    for(String k:Arrays.asList("project_id","sha256","mime_type"))if(!actual.getString(k).equals(expected.getString(k)))throw new IOException("Preview batch metadata");
    for(String k:Arrays.asList("revision","width","height","total_bytes"))if(actual.getLong(k)!=expected.getLong(k))throw new IOException("Preview batch metadata");
    count++;
   }else if(!"error".equals(status)&&!"not_run".equals(status))throw new IOException("Preview batch status");
  }
  if(body.getInt("captured")!=count||body.getBoolean("complete")!=(count==rows.length()))throw new IOException("Preview batch summary");
 }
 private static int dimension(byte[] b,int p){return ((b[p]&255)<<24)|((b[p+1]&255)<<16)|((b[p+2]&255)<<8)|(b[p+3]&255);}
}
