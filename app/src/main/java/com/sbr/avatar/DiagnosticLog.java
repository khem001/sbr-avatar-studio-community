package com.sbr.avatar;

import android.app.ActivityManager;
import android.content.*;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Opt-in local diagnostics. Fixed event codes and numeric values; no exception messages or user data. */
final class DiagnosticLog {
 enum Event {OVERLAY_START,STREAM_START,SESSION_STOP,SESSION_ERROR,STREAM_FINISH,RUNTIME,RUNTIME_SUMMARY,RENDERER_SAMPLE,VOICE_LIVE,IMAGE_SEMANTIC,BENCHMARK_RESULT,BENCHMARK_ABORT,
 IMAGE_IMPORT,IMAGE_ISNET,IMAGE_SAM,IMAGE_INPAINT,IMAGE_POLYGON,IMAGE_MASK_PREVIEW,LAYER_SAVE,LAYER_DELETE,LAYER_VALIDATE,EXPORT_PNG,EXPORT_ZIP,VOICE_CONVERT,AI_MODEL_IMPORT,AI_MODEL_DOWNLOAD,HUB_HEALTH,HUB_PAIR,HUB_SESSION,HUB_FCM_HINT,HUB_FCM_NO_SESSION,HUB_FCM_REJECTED,HUB_FCM_TOKEN_CHANGED,HUB_FCM_DELETED,HUB_FCM_REGISTER,HUB_WAKE_ENQUEUE,HUB_WAKE_JOB,HUB_WAKE_DRAIN,HUB_WAKE_STOP,HUB_HEALTH_REUSE,HUB_QUEUE_BUSY,HUB_QUEUE_READ_SCOPE,HUB_QUEUE_CREATOR_SCOPE,HUB_QUEUE_EMPTY,HUB_QUEUE_LEASE,HUB_COMMAND_EXECUTE,HUB_RECEIPT,HUB_QUEUE_ERROR,HUB_NETWORK_RECOVERED,HUB_NETWORK_MONITOR_ERROR,HUB_FGS_TIMEOUT,PROJECT_SAVE,PROJECT_OPEN,PROJECT_DELETE,RIG_DRAFT_SAVE,RIG_DRAFT_OPEN,CONTOUR_MESH,MESH_REFINE,BATCH_LAYER_IMPORT,WORKSPACE_RESUME,WORKSPACE_PAUSE,PREVIEW_RENDER_EXIT,V2_RUNTIME_LOAD,V2_RUNTIME_RESOURCE_STOP,HUB_MUTATION_UNCERTAIN,HUB_DIRECT_QA,HUB_DIRECT_CAPABILITY,HUB_DIRECT_LEASE,HUB_DIRECT_NEGOTIATE,HUB_DIRECT_STATUS,HUB_DIRECT_GET,HUB_DIRECT_VERIFY,HUB_DIRECT_PUT,HUB_DIRECT_JOURNAL,HUB_DIRECT_ACK,HUB_LEGACY_ASSET,HUB_TRACE_STAGE,HUB_RECOVERY,HUB_RESOURCE_SNAPSHOT,HUB_DIAGNOSTICS_READ,HUB_BATCH_METRIC,PRESENTATION_PDF_RENDER,CAMERA_WORKER_RETIRE,VOICE_TIMELINE,CAMERA_TIMELINE,IKI_MODEL_COMPLEXITY,RIG_NATIVE_IMPORT,FRAME_PACING,RESOURCE_MEMORY}
 enum Outcome {OK,ERROR,CANCELLED,OOM,NATIVE_ERROR,START,SAMPLE}
 private static volatile DiagnosticLog instance;
 private final Context context;private final SharedPreferences prefs;private final DiagnosticStore store;
 private final ExecutorService writer=Executors.newSingleThreadExecutor();
 private final ArrayBlockingQueue<Pending> pending=new ArrayBlockingQueue<>(128);
 private final java.util.concurrent.atomic.AtomicBoolean draining=new java.util.concurrent.atomic.AtomicBoolean();
 private static final class Pending{
  final long ticket,now;final String line;final boolean critical;final int group;
  Pending(long ticket,long now,String line,boolean critical,int group){this.ticket=ticket;this.now=now;this.line=line;this.critical=critical;this.group=group;}
 }
 private void schedule(){
  if(!draining.compareAndSet(false,true))return;
  writer.execute(()->{
   try{
    java.util.ArrayList<Pending> records=new java.util.ArrayList<>(32);
    for(;;){
     records.clear();pending.drainTo(records,32);if(records.isEmpty())return;
     synchronized(gate){
      int i=0;
      while(i<records.size()){
       Pending first=records.get(i++);if(!enabled||first.ticket!=epoch||(policy.groups&first.group)==0)continue;
       java.util.ArrayList<String> lines=new java.util.ArrayList<>(32);lines.add(first.line);
       while(i<records.size()){
        Pending next=records.get(i);
        if(next.ticket!=first.ticket||next.critical!=first.critical||next.now/DiagnosticStore.DAY!=first.now/DiagnosticStore.DAY||(policy.groups&next.group)==0)break;
        lines.add(next.line);i++;
       }
       try{if(!store.appendBatch(first.now,lines,first.critical))dropped.addAndGet(lines.size());}
       catch(Exception e){dropped.addAndGet(lines.size());}
      }
     }
    }
   }finally{draining.set(false);if(!pending.isEmpty())schedule();}
  });
 }
 private volatile boolean enabled;private volatile long epoch;private volatile long since;
 private volatile DiagnosticStore.Policy policy;
 private final java.util.concurrent.atomic.AtomicInteger dropped=new java.util.concurrent.atomic.AtomicInteger();private final Object gate=new Object();
 private DiagnosticLog(Context c){context=c.getApplicationContext();prefs=context.getSharedPreferences("diagnostics_v1",Context.MODE_PRIVATE);enabled=prefs.getBoolean("enabled",false);since=prefs.getLong("since",0);store=new DiagnosticStore(new File(context.getFilesDir(),"diagnostics-v1"));
  policy=new DiagnosticStore.Policy(Math.max(50,Math.min(5120,prefs.getInt("storage_mib",250)))*DiagnosticStore.MIB,
   Math.max(1,Math.min(180,prefs.getInt("retention_days",30))),15,prefs.getInt("groups",31)&31);
  // Load preferences without deleting files on the UI thread.
  store.setPolicy(policy);
 }
 static DiagnosticLog get(Context c){DiagnosticLog d=instance;if(d==null)synchronized(DiagnosticLog.class){if(instance==null)instance=new DiagnosticLog(c);d=instance;}return d;}
 boolean enabled(){return enabled;}
 long ticket(){return enabled?epoch:-1;}
 void setEnabled(boolean value){synchronized(gate){if(enabled==value)return;epoch++;pending.clear();enabled=value;if(value)since=System.currentTimeMillis();prefs.edit().putBoolean("enabled",value).putLong("since",since).apply();}}
 long recordingEpoch(){return epoch;}
 DiagnosticStore.Policy policy(){return policy;}
 long dropped(){return dropped.get();}
 long evicted(){return store.evicted();}
 void configure(DiagnosticStore.Policy next)throws IOException{
  synchronized(gate){store.configure(next,System.currentTimeMillis());
   if(policy.groups!=next.groups){epoch++;pending.clear();} // retire old group tickets, including in-flight telemetry
   policy=next;
   prefs.edit().putInt("storage_mib",(int)(next.bytes/DiagnosticStore.MIB)).putInt("retention_days",next.days).remove("sample_seconds").putInt("groups",next.groups).apply();}
 }
 private static int group(String event){return DiagnosticStore.eventGroup(event);}
 boolean performance(){return enabled&&(policy.groups&DiagnosticStore.Policy.PERFORMANCE)!=0;}
 DiagnosticStore remoteStore(){return store;}
 long size()throws IOException{return store.size(System.currentTimeMillis());}
 void clear()throws IOException{synchronized(gate){epoch++;pending.clear();store.clear();dropped.set(0);since=enabled?System.currentTimeMillis():0;prefs.edit().putLong("since",since).apply();}}
 private static void put(JSONObject j,String k,double v)throws Exception{if(Double.isFinite(v))j.put(k,v);}
 private static long javaHeap(){Runtime r=Runtime.getRuntime();return (r.totalMemory()-r.freeMemory())/1024;}
 private static void memory(JSONObject j)throws Exception{j.put("java_heap_kib",javaHeap());j.put("native_heap_kib",Debug.getNativeHeapAllocatedSize()/1024);}
 private void enqueue(long ticket,JSONObject j){
  if(ticket<0||!enabled||ticket!=epoch)return;
  final long now=System.currentTimeMillis();final String line=j.toString();
  final boolean critical="ERROR".equals(j.optString("outcome"))||"OOM".equals(j.optString("outcome"))||"NATIVE_ERROR".equals(j.optString("outcome"))||"HUB_RECOVERY".equals(j.optString("event"))||"HUB_RESOURCE_SNAPSHOT".equals(j.optString("event"));
  int category=group(j.optString("event"));if((policy.groups&category)==0)return;
  if(pending.remainingCapacity()<=(critical?0:16)||!pending.offer(new Pending(ticket,now,line,critical,category))){dropped.incrementAndGet();return;}
  schedule();
 }
 private JSONObject base(Event event,Outcome outcome)throws Exception{JSONObject j=new JSONObject().put("schema",1).put("time_ms",System.currentTimeMillis()).put("elapsed_ms",SystemClock.elapsedRealtime()).put("app_version",BuildConfig.VERSION_NAME).put("event",event.name()).put("outcome",outcome.name());String correlation=HubDiagnosticTrace.correlation();if(!correlation.isEmpty())j.put("request_sha256",correlation);return j;}
 void bindRequest(String request){long t=ticket();if(t<0||(policy.groups&DiagnosticStore.Policy.CONNECT)==0){HubDiagnosticTrace.clear();return;}HubDiagnosticTrace.bind(request,r->{try{Outcome outcome=r.batchState==HubDiagnosticTrace.BatchState.NOT_RUN?Outcome.SAMPLE:r.batchState==HubDiagnosticTrace.BatchState.CANCELLED?Outcome.CANCELLED:r.start?Outcome.START:r.ok?Outcome.OK:Outcome.ERROR;
   JSONObject j=base(r.batchState==null?Event.HUB_TRACE_STAGE:Event.HUB_BATCH_METRIC,outcome).put("request_sha256",r.correlation).put("phase",r.phase.name());if(!r.start)j.put("duration_ms",r.millis);
   if(r.batchState!=null){j.put("batch_state",r.batchState.name()).put("item_index",r.item).put("batch_total",r.total);if(r.completed>=0)j.put("batch_verified",r.completed);if(r.bytes>=0)j.put("verified_bytes",r.bytes);if(r.errorKind!=null)j.put("error_kind",r.errorKind);}
   else if(r.bytes>=0)j.put("bytes",r.bytes);
   if(r.rigQualitySummary!=null)j.put("rig_quality_summary",r.rigQualitySummary);
   if(r.http>=0)j.put("http_status",r.http);enqueue(t,j);}catch(Exception ignored){}});}
 enum Recovery {SERVER_REQUIRED,LEASE_EXPIRED,LOCAL_HOLD,DIRECT_FAILED,RECEIPT_UNAVAILABLE,RECEIPT_MISSING,DIRECT_COMPLETE,QUEUE_DRAIN}
 void recovery(Recovery reason,long delay){long t=ticket();if(t<0||(policy.groups&DiagnosticStore.Policy.CONNECT)==0)return;try{enqueue(t,base(Event.HUB_RECOVERY,Outcome.SAMPLE).put("reason",reason.name()).put("next_wake_seconds",Math.max(-1,Math.min(601,delay))));}catch(Exception ignored){}}
 // Numeric counts only; never open model files or read journal contents.
 void resourceSnapshot(String installation){long t=ticket();if(t<0||(policy.groups&DiagnosticStore.Policy.CONNECT)==0)return;try{
  JSONObject j=base(Event.HUB_RESOURCE_SNAPSHOT,Outcome.SAMPLE);memory(j);
  File data=context.getFilesDir(),root=new File(data,"connect-assets-v1"),inbox=new File(root,MeshRevision.hash(installation));
  File receipts=new File(context.getNoBackupFilesDir(),"hub-direct-receipts-v1");
  File[] assets=inbox.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.(png|part)")),active=receipts.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.json")),archived=new File(receipts,"acknowledged").listFiles((d,n)->n.matches("[a-f0-9]{64}\\.json"));
  long bytes=0;if(assets!=null)for(File f:assets)bytes+=f.length();
  j.put("free_storage_bytes",data.getUsableSpace()).put("inbox_files",assets==null?0:assets.length).put("inbox_bytes",bytes).put("journal_active",active==null?0:active.length).put("journal_archived",archived==null?0:archived.length);
  ActivityManager am=context.getSystemService(ActivityManager.class);if(am!=null){ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();am.getMemoryInfo(m);j.put("available_ram_mib",m.availMem/1048576);}
  enqueue(t,j);
 }catch(Exception ignored){}}
 void event(Event event,Outcome outcome){long t=ticket();if(t<0)return;try{enqueue(t,base(event,outcome));}catch(Exception ignored){}}
 /** Event-only scheduler metrics; no generation, token, intent or payload in logs. */
 void wakeDelay(long delay){long t=ticket();if(t<0)return;try{enqueue(t,base(Event.HUB_WAKE_DRAIN,Outcome.START).put("duration_ms",delay<0?-1:Math.min(delay,9007199254740991L)));}catch(Exception ignored){}}
 void wakeStop(int reason){long t=ticket();if(t<0)return;try{enqueue(t,base(Event.HUB_WAKE_STOP,Outcome.CANCELLED).put("job_stop_reason",reason>=0&&reason<=255?reason:-1));}catch(Exception ignored){}}
 /** Only allowlisted error classification and numeric HTTP status; no raw exception text. */
 void hubError(Event event,Exception error){
  long t=ticket();if(t<0)return;
  try{
   JSONObject j=base(event,Outcome.ERROR);String message=error.getMessage();
   Throwable cause=error instanceof java.util.concurrent.ExecutionException?error.getCause():error;
   String preview=event==Event.HUB_COMMAND_EXECUTE&&cause instanceof java.io.IOException?previewFailure(cause.getMessage()):null;
   String direct=directFailure(message),iki=HubDiagnosticTrace.ikiError(message);
   if(iki==null&&cause!=null&&cause!=error)iki=HubDiagnosticTrace.ikiError(cause.getMessage());
   if(iki!=null)j.put("error_kind",iki);
   else if(preview!=null)j.put("error_kind",preview);
   else if(direct!=null)j.put("error_kind",direct);
   else if(message!=null&&message.matches("(?:Hub HTTP|Direct control HTTP|Direct GET HTTP|Direct PUT HTTP) [1-5][0-9]{2}"))j.put("http_status",Integer.parseInt(message.substring(message.length()-3))).put("error_kind","http");
   else if(error instanceof java.net.SocketTimeoutException||error instanceof java.util.concurrent.TimeoutException)j.put("error_kind","timeout");
   else if(error instanceof java.io.IOException)j.put("error_kind","io");
   else if(error instanceof org.json.JSONException)j.put("error_kind","contract");
   else j.put("error_kind","other");
   enqueue(t,j);
  }catch(Exception ignored){}
 }
 private static String directFailure(String message){
  if(message==null)return null;
  switch(message){
   case "Direct absolute deadline":return "direct_deadline";
   case "Direct network worker busy":return "direct_network_busy";
   case "Direct PUT body":return "direct_put_body";
   case "Direct PUT response":return "direct_put_response";
   case "Direct PUT framing":return "direct_put_framing";
   case "Direct PUT receipt":return "direct_put_receipt";
   case "Direct GET response":return "direct_get_response";
   case "Direct GET framing":return "direct_get_framing";
   case "Direct GET body":return "direct_get_body";
   case "Direct GET storage or PNG validation":return "direct_get_storage_or_png";
   case "Direct download needs reconciliation":return "direct_get_reconcile";
   case "Direct cancelled":return "direct_cancelled";
   default:return null;
  }
 }
 /** Exact fixed messages from local preview code only; never export arbitrary exception text. */
 private static String previewFailure(String message){
  if(message==null)return null;
  switch(message){
   case "Open Connect page to render preview":case "Connect page not visible":case "Local preview closed":return "preview_not_visible";
   case "Preview unavailable":return "preview_busy";
   case "Preview permission":case "Creator permission":return "preview_permission";
   case "Preview cancelled":case "Preview cancelled or timed out":return "preview_cancelled_or_timeout";
   case "Thermal guard":return "preview_thermal";
   case "Renderer stopped":case "Renderer failed":return "preview_renderer";
   case "Preview initialization failed":return "preview_init";
   case "Private preview display unavailable":case "Private preview display stopped":return "preview_private_display";
   case "Private preview initialization failed":return "preview_private_init";
   case "Pose rejected":case "Unknown custom parameter":return "preview_pose";
   case "Snapshot failed":return "preview_snapshot";
   default:return null;
  }
 }
 /** Actual build/health gate; no URL, tokens, owner/device IDs or payload. */
 void directCapability(boolean build,boolean server,boolean creator,boolean allowed){
  long t=ticket();if(t<0)return;try{enqueue(t,base(Event.HUB_DIRECT_CAPABILITY,Outcome.SAMPLE).put("build_enabled",build).put("server_enabled",server).put("creator_scope",creator).put("direct_allowed",allowed));}catch(Exception ignored){}
 }
 /** Reuse opt-in writer and epoch. The origin is local elapsed time,
  * not a model ID, user identifier, camera token or voice request ID. */
 final class Timeline {
  final long ticket;final DiagnosticStore.Milestones marks;
  Timeline(long ticket,boolean voice,long origin){this.ticket=ticket;marks=new DiagnosticStore.Milestones(voice,origin);}
  void mark(DiagnosticStore.Milestone stage,Outcome outcome){
   if(ticket!=DiagnosticLog.this.ticket())return;
   try{
    long elapsed=marks.mark(stage,SystemClock.elapsedRealtime());if(elapsed<0)return;
    enqueue(ticket,base(marks.voice?Event.VOICE_TIMELINE:Event.CAMERA_TIMELINE,outcome).put("phase",stage.name()).put("session_origin_elapsed_ms",marks.origin).put("session_elapsed_ms",elapsed));
   }catch(Exception|LinkageError|OutOfMemoryError ignored){}
  }
 }
 Timeline timeline(boolean voice){
  long t=ticket();if(t<0||(policy.groups&(voice?DiagnosticStore.Policy.VOICE:DiagnosticStore.Policy.PERFORMANCE))==0)return null;
  try{return new Timeline(t,voice,SystemClock.elapsedRealtime());}catch(RuntimeException|LinkageError|OutOfMemoryError ignored){return null;}
 }
 long creatorTicket(){return (policy.groups&DiagnosticStore.Policy.CREATOR)!=0?ticket():-1;}
 void modelComplexity(long ticket,long started,long bytes,boolean split,DiagnosticStore.ModelComplexity m){
  if(ticket<0||ticket!=creatorTicket()||m==null)return;
  try{
   JSONObject j=base(Event.IKI_MODEL_COMPLEXITY,Outcome.OK).put("duration_ms",Math.max(0,SystemClock.elapsedRealtime()-started))
    .put("model_bytes",bytes).put("split_storage",split).put("declared_parts",m.parts).put("declared_parameters",m.parameters)
    .put("texture_count",m.textures).put("texture_pixels",m.pixels).put("rgba8_estimate_bytes",m.rgbaEstimate());
   if(m.textureBytes>=0)j.put("encoded_texture_bytes",m.textureBytes);
   if(m.meshKnown)j.put("explicit_mesh_parts",m.meshParts).put("explicit_vertices",m.vertices).put("explicit_triangles",m.triangles);
   int[] counts={DiagnosticStore.ModelComplexity.count(m.deformers),DiagnosticStore.ModelComplexity.count(m.physics),DiagnosticStore.ModelComplexity.count(m.chains)};
   String[] keys={"declared_deformers","declared_physics","declared_physics_chains"};
   for(int i=0;i<counts.length;i++)if(counts[i]>=0)j.put(keys[i],counts[i]);
   memory(j);enqueue(ticket,j);
  }catch(Exception|LinkageError|OutOfMemoryError ignored){}
 }
 void rigImport(long ticket,long started,Outcome outcome){
  if(ticket<0||ticket!=creatorTicket())return;
  try{job(ticket,Event.RIG_NATIVE_IMPORT,outcome,started,0,0);}catch(RuntimeException|LinkageError|OutOfMemoryError ignored){}
 }
 enum MemoryScope {VOICE,CAMERA,CONNECT_IKI,IKI_CREATOR,IMAGE_EDITOR,PRESENTATION_PDF}
 private final java.util.concurrent.atomic.AtomicLong memorySequence=new java.util.concurrent.atomic.AtomicLong();
 final class MemoryTrack {
  final long ticket,origin=SystemClock.elapsedRealtime(),sequence=memorySequence.incrementAndGet();
  final MemoryScope scope;
  final DiagnosticStore.MemoryWindow window=new DiagnosticStore.MemoryWindow();
  MemoryTrack(long ticket,MemoryScope scope){this.ticket=ticket;this.scope=scope;}
  synchronized void mark(DiagnosticStore.MemoryPhase phase){
   if(ticket!=DiagnosticLog.this.ticket()||!performance()||!window.accepts(phase))return;
   try{
    // PSS is a process-wide observation and may involve kernel work.
    // Never add a PSS read to a UI, audio I/O or per-frame callback.
    long pss=-1;
    if(Looper.myLooper()!=Looper.getMainLooper()){long measured=Debug.getPss();if(measured>0)pss=measured;}
    long java=javaHeap(),nativeHeap=Debug.getNativeHeapAllocatedSize()/1024;
    if(!window.record(phase,pss,java,nativeHeap))return;
    JSONObject j=base(Event.RESOURCE_MEMORY,Outcome.SAMPLE).put("scope",scope.name()).put("phase",phase.name())
     .put("memory_window",sequence).put("session_origin_elapsed_ms",origin).put("session_elapsed_ms",Math.max(0,SystemClock.elapsedRealtime()-origin))
     .put("java_heap_kib",java).put("native_heap_kib",nativeHeap);
    if(pss>=0)j.put("app_pss_kib",pss);
    if(window.peakPss>=0)j.put("peak_observed_pss_kib",window.peakPss);
    if(window.firstPss>=0&&pss>=0)j.put("pss_delta_kib",pss-window.firstPss);
    if(window.firstJava>=0)j.put("java_heap_delta_kib",java-window.firstJava);
    if(window.firstNative>=0)j.put("native_heap_delta_kib",nativeHeap-window.firstNative);
    enqueue(ticket,j);
   }catch(Exception|LinkageError|OutOfMemoryError ignored){}
  }
 }
 MemoryTrack trackMemory(MemoryScope scope){
  long t=ticket();if(t<0||!performance())return null;
  try{return new MemoryTrack(t,scope);}catch(RuntimeException|LinkageError|OutOfMemoryError ignored){return null;}
 }
 void job(long t,Event event,Outcome outcome,long started,int width,int height){
  if(t<0||!enabled||t!=epoch)return;
  try{JSONObject j=base(event,outcome);j.put("duration_ms",Math.max(0,SystemClock.elapsedRealtime()-started));if(width>0&&height>0){j.put("width",width);j.put("height",height);}memory(j);enqueue(t,j);}catch(Exception ignored){}
 }
 void runtime(long t,String reason,boolean stream,boolean face,boolean hidden,boolean voice,float render,float tracking,float inference,int cap,int pss,int thermal,float output,float cpu,boolean trackingHeld,long sessionMs,int peakPss,int peakThermal){
  if(t<0||t!=ticket())return;
  try{JSONObject j=base(Event.RUNTIME,Outcome.SAMPLE).put("sample_reason",reason);j.put("stream",stream).put("face",face).put("hidden",hidden).put("background_voice",voice).put("render_cap",cap).put("app_pss_mib",pss).put("thermal_status",thermal).put("tracking_held",trackingHeld).put("session_elapsed_ms",Math.max(0,sessionMs)).put("window_peak_pss_mib",peakPss).put("window_peak_thermal_status",peakThermal);
   if(render>=0&&!hidden)put(j,"render_updates_s",render);if(face&&!hidden){put(j,"tracking_fps",tracking);put(j,"tracking_inference_ms",inference);}
   if(stream&&output>0)put(j,"stream_output_fps",output);if(cpu>=0)put(j,"cpu_percent_one_core",cpu);memory(j);enqueue(t,j);
  }catch(Exception ignored){}
 }
 void framePacing(long t,org.json.JSONArray values,boolean stream,boolean presentation){
  if(t<0||t!=ticket()||!performance()||values.length()!=10)return;
  try{
   double[] v=new double[10];
   for(int i=0;i<v.length;i++){Object raw=values.get(i);if(!(raw instanceof Number))return;v[i]=((Number)raw).doubleValue();if(!Double.isFinite(v[i])||v[i]<0)return;}
   if(v[0]<15||v[0]>144||v[1]<1||v[1]>Integer.MAX_VALUE||v[1]!=Math.rint(v[1])||v[2]<10000||v[2]>86400000
     ||v[3]<=0||v[3]>v[4]||v[4]>v[5]||v[5]>v[2]||v[6]>v[1]||v[7]>v[1]||v[6]!=Math.rint(v[6])||v[7]!=Math.rint(v[7])||v[8]>v[9]+1e-6)return;
   JSONObject j=base(Event.FRAME_PACING,Outcome.SAMPLE).put("stream",stream).put("presentation",presentation).put("render_cap",v[0])
    .put("interval_count",(int)v[1]).put("window_ms",v[2]).put("mean_interval_ms",v[2]/v[1])
    .put("p95_interval_upper_ms",v[3]).put("p99_interval_upper_ms",v[4]).put("max_interval_ms",v[5])
    .put("over_two_target_periods",(int)v[6]).put("over_50ms",(int)v[7])
    .put("mean_draw_call_ms",v[8]).put("max_draw_call_ms",v[9]);
   enqueue(t,j);
  }catch(Exception|LinkageError|OutOfMemoryError ignored){}
 }
 void runtimeSummary(long t,DiagnosticStore.RuntimeWindow w,long now,long cpu,boolean stream){
  if(t<0||t!=ticket()||!performance()||w.started<0)return;
  try{JSONObject j=base(Event.RUNTIME_SUMMARY,Outcome.OK).put("stream",stream).put("duration_ms",Math.max(0,now-w.started)).put("samples",w.samples).put("render_samples",w.renderSamples).put("tracking_samples",w.trackSamples).put("peak_sampled_pss_mib",w.peakPss).put("peak_thermal_status",w.peakThermal);
   if(w.firstPss>=0)j.put("first_sampled_pss_mib",w.firstPss).put("last_sampled_pss_mib",w.latestPss).put("sampled_pss_delta_mib",w.latestPss-w.firstPss);
   put(j,"mean_sampled_render_updates_s",w.meanRender());put(j,"mean_sampled_tracking_fps",w.meanTrack());put(j,"cpu_percent_one_core",w.cpu(now,cpu));memory(j);enqueue(t,j);
  }catch(Exception ignored){}
 }
 void semantic(long t,long verify,long prepare,long load,long infer,long project,long before,long loaded,long output,int threads,boolean trial,long headroom){
  if(t<0||t!=ticket())return;
  try{enqueue(t,base(Event.IMAGE_SEMANTIC,Outcome.OK).put("cache_hit",before<0).put("cpu_threads",threads).put("trial_ram",trial).put("admission_headroom_mib",headroom).put("verify_ms",verify).put("prepare_ms",prepare).put("load_ms",load).put("inference_ms",infer).put("project_ms",project).put("pss_before_kib",before).put("pss_loaded_kib",loaded).put("pss_output_kib",output));}catch(Exception ignored){}
 }
 enum VoiceTransition {HEAT_HIGH,HEAT_RECOVERED,PRESSURE_HIGH,PRESSURE_RECOVERED}
 void voiceTransition(long t,VoiceTransition transition,int thermal,int consecutive,boolean stopHeat,boolean stopPressure){
  if(t<0||t!=ticket())return;
  try{enqueue(t,base(Event.VOICE_LIVE,Outcome.SAMPLE).put("transition",transition.name()).put("thermal_status",thermal).put("pressure_streak",consecutive).put("stop_on_heat",stopHeat).put("stop_on_pressure",stopPressure));}catch(Exception ignored){}
 }
 void voice(long t,Outcome outcome,long duration,int core,int played,int inDrops,int outDrops,int invalid,int underruns,long maxPending,long inferCount,long inferSum,long inferMax){
  if(t<0||t!=ticket())return;
  try{JSONObject j=base(Event.VOICE_LIVE,outcome).put("duration_ms",duration).put("core_ms",core).put("played_chunks",played).put("input_dropped",inDrops).put("output_dropped",outDrops).put("invalid_chunks",invalid).put("underruns",underruns).put("max_pending_ms",maxPending).put("inference_count",inferCount).put("inference_max_ms",inferMax);
   if(inferCount>0)put(j,"inference_mean_ms",inferSum/(double)inferCount);enqueue(t,j);
  }catch(Exception ignored){}
 }
 /** Metadata and exit reason numbers only. No trace, description, process name, identifiers. */
 void export(OutputStream out)throws Exception{export(out,0,"all");}
 void export(OutputStream out,int days,String filter)throws Exception{
  // Export is explicit, on the existing UI worker. Drain already queued
  // writes before taking the bounded store snapshot; fail, not silently
  // succeed, if the writer cannot reach this barrier.
  if(!pending.isEmpty())schedule();
  writer.submit(()->{}).get(5,TimeUnit.SECONDS);
  long now=System.currentTimeMillis(),from=days<=0?0:Math.max(0,now-days*DiagnosticStore.DAY);
  DiagnosticStore.Policy p=policy;JSONObject header=new JSONObject().put("schema",1).put("type","report_header").put("app_version",BuildConfig.VERSION_NAME).put("created_ms",now).put("android_api",Build.VERSION.SDK_INT).put("manufacturer",Build.MANUFACTURER).put("model",Build.MODEL).put("available_processors",Runtime.getRuntime().availableProcessors()).put("recording_enabled",enabled).put("direct_transfer_client_supported",true).put("retention_days",p.days).put("storage_limit_bytes",p.bytes).put("recording_mode","event_driven_active_checkpoints").put("groups",p.groups).put("rotation","oldest_segments_ordinary_first").put("export_order","day_then_stream; sort time_ms for chronology").put("from_ms",from).put("filter",filter).put("evicted_bytes_this_process",evicted()).put("dropped_this_process_approx",dropped.get());
  ActivityManager am=context.getSystemService(ActivityManager.class);
  if(am!=null){ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();am.getMemoryInfo(m);header.put("total_ram_mib",m.totalMem/1048576).put("available_ram_mib",m.availMem/1048576);}
  write(out,header);
  if(Build.VERSION.SDK_INT>=30&&am!=null&&since>0){try{for(android.app.ApplicationExitInfo exit:am.getHistoricalProcessExitReasons(context.getPackageName(),0,16)){if(exit.getTimestamp()<Math.max(Math.max(since,from),now-p.days*DiagnosticStore.DAY)||exit.getTimestamp()>now)continue;write(out,new JSONObject().put("schema",1).put("type","process_exit").put("time_ms",exit.getTimestamp()).put("reason",exit.getReason()).put("status",exit.getStatus()).put("pss_kib",exit.getPss()).put("rss_kib",exit.getRss()));}}catch(Exception ignored){}}
  int[] count={0,0,0}; // exported, filtered, malformed
  int scanned=store.write(now,from,now,new OutputStream(){
   final ByteArrayOutputStream line=new ByteArrayOutputStream();
   @Override public void write(int value)throws IOException{
    if(value!='\n'){if(line.size()>=DiagnosticStore.MAX_LINE)throw new IOException("Diagnostic record size");line.write(value);return;}
    byte[] raw=line.toByteArray();line.reset();JSONObject row;
    try{row=new JSONObject(new String(raw,StandardCharsets.UTF_8));}catch(Exception invalid){count[2]++;return;}
    if(row.optLong("time_ms",-1)<0){count[2]++;return;}
    if(row.optLong("time_ms",-1)<from||row.optLong("time_ms",-1)>now||!DiagnosticStore.exportMatches(filter,row.optString("event"),row.optString("outcome"))){count[1]++;return;}
    out.write(raw);out.write('\n');count[0]++;
   }
   @Override public void write(byte[] b,int off,int len)throws IOException{
    int start=off,end=off+len;
    for(int i=off;i<end;i++)if(b[i]=='\n'){append(b,start,i-start);write('\n');start=i+1;}
    append(b,start,end-start);
   }
   private void append(byte[] b,int off,int len)throws IOException{
    if(line.size()+len>DiagnosticStore.MAX_LINE)throw new IOException("Diagnostic record size");line.write(b,off,len);
   }
  });
  if(scanned!=count[0]+count[1]+count[2])throw new IOException("Diagnostic export record count mismatch");
  write(out,new JSONObject().put("schema",1).put("type","report_end").put("record_count",count[0])
   .put("scanned_records",scanned).put("filtered_records",count[1]).put("malformed_records",count[2])
   .put("dropped_this_process_approx",dropped.get()));out.flush();
 }
 private static void write(OutputStream out,JSONObject j)throws IOException{out.write((j.toString()+"\n").getBytes(StandardCharsets.UTF_8));}
}
