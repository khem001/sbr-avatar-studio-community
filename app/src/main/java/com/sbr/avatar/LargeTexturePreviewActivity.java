package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicit offline read-only V2 preview. Never changes active avatar or draft. */
public final class LargeTexturePreviewActivity extends Activity {
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final Handler main=new Handler(Looper.getMainLooper());
 private final AtomicBoolean active=new AtomicBoolean();
 private volatile boolean closed;
 private boolean busy;private long epoch,started;
 private TextView status;private Button choose;private FrameLayout canvas;private WebView web;private RendererTexturePage page;
 @Override public void onCreate(Bundle state){
  super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
  root.setPadding(12,12,12,12);TextView title=new TextView(this);title.setText("Texture V2 · Preview ทดลอง");title.setTextSize(20);root.addView(title);
  status=new TextView(this);status.setText("เปิด ZIP ในเครื่อง · อ่านอย่างเดียว · ไม่เปลี่ยนโมเดลที่ใช้งาน");root.addView(status);
  LinearLayout bar=new LinearLayout(this);choose=new Button(this);choose.setText("เลือกแพ็ก V2");choose.setOnClickListener(v->pick());bar.addView(choose,new LinearLayout.LayoutParams(0,-2,1));
  Button stop=new Button(this);stop.setText("ปิด Preview");stop.setOnClickListener(v->{reset();status.setText("ปิด Preview แล้ว");});bar.addView(stop,new LinearLayout.LayoutParams(0,-2,1));root.addView(bar);
  canvas=new FrameLayout(this);root.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
 }
 private void pick(){if(busy||closed)return;reset();try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),91);}catch(Exception e){status.setText("เปิดตัวเลือกไฟล์ไม่ได้");}}
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==91&&result==RESULT_OK&&data!=null&&data.getData()!=null)load(data.getData());}
 private boolean allowed(long pixels){
  ActivityManager m=getSystemService(ActivityManager.class);PowerManager p=getSystemService(PowerManager.class);if(m==null||p==null)return false;
  ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();m.getMemoryInfo(info);return CreatorMemoryBudget.permitLarge(info.availMem,info.threshold,info.lowMemory,p.getCurrentThermalStatus(),pixels);
 }
 private void load(Uri uri){
  reset();if(closed)return;busy=true;choose.setEnabled(false);status.setText("ตรวจ ZIP และ Texture ทีละภาพ");final long ticket=epoch;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;
  worker.execute(()->{File temp=null;RendererTexturePage candidate=null;String html=null,err=null;
   try{
    if(!allowed(1)||getCacheDir().getUsableSpace()<RendererTextureSource.RESERVE+LargeTextureBudget.MAX_ARCHIVE+LargeTextureBudget.MAX_UNIQUE_BYTES)throw new IOException("ทรัพยากรไม่พอ");
    temp=File.createTempFile("sbr-v2-preview-",".zip",getCacheDir());long bytes=0;
    try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){
     if(in==null)throw new IOException("เปิดไฟล์ไม่ได้");byte[] buffer=new byte[65536];int n;
     while((n=in.read(buffer))!=-1){if(cancel.get()||closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(n<=0||n>LargeTextureBudget.MAX_ARCHIVE-bytes)throw new IOException("ขนาด ZIP เกินกำหนด");out.write(buffer,0,n);bytes+=n;}
    }
    candidate=RendererTexturePage.large(temp,getCacheDir(),()->cancel.get()||closed);
    if(cancel.get()||closed||!allowed(candidate.pixels))throw new IOException("หน่วยความจำหรือความร้อนไม่พร้อม");
    html=ModelLibrary.splitDraftMonitorHtml(this,candidate);
   }catch(Exception|OutOfMemoryError e){err="เปิด Preview ไม่ได้ · ตรวจรูปแบบ ZIP พื้นที่ RAM หรือความร้อน";}
   finally{if(temp!=null)temp.delete();}
   final RendererTexturePage ready=candidate;final String content=html,error=err;
   main.post(()->{if(closed||ticket!=epoch||cancel.get()||error!=null){if(ready!=null)ready.close();if(ticket==epoch&&!closed){busy=false;choose.setEnabled(true);status.setText(error==null?"ยกเลิก":error);}return;}busy=false;choose.setEnabled(true);page=ready;show(content);});
  });
 }
 private AtomicBoolean jobCancel;
 private void show(String html){
  if(page==null||!allowed(page.pixels)){reset();status.setText("พัก Preview · RAM หรือความร้อน");return;}
  final RendererTexturePage bound=page;active.set(true);try{
   web=RendererHost.create(this);web.setWebViewClient(new WebViewClient(){
    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
    @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
     RendererTextureSource.Body body=bound.source.open(r.getMethod(),r.getUrl().toString(),r.isForMainFrame(),active::get);
     if(body==null)return RendererResourceGuard.intercept(r);
     Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-store");headers.put("Content-Length",Integer.toString(body.length));headers.put("X-Content-Type-Options","nosniff");
     return new WebResourceResponse("image/png",null,200,"OK",headers,body.stream);
    }
    @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){if(v==web)fail();return true;}
   });
   canvas.addView(web,new FrameLayout.LayoutParams(-1,-1));started=SystemClock.elapsedRealtime();status.setText("กำลังโหลด Texture · "+bound.pixels+" พิกเซล");
   RendererHost.load(web,"https://sbr.invalid/creator-pack-preview?splitTextures=1&fps=15&dpr=1&physics=0&atlas=0",html);main.postDelayed(probe,300);
  }catch(Exception|OutOfMemoryError e){fail();}
 }
 private final Runnable probe=new Runnable(){public void run(){
  WebView target=web;if(target==null||page==null||closed)return;if(!allowed(page.pixels)){reset();status.setText("หยุด Preview · RAM หรือความร้อน");return;}
  target.evaluateJavascript(RendererGate.READY_PROBE,value->{if(target!=web)return;int code=RendererGate.parse(value);if(RendererGate.ready(code)){status.setText("Preview พร้อม · "+page.pixels+" พิกเซล · อ่านอย่างเดียว");main.postDelayed(this,5000);}else if(code==-2||code==-3||RendererGate.expired(started,SystemClock.elapsedRealtime()))fail();else main.postDelayed(this,300);});
 }};
 private void fail(){reset();status.setText("Renderer ไม่พร้อม · GPU หรือ WebView อาจไม่รองรับแพ็กนี้");}
 private void reset(){epoch++;if(jobCancel!=null){jobCancel.set(true);jobCancel=null;}active.set(false);busy=false;if(choose!=null)choose.setEnabled(true);main.removeCallbacks(probe);WebView old=web;web=null;RendererHost.release(old);if(page!=null){page.close();page=null;}}
 @Override protected void onStop(){reset();if(status!=null)status.setText("Preview ปิดเมื่อออกจากหน้าจอ · เลือกไฟล์ใหม่เพื่อเปิด");super.onStop();}
 @Override protected void onDestroy(){closed=true;reset();worker.shutdownNow();super.onDestroy();}
}
