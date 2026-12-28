package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Owner-consented, bounded, read-only diagnostic pages. Never returns raw logs. */
final class HubRemoteDiagnostics {
 static final String PROTOCOL="sbr-avatar-diagnostics/1",OP="diagnostics.read";
 static final int PAGE=100,MAX_BYTES=48*1024,MAX_ROWS=512;
 static final long MAX_AGE=7*86400000L,TTL=120000;
 private static final Set<String> EVENTS=set("HUB_HEALTH HUB_PAIR HUB_SESSION HUB_FCM_HINT HUB_FCM_NO_SESSION HUB_FCM_REJECTED HUB_FCM_TOKEN_CHANGED HUB_FCM_DELETED HUB_FCM_REGISTER HUB_WAKE_ENQUEUE HUB_WAKE_JOB HUB_WAKE_DRAIN HUB_WAKE_STOP HUB_HEALTH_REUSE HUB_QUEUE_BUSY HUB_QUEUE_READ_SCOPE HUB_QUEUE_CREATOR_SCOPE HUB_QUEUE_EMPTY HUB_QUEUE_LEASE HUB_COMMAND_EXECUTE HUB_RECEIPT HUB_QUEUE_ERROR HUB_NETWORK_RECOVERED HUB_NETWORK_MONITOR_ERROR HUB_FGS_TIMEOUT HUB_MUTATION_UNCERTAIN HUB_DIRECT_QA HUB_DIRECT_CAPABILITY HUB_DIRECT_LEASE HUB_DIRECT_NEGOTIATE HUB_DIRECT_STATUS HUB_DIRECT_GET HUB_DIRECT_VERIFY HUB_DIRECT_PUT HUB_DIRECT_JOURNAL HUB_DIRECT_ACK HUB_LEGACY_ASSET HUB_TRACE_STAGE HUB_RECOVERY HUB_RESOURCE_SNAPSHOT HUB_DIAGNOSTICS_READ RUNTIME RENDERER_SAMPLE BENCHMARK_RESULT BENCHMARK_ABORT SESSION_ERROR SESSION_STOP IMAGE_IMPORT IMAGE_ISNET IMAGE_SAM IMAGE_INPAINT LAYER_SAVE LAYER_VALIDATE PROJECT_SAVE RIG_DRAFT_SAVE CONTOUR_MESH MESH_REFINE BATCH_LAYER_IMPORT AI_MODEL_IMPORT AI_MODEL_DOWNLOAD VOICE_CONVERT STREAM_START STREAM_FINISH PREVIEW_RENDER_EXIT V2_RUNTIME_LOAD V2_RUNTIME_RESOURCE_STOP");
 private static final Set<String> OUTCOMES=set("OK ERROR CANCELLED OOM NATIVE_ERROR START SAMPLE");
 private static final Set<String> PHASES=set("GET_HEADERS GET_FRAMING GET_BODY INBOX_WRITE INBOX_HASH PNG_DECODE INBOX_COMMIT PUT_BODY PUT_HEADERS PUT_FRAMING PUT_RECEIPT CONTROL ACK QUEUE_EXECUTE QUEUE_RECEIPT IKI_SOURCE IKI_BEGIN IKI_RENDERER IKI_IMPORT IKI_RIG IKI_EXPORT IKI_STORE IKI_LAYER_READ IKI_LAYER_PREFLIGHT IKI_LAYER_ROLES IKI_LAYER_MEASURE IKI_LAYER_ALIGN IKI_RIG_GENERATE IKI_RIG_ATTACH IKI_ATLAS IKI_RIG_PHYSICS IKI_RIG_VALIDATE IKI_RIG_QUALITY IKI_RIG_COMMIT IKI_PREVIEW_IDENTITY IKI_PREVIEW_CAPABILITY IKI_MODEL_OPEN IKI_MODEL_BUDGET IKI_PREVIEW_CAPTURE IKI_PREVIEW_READBACK IKI_PREVIEW_RECHECK IKI_PREVIEW_CACHE");
 private static final Set<String> REASONS=set("SERVER_REQUIRED LEASE_EXPIRED LOCAL_HOLD DIRECT_FAILED RECEIPT_UNAVAILABLE RECEIPT_MISSING DIRECT_COMPLETE QUEUE_DRAIN");
 private static final Set<String> ERRORS=set("http timeout io contract other direct_deadline direct_network_busy direct_get_response direct_get_framing direct_get_body direct_get_storage_or_png direct_get_reconcile direct_cancelled direct_put_body direct_put_response direct_put_framing direct_put_receipt preview_not_visible preview_busy preview_permission preview_cancelled_or_timeout preview_thermal preview_renderer preview_init preview_private_display preview_private_init preview_pose preview_snapshot iki_renderer iki_preview_waiting_delivery iki_renderer_crash iki_renderer_killed iki_renderer_load iki_renderer_memory iki_import_rejected iki_input_budget iki_import_payload iki_import_conflict iki_rig_rejected iki_source_alignment iki_mesh_quality iki_layer_roles iki_atlas iki_cancelled_or_timeout iki_export_rejected iki_slot_conflict iki_source_invalid iki_commit iki_preview_capability iki_model_unavailable iki_model_rights iki_model_revision iki_model_archive iki_model_budget iki_preview_permission iki_preview_not_ready iki_preview_pose_unknown iki_preview_pose_range iki_preview_pose_invalid iki_preview_empty iki_preview_render iki_preview_png iki_preview_missing");
 private static final Set<String> NUMBERS=set("duration_ms job_stop_reason bytes http_status next_wake_seconds free_storage_bytes inbox_files inbox_bytes journal_active journal_archived available_ram_mib java_heap_kib native_heap_kib app_pss_mib thermal_status render_updates_s tracking_fps tracking_inference_ms cpu_percent_one_core render_cap stream_output_fps session_elapsed_ms window_peak_pss_mib window_peak_thermal_status width height layers mesh_version authored_vertices runtime_vertices source_texels allocated_texels textures atlas_pages masked_layers reduced_layers mesh_pressure texture_binds draw_samples draw_cpu_mean_us draw_cpu_p95_us atlas_fallback window_ms window_drawn_frames window_draw_calls window_geometry_computations window_geometry_hits window_position_uploads window_position_bytes window_draw_cpu_max_us position_buffer_bytes load_ms measure_ms frames process_cpu_ms thermal_start thermal_end target_fps");
 private static Set<String> set(String v){return new HashSet<>(Arrays.asList(v.split(" ")));}
 static boolean supported(JSONObject h){return h!=null&&PROTOCOL.equals(h.opt("avatar_diagnostics_protocol"));}
 static JSONObject advertise(JSONObject body,boolean granted)throws Exception{return body.put("diagnostics_protocol",PROTOCOL).put("diagnostics_granted",granted);}
 static void check(BooleanSupplier p)throws IOException{if(p==null||!p.getAsBoolean()||Thread.currentThread().isInterrupted())throw new IOException("Diagnostics permission");}
 static long integer(JSONObject a,String k,long min,long max)throws Exception{Object v=a.get(k);if(!(v instanceof Integer||v instanceof Long))throw new IOException("Diagnostics integer");long n=((Number)v).longValue();if(n<min||n>max)throw new IOException("Diagnostics range");return n;}
 static void validate(JSONObject a)throws Exception{
  if(a==null)throw new IOException("Diagnostics args");
  for(Iterator<String> it=a.keys();it.hasNext();)if(!set("from_ms to_ms limit filter request_sha256 cursor").contains(it.next()))throw new IOException("Diagnostics field");
  if(a.has("cursor")){if(a.length()!=1||!(a.get("cursor") instanceof String)||!a.getString("cursor").matches("[a-f0-9-]{36}"))throw new IOException("Diagnostics cursor");return;}
  if(a.has("from_ms"))integer(a,"from_ms",0,9007199254740991L);
  if(a.has("to_ms"))integer(a,"to_ms",0,9007199254740991L);
  if(a.has("limit"))integer(a,"limit",1,PAGE);
  if(a.has("filter")&&(!(a.get("filter") instanceof String)||!set("all errors connect performance").contains(a.getString("filter"))))throw new IOException("Diagnostics filter");
  if(a.has("request_sha256")&&(!(a.get("request_sha256") instanceof String)||!a.getString("request_sha256").matches("[a-f0-9]{64}")))throw new IOException("Diagnostics correlation");
 }
 static JSONObject sanitize(JSONObject raw,long from,long to,String filter,String hash)throws Exception{
  Object schema=raw.opt("schema");if(!(schema instanceof Integer||schema instanceof Long)||((Number)schema).longValue()!=1)return null;
  String event=raw.optString("event"),outcome=raw.optString("outcome"),version=raw.optString("app_version");
  if(!EVENTS.contains(event)||!OUTCOMES.contains(outcome)||!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:-rc\\.[0-9]+)?"))return null;
  Object t=raw.opt("time_ms"),e=raw.opt("elapsed_ms");if(!(t instanceof Integer||t instanceof Long)||!(e instanceof Integer||e instanceof Long))return null;
  long time=((Number)t).longValue(),elapsed=((Number)e).longValue();if(time<from||time>to||elapsed<0||elapsed>9007199254740991L)return null;
  if("errors".equals(filter)&&!set("ERROR OOM NATIVE_ERROR").contains(outcome))return null;
  if("connect".equals(filter)&&!event.startsWith("HUB_"))return null;
  if("performance".equals(filter)&&!set("RUNTIME RENDERER_SAMPLE BENCHMARK_RESULT BENCHMARK_ABORT HUB_RESOURCE_SNAPSHOT").contains(event))return null;
  String correlation=raw.optString("request_sha256");if(!hash.isEmpty()&&!hash.equals(correlation))return null;
  JSONObject row=new JSONObject().put("schema",1).put("time_ms",time).put("elapsed_ms",elapsed).put("app_version",version).put("event",event).put("outcome",outcome);
  if(correlation.matches("[a-f0-9]{64}"))row.put("request_sha256",correlation);
  for(String k:new String[]{"phase","reason","error_kind"}){Object v=raw.opt(k);Set<String> allowed="phase".equals(k)?PHASES:"reason".equals(k)?REASONS:ERRORS;if(v instanceof String&&allowed.contains(v))row.put(k,v);}
  for(String k:NUMBERS){Object v=raw.opt(k);if(v instanceof Number){double n=((Number)v).doubleValue();if(Double.isFinite(n)&&n>=-1&&n<=9007199254740991d&&(!"job_stop_reason".equals(k)||n<=255&&n==Math.rint(n)))row.put(k,v);}}
  // Only an explicitly correlated, consented read may include the
  // bounded geometry evidence. Broad log reads retain the old schema.
  if(!hash.isEmpty()&&hash.equals(correlation)&&correlation.matches("[a-f0-9]{64}")&&"HUB_TRACE_STAGE".equals(event)&&"ERROR".equals(outcome)&&"IKI_RIG_QUALITY".equals(row.optString("phase"))){
   Object v=raw.opt("rig_quality_summary");
   String summary=v instanceof String?HubDiagnosticTrace.verifiedQualitySummary((String)v):null;
   if(summary!=null)row.put("rig_quality_summary",summary);
  }
  return row;
 }
 private String cursor="",binding="";private long expires,from,to;private int offset,limit;private boolean truncated;
 private List<JSONObject> rows=Collections.emptyList();
 void clear(){cursor="";binding="";expires=0;offset=0;rows=Collections.emptyList();}
 JSONObject read(DiagnosticStore store,JSONObject args,String grantBinding,long now,BooleanSupplier permit)throws Exception{
  validate(args);check(permit);
  if(grantBinding==null||grantBinding.isEmpty())throw new IOException("Diagnostics consent");
  if(args.has("cursor")){
   if(!grantBinding.equals(binding)||now>=expires||!cursor.equals(args.getString("cursor"))||cursor.isEmpty()){clear();throw new IOException("Diagnostics stale cursor");}
  }else{
   clear();to=args.has("to_ms")?integer(args,"to_ms",0,now):now;from=args.has("from_ms")?integer(args,"from_ms",0,to):Math.max(0,to-86400000L);
   if(from<Math.max(0,now-MAX_AGE))throw new IOException("Diagnostics window");
   limit=args.has("limit")?(int)integer(args,"limit",1,PAGE):PAGE;
   String filter=args.optString("filter","all"),hash=args.optString("request_sha256","");
   PriorityQueue<JSONObject> recent=new PriorityQueue<>(Comparator.comparingLong(x->x.optLong("time_ms")));
   int[] matched={0};
   // A specific request may search all retained segments in the authorized time window. Broad searches remain bounded.
   boolean scanTruncated=store.writeRecent(now,from,to,new OutputStream(){
    final ByteArrayOutputStream line=new ByteArrayOutputStream();
    @Override public void write(int value)throws IOException{
     if(value!='\n'){if(line.size()>=DiagnosticStore.MAX_LINE)throw new IOException("Diagnostics record size");line.write(value);return;}
     check(permit);try{JSONObject row=sanitize(new JSONObject(new String(line.toByteArray(),StandardCharsets.UTF_8)),from,to,filter,hash);if(row!=null){matched[0]++;recent.add(row);if(recent.size()>MAX_ROWS)recent.poll();}}catch(Exception invalid){/* malformed rows omitted */}finally{line.reset();}
    }
   },!hash.isEmpty());
   check(permit);rows=new ArrayList<>(recent);rows.sort(Comparator.comparingLong((JSONObject x)->x.optLong("time_ms")).reversed().thenComparing(x->x.toString()));truncated=scanTruncated||matched[0]>rows.size();binding=grantBinding;expires=now+TTL;offset=0;
  }
  JSONArray page=new JSONArray();int bytes=512;
  while(offset<rows.size()&&page.length()<limit){check(permit);JSONObject row=rows.get(offset);int n=row.toString().getBytes(StandardCharsets.UTF_8).length+1;if(bytes+n>MAX_BYTES)break;page.put(row);offset++;bytes+=n;}
  check(permit);boolean more=offset<rows.size();cursor=more?UUID.randomUUID().toString():"";
  JSONObject result=new JSONObject().put("protocol",PROTOCOL).put("from_ms",from).put("to_ms",to).put("records",page).put("more",more).put("truncated",truncated).put("next_cursor",more?cursor:JSONObject.NULL);
  if(result.toString().getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw new IOException("Diagnostics response size");
  if(!more)clear();return result;
 }
}
