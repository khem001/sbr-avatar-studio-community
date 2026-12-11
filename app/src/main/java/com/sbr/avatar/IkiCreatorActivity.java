package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import org.json.JSONTokener;

/** Offline, opt-in Iki creator; isolated from SBR mesh playback and remote commands. */
public final class IkiCreatorActivity extends Activity {
 private static final String ORIGIN="https://iki.sbr.invalid",HOME=ORIGIN+"/iki/index.html?host=android";
 private static final int PICK=301,EXPORT=302,PSD=303,MAX=32*1024*1024,CHUNK=24576;
 private WebView web;private TextView status;private ValueCallback<Uri[]> chooser;private Button save,library,export;
 private File selected,temporary;private OutputStream out;private boolean saving,closed;private int expected,offset;private volatile File opened,stagedBundle;private volatile boolean cancelled;
 private File directory(){File d=new File(getFilesDir(),"models");d.mkdirs();return d;}
 private File[] models(){java.util.List<File> list=new ArrayList<>();for(String id:ModelLibrary.ids(this))if(ModelLibrary.iki(id))try{list.add(ModelLibrary.ikiFile(this,id));}catch(IOException ignored){}return list.toArray(new File[0]);}
 private Button button(LinearLayout row,String title,Runnable action){Button b=new Button(this);b.setText(title);b.setOnClickListener(v->{if(!saving)action.run();});row.addView(b,new LinearLayout.LayoutParams(0,-2,1));return b;}
 @Override public void onCreate(Bundle state){super.onCreate(state);
  if(!BuildConfig.IKI_CREATOR_ENABLED||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){finish();return;}
  try(InputStream asset=getAssets().open("iki/index.html")){}catch(IOException e){finish();return;}
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
  LinearLayout tools=new LinearLayout(this);root.addView(tools);
  button(tools,"กลับ",this::finish);save=button(tools,"บันทึก",this::confirmSave);library=button(tools,"นำเข้า PSD",this::pickPsd);export=button(tools,"ส่งออก",this::exportSelected);export.setEnabled(false);
  status=new TextView(this);status.setText("Iki · สร้างจาก PSD / Layer ในเครื่อง · GPU ภายนอกเท่านั้น");root.addView(status);
  web=RendererHost.create(this);web.getSettings().setAllowContentAccess(true);web.getSettings().setBlockNetworkLoads(false);
  if(getIntent().getBooleanExtra("local_iki_handoff",false)){File handoff=new File(getCacheDir(),"iki-aligned-handoff.json");if(handoff.isFile()&&handoff.length()<=IkiPsdImport.MAX_BUNDLE)stagedBundle=handoff;}
  web.setWebViewClient(new WebViewClient(){
   @Override public void onPageFinished(WebView v,String url){if(!closed&&HOME.equals(url)&&stagedBundle!=null){v.evaluateJavascript("window.sbrIkiImportNativePsd?window.sbrIkiImportNativePsd():false",value->{if(!"true".equals(value)){status.setText("Iki Creator ยังไม่พร้อมรับชุดเลเยอร์");}});}}
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
   @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
    Uri u=r.getUrl();String p=u.getPath();
    if("data".equals(u.getScheme()))return null;
    if(!"https".equals(u.getScheme())||!"iki.sbr.invalid".equals(u.getHost())||u.getPort()!=-1||!"GET".equals(r.getMethod())||p==null)return blocked();
    try{
     if(p.equals("/iki/local-layers")&&!r.isForMainFrame()){File f=stagedBundle;if(f==null||!f.isFile()||f.length()>IkiPsdImport.MAX_BUNDLE)return blocked();InputStream stream=new FileInputStream(f);stagedBundle=null;f.delete();return new WebResourceResponse("application/json","UTF-8",200,"OK",Collections.singletonMap("Cache-Control","no-store"),stream);}
     if(p.equals("/iki/local-model")){File f=opened;if(f==null||!f.isFile()||f.length()>MAX)return blocked();IkiRuntimeRenderer.verify(IkiCreatorActivity.this,f.getName(),f);return new WebResourceResponse("application/json","UTF-8",200,"OK",Collections.singletonMap("Cache-Control","no-store"),new FileInputStream(f));}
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
  root.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);web.loadUrl(HOME);
 }
 private static WebResourceResponse blocked(){return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
 private void setSaving(boolean value){saving=value;save.setEnabled(!value);library.setEnabled(!value);export.setEnabled(!value&&selected!=null);}
 private void confirmSave(){
  if(ModelLibrary.ids(this).stream().filter(ModelLibrary::custom).count()>=20){status.setText("คลัง Iki เต็ม (20 โมเดล) · ส่งออกและจัดการก่อน");return;}
  EditText declaration=new EditText(this);declaration.setHint("ระบุที่มาและสิทธิ์ที่คุณมี");
  new AlertDialog.Builder(this).setTitle("บันทึกโมเดล Iki ใหม่").setMessage("ยืนยันว่าคุณมีสิทธิ์ใช้และดัดแปลงภาพต้นฉบับ · บันทึกเป็นไฟล์ใหม่ ไม่เขียนทับงานเดิม").setView(declaration).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",(d,n)->{String note=declaration.getText().toString().trim();if(note.length()<5||note.length()>2000){status.setText("ระบุสิทธิ์ 5–2000 ตัวอักษร");return;}beginSave(note);}).show();
 }
 private void beginSave(String note){
  if(saving||closed)return;setSaving(true);status.setText("กำลังอ่านโมเดลที่ตรวจแล้ว");
  web.evaluateJavascript("window.sbrIkiExportBegin?window.sbrIkiExportBegin():0",value->{
   if(closed)return;try{expected=Integer.parseInt(value);if(expected<1||expected>MAX||directory().getUsableSpace()<MAX*2L)throw new IOException("ไม่มีโมเดลพร้อมบันทึก หรือพื้นที่ไม่พอ");offset=0;temporary=File.createTempFile("iki-",".tmp",directory());out=new FileOutputStream(temporary);pull(note);}catch(Exception e){abort(e.getMessage());}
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
  File dest=null;try{
   out.close();out=null;if(temporary.length()!=expected)throw new IOException("Export length mismatch");
   String id=ModelLibrary.storeIki(this,temporary,note);temporary=null;
   selected=ModelLibrary.ikiFile(this,id);getSharedPreferences("avatar",MODE_PRIVATE).edit().putString("model",id).apply();
   setResult(RESULT_OK,new Intent().putExtra("model",id));status.setText("บันทึกเข้าคลังโมเดลหลักแล้ว · "+id);setSaving(false);web.evaluateJavascript("window.sbrIkiExportEnd()",null);
  }catch(Exception e){if(dest!=null)dest.delete();abort("บันทึกไม่สำเร็จ: "+e.getMessage());}
 }
 private void abort(String message){try{if(out!=null)out.close();}catch(IOException ignored){}out=null;if(temporary!=null)temporary.delete();temporary=null;if(!closed&&web!=null){web.evaluateJavascript("window.sbrIkiExportEnd&&window.sbrIkiExportEnd()",null);setSaving(false);status.setText(message==null?"บันทึกไม่สำเร็จ":message);}}
 private void pickPsd(){
  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
  try{startActivityForResult(i,PSD);}catch(Exception e){status.setText("เปิดตัวเลือก PSD ไม่ได้");}
 }
 private void convertPsd(Uri uri){
  setSaving(true);status.setText("กำลังอ่าน PSD ทีละเลเยอร์ · ไม่ใช้ GPU");
  new Thread(()->{File tmp=null;String error=null;try{
   tmp=File.createTempFile("iki-psd-",".tmp",getCacheDir());IkiPsdImport.convert(getContentResolver().openInputStream(uri),tmp,()->cancelled);
  }catch(Exception|OutOfMemoryError e){error=e.getMessage()==null?"PSD ไม่รองรับหรือหน่วยความจำไม่พอ":e.getMessage();}
  final File file=tmp;final String failure=error;runOnUiThread(()->{
   if(closed||failure!=null){if(file!=null)file.delete();if(!closed){status.setText(failure);setSaving(false);}return;}
   if(stagedBundle!=null)stagedBundle.delete();stagedBundle=file;status.setText("PSD แปลงแล้ว · ดูผล Rig ด้านล่าง");
   web.evaluateJavascript("window.sbrIkiImportNativePsd?window.sbrIkiImportNativePsd():false",value->{if(!"true".equals(value)&&stagedBundle!=null){stagedBundle.delete();stagedBundle=null;status.setText("Creator กำลังทำงานหรือยังไม่พร้อม");}if(!closed)setSaving(false);});
  });}).start();
 }
 private void showLibrary(){
  File[] all=models();if(all.length==0){status.setText("ยังไม่มีโมเดล Iki ที่บันทึก");return;}
  String[] labels=new String[all.length];for(int i=0;i<all.length;i++)labels[i]=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT).format(new Date(all[i].lastModified()))+" · "+ModelLibrary.label(all[i].getName());
  new AlertDialog.Builder(this).setTitle("โมเดล Iki ในเครื่อง").setItems(labels,(d,n)->{
   File f=all[n];new AlertDialog.Builder(this).setTitle(labels[n]).setItems(new String[]{"เปิด Preview","ส่งออกไฟล์","ลบสำเนานี้"},(x,k)->{
    if(k==0){opened=f;selected=f;export.setEnabled(true);web.evaluateJavascript("window.sbrIkiOpenLocal()",null);}
    if(k==1){selected=f;exportSelected();}
    if(k==2)new AlertDialog.Builder(this).setMessage("ลบสำเนานี้เท่านั้น?").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(y,z)->{try{if(ModelLibrary.delete(this,f.getName())){if(f.equals(selected))selected=null;if(f.equals(opened))opened=null;export.setEnabled(selected!=null);}}catch(Exception e){status.setText("ลบโมเดลไม่ได้");}}).show();
   }).show();
  }).show();
 }
 private void exportSelected(){if(selected==null||!selected.isFile())return;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"sbr-avatar.iki");startActivityForResult(i,EXPORT);}
 @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);
  if(req==PSD&&result==RESULT_OK&&data!=null&&data.getData()!=null){convertPsd(data.getData());return;}
  if(req==PICK&&chooser!=null){ValueCallback<Uri[]> cb=chooser;chooser=null;Uri[] uris=WebChromeClient.FileChooserParams.parseResult(result,data);if(uris!=null){for(Uri uri:uris){if(!"content".equals(uri.getScheme())){uris=null;break;}}}cb.onReceiveValue(uris);}
  if(req==EXPORT&&result==RESULT_OK&&data!=null&&data.getData()!=null&&selected!=null){File src=selected;Uri uri=data.getData();setSaving(true);new Thread(()->{String message="ส่งออกสำเร็จ";try(InputStream in=new FileInputStream(src);OutputStream target=getContentResolver().openOutputStream(uri,"wt")){if(target==null)throw new IOException("Cannot open destination");byte[] b=new byte[8192];int n;long total=0;while((n=in.read(b))!=-1){total+=n;if(total>MAX)throw new IOException("Size budget");target.write(b,0,n);}}catch(Exception e){message="ส่งออกไม่สำเร็จ";}String finalMessage=message;runOnUiThread(()->{if(!closed){status.setText(finalMessage);setSaving(false);}});}).start();}
 }
 @Override protected void onPause(){super.onPause();if(web!=null)web.onPause();}
 @Override protected void onResume(){super.onResume();if(web!=null)web.onResume();}
 @Override protected void onDestroy(){closed=true;cancelled=true;if(stagedBundle!=null){stagedBundle.delete();stagedBundle=null;}if(chooser!=null){chooser.onReceiveValue(null);chooser=null;}abort("");RendererHost.release(web);web=null;super.onDestroy();}
}
