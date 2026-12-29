package com.sbr.avatar;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Bounded local diagnostics only. No credentials, payloads or network. */
final class HubDiagnosticTrace {
 enum Phase {GET_HEADERS,GET_FRAMING,GET_BODY,INBOX_WRITE,INBOX_HASH,PNG_DECODE,INBOX_COMMIT,PUT_BODY,PUT_HEADERS,PUT_FRAMING,PUT_RECEIPT,CONTROL,ACK,QUEUE_EXECUTE,QUEUE_RECEIPT,IKI_SOURCE,IKI_BEGIN,IKI_RENDERER,IKI_IMPORT,IKI_RIG,IKI_EXPORT,IKI_STORE,IKI_LAYER_READ,IKI_LAYER_PREFLIGHT,IKI_LAYER_ROLES,IKI_LAYER_MEASURE,IKI_LAYER_ALIGN,IKI_RIG_GENERATE,IKI_RIG_ATTACH,IKI_ATLAS,IKI_RIG_PHYSICS,IKI_RIG_VALIDATE,IKI_RIG_QUALITY,IKI_RIG_COMMIT,IKI_PREVIEW_IDENTITY,IKI_PREVIEW_CAPABILITY,IKI_MODEL_OPEN,IKI_MODEL_BUDGET,IKI_PREVIEW_CAPTURE,IKI_PREVIEW_READBACK,IKI_PREVIEW_RECHECK,IKI_PREVIEW_CACHE,IKI_PREVIEW_BATCH,DIRECT_GET_BATCH}
 static final class Record {
  final String correlation;final Phase phase;final boolean start,ok;final long millis;final int bytes,http;
  final BatchState batchState;final int item,total,completed;final String errorKind,rigQualitySummary;
  Record(String c,Phase p,boolean s,boolean o,long m,int b,int h){this(c,p,s,o,m,b,h,null,-1,-1,-1,null);}
  Record(String c,Phase p,boolean s,boolean o,long m,int b,int h,BatchState state,int i,int n,int done,String error){this(c,p,s,o,m,b,h,state,i,n,done,error,null);}
  Record(String c,Phase p,boolean s,boolean o,long m,int b,int h,BatchState state,int i,int n,int done,String error,String quality){correlation=c;phase=p;start=s;ok=o;millis=m;bytes=b;http=h;batchState=state;item=i;total=n;completed=done;errorKind=error;rigQualitySummary=quality;}
 }
 enum BatchState {VERIFIED,ERROR,NOT_RUN,CANCELLED,EXPIRED,COMPLETE,PARTIAL,ABORTED}
 /** A bounded per-operation summary, with no names, poses, or transfer IDs.
  * A verified transfer can be a replay; its bytes are not network traffic. */
 static final class Batch implements AutoCloseable {
  final Context context;final Phase phase;final int total;final BatchState[] states;final long started;int completed;boolean finished,closed;
  Batch(Context context,Phase phase,int total){
   this.context=context;this.phase=phase;this.total=total;states=context==null?null:new BatchState[total];started=context==null?0:System.nanoTime();
  }
  void item(int index,BatchState state,long since,int bytes,String error){
   if(states==null||closed||index<0||index>=total||state==null)return;
   if(state==BatchState.EXPIRED){if(states[index]!=BatchState.VERIFIED)return;completed--;}
   else{if(states[index]!=null||state==BatchState.COMPLETE||state==BatchState.PARTIAL||state==BatchState.ABORTED)return;if(state==BatchState.VERIFIED)completed++;}
   states[index]=state;
   int verified=state==BatchState.VERIFIED&&bytes>=0&&bytes<=24*1024*1024?bytes:-1;
   context.emit(new Record(context.correlation,phase,false,state==BatchState.VERIFIED,Math.max(0,(System.nanoTime()-since)/1_000_000),verified,-1,state,index+1,total,-1,batchError(error)));
  }
  void finish(){finished=true;}
  public void close(){if(closed)return;closed=true;if(states==null)return;BatchState state=!finished?BatchState.ABORTED:completed==total?BatchState.COMPLETE:BatchState.PARTIAL;
   context.emit(new Record(context.correlation,phase,false,state==BatchState.COMPLETE,Math.max(0,(System.nanoTime()-started)/1_000_000),-1,-1,state,0,total,completed,null));
  }
 }
 static Batch batch(Phase phase,int total){
  Context context=capture();
  if(total<1||total>12||(phase!=Phase.IKI_PREVIEW_BATCH&&phase!=Phase.DIRECT_GET_BATCH))context=null;
  return new Batch(context,phase,total);
 }
 private static String batchError(String error){
  if(error==null)return null;
  switch(error){case "iki_preview_pose_unknown":case "iki_preview_pose_range":case "iki_preview_pose_invalid":case "iki_preview_render":case "iki_preview_png":case "iki_preview_empty":case "iki_preview_not_ready":case "iki_preview_missing":case "iki_preview_permission":case "iki_preview_waiting_delivery":return error;default:return null;}
 }
 static final class Context {
  final String correlation;final Consumer<Record> sink;final AtomicBoolean open=new AtomicBoolean(true);
  Context(String c,Consumer<Record> s){correlation=c;sink=s;}
  void emit(Record r){if(open.get())try{sink.accept(r);}catch(RuntimeException ignored){}}
 }
 private static final ThreadLocal<Context> CURRENT=new ThreadLocal<>();
 static String hash(String id){
  if(id==null||!id.matches("[A-Za-z0-9_-]{1,80}"))return "";
  try{byte[] v=MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8));StringBuilder s=new StringBuilder(64);for(byte x:v){s.append(Character.forDigit((x>>>4)&15,16));s.append(Character.forDigit(x&15,16));}return s.toString();}
  catch(Exception e){return "";}
 }
 static void bind(String request,Consumer<Record> sink){clear();String h=hash(request);if(!h.isEmpty()&&sink!=null)CURRENT.set(new Context(h,sink));}
 static Context capture(){Context c=CURRENT.get();return c!=null&&c.open.get()?c:null;}
 static void attach(Context c){if(c==null||!c.open.get())CURRENT.remove();else CURRENT.set(c);}
 static void detach(){CURRENT.remove();}
 static void clear(){Context c=CURRENT.get();if(c!=null)c.open.set(false);CURRENT.remove();}
 static String correlation(){Context c=capture();return c==null?"":c.correlation;}
 static final class Span implements AutoCloseable {
  final Context c;final Phase p;final long started=System.nanoTime();boolean success;int bytes=-1,http=-1;
  Span(Context c,Phase p){this.c=c;this.p=p;if(c!=null)c.emit(new Record(c.correlation,p,true,false,0,-1,-1));}
  void bytes(int n){if(n>=0&&n<=24*1024*1024)bytes=n;}
  void http(int code){if(code>=100&&code<=599)http=code;}
  void ok(){success=true;}
  public void close(){if(c!=null)c.emit(new Record(c.correlation,p,false,success,Math.max(0,(System.nanoTime()-started)/1_000_000),bytes,http));}
 }
 static Span begin(Phase p){return new Span(capture(),p);}
 /** Accept only fixed bundled renderer phases, never arbitrary JS strings. */
 static void nativeImportStage(String phase,boolean start,boolean ok,long millis){nativeImportStage(phase,start,ok,millis,null);}
 static void nativeImportStage(String phase,boolean start,boolean ok,long millis,String quality){
  if(phase==null||millis<0||millis>3600000)return;
  switch(phase){case "IKI_LAYER_READ":case "IKI_LAYER_PREFLIGHT":case "IKI_LAYER_ROLES":case "IKI_LAYER_MEASURE":case "IKI_LAYER_ALIGN":case "IKI_RIG_GENERATE":case "IKI_RIG_ATTACH":case "IKI_ATLAS":case "IKI_RIG_PHYSICS":case "IKI_RIG_VALIDATE":case "IKI_RIG_QUALITY":case "IKI_RIG_COMMIT":break;default:return;}
  Context c=capture();if(c!=null){String summary=!start&&!ok&&"IKI_RIG_QUALITY".equals(phase)?meshQualitySummary(quality):null;
   c.emit(new Record(c.correlation,Phase.valueOf(phase),start,ok,start?0:millis,-1,-1,null,-1,-1,-1,null,summary));}
 }
 // Local-only quality evidence. Rebuild from fixed semantic identifiers and
 // bounded numeric fields; never persist raw renderer errors or custom names.
 private static final String QUALITY_NUMBER="[-+]?(?:[0-9]{1,16}(?:\\.[0-9]{1,16})?|\\.[0-9]{1,16})(?:[eE][-+]?[0-9]{1,3})?";
 private static final java.util.regex.Pattern QUALITY_HEADER=java.util.regex.Pattern.compile("^Mesh quality gate: ([1-9][0-9]{0,3}) targets across ([1-9][0-9]{0,4}) poses\\. (?:repair=([a-z_]+); )?(.+)$");
 private static final java.util.regex.Pattern QUALITY_FINDING=java.util.regex.Pattern.compile("^(part|deformer):([A-Za-z0-9_-]{1,100}) (flip|collapse) (?:triangle ([0-9]{1,6})|cell ([0-9]{1,4}),([0-9]{1,4})) ratio ("+QUALITY_NUMBER+") @ (.+)$");
 private static final java.util.regex.Pattern QUALITY_VALUE=java.util.regex.Pattern.compile("^([A-Za-z0-9_-]{1,100})=("+QUALITY_NUMBER+")$");
 private static boolean qualityRole(String id){
  return id.matches("(?:body|face|neck|nose|mouth|mouth_open|mouth_inner|mouth_teeth|mouth_tongue|lip_upper|lip_lower|teeth|tongue|hair_front|hair_back|headDeformer|bodyDeformer|bodyWarp|headWarp|eyeWarp_[LR]|browWarp_[LR]|noseWarp|mouthWarp|(?:eye|iris|pupil|highlight|lash|lash_lower|lash_closed|lash_smile|brow|hair_side|arm|forearm|hand|leg|ear)_[LR]|extra_(?:ear|head)_(?:animal|fox|cat|wolf|rabbit)_ear_[LR]|extra_body_tail_down(?:_[LR])?|extra_body_(?:skirt_panel|skirt_hem|coat_tail|cape_panel|cloth_flap|dress_hem)(?:_[LR])?|extra_head_(?:pin_[LR]|star_clip))");
 }
 private static boolean qualityParameter(String id){
  if(id.matches("Param(?:Angle[XYZ]|BodyAngle[XYZ]|MouthOpenY|MouthForm|Eye[LR](?:Open|Smile)|EyeBall[XY]|Brow[LR](?:Y|Angle)|Breath|AmbientSway|Cheek|HairSway[XZ]|HairBackSway|Arm[LR]|Elbow[LR]|ArmPose[LR]|ArmPoseAngle[LR]|Wrist[LR])"))return true;
  if(id.matches("Sbr(?:BodyBalance|HairSide[LR]|HairBackPitch|(?:Hip|Knee|Ankle|Wrist)_[LR]|Finger_(?:thumb|index|middle|ring|little)(?:_[123])?_[LR])"))return true;
  for(String prefix:new String[]{"SbrSway_","SbrClothPitch_"})if(id.startsWith(prefix)&&qualityRole(id.substring(prefix.length())))return true;
  return false;
 }
 private static String qualityNumber(String input){
  try{double v=Double.parseDouble(input);return Double.isFinite(v)&&Math.abs(v)<=1e12?Double.toString(v):null;}catch(NumberFormatException invalid){return null;}
 }
 static String meshQualitySummary(String message){
  if(message==null||message.length()>8192)return null;
  java.util.regex.Matcher header=QUALITY_HEADER.matcher(unwrapError(message));if(!header.matches())return null;
  int targets=Integer.parseInt(header.group(1)),poses=Integer.parseInt(header.group(2));if(poses>32768)return null;
  String reason=header.group(3);
  if(reason==null||!reason.matches("incomplete_evidence|unsupported_target|unsupported_owner|neutral_defect|sway_unresolved|face_unresolved|final_unresolved"))reason="unknown";
  StringBuilder out=new StringBuilder("targets=").append(targets).append(" poses=").append(poses).append(" repair=").append(reason);
  String[] entries=header.group(4).split("; ",5);int count=0;
  for(String entry:entries){
   if(count>=4||count>=targets)break;
   java.util.regex.Matcher hit=QUALITY_FINDING.matcher(entry);if(!hit.matches())continue;
   String ratio=qualityNumber(hit.group(7));if(ratio==null)continue;
   StringBuilder item=new StringBuilder(" | ").append(hit.group(1)).append(':').append(qualityRole(hit.group(2))?hit.group(2):"other").append(' ').append(hit.group(3));
   if(hit.group(4)!=null)item.append(" triangle=").append(Integer.parseInt(hit.group(4)));
   else item.append(" cell=").append(Integer.parseInt(hit.group(5))).append(',').append(Integer.parseInt(hit.group(6)));
   item.append(" ratio=").append(ratio).append(" pose=");
   String pose=hit.group(8);int omitted=0,retained=0;
   if("rest".equals(pose))item.append("rest");
   else for(String token:pose.split(" ",-1)){
    java.util.regex.Matcher param=QUALITY_VALUE.matcher(token);
    if(!param.matches()||!qualityParameter(param.group(1))||retained>=24){omitted++;continue;}
    String value=qualityNumber(param.group(2));if(value==null){omitted++;continue;}
    if(retained++>0)item.append(' ');
    item.append(param.group(1)).append('=').append(value);
   }
   if(omitted>0)item.append(" omitted=").append(omitted);
   if(out.length()+item.length()>3072)break;
   out.append(item);count++;
  }
  return out.append(" | retained=").append(count).toString();
 }
 // Remote readback accepts only the already sanitized canonical summary.
 // Validate it again: stored records can be old, malformed or tampered.
 private static final java.util.regex.Pattern SAFE_QUALITY_HEADER=java.util.regex.Pattern.compile("^targets=([1-9][0-9]{0,3}) poses=([1-9][0-9]{0,4}) repair=(unknown|incomplete_evidence|unsupported_target|unsupported_owner|neutral_defect|sway_unresolved|face_unresolved|final_unresolved)$");
 private static final java.util.regex.Pattern SAFE_QUALITY_ITEM=java.util.regex.Pattern.compile("^(part|deformer):([A-Za-z0-9_-]{1,100}) (flip|collapse) (?:triangle=([0-9]{1,6})|cell=([0-9]{1,4}),([0-9]{1,4})) ratio=("+QUALITY_NUMBER+") pose=(.*)$");
 static String verifiedQualitySummary(String summary){
  if(summary==null||summary.length()>3100)return null;
  String[] fields=summary.split(" \\| ",-1);
  if(fields.length<2||fields.length>6)return null;
  java.util.regex.Matcher header=SAFE_QUALITY_HEADER.matcher(fields[0]);
  if(!header.matches()||Integer.parseInt(header.group(2))>32768||fields.length-2>Integer.parseInt(header.group(1))||!fields[fields.length-1].equals("retained="+(fields.length-2)))return null;
  for(int i=1;i<fields.length-1;i++){
   java.util.regex.Matcher hit=SAFE_QUALITY_ITEM.matcher(fields[i]);
   if(!hit.matches()||(!"other".equals(hit.group(2))&&!qualityRole(hit.group(2)))||!hit.group(7).equals(qualityNumber(hit.group(7))))return null;
   String pose=hit.group(8);
   if("rest".equals(pose)||pose.matches(" omitted=[1-9][0-9]{0,3}"))continue;
   int count=0;String[] tokens=pose.split(" ",-1);
   for(int j=0;j<tokens.length;j++){
    String token=tokens[j];
    if(j==tokens.length-1&&token.matches("omitted=[1-9][0-9]{0,3}"))continue;
    java.util.regex.Matcher param=QUALITY_VALUE.matcher(token);
    if(!param.matches()||!qualityParameter(param.group(1))||!param.group(2).equals(qualityNumber(param.group(2)))||++count>24)return null;
   }
  }
  return summary;
 }
 // Fixed categories, never return raw exception text, filenames, paths or JS errors.
 private static String unwrapError(String message){
  String m=message;while(m.startsWith("Error: "))m=m.substring(7);return m;
 }
 static String ikiError(String message){
  if(message==null)return null;
  String m=unwrapError(message);
  if(m.startsWith("Split refused: "))return "iki_export_rejected";
  if(m.startsWith("Iki layer import rejected: ")){String code=m.substring("Iki layer import rejected: ".length());switch(code){case "iki_input_budget":case "iki_import_payload":case "iki_import_conflict":case "iki_rig_rejected":case "iki_source_alignment":case "iki_mesh_quality":case "iki_layer_roles":case "iki_atlas":return code;default:return "iki_import_rejected";}}
  switch(m){
   case "Operation capability not negotiated":case "Iki Hub capability not negotiated":case "Split model requires negotiated agent protocol":case "Split model requires negotiated read capability":case "Review view not negotiated":return "iki_preview_capability";
   case "Iki model unavailable":case "Iki size limit":return "iki_model_unavailable";
   case "Missing model rights":case "Invalid model rights":return "iki_model_rights";
   case "Iki revision conflict":case "Preview revision or permission":return "iki_model_revision";
   case "Iki model archive invalid":return "iki_model_archive";
   case "Texture budget exceeds current device profile":return "iki_model_budget";
   case "Iki preview permission":return "iki_preview_permission";
   case "Iki preview not ready":return "iki_preview_not_ready";
   case "Iki preview unknown parameter":return "iki_preview_pose_unknown";
   case "Iki preview parameter range":return "iki_preview_pose_range";
   case "Iki preview invalid pose":return "iki_preview_pose_invalid";
   case "Iki preview empty render":return "iki_preview_empty";
   case "Iki preview render failed":case "Iki preview unavailable":return "iki_preview_render";
   case "Iki preview PNG failed":case "Iki preview budget":case "Iki preview interrupted":case "Iki preview chunk length":case "Framed preview dimensions":return "iki_preview_png";
   case "Preview missing or expired":return "iki_preview_missing";
   case "Iki private renderer unavailable":case "Private display unavailable":case "Private window unavailable":case "Iki renderer unavailable":case "Iki renderer closed":case "Iki command adapter missing":return "iki_renderer";case "Iki preview cache awaiting delivery":return "iki_preview_waiting_delivery";case "Iki renderer crashed":return "iki_renderer_crash";case "Iki renderer process killed":return "iki_renderer_killed";case "Iki renderer page load failed":return "iki_renderer_load";case "Iki renderer memory exhausted":return "iki_renderer_memory";case "Iki layer import rejected":case "Iki import refused":return "iki_import_rejected";case "Iki cancelled or timeout":return "iki_cancelled_or_timeout";case "Split staging destination":case "Split editor unavailable":case "Split editor response timeout":case "Creator not ready":case "Split lineage mismatch":case "Split archive write failed":case "Split archive readback failed":case "Split destination exists":case "Unexpected output or publication permission":return "iki_export_rejected";case "Model slot occupied or unavailable":return "iki_slot_conflict";case "Source archive unavailable or corrupt":return "iki_source_invalid";case "Mutation commit readback":case "Mutation commit permission or marker":case "Mutation render identity or permission":return "iki_commit";default:return null;}
 }
 // Fixed bridge status only: no arbitrary JS errors, parameter names or model paths.
 static String previewMessage(Object status){
  if(!(status instanceof String))return "Iki preview unavailable";
  switch((String)status){
   case "not_ready":return "Iki preview not ready";
   case "unknown_parameter":return "Iki preview unknown parameter";
   case "parameter_range":return "Iki preview parameter range";
   case "invalid_pose":case "invalid_view":return "Iki preview invalid pose";
   case "empty":return "Iki preview empty render";
   case "png":return "Iki preview PNG failed";
   case "render":return "Iki preview render failed";
   default:return "Iki preview unavailable";
  }
 }
 static String importFailure(String message){
  if(message==null)return "iki_import_rejected";String m=unwrapError(message);
  if(m.startsWith("Mesh quality gate:")||m.startsWith("Quality review")||m.startsWith("Too many authored stops")||m.startsWith("Balance torso")||m.startsWith("Balance foot")||m.startsWith("Missing limb seam")||m.startsWith("Limb child")||m.startsWith("Finger moved"))return "iki_mesh_quality";
  if(m.startsWith("Atlas ")||m.startsWith("Total atlas ")||m.startsWith("Single crop exceeds atlas")||m.startsWith("Multi-page assembly")||m.equals("Crop dimensions changed"))return "iki_atlas";
  if(m.contains("budget")||m.contains("exceeds")||m.contains("limit"))return "iki_input_budget";
  if(m.startsWith("Invalid layer")||m.startsWith("Invalid PNG")||m.startsWith("Local layer bundle unavailable")||m.startsWith("Layer frame")||m.startsWith("Layer canvas")||m.startsWith("Mixed framed")||m.startsWith("Empty layer:")||m.startsWith("Decoded canvas dimensions changed:")||m.startsWith("Select 1–"))return "iki_import_payload";
  if(m.equals("Document changed during import")||m.equals("Document changed during split import"))return "iki_import_conflict";
  if(m.startsWith("Source alignment:")||m.startsWith("Eye outside face")||m.startsWith("Eye sides reversed")||m.startsWith("Hip pivot outside"))return "iki_source_alignment";
  if(m.startsWith("Mesh quality gate:")||m.startsWith("Limb seam")||m.startsWith("Limb motion")||m.startsWith("Limb rest"))return "iki_mesh_quality";
  if(m.startsWith("auto-rig:")&&(m.contains("too short")||m.contains("would fold")||m.contains("hips")||m.contains("pivot")))return "iki_mesh_quality";
  if(m.startsWith("auto-rig:")||m.startsWith("Leg needs")||m.startsWith("Hand needs")||m.startsWith("Finger needs")||m.startsWith("Separate body layer requires")||m.startsWith("Supplemental draw order"))return "iki_layer_roles";
  if(m.equals("Rig was not committed"))return "iki_rig_rejected";
  return "iki_import_rejected";
 }
}
