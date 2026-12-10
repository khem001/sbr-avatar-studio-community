package com.sbr.avatar;
import android.app.Presentation;
import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.Base64;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Local visible preview or bounded private Connect capture; no screen mirroring, camera or microphone. */
final class HubPosePreview {
 private static final Handler MAIN=new Handler(Looper.getMainLooper());
 private final Context context;private final FrameLayout host;
 private WebView web;private CompletableFuture<byte[]> pending;
 private boolean attached,submitted;private long deadline;
 private String command;private BooleanSupplier permitted;
 HubPosePreview(Context context,FrameLayout host){this.context=context;this.host=host;}
 void attachLocal(){attached=true;}
 void detach(){attached=false;finish(null,new IOException("Connect page not visible"));}
 byte[] captureLocal(String html,String command,boolean physics,BooleanSupplier permitted)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  CompletableFuture<byte[]> result=new CompletableFuture<>();
  MAIN.post(()->{if(!attached||!permitted.getAsBoolean()){result.completeExceptionally(new IOException("Local preview closed"));return;}begin(html,command,physics,permitted,result);});
  try{long end=SystemClock.elapsedRealtime()+35000;while(permitted.getAsBoolean()&&SystemClock.elapsedRealtime()<end){try{return result.get(250,TimeUnit.MILLISECONDS);}catch(TimeoutException ignored){}}throw new IOException("Preview cancelled or timed out");}
  finally{result.cancel(false);MAIN.post(()->{if(pending==result)finish(null,new IOException("Preview cancelled"));});}
 }
 /** Remote rendering is owned by the active Connect service, not an Activity. */
 static byte[] capture(Context context,String html,String command,boolean physics,BooleanSupplier permitted)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Worker required");
  CompletableFuture<byte[]> result=new CompletableFuture<>();
  PrivateCapture job=new PrivateCapture(context.getApplicationContext(),result);
  MAIN.post(()->job.start(html,command,physics,permitted));
  try{
   long deadline=SystemClock.elapsedRealtime()+35_000;
   while(permitted.getAsBoolean()&&SystemClock.elapsedRealtime()<deadline){
    try{return result.get(250,TimeUnit.MILLISECONDS);}catch(TimeoutException ignored){}
   }
   throw new IOException("Preview cancelled or timed out");
  }finally{
   result.cancel(false);
   MAIN.post(job::close);
  }
 }
 /** Main-thread only. One fixed-size, private own-content surface per capture. */
 private static final class PrivateCapture{
  private final Context context;private final CompletableFuture<byte[]> result;
  private ImageReader reader;private VirtualDisplay display;private Presentation presentation;private HubPosePreview renderer;
  private boolean closed;
  PrivateCapture(Context context,CompletableFuture<byte[]> result){this.context=context;this.result=result;}
  void start(String html,String command,boolean physics,BooleanSupplier permit){
   if(closed||result.isDone()||!permit.getAsBoolean()){result.completeExceptionally(new IOException("Preview permission"));close();return;}
   try{
    PowerManager pm=context.getSystemService(PowerManager.class);
    if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE)throw new IOException("Thermal guard");
    // The Surface consumes our own presentation only. Never read/copy its pixels.
    reader=ImageReader.newInstance(560,710,PixelFormat.RGBA_8888,2);
    reader.setOnImageAvailableListener(source->{if(closed||source!=reader)return;try(Image image=source.acquireLatestImage()){}catch(RuntimeException ignored){}},MAIN);
    DisplayManager manager=context.getSystemService(DisplayManager.class);
    if(manager==null)throw new IOException("Private preview display unavailable");
    display=manager.createVirtualDisplay("SBR Preview",560,710,160,reader.getSurface(),
     DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY|DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,
     new VirtualDisplay.Callback(){@Override public void onStopped(){if(!closed)fail("Private preview display stopped");}},MAIN);
    if(display==null||display.getDisplay()==null)throw new IOException("Private preview display unavailable");
    Display target=display.getDisplay();
    if((target.getFlags()&Display.FLAG_PRIVATE)==0||target.getDisplayId()==Display.DEFAULT_DISPLAY)throw new IOException("Private preview display unavailable");
    presentation=new Presentation(context,target);
    Window window=presentation.getWindow();
    if(window==null)throw new IOException("Private preview display unavailable");
    window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    FrameLayout host=new FrameLayout(presentation.getContext());
    presentation.setContentView(host,new ViewGroup.LayoutParams(-1,-1));
    presentation.setOnDismissListener(dialog->{if(!closed)fail("Private preview display stopped");});
    presentation.show();
    window.setLayout(-1,-1);
    if(!permit.getAsBoolean()||result.isDone()){fail("Preview permission");return;}
    renderer=new HubPosePreview(presentation.getContext(),host);renderer.attachLocal();
    renderer.begin(html,command,physics,permit,result);
   }catch(IOException e){result.completeExceptionally(e);close();}
   catch(RuntimeException|OutOfMemoryError e){fail("Private preview initialization failed");}
  }
  void fail(String code){result.completeExceptionally(new IOException(code));close();}
  void close(){
   if(closed)return;closed=true;
   if(renderer!=null){try{renderer.detach();}catch(RuntimeException ignored){}renderer=null;}
   if(presentation!=null){try{presentation.setOnDismissListener(null);presentation.dismiss();}catch(RuntimeException ignored){}presentation=null;}
   if(display!=null){try{display.release();}catch(RuntimeException ignored){}display=null;}
   if(reader!=null){try{reader.setOnImageAvailableListener(null,null);reader.close();}catch(RuntimeException ignored){}reader=null;}
  }
 }
 private void begin(String html,String cmd,boolean physics,BooleanSupplier permit,CompletableFuture<byte[]> result){
  if(!attached||pending!=null||result.isDone()){result.completeExceptionally(new IOException("Preview unavailable"));return;}
  pending=result;command=cmd;permitted=permit;submitted=false;deadline=SystemClock.elapsedRealtime()+30_000;
  try{
   PowerManager pm=context.getSystemService(PowerManager.class);
   if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE)throw new IOException("Thermal guard");
   host.setVisibility(View.VISIBLE);web=RendererHost.create(context);
   web.setWebViewClient(new WebViewClient(){@Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(v==web)finish(null,new IOException("Renderer stopped"));return true;}});
   host.addView(web,new FrameLayout.LayoutParams(-1,-1));
   RendererHost.load(web,"https://sbr.invalid/connect-preview?fps=30&dpr=1&frame=full&physics="+(physics?1:0),html);
   MAIN.postDelayed(poll,250);
  }catch(Exception|OutOfMemoryError e){finish(null,new IOException("Preview initialization failed"));}
 }
 private final Runnable poll=new Runnable(){public void run(){
  if(pending==null||web==null)return;
  if(!attached||pending.isDone()||!permitted.getAsBoolean()||SystemClock.elapsedRealtime()>deadline){finish(null,new IOException("Preview cancelled or timed out"));return;}
  PowerManager pm=context.getSystemService(PowerManager.class);if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE){finish(null,new IOException("Thermal guard"));return;}
  WebView target=web;
  if(!submitted){
   target.evaluateJavascript(RendererGate.READY_PROBE,value->{if(target!=web)return;int code=RendererGate.parse(value);if(code==-2||code==-3){finish(null,new IOException("Renderer failed"));return;}if(code>0){submitted=true;target.evaluateJavascript(command,ack->{if(target!=web)return;if(!"true".equals(ack)){finish(null,new IOException("Pose rejected"));return;}MAIN.postDelayed(this,200);});}else MAIN.postDelayed(this,250);});
  }else{
   target.evaluateJavascript("window.sbrCaptureResult||null",value->{if(target!=web)return;
    if(value==null||"null".equals(value)){MAIN.postDelayed(this,200);return;}
    try{Object decoded=new JSONTokener(value).nextValue();if(!(decoded instanceof String))throw new IOException("Invalid snapshot");String png=(String)decoded;
     if(!png.startsWith(PngLayer.PREFIX)||png.length()>PngLayer.PREFIX.length()+((PngLayer.MAX_BYTES+2)/3)*4)throw new IOException("Snapshot bounds");
     byte[] bytes=Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length()));PngLayer.inspect(bytes);finish(bytes,null);
    }catch(Exception|OutOfMemoryError e){finish(null,new IOException("Snapshot failed"));}
   });
  }
 }};
 private void finish(byte[] png,Exception error){
  MAIN.removeCallbacks(poll);WebView old=web;web=null;CompletableFuture<byte[]> result=pending;pending=null;command=null;permitted=null;
  RendererHost.release(old);
  host.setVisibility(View.GONE);
  if(result!=null){if(error==null&&png!=null)result.complete(png);else result.completeExceptionally(error==null?new IOException("Preview stopped"):error);}
 }
}
