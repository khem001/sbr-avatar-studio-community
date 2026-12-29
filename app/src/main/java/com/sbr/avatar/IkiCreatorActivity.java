package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Offline, opt-in Iki creator; isolated from SBR mesh playback and remote commands. */
public final class IkiCreatorActivity extends Activity {
 private static final String ORIGIN="https://iki.sbr.invalid",HOME=ORIGIN+"/iki/index.html?host=android&storage=split";
 private static final int PICK=301,PSD=303;
 private String guidedToken,guidedSource,guidedArmHints;
 private static final String RESTORE_DRAFT="restore_iki_draft";private volatile boolean openDraft;private String recoveredSource;private boolean recoveryAvailable;
 private String home=HOME;private WebView web;private TextView status;private ValueCallback<Uri[]> chooser;private Button save,psdButton,moreButton;
 private final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
 private DiagnosticLog.MemoryTrack editorMemory;
 private boolean saving,awaitingLayerImport,resumed;private final android.os.Handler importHandler=new android.os.Handler(android.os.Looper.getMainLooper());private volatile boolean closed;private volatile IkiSplitModel openArchive;private volatile File stagedBundle;private volatile boolean cancelled;private volatile String openModel,openHash;private String parentModel,parentHash;private final Map<String,File> consumedBundles=new LinkedHashMap<>();
 static boolean highResources(Context context){
  android.app.ActivityManager manager=context.getSystemService(android.app.ActivityManager.class);
  if(manager==null)return false;
  android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();manager.getMemoryInfo(mem);
  return CreatorMemoryBudget.permitIkiHigh(mem.availMem,mem.threshold,mem.lowMemory);
 }
 private boolean psdHighResources(){
  android.app.ActivityManager manager=getSystemService(android.app.ActivityManager.class);
  if(manager==null)return false;
  android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();manager.getMemoryInfo(mem);
  Runtime rt=Runtime.getRuntime();
  return CreatorMemoryBudget.permitIkiPsdHigh(mem.availMem,mem.threshold,mem.lowMemory,rt.maxMemory()-(rt.totalMemory()-rt.freeMemory()));
 }
 /** Android handles thermal throttling. Only check memory and cancellation. */
 private boolean psdMemoryReady(){
  if(cancelled||Thread.currentThread().isInterrupted())return false;
  android.app.ActivityManager manager=getSystemService(android.app.ActivityManager.class);
  if(manager==null)return false;
  android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();manager.getMemoryInfo(mem);
  return CreatorMemoryBudget.permitImport(mem.availMem,mem.threshold,mem.lowMemory);
 }
 private IkiDraftStore drafts(){return new IkiDraftStore(new File(getFilesDir(),"iki-rig-draft-v1"));}
 private File sourceDirectory(){return new File(getFilesDir(),"iki-source-v1");}
 private File directory(){File d=new File(getFilesDir(),"models");d.mkdirs();return d;}
 private Button button(LinearLayout row,String title,boolean primary,Runnable action){Button b=new Button(this);b.setText(title);StudioStyle.button(b,primary);b.setOnClickListener(v->{if(!saving)action.run();});row.addView(b,new LinearLayout.LayoutParams(0,-2,1));return b;}
 private void moreTools(){
  if(saving||closed)return;
  PopupMenu menu=new PopupMenu(this,moreButton);
  menu.getMenu().add(0,1,0,"Rig Draft");
  if(guidedToken==null)menu.getMenu().add(0,2,1,"สร้าง Layer ด้วย AI ภายนอก");
  menu.setOnMenuItemClickListener(item->{if(saving||closed)return false;if(item.getItemId()==1){draftTools();return true;}if(item.getItemId()==2){openSeparationGuide();return true;}return false;});
  menu.show();
 }
 @Override public void onCreate(Bundle state){super.onCreate(state);if(SbrApplication.redirectIfRecovery(this))return;
  guidedToken=getIntent().getStringExtra(CreatorBatchHandoff.TOKEN);guidedSource=getIntent().getStringExtra(CreatorBatchHandoff.SOURCE);
  if(!BuildConfig.IKI_CREATOR_ENABLED||!AvatarService.enterEditor(this)){if(getIntent().getBooleanExtra("local_iki_handoff",false))new File(getCacheDir(),"iki-aligned-handoff.json").delete();finish();return;}
  editorMemory=DiagnosticLog.get(this).trackMemory(DiagnosticLog.MemoryScope.IKI_CREATOR);
  if(editorMemory!=null)editorMemory.mark(DiagnosticStore.MemoryPhase.BEFORE);
  if(guidedToken!=null||guidedSource!=null){
   if(!CreatorBatchHandoff.validToken(guidedToken)||!MeshRevision.validHash(guidedSource)||getIntent().getBooleanExtra("local_iki_handoff",false)||getIntent().hasExtra("iki_model_id")){finish();return;}
   String hints=getIntent().getStringExtra("guided_arm_hints");
   if(hints!=null&&hints.length()<=2048&&hints.matches("[ -~]+"))try{org.json.JSONObject h=new org.json.JSONObject(hints);if("sbr-arm-hints/1".equals(h.optString("format"))&&guidedSource.equals(h.optString("bundle_sha256")))guidedArmHints=hints;}catch(Exception ignored){}
   try{File f=CreatorBatchHandoff.file(getCacheDir(),guidedToken);if(!f.isFile()||f.length()<1||f.length()>CreatorBatchHandoff.MAX){finish();return;}stagedBundle=f;}
   catch(IOException e){finish();return;}
  }
  try(InputStream asset=getAssets().open("iki/index.html")){}catch(IOException e){finish();return;}
  if(highResources(this))home=HOME+"&ramTier=high";
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(StudioLayout.BG);
  LinearLayout tools=new LinearLayout(this);tools.setPadding(StudioStyle.dp(this,6),StudioStyle.dp(this,2),StudioStyle.dp(this,6),StudioStyle.dp(this,2));tools.setBackgroundColor(StudioLayout.WHITE);root.addView(tools,new LinearLayout.LayoutParams(-1,-2));
  Button back=button(tools,"กลับ",false,this::onBackPressed);back.setOnClickListener(v->onBackPressed());
  psdButton=button(tools,"นำเข้า",false,this::pickPsd);psdButton.setContentDescription("นำเข้า PSD / Layer");moreButton=button(tools,"⋯",false,this::moreTools);moreButton.setContentDescription("เครื่องมือเพิ่มเติม");save=button(tools,"บันทึก",true,this::confirmSave);
  status=new TextView(this);StudioStyle.status(status);status.setText("นำเข้า PSD / Layer · "+(home.contains("ramTier=high")?"รองรับต้นฉบับ 4K ตามงบหน่วยความจำ":"โหมดมาตรฐาน"));root.addView(status,new LinearLayout.LayoutParams(-1,-2));if(guidedToken!=null){psdButton.setEnabled(false);save.setEnabled(false);moreButton.setEnabled(false);}
  web=RendererHost.create(this);web.getSettings().setAllowContentAccess(true);web.getSettings().setBlockNetworkLoads(false);
  if(getIntent().getBooleanExtra("local_iki_handoff",false)){File handoff=new File(getCacheDir(),"iki-aligned-handoff.json");if(handoff.isFile()&&handoff.length()<=IkiPsdImport.MAX_BUNDLE)stagedBundle=handoff;}
  openModel=getIntent().getStringExtra("iki_model_id");if(openModel!=null)try{ModelLibrary.ikiFile(this,openModel);openHash=ModelLibrary.runtimeRightsHash(this,openModel);parentModel=openModel;parentHash=openHash;}catch(Exception e){openModel=null;status.setText("ไม่พบโมเดลหรือข้อมูลสิทธิ์");}
  openDraft=getIntent().getBooleanExtra(RESTORE_DRAFT,false);
  if(openDraft&&(guidedToken!=null||openModel!=null||stagedBundle!=null)){finish();return;}
  web.setWebViewClient(new WebViewClient(){
   @Override public void onPageFinished(WebView v,String url){if(!closed&&home.equals(url)&&(openModel!=null||openDraft)){v.evaluateJavascript("window.sbrIkiOpenNativeModel?window.sbrIkiOpenNativeModel():false",value->{if(!"true".equals(value))status.setText("เปิดโมเดลเดิมไม่ได้");});}else if(!closed&&home.equals(url)&&stagedBundle!=null){startLayerImport();}}
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
   @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
    Uri u=r.getUrl();String p=u.getPath();
    if("data".equals(u.getScheme()))return null;
    if(!IkiResourceRoute.local(u.getScheme(),u.getHost(),u.getPort(),r.getMethod(),p))return RendererResourceGuard.blockedIki();
    try{
     if(p.equals("/iki/local-model")&&!r.isForMainFrame()&&openDraft){
      IkiDraftStore.Draft draft=drafts().open();
      if(draft.source!=null)IkiLayerBundle.verified(sourceDirectory(),draft.source);
      if(draft.parent!=null&&(!draft.parentHash.equals(ModelLibrary.runtimeRightsHash(IkiCreatorActivity.this,draft.parent))||!draft.parentHash.equals(MeshRevision.hashIkiFile(ModelLibrary.ikiFile(IkiCreatorActivity.this,draft.parent)))))return RendererResourceGuard.blockedIki();
      IkiSplitModel candidate=IkiSplitModel.openForDevice(draft.file,()->closed,home.contains("ramTier=high"));boolean adopted=false;
      try{
       candidate.requireDeviceBudget(home.contains("ramTier=high")&&highResources(IkiCreatorActivity.this));
       if(!draft.hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(draft.file))))return RendererResourceGuard.blockedIki();
       synchronized(IkiCreatorActivity.this){if(closed)return RendererResourceGuard.blockedIki();if(openArchive!=null)openArchive.close();openArchive=candidate;recoveredSource=draft.source;parentModel=draft.parent;parentHash=draft.parentHash;openDraft=false;adopted=true;}
       Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-store");if(draft.reviewRequired)headers.put("X-SBR-Draft-Review","1");
       return new WebResourceResponse("application/json","UTF-8",200,"OK",headers,candidate.descriptor());
      }finally{if(!adopted)candidate.close();}
     }
     if(p.equals("/iki/local-model")&&!r.isForMainFrame()){String id=openModel,hash=openHash;if(id==null||hash==null)return RendererResourceGuard.blockedIki();File f=ModelLibrary.ikiFile(IkiCreatorActivity.this,id);if(!hash.equals(MeshRevision.hashIkiFile(f)))return RendererResourceGuard.blockedIki();InputStream stream;
      if(IkiSplitModel.isArchive(f)){IkiSplitModel candidate=IkiSplitModel.openForDevice(f,()->closed,home.contains("ramTier=high"));boolean adopted=false;
       try{candidate.requireDeviceBudget(home.contains("ramTier=high")&&highResources(IkiCreatorActivity.this));if(!hash.equals(MeshRevision.hashIkiFile(f)))return RendererResourceGuard.blockedIki();synchronized(IkiCreatorActivity.this){if(closed)return RendererResourceGuard.blockedIki();if(openArchive!=null)openArchive.close();openArchive=candidate;stream=candidate.descriptor();adopted=true;}}
       finally{if(!adopted)candidate.close();}}
      else stream=new FileInputStream(f);
      openModel=null;return new WebResourceResponse("application/json","UTF-8",200,"OK",Collections.singletonMap("Cache-Control","no-store"),stream);}
     String textureHash=IkiResourceRoute.textureHash(p,u.getQuery(),r.isForMainFrame());
     if(textureHash!=null){IkiSplitModel archive=openArchive;if(archive==null||closed)return RendererResourceGuard.blockedIki();return new WebResourceResponse("image/png",null,200,"OK",Collections.singletonMap("Cache-Control","no-store"),archive.texture(textureHash));}
     if(p.equals("/iki/local-layers")&&!r.isForMainFrame()){File f=stagedBundle;if(f==null||!f.isFile()||f.length()>IkiPsdImport.MAX_BUNDLE)return RendererResourceGuard.blockedIki();if(guidedToken!=null){File verified=CreatorBatchHandoff.verified(getCacheDir(),guidedToken,guidedSource);if(!verified.equals(f))return RendererResourceGuard.blockedIki();}synchronized(consumedBundles){if(closed||stagedBundle!=f||consumedBundles.size()>=4)return RendererResourceGuard.blockedIki();String token=UUID.randomUUID().toString();InputStream stream=new FileInputStream(f);consumedBundles.put(token,f);stagedBundle=null;Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-store");headers.put("X-SBR-Source",token);headers.put("X-SBR-Draft-Recovery","1");if(guidedToken!=null&&guidedArmHints!=null)headers.put("X-SBR-Arm-Hints",guidedArmHints);return new WebResourceResponse("application/json","UTF-8",200,"OK",headers,stream);}}
     String mime=IkiResourceRoute.assetMime(p,false);if(mime==null)return RendererResourceGuard.blockedIki();
     return new WebResourceResponse(mime,"UTF-8",getAssets().open(p.substring(1)));
    }catch(Exception e){return RendererResourceGuard.blockedIki();}
   }
  });
  web.setWebChromeClient(new WebChromeClient(){
   @Override public boolean onShowFileChooser(WebView v,ValueCallback<Uri[]> callback,FileChooserParams params){
    if(closed||saving||!AvatarService.editorActive(IkiCreatorActivity.this)){callback.onReceiveValue(null);return true;}
    if(chooser!=null)chooser.onReceiveValue(null);chooser=callback;
    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,params.getMode()==FileChooserParams.MODE_OPEN_MULTIPLE);
    try{startActivityForResult(i,PICK);}catch(Exception e){chooser.onReceiveValue(null);chooser=null;}return true;
   }
  });
  root.addView(web,new LinearLayout.LayoutParams(-1,0,1));StudioStyle.content(this,root,false);web.loadUrl(home);
 }
 private void setSaving(boolean value){saving=value;save.setEnabled(!value);psdButton.setEnabled(!value&&guidedToken==null);moreButton.setEnabled(!value);}
 private void confirmSave(){
  if(!LibraryStorage.enough(directory().getUsableSpace(),1)){status.setText("พื้นที่ว่างไม่พอ");return;}
  EditText declaration=new EditText(this);declaration.setHint("ระบุที่มาและสิทธิ์ที่คุณมี");
  new AlertDialog.Builder(this).setTitle("บันทึกโมเดล SBR Mesh V3 ใหม่").setMessage("ยืนยันว่าคุณมีสิทธิ์ใช้และดัดแปลงภาพต้นฉบับ · บันทึกเป็นไฟล์ใหม่ ไม่เขียนทับงานเดิม").setView(declaration).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",(d,n)->{String note=declaration.getText().toString().trim();if(note.length()<5||note.length()>2000){status.setText("ระบุสิทธิ์ 5–2000 ตัวอักษร");return;}beginSave(note);}).show();
 }
 private void beginSave(String note){
  if(saving||closed||!AvatarService.editorActive(this))return;setSaving(true);status.setText("กำลังบันทึก Mesh และ Texture · ไม่ลดคุณภาพ");
  final WebView source=web;final String parent=parentModel,hash=parentHash;
  worker.execute(()->{File dest=null;String failure=null,id=null,newHash=null;IkiSplitExport.Result snapshot=null;
   try{
    File dir=directory();dest=new File(dir,"iki-save-"+UUID.randomUUID()+".tmp");
    snapshot=IkiSplitExport.receive(source,dest,()->!closed&&!cancelled,home.contains("ramTier=high"));
    String sourceHash=null;
    if(snapshot.source!=null){synchronized(consumedBundles){File bundle=consumedBundles.get(snapshot.source);if(bundle==null)throw new IOException("Source bundle lost");sourceHash=IkiLayerBundle.retain(new File(getFilesDir(),"iki-source-v1"),bundle);}}
    else if(snapshot.parent)sourceHash=recoveredSource!=null?recoveredSource:parent==null?null:ModelLibrary.ikiSourceHash(this,parent);
    if(sourceHash!=null)IkiLayerBundle.verified(sourceDirectory(),sourceHash);
    if(guidedToken!=null)CreatorBatchHandoff.requireSource(guidedSource,sourceHash);
    id=ModelLibrary.storeIki(this,dest,note,snapshot.parent?parent:null,snapshot.parent?hash:null,sourceHash,()->!closed&&!cancelled);
    newHash=ModelLibrary.runtimeRightsHash(this,id);
   }catch(Exception|OutOfMemoryError ex){failure=ex.getMessage()==null?"บันทึกไม่สำเร็จ":ex.getMessage();}
   finally{if(dest!=null)dest.delete();}
   final String saved=id,savedHash=newHash,error=failure,token=snapshot==null?null:snapshot.token;
   runOnUiThread(()->{
    if(closed)return;
    if(error==null&&saved!=null){
     parentModel=saved;parentHash=savedHash;recoveredSource=null;
     getSharedPreferences("avatar",MODE_PRIVATE).edit().putString("model",saved).apply();
     Intent receipt=new Intent().putExtra("model",saved);if(guidedToken!=null)receipt.putExtra(CreatorBatchHandoff.TOKEN,guidedToken).putExtra(CreatorBatchHandoff.SOURCE,guidedSource).putExtra(CreatorBatchHandoff.MODEL_HASH,savedHash);
     setResult(RESULT_OK,receipt);status.setText("บันทึกเข้าคลังโมเดลแล้ว · "+saved);
     if(token!=null)web.evaluateJavascript("window.sbrIkiSplitMarkSaved("+org.json.JSONObject.quote(token)+");window.sbrIkiSplitEnd()",null);
    }else{status.setText(error==null?"บันทึกไม่สำเร็จ":error);web.evaluateJavascript("window.sbrIkiSplitEnd&&window.sbrIkiSplitEnd()",null);}
    setSaving(false);
   });
  });
 }
 private void draftTools(){
  if(saving||closed)return;
  new AlertDialog.Builder(this).setTitle("Rig Draft · ในเครื่อง")
   .setItems(recoveryAvailable?new String[]{"บันทึก Rig ที่กำลังแก้","เปิด Rig Draft ล่าสุด","ลบ Rig Draft","เก็บ Rig ที่สร้างไม่ผ่าน"}:new String[]{"บันทึก Rig ที่กำลังแก้","เปิด Rig Draft ล่าสุด","ลบ Rig Draft"},(d,i)->{
    if(saving||closed)return;
    if(i==0)new AlertDialog.Builder(this).setTitle("บันทึกฉบับร่าง?").setMessage("เก็บ Mesh, Texture, Keyform และข้อมูล Rig ปัจจุบันไว้ในเครื่อง 1 ฉบับ · แทนฉบับร่างเดิมเมื่อบันทึกสำเร็จเท่านั้น · ไม่เข้าคลังโมเดลไลฟ์").setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก", (dd,v)->beginDraft()).show();
    else if(i==1){
     if(!drafts().exists()){status.setText("ยังไม่มี Rig Draft");return;}
     new AlertDialog.Builder(this).setTitle("เปิดฉบับร่างล่าสุด?").setMessage("งานที่ยังไม่ได้บันทึกในหน้าปัจจุบันจะหายไป · เปิดจากฉบับร่างที่เก็บไว้").setNegativeButton("ยกเลิก",null).setPositiveButton("เปิด",(dd,v)->{if(!saving&&!closed){startActivity(new Intent(this,IkiCreatorActivity.class).putExtra(RESTORE_DRAFT,true));finish();}}).show();
    }else if(i==3&&recoveryAvailable)new AlertDialog.Builder(this).setTitle("เก็บ Rig ที่ยังไม่ผ่าน Mesh Quality?").setMessage("เก็บในช่อง Rig Draft เดิม · แทนฉบับเดิมเมื่อบันทึกสำเร็จ · ไม่เข้าคลังโมเดล · ต้องแก้และผ่านการตรวจอีกครั้ง").setNegativeButton("ยกเลิก",null).setPositiveButton("เก็บฉบับร่าง",(dd,v)->beginDraft(true)).show();
    else new AlertDialog.Builder(this).setTitle("ลบ Rig Draft?").setMessage("ลบเฉพาะฉบับร่าง ไม่ลบโมเดลหรือ Layer ต้นฉบับ").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(dd,v)->{try{drafts().discard();status.setText("ลบ Rig Draft แล้ว");}catch(IOException e){status.setText("ลบ Rig Draft ไม่สำเร็จ");}}).show();
   }).setNegativeButton("ปิด",null).show();
 }
 private void beginDraft(){beginDraft(false);}
 private void beginDraft(boolean recovery){
  if(saving||closed||!AvatarService.editorActive(this)||recovery&&!recoveryAvailable)return;setSaving(true);status.setText("กำลังเก็บ Rig Draft · ไม่ลดคุณภาพ");
  final WebView view=web;final String parent=parentModel,hash=parentHash,restored=recoveredSource;
  worker.execute(()->{
   File dest=null;String failure=null;String storedToken=null;
   try{
    IkiDraftStore store=drafts();dest=store.stage();
    IkiSplitExport.Result snapshot=IkiSplitExport.receiveDraft(view,dest,()->!closed&&!cancelled,home.contains("ramTier=high"),recovery);
    String sourceHash=null;
    if(snapshot.source!=null){synchronized(consumedBundles){File bundle=consumedBundles.get(snapshot.source);if(bundle==null)throw new IOException("Source bundle lost");sourceHash=IkiLayerBundle.retain(sourceDirectory(),bundle);}}
    else if(snapshot.parent)sourceHash=restored!=null?restored:parent==null?null:ModelLibrary.ikiSourceHash(this,parent);
    if(guidedToken!=null)CreatorBatchHandoff.requireSource(guidedSource,sourceHash);
    if(sourceHash!=null)IkiLayerBundle.verified(sourceDirectory(),sourceHash);
    store.commit(dest,sourceHash,snapshot.parent?parent:null,snapshot.parent?hash:null,snapshot.reviewRequired,()->!closed&&!cancelled);
    storedToken=snapshot.token;
   }catch(Exception|OutOfMemoryError e){failure=e.getMessage()==null?"บันทึกฉบับร่างไม่สำเร็จ":e.getMessage();}
   finally{if(dest!=null)dest.delete();}
   final String error=failure,token=storedToken;runOnUiThread(()->{if(closed)return;
    if(error==null&&token!=null){web.evaluateJavascript("window.sbrIkiSplitDraftStored("+org.json.JSONObject.quote(token)+");window.sbrIkiSplitEnd()",null);if(recovery)recoveryAvailable=false;}
    else web.evaluateJavascript("window.sbrIkiSplitEnd&&window.sbrIkiSplitEnd()",null);
    status.setText(error==null?"บันทึก Rig Draft แล้ว · เปิดทำต่อได้จากเมนู Rig Draft":error);setSaving(false);});
  });
 }
 @Override public void onBackPressed(){
  if(!saving||closed||SbrApplication.recoveryBlocked()){super.onBackPressed();return;}
  new AlertDialog.Builder(this).setTitle("หยุดงานและออกจาก Creator?").setMessage("งานที่กำลังนำเข้าหรือบันทึกอาจไม่เสร็จ · โมเดลที่บันทึกสำเร็จแล้วจะไม่ถูกลบ").setNegativeButton("ทำต่อ",null).setPositiveButton("หยุดและออก",(d,w)->{cancelled=true;finish();}).show();
 }
 private void openSeparationGuide(){
  new AlertDialog.Builder(this).setTitle("แยกภาพและเติมส่วนที่ถูกบัง · See-through")
   .setMessage("เปิดบริการภายนอกในเบราว์เซอร์ ไม่ส่งภาพจากแอปอัตโนมัติ\n1. เลือกภาพหน้าตรงครึ่งตัวที่มีสิทธิ์ใช้\n2. เลือกความละเอียดสูงสุดที่บริการรองรับและเหมาะกับงาน · เปิด Split arms, eyes and ears into left/right layers หากมีตัวเลือก\n3. กด Run แล้วดาวน์โหลด layered PSD\n4. กลับมาที่ SBR Creator และกดนำเข้า PSD / Layer\n\nZeroGPU มีโควต้าและคิวของผู้ให้บริการเอง ตรวจเงื่อนไขและความเป็นส่วนตัวก่อนส่งภาพ ตรวจภาพ ผม หมวก ขอบตา และความละเอียดจริงก่อน Rig · ไม่รับประกันว่าจะได้ทุกเลเยอร์หรือใช้ได้กับทุกภาพ")
   .setNegativeButton("ยกเลิก",null).setPositiveButton("เปิดเว็บไซต์",(d,w)->{
    try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://huggingface.co/spaces/24yearsold/see-through-demo")));}catch(Exception e){status.setText("เปิดเบราว์เซอร์ไม่ได้");}
   }).show();
 }
 private void pickPsd(){
  if(guidedToken!=null)return;
  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
  try{startActivityForResult(i,PSD);}catch(Exception e){status.setText("เปิดตัวเลือก PSD / Layer ไม่ได้");}
 }
 private void convertPsd(Uri uri){
  if(closed||saving||!AvatarService.editorActive(this))return;
  setSaving(true);status.setText("กำลังอ่าน PSD หรือชุด Layer · ไม่ใช้ GPU");
  worker.execute(()->{File tmp=null;String error=null;try{
   if(!psdMemoryReady())throw new IOException("หยุดนำเข้า: ยกเลิกหรือหน่วยความจำไม่พอ");
   if(!"content".equals(uri.getScheme()))throw new IOException("เลือกไฟล์จากตัวจัดการไฟล์");
   tmp=File.createTempFile("iki-import-",".tmp",getCacheDir());
   final long[] nextCheck={0};
   java.util.function.BooleanSupplier stopped=()->{
    if(cancelled||Thread.currentThread().isInterrupted())return true;
    long now=android.os.SystemClock.elapsedRealtime();
    if(now<nextCheck[0])return false;
    boolean ready=psdMemoryReady();
    nextCheck[0]=android.os.SystemClock.elapsedRealtime()+500;
    return !ready;
   };
   try(InputStream source=getContentResolver().openInputStream(uri)){
    if(source==null)throw new IOException("อ่านไฟล์ไม่ได้");
    try(BufferedInputStream in=new BufferedInputStream(source)){
     if(IkiLayerBundle.isPsd(in))IkiPsdImport.convert(in,tmp,stopped,home.contains("ramTier=high")&&psdHighResources());
     else{
      IkiLayerBundle.stagePrepared(in,tmp,()->!stopped.getAsBoolean());
     }
    }
   }
  }catch(Exception|OutOfMemoryError e){error=e.getMessage()==null?"ไฟล์ไม่รองรับหรือหน่วยความจำไม่พอ":e.getMessage();}
  final File file=tmp;final String failure=error;runOnUiThread(()->{
   if(closed||failure!=null){if(file!=null)file.delete();if(!closed){status.setText(failure);setSaving(false);}return;}
   if(stagedBundle!=null)stagedBundle.delete();stagedBundle=file;startLayerImport();
  });});
 }
 /** Keep native controls locked until the real editor transaction completes.
  * Status checks run only during an active import and only in the foreground. */
 private long importMetricTicket=-1,importMetricStart;
 private void finishImportMetric(DiagnosticLog.Outcome outcome){long ticket=importMetricTicket;importMetricTicket=-1;if(ticket>=0)DiagnosticLog.get(this).rigImport(ticket,importMetricStart,outcome);}
 private void startLayerImport(){
  if(closed||awaitingLayerImport)return;
  setSaving(true);awaitingLayerImport=true;importMetricTicket=DiagnosticLog.get(this).creatorTicket();importMetricStart=android.os.SystemClock.elapsedRealtime();
  status.setText("กำลังตรวจ Layer และสร้าง Rig · รอผลจาก Creator");
  web.evaluateJavascript("window.sbrIkiImportNativePsd?window.sbrIkiImportNativePsd():false",value->{
   if(closed)return;
   if(!"true".equals(value)){
    if(stagedBundle!=null){stagedBundle.delete();stagedBundle=null;}
    finishImportMetric(DiagnosticLog.Outcome.ERROR);awaitingLayerImport=false;setSaving(false);status.setText("Creator กำลังทำงานหรือยังไม่พร้อม");return;
   }
   scheduleImportStatus();
  });
 }
 private void scheduleImportStatus(){
  importHandler.removeCallbacks(importStatusCheck);
  if(!closed&&resumed&&awaitingLayerImport)importHandler.postDelayed(importStatusCheck,300);
 }
 private final Runnable importStatusCheck=()->{
  if(closed||!resumed||!awaitingLayerImport||web==null)return;
  web.evaluateJavascript("window.sbrIkiNativeImportStatus?window.sbrIkiNativeImportStatus():null",this::handleImportStatus);
 };
 private void handleImportStatus(String value){
  if(closed||!awaitingLayerImport)return;
  try{
   org.json.JSONObject receipt=new org.json.JSONObject(value);
   String state=receipt.getString("state");
   if(state.equals("pending")){scheduleImportStatus();return;}
   if(!state.equals("committed")&&!state.equals("rejected"))throw new IOException("Import receipt unavailable");
   String keep=receipt.isNull("source")?null:receipt.getString("source");
   String recovery=receipt.isNull("recoverySource")?null:receipt.getString("recoverySource");
   synchronized(consumedBundles){
    if(keep!=null&&!consumedBundles.containsKey(keep)||recovery!=null&&(!state.equals("rejected")||!consumedBundles.containsKey(recovery)||recovery.equals(keep)))throw new IOException("Unknown source receipt");
    recoveryAvailable=recovery!=null;
    Iterator<Map.Entry<String,File>> it=consumedBundles.entrySet().iterator();
    while(it.hasNext()){
     Map.Entry<String,File> entry=it.next();
     if(!entry.getKey().equals(keep)&&!entry.getKey().equals(recovery)){entry.getValue().delete();it.remove();}
    }
   }
   if(stagedBundle!=null){stagedBundle.delete();stagedBundle=null;}
   if(state.equals("committed")&&editorMemory!=null)editorMemory.mark(DiagnosticStore.MemoryPhase.READY);
   finishImportMetric(state.equals("committed")?DiagnosticLog.Outcome.OK:DiagnosticLog.Outcome.ERROR);
   status.setText(state.equals("committed")?"สร้าง Rig แล้ว · ตรวจภาพ Preview ก่อนบันทึก":"นำเข้าไม่สำเร็จ · "+receipt.optString("error","ตรวจชุด Layer")+(recoveryAvailable?" · เก็บฉบับร่างได้ในเมนู Rig Draft":""));
  }catch(Exception e){
   finishImportMetric(DiagnosticLog.Outcome.ERROR);
   // Uncertain receipt: retain every source file rather than guessing ownership.
   status.setText("ตรวจสอบผลการนำเข้าไม่ได้ · ดูสถานะใน Creator");
  }
  awaitingLayerImport=false;setSaving(false);
 }
 @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(SbrApplication.recoveryBlocked()||isFinishing()||closed||!AvatarService.editorActive(this))return;
  if(req==PSD&&result==RESULT_OK&&data!=null&&data.getData()!=null){convertPsd(data.getData());return;}
  if(req==PICK&&chooser!=null){
   ValueCallback<Uri[]> cb=chooser;chooser=null;Uri[] uris=null;
   if(result==RESULT_OK&&data!=null){
    android.content.ClipData clip=data.getClipData();
    if(clip!=null&&clip.getItemCount()>0&&clip.getItemCount()<=256){uris=new Uri[clip.getItemCount()];for(int n=0;n<uris.length;n++)uris[n]=clip.getItemAt(n).getUri();}
    else if(clip==null&&data.getData()!=null)uris=new Uri[]{data.getData()};
    if(uris!=null)for(Uri uri:uris)if(uri==null||!"content".equals(uri.getScheme())){uris=null;break;}
   }
   cb.onReceiveValue(uris);
  }
 }
 @Override protected void onPause(){resumed=false;importHandler.removeCallbacks(importStatusCheck);super.onPause();if(web!=null){web.evaluateJavascript("window.sbrIkiPause&&window.sbrIkiPause(true)",null);web.onPause();}}
 @Override protected void onResume(){super.onResume();resumed=true;if(web!=null){web.onResume();web.evaluateJavascript("window.sbrIkiPause&&window.sbrIkiPause(false)",null);}scheduleImportStatus();}
 @Override protected void onDestroy(){
  closed=true;cancelled=true;importHandler.removeCallbacks(importStatusCheck);finishImportMetric(DiagnosticLog.Outcome.CANCELLED);
  try{if(chooser!=null){chooser.onReceiveValue(null);chooser=null;}RendererHost.release(web);web=null;}
  finally{
   // No source deletion or UI-thread archive lock while a save retains
   // the bundle. Drain the existing authoring worker before releasing.
   worker.execute(()->{
    try{
     synchronized(this){if(openArchive!=null){try{openArchive.close();}catch(IOException ignored){}openArchive=null;}}
     synchronized(consumedBundles){for(File f:consumedBundles.values())f.delete();consumedBundles.clear();}
     if(stagedBundle!=null){stagedBundle.delete();stagedBundle=null;}
    }finally{try{if(editorMemory!=null)editorMemory.mark(DiagnosticStore.MemoryPhase.AFTER);}finally{importHandler.post(()->AvatarService.leaveEditor(this));}}
   });
   worker.shutdown();super.onDestroy();
  }
 }
}
