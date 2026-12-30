package com.sbr.avatar;

import android.app.Presentation;
import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.FrameLayout;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** One serial Connect-owned editor job. Only bundled Iki and the verified input
 * are served; no arbitrary URL, Javascript from the caller, or screen capture. */
final class IkiRemoteEditor {
 private static final Handler MAIN=new Handler(Looper.getMainLooper());
 private static final String HOME="https://iki.sbr.invalid/iki/index.html?host=android";
 private final Context context;private final File input;private final boolean create,allowSplitRead,splitOutput;private final BooleanSupplier permit;
 private volatile IkiSplitModel archive;
 // Only for a newly authorized durable split Create.
 private String recoverySource,recoveryBinding;private volatile String recoveryToken;
 private boolean recoveryRepairInput;
 private static final class Replacement {final String hash;final byte[] bytes;Replacement(String hash,byte[] bytes){this.hash=hash;this.bytes=bytes;}}
 private volatile Replacement replacement;
 private String home=HOME;
 // The authenticated queue permit already carries the command expiry.
 private final CompletableFuture<Void> loaded=new CompletableFuture<>();
 private ImageReader reader;private VirtualDisplay display;private Presentation presentation;private WebView web;
 private volatile boolean closed,disposing;private volatile IOException rendererFailure;
 private DiagnosticLog.MemoryTrack memory;
 private IkiRemoteEditor(Context c,File input,boolean create,boolean allowSplitRead,boolean splitOutput,BooleanSupplier permit){context=c.getApplicationContext();this.input=input;this.create=create;this.allowSplitRead=allowSplitRead;this.splitOutput=splitOutput;this.permit=permit;}
 private boolean allowed(){
  return !closed&&!disposing&&permit.getAsBoolean();
 }
 private void check()throws IOException{if(rendererFailure!=null)throw rendererFailure;if(!permit.getAsBoolean()||Thread.currentThread().isInterrupted()||disposing)throw new InterruptedIOException("Iki cancelled or timeout");if(closed)throw new IOException("Iki renderer closed");}
 private <T>T await(CompletableFuture<T> value)throws Exception{
  while(true){check();try{T received=value.get(200,TimeUnit.MILLISECONDS);check();return received;}catch(TimeoutException ignored){}}
 }
 private void start(){
  if(!allowed()){loaded.completeExceptionally(new IOException("Iki permission"));return;}
  try{
   reader=ImageReader.newInstance(560,710,PixelFormat.RGBA_8888,2);
   reader.setOnImageAvailableListener(r->{try(Image image=r.acquireLatestImage()){}catch(RuntimeException ignored){}},MAIN);
   DisplayManager dm=context.getSystemService(DisplayManager.class);if(dm==null)throw new IOException("Private display unavailable");
   display=dm.createVirtualDisplay("SBR Iki editor",560,710,160,reader.getSurface(),DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY|DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,new VirtualDisplay.Callback(){@Override public void onStopped(){close();}},MAIN);
   Display d=display==null?null:display.getDisplay();if(d==null||(d.getFlags()&Display.FLAG_PRIVATE)==0||d.getDisplayId()==Display.DEFAULT_DISPLAY)throw new IOException("Private display unavailable");
   presentation=new Presentation(context,d);Window w=presentation.getWindow();if(w==null)throw new IOException("Private window unavailable");
   w.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
   FrameLayout host=new FrameLayout(presentation.getContext());presentation.setContentView(host,new ViewGroup.LayoutParams(-1,-1));
   presentation.setOnDismissListener(dialog->close());presentation.show();w.setLayout(-1,-1);
   web=RendererHost.create(presentation.getContext());web.getSettings().setBlockNetworkLoads(false);
   web.setWebViewClient(new WebViewClient(){
    @Override public void onPageFinished(WebView v,String url){if(home.equals(url)&&allowed())loaded.complete(null);}
    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
    @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){failRenderer(new IOException(detail.didCrash()?"Iki renderer crashed":"Iki renderer process killed"));return true;}
    @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError error){if(r.isForMainFrame())failRenderer(new IOException("Iki renderer page load failed"));}
    @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse response){if(r.isForMainFrame())failRenderer(new IOException("Iki renderer page load failed"));}
    @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
     Uri u=r.getUrl();String p=u.getPath();
     if(!allowed())return RendererResourceGuard.blockedIki();
     if("data".equals(u.getScheme()))return null;
     if(!IkiResourceRoute.local(u.getScheme(),u.getHost(),u.getPort(),r.getMethod(),p))return RendererResourceGuard.blockedIki();
     try{
      if(!r.isForMainFrame()&&u.getQuery()==null&&p.equals(create?"/iki/local-layers":"/iki/local-model")){
       IkiSplitModel current=archive;
       Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-store");
       if(create&&recoveryToken!=null){headers.put("X-SBR-Source",recoveryToken);headers.put("X-SBR-Draft-Recovery","1");}
       if(!create&&recoveryRepairInput)headers.put("X-SBR-Draft-Review","1");
       return new WebResourceResponse("application/json","UTF-8",200,"OK",headers,current==null?new FileInputStream(input):current.descriptor());
      }
      Replacement selected=replacement;
      if(!r.isForMainFrame()&&u.getQuery()==null&&selected!=null&&p.equals("/iki/local-replacement/"+selected.hash+".png")){
       if(!allowed())return RendererResourceGuard.blockedIki();return new WebResourceResponse("image/png",null,200,"OK",Collections.singletonMap("Cache-Control","no-store"),new ByteArrayInputStream(selected.bytes));
      }
      String textureHash=IkiResourceRoute.textureHash(p,u.getQuery(),r.isForMainFrame());
      if(textureHash!=null){
       IkiSplitModel current=archive;if(current==null||!allowed())return RendererResourceGuard.blockedIki();
       return new WebResourceResponse("image/png",null,200,"OK",Collections.singletonMap("Cache-Control","no-store"),current.texture(textureHash));
      }
      String mime=IkiResourceRoute.assetMime(p,false);if(mime==null)return RendererResourceGuard.blockedIki();
      return new WebResourceResponse(mime,"UTF-8",context.getAssets().open(p.substring(1)));
     }catch(Exception e){return RendererResourceGuard.blockedIki();}
    }
   });
   host.addView(web,new FrameLayout.LayoutParams(-1,-1));web.loadUrl(home);
  }catch(Exception|OutOfMemoryError e){failRenderer(new IOException(e instanceof OutOfMemoryError?"Iki renderer memory exhausted":"Iki private renderer unavailable",e));}
 }
 private void failRenderer(IOException error){if(closed)return;rendererFailure=error;loaded.completeExceptionally(error);close();}
 private void close(){
  if(closed)return;closed=true;loaded.completeExceptionally(new IOException("Iki renderer closed"));
  WebView old=web;web=null;try{RendererHost.release(old);}catch(RuntimeException ignored){}
  if(presentation!=null){try{presentation.setOnDismissListener(null);presentation.dismiss();}catch(RuntimeException ignored){}presentation=null;}
  if(display!=null){try{display.release();}catch(RuntimeException ignored){}display=null;}
  if(reader!=null){try{reader.setOnImageAvailableListener(null,null);reader.close();}catch(RuntimeException ignored){}reader=null;}
 }
 private Object eval(String fixedScript)throws Exception{
  check();CompletableFuture<String> result=new CompletableFuture<>();
  if(!MAIN.post(()->{if(!allowed()||web==null){result.completeExceptionally(new IOException("Iki renderer unavailable"));return;}try{web.evaluateJavascript(fixedScript,raw->{if(allowed())result.complete(raw);else result.completeExceptionally(new IOException("Iki renderer unavailable"));});}catch(RuntimeException e){result.completeExceptionally(e);}}))throw new IOException("Iki renderer handler unavailable");
  String raw=await(result);if(raw==null||raw.length()>65536)throw new IOException("Iki response bounds");return new JSONTokener(raw).nextValue();
 }
 private JSONObject ready(long after)throws Exception{return ready(after,false);}
 private JSONObject ready(long after,boolean traceImport)throws Exception{
  int reported=0;boolean started=false;
  while(true){check();Object value=eval("window.sbrIkiLocalCommand?window.sbrIkiLocalCommand({op:'inspect',offset:0}):null");
   JSONObject inspected=value instanceof JSONObject?(JSONObject)value:null;
   boolean ready=inspected!=null&&inspected.optBoolean("ok")&&inspected.optBoolean("ready")&&inspected.optLong("revision",-1)>after&&inspected.getJSONArray("parts").length()>0;
   if(ready&&!traceImport)return inspected;
   Object status=eval("window.sbrIkiNativeImportStatus?window.sbrIkiNativeImportStatus():null");
   if(status instanceof JSONObject){
    JSONObject state=(JSONObject)status;
    if(traceImport){
     JSONArray rows=state.optJSONArray("trace");
     if(rows!=null&&rows.length()<=12)while(reported<rows.length()){
      JSONObject row=rows.optJSONObject(reported);if(row==null)break;
      String phase=row.optString("phase"),outcome=row.optString("state");long duration=row.optLong("duration_ms",-1);
      if(!started){HubDiagnosticTrace.nativeImportStage(phase,true,false,0);started=true;}
      if("pending".equals(outcome))break;
      if(!"ok".equals(outcome)&&!"error".equals(outcome))break;
      HubDiagnosticTrace.nativeImportStage(phase,false,"ok".equals(outcome),duration,"rejected".equals(state.optString("state"))?state.optString("qualityError",null):null);reported++;started=false;
     }
    }
    if("rejected".equals(state.optString("state"))){
     if(traceImport&&recoveryToken!=null&&recoveryToken.equals(state.optString("recoverySource"))&&state.optString("qualityError").startsWith("Error: Mesh quality gate: "))retainRejectedDraft();
     throw new IOException("Iki layer import rejected: "+HubDiagnosticTrace.importFailure(state.optString("error")));
    }
   }
   if(ready)return inspected;
   Thread.sleep(250);
  }
 }
 private IkiDraftStore drafts(){return new IkiDraftStore(new File(context.getFilesDir(),"iki-rig-draft-v1"));}
 private void retainRejectedDraft(){
  File staged=null;
  try{
   check();
   File sourceDir=new File(context.getFilesDir(),"iki-source-v1");
   if(!IkiLayerBundle.verified(sourceDir,recoverySource).equals(input))return;
   IkiDraftStore store=drafts();staged=store.stageRecovery();
   WebView target=web;if(target==null)return;
   IkiSplitExport.Result snapshot=IkiSplitExport.receiveDraft(target,staged,()->allowed(),home.contains("ramTier=high"),true);
   if(!recoveryToken.equals(snapshot.source)||!snapshot.reviewRequired||snapshot.parent)throw new IOException("Recovery draft identity");
   check();
   if(!IkiLayerBundle.verified(sourceDir,recoverySource).equals(input))throw new IOException("Recovery source changed");
   store.commitRecovery(staged,recoverySource,recoveryBinding,()->allowed());
   // The enclosing failed Create disposes this editor. No success
   // receipt or library write follows a retained draft.
  }catch(Exception|OutOfMemoryError ignored){
   // Optional recovery cannot mask the original quality failure.
  }finally{if(staged!=null)staged.delete();}
 }
 private JSONObject open()throws Exception{
  check();
  if(memory==null)memory=DiagnosticLog.get(context).trackMemory(DiagnosticLog.MemoryScope.CONNECT_IKI);
  if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.BEFORE);
  boolean high=(allowSplitRead||splitOutput)&&IkiCreatorActivity.highResources(context);
  if(!create&&IkiSplitModel.isArchive(input)){
   if(!allowSplitRead)throw new IOException("Split model requires negotiated read capability");
   IkiSplitModel candidate;
   try(HubDiagnosticTrace.Span model=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_MODEL_OPEN)){
    try{candidate=IkiSplitModel.openForDevice(input,()->!allowed(),high);}
    catch(InterruptedIOException|IkiSplitArchive.DeviceBudgetExceeded refused){throw refused;}
    catch(IOException invalid){throw new IOException("Iki model archive invalid",invalid);}
    model.ok();
   }
   try{check();archive=candidate;}
   catch(Exception|OutOfMemoryError error){candidate.close();throw error;}
  }
  if(create&&splitOutput&&recoverySource!=null){
   try{if(drafts().emptySlot())recoveryToken=UUID.randomUUID().toString();}catch(IOException ignored){}
  }
  if(archive!=null||splitOutput)home=HOME+"&storage=split"+(high?"&ramTier=high":"");
  try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_RENDERER)){if(!MAIN.post(this::start))throw new IOException("Iki renderer handler unavailable");await(loaded);span.ok();}
  try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_IMPORT)){
  Object initial=eval("window.sbrIkiLocalCommand?window.sbrIkiLocalCommand({op:'inspect',offset:0}):null");
  if(!(initial instanceof JSONObject)||!((JSONObject)initial).optBoolean("ok")||!((JSONObject)initial).has("revision"))throw new IOException("Iki command adapter missing");
  long base=((JSONObject)initial).getLong("revision");
  if(!Boolean.TRUE.equals(eval(create?"window.sbrIkiImportNativePsd?window.sbrIkiImportNativePsd():false":"window.sbrIkiOpenNativeModel?window.sbrIkiOpenNativeModel():false")))throw new IOException("Iki import refused");
  JSONObject opened=ready(base,create);span.ok();if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.READY);return opened;}
 }
 private void run(File dest,JSONArray edits,boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,boolean optimize,boolean repair,HubAssetInbox inbox)throws Exception{
  HubLocalCommands.requireAdvancedCapability(edits,advanced,detailed,transfer,template,pose,physics,crop,replace,optimize,repair);
  if(allowSplitRead&&!splitOutput)throw new IOException("Read-only agent renderer");
  JSONObject current=open();
  try(HubDiagnosticTrace.Span rig=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_RIG)){
  for(int i=0;i<edits.length();i++){
   check();JSONObject edit=edits.getJSONObject(i);
   String type=edit.getString("type");
   boolean useAdvanced=HubLocalCommands.advancedEdit(type);
   JSONObject q=new JSONObject().put("session",current.getString("session")).put("revision",current.getLong("revision")).put("edit",edit);
   if(!useAdvanced)q.put("op","apply");
   // Only two fixed bundled entry points. Remote data is JSON quoted, never executable source.
   String method=useAdvanced?"sbrIkiAgentApply":"sbrIkiLocalCommand";
   Object raw;
   if(HubLocalCommands.foldRepairEdit(type)){
    raw=foldRepairOpened(current,edit,true);
   }else if(HubLocalCommands.hairCropEdit(type)||HubLocalCommands.hairReplaceEdit(type)||HubLocalCommands.hairOptimizeEdit(type)){
    boolean replaceHair=HubLocalCommands.hairReplaceEdit(type),optimizeHair=HubLocalCommands.hairOptimizeEdit(type);
    JSONObject args=new JSONObject().put("session",current.getString("session")).put("revision",current.getLong("revision")).put("id",edit.getString("id"));
    if(replaceHair){if(inbox==null)throw new IOException("Replacement inbox unavailable");String hash=edit.getString("asset_sha256");args.put("asset_sha256",hash).put("frame",edit.getJSONObject("frame"));replacement=new Replacement(hash,inbox.verifiedPngBytes(hash,()->allowed()));}
    else if(optimizeHair)args.put("prune",edit.getBoolean("prune")).put("swayScale",edit.getDouble("swayScale"));
    else args.put("margins",edit.getJSONObject("margins"));
    try{
     String input="JSON.parse("+JSONObject.quote(args.toString())+")",entry=replaceHair?"sbrIkiLocalReplaceHair":optimizeHair?"sbrIkiLocalOptimizeHair":"sbrIkiLocalCropHair";
     Object started=eval("(()=>{if(!window."+entry+")return false;window.sbrNativeCropResult=null;window."+entry+"("+input+").then(r=>{window.sbrNativeCropResult=r},()=>{window.sbrNativeCropResult={ok:false}});return true})()");
     if(!Boolean.TRUE.equals(started))throw new IOException("Hair edit unavailable");
     do{check();raw=eval("window.sbrNativeCropResult");if(raw==null||raw==JSONObject.NULL)Thread.sleep(250);}while(raw==null||raw==JSONObject.NULL);
     eval("delete window.sbrNativeCropResult;true");
    }finally{replacement=null;}
   }else raw=eval("window."+method+"?window."+method+"(JSON.parse("+JSONObject.quote(q.toString())+")):null");
   if(!(raw instanceof JSONObject)||!((JSONObject)raw).optBoolean("ok"))throw new IOException("Iki edit rejected");
   JSONObject result=(JSONObject)raw;
   if(!current.getString("session").equals(result.optString("session"))||result.optLong("revision",-1)<=current.getLong("revision")||!result.optBoolean("localOnly"))throw new IOException("Iki edit receipt mismatch");
   if(useAdvanced&&(!"sbr-agent-review/1".equals(result.optString("protocol"))||!type.equals(result.optString("operation"))))throw new IOException("Advanced rig receipt mismatch");
   current=ready(current.getLong("revision"));
   if(result.getLong("revision")!=current.getLong("revision")||!result.getString("session").equals(current.getString("session")))throw new IOException("Iki rendered revision mismatch");
  }
  rig.ok();}
  try(HubDiagnosticTrace.Span export=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_EXPORT)){
  if(splitOutput){
   check();
   if(dest.exists()&&(!dest.isFile()||dest.length()!=0||!dest.delete()))throw new IOException("Split staging destination");
   WebView target=web;if(target==null)throw new IOException("Split editor unavailable");
   IkiSplitExport.Result result=IkiSplitExport.receive(target,dest,()->allowed(),home.contains("ramTier=high"));
   // An edited copy must retain the opened document lineage; source imports
   // must not claim an unrelated parent.
   if(result.parent==create)throw new IOException("Split lineage mismatch");
   check();export.ok();return;
  }
  Object size=eval("window.sbrIkiExportBegin?window.sbrIkiExportBegin():0");
  if(!(size instanceof Number))throw new IOException("Iki export size");
  int n=((Number)size).intValue();if(n<1||n>32*1024*1024||!LibraryStorage.enough(dest.getParentFile().getUsableSpace(),n))throw new IOException("Iki export budget");
  try(FileOutputStream out=new FileOutputStream(dest)){
   for(int offset=0;offset<n;){check();int count=Math.min(24576,n-offset);Object raw=eval("window.sbrIkiExportChunk("+offset+","+count+")");if(!(raw instanceof String))throw new IOException("Iki export interrupted");byte[] bytes=Base64.getDecoder().decode((String)raw);if(bytes.length!=count)throw new IOException("Iki chunk length");out.write(bytes);offset+=count;}
   out.getFD().sync();
  }
  eval("window.sbrIkiExportEnd();true");check();IkiBackupGuard.validate(dest);export.ok();}
 }
 private byte[] capture(JSONObject pose,JSONObject view)throws Exception{
  open();return captureOpened(pose,view);
 }
 private byte[] captureOpened(JSONObject pose,JSONObject view)throws Exception{
  check();
  if(view!=null)HubLocalCommands.validateReviewView(view);
  String input=view==null?pose.toString():new JSONObject().put("pose",pose).put("view",view).toString();
  String entry=view==null?"sbrIkiPreviewBegin":"sbrIkiFramedPreviewBegin";
  int count;
  try(HubDiagnosticTrace.Span capture=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_PREVIEW_CAPTURE)){
   Object size=eval("window."+entry+"?window."+entry+"(JSON.parse("+JSONObject.quote(input)+")):0");
   if(!(size instanceof Number))throw new IOException("Iki preview unavailable");
   count=((Number)size).intValue();
   if(count<1){
    Object reason=eval("window.sbrIkiPreviewStatus?window.sbrIkiPreviewStatus():null");
    throw new IOException(HubDiagnosticTrace.previewMessage(reason));
   }
   capture.ok();
  }
  try(HubDiagnosticTrace.Span read=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_PREVIEW_READBACK)){
   byte[] png=readPreview(count);
   if(view!=null&&(png.length<24||java.nio.ByteBuffer.wrap(png).getInt(16)!=768||java.nio.ByteBuffer.wrap(png).getInt(20)!=768))throw new IOException("Framed preview dimensions");
   read.bytes(png.length);read.ok();return png;
  }
 }
 private byte[] readPreview(int n)throws Exception{
  if(n<1||n>2*1024*1024)throw new IOException("Iki preview budget");
  ByteArrayOutputStream out=new ByteArrayOutputStream(n);
  try{for(int offset=0;offset<n;){check();int count=Math.min(24576,n-offset);Object raw=eval("window.sbrIkiPreviewChunk("+offset+","+count+")");if(!(raw instanceof String))throw new IOException("Iki preview interrupted");byte[] bytes=Base64.getDecoder().decode((String)raw);if(bytes.length!=count)throw new IOException("Iki preview chunk length");out.write(bytes);offset+=count;}}
  finally{eval("window.sbrIkiPreviewEnd();true");}
  byte[] bytes=out.toByteArray();PngLayer.inspect(bytes);check();return bytes;
 }
 static byte[] preview(Context c,File input,JSONObject pose,BooleanSupplier permit)throws Exception{return preview(c,input,pose,false,permit);}
 static byte[] preview(Context c,File input,JSONObject pose,boolean allowSplitRead,BooleanSupplier permit)throws Exception{return preview(c,input,pose,null,allowSplitRead,permit);}
 static byte[] preview(Context c,File input,JSONObject pose,JSONObject view,boolean allowSplitRead,BooleanSupplier permit)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  IkiRemoteEditor job=new IkiRemoteEditor(c,input,false,allowSplitRead,false,permit);
  try{return job.capture(pose,view);}finally{job.dispose();}
 }
 static JSONObject previewBatch(Context c,File input,JSONArray poses,JSONObject view,boolean allowSplitRead,String project,HubPreviewContract.Cache cache,BooleanSupplier permit,java.util.function.IntConsumer progress)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  IkiRemoteEditor job=new IkiRemoteEditor(c,input,false,allowSplitRead,false,permit);
  try{
   if(view!=null)HubLocalCommands.validateReviewView(view);
   job.open();
   return HubPreviewContract.batch(poses,project,cache,pose->job.captureOpened(pose,view),permit,()->System.currentTimeMillis()/1000,progress);
  }finally{job.dispose();}
 }
 static final class MotionFrame {
  final byte[] png;final JSONObject evidence;
  MotionFrame(byte[] png,JSONObject evidence){this.png=png;this.evidence=evidence;}
 }
 private MotionFrame motionFrame(JSONObject args)throws Exception{
  open();
  JSONObject input=new JSONObject().put("clip",args.getJSONObject("clip")).put("options",args.getJSONObject("options")).put("frame",args.getInt("frame"));
  Object raw=eval("window.sbrIkiMotionPreviewBegin?window.sbrIkiMotionPreviewBegin(JSON.parse("+JSONObject.quote(input.toString())+")):null");
  if(!(raw instanceof JSONObject))throw new IOException("Iki motion frame rejected");
  JSONObject report=(JSONObject)raw;
  if(report.getInt("frame")!=args.getInt("frame")||report.getInt("elapsed_ms")<0||report.getInt("physics_outputs")<0)throw new IOException("Motion frame identity");
  byte[] png=readPreview(report.getInt("bytes"));report.remove("bytes");check();
  return new MotionFrame(png,report);
 }
 static MotionFrame motionPreview(Context c,File input,JSONObject args,BooleanSupplier permit)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  IkiRemoteEditor job=new IkiRemoteEditor(c,input,false,true,false,permit);
  try{return job.motionFrame(args);}finally{job.dispose();}
 }
 private JSONObject motionReport(JSONObject args)throws Exception{return motionReportOpened(args,open());}
 private JSONObject motionReportOpened(JSONObject args,JSONObject current)throws Exception{
  check();
  JSONObject q=new JSONObject().put("session",current.getString("session")).put("revision",current.getLong("revision"))
    .put("clip",args.getJSONObject("clip")).put("options",args.getJSONObject("options"));
  Object raw=eval("window.sbrIkiMotionReview?window.sbrIkiMotionReview(JSON.parse("+JSONObject.quote(q.toString())+")):null");
  if(!(raw instanceof JSONObject))throw new IOException("Iki motion review unavailable");
  JSONObject report=(JSONObject)raw;
  if(!report.optBoolean("ok")||!"sbr-motion-runtime-review/1".equals(report.optString("protocol"))||
    !q.getString("session").equals(report.optString("session"))||q.getLong("revision")!=report.optLong("revision",-1)||!report.optBoolean("localOnly"))
   throw new IOException("Motion review rejected");
  check();report.remove("session");report.put("editor_revision",report.getLong("revision"));report.remove("revision");return report;
 }
 static JSONObject motionReview(Context c,File input,JSONObject args,BooleanSupplier permit)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  IkiRemoteEditor job=new IkiRemoteEditor(c,input,false,true,false,permit);
  try{return job.motionReport(args);}finally{job.dispose();}
 }
 private JSONObject foldRepairOpened(JSONObject current,JSONObject edit,boolean apply)throws Exception{
    check();
    JSONObject args=new JSONObject().put("session",current.getString("session")).put("revision",current.getLong("revision")).put("id",edit.getString("id")).put("parameter",edit.getString("parameter")).put("apply",apply);
    for(String key:Arrays.asList("parameterY","eyeSide"))if(edit.has(key))args.put(key,edit.getString(key));
    String request="JSON.parse("+JSONObject.quote(args.toString())+")";
    Object started=eval("(()=>{if(!window.sbrIkiLocalFoldRepair)return false;window.sbrNativeRepairResult=null;window.sbrIkiLocalFoldRepair("+request+").then(r=>{window.sbrNativeRepairResult=r},()=>{window.sbrNativeRepairResult={ok:false}});return true})()");
    if(!Boolean.TRUE.equals(started))throw new IOException("Fold repair unavailable");
    Object raw;
    do{check();raw=eval("window.sbrNativeRepairResult");if(raw==null||raw==JSONObject.NULL)Thread.sleep(250);}while(raw==null||raw==JSONObject.NULL);
    eval("delete window.sbrNativeRepairResult;true");
    if(!(raw instanceof JSONObject))throw new IOException("Repair receipt unavailable");
    JSONObject result=(JSONObject)raw;
    HubLocalCommands.validateFoldRepairReceipt(edit,current,result,apply);
    check();return result;
 }
 static JSONObject previewFoldRepair(Context c,File input,JSONObject edit,BooleanSupplier permit)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  if(!HubLocalCommands.foldRepairEdit(edit.getString("type")))throw new IOException("Recovery preview edit type");
  IkiRemoteEditor job=new IkiRemoteEditor(c,input,false,true,false,permit);
  try{
   JSONObject current=job.open(),report=job.foldRepairOpened(current,edit,false);
   // No write, export or revision increment in this private editor.
   JSONObject after=job.ready(-1);
   if(!current.getString("session").equals(after.getString("session"))||current.getLong("revision")!=after.getLong("revision"))throw new IOException("Recovery preview changed document");
   report.remove("session");report.put("editor_revision",report.getLong("revision"));report.remove("revision");
   job.check();return report;
  }finally{job.dispose();}
 }
 /** Native preparation for an explicitly authorized durable recovery
  * mutation. No library writer, no original Create completion. Do not
  * invoke from the read-only checkpoint path. The future mutation
  * coordinator must journal the exact staged candidate before commit.
  */
 static JSONObject stageRecoveryRepair(Context c,IkiDraftStore.Draft expected,File dest,JSONObject edit,BooleanSupplier permit)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  if(expected==null||!expected.reviewRequired||expected.source==null||expected.recoveryBinding==null||
     !HubLocalCommands.foldRepairEdit(edit.getString("type"))||!permit.getAsBoolean()||
     !expected.hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(expected.file))))throw new IOException("Recovery repair identity");
  IkiRemoteEditor job=new IkiRemoteEditor(c,expected.file,false,true,false,permit);
  job.recoveryRepairInput=true;
  boolean staged=false,success=false;
  try{
   JSONObject current=job.open(),receipt=job.foldRepairOpened(current,edit,true);
   JSONObject after=job.ready(current.getLong("revision"));
   if(!current.getString("session").equals(after.getString("session"))||receipt.getLong("revision")!=after.getLong("revision"))throw new IOException("Recovery repair revision mismatch");
   // Review the installed edit, not only the dry-run candidate.
   JSONObject reviewed=job.agentOpened(true,after);
   if(!"passed".equals(reviewed.optString("geometry"))||reviewed.optInt("issueCount",-1)!=0||reviewed.optInt("testedPoses",0)<1||reviewed.optBoolean("issueDetailsTruncated",true))throw new IOException("Recovered rig quality not proven");
   job.check();
   WebView target=job.web;if(target==null)throw new IOException("Recovery editor unavailable");
   IkiSplitExport.Result snapshot=IkiSplitExport.receiveDraft(target,dest,()->job.allowed(),job.home.contains("ramTier=high"),false);
   staged=true;
   if(!snapshot.reviewRequired||!snapshot.parent||snapshot.source!=null)throw new IOException("Recovery repair archive identity");
   String candidateHash=MeshRevision.hashIkiArchive(new FileInputStream(dest));
   if(expected.hash.equals(candidateHash)||!expected.hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(expected.file))))throw new IOException("Recovery repair archive changed");
   job.check();
   receipt.remove("session");receipt.put("editor_revision",receipt.getLong("revision"));receipt.remove("revision");
   JSONObject result=new JSONObject().put("before_sha256",expected.hash).put("candidate_sha256",candidateHash).put("bytes",dest.length()).put("repair",receipt).put("geometry",reviewed).put("review_required",true);
   success=true;return result;
  }finally{if(staged&&!success)dest.delete();job.dispose();}
 }
 private JSONObject agent(boolean review)throws Exception{return agentOpened(review,open());}
 private JSONObject agentOpened(boolean review,JSONObject current)throws Exception{
  check();
  JSONObject identity=new JSONObject().put("session",current.getString("session")).put("revision",current.getLong("revision"));
  String q="JSON.parse("+JSONObject.quote(identity.toString())+")";
  Object raw;
  if(!review)raw=eval("window.sbrIkiAgentPlan?window.sbrIkiAgentPlan("+q+"):null");
  else{
   Object started=eval("(()=>{if(!window.sbrIkiAgentReview)return false;window.sbrNativeAgentResult=null;window.sbrIkiAgentReview("+q+").then(r=>{window.sbrNativeAgentResult=r},()=>{window.sbrNativeAgentResult={ok:false}});return true})()");
   if(!Boolean.TRUE.equals(started))throw new IOException("Agent review unavailable");
   do{check();raw=eval("window.sbrNativeAgentResult");if(raw==null||raw==JSONObject.NULL)Thread.sleep(250);}while(raw==null||raw==JSONObject.NULL);
   eval("delete window.sbrNativeAgentResult;true");
  }
  if(!(raw instanceof JSONObject))throw new IOException("Agent result unavailable");
  JSONObject result=(JSONObject)raw;
  if(!result.optBoolean("ok")||!"sbr-agent-review/1".equals(result.optString("protocol"))||!identity.getString("session").equals(result.optString("session"))||identity.getLong("revision")!=result.optLong("revision",-1)||!result.optBoolean("localOnly"))throw new IOException("Agent result rejected");
  check();
  result.remove("session");result.put("editor_revision",result.getLong("revision"));result.remove("revision");
  return result;
 }
 static JSONObject agent(Context c,File input,boolean review,BooleanSupplier permit)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  IkiRemoteEditor job=new IkiRemoteEditor(c,input,false,true,false,permit);
  try{return job.agent(review);}finally{job.dispose();}
 }
 /** Existing full geometry review and runtime motion sampling, on one
  * private imported document and exact editor revision. No model writes. */
 static JSONObject integratedReview(Context c,File input,JSONObject args,BooleanSupplier permit,java.util.function.IntConsumer progress)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  IkiRemoteEditor job=new IkiRemoteEditor(c,input,false,true,false,permit);
  try{
   JSONObject current=job.open();job.check();
   JSONObject rig=job.agentOpened(true,current);
   if(progress!=null)progress.accept(1);
   job.check();
   JSONObject motion=job.motionReportOpened(args,current);
   if(progress!=null)progress.accept(2);
   job.check();
   return new JSONObject().put("report",rig).put("motion_evidence",motion);
  }finally{job.dispose();}
 }
 private void dispose(){
  // Deny new asset requests and callbacks immediately, even if UI disposal
  // is delayed. Only the main thread destroys Android rendering objects.
  disposing=true;
  CompletableFuture<Void> done=new CompletableFuture<>();
  MAIN.post(()->{try{close();done.complete(null);}catch(RuntimeException|LinkageError|OutOfMemoryError e){done.completeExceptionally(e);throw e;}});
  boolean returned=false;
  try{done.get(3,TimeUnit.SECONDS);returned=true;}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}catch(Exception ignored){}
  finally{
   IkiSplitModel current=archive;archive=null;if(current!=null)try{current.close();}catch(IOException ignored){returned=false;}
   if(memory!=null)memory.mark(returned?DiagnosticStore.MemoryPhase.AFTER:DiagnosticStore.MemoryPhase.INCOMPLETE);
  }
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,BooleanSupplier permit)throws Exception{render(c,input,create,edits,dest,false,permit);}
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,false,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,false,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,false,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,transfer,false,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,boolean template,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,transfer,template,false,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,transfer,template,pose,false,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,transfer,template,pose,physics,false,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,transfer,template,pose,physics,crop,false,null,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,HubAssetInbox inbox,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,transfer,template,pose,physics,crop,replace,false,inbox,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,boolean optimize,HubAssetInbox inbox,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,transfer,template,pose,physics,crop,replace,optimize,false,inbox,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,boolean optimize,boolean repair,HubAssetInbox inbox,BooleanSupplier permit)throws Exception{
  render(c,input,create,edits,dest,splitOutput,advanced,detailed,transfer,template,pose,physics,crop,replace,optimize,repair,inbox,null,null,permit);
 }
 static void render(Context c,File input,boolean create,JSONArray edits,File dest,boolean splitOutput,boolean advanced,boolean detailed,boolean transfer,boolean template,boolean pose,boolean physics,boolean crop,boolean replace,boolean optimize,boolean repair,HubAssetInbox inbox,String recoverySource,String recoveryBinding,BooleanSupplier permit)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  if((recoverySource==null)!=(recoveryBinding==null)||recoverySource!=null&&(!create||!splitOutput||!MeshRevision.validHash(recoverySource)||!MeshRevision.validHash(recoveryBinding)))throw new IOException("Recovery source identity");
  if(repair&&!splitOutput||advanced&&!splitOutput||detailed&&!advanced||transfer&&!detailed||template&&!transfer||pose&&!template||physics&&!pose||crop&&!physics||replace&&(!crop||inbox==null)||optimize&&!replace)throw new IOException("Advanced rig requires negotiated split write");
  IkiRemoteEditor job=new IkiRemoteEditor(c,input,create,splitOutput,splitOutput,permit);
  job.recoverySource=recoverySource;job.recoveryBinding=recoveryBinding;
  try{job.run(dest,edits,advanced,detailed,transfer,template,pose,physics,crop,replace,optimize,repair,inbox);}
  finally{job.dispose();}
 }
}
