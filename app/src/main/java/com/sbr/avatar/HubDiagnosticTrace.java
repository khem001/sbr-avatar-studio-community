package com.sbr.avatar;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Bounded local diagnostics only. No credentials, payloads or network. */
final class HubDiagnosticTrace {
 enum Phase {GET_HEADERS,GET_FRAMING,GET_BODY,INBOX_WRITE,INBOX_HASH,PNG_DECODE,INBOX_COMMIT,PUT_BODY,PUT_HEADERS,PUT_FRAMING,PUT_RECEIPT,CONTROL,ACK,QUEUE_EXECUTE,QUEUE_RECEIPT,IKI_SOURCE,IKI_BEGIN,IKI_RENDERER,IKI_IMPORT,IKI_RIG,IKI_EXPORT,IKI_STORE}
 static final class Record {
  final String correlation;final Phase phase;final boolean start,ok;final long millis;final int bytes,http;
  Record(String c,Phase p,boolean s,boolean o,long m,int b,int h){correlation=c;phase=p;start=s;ok=o;millis=m;bytes=b;http=h;}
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
 // Fixed categories, never return raw exception text, filenames, paths or JS errors.
 private static String unwrapError(String message){
  String m=message;while(m.startsWith("Error: "))m=m.substring(7);return m;
 }
 static String ikiError(String message){
  if(message==null)return null;
  String m=unwrapError(message);
  if(m.startsWith("Split refused: "))return "iki_export_rejected";
  if(m.startsWith("Iki layer import rejected: ")){String code=m.substring("Iki layer import rejected: ".length());switch(code){case "iki_input_budget":case "iki_import_payload":case "iki_import_conflict":case "iki_rig_rejected":case "iki_source_alignment":case "iki_mesh_quality":case "iki_layer_roles":case "iki_atlas":return code;default:return "iki_import_rejected";}}
  switch(m){case "Iki private renderer unavailable":case "Private display unavailable":case "Private window unavailable":case "Iki renderer unavailable":case "Iki renderer closed":case "Iki command adapter missing":return "iki_renderer";case "Iki preview cache awaiting delivery":return "iki_preview_waiting_delivery";case "Iki renderer crashed":return "iki_renderer_crash";case "Iki renderer process killed":return "iki_renderer_killed";case "Iki renderer page load failed":return "iki_renderer_load";case "Iki renderer memory exhausted":return "iki_renderer_memory";case "Iki layer import rejected":case "Iki import refused":return "iki_import_rejected";case "Iki cancelled or timeout":return "iki_cancelled_or_timeout";case "Split staging destination":case "Split editor unavailable":case "Split editor response timeout":case "Creator not ready":case "Split lineage mismatch":case "Unexpected output or publication permission":return "iki_export_rejected";case "Model slot occupied or unavailable":return "iki_slot_conflict";case "Source archive unavailable or corrupt":return "iki_source_invalid";case "Mutation commit readback":case "Mutation commit permission or marker":case "Mutation render identity or permission":return "iki_commit";default:return null;}
 }
 static String importFailure(String message){
  if(message==null)return "iki_import_rejected";String m=unwrapError(message);
  if(m.contains("budget")||m.contains("exceeds")||m.contains("limit"))return "iki_input_budget";
  if(m.startsWith("Invalid layer")||m.startsWith("Invalid PNG")||m.startsWith("Local layer bundle unavailable")||m.startsWith("Layer frame")||m.startsWith("Layer canvas")||m.startsWith("Mixed framed"))return "iki_import_payload";
  if(m.equals("Document changed during import")||m.equals("Document changed during split import"))return "iki_import_conflict";
  if(m.startsWith("Source alignment:")||m.startsWith("Eye outside face")||m.startsWith("Eye sides reversed")||m.startsWith("Hip pivot outside"))return "iki_source_alignment";
  if(m.startsWith("Mesh quality gate:")||m.startsWith("Limb seam")||m.startsWith("Limb motion")||m.startsWith("Limb rest"))return "iki_mesh_quality";
  if(m.startsWith("auto-rig:")||m.startsWith("Leg needs")||m.startsWith("Hand needs")||m.startsWith("Finger needs"))return "iki_layer_roles";
  if(m.startsWith("Atlas ")||m.startsWith("Multi-page assembly"))return "iki_atlas";
  if(m.equals("Rig was not committed"))return "iki_rig_rejected";
  return "iki_import_rejected";
 }
}
