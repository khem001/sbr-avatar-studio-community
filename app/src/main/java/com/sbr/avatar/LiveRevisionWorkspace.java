package com.sbr.avatar;
import android.app.Activity;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Read-only committed revision preview, never writes to the draft or the Hub. */
final class LiveRevisionWorkspace {
 private static final int PAGE=32,THUMB=64;
 private final Activity activity;private final FrameLayout canvas;private final LinearLayout layerPanel,rows;
 private final TextView title,notice,historyStatus;private android.app.AlertDialog inspector;private final EditText layerSearch;private final Button prev,next;private final CheckBox recordHistory,splitPreview;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final Handler main=new Handler(Looper.getMainLooper());
 private volatile LiveRevisionRef wanted;private LiveRevisionRef loaded;private String selectedProject;private Data data;private boolean busy,closed,paused,poseVisible;private int page;
 private volatile int mode=1;private final Spinner quality;
 private volatile boolean splitEnabled;private volatile boolean recordEnabled;private volatile long recordEpoch;private long activeCapture;private LiveRevisionRef captured;private boolean recording;private long captureDeadline;
 private final CreatorMemoryBudget.Gate memoryGate=new CreatorMemoryBudget.Gate();private WebView web;private long started;private java.util.concurrent.atomic.AtomicBoolean textureSession;
 private static final class Layer {
  String id,name,kind,group;boolean hidden,locked,requested;Bitmap thumb;LiveMeshGeometry geometry;
 }
 private static final class Data {
  String name,html,command;RendererTexturePage split;LiveRigGraph graph;final ArrayList<Layer> layers=new ArrayList<>();
  void release(){for(Layer layer:layers)if(layer.thumb!=null&&!layer.thumb.isRecycled())layer.thumb.recycle();layers.clear();html=null;if(split!=null){split.close();split=null;}}
 }
 LiveRevisionWorkspace(Activity a,FrameLayout canvas){
  activity=a;this.canvas=canvas;layerPanel=new LinearLayout(a);layerPanel.setOrientation(LinearLayout.VERTICAL);layerPanel.setPadding(dp(10),dp(8),dp(10),dp(8));layerPanel.setBackground(StudioStyle.shape(a,0xff201c30,14,0xff41354f));
  title=text("Layers · รอ Revision",16);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);layerPanel.addView(title);
  layerSearch=new EditText(a);layerSearch.setSingleLine(true);layerSearch.setTextSize(13);layerSearch.setTextColor(StudioLayout.DARK_TEXT);layerSearch.setHintTextColor(StudioLayout.DARK_MUTED);layerSearch.setHint("ค้นหาเลเยอร์ / กลุ่ม");layerSearch.setBackground(StudioStyle.shape(a,StudioLayout.DARK_BG,8,StudioLayout.DARK_LINE));layerSearch.setPadding(dp(8),dp(6),dp(8),dp(6));layerPanel.addView(layerSearch);
  notice=text("รอคำสั่งสร้างหรือบันทึก Draft จริง",12);layerPanel.addView(notice);
  Button graphButton=new Button(a);graphButton.setText("โครง Rig · จุดควบคุม");StudioStyle.darkButton(graphButton,false);graphButton.setOnClickListener(v->showRig());layerPanel.addView(graphButton);
  quality=new Spinner(a);quality.setAdapter(new ArrayAdapter<String>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"ประหยัด · Layers / Mesh เท่านั้น","สมดุล · Canvas 15 FPS","ละเอียด · Canvas 30 FPS"}));quality.setSelection(1);layerPanel.addView(quality);

  recordHistory=new CheckBox(a);recordHistory.setText("เก็บประวัติภาพ Revision");recordHistory.setTextColor(0xffeee5fb);layerPanel.addView(recordHistory);historyStatus=text("ปิด · เก็บเฉพาะภาพที่เรนเดอร์จริงเมื่อเปิดใช้งาน",11);layerPanel.addView(historyStatus);
  recordHistory.setOnCheckedChangeListener((button,on)->{recordEnabled=on;recordEpoch++;activeCapture=0;recording=false;historyStatus.setText(on?"เปิด · สูงสุด 24 ภาพต่อโปรเจกต์":"ปิดการเก็บภาพใหม่");if(on&&web!=null){captured=null;main.post(probe);}});
  splitPreview=new CheckBox(a);splitPreview.setText("ทดลอง Texture จากดิสก์");splitPreview.setTextColor(0xffeee5fb);layerPanel.addView(splitPreview);
  splitPreview.setOnCheckedChangeListener((v,on)->{splitEnabled=on;destroyWeb();loaded=null;clearData();page=0;drawRows();if(!paused&&!busy&&wanted!=null)load();});
  ScrollView scroll=new ScrollView(a);rows=new LinearLayout(a);rows.setOrientation(LinearLayout.VERTICAL);scroll.addView(rows);layerPanel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout buttons=new LinearLayout(a);prev=new Button(a);next=new Button(a);prev.setText("‹");next.setText("›");prev.setContentDescription("เลเยอร์หน้าก่อน");next.setContentDescription("เลเยอร์หน้าถัดไป");StudioStyle.darkButton(prev,false);StudioStyle.darkButton(next,false);buttons.addView(prev,new LinearLayout.LayoutParams(0,-2,1));buttons.addView(next,new LinearLayout.LayoutParams(0,-2,1));layerPanel.addView(buttons);
  quality.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> v){}public void onItemSelected(android.widget.AdapterView<?> v,android.view.View item,int position,long id){if(mode==position)return;mode=position;destroyWeb();if(position==0){recordHistory.setChecked(false);recordHistory.setEnabled(false);}else{recordHistory.setEnabled(true);if(!paused&&!poseVisible)showWeb();}notice.setText(position==0?"โหมดประหยัด · ไม่เปิด Renderer":"Canvas สูงสุด "+(position==1?15:30)+" FPS · ตามความร้อน");}});
  prev.setOnClickListener(v->{if(page>0){page--;drawRows();}});next.setOnClickListener(v->{if((page+1)*PAGE<filtered().size()){page++;drawRows();}});layerSearch.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){page=0;drawRows();}public void afterTextChanged(android.text.Editable e){}});drawRows();
 }
 LinearLayout layers(){return layerPanel;}
 void selectProject(String id){
  if(!ProjectSelection.valid(id))throw new IllegalArgumentException("Project ID");
  selectedProject=id;recordHistory.setChecked(false);
  historyStatus.setText("ดู Revision ที่บันทึกแล้ว · เปิดเก็บภาพได้ตามต้องการ ไม่แก้ Draft");
 }
 private boolean valid(LiveRevisionRef ref){
  return ref!=null&&HubQueueService.running&&new HubCredentials(activity).creatorGranted()&&(selectedProject==null?HubQueueService.monitorRevision()==ref:selectedProject.equals(ref.project)&&wanted==ref);
 }
 private int dp(int n){return StudioStyle.dp(activity,n);}
 private TextView text(String s,int size){TextView t=new TextView(activity);t.setText(s);t.setTextSize(size);t.setTextColor(0xffeee5fb);t.setPadding(dp(3),dp(4),dp(3),dp(4));return t;}
 void update(LiveRevisionRef ref,boolean allowed,boolean pose){
  if(closed)return;poseVisible=pose;if(ref!=null&&selectedProject!=null&&!selectedProject.equals(ref.project))ref=null;
  if(!allowed||ref==null){if(wanted!=null||loaded!=null){wanted=null;loaded=null;destroyWeb();clearData();page=0;drawRows();notice.setText("รอคำสั่งสร้างหรือบันทึก Draft จริง");}return;}
  if(wanted!=ref){wanted=ref;loaded=null;destroyWeb();clearData();page=0;drawRows();notice.setText("กำลังอ่าน Revision "+ref.revision+" ในเครื่อง");}
  if(!paused&&!busy&&loaded!=wanted)load();
  if(web!=null&&poseVisible)destroyWeb();
  PowerManager power=activity.getSystemService(PowerManager.class);if(web!=null&&power!=null&&power.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE){destroyWeb();notice.setText("พัก Renderer · อุณหภูมิสูง");return;}
  if(web!=null&&data!=null&&data.split!=null&&!splitMemoryAllowed(data.split.pixels)){destroyWeb();notice.setText("พัก Texture ทดลอง · หน่วยความจำหรือความร้อน");return;}
  else if(web==null&&!paused&&!poseVisible&&data!=null&&data.html!=null)showWeb();
 }
 private void load(){
  final LiveRevisionRef ref=wanted;if(ref==null)return;final boolean useSplit=splitEnabled;busy=true;
  worker.execute(()->{Data result=null;try{result=read(ref,useSplit);}catch(Exception|OutOfMemoryError ignored){}final Data ready=result;
   main.post(()->{busy=false;if(closed||paused||wanted!=ref||useSplit!=splitEnabled||!valid(ref)){if(ready!=null)ready.release();return;}loaded=ref;data=ready;page=0;drawRows();notice.setText(ready==null?"Revision นี้ไม่พร้อมอ่าน":("Revision "+ref.revision+" · "+(selectedProject==null?ref.operation:"ดูอย่างเดียว · บันทึกในเครื่อง")+(ready.split==null?"":" · Cache "+CreatorTextureUsage.mib(ready.split.source.storedBytes())+" MiB")));if(ready!=null&&!poseVisible)showWeb();});
  });
 }
 private Data read(LiveRevisionRef ref,boolean useSplit)throws Exception{
  CreatorProjectStore store=new CreatorProjectStore(new File(activity.getFilesDir(),"rig-drafts-v1"),RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
  RigDraftArchive.Data archive=store.withRevision(ref.project,ref.revision,row->RigDraftArchive.load(row.file));
  String mesh=MeshPack.validateDraft(archive.mesh);JSONObject model=new JSONObject(mesh),meta=new JSONObject(archive.meta);JSONArray list=model.getJSONArray("layers");JSONObject org=meta.optJSONObject("organization");
  Data d=new Data();d.name=meta.optString("name","Draft");d.graph=LiveRigGraph.read(model);boolean success=false;
  try{for(int i=0;i<list.length();i++){
   if(Thread.currentThread().isInterrupted())throw new InterruptedException();
   JSONObject row=list.getJSONObject(i);Layer x=new Layer();x.id=row.optString("id");x.kind=row.getString("kind");x.name=x.id.isEmpty()?x.kind:x.id;x.group="";x.requested=ref.requestedLayers.contains(x.id);
   JSONArray info=org==null?null:org.optJSONArray(x.id);if(info!=null){x.name=info.optString(0,x.name);x.group=info.optString(1,"");x.hidden=info.optBoolean(2);x.locked=info.optBoolean(3);}
   x.thumb=thumbnail(row.getString("png"));x.geometry=LiveMeshGeometry.read(row);d.layers.add(x);
  }
  if(useSplit){d.split=RendererTexturePage.draft(mesh,activity.getCacheDir());d.html=ModelLibrary.splitDraftMonitorHtml(activity,d.split);}else d.html=ModelLibrary.draftMonitorHtml(activity,mesh);d.command=HubPreviewContract.command(new JSONObject(),mesh);success=true;return d;
  }finally{if(!success)d.release();}
 }
 private static Bitmap thumbnail(String png)throws IOException{
  if(!png.startsWith(PngLayer.PREFIX))throw new IOException("PNG required");
  byte[] bytes=java.util.Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length()));
  BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>THUMB*2)o.inSampleSize*=2;
  o.inJustDecodeBounds=false;o.inPreferredConfig=Bitmap.Config.ARGB_8888;Bitmap source=BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);if(source==null)return null;
  float scale=Math.min(1f,(float)THUMB/Math.max(source.getWidth(),source.getHeight()));Bitmap small=Bitmap.createScaledBitmap(source,Math.max(1,Math.round(source.getWidth()*scale)),Math.max(1,Math.round(source.getHeight()*scale)),true);if(small!=source)source.recycle();return small;
 }
 private void clearData(){if(inspector!=null){inspector.dismiss();inspector=null;}memoryGate.reset();rows.removeAllViews();Data old=data;data=null;if(old!=null)old.release();}
 private ArrayList<Layer> filtered(){ArrayList<Layer> result=new ArrayList<>();if(data!=null)for(Layer item:data.layers)if(WorkspaceDesign.matchesLayer(item.name,item.group,item.kind,layerSearch.getText().toString()))result.add(item);return result;}
 private void drawRows(){
  rows.removeAllViews();ArrayList<Layer> visible=filtered();page=Math.max(0,Math.min(page,Math.max(0,(visible.size()-1)/PAGE)));prev.setEnabled(page>0);next.setEnabled((page+1)*PAGE<visible.size());
  if(data==null){title.setText("Layers");return;}int start=page*PAGE,end=Math.min(visible.size(),start+PAGE);title.setText(data.name+" · Layers ("+data.layers.size()+")\n"+(visible.isEmpty()?"ไม่พบเลเยอร์":(start+1)+"–"+end+" / "+visible.size()));String group=null;
  for(int i=start;i<end;i++){Layer item=visible.get(i);String nextGroup=item.group.isEmpty()?item.kind:item.group;if(!nextGroup.equals(group)){group=nextGroup;TextView header=text(group,12);header.setTypeface(Typeface.DEFAULT,Typeface.BOLD);header.setBackgroundColor(0xff302840);rows.addView(header);}LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(3),dp(3),dp(3),dp(3));if(item.requested)row.setBackground(StudioStyle.shape(activity,0xff513080,8,0xffa66df7));
   ImageView img=new ImageView(activity);img.setScaleType(ImageView.ScaleType.FIT_CENTER);img.setImageBitmap(item.thumb);row.addView(img,new LinearLayout.LayoutParams(dp(42),dp(42)));
   TextView label=text(item.name+"\n"+(item.group.isEmpty()?item.kind:item.group)+(item.hidden?" · ซ่อน":"")+(item.locked?" · ล็อก":"")+(item.requested?" · ระบุในคำสั่งล่าสุด":""),12);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));row.setOnClickListener(v->showGeometry(item));rows.addView(row);
  }
 }
 private void showGeometry(Layer item){
  if(item.geometry==null||data==null||!valid(loaded))return;
  LiveMeshGeometry m=item.geometry;LinearLayout box=new LinearLayout(activity);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(12),dp(8),dp(12),dp(8));
  TextView info=new TextView(activity);info.setText("Mesh UV · "+m.uv.length/2+" vertices / "+m.triangles.length/3+" triangles\nDeformer: "+(m.deformer.isEmpty()?"ไม่มี":m.deformer)+" · Keyforms: "+m.keyforms+"\nPhysics: "+m.physics+"\nรูปทรง UV จาก Revision ที่บันทึกจริง (ไม่ใช่ตำแหน่งหลัง Pose)");box.addView(info);
  box.addView(new LiveMeshDiagram(activity,m),new LinearLayout.LayoutParams(-1,dp(260)));
  showInspector(item.name+" · Mesh / Rig",box);
 }
 private void showInspector(String title,android.view.View box){
  if(inspector!=null)inspector.dismiss();inspector=new android.app.AlertDialog.Builder(activity).setTitle(title).setView(box).setPositiveButton("ปิด",null).show();
 }
 private void showRig(){
  if(data==null||!valid(loaded)||data.graph==null)return;
  LinearLayout box=new LinearLayout(activity);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(12),dp(8),dp(12),dp(8));
  box.setBackgroundColor(0xff201c30);box.addView(text("จุดควบคุม "+data.graph.nodes.size()+" · พิกัด Neutral จาก Revision "+loaded.revision,13));
  box.addView(new LiveRigDiagram(activity,data.graph),new LinearLayout.LayoutParams(-1,dp(240)));
  ScrollView scroll=new ScrollView(activity);LinearLayout rows=new LinearLayout(activity);rows.setOrientation(LinearLayout.VERTICAL);int n=0;
  for(LiveRigGraph.Node node:data.graph.nodes)rows.addView(text((++n)+". "+node.id+" · "+node.param+" · parent "+(node.parent.isEmpty()?"root":node.parent),12));
  if(n==0)rows.addView(text("Revision นี้ยังไม่มี Deformer",12));scroll.addView(rows);box.addView(scroll,new LinearLayout.LayoutParams(-1,dp(150)));showInspector("Rig · Deformer graph",box);
 }
 private boolean splitMemoryAllowed(long pixels){
  long now=SystemClock.elapsedRealtime();if(!memoryGate.due(now))return memoryGate.allowed();
  android.app.ActivityManager manager=activity.getSystemService(android.app.ActivityManager.class);PowerManager power=activity.getSystemService(PowerManager.class);
  if(manager==null||power==null){memoryGate.sample(now,false);return false;}
  android.app.ActivityManager.MemoryInfo info=new android.app.ActivityManager.MemoryInfo();manager.getMemoryInfo(info);
  boolean ok=CreatorMemoryBudget.permit(info.availMem,info.threshold,info.lowMemory,power.getCurrentThermalStatus(),pixels);memoryGate.sample(now,ok);return ok;
 }
 private void showWeb(){
  if(closed||paused||poseVisible||mode==0||data==null||web!=null||data.html==null)return;
  if(data.split!=null&&!splitMemoryAllowed(data.split.pixels)){notice.setText("พัก Texture ทดลอง · หน่วยความจำหรือความร้อน · ปิดตัวเลือกเพื่อกลับโหมดเดิม");return;}
  PowerManager pm=activity.getSystemService(PowerManager.class);if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE){notice.setText("พัก Renderer · อุณหภูมิสูง");return;}
  try{
   final Data rendered=data;final LiveRevisionRef bound=loaded;final RendererTextureSource source=rendered.split==null?null:rendered.split.source;
   final java.util.concurrent.atomic.AtomicBoolean sessionOpen=new java.util.concurrent.atomic.AtomicBoolean(true);textureSession=sessionOpen;
   final java.util.function.BooleanSupplier allowed=()->sessionOpen.get()&&valid(bound);
   web=RendererHost.create(activity);web.setWebViewClient(new WebViewClient(){
    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){return true;}
    @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest request){
     if(source!=null){
      RendererTextureSource.Body body=source.open(request.getMethod(),request.getUrl().toString(),request.isForMainFrame(),allowed);
      if(body!=null){Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-store");headers.put("Content-Length",Integer.toString(body.length));headers.put("X-Content-Type-Options","nosniff");return new WebResourceResponse("image/png",null,200,"OK",headers,body.stream);}
     }
     return RendererResourceGuard.intercept(request);
    }
    @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(v==web)failRender();return true;}
   });
   canvas.addView(web,1,new FrameLayout.LayoutParams(-1,-1));started=SystemClock.elapsedRealtime();
   RendererHost.load(web,"https://sbr.invalid/connect-preview?fps="+(mode==2?30:15)+"&dpr=1&frame=full&physics=0"+(source==null?"":"&splitTextures=1"),rendered.html);main.postDelayed(probe,300);
  }catch(Exception|OutOfMemoryError e){failRender();}
 }
 private final Runnable probe=new Runnable(){public void run(){
  WebView target=web;if(target==null||closed||paused)return;
  if(!valid(loaded)){update(null,false,false);return;}
  if(data!=null&&data.split!=null&&!splitMemoryAllowed(data.split.pixels)){destroyWeb();notice.setText("พัก Texture ทดลอง · หน่วยความจำหรือความร้อน");return;}
  if(poseVisible){main.postDelayed(this,500);return;}
  target.evaluateJavascript(RendererGate.READY_PROBE,value->{if(target!=web)return;int code=RendererGate.parse(value);if(RendererGate.ready(code)){captureHistory(target);return;}if(code==-2||code==-3||RendererGate.expired(started,SystemClock.elapsedRealtime())){failRender();return;}main.postDelayed(this,300);});
 }};
 private boolean captureAllowed(LiveRevisionRef ref,long ticket){
  return recordEnabled&&recordEpoch==ticket&&valid(ref);
 }
 private void captureHistory(WebView target){
  if(!recordEnabled||recording||loaded==null||captured==loaded||data==null||poseVisible)return;
  PowerManager pm=activity.getSystemService(PowerManager.class);if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE){historyStatus.setText("พักเก็บภาพ · อุณหภูมิสูง");return;}
  LiveRevisionRef ref=loaded;long ticket=recordEpoch;if(!captureAllowed(ref,ticket))return;
  captured=ref;recording=true;activeCapture=ticket;captureDeadline=SystemClock.elapsedRealtime()+10000;historyStatus.setText("กำลังเก็บภาพ R"+ref.revision);
  target.evaluateJavascript(data.command,ack->{if(target!=web||activeCapture!=ticket||!captureAllowed(ref,ticket))return;if(!"true".equals(ack)){recording=false;historyStatus.setText("เก็บภาพไม่สำเร็จ");return;}readCapture(target,ref,ticket);});
 }
 private void readCapture(WebView target,LiveRevisionRef ref,long ticket){
  if(target!=web||activeCapture!=ticket)return;if(closed||paused||poseVisible||!captureAllowed(ref,ticket)||SystemClock.elapsedRealtime()>captureDeadline){recording=false;historyStatus.setText("หยุดเก็บภาพ Revision");return;}
  PowerManager pm=activity.getSystemService(PowerManager.class);if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE){recording=false;historyStatus.setText("พักเก็บภาพ · อุณหภูมิสูง");return;}
  target.evaluateJavascript("window.sbrCaptureResult||null",value->{
   if(target!=web||activeCapture!=ticket||!captureAllowed(ref,ticket))return;
   if(value==null||"null".equals(value)){main.postDelayed(()->readCapture(target,ref,ticket),200);return;}
   if(value.length()>PngLayer.PREFIX.length()+((PngLayer.MAX_BYTES+2)/3)*4+16){recording=false;historyStatus.setText("ภาพประวัติเกินขนาด");return;}
   worker.execute(()->{boolean saved=false;try{
    Object obj=new JSONTokener(value).nextValue();if(!(obj instanceof String))throw new IOException("Capture invalid");String png=(String)obj;if(!png.startsWith(PngLayer.PREFIX))throw new IOException("Capture failed");
    byte[] bytes=java.util.Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length()));byte[] small=RevisionVisualHistory.reduce(bytes);
    CreatorProjectStore store=new CreatorProjectStore(new File(activity.getFilesDir(),"rig-drafts-v1"),RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
    saved=store.saveVisual(ref.project,ref.revision,small,()->captureAllowed(ref,ticket));
   }catch(Exception|OutOfMemoryError ignored){}final boolean ok=saved;
   main.post(()->{if(activeCapture!=ticket)return;recording=false;if(!closed&&recordEpoch==ticket&&loaded==ref){historyStatus.setText(ok?"เก็บภาพ R"+ref.revision+" แล้ว":"ไม่เก็บภาพ · Revision เปลี่ยนหรือเกินขอบเขต");}if(!closed&&web!=null)main.post(probe);});});
  });
 }
 private void failRender(){destroyWeb();if(data!=null)data.html=null;notice.setText(splitEnabled?"Texture ทดลองไม่พร้อม · ปิดตัวเลือกเพื่อใช้ Renderer เดิม":"Renderer ไม่พร้อม · ยังดูเลเยอร์จริงได้");}
 private void destroyWeb(){if(textureSession!=null){textureSession.set(false);textureSession=null;}recordEpoch++;activeCapture=0;recording=false;main.removeCallbacks(probe);WebView old=web;web=null;RendererHost.release(old);}
 void pause(){paused=true;recordEpoch++;recordHistory.setChecked(false);destroyWeb();wanted=null;loaded=null;clearData();page=0;drawRows();}
 void resume(){paused=false;}
 void close(){closed=true;pause();worker.shutdownNow();}
}
