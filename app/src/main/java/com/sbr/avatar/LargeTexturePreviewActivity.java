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
 private LargeWorkspace workspace;private String projectId;private long baseRevision,openedRevision;
 private Button fileMenu,commitRevision,preview,undo,layerPicker,addTexture,properties,meshTools,rigTools,textureTools;
 private boolean autoRecovery,recoverySaved,autoSaving;
 private ListView layerList;private TextView layerDetail,layerCount;private String selectedLayerId,listedGeometry;private boolean wide;
 private final Runnable recoveryTask=()->autoCheckpoint();
 private String previousModel;private int pendingReplace=-1;
 private volatile boolean closed;private boolean visible;
 private boolean busy;private long epoch,started;
 private TextView status;private FrameLayout canvas;private WebView web;private RendererTexturePage page;
 @Override public void onCreate(Bundle state){
  super.onCreate(state);workspace=new LargeWorkspace(getFilesDir());autoRecovery=getPreferences(MODE_PRIVATE).getBoolean("autoRecovery",true);
  status=new TextView(this);status.setTextSize(12);status.setTextColor(StudioLayout.MUTED);status.setText("สร้างจาก PNG หรือเปิดโปรเจกต์ V2 · ไฟล์อยู่ในเครื่อง");status.setMaxLines(2);
  canvas=new FrameLayout(this);canvas.setBackground(StudioStyle.shape(this,0xffeeebf3,10,StudioLayout.LINE));buildWorkspace();
 }
 private int dp(int n){return StudioStyle.dp(this,n);}
 private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
 private TextView label(String value,int size,boolean bold){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(bold?StudioLayout.INK:StudioLayout.MUTED);if(bold)v.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);return v;}
 private Button tool(String value,boolean primary,Runnable action){
  Button b=new Button(this);b.setText(value);StudioStyle.button(b,primary);b.setTextSize(13);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(5),dp(4),dp(5),dp(4));b.setOnClickListener(v->action.run());return b;
 }
 private void rowTool(LinearLayout row,Button button){row.addView(button,new LinearLayout.LayoutParams(0,-2,1));}
 private void detach(View v){if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);}
 private void buildWorkspace(){
  android.content.res.Configuration config=getResources().getConfiguration();wide=StudioLayout.creatorSplit(config.screenWidthDp,config.screenHeightDp);
  detach(canvas);detach(status);listedGeometry=null;layerList=null;layerDetail=null;layerCount=null;properties=null;meshTools=null;rigTools=null;textureTools=null;addTexture=null;layerPicker=null;
  LinearLayout root=column();root.setBackgroundColor(StudioLayout.BG);root.setPadding(dp(8),dp(6),dp(8),dp(6));
  TextView title=label("Creator Studio · V2 (ทดลอง)",19,true);root.addView(title);
  LinearLayout bar=new LinearLayout(this);fileMenu=tool("ไฟล์",false,this::showFileMenu);commitRevision=tool("บันทึก",true,this::confirmRevision);undo=tool("ย้อน",false,()->{if(previousModel!=null)applyEdit(previousModel,false);});preview=tool("Preview",false,()->{if(page!=null&&!busy){if(web!=null){stopRenderer();status.setText("พัก Preview · งานยังอยู่ในเครื่อง");}else show(editedHtml);refreshActions();}});
  rowTool(bar,fileMenu);rowTool(bar,commitRevision);rowTool(bar,undo);rowTool(bar,preview);root.addView(bar);root.addView(status);
  if(wide){
   LinearLayout work=new LinearLayout(this);root.addView(work,new LinearLayout.LayoutParams(-1,0,1));
   LinearLayout left=column();left.setPadding(dp(4),dp(8),dp(4),dp(4));StudioStyle.panel(left);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(StudioLayout.layerWidth(config.screenWidthDp)),-1);lp.rightMargin=dp(6);work.addView(left,lp);
   layerCount=label("Layers",16,true);left.addView(layerCount);addTexture=tool("+ PNG",false,()->pickTexture(-1));left.addView(addTexture);
   layerList=new ListView(this);layerList.setChoiceMode(ListView.CHOICE_MODE_SINGLE);left.addView(layerList,new LinearLayout.LayoutParams(-1,0,1));layerList.setOnItemClickListener((parent,view,index,id)->selectLayer(index));
   work.addView(canvas,new LinearLayout.LayoutParams(0,-1,1));
   ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(dp(StudioLayout.creatorInspectorWidth(config.screenWidthDp)),-1);rp.leftMargin=dp(6);work.addView(scroll,rp);
   LinearLayout right=column();right.setPadding(dp(6),dp(8),dp(6),dp(6));StudioStyle.panel(right);scroll.addView(right);right.addView(label("Properties",16,true));layerDetail=label("",13,false);right.addView(layerDetail);
   properties=tool("ตำแหน่ง / Physics",false,()->withLayer(this::editProperties));meshTools=tool("Mesh",false,()->withLayer(this::showMeshTools));rigTools=tool("Rig / Keyform",false,()->withLayer(this::showRigTools));textureTools=tool("Texture / ลบ",false,()->withLayer(this::showTextureTools));
   for(Button b:new Button[]{properties,meshTools,rigTools,textureTools})right.addView(b);
  }else{
   root.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));LinearLayout bottom=new LinearLayout(this);layerPicker=tool("เลือกเลเยอร์",false,this::editLayer);addTexture=tool("+ PNG",false,()->pickTexture(-1));rowTool(bottom,layerPicker);rowTool(bottom,addTexture);root.addView(bottom);
  }
  setContentView(root);root.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(dp(8)+insets.getSystemWindowInsetLeft(),dp(6)+insets.getSystemWindowInsetTop(),dp(8)+insets.getSystemWindowInsetRight(),dp(6)+insets.getSystemWindowInsetBottom());return insets;});root.requestApplyInsets();refreshActions();
 }
 @Override public void onConfigurationChanged(android.content.res.Configuration c){super.onConfigurationChanged(c);if(wide!=StudioLayout.creatorSplit(c.screenWidthDp,c.screenHeightDp)||wide)buildWorkspace();}
 private void showFileMenu(){
  if(busy||savePicker||closed)return;
  PopupMenu menu=new PopupMenu(this,fileMenu);Menu m=menu.getMenu();
  m.add(0,1,0,"สร้างจาก PNG");m.add(0,2,1,"เปิด ZIP V2");m.add(0,3,2,"คลังโปรเจกต์ / Revision");
  if(page!=null){m.add(0,4,3,"ส่งออก ZIP");m.add(0,5,4,"เพิ่มเข้าคลังโมเดล");if(projectId!=null)m.add(0,6,5,"เก็บจุดกู้คืน");m.add(0,8,7,"ปิดงาน");}
  m.add(0,7,6,"กู้คืนอัตโนมัติ").setCheckable(true).setChecked(autoRecovery);
  menu.setOnMenuItemClickListener(item->{if(busy||savePicker||closed)return false;switch(item.getItemId()){
   case 1:discard(this::newProjectDialog);break;case 2:pick();break;case 3:discard(this::listProjects);break;
   case 4:pickSave();break;case 5:reviewPublish();break;case 6:confirmCheckpoint();break;
   case 7:autoRecovery=!autoRecovery;getPreferences(MODE_PRIVATE).edit().putBoolean("autoRecovery",autoRecovery).apply();scheduleRecovery();break;
   case 8:discard(()->{reset();status.setText("ปิดงานแล้ว");});break;default:return false;
  }return true;});menu.show();
 }
 private int selectedIndex(){
  if(page==null||editedModel==null)return -1;
  try{JSONArray rows=new JSONObject(editedModel).getJSONArray("layers");for(int i=0;i<rows.length();i++)if(rows.getJSONObject(i).getString("id").equals(selectedLayerId))return i;
   if(rows.length()>0){selectedLayerId=rows.getJSONObject(0).getString("id");return 0;}}
  catch(Exception ignored){}return -1;
 }
 private void selectLayer(int index){
  if(page==null||busy||savePicker)return;
  try{selectedLayerId=new JSONObject(editedModel).getJSONArray("layers").getJSONObject(index).getString("id");refreshActions();}catch(Exception e){status.setText("อ่านเลเยอร์ไม่ได้");}
 }
 private void withLayer(java.util.function.IntConsumer action){int index=selectedIndex();if(index>=0&&!busy&&!savePicker&&!closed)action.accept(index);}
 private void updateLayerPanel(){
  int index=selectedIndex();boolean enabled=page!=null&&!busy&&!savePicker,unlocked=false;
  try{
   JSONArray rows=page==null?new JSONArray():new JSONObject(editedModel).getJSONArray("layers");
   if(layerCount!=null)layerCount.setText("Layers · "+rows.length());
   if(layerList!=null&&(listedGeometry!=editedModel||layerList.getAdapter()==null)){String[] names=new String[rows.length()];for(int i=0;i<names.length;i++){JSONObject row=rows.getJSONObject(i);names[i]=row.getString("kind")+" · "+row.getString("id")+(locked(row.getString("id"))?" · ล็อก":"");}layerList.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_activated_1,names));listedGeometry=editedModel;}
   if(layerList!=null){layerList.setEnabled(enabled);if(index>=0)layerList.setItemChecked(index,true);}
   if(index>=0){JSONObject row=rows.getJSONObject(index);boolean lock=locked(row.getString("id"));unlocked=!lock;if(layerDetail!=null)layerDetail.setText(row.getString("kind")+"\n"+row.getString("id")+"\n"+row.getInt("texture_width")+" × "+row.getInt("texture_height")+(lock?"\nล็อกอยู่":""));}
   else if(layerDetail!=null)layerDetail.setText("เปิดหรือสร้างโปรเจกต์จากเมนูไฟล์");
  }catch(Exception ignored){if(layerDetail!=null)layerDetail.setText("อ่านข้อมูลเลเยอร์ไม่ได้");}
  for(Button b:new Button[]{properties,meshTools,rigTools,textureTools})if(b!=null)b.setEnabled(enabled&&unlocked);
 }
 private void showMeshTools(int index){layerMenu(index,"Mesh",new String[]{"ลาก UV บน Canvas","แปลง Indexed Mesh","เพิ่มจุดกลางสามเหลี่ยม","ลบจุดภายใน","แก้ UV ด้วยตัวเลข","ตรวจสามเหลี่ยมพับ"},new int[]{9,1,2,3,4,6});}
 private void showRigTools(int index){layerMenu(index,"Rig / Keyform",new String[]{"ลาก Keyform บน Canvas","แก้ Offset ด้วยตัวเลข"},new int[]{10,5});}
 private void showTextureTools(int index){layerMenu(index,"Texture",new String[]{"เปลี่ยน PNG","ลบเลเยอร์จากสำเนา"},new int[]{7,8});}
 private void layerMenu(int index,String title,String[] labels,int[] commands){
  if(page==null||busy||savePicker)return;
  try{JSONObject row=new JSONObject(editedModel).getJSONArray("layers").getJSONObject(index);if(locked(row.getString("id"))){status.setText("เลเยอร์นี้ล็อกอยู่");return;}
   new AlertDialog.Builder(this).setTitle(title).setItems(labels,(d,i)->runLayerTool(index,commands[i])).setNegativeButton("ปิด",null).show();
  }catch(Exception e){status.setText("เปิดเครื่องมือไม่ได้");}
 }
 private void runLayerTool(int index,int k){
  if(k==0)editProperties(index);else if(k==5)chooseAxis(index);else if(k==6)inspectMesh(index);else if(k==7)pickTexture(index);else if(k==8)confirmDelete(index);else if(k==9)openGraphical(index,null,0);else if(k==10)graphicalAxis(index);else if(k==1)meshCommand(index,k,0,0,0);else meshFields(index,k);
 }
 private void pick(){if(busy||closed)return;discard(this::pickConfirmed);}
 private void pickConfirmed(){savePicker=true;stopRenderer();refreshActions();try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),91);}catch(Exception e){savePicker=false;refreshActions();status.setText("เปิดตัวเลือกไฟล์ไม่ได้");}}
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==91){savePicker=false;refreshActions();if(result==RESULT_OK&&data!=null&&data.getData()!=null)load(data.getData());else if(page!=null)show(editedHtml);}else if(request==94){savePicker=false;String name=pendingName;pendingName=null;refreshActions();if(result==RESULT_OK&&data!=null&&data.getData()!=null)createProject(data.getData(),name);else if(page!=null)show(editedHtml);}else if(request==93){savePicker=false;int index=pendingReplace;pendingReplace=-1;refreshActions();if(result==RESULT_OK&&data!=null&&data.getData()!=null)structure(index<0?"add":"replace",index,data.getData());else if(page!=null)show(editedHtml);}else if(request==92){savePicker=false;if(result==RESULT_OK&&data!=null&&data.getData()!=null)writeCopy(data.getData());else if(page!=null){refreshActions();show(editedHtml);}}}
  private String pendingName;
 private void newProjectDialog(){
  if(busy||closed)return;
  EditText title=new EditText(this);title.setSingleLine(true);title.setText("New Avatar");title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
  AlertDialog d=new AlertDialog.Builder(this).setTitle("สร้างโปรเจกต์ V2 จาก PNG").setView(title).setNegativeButton("ยกเลิก",null).setPositiveButton("เลือก PNG",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{
   String name=title.getText().toString().trim();if(name.isEmpty()){title.setError("ระบุชื่อ");return;}pendingName=name;d.dismiss();savePicker=true;stopRenderer();refreshActions();
   try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png"),94);}catch(Exception e){savePicker=false;pendingName=null;refreshActions();}
  }));d.show();
 }
 private void createProject(Uri uri,String name){
  if(closed||busy||name==null)return;
  busy=true;stopRenderer();refreshActions();long ticket=epoch;AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;status.setText("สร้างแพ็ก V2 จาก PNG");
  worker.execute(()->{File file=null;RendererTexturePage candidate=null;CreatorProjectStore.Revision created=null;String html=null;boolean ok=false;
   try{
    if(!allowed(1)||getCacheDir().getUsableSpace()<RendererTextureSource.RESERVE+LargeTextureBudget.MAX_ARCHIVE+LargeTextureBudget.MAX_UNIQUE_BYTES)throw new IOException("Resource budget");
    byte[] bytes=readCreatorPng(uri,cancel);file=new File(getCacheDir(),"sbr-v2-create-"+UUID.randomUUID()+".zip");
    LargeRigTexturePack.create(file,name,bytes,()->closed||cancel.get());candidate=RendererTexturePage.large(file,getCacheDir(),()->closed||cancel.get());
    if(!allowed(candidate.pixels))throw new IOException("Resource budget");html=ModelLibrary.splitDraftMonitorHtml(this,candidate);created=workspace.save(null,0,file,candidate.model,()->closed||cancel.get());ok=true;
   }catch(Exception|OutOfMemoryError ignored){}
   final File pack=file;final RendererTexturePage ready=candidate;final CreatorProjectStore.Revision revision=created;final String content=html;final boolean success=ok;
   main.post(()->{
    if(closed||ticket!=epoch||cancel.get()||!success){if(ready!=null)ready.close();if(pack!=null)pack.delete();if(!closed&&ticket==epoch){busy=false;jobCancel=null;refreshActions();status.setText("สร้างไม่ได้ · ตรวจ PNG หรือทรัพยากร · งานเดิมยังอยู่");}return;}
    reset();page=ready;staged=pack;projectId=revision.id;baseRevision=openedRevision=revision.number;editedModel=ready.model;editedHtml=content;dirty=false;refreshActions();show(content);
   });
  });
 }
 private boolean allowed(long pixels){
  ActivityManager m=getSystemService(ActivityManager.class);PowerManager p=getSystemService(PowerManager.class);if(m==null||p==null)return false;
  ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();m.getMemoryInfo(info);return CreatorMemoryBudget.permitLarge(info.availMem,info.threshold,info.lowMemory,p.getCurrentThermalStatus(),pixels);
 }
 private void load(Uri uri){load(uri,null,0,0);}
 private void load(Uri uri,String id,long expected,long revision){
  if(closed||busy)return;stopRenderer();busy=true;refreshActions();status.setText("ตรวจ ZIP และ Texture ทีละภาพ");final long ticket=epoch;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;
  worker.execute(()->{File temp=null;RendererTexturePage candidate=null;String html=null,err=null;
   try{
    if(!allowed(1)||getCacheDir().getUsableSpace()<RendererTextureSource.RESERVE+LargeTextureBudget.MAX_ARCHIVE+LargeTextureBudget.MAX_UNIQUE_BYTES)throw new IOException("ทรัพยากรไม่พอ");
    temp=File.createTempFile("sbr-v2-preview-",".zip",getCacheDir());long bytes=0;
    if(id!=null)workspace.copyRevision(id,expected,revision,temp,()->cancel.get()||closed);
    else try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){
     if(in==null)throw new IOException("เปิดไฟล์ไม่ได้");byte[] buffer=new byte[65536];int n;
     while((n=in.read(buffer))!=-1){if(cancel.get()||closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(n<=0||n>LargeTextureBudget.MAX_ARCHIVE-bytes)throw new IOException("ขนาด ZIP เกินกำหนด");out.write(buffer,0,n);bytes+=n;}
    }
    candidate=RendererTexturePage.large(temp,getCacheDir(),()->cancel.get()||closed);
    if(cancel.get()||closed||!allowed(candidate.pixels))throw new IOException("หน่วยความจำหรือความร้อนไม่พร้อม");
    html=ModelLibrary.splitDraftMonitorHtml(this,candidate);
   }catch(Exception|OutOfMemoryError e){err="เปิด Preview ไม่ได้ · ตรวจรูปแบบ ZIP พื้นที่ RAM หรือความร้อน";}
   final File pack=temp;final RendererTexturePage ready=candidate;final String content=html,error=err;
   main.post(()->{if(closed||ticket!=epoch||cancel.get()||error!=null){if(ready!=null)ready.close();if(pack!=null)pack.delete();if(ticket==epoch&&!closed){busy=false;jobCancel=null;refreshActions();status.setText(error==null?"ยกเลิก":error);scheduleRecovery();}return;}reset();page=ready;staged=pack;sourceUri=uri;projectId=id;baseRevision=expected;openedRevision=revision==0?expected:revision;editedModel=ready.model;editedHtml=content;dirty=id!=null&&revision==0;recoverySaved=dirty;refreshActions();show(content);});
  });
 }
 private AtomicBoolean jobCancel;
 private void show(String html){
  stopRenderer();if(!visible)return;if(page==null||!allowed(page.pixels)){stopRenderer();status.setText("พัก Preview · RAM หรือความร้อน");return;}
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
   canvas.addView(web,new FrameLayout.LayoutParams(-1,-1));if(preview!=null)preview.setText("พักภาพ");started=SystemClock.elapsedRealtime();status.setText("กำลังโหลด Texture · "+bound.pixels+" พิกเซล");
   RendererHost.load(web,"https://sbr.invalid/creator-pack-preview?splitTextures=1&fps=15&dpr=1&physics=0&atlas=0",html);main.postDelayed(probe,300);
  }catch(Exception|OutOfMemoryError e){fail();}
 }
 private final Runnable probe=new Runnable(){public void run(){
  WebView target=web;if(target==null||page==null||closed)return;if(!allowed(page.pixels)){stopRenderer();status.setText("หยุด Preview · RAM หรือความร้อน · ยังบันทึกสำเนาได้");return;}
  target.evaluateJavascript(RendererGate.READY_PROBE,value->{if(target!=web)return;int code=RendererGate.parse(value);if(RendererGate.ready(code)){if(!busy)status.setText("Preview พร้อม · "+page.pixels+" พิกเซล"+(projectId==null?"":" · r"+openedRevision)+(dirty?" · มีการแก้ไขยังไม่บันทึก":" · สำเนาในเครื่อง"));main.postDelayed(this,5000);}else if(code==-2||code==-3||RendererGate.expired(started,SystemClock.elapsedRealtime()))fail();else main.postDelayed(this,300);});
 }};
 private void pickTexture(int index){
  if(page==null||busy||savePicker)return;
  pendingReplace=index;savePicker=true;stopRenderer();refreshActions();
  try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png"),93);}
  catch(Exception e){pendingReplace=-1;savePicker=false;refreshActions();status.setText("เปิดตัวเลือก PNG ไม่ได้");}
 }
 private void confirmDelete(int index){
  if(page==null||busy)return;
  new AlertDialog.Builder(this).setTitle("ลบเลเยอร์ในสำเนา").setMessage("ไม่ลบต้นฉบับ · หากเลเยอร์เป็น Mask หรือถูกล็อก ระบบจะปฏิเสธ · การแก้โครงสร้างนี้ย้อนด้วย Undo ไม่ได้").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบจากสำเนา",(d,w)->structure("delete",index,null)).show();
 }
 private byte[] readCreatorPng(Uri uri,AtomicBoolean cancel)throws Exception{
  try(InputStream in=getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
   if(in==null)throw new IOException("Missing PNG");byte[] buf=new byte[65536];int n;
   while((n=in.read(buf))!=-1){if(cancel.get()||closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(n<=0||n>PngLayer.CREATOR_MAX_BYTES-out.size())throw new IOException("PNG size");out.write(buf,0,n);}
   byte[] png=out.toByteArray();PngLayer.inspectCreator(png);
   android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeByteArray(png,0,png.length,options);
   if(options.outWidth<1||options.outHeight<1||options.outWidth>PngLayer.CREATOR_MAX_DIM||options.outHeight>PngLayer.CREATOR_MAX_DIM||!"image/png".equals(options.outMimeType))throw new IOException("PNG bounds");
   return png;
  }
 }
 private void structure(String action,int index,Uri uri){
  if(page==null||staged==null||busy||closed)return;
  busy=true;stopRenderer();refreshActions();status.setText("ตรวจและจัดเก็บ Texture ในสำเนาชั่วคราว");
  final File input=staged;final String geometry=editedModel;final long ticket=epoch;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;
  worker.execute(()->{File next=null;RendererTexturePage candidate=null;String html=null;boolean ok=false;
   try{
    if(!allowed(1)||getCacheDir().getUsableSpace()<RendererTextureSource.RESERVE+LargeTextureBudget.MAX_ARCHIVE+LargeTextureBudget.MAX_UNIQUE_BYTES)throw new IOException("Resource budget");
    byte[] png=uri==null?null:readCreatorPng(uri,cancel);
    next=new File(getCacheDir(),"sbr-v2-structure-"+UUID.randomUUID()+".zip");
    LargeRigTexturePack.modifyLayers(input,next,geometry,action,index,png,()->cancel.get()||closed);
    candidate=RendererTexturePage.large(next,getCacheDir(),()->cancel.get()||closed);
    if(cancel.get()||closed||!allowed(candidate.pixels))throw new IOException("Resource budget");
    html=ModelLibrary.splitDraftMonitorHtml(this,candidate);ok=true;
   }catch(Exception|OutOfMemoryError e){}
   final File output=next;final RendererTexturePage ready=candidate;final String content=html;final boolean success=ok;
   main.post(()->{
    if(!success||closed||ticket!=epoch||cancel.get()){
     if(ready!=null)ready.close();if(output!=null)output.delete();
     if(!closed&&ticket==epoch){busy=false;jobCancel=null;refreshActions();status.setText("เปลี่ยนโครงสร้างไม่สำเร็จ · ตรวจ Mask / ขนาด / พื้นที่ · งานเดิมไม่เปลี่ยน");}return;
    }
    stopRenderer();RendererTexturePage old=page;File oldPack=staged;
    page=ready;staged=output;editedModel=ready.model;editedHtml=content;previousModel=null;dirty=true;recoverySaved=false;busy=false;jobCancel=null;
    if(old!=null)old.close();if(oldPack!=null)oldPack.delete();
    refreshActions();show(content);scheduleRecovery();
   });
  });
 }
 private void listProjects(){
  if(busy||closed)return;busy=true;refreshActions();final long ticket=epoch;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;status.setText("อ่านคลัง V2");
  worker.execute(()->{
   List<CreatorProjectStore.Revision> rows=null;String[] labels=null;
   try{
    rows=workspace.projects();labels=new String[rows.size()];
    for(int i=0;i<rows.size();i++){if(cancel.get()||closed)throw new InterruptedIOException();CreatorProjectStore.Revision r=rows.get(i);String name=r.id.substring(0,8);
     try{name=new JSONObject(LargeRigTexturePack.inspect(r.file,()->cancel.get()||closed||Thread.currentThread().isInterrupted()).meta).getString("name");}catch(Exception ignored){}
     labels[i]=name+" · r"+r.number+" · "+r.id.substring(0,8)+" · "+CreatorTextureUsage.mib(r.file.length())+" MiB";
    }
   }catch(Exception|OutOfMemoryError ignored){}
   final List<CreatorProjectStore.Revision> result=rows;final String[] names=labels;
   main.post(()->{if(closed||ticket!=epoch)return;busy=false;jobCancel=null;refreshActions();if(cancel.get()||!visible)return;if(result==null||names==null){status.setText("อ่านคลังไม่ได้");return;}if(result.isEmpty()){status.setText("ยังไม่มีโปรเจกต์ V2 · เปิด ZIP แล้วบันทึกโปรเจกต์ใหม่");return;}
    new AlertDialog.Builder(this).setTitle("โปรเจกต์ V2 ในเครื่อง").setItems(names,(d,i)->history(result.get(i))).setNegativeButton("ปิด",null).show();
   });
  });
 }
 private void history(CreatorProjectStore.Revision latest){
  if(busy||closed)return;
  try{
   List<CreatorProjectStore.Revision> rows=workspace.history(latest.id);if(rows.isEmpty())return;long expected=rows.get(0).number;
   CreatorProjectStore.Revision recovery=workspace.recovery(latest.id);int extra=recovery==null?0:1;
   String[] labels=new String[rows.size()+extra];if(extra==1)labels[0]="กู้คืนงานที่เก็บไว้ · ฐาน r"+expected;
   for(int i=0;i<rows.size();i++){CreatorProjectStore.Revision r=rows.get(i);labels[i+extra]="Revision "+r.number+(i==0?" · ล่าสุด":" · ประวัติ")+" · "+new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.ROOT).format(new Date(r.file.lastModified()));}
   new AlertDialog.Builder(this).setTitle("เลือก Revision").setItems(labels,(d,i)->load(null,latest.id,expected,i<extra?0:rows.get(i-extra).number)).setNegativeButton("ปิด",null).show();
  }catch(Exception e){status.setText("อ่านประวัติไม่ได้");}
 }
 private void confirmRevision(){
  if(page==null||busy||closed)return;
  String message=projectId==null?"สร้างโปรเจกต์ V2 ใหม่ในเครื่อง · ไม่เผยแพร่โมเดล":"เพิ่ม Revision ใหม่ในโปรเจกต์เดิม · เก็บ 3 Revision ล่าสุดหลัง Commit สำเร็จ";
  if(projectId!=null&&openedRevision!=baseRevision)message+="\nกำลังใช้ Revision เก่าเป็นฐาน · จะบันทึกเป็น Revision ใหม่ ไม่เขียนทับประวัติ";
  new AlertDialog.Builder(this).setTitle("บันทึก Workspace V2").setMessage(message).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",(d,n)->saveRevision()).show();
 }
 private void saveRevision(){saveRevision(null);}
 private void saveRevision(Runnable after){
  if(page==null||staged==null||busy||closed)return;
  busy=true;stopRenderer();refreshActions();final long ticket=epoch,expected=baseRevision;final File input=staged;final String id=projectId,geometry=editedModel;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;status.setText("ตรวจและ Commit Revision ในเครื่อง");
  worker.execute(()->{CreatorProjectStore.Revision saved=null;
   try{saved=workspace.save(id,expected,input,geometry,()->closed||cancel.get());}catch(Exception|OutOfMemoryError ignored){}
   final CreatorProjectStore.Revision result=saved;
   main.post(()->{if(closed||ticket!=epoch)return;busy=false;jobCancel=null;if(result!=null){projectId=result.id;baseRevision=openedRevision=result.number;dirty=false;recoverySaved=false;main.removeCallbacks(recoveryTask);}refreshActions();status.setText(result==null?"บันทึกไม่สำเร็จ · พื้นที่หรือ Revision เปลี่ยน · งานที่เปิดยังอยู่":"บันทึก Revision "+result.number+" แล้ว · เก็บในเครื่อง");if(result!=null&&after!=null&&visible)after.run();else if(result==null)scheduleRecovery();});
  });
 }
 private void confirmCheckpoint(){
  if(page==null||projectId==null||busy||closed)return;
  new AlertDialog.Builder(this).setTitle("เก็บจุดกู้คืน").setMessage("เก็บงานที่ยังไม่ได้ Commit ไว้ในเครื่องสำหรับเปิดใหม่หลังแอปปิด · แทนจุดกู้คืนเดิมของ Revision นี้ · ไม่เปลี่ยน Revision ล่าสุด").setNegativeButton("ยกเลิก",null).setPositiveButton("เก็บ",(d,n)->saveCheckpoint()).show();
 }
 private void saveCheckpoint(){saveCheckpoint(false);}
 private void saveCheckpoint(boolean automatic){saveCheckpoint(automatic,null);}
 private void saveCheckpoint(boolean automatic,Runnable after){
  if(page==null||projectId==null||staged==null||busy||closed)return;
  main.removeCallbacks(recoveryTask);busy=true;autoSaving=automatic;if(!automatic)stopRenderer();refreshActions();final long ticket=epoch,expected=baseRevision;final File input=staged;final String id=projectId,geometry=editedModel;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;status.setText(automatic?"กำลังเก็บจุดกู้คืนอัตโนมัติ":"กำลังเก็บจุดกู้คืน");
  worker.execute(()->{boolean ok=false;try{workspace.checkpoint(id,expected,input,geometry,()->closed||cancel.get());ok=true;}catch(Exception|OutOfMemoryError ignored){}
   final boolean saved=ok;main.post(()->{if(closed||ticket!=epoch)return;busy=false;autoSaving=false;jobCancel=null;recoverySaved=saved;refreshActions();status.setText(saved?"เก็บจุดกู้คืนแล้ว · เปิดจากคลัง V2 / Revision ได้":"เก็บจุดกู้คืนไม่สำเร็จ · ตรวจพื้นที่หรือ Revision");if(saved&&after!=null&&visible)after.run();});
  });
 }
 private void scheduleRecovery(){
  main.removeCallbacks(recoveryTask);
  if(visible&&!closed&&autoRecovery&&projectId!=null&&dirty&&!recoverySaved&&page!=null)main.postDelayed(recoveryTask,30000);
 }
 private void autoCheckpoint(){
  if(!visible||closed||!autoRecovery||projectId==null||!dirty||recoverySaved||page==null)return;
  if(busy||savePicker||!hasWindowFocus()){main.postDelayed(recoveryTask,5000);return;}
  saveCheckpoint(true);
 }
 private void reviewPublish(){
  if(page==null||staged==null||busy||closed)return;
  if(!page.original.legacyTextureBudget){reviewLargePublish();return;}
  busy=true;stopRenderer();refreshActions();final File input=staged;final String geometry=editedModel,metadata=page.original.meta;final long ticket=epoch;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;status.setText("ตรวจความเข้ากันได้กับคลังโมเดล");
  worker.execute(()->{
   MeshImportReview review=null;String failure=null;
   try{
    String data=LargeRigTexturePack.playable(input,geometry,()->closed||cancel.get());
    // Decode one original image at a time before publication, bounded by legacy limits.
    JSONArray rows=new JSONObject(data).getJSONArray("layers");Set<String> checked=new HashSet<>();
    for(int i=0;i<rows.length();i++){LargeWorkspace.check(()->closed||cancel.get());String uri=rows.getJSONObject(i).getString("png");if(!checked.add(uri))continue;
     byte[] bytes=Base64.getDecoder().decode(uri.substring(PngLayer.PREFIX.length()));
     android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length);
     if(bitmap==null)throw new IOException("PNG decode failed");bitmap.recycle();
    }
    review=MeshImportReview.prepare(new JSONObject(metadata).getString("name"),data);
   }catch(Exception|OutOfMemoryError e){failure=e.getMessage()==null?"ตรวจโมเดลไม่ผ่าน":e.getMessage();}
   final MeshImportReview result=review;final String error=failure;main.post(()->{
    if(closed||ticket!=epoch)return;busy=false;jobCancel=null;refreshActions();
    if(cancel.get()||!visible)return;if(result==null){status.setText("เข้าคลังไม่ได้ · "+(error==null?"ตรวจโมเดล":error));scheduleRecovery();return;}publishDialog(result);
   });
  });
 }
 private void reviewLargePublish(){
  if(page==null||staged==null||busy||closed)return;
  try{LargeRigTexturePack.runtimeGeometry(page.original,editedModel);}catch(Exception e){status.setText("ต้องมี body, face, eyeL, eyeR, mouth และ Mesh ที่ผ่านการตรวจ");return;}
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(20,8,20,8);
  TextView hint=new TextView(this);hint.setText("เก็บสำเนา V2 แบบเดิม ไม่ลดภาพ · เล่นจริงในโหมดทดลองบน Studio/Stream · ต้องทดสอบ GPU บนเครื่อง · ไม่เลือกเป็นโมเดลปัจจุบันให้อัตโนมัติ");form.addView(hint);
  EditText name=new EditText(this);try{name.setText(new JSONObject(page.original.meta).getString("name"));}catch(Exception ignored){name.setText("Avatar V2");}name.setSingleLine(true);name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});form.addView(name);
  EditText rights=new EditText(this);rights.setHint("ที่มา / สิทธิ์ของภาพทั้งหมด");rights.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});form.addView(rights);
  CheckBox consent=new CheckBox(this);consent.setText("ยืนยันสิทธิ์ใช้และดัดแปลงเชิงพาณิชย์");form.addView(consent);
  AlertDialog d=new AlertDialog.Builder(this).setTitle("นำ V2 เข้าคลังทดลอง").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึกสำเนา",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{String title=name.getText().toString().trim(),note=rights.getText().toString().trim();if(title.isEmpty()||note.length()<5||!consent.isChecked()){rights.setError("กรอกชื่อ ที่มา และยืนยันสิทธิ์");return;}d.dismiss();publishLarge(title,note);}));
  d.setOnDismissListener(v->scheduleRecovery());d.show();
 }
 private void publishLarge(String title,String note){
  if(page==null||staged==null||busy||closed)return;
  busy=true;stopRenderer();refreshActions();long ticket=epoch;File input=staged;String geometry=editedModel;AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;status.setText("ตรวจและบันทึกโมเดล V2");
  worker.execute(()->{String id=null,error=null;
   try{
    LargeRigTexturePack.Info info=LargeRigTexturePack.inspect(input,()->closed||cancel.get(),(hash,png,w,h)->{
     if(!allowed((long)w*h))throw new IOException("Memory or thermal");
     android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(png,0,png.length);
     if(bitmap==null)throw new IOException("PNG decode failed");
     try{if(bitmap.getWidth()!=w||bitmap.getHeight()!=h)throw new IOException("PNG dimensions");}finally{bitmap.recycle();}
    });
    LargeRigTexturePack.runtimeGeometry(info,geometry);id=ModelLibrary.storeLargeMesh(this,title,input,geometry,note,()->!closed&&!cancel.get());
   }catch(Exception|OutOfMemoryError e){error=e.getMessage();}
   final String saved=id,reason=error;main.post(()->{if(closed||ticket!=epoch)return;busy=false;jobCancel=null;refreshActions();status.setText(saved==null?"เข้าคลัง V2 ไม่สำเร็จ · "+(reason==null?"ตรวจทรัพยากร":reason):"เพิ่ม "+saved+" แล้ว · เลือกใช้เองใน Library (ทดลอง)");scheduleRecovery();});
  });
 }
 private void publishDialog(MeshImportReview review){
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(20,8,20,8);ScrollView scroll=new ScrollView(this);scroll.addView(form);
  TextView info=new TextView(this);info.setText(review.summary()+"\nสร้างสำเนา .sbrmesh ใหม่ในคลัง · ไม่เปลี่ยนโมเดลที่ใช้อยู่");form.addView(info);
  EditText name=new EditText(this);name.setSingleLine(true);name.setText(review.name);name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});form.addView(name);
  EditText rights=new EditText(this);rights.setHint("ที่มา / สิทธิ์ของภาพทั้งหมด");rights.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});form.addView(rights);
  CheckBox consent=new CheckBox(this);consent.setText("ยืนยันสิทธิ์ใช้และดัดแปลงเชิงพาณิชย์");form.addView(consent);
  AlertDialog d=new AlertDialog.Builder(this).setTitle("นำสำเนาเข้าคลังโมเดล").setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{String title=name.getText().toString().trim(),note=rights.getText().toString().trim();if(title.isEmpty()||note.length()<5||!consent.isChecked()){rights.setError("กรอกชื่อ ที่มา และยืนยันสิทธิ์");return;}d.dismiss();publishReviewed(review,title,note);}));
  d.setOnDismissListener(v->scheduleRecovery());d.show();
 }
 private void publishReviewed(MeshImportReview review,String name,String rights){
  if(busy||closed)return;busy=true;refreshActions();long ticket=epoch;AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;status.setText("บันทึกสำเนาในคลังโมเดล");
  worker.execute(()->{String id=null,error=null;try{id=ModelLibrary.storeReviewedMesh(this,MeshImportReview.prepare(name,review.validatedData),rights,null,()->!closed&&!cancel.get());}catch(Exception|OutOfMemoryError e){error=e.getMessage();}
   final String saved=id,reason=error;main.post(()->{if(closed||ticket!=epoch)return;busy=false;jobCancel=null;refreshActions();status.setText(saved==null?"เข้าคลังไม่สำเร็จ · "+(reason==null?"ตรวจข้อมูล":reason):"เพิ่ม "+saved+" ในคลังแล้ว · เลือกใช้เองจาก Model Library");scheduleRecovery();});
  });
 }
 private void refreshActions(){
  boolean ready=page!=null&&!busy&&!savePicker,available=!busy&&!savePicker;
  if(fileMenu!=null)fileMenu.setEnabled(available);
  if(commitRevision!=null){commitRevision.setEnabled(ready&&(dirty||projectId==null||openedRevision!=baseRevision));commitRevision.setText(projectId==null?"บันทึกงาน":"บันทึก");}
  if(preview!=null){preview.setEnabled(ready);preview.setText(web==null?"Preview":"พักภาพ");}
  if(addTexture!=null)addTexture.setEnabled(ready);
  if(layerPicker!=null)layerPicker.setEnabled(ready);
  if(undo!=null)undo.setEnabled(ready&&previousModel!=null);
  updateLayerPanel();
 }
 private void discard(Runnable action){
  if(busy){new AlertDialog.Builder(this).setTitle("งานกำลังทำงาน").setMessage("ยกเลิกงานปัจจุบันก่อน แล้วจึงเลือกปิดหรือเปลี่ยนโปรเจกต์ · งานเดิมจะยังอยู่").setNegativeButton("ทำต่อ",null).setPositiveButton("ยกเลิกงาน",(d,w)->{if(jobCancel!=null)jobCancel.set(true);}).show();return;}
  if(!dirty){action.run();return;}
  AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("ยังไม่ได้บันทึก Revision").setMessage(recoverySaved?"มีจุดกู้คืนล่าสุดในเครื่อง · ปิดงานได้โดยไม่เปลี่ยน Revision":"เก็บงานก่อนปิดหรือเปลี่ยนโปรเจกต์ · ต้นฉบับไม่เปลี่ยน").setNegativeButton("กลับ",null).setPositiveButton(recoverySaved?"ปิดงาน / เก็บจุดกู้คืน":"ทิ้งการแก้ไข",(d,w)->action.run());
  if(projectId!=null&&!recoverySaved)dialog.setNeutralButton("เก็บจุดกู้คืน",(d,w)->saveCheckpoint(false,action));
  else if(projectId==null)dialog.setNeutralButton("บันทึกโปรเจกต์",(d,w)->saveRevision(action));
  dialog.show();
 }
 private boolean locked(String id)throws Exception{
  JSONObject org=new JSONObject(page.original.meta).optJSONObject("organization");JSONArray item=org==null?null:org.optJSONArray(id);return item!=null&&item.optBoolean(3);
 }
 private void editLayer(){
  if(page==null||busy)return;
  try{JSONArray rows=new JSONObject(editedModel).getJSONArray("layers");String[] labels=new String[rows.length()];for(int i=0;i<labels.length;i++){JSONObject row=rows.getJSONObject(i);labels[i]=row.getString("id")+" · "+row.getString("kind")+(locked(row.getString("id"))?" · ล็อก":"");}
   new AlertDialog.Builder(this).setTitle("เลือกเลเยอร์").setItems(labels,(d,i)->{selectLayer(i);layerTools(i);}).setNegativeButton("ปิด",null).show();
  }catch(Exception e){status.setText("อ่านเลเยอร์ไม่ได้");}
 }
 private void layerTools(int index){
  if(page==null||busy)return;
  try{JSONObject row=new JSONObject(editedModel).getJSONArray("layers").getJSONObject(index);if(locked(row.getString("id"))){status.setText("เลเยอร์นี้ล็อกอยู่");return;}
   new AlertDialog.Builder(this).setTitle(row.getString("id")).setItems(new String[]{"ตำแหน่ง / Physics","Mesh","Rig / Keyform","Texture / ลบ"},(d,k)->{if(k==0)editProperties(index);else if(k==1)showMeshTools(index);else if(k==2)showRigTools(index);else showTextureTools(index);}).setNegativeButton("ปิด",null).show();
  }catch(Exception e){status.setText("เปิดเครื่องมือไม่ได้");}
 }
 private void graphicalAxis(int index){
  try{
   JSONObject draft=new JSONObject(editedModel);JSONArray custom=draft.optJSONArray("parameters");
   String[] axes=MeshPack.parameterNames(MeshPack.cleanParameters(custom==null?new JSONArray():custom)).toArray(new String[0]);Arrays.sort(axes);
   new AlertDialog.Builder(this).setTitle("เลือกพารามิเตอร์ Rig").setItems(axes,(d,i)->{
    try{String axis=axes[i];String[] keys=KeyformSheet.choices(draft.getJSONArray("layers").getJSONObject(index),axis);
     new AlertDialog.Builder(this).setTitle("เลือก Keyform").setItems(keys,(a,j)->openGraphical(index,axis,Double.parseDouble(keys[j]))).setNegativeButton("ปิด",null).show();
    }catch(Exception e){status.setText("อ่าน Keyform ไม่ได้");}
   }).setNegativeButton("ปิด",null).show();
  }catch(Exception e){status.setText("อ่าน Parameters ไม่ได้");}
 }
 private void openGraphical(int index,String axis,double at){
  if(page==null||busy||closed)return;
  final JSONObject draft,row;final LargeMeshDrag drag;final String hash;final int width,height;
  try{
   draft=new JSONObject(editedModel);row=draft.getJSONArray("layers").getJSONObject(index);if(locked(row.getString("id")))return;
   if(axis==null&&draft.getInt("version")<4)throw new IOException("Indexed mesh requires V4");
   if(axis!=null&&RigKeyforms.channel(row,axis,at,false)==null)KeyformSheet.insert(row,axis,at);
   drag=new LargeMeshDrag(MeshPrecision.mesh(row),(float)row.getDouble("w"),(float)row.getDouble("h"),axis==null?null:RigKeyforms.readOffsets(row,axis,at));
   hash=row.getString("texture_sha256");width=row.getInt("texture_width");height=row.getInt("texture_height");
  }catch(Exception e){status.setText("เปิด Canvas ไม่ได้ · ตรวจ Mesh Version และ Keyform");return;}
  stopRenderer();busy=true;refreshActions();final long ticket=epoch;final RendererTexturePage bound=page;final AtomicBoolean cancel=new AtomicBoolean(false);jobCancel=cancel;
  worker.execute(()->{
   android.graphics.Bitmap thumb=null;
   try{
    if(allowed(1)){
     RendererTextureSource.Body body=bound.source.open("GET",RendererTextureSource.url(hash),false,()->!cancel.get()&&!closed);
     if(body!=null)try(InputStream in=body.stream){
      android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inSampleSize=1;while(Math.max(width,height)/options.inSampleSize>512)options.inSampleSize*=2;
      thumb=android.graphics.BitmapFactory.decodeStream(in,null,options);
     }
    }
   }catch(Exception|OutOfMemoryError ignored){}
   final android.graphics.Bitmap reference=thumb;
   main.post(()->{
    if(closed||ticket!=epoch||cancel.get()||!visible){if(reference!=null)reference.recycle();if(!closed&&ticket==epoch){busy=false;jobCancel=null;refreshActions();}return;}
    busy=false;jobCancel=null;refreshActions();LargeMeshCanvas drawing=new LargeMeshCanvas(this,drag,reference);
    LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);TextView hint=new TextView(this);hint.setText(axis==null?"ลากจุด UV · ปฏิเสธสามเหลี่ยมกลับด้าน":"ลากจุด Keyform "+axis+" = "+at+" · ภาพพื้นหลังเป็นท่ากลาง ไม่ใช่ภาพ Rig จริง");form.addView(hint);
    int h=Math.min(480,Math.max(220,(int)(getResources().getDisplayMetrics().heightPixels/getResources().getDisplayMetrics().density*.55f)));form.addView(drawing,new LinearLayout.LayoutParams(-1,StudioStyle.dp(this,h)));
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Canvas · "+(axis==null?"UV":axis)).setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้",null).create();
    dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{try{
     if(!drag.changed()){dialog.dismiss();return;}
     if(page!=bound||epoch!=ticket||locked(row.getString("id")))throw new IOException("Changed");
     LargeRigEditing.applyCanvas(row,draft.getInt("version"),drag,axis,at);
     if(applyEdit(draft.toString(),true))dialog.dismiss();else hint.setText("ตรวจข้อจำกัด Mesh / Rig อีกครั้ง");
    }catch(Exception e){hint.setText("ค่า Mesh / Rig ไม่ผ่าน");}}));
    dialog.setOnDismissListener(d->{if(reference!=null&&!reference.isRecycled())reference.recycle();if(page==bound&&web==null&&visible&&!closed)show(editedHtml);});dialog.show();
   });
  });
 }
 private void inspectMesh(int index){
  try{
   JSONObject report=MeshPrecision.inspect(new JSONObject(editedModel).getJSONArray("layers").getJSONObject(index));
   new AlertDialog.Builder(this).setTitle("Mesh Inspector").setMessage("Vertices "+report.getInt("vertex_count")+" / Triangles "+report.getInt("triangle_count")+"\nสามเหลี่ยมพับในตัวอย่าง Keyform "+report.getInt("folded_triangle_samples")+"\nตรวจเฉพาะคีย์เดี่ยว ไม่รวมท่าผสมหรือ Physics").setPositiveButton("ปิด",null).show();
  }catch(Exception e){status.setText("ตรวจ Mesh ไม่สำเร็จ");}
 }
 private void meshFields(int index,int command){
  try{
   JSONObject row=new JSONObject(editedModel).getJSONArray("layers").getJSONObject(index);IndexedMesh mesh=MeshPrecision.mesh(row);
   LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(20,8,20,8);
   EditText id=field(form,command==2?"Triangle index 0–"+(mesh.triangles.length/3-1):"Vertex index 0–"+(mesh.uv.length/2-1),0);
   EditText u=command==4?field(form,"U 0–1",0.5):null,v=command==4?field(form,"V 0–1",0.5):null;
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Mesh · "+row.getString("id")).setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้",null).create();
   dialog.setOnShowListener(a->dialog.getButton(-1).setOnClickListener(b->{try{double n=number(id);if(n!=(int)n||n<0)throw new IOException("Index");if(meshCommand(index,command,(int)n,u==null?0:number(u),v==null?0:number(v)))dialog.dismiss();else id.setError("ตรวจ index / ขอบเขต Mesh");}catch(Exception e){id.setError("ค่าตัวเลขไม่ถูกต้อง");}}));dialog.show();
  }catch(Exception e){status.setText("เปิด Mesh ไม่ได้");}
 }
 private boolean meshCommand(int index,int command,int vertex,double u,double v){
  try{
   JSONObject draft=new JSONObject(editedModel),row=draft.getJSONArray("layers").getJSONObject(index);if(locked(row.getString("id")))return false;int version=draft.getInt("version");
   if(command==1)LargeRigEditing.indexed(row,version);else if(command==2)LargeRigEditing.split(row,version,vertex);else if(command==3)LargeRigEditing.remove(row,version,vertex);else if(command==4)LargeRigEditing.uv(row,version,vertex,u,v);else return false;
   return applyEdit(draft.toString(),true);
  }catch(Exception e){status.setText("Mesh ไม่ผ่านข้อจำกัด · คงงานเดิม");return false;}
 }
 private void chooseAxis(int index){
  try{
   JSONObject draft=new JSONObject(editedModel);JSONArray custom=draft.optJSONArray("parameters");
   Set<String> names=MeshPack.parameterNames(MeshPack.cleanParameters(custom==null?new JSONArray():custom));String[] axes=names.toArray(new String[0]);Arrays.sort(axes);
   new AlertDialog.Builder(this).setTitle("เลือกพารามิเตอร์ Rig").setItems(axes,(d,i)->keyformFields(index,axes[i])).setNegativeButton("ปิด",null).show();
  }catch(Exception e){status.setText("อ่าน Parameters ไม่ได้");}
 }
 private void keyformFields(int index,String axis){
  try{
   JSONObject row=new JSONObject(editedModel).getJSONArray("layers").getJSONObject(index);
   LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(20,8,20,8);
   EditText at=field(form,"Key value (ไม่ใช่ 0)",1),vertex=field(form,"Vertex 0–"+(RigKeyforms.vertexCount(row)-1),0),x=field(form,"Offset X −40 ถึง 40",0),y=field(form,"Offset Y −40 ถึง 40",0);
   Button read=new Button(this);read.setText("อ่านค่าปัจจุบัน");form.addView(read);read.setOnClickListener(v->{try{double n=number(vertex),t=number(at);if(n!=(int)n||n<0||n>=RigKeyforms.vertexCount(row)||!KeyformSheet.valid(axis,t))throw new IOException("Index");float[] values=RigKeyforms.readOffsets(row,axis,t);x.setText(Float.toString(values[2*(int)n]));y.setText(Float.toString(values[2*(int)n+1]));}catch(Exception e){vertex.setError("ตรวจ Key / Vertex");}});
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Keyform · "+axis).setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้",null).create();
   dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{try{
    JSONObject draft=new JSONObject(editedModel),target=draft.getJSONArray("layers").getJSONObject(index);double n=number(vertex);
    if(locked(target.getString("id"))||n!=(int)n||n<0)throw new IOException("Index");
    LargeRigEditing.offset(target,axis,number(at),(int)n,number(x),number(y));if(applyEdit(draft.toString(),true))dialog.dismiss();else vertex.setError("Keyform ไม่ผ่านงบ");
   }catch(Exception e){vertex.setError("ตรวจค่าหรือจำนวน Keyform");}}));dialog.show();
  }catch(Exception e){status.setText("เปิด Keyform ไม่ได้");}
 }
 private EditText field(LinearLayout root,String title,double value){
  TextView t=new TextView(this);t.setText(title);root.addView(t);EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);e.setText(Double.toString(value));e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(20)});root.addView(e);return e;
 }
 private static double number(EditText e)throws IOException{double v=Double.parseDouble(e.getText().toString().trim());if(!Double.isFinite(v))throw new IOException("Invalid number");return v;}
 private void editProperties(int index){
  if(page==null||busy)return;
  try{
   JSONObject draft=new JSONObject(editedModel),row=draft.getJSONArray("layers").getJSONObject(index);if(locked(row.getString("id"))){status.setText("เลเยอร์นี้ล็อกอยู่");return;}
   LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(20,8,20,8);ScrollView scroll=new ScrollView(this);scroll.addView(form);
   String[] kinds={"body","hairBack","neck","face","eyeL","eyeR","irisL","irisR","browL","browR","mouth","hairFront","accessory"};Spinner kind=new Spinner(this);kind.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,kinds));kind.setSelection(Math.max(0,Arrays.asList(kinds).indexOf(row.getString("kind"))));form.addView(kind);
   EditText x=field(form,"X",row.getDouble("x")),y=field(form,"Y",row.getDouble("y")),w=field(form,"Width",row.getDouble("w")),h=field(form,"Height",row.getDouble("h")),opacity=field(form,"Opacity 0–1",row.optDouble("opacity",1));
   JSONObject physics=row.optJSONObject("physics");boolean editablePhysics=physics!=null&&!physics.has("group");
   EditText weight=editablePhysics?field(form,"Physics weight 0–2",physics.getDouble("weight")):null,stiffness=editablePhysics?field(form,"Stiffness 20–180",physics.getDouble("stiffness")):null,damping=editablePhysics?field(form,"Damping 4–25",physics.getDouble("damping")):null;
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("แก้ "+row.getString("id")).setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้",null).create();
   dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{try{
    row.put("kind",kind.getSelectedItem().toString()).put("x",number(x)).put("y",number(y)).put("w",number(w)).put("h",number(h)).put("opacity",number(opacity));
    if(editablePhysics)physics.put("weight",number(weight)).put("stiffness",number(stiffness)).put("damping",number(damping));
    if(applyEdit(draft.toString(),true))dialog.dismiss();else opacity.setError("ตรวจค่าตำแหน่ง ขนาด หรือ Physics");
   }catch(Exception e){opacity.setError("ค่าตัวเลขไม่ถูกต้อง");}}));dialog.show();
  }catch(Exception e){status.setText("เปิดคุณสมบัติไม่ได้");}
 }
 private boolean applyEdit(String geometry,boolean remember){
  if(page==null||busy)return false;
  try{
   String validated=page.renderEdited(geometry),html=ModelLibrary.splitDraftMonitorHtml(this,validated);
   previousModel=remember?editedModel:null;editedModel=validated;editedHtml=html;dirty=true;recoverySaved=false;
   stopRenderer();refreshActions();show(html);scheduleRecovery();return true;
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
    try(InputStream readback=getContentResolver().openInputStream(dest)){LargeWorkspace.verifyCopy(tmp,readback,()->cancel.get()||closed);}
    ok=true;
   }catch(Exception|OutOfMemoryError e){}finally{if(tmp!=null)tmp.delete();}
   final boolean saved=ok;main.post(()->{if(closed||ticket!=epoch)return;busy=false;jobCancel=null;refreshActions();status.setText(saved?"ส่งออกสำเนาแล้ว · ตรวจไฟล์ปลายทางผ่าน"+(dirty?" · Revision ยังไม่ได้บันทึก":""):"บันทึกหรือยืนยันไฟล์ปลายทางไม่สำเร็จ · ตรวจ ZIP ก่อนใช้ · งานเดิมยังอยู่");scheduleRecovery();});
  });
 }
 private void fail(){stopRenderer();status.setText("Renderer ไม่พร้อม · ยังแก้คุณสมบัติหรือบันทึกสำเนาได้");}
 private void stopRenderer(){if(renderAccess!=null){renderAccess.set(false);renderAccess=null;}main.removeCallbacks(probe);WebView old=web;web=null;RendererHost.release(old);if(preview!=null)preview.setText("Preview");}
 private void reset(){main.removeCallbacks(recoveryTask);recoverySaved=false;autoSaving=false;epoch++;if(jobCancel!=null){jobCancel.set(true);jobCancel=null;}busy=false;savePicker=false;stopRenderer();if(page!=null){page.close();page=null;}if(staged!=null){staged.delete();staged=null;}sourceUri=null;projectId=null;selectedLayerId=null;baseRevision=openedRevision=0;pendingReplace=-1;editedModel=editedHtml=previousModel=null;dirty=false;refreshActions();}
 @Override public void onBackPressed(){discard(()->{reset();finish();});}
 @Override protected void onStart(){super.onStart();visible=true;scheduleRecovery();if(page!=null&&web==null&&!busy&&!savePicker)show(editedHtml);}
 @Override protected void onStop(){visible=false;main.removeCallbacks(recoveryTask);stopRenderer();if(!savePicker){if(busy&&jobCancel!=null&&!autoSaving)jobCancel.set(true);else if(!busy&&autoRecovery&&dirty&&!recoverySaved&&projectId!=null)saveCheckpoint(true);if(!busy&&status!=null)status.setText(dirty?"Preview หยุด · การแก้ไขอยู่ในเซสชัน":"Preview หยุด · เลือกงานใหม่หรือแก้ต่อ");}super.onStop();}
 @Override protected void onDestroy(){closed=true;reset();worker.shutdownNow();super.onDestroy();}
}
