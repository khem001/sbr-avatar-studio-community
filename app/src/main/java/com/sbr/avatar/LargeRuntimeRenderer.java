package com.sbr.avatar;
import android.app.ActivityManager;
import android.content.Context;
import android.os.*;
import android.webkit.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local experimental runtime for owner-reviewed V2 packages. No network fallback. */
final class LargeRuntimeRenderer {
 private static final Handler MAIN=new Handler(Looper.getMainLooper());
 private static final Map<WebView,Session> SESSIONS=new IdentityHashMap<>();
 private static final ThreadPoolExecutor WORK=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4));
 static {WORK.allowCoreThreadTimeOut(true);}
 static boolean allowed(Context c,long pixels){
  ActivityManager m=c.getSystemService(ActivityManager.class);PowerManager p=c.getSystemService(PowerManager.class);
  if(m==null||p==null)return false;ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();m.getMemoryInfo(info);
  return CreatorMemoryBudget.permitLarge(info.availMem,info.threshold,info.lowMemory,p.getCurrentThermalStatus(),pixels);
 }
 private static synchronized Session session(WebView v){return SESSIONS.get(v);}
 static boolean attached(WebView v){return session(v)!=null;}
 static boolean failed(WebView v){Session s=session(v);return s!=null&&s.failed;}
 static void load(Context c,WebView view,File source,String expectedHash,String options)throws Exception{
  release(view);
  if(!MeshRevision.validHash(expectedHash)||!allowed(c,1))throw new IOException("V2 runtime resources or rights");
  Session s=new Session(c.getApplicationContext(),view);synchronized(LargeRuntimeRenderer.class){if(SESSIONS.size()>=4)throw new IOException("V2 renderer session limit");SESSIONS.put(view,s);}
  DiagnosticLog.get(c).event(DiagnosticLog.Event.V2_RUNTIME_LOAD,DiagnosticLog.Outcome.START);
  try{
   RendererHost.load(view,"https://sbr.invalid/creator-pack-runtime-loading","<!doctype html><meta charset='utf-8'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'\"><body>Loading V2…");
   s.future=WORK.submit(()->{
    RendererTexturePage page=null;String html=null;boolean ok=false;
    try{
     if(!s.live.get()||!expectedHash.equals(LargeRigTexturePack.runtimeHash(source)))throw new IOException("V2 rights hash");
     page=RendererTexturePage.large(source,s.context.getCacheDir(),()->!s.live.get());
     LargeRigTexturePack.runtimeGeometry(page.original,page.model);
     if(!s.live.get()||!allowed(s.context,page.pixels)||!expectedHash.equals(LargeRigTexturePack.runtimeHash(source)))throw new IOException("V2 resources or changed file");
     html=ModelLibrary.splitDraftMonitorHtml(s.context,page);ok=true;
    }catch(Exception|OutOfMemoryError ignored){}
    final RendererTexturePage prepared=page;final String content=html;final boolean success=ok;
    MAIN.post(()->{
     if(!s.live.get()||session(view)!=s){if(prepared!=null)prepared.close();return;}
     if(!success){if(prepared!=null)prepared.close();DiagnosticLog.get(s.context).event(DiagnosticLog.Event.V2_RUNTIME_LOAD,DiagnosticLog.Outcome.ERROR);s.fail();return;}
     s.page=prepared;try{
      // Existing options still control pose, frame, stream and physics.
      RendererHost.load(view,"https://sbr.invalid/creator-pack-runtime?view=1&splitTextures=1&atlas=0"+options,content);
      s.started=SystemClock.uptimeMillis();MAIN.postDelayed(s.watch,300);
     }catch(RuntimeException|OutOfMemoryError e){s.fail();}
    });
   });
  }catch(RuntimeException|OutOfMemoryError e){release(view);throw new IOException("V2 renderer busy or unavailable",e);}
 }
 static WebResourceResponse intercept(WebView v,WebResourceRequest request){
  Session s=session(v);if(s==null||!s.live.get()||s.failed)return null;
  RendererTexturePage page=s.page;if(page==null)return null;
  RendererTextureSource.Body body=page.source.open(request.getMethod(),request.getUrl().toString(),request.isForMainFrame(),()->s.live.get()&&!s.failed);
  if(body==null)return null;Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-store");headers.put("Content-Length",Integer.toString(body.length));headers.put("X-Content-Type-Options","nosniff");
  return new WebResourceResponse("image/png",null,200,"OK",headers,body.stream);
 }
 static void release(WebView v){
  Session s;synchronized(LargeRuntimeRenderer.class){s=SESSIONS.remove(v);}
  if(s==null)return;s.live.set(false);MAIN.removeCallbacks(s.watch);if(s.future!=null)s.future.cancel(true);s.drop();
 }
 private static final class Session{
  final Context context;final WebView view;final AtomicBoolean live=new AtomicBoolean(true);
  volatile RendererTexturePage page;volatile boolean failed;Future<?> future;long started;boolean ready;
  Session(Context c,WebView v){context=c;view=v;}
  final Runnable watch=new Runnable(){public void run(){if(!live.get()||failed||page==null)return;if(!allowed(context,page.pixels)){DiagnosticLog.get(context).event(DiagnosticLog.Event.V2_RUNTIME_RESOURCE_STOP,DiagnosticLog.Outcome.CANCELLED);fail();return;}try{view.evaluateJavascript(RendererGate.READY_PROBE,value->{if(!live.get()||failed||page==null)return;int code=RendererGate.parse(value);if(code==-2||code==-3||(!ready&&RendererGate.expired(started,SystemClock.uptimeMillis()))){DiagnosticLog.get(context).event(DiagnosticLog.Event.V2_RUNTIME_LOAD,DiagnosticLog.Outcome.ERROR);fail();return;}if(RendererGate.ready(code)&&!ready){ready=true;DiagnosticLog.get(context).event(DiagnosticLog.Event.V2_RUNTIME_LOAD,DiagnosticLog.Outcome.OK);}MAIN.postDelayed(this,ready?5000:300);});}catch(RuntimeException e){fail();}}};
  void drop(){RendererTexturePage old=page;page=null;if(old!=null)old.close();}
  void fail(){
   if(!live.get()||failed)return;failed=true;MAIN.removeCallbacks(watch);drop();
   try{RendererHost.load(view,"https://sbr.invalid/creator-pack-runtime-error","<!doctype html><meta charset='utf-8'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; script-src 'unsafe-inline'\"><body>V2 renderer unavailable<script>window.sbrState='error';</script>");}catch(RuntimeException ignored){}
  }
 }
}
