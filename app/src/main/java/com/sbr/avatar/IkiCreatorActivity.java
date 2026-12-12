package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.JSONTokener;

/** Offline, opt-in Iki creator; isolated from SBR mesh playback and remote commands. */
public final class IkiCreatorActivity extends Activity {
 private static final String ORIGIN="https://iki.sbr.invalid",HOME=ORIGIN+"/iki/index.html?host=android";
 private static final int PICK=301,PSD=303,SPLIT_EXPORT=304,MAX=32*1024*1024,CHUNK=24576;
 private String home=HOME;private WebView web;private TextView status;private ValueCallback<Uri[]> chooser;private Button save,psdButton;
 private File temporary;private OutputStream out;private boolean saving;private volatile boolean closed;private volatile File splitExport;private int expected,offset;private volatile File stagedBundle;private volatile boolean cancelled;private volatile String openModel,openHash;private String parentModel,parentHash;private boolean snapshotHasParent;private String snapshotSourceToken;private final Map<String,File> consumedBundles=new LinkedHashMap<>();
 private boolean highResources(){
  android.app.ActivityManager manager=getSystemService(android.app.ActivityManager.class);
  if(manager==null)return false;
  android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();manager.getMemoryInfo(mem);
  return !mem.lowMemory&&mem.totalMem>=8L*1024*1024*1024&&mem.availMem>=3L*1024*1024*1024&&manager.getMemoryClass()>=256;
 }
 /** Android handles thermal throttling. Only check memory and cancellation. */
 private boolean psdMemoryReady(){
  if(cancelled||Thread.currentThread().isInterrupted())return false;
  android.app.ActivityManager manager=getSystemService(android.app.ActivityManager.class);
  if(manager==null)return false;
  android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();manager.getMemoryInfo(mem);
  return CreatorMemoryBudget.permitImport(mem.availMem,mem.threshold,mem.lowMemory);
 }
 private File directory(){File d=new File(getFilesDir(),"models");d.mkdirs();return d;}
 private Button button(LinearLayout row,String title,Runnable action){Button b=new Button(this);b.setText(title);b.setOnClickListener(v->{if(!saving)action.run();});row.addView(b,new LinearLayout.LayoutParams(0,-2,1));return b;}
 @Override public void onCreate(Bundle state){super.onCreate(state);
  if(!BuildConfig.IKI_CREATOR_ENABLED||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){if(getIntent().getBooleanExtra("local_iki_handoff",false))new File(getCacheDir(),"iki-aligned-handoff.json").delete();finish();return;}
  try(InputStream asset=getAssets().open("iki/index.html")){}catch(IOException e){finish();return;}
  if(highResources())home=HOME+"&ramTier=high";
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
  LinearLayout tools=new LinearLayout(this);root.addView(tools);
  button(tools,"กลับ",this::finish);save=button(tools,"บันทึก",this::confirmSave);psdButton=button(tools,"นำเข้า PSD",this::pickPsd);
  LinearLayout aiTools=new LinearLayout(this);root.addView(aiTools);button(aiTools,"สร้าง Layer ด้วย AI ภายนอก",this::openSeparationGuide);
  status=new TextView(this);status.setText("พร้อมนำเข้า");root.addView(status);
  web=RendererHost.create(this);web.getSettings().setAllowContentAccess(true);web.getSettings().setBlockNetworkLoads(false);
  if(getIntent().getBooleanExtra("local_iki_handoff",false)){File handoff=new File(getCacheDir(),"iki-aligned-handoff.json");if(handoff.isFile()&&handoff.length()<=IkiPsdImport.MAX_BUNDLE)stagedBundle=handoff;}
  openModel=getIntent().getStringExtra("iki_model_id");if(openModel!=null)try{ModelLibrary.ikiFile(this,openModel);openHash=ModelLibrary.runtimeRightsHash(this,openModel);parentModel=openModel;parentHash=openHash;}catch(Exception e){openModel=null;status.setText("ไม่พบโมเดลหรือข้อมูลสิทธิ์");}
  web.setWebViewClient(new WebViewClient(){
   @Override public void onPageFinished(WebView v,String url){if(!closed&&home.equals(url)&&openModel!=null){v.evaluateJavascript("window.sbrIkiOpenNativeModel?window.sbrIkiOpenNativeModel():false",value->{if(!"true".equals(value))status.setText("เปิดโมเดลเดิมไม่ได้");});}else if(!closed&&home.equals(url)&&stagedBundle!=null){v.evaluateJavascript("window.sbrIkiImportNativePsd?window.sbrIkiImportNativePsd():false",value->{if(!"true".equals(value)){status.setText("SBR Creator ยังไม่พร้อมรับชุดเลเยอร์");}});}}
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
   @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
    Uri u=r.getUrl();String p=u.getPath();
    if("data".equals(u.getScheme()))return null;
    if(!"https".equals(u.getScheme())||!"iki.sbr.invalid".equals(u.getHost())||u.getPort()!=-1||!"GET".equals(r.getMethod())||p==null)return blocked();
    try{
     if(p.equals("/iki/local-model")&&!r.isForMainFrame()){String id=openModel,hash=openHash;if(id==null||hash==null)return blocked();File f=ModelLibrary.ikiFile(IkiCreatorActivity.this,id);if(!hash.equals(MeshRevision.hashIkiModel(new FileInputStream(f))))return blocked();InputStream stream=new FileInputStream(f);openModel=null;return new WebResourceResponse("application/json","UTF-8",200,"OK",Collections.singletonMap("Cache-Control","no-store"),stream);}
     if(p.equals("/iki/local-layers")&&!r.isForMainFrame()){File f=stagedBundle;if(f==null||!f.isFile()||f.length()>IkiPsdImport.MAX_BUNDLE)return blocked();synchronized(consumedBundles){if(consumedBundles.size()>=4)return blocked();String token=UUID.randomUUID().toString();InputStream stream=new FileInputStream(f);consumedBundles.put(token,f);stagedBundle=null;Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-store");headers.put("X-SBR-Source",token);return new WebResourceResponse("application/json","UTF-8",200,"OK",headers,stream);}}
     if(!p.equals("/iki/index.html")&&!p.matches("/iki/assets/[a-zA-Z0-9_.-]+\\.(js|css)"))return blocked();
     String mime=p.endsWith(".js")?"application/javascript":p.endsWith(".css")?"text/css":"text/html";
     return new WebResourceResponse(mime,"UTF-8",getAssets().open(p.substring(1)));
    }catch(Exception e){return blocked();}
   }
  });
  web.setWebChromeClient(new WebChromeClient(){
   @Override public boolean onShowFileChooser(WebView v,ValueCallback<Uri[]> callback,FileChooserParams params){
    if(chooser!=null)chooser.onReceiveValue(null);chooser=callback;
    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,params.getMode()==FileChooserParams.MODE_OPEN_MULTIPLE);
    try{startActivityForResult(i,PICK);}catch(Exception e){chooser.onReceiveValue(null);chooser=null;}return true;
   }
  });
  root.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);web.loadUrl(home);
 }
 private static WebResourceResponse blocked(){return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
 private void setSaving(boolean value){saving=value;save.setEnabled(!value);psdButton.setEnabled(!value);}
 private void confirmSave(){
  if(!LibraryStorage.enough(directory().getUsableSpace(),1)){status.setText("พื้นที่ว่างไม่พอ");return;}
  EditText declaration=new EditText(this);declaration.setHint("ระบุที่มาและสิทธิ์ที่คุณมี");
  new AlertDialog.Builder(this).setTitle("บันทึกโมเดล SBR Mesh V3 ใหม่").setMessage("ยืนยันว่าคุณมีสิทธิ์ใช้และดัดแปลงภาพต้นฉบับ · บันทึกเป็นไฟล์ใหม่ ไม่เขียนทับงานเดิม").setView(declaration).setNegativeButton("ยกเลิก",null).setNeutralButton("ส่งออกแพ็ก",(d,n)->{String note=declaration.getText().toString().trim();if(note.length()<5||note.length()>2000){status.setText("ระบุสิทธิ์ 5–2000 ตัวอักษร");return;}beginSplitExport();}).setPositiveButton("บันทึก",(d,n)->{String note=declaration.getText().toString().trim();if(note.length()<5||note.length()>2000){status.setText("ระบุสิทธิ์ 5–2000 ตัวอักษร");return;}beginSave(note);}).show();
 }
 // Explicit portable export only; the current library still stores legacy JSON.
 private void beginSplitExport(){
  if(saving||closed)return;setSaving(true);status.setText("กำลังจัดแพ็ก Mesh และ Texture · ไม่ลดคุณภาพ");
  final WebView source=web;
  new Thread(()->{File dest=null;String failure=null;
   try{
    File dir=new File(getCacheDir(),"iki-exports");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("สร้างพื้นที่ส่งออกไม่ได้");
    dest=new File(dir,"split-"+UUID.randomUUID()+".zip");
    IkiSplitExport.receive(source,dest,()->!closed&&!cancelled);
   }catch(Exception|OutOfMemoryError e){failure=e.getMessage()==null?"ส่งออกแพ็กไม่สำเร็จ":e.getMessage();}
   final File staged=dest;final String error=failure;
   runOnUiThread(()->{
    if(closed||error!=null){if(staged!=null)staged.delete();if(!closed){setSaving(false);status.setText(error);}return;}
    splitExport=staged;
    try{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"SBR Avatar - split.zip");startActivityForResult(i,SPLIT_EXPORT);}
    catch(Exception e){staged.delete();splitExport=null;setSaving(false);status.setText("เปิดหน้าบันทึกแพ็กไม่ได้");}
   });
  },"IkiSplitExport").start();
 }
 private void copySplitExport(Uri uri){
  final File file=splitExport;splitExport=null;
  if(file==null){setSaving(false);status.setText("ไม่พบแพ็กส่งออก");return;}
  status.setText("กำลังเขียนแพ็กลงไฟล์ที่เลือก");
  new Thread(()->{String failure=null;
   try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
    if(out==null)throw new IOException("เปิดไฟล์ปลายทางไม่ได้");
    byte[] buffer=new byte[65536];long total=0;int n;
    while((n=in.read(buffer))!=-1){if(closed||cancelled)throw new InterruptedIOException("ยกเลิก");out.write(buffer,0,n);total+=n;}
    if(total!=file.length())throw new IOException("ขนาดส่งออกไม่ตรงกัน");out.flush();
   }catch(Exception e){failure=e.getMessage()==null?"ส่งออกไม่สำเร็จ":e.getMessage();}
   finally{file.delete();}
   final String error=failure;runOnUiThread(()->{if(!closed){setSaving(false);status.setText(error==null?"ส่งออกแพ็กสำเร็จ · ยังไม่ใช่โมเดลในคลังหลัก":error+" · ไฟล์ปลายทางอาจไม่สมบูรณ์");}});
  },"IkiSplitCopy").start();
 }
 private void beginSave(String note){
  if(saving||closed)return;setSaving(true);status.setText("กำลังอ่านโมเดลที่ตรวจแล้ว");
  web.evaluateJavascript("window.sbrIkiExportBegin?window.sbrIkiExportBegin():0",value->{
   if(closed)return;try{expected=Integer.parseInt(value);if(expected<1||expected>MAX||!LibraryStorage.enough(directory().getUsableSpace(),expected))throw new IOException("ไม่มีโมเดลพร้อมบันทึก หรือพื้นที่ไม่พอ");offset=0;temporary=File.createTempFile("iki-",".tmp",directory());out=new FileOutputStream(temporary);web.evaluateJavascript("window.sbrIkiExportHasParent?window.sbrIkiExportHasParent():false",parent->{if(closed||!saving)return;snapshotHasParent="true".equals(parent)&&parentModel!=null;web.evaluateJavascript("window.sbrIkiExportSourceToken?window.sbrIkiExportSourceToken():null",token->{if(closed||!saving)return;try{Object parsed=new JSONTokener(token).nextValue();snapshotSourceToken=parsed instanceof String?(String)parsed:null;pull(note);}catch(Exception e){abort("Source token invalid");}});});}catch(Exception e){abort(e.getMessage());}
  });
 }
 private void pull(String note){
  if(closed||!saving)return;
  if(offset==expected){finishSave(note);return;}
  final int count=Math.min(CHUNK,expected-offset);
  web.evaluateJavascript("window.sbrIkiExportChunk("+offset+","+count+")",value->{
   if(closed||!saving)return;
   try{Object parsed=new JSONTokener(value).nextValue();if(!(parsed instanceof String))throw new IOException("Export interrupted");byte[] bytes=android.util.Base64.decode((String)parsed,android.util.Base64.DEFAULT);if(bytes.length!=count)throw new IOException("Export length mismatch");out.write(bytes);offset+=count;pull(note);}catch(Exception e){abort("บันทึกไม่สำเร็จ: "+e.getMessage());}
  });
 }
 private void finishSave(String note){
  try{
   out.close();out=null;if(temporary.length()!=expected)throw new IOException("Export length mismatch");
   String sourceHash=null;if(snapshotSourceToken!=null){synchronized(consumedBundles){File source=consumedBundles.get(snapshotSourceToken);if(source==null)throw new IOException("Source bundle lost");sourceHash=IkiLayerBundle.retain(new File(getFilesDir(),"iki-source-v1"),source);}}else if(snapshotHasParent)sourceHash=ModelLibrary.ikiSourceHash(this,parentModel);
   String id=ModelLibrary.storeIki(this,temporary,note,snapshotHasParent?parentModel:null,snapshotHasParent?parentHash:null,sourceHash);temporary=null;
   parentModel=id;parentHash=ModelLibrary.runtimeRightsHash(this,id);
   getSharedPreferences("avatar",MODE_PRIVATE).edit().putString("model",id).apply();
   setResult(RESULT_OK,new Intent().putExtra("model",id));status.setText("บันทึกเข้าคลังโมเดลหลักแล้ว · "+id);setSaving(false);web.evaluateJavascript("window.sbrIkiMarkSaved&&window.sbrIkiMarkSaved();window.sbrIkiExportEnd()",null);
  }catch(Exception e){abort("บันทึกไม่สำเร็จ: "+e.getMessage());}
 }
 private void abort(String message){try{if(out!=null)out.close();}catch(IOException ignored){}out=null;if(temporary!=null)temporary.delete();temporary=null;if(!closed&&web!=null){web.evaluateJavascript("window.sbrIkiExportEnd&&window.sbrIkiExportEnd()",null);setSaving(false);status.setText(message==null?"บันทึกไม่สำเร็จ":message);}}
 private void openSeparationGuide(){
  new AlertDialog.Builder(this).setTitle("แยกภาพและเติมส่วนที่ถูกบัง · See-through")
   .setMessage("เปิดบริการภายนอกในเบราว์เซอร์ ไม่ส่งภาพจากแอปอัตโนมัติ\n1. เลือกภาพหน้าตรงครึ่งตัวที่มีสิทธิ์ใช้\n2. เลือก Resolution 768 และเปิด Split arms, eyes and ears into left/right layers (จำเป็นสำหรับแยกตาและผม)\n3. กด Run แล้วดาวน์โหลด layered PSD\n4. กลับมาที่ Iki และกดนำเข้า PSD\n\nZeroGPU มีโควต้าและคิวของผู้ให้บริการเอง ตรวจเงื่อนไขและความเป็นส่วนตัวก่อนส่งภาพ ไม่รับประกันว่าจะได้ทุกเลเยอร์หรือใช้ได้กับทุกภาพ")
   .setNegativeButton("ยกเลิก",null).setPositiveButton("เปิดเว็บไซต์",(d,w)->{
    try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://huggingface.co/spaces/24yearsold/see-through-demo")));}catch(Exception e){status.setText("เปิดเบราว์เซอร์ไม่ได้");}
   }).show();
 }
 private void pickPsd(){
  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
  try{startActivityForResult(i,PSD);}catch(Exception e){status.setText("เปิดตัวเลือก PSD ไม่ได้");}
 }
 private void convertPsd(Uri uri){
  setSaving(true);status.setText("กำลังอ่าน PSD ทีละเลเยอร์ · ไม่ใช้ GPU");
  new Thread(()->{File tmp=null;String error=null;try{
   if(!psdMemoryReady())throw new IOException("หยุดนำเข้า: ยกเลิกหรือหน่วยความจำไม่พอ");
   tmp=File.createTempFile("iki-psd-",".tmp",getCacheDir());
   final long[] nextCheck={0};
   IkiPsdImport.convert(getContentResolver().openInputStream(uri),tmp,()->{
    if(cancelled||Thread.currentThread().isInterrupted())return true;
    long now=android.os.SystemClock.elapsedRealtime();
    if(now<nextCheck[0])return false;
    boolean ready=psdMemoryReady();
    nextCheck[0]=android.os.SystemClock.elapsedRealtime()+500;
    return !ready;
   },home.contains("ramTier=high")&&highResources());
  }catch(Exception|OutOfMemoryError e){error=e.getMessage()==null?"PSD ไม่รองรับหรือหน่วยความจำไม่พอ":e.getMessage();}
  final File file=tmp;final String failure=error;runOnUiThread(()->{
   if(closed||failure!=null){if(file!=null)file.delete();if(!closed){status.setText(failure);setSaving(false);}return;}
   if(stagedBundle!=null)stagedBundle.delete();stagedBundle=file;status.setText("PSD แปลงแล้ว · ดูผล Rig ด้านล่าง");
   web.evaluateJavascript("window.sbrIkiImportNativePsd?window.sbrIkiImportNativePsd():false",value->{if(!"true".equals(value)&&stagedBundle!=null){stagedBundle.delete();stagedBundle=null;status.setText("Creator กำลังทำงานหรือยังไม่พร้อม");}if(!closed)setSaving(false);});
  });}).start();
 }
 @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);
  if(req==SPLIT_EXPORT){
   if(result==RESULT_OK&&data!=null&&data.getData()!=null){copySplitExport(data.getData());}
   else{if(splitExport!=null)splitExport.delete();splitExport=null;setSaving(false);status.setText("ยกเลิกส่งออกแพ็ก");}
   return;
  }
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
 @Override protected void onPause(){super.onPause();if(web!=null){web.evaluateJavascript("window.sbrIkiPause&&window.sbrIkiPause(true)",null);web.onPause();}}
 @Override protected void onResume(){super.onResume();if(web!=null){web.onResume();web.evaluateJavascript("window.sbrIkiPause&&window.sbrIkiPause(false)",null);}}
 @Override protected void onDestroy(){closed=true;cancelled=true;if(splitExport!=null){splitExport.delete();splitExport=null;}synchronized(consumedBundles){for(File f:consumedBundles.values())f.delete();consumedBundles.clear();}if(stagedBundle!=null){stagedBundle.delete();stagedBundle=null;}if(chooser!=null){chooser.onReceiveValue(null);chooser=null;}abort("");RendererHost.release(web);web=null;super.onDestroy();}
}
