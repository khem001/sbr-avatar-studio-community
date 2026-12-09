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
import org.json.*;

/** Offline V2 layer property editor; saves new portable copies only. */
public final class LargeTexturePreviewActivity extends Activity {
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final Handler main=new Handler(Looper.getMainLooper());
 private AtomicBoolean renderAccess;
 private File staged;private Uri sourceUri;private String editedModel,editedHtml;private boolean dirty,savePicker;
 private Button edit,save,undo,preview;private String previousModel;
 private volatile boolean closed;
 private boolean busy;private long epoch,started;
 private TextView status;private Button choose;private FrameLayout canvas;private WebView web;private RendererTexturePage page;
 @Override public void onCreate(Bundle state){
  super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
  root.setPadding(12,12,12,12);TextView title=new TextView(this);title.setText("Texture V2 · Editor ทดลอง");title.setTextSize(20);root.addView(title);
  status=new TextView(this);status.setText("เปิด ZIP ในเครื่อง · แก้คุณสมบัติเลเยอร์ · บันทึกเป็นสำเนา");root.addView(status);
  LinearLayout bar=new LinearLayout(this);choose=new Button(this);choose.setText("เลือกแพ็ก V2");choose.setOnClickListener(v->pick());bar.addView(choose,new LinearLayout.LayoutParams(0,-2,1));
  Button stop=new Button(this);stop.setText("ปิดงาน");stop.setOnClickListener(v->discard(()->{reset();status.setText("ปิดงานแล้ว");}));bar.addView(stop,new LinearLayout.LayoutParams(0,-2,1));preview=new Button(this);preview.setText("เปิด Preview");preview.setOnClickListener(v->{if(page!=null&&!busy)show(editedHtml);});bar.addView(preview,new LinearLayout.LayoutParams(0,-2,1));root.addView(bar);
  LinearLayout actions=new LinearLayout(this);
  edit=new Button(this);edit.setText("แก้เลเยอร์");edit.setOnClickListener(v->editLayer());actions.addView(edit,new LinearLayout.LayoutParams(0,-2,1));
  undo=new Button(this);undo.setText("ย้อน 1 ครั้ง");undo.setOnClickListener(v->{if(previousModel!=null)applyEdit(previousModel,false);});actions.addView(undo,new LinearLayout.LayoutParams(0,-2,1));
  save=new Button(this);save.setText("บันทึกสำเนา");save.setOnClickListener(v->pickSave());actions.addView(save,new LinearLayout.LayoutParams(0,-2,1));root.addView(actions);refreshActions();
  canvas=new FrameLayout(this);root.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
 }
 private void pick(){if(busy||closed)return;discard(this::pickConfirmed);}
 private void pickConfirmed(){reset();try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),91);}catch(Exception e){status.setText("เปิดตัวเลือกไฟล์ไม่ได้");}}
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==91&&result==RESULT_OK&&data!=null&&data.getData()!=null)load(data.getData());else if(request==92){savePicker=false;if(result==RESULT_OK&&data!=null&&data.getData()!=null)writeCopy(data.getData());else if(page!=null){refreshActions();show(editedHtml);}}}
 private boolean allowed(long pixels){
  ActivityManager m=getSystemService(ActivityManager.class);PowerManager p=getSystemService(PowerManager.class);if(m==null||p==null)return false;
  ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();m.getMemoryInfo(info);return CreatorMemoryBudget.permitLarge(info.availMem,info.threshold,info.lowMemory,p.getCurrentThermalStatus(),pixels);
 }
 private void load(Uri uri){
  reset();if(closed)return;busy=true;refreshActions();status.setText("ตรวจ ZIP และ Texture ทีละภาพ");final long ticket=epoch;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;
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
   final File pack=temp;final RendererTexturePage ready=candidate;final String content=html,error=err;
   main.post(()->{if(closed||ticket!=epoch||cancel.get()||error!=null){if(ready!=null)ready.close();if(pack!=null)pack.delete();if(ticket==epoch&&!closed){busy=false;refreshActions();status.setText(error==null?"ยกเลิก":error);}return;}busy=false;jobCancel=null;page=ready;staged=pack;sourceUri=uri;editedModel=ready.model;editedHtml=content;dirty=false;refreshActions();show(content);});
  });
 }
 private AtomicBoolean jobCancel;
 private void show(String html){
  stopRenderer();if(page==null||!allowed(page.pixels)){stopRenderer();status.setText("พัก Preview · RAM หรือความร้อน");return;}
  final RendererTexturePage bound=page;final AtomicBoolean access=new AtomicBoolean(true);renderAccess=access;try{
   web=RendererHost.create(this);web.setWebViewClient(new WebViewClient(){
    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
    @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
     RendererTextureSource.Body body=bound.source.open(r.getMethod(),r.getUrl().toString(),r.isForMainFrame(),access::get);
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
  WebView target=web;if(target==null||page==null||closed)return;if(!allowed(page.pixels)){stopRenderer();status.setText("หยุด Preview · RAM หรือความร้อน · ยังบันทึกสำเนาได้");return;}
  target.evaluateJavascript(RendererGate.READY_PROBE,value->{if(target!=web)return;int code=RendererGate.parse(value);if(RendererGate.ready(code)){status.setText("Preview พร้อม · "+page.pixels+" พิกเซล"+(dirty?" · มีการแก้ไขยังไม่บันทึก":" · สำเนาในเครื่อง"));main.postDelayed(this,5000);}else if(code==-2||code==-3||RendererGate.expired(started,SystemClock.elapsedRealtime()))fail();else main.postDelayed(this,300);});
 }};
 private void refreshActions(){
  if(choose!=null)choose.setEnabled(!busy&&!savePicker);if(preview!=null)preview.setEnabled(page!=null&&!busy&&!savePicker);
  if(edit!=null){edit.setEnabled(page!=null&&!busy&&!savePicker);save.setEnabled(page!=null&&!busy&&!savePicker);undo.setEnabled(page!=null&&!busy&&!savePicker&&previousModel!=null);}
 }
 private void discard(Runnable action){if(!dirty){action.run();return;}new AlertDialog.Builder(this).setTitle("ยังไม่ได้บันทึกสำเนา").setMessage("ทิ้งการแก้ไขในเซสชันนี้? ต้นฉบับไม่เปลี่ยน").setNegativeButton("กลับ",null).setPositiveButton("ทิ้งการแก้ไข",(d,w)->action.run()).show();}
 private boolean locked(String id)throws Exception{
  JSONObject org=new JSONObject(page.original.meta).optJSONObject("organization");JSONArray item=org==null?null:org.optJSONArray(id);return item!=null&&item.optBoolean(3);
 }
 private void editLayer(){
  if(page==null||busy)return;
  try{JSONArray rows=new JSONObject(editedModel).getJSONArray("layers");String[] labels=new String[rows.length()];for(int i=0;i<labels.length;i++){JSONObject row=rows.getJSONObject(i);labels[i]=row.getString("id")+" · "+row.getString("kind")+(locked(row.getString("id"))?" · ล็อก":"");}
   new AlertDialog.Builder(this).setTitle("เลือกเลเยอร์").setItems(labels,(d,i)->editProperties(i)).setNegativeButton("ปิด",null).show();
  }catch(Exception e){status.setText("อ่านเลเยอร์ไม่ได้");}
 }
 private EditText field(LinearLayout root,String title,double value){
  TextView t=new TextView(this);t.setText(title);root.addView(t);EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(8194|4096);e.setText(Double.toString(value));e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(20)});root.addView(e);return e;
 }
 private static double number(EditText e)throws IOException{double v=Double.parseDouble(e.getText().toString().trim());if(!Double.isFinite(v))throw new IOException("Invalid number");return v;}
 private void editProperties(int index){
  if(page==null||busy)return;
  try{
   JSONObject draft=new JSONObject(editedModel),row=draft.getJSONArray("layers").getJSONObject(index);if(locked(row.getString("id"))){status.setText("เลเยอร์นี้ล็อกอยู่");return;}
   LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(20,8,20,8);ScrollView scroll=new ScrollView(this);scroll.addView(form);
   EditText x=field(form,"X",row.getDouble("x")),y=field(form,"Y",row.getDouble("y")),w=field(form,"Width",row.getDouble("w")),h=field(form,"Height",row.getDouble("h")),opacity=field(form,"Opacity 0–1",row.optDouble("opacity",1));
   JSONObject physics=row.optJSONObject("physics");boolean editablePhysics=physics!=null&&!physics.has("group");
   EditText weight=editablePhysics?field(form,"Physics weight 0–2",physics.getDouble("weight")):null,stiffness=editablePhysics?field(form,"Stiffness 20–180",physics.getDouble("stiffness")):null,damping=editablePhysics?field(form,"Damping 4–25",physics.getDouble("damping")):null;
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("แก้ "+row.getString("id")).setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้",null).create();
   dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{try{
    row.put("x",number(x)).put("y",number(y)).put("w",number(w)).put("h",number(h)).put("opacity",number(opacity));
    if(editablePhysics)physics.put("weight",number(weight)).put("stiffness",number(stiffness)).put("damping",number(damping));
    if(applyEdit(draft.toString(),true))dialog.dismiss();else opacity.setError("ตรวจค่าตำแหน่ง ขนาด หรือ Physics");
   }catch(Exception e){opacity.setError("ค่าตัวเลขไม่ถูกต้อง");}}));dialog.show();
  }catch(Exception e){status.setText("เปิดคุณสมบัติไม่ได้");}
 }
 private boolean applyEdit(String geometry,boolean remember){
  if(page==null||busy)return false;
  try{
   String validated=page.renderEdited(geometry),html=ModelLibrary.splitDraftMonitorHtml(this,validated);
   previousModel=remember?editedModel:null;editedModel=validated;editedHtml=html;dirty=true;
   stopRenderer();refreshActions();show(html);return true;
  }catch(Exception|OutOfMemoryError e){status.setText("แก้ไขไม่ผ่าน · คงงานเดิม");return false;}
 }
 private void pickSave(){
  if(page==null||busy||savePicker)return;
  new AlertDialog.Builder(this).setTitle("บันทึก ZIP V2 สำเนาใหม่").setMessage("PNG ต้นฉบับไม่เปลี่ยน · ไม่เผยแพร่โมเดล · ไฟล์ไม่เข้ารหัส · เลือกชื่อใหม่").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกตำแหน่ง",(d,w)->{
   savePicker=true;stopRenderer();refreshActions();try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"SBR-V2-edited-"+System.currentTimeMillis()+".zip"),92);}catch(Exception e){savePicker=false;refreshActions();status.setText("เปิดตัวเลือกไฟล์ไม่ได้");}
  }).show();
 }
 private void writeCopy(Uri dest){
  if(page==null||staged==null||busy||dest.equals(sourceUri)){refreshActions();status.setText("เลือกไฟล์สำเนาใหม่");return;}
  busy=true;refreshActions();final File input=staged;final String geometry=editedModel;final long ticket=epoch;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;status.setText("ตรวจและบันทึก ZIP สำเนา");
  worker.execute(()->{File tmp=null;boolean ok=false;
   try{
    if(getCacheDir().getUsableSpace()<RendererTextureSource.RESERVE+LargeTextureBudget.MAX_ARCHIVE)throw new IOException("พื้นที่ไม่พอ");
    // create a fresh output name; rewrite itself refuses existing destinations.
    tmp=new File(getCacheDir(),"sbr-v2-save-"+UUID.randomUUID()+".zip");
    LargeRigTexturePack.rewrite(input,tmp,geometry,()->cancel.get()||closed);
    try(InputStream in=new FileInputStream(tmp);OutputStream out=getContentResolver().openOutputStream(dest,"wt")){
     if(out==null)throw new IOException("Open output failed");byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1){if(cancel.get()||closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException();out.write(buf,0,n);}
    }
    ok=true;
   }catch(Exception|OutOfMemoryError e){}finally{if(tmp!=null)tmp.delete();}
   final boolean saved=ok;main.post(()->{if(closed||ticket!=epoch)return;busy=false;jobCancel=null;if(saved)dirty=false;refreshActions();status.setText(saved?"บันทึกสำเนาแล้ว · ตรวจแพ็กชั่วคราวผ่าน":"บันทึกไม่สำเร็จ · ไฟล์ปลายทางอาจไม่สมบูรณ์ · ต้นฉบับไม่เปลี่ยน");});
  });
 }
 private void fail(){stopRenderer();status.setText("Renderer ไม่พร้อม · ยังแก้คุณสมบัติหรือบันทึกสำเนาได้");}
 private void stopRenderer(){if(renderAccess!=null){renderAccess.set(false);renderAccess=null;}main.removeCallbacks(probe);WebView old=web;web=null;RendererHost.release(old);}
 private void reset(){epoch++;if(jobCancel!=null){jobCancel.set(true);jobCancel=null;}busy=false;savePicker=false;stopRenderer();if(page!=null){page.close();page=null;}if(staged!=null){staged.delete();staged=null;}sourceUri=null;editedModel=editedHtml=previousModel=null;dirty=false;refreshActions();}
 @Override public void onBackPressed(){discard(()->{reset();finish();});}
 @Override protected void onStop(){stopRenderer();if(!savePicker){if(busy&&jobCancel!=null)jobCancel.set(true);if(status!=null)status.setText(dirty?"Preview หยุด · การแก้ไขอยู่ในเซสชัน":"Preview หยุด · เลือกงานใหม่หรือแก้ต่อ");}super.onStop();}
 @Override protected void onDestroy(){closed=true;reset();worker.shutdownNow();super.onDestroy();}
}
