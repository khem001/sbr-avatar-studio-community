package com.sbr.avatar;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.Intent;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import android.os.Bundle;
import android.view.*;
import android.webkit.*;
import android.widget.*;

/** First on-device presentation probe. Never captures a screen or attaches a native bridge. */
public final class PresentationLiveActivity extends Activity {
 private FrameLayout root,stage,panels;
 private View slidePanel;
 private ImageView frameImage,logoImage;
 private SeekBar frameX,frameY,frameSize;
 private LinearLayout composition,editorBar;
 private TextView captionView;
 private SceneEditor editor;
 private boolean editing;
 private int editorMode;
 private static final int EDIT_LOGO=0,EDIT_FRAME=1,EDIT_AVATAR=2,EDIT_CAPTION=3;
 private TextView frameLabel,logoLabel;
 private Uri frameUri,logoUri,pdfUri;
 private Spinner sourceChoice;
 private TextView pdfLabel;
 private PresentationPdf pdfView;
 private SeekBar logoX,logoY,logoSize,captionSize;
 private Spinner captionPosition,captionColor;
 private CheckBox logoAbove;
 private EditText templateName;
 private final ExecutorService imageWorker=Executors.newSingleThreadExecutor();
 private boolean preparing;
 private static final int PICK_FRAME=711,PICK_LOGO=712,PICK_PDF=716;
 private static final String TEMPLATE_PREFIX="presentationTemplate:";
 private FrameLayout avatarPanel;
 private WebView avatar;
 private TextView avatarNotice;
 private Spinner avatarSide;
 private SeekBar avatarWidth;
 private CheckBox showAvatar,cameraTracking;
 private Spinner voiceMode;
 private AvatarService.PresentationTarget liveTarget;
 private boolean resumed,sourceFailed,previewLoaded,previewReady;
 private int previewEpoch;
 private long previewStart;
 private final android.os.Handler previewHandler=new android.os.Handler(android.os.Looper.getMainLooper());
 private final Runnable previewProbe=()->verifyAvatar(avatar,previewEpoch);
 private android.content.SharedPreferences prefs;
 private String model;
 private int panelPercent;
 private boolean panelLeft;
 private LinearLayout setup;
 private EditText link,title;
 private Spinner aspect;
 private CheckBox frame;
 private TextView notice;
 private WebView browser;
 private String source;
 private boolean presenting;
 private volatile boolean closed;
 private int dp(int n){return StudioStyle.dp(this,n);}
 private TextView label(String text){TextView v=new TextView(this);v.setText(text);v.setTextColor(StudioLayout.INK);v.setTextSize(14);return v;}
 @Override public void onCreate(Bundle state){
  super.onCreate(state);if(SbrApplication.redirectIfRecovery(this))return;
  prefs=getSharedPreferences("avatar",MODE_PRIVATE);model=getIntent().getStringExtra("model");
  if(!ModelLibrary.iki(model)||!ModelLibrary.ids(this).contains(model))model="";
  root=new FrameLayout(this){
   @Override protected void onMeasure(int ws,int hs){
    if(stage!=null&&MeasureSpec.getMode(ws)==MeasureSpec.EXACTLY&&MeasureSpec.getMode(hs)==MeasureSpec.EXACTLY){
     int w=Math.max(0,MeasureSpec.getSize(ws)-getPaddingLeft()-getPaddingRight()),h=Math.max(0,MeasureSpec.getSize(hs)-getPaddingTop()-getPaddingBottom());
     int[] size=StreamGeometry.presentationStage(w,h,aspect.getSelectedItemPosition(),editing?dp(64):0);
     FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)stage.getLayoutParams();lp.width=size[0];lp.height=size[1];lp.topMargin=size[2];
    }
    super.onMeasure(ws,hs);
   }
  };root.setBackgroundColor(StudioLayout.DARK_BG);
  ScrollView scroll=new ScrollView(this);setup=new LinearLayout(this);setup.setOrientation(LinearLayout.VERTICAL);setup.setPadding(dp(20),dp(20),dp(20),dp(20));setup.setBackgroundColor(StudioLayout.BG);
  scroll.addView(setup);root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
  TextView heading=label("Presentation Live");StudioStyle.title(heading);setup.addView(heading);
  sourceChoice=choice("แหล่งสไลด์",new String[]{"Canva · View link","PDF · ในเครื่อง"});
  setup.addView(label("Canva ใช้ลิงก์ View หรือ Embed ที่คุณมีสิทธิ์ดู · ไม่เปลี่ยนสิทธิ์แชร์งาน"));
  link=new EditText(this);link.setSingleLine(true);link.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);link.setHint("https://www.canva.com/design/…/view");link.setSaveEnabled(false);setup.addView(link);
  pdfLabel=label("PDF: ไม่ได้เลือก");setup.addView(pdfLabel);
  button("เลือกไฟล์ PDF",()->pick(PICK_PDF));button("นำ PDF ออก",()->{pdfUri=null;pdfLabel.setText("PDF: ไม่ได้เลือก");});
  setup.addView(label("PDF ใช้ไฟล์ในเครื่องที่เชื่อถือได้ · แตะซ้าย/ขวา หรือปัดเพื่อเปลี่ยนหน้า · ใช้ลูกศร / Page Up / Page Down ได้"));
  title=new EditText(this);title.setSingleLine(true);title.setHint("ชื่อหัวข้อ (ไม่บังคับ)");title.setSaveEnabled(false);setup.addView(title);
  aspect=new Spinner(this);aspect.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"16:9","3:2","เต็มพื้นที่หน้าจอ"}));setup.addView(aspect);aspect.setSelection(StreamGeometry.clamp(prefs.getInt("presentationAspect",0),0,2));
  frame=new CheckBox(this);frame.setText("แสดงกรอบสีม่วง");frame.setChecked(prefs.getBoolean("presentationFrame",true));setup.addView(frame);
  showAvatar=new CheckBox(this);showAvatar.setText("แสดงตัวละครตัวอย่าง · "+ModelLibrary.label(model));showAvatar.setEnabled(!model.isEmpty());showAvatar.setChecked(!model.isEmpty()&&prefs.getBoolean("presentationAvatar",true));setup.addView(showAvatar);
  cameraTracking=new CheckBox(this);cameraTracking.setText("จับใบหน้าด้วยกล้องหน้าเมื่อเริ่มนำเสนอ");setup.addView(cameraTracking);
  voiceMode=choice("เสียงระหว่างนำเสนอ",new String[]{"ไม่เปิดเสียง AI","เสียง AI · ฟังส่วนตัว","เสียง AI · อนุญาตจับเสียงสำหรับ Screen Share"});
  setup.addView(label("เลือกเสียงจากโมเดลที่ตั้งไว้ใน Studio · ไม่ใช่ไมค์เสมือนของ Discord · หยุดไมค์ Discord หากทดสอบเสียง AI เพื่อหลีกเลี่ยงการแย่งไมค์"));
  avatarSide=new Spinner(this);avatarSide.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"ขวา","ซ้าย"}));avatarSide.setSelection(prefs.getBoolean("presentationLeft",false)?1:0);setup.addView(avatarSide);
  TextView widthLabel=label("พื้นที่ตัวละคร");setup.addView(widthLabel);avatarWidth=new SeekBar(this);avatarWidth.setMax(25);avatarWidth.setProgress(StreamGeometry.clamp(prefs.getInt("presentationPercent",20),15,40)-15);setup.addView(avatarWidth);
  widthLabel.setText("พื้นที่ตัวละคร "+(avatarWidth.getProgress()+15)+"%");avatarWidth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int n,boolean user){widthLabel.setText("พื้นที่ตัวละคร "+(n+15)+"%");}});
  frameLabel=label("กรอบ PNG: ไม่ได้เลือก");setup.addView(frameLabel);
  button("เลือกกรอบ PNG",()->pick(PICK_FRAME));button("นำกรอบ PNG ออก",()->{frameUri=null;assetLabels();});
  frameX=slider("ตำแหน่งกรอบ X (%)",0,100,50);frameY=slider("ตำแหน่งกรอบ Y (%)",0,100,50);frameSize=slider("ขนาดกรอบ (%)",50,100,100);
  logoLabel=label("โลโก้ PNG: ไม่ได้เลือก");setup.addView(logoLabel);
  button("เลือกโลโก้ PNG",()->pick(PICK_LOGO));button("นำโลโก้ออก",()->{logoUri=null;assetLabels();});
  logoX=slider("ตำแหน่งโลโก้ X (%)",0,100,100);logoY=slider("ตำแหน่งโลโก้ Y (%)",0,100,0);logoSize=slider("ความกว้างโลโก้ (%)",5,35,12);
  logoAbove=new CheckBox(this);logoAbove.setText("โลโก้อยู่เหนือกรอบ PNG");logoAbove.setChecked(true);setup.addView(logoAbove);
  captionPosition=choice("ตำแหน่งหัวข้อ",new String[]{"ด้านล่าง","ด้านบน"});
  captionColor=choice("สีข้อความ",new String[]{"ขาว","ครีม","ม่วงอ่อน"});
  captionSize=slider("ขนาดข้อความ",12,32,16);
  templateName=new EditText(this);templateName.setSingleLine(true);templateName.setHint("ชื่อ Template");setup.addView(templateName);
  button("บันทึก Template",this::saveTemplate);button("เปิด / ลบ Template",this::chooseTemplate);
  button("จัดฉากจาก Preview (ลาก / ปรับขนาด)",()->open(true));
  Button start=new Button(this);start.setText("เปิดหน้าจอนำเสนอ");StudioStyle.button(start,true);setup.addView(start);start.setOnClickListener(v->open(false));
  setup.addView(label("แชร์หน้าจอผ่าน Discord ด้วยตนเอง · โหมดจัดฉากไม่เปิดกล้องหรือไมค์ · กด Back เพื่อหยุดฉาก"));

  StudioStyle.content(this,root,false);
 }
 private void button(String name,Runnable run){Button b=new Button(this);b.setText(name);StudioStyle.button(b,false);setup.addView(b);b.setOnClickListener(v->{if(!preparing&&!presenting)run.run();});}
 private Spinner choice(String name,String[] options){setup.addView(label(name));Spinner s=new Spinner(this);s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));setup.addView(s);return s;}
 private SeekBar slider(String name,int min,int max,int initial){
  TextView l=label(name+" "+initial);setup.addView(l);SeekBar s=new SeekBar(this);s.setMax(max-min);s.setProgress(initial-min);setup.addView(s);
  s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int n,boolean user){l.setText(name+" "+(n+min));}});return s;
 }
 private void pick(int request){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(request==PICK_PDF?"application/pdf":"image/png");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|(request==PICK_PDF?0:Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION));try{startActivityForResult(i,request);}catch(android.content.ActivityNotFoundException e){toast("ไม่พบตัวเลือกไฟล์");}}
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);if(closed||root==null||result!=RESULT_OK||data==null||(request!=PICK_FRAME&&request!=PICK_LOGO&&request!=PICK_PDF))return;
  Uri u=data.getData();if(u==null||!"content".equals(u.getScheme()))return;
  if(request==PICK_PDF){pdfUri=u;pdfLabel.setText("PDF: เลือกแล้ว");sourceChoice.setSelection(1);return;}
  try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
  catch(SecurityException e){toast("แหล่งไฟล์นี้ไม่รองรับการเก็บสิทธิ์สำหรับ Template");return;}
  if(request==PICK_FRAME)frameUri=u;else logoUri=u;assetLabels();
 }
 private void assetLabels(){frameLabel.setText(frameUri==null?"กรอบ PNG: ไม่ได้เลือก":"กรอบ PNG: เลือกแล้ว");logoLabel.setText(logoUri==null?"โลโก้ PNG: ไม่ได้เลือก":"โลโก้ PNG: เลือกแล้ว");}
 private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
 private String templateKey(String name){return TEMPLATE_PREFIX+name;}
 private void saveTemplate(){
  String name=templateName.getText().toString().trim();if(name.isEmpty()){templateName.setError("ตั้งชื่อ Template");return;}
  Runnable save=()->{
   try{
    JSONObject j=new JSONObject();j.put("aspect",aspect.getSelectedItemPosition());j.put("frame",frame.isChecked());j.put("avatar",showAvatar.isChecked());j.put("side",avatarSide.getSelectedItemPosition());j.put("width",avatarWidth.getProgress());
    j.put("frameX",frameX.getProgress());j.put("frameY",frameY.getProgress());j.put("frameSize",frameSize.getProgress());j.put("frameUri",frameUri==null?"":frameUri.toString());j.put("logoUri",logoUri==null?"":logoUri.toString());j.put("x",logoX.getProgress());j.put("y",logoY.getProgress());j.put("size",logoSize.getProgress());j.put("above",logoAbove.isChecked());j.put("caption",title.getText().toString());j.put("captionSize",captionSize.getProgress());j.put("captionPosition",captionPosition.getSelectedItemPosition());j.put("captionColor",captionColor.getSelectedItemPosition());
    prefs.edit().putString(templateKey(name),j.toString()).apply();toast("บันทึก Template แล้ว");
   }catch(org.json.JSONException e){toast("บันทึก Template ไม่สำเร็จ");}
  };
  if(prefs.contains(templateKey(name)))new android.app.AlertDialog.Builder(this).setMessage("แทนที่ Template "+name+" หรือไม่").setNegativeButton("ยกเลิก",null).setPositiveButton("แทนที่",(d,w)->save.run()).show();else save.run();
 }
 private void chooseTemplate(){
  ArrayList<String> names=new ArrayList<>();for(String k:prefs.getAll().keySet())if(k.startsWith(TEMPLATE_PREFIX))names.add(k.substring(TEMPLATE_PREFIX.length()));Collections.sort(names);
  if(names.isEmpty()){toast("ยังไม่มี Template");return;}
  new android.app.AlertDialog.Builder(this).setTitle("เลือก Template").setItems(names.toArray(new String[0]),(d,i)->{
   String name=names.get(i);new android.app.AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"เปิด","ลบ"},(dd,n)->{
    if(n==0)loadTemplate(name);else new android.app.AlertDialog.Builder(this).setMessage("ลบ Template "+name+" หรือไม่").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(a,b)->{prefs.edit().remove(templateKey(name)).apply();toast("ลบ Template แล้ว");}).show();
   }).show();
  }).show();
 }
 private Uri assetUri(String value){Uri u=value.isEmpty()?null:Uri.parse(value);return u!=null&&"content".equals(u.getScheme())?u:null;}
 private void loadTemplate(String name){
  try{
   JSONObject j=new JSONObject(prefs.getString(templateKey(name),"{}"));aspect.setSelection(StreamGeometry.clamp(j.optInt("aspect"),0,2));frame.setChecked(j.optBoolean("frame",true));showAvatar.setChecked(!model.isEmpty()&&j.optBoolean("avatar",true));avatarSide.setSelection(StreamGeometry.clamp(j.optInt("side"),0,1));avatarWidth.setProgress(j.optInt("width",5));
   frameX.setProgress(j.optInt("frameX",50));frameY.setProgress(j.optInt("frameY",50));frameSize.setProgress(j.optInt("frameSize",50));frameUri=assetUri(j.optString("frameUri"));logoUri=assetUri(j.optString("logoUri"));logoX.setProgress(j.optInt("x",100));logoY.setProgress(j.optInt("y",0));logoSize.setProgress(j.optInt("size",7));logoAbove.setChecked(j.optBoolean("above",true));title.setText(j.optString("caption"));captionSize.setProgress(j.optInt("captionSize",4));captionPosition.setSelection(StreamGeometry.clamp(j.optInt("captionPosition"),0,1));captionColor.setSelection(StreamGeometry.clamp(j.optInt("captionColor"),0,2));templateName.setText(name);assetLabels();
  }catch(org.json.JSONException e){toast("อ่าน Template ไม่สำเร็จ");}
 }
 private Bitmap readAsset(Uri u,int target)throws IOException{
  if(u==null)return null;
  ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=getContentResolver().openInputStream(u)){
   if(in==null)throw new IOException("PNG unavailable");byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){if(closed||Thread.currentThread().isInterrupted()||n<=0||n>PngLayer.CREATOR_MAX_BYTES-out.size())throw new IOException("PNG size or cancelled");out.write(buffer,0,n);}
  }
  byte[] data=out.toByteArray();PngLayer.inspectCreator(data);
  BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,bounds);
  BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;options.inScaled=false;options.inSampleSize=1;
  while(Math.max(bounds.outWidth,bounds.outHeight)/(options.inSampleSize*2)>=Math.max(1,target))options.inSampleSize*=2;
  Bitmap b=BitmapFactory.decodeByteArray(data,0,data.length,options);if(b==null)throw new IOException("PNG decode");return b;
 }
 private void open(boolean preview){
  if(closed||presenting||preparing||root==null)return;
  boolean usePdf=sourceChoice.getSelectedItemPosition()==1;
  final Uri document=usePdf?pdfUri:null;
  String url=preview||usePdf?null:PresentationSource.open(link.getText().toString());
  if(!preview&&usePdf&&document==null){toast("เลือกไฟล์ PDF ก่อน");return;}
  if(!preview&&!usePdf&&url==null){link.setError("ใช้ลิงก์ Canva แบบ /view เท่านั้น");return;}
  if(AvatarService.presentationInUse()||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("หยุดเซสชันตัวละครหรือเสียงก่อน");return;}
  if(!preview&&!livePermissions())return;
  if(frameUri==null&&logoUri==null){show(url,document,preview,null,null);return;}
  preparing=true;setSetupEnabled(false);Uri f=frameUri,l=logoUri;
  android.util.DisplayMetrics dm=getResources().getDisplayMetrics();int target=Math.max(dm.widthPixels,dm.heightPixels);
  imageWorker.execute(()->{
   Bitmap fb=null,lb=null;try{fb=readAsset(f,target);lb=readAsset(l,Math.max(1,target*35/100));}
   catch(Exception|OutOfMemoryError e){if(fb!=null)fb.recycle();if(lb!=null)lb.recycle();runOnUiThread(()->{if(!closed){preparing=false;setSetupEnabled(true);toast("เปิด PNG ไม่ได้ · ตรวจไฟล์หรือเลือกใหม่");}});return;}
   final Bitmap readyFrame=fb,readyLogo=lb;runOnUiThread(()->{if(closed){if(readyFrame!=null)readyFrame.recycle();if(readyLogo!=null)readyLogo.recycle();return;}preparing=false;setSetupEnabled(true);show(url,document,preview,readyFrame,readyLogo);});
  });
 }
 private boolean livePermissions(){
  boolean camera=cameraTracking.isChecked(),voice=voiceMode.getSelectedItemPosition()!=0;
  if(voice&&!camera){toast("เปิดจับใบหน้าก่อนใช้เสียง AI ร่วมกับตัวละคร");return false;}
  if(camera&&(!showAvatar.isChecked()||model.isEmpty()||!ModelLibrary.ids(this).contains(model))){toast("เลือกและแสดงโมเดลตัวละครก่อนเปิดกล้อง");return false;}
  if(camera&&checkSelfPermission(android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.CAMERA},713);toast("อนุญาตกล้องแล้วกดเริ่มอีกครั้ง");return false;}
  if(voice){
   try{StreamVoice.resolve(getFilesDir(),prefs.getString("streamVoicePack",""));}catch(Exception e){toast("เลือกโมเดลเสียง AI ใน Studio ก่อน");return false;}
   if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},714);toast("อนุญาตไมค์แล้วกดเริ่มอีกครั้ง");return false;}
   if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},715);toast("อนุญาตการแจ้งเตือนแล้วกดเริ่มอีกครั้ง");return false;}
   android.app.NotificationManager nm=getSystemService(android.app.NotificationManager.class);if(nm==null||!nm.areNotificationsEnabled()){toast("เปิดการแจ้งเตือนเพื่อหยุดเสียง AI ได้");return false;}
   if(voiceMode.getSelectedItemPosition()==2&&!LiveVoiceEngine.shareCaptureAllowed(this)){toast("Android ไม่อนุญาตให้จับเสียง AI");return false;}
  }
  return true;
 }
 private void setSetupEnabled(boolean enabled){for(int i=0;i<setup.getChildCount();i++){View v=setup.getChildAt(i);v.setEnabled(enabled);if(v==showAvatar&&model.isEmpty())v.setEnabled(false);}}
 @android.annotation.SuppressLint("SetJavaScriptEnabled")
 private void show(String url,Uri document,boolean preview,Bitmap frameBitmap,Bitmap logoBitmap){
  if(closed||!resumed||presenting||AvatarService.presentationInUse()||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){if(frameBitmap!=null)frameBitmap.recycle();if(logoBitmap!=null)logoBitmap.recycle();toast("หยุดเซสชันเดิมก่อน");return;}
  boolean withAvatar=showAvatar.isChecked()&&!model.isEmpty()&&ModelLibrary.ids(this).contains(model);
  panelPercent=withAvatar?avatarWidth.getProgress()+15:0;panelLeft=avatarSide.getSelectedItemPosition()==1;
  prefs.edit().putInt("presentationAspect",aspect.getSelectedItemPosition()).putBoolean("presentationFrame",frame.isChecked()).putBoolean("presentationAvatar",showAvatar.isChecked()).putBoolean("presentationLeft",panelLeft).putInt("presentationPercent",avatarWidth.getProgress()+15).apply();
  source=url;presenting=true;editing=preview;sourceFailed=false;previewLoaded=false;previewReady=false;
  android.view.inputmethod.InputMethodManager ime=getSystemService(android.view.inputmethod.InputMethodManager.class);if(ime!=null)ime.hideSoftInputFromWindow(link.getWindowToken(),0);link.clearFocus();title.clearFocus();
  // Shared host lifecycle, separate network-enabled presentation profile.
  // No JavaScript interface, local file access, mixed content or permission grants.
  if(url!=null){
  browser=RendererHost.createPresentation(this);
  browser.setWebChromeClient(new WebChromeClient(){
   @Override public void onPermissionRequest(PermissionRequest request){request.deny();}
   @Override public void onGeolocationPermissionsShowPrompt(String origin,GeolocationPermissions.Callback cb){cb.invoke(origin,false,false);}
  });
  browser.setWebViewClient(new WebViewClient(){
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
    String requested=r.getUrl().toString();
    if(r.isForMainFrame()){
     boolean allow=PresentationSource.sameView(source,requested);
     if(!allow)message("ลิงก์นี้ออกจาก Canva View · กลับไปใช้ลิงก์นำเสนอที่เปิดดูได้");
     return !allow;
    }
    return !"https".equalsIgnoreCase(r.getUrl().getScheme());
   }
   @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame())message("เปิด Canva ไม่สำเร็จ · ตรวจลิงก์และอินเทอร์เน็ต");}
   @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse e){if(r.isForMainFrame())message("Canva ตอบกลับข้อผิดพลาด · ตรวจสิทธิ์และลิงก์");}
   @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(v==browser){browser=null;slidePanel=null;sourceFailed=true;stopLiveTarget();RendererHost.release(v);message("Browser หยุดทำงาน · กด Back เพื่อเปิดใหม่");}return true;}
  });
  }
  stage=new FrameLayout(this){
   @Override protected void onMeasure(int ws,int hs){
    if(MeasureSpec.getMode(ws)==MeasureSpec.EXACTLY&&MeasureSpec.getMode(hs)==MeasureSpec.EXACTLY)measureDecorations(MeasureSpec.getSize(ws),MeasureSpec.getSize(hs));
    super.onMeasure(ws,hs);
   }
   @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);if(editor!=null)editor.invalidate();}
  };stage.setBackgroundColor(frame.isChecked()?StudioLayout.PURPLE:StudioLayout.DARK_BG);
  composition=new LinearLayout(this);composition.setOrientation(LinearLayout.VERTICAL);if(frame.isChecked())composition.setPadding(dp(6),dp(6),dp(6),dp(6));stage.addView(composition,new FrameLayout.LayoutParams(-1,-1));
  panels=new FrameLayout(this){
   @Override protected void onMeasure(int ws,int hs){
    if(MeasureSpec.getMode(ws)==MeasureSpec.EXACTLY){
     int[] b=StreamGeometry.presentationPanels(MeasureSpec.getSize(ws),panelPercent,panelLeft);
     measurePanel(slidePanel,b[0],b[1]);measurePanel(avatarPanel,b[2],b[3]);
    }
    super.onMeasure(ws,hs);
   }
  };panels.setBackgroundColor(StudioLayout.DARK_BG);composition.addView(panels,new LinearLayout.LayoutParams(-1,0,1));
  if(browser!=null)slidePanel=browser;
  else if(document!=null){pdfView=new PresentationPdf(this,document,imageWorker,!editing,()->{if(presenting&&!editing&&cameraTracking.isChecked())startLiveWhenSized();});slidePanel=pdfView;}
  else{TextView placeholder=new TextView(this);placeholder.setText("พื้นที่สไลด์ · Preview");placeholder.setTextColor(StudioLayout.INK);placeholder.setGravity(Gravity.CENTER);placeholder.setBackgroundColor(Color.WHITE);slidePanel=placeholder;}
  panels.addView(slidePanel,new FrameLayout.LayoutParams(1,-1));
  if(withAvatar){
   avatarPanel=new FrameLayout(this);avatarPanel.setBackgroundColor(StudioLayout.DARK_PANEL);panels.addView(avatarPanel,new FrameLayout.LayoutParams(1,-1));
   avatarNotice=new TextView(this);avatarNotice.setTextColor(Color.WHITE);avatarNotice.setGravity(Gravity.CENTER);avatarNotice.setText("กำลังโหลดตัวละคร");avatarPanel.addView(avatarNotice,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
  }
  String caption=title.getText().toString().trim();if(!caption.isEmpty()){
   TextView bar=new TextView(this);captionView=bar;bar.setText(caption);bar.setTextColor(new int[]{Color.WHITE,0xffffe7be,0xffddcaff}[captionColor.getSelectedItemPosition()]);bar.setTextSize(captionSize.getProgress()+12);bar.setGravity(Gravity.CENTER);bar.setPadding(dp(8),dp(4),dp(8),dp(4));bar.setMaxLines(1);bar.setEllipsize(android.text.TextUtils.TruncateAt.END);bar.setBackgroundColor(StudioLayout.DARK_PANEL);if(captionPosition.getSelectedItemPosition()==1)composition.addView(bar,0);else composition.addView(bar);
  }
  if(frameBitmap!=null){frameImage=new ImageView(this);frameImage.setImageBitmap(frameBitmap);frameImage.setScaleType(ImageView.ScaleType.FIT_XY);frameImage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);stage.addView(frameImage,new FrameLayout.LayoutParams(-1,-1));}
  if(logoBitmap!=null){logoImage=new ImageView(this);logoImage.setImageBitmap(logoBitmap);logoImage.setScaleType(ImageView.ScaleType.FIT_CENTER);logoImage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);stage.addView(logoImage,new FrameLayout.LayoutParams(1,1));if(frameImage!=null&&!logoAbove.isChecked())frameImage.bringToFront();}
  notice=new TextView(this);notice.setTextColor(Color.WHITE);notice.setBackgroundColor(StudioLayout.DARK_PANEL);notice.setPadding(dp(12),dp(8),dp(12),dp(8));notice.setVisibility(View.GONE);stage.addView(notice,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
  FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1,editing?Gravity.TOP|Gravity.CENTER_HORIZONTAL:Gravity.CENTER);root.addView(stage,lp);
  if(editing)installEditor();
  root.getChildAt(0).setVisibility(View.GONE);
  fullscreen(true);if(browser!=null)browser.loadUrl(source);if(withAvatar){if(!editing&&cameraTracking.isChecked()){avatarPanel.addOnLayoutChangeListener(liveHostListener);startLiveWhenSized();}else openAvatar();}
 }
 // Update LayoutParams before child measurement. No second layout pass or
 // transient 1px WebView/PDF size. Absolute coordinates are independent of RTL.
 private void measureDecorations(int w,int h){
  if(frameImage!=null)measureDecoration(frameImage,StreamGeometry.presentationFrame(w,h,frameSize.getProgress()+50,frameX.getProgress(),frameY.getProgress()));
  if(logoImage!=null&&logoImage.getDrawable()!=null)measureDecoration(logoImage,StreamGeometry.presentationLogo(w,h,logoImage.getDrawable().getIntrinsicWidth(),logoImage.getDrawable().getIntrinsicHeight(),logoSize.getProgress()+5,logoX.getProgress(),logoY.getProgress()));
 }
 private void measureDecoration(View v,int[] r){
  FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)v.getLayoutParams();lp.gravity=Gravity.TOP|Gravity.LEFT;lp.width=r[2];lp.height=r[3];lp.leftMargin=r[0];lp.topMargin=r[1];
 }
 private void measurePanel(View v,int x,int w){
  if(v==null)return;FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)v.getLayoutParams();lp.gravity=Gravity.TOP|Gravity.LEFT;lp.width=w;lp.leftMargin=x;
 }
 private void placeDecorations(){if(stage!=null)stage.requestLayout();}
 private void placePanels(){if(panels!=null)panels.requestLayout();}
 private final View.OnLayoutChangeListener liveHostListener=(v,l,t,r,b,ol,ot,or,ob)->startLiveWhenSized();
 private void startLiveWhenSized(){
  if(closed||!resumed||!presenting||editing||sourceFailed||(pdfView!=null&&!pdfView.ready())||liveTarget!=null||avatarPanel==null||!cameraTracking.isChecked()||avatarPanel.getWidth()<2||avatarPanel.getHeight()<2||!avatarPanel.isAttachedToWindow())return;
  avatarPanel.removeOnLayoutChangeListener(liveHostListener);
  AvatarService.PresentationTarget target=new AvatarService.PresentationTarget(model,avatarPanel,text->{if(presenting&&!closed&&liveTarget!=null){if(text==null){if(avatarNotice!=null)avatarNotice.setVisibility(View.GONE);}else avatarError(text);}},this::startLinkedVoice);
  liveTarget=target;
  if(!AvatarService.requestPresentation(this,target)){liveTarget=null;avatarError("เริ่มเซสชันตัวละครไม่ได้ · เปิดฉากใหม่");}
 }
 private void stopLiveTarget(){
  if(avatarPanel!=null)avatarPanel.removeOnLayoutChangeListener(liveHostListener);
  AvatarService.PresentationTarget session=liveTarget;liveTarget=null;AvatarService.endPresentation(this,session);
 }
 private void startLinkedVoice(){
  int mode=voiceMode.getSelectedItemPosition();if(mode==0||liveTarget==null||!presenting||closed)return;
  if(!resumed||BackgroundVoiceService.busy){toast("ยังไม่ได้เปิดเสียง AI · กลับไปเริ่มใหม่");return;}
  String token=liveTarget.token;
  Intent i=new Intent(this,BackgroundVoiceService.class).setAction("START").putExtra("pack",prefs.getString("streamVoicePack","")).putExtra("pitch",StreamGeometry.clamp(prefs.getInt("streamVoicePitch",0),-12,12)).putExtra("profile",VoiceMath.profile(prefs.getInt("voiceComputeProfile",1))).putExtra("avatar_token",token).putExtra("presentation_link",true).putExtra("share_capture",mode==2);
  BackgroundVoiceService.busy=true;BackgroundVoiceService.status="กำลังเตรียมเสียง AI";
  try{startForegroundService(i);}catch(Exception e){BackgroundVoiceService.busy=false;HubQueueService.resourceChanged();toast("เริ่มเสียง AI ไม่ได้");}
 }
 private void openAvatar(){
  if(avatarPanel==null||!presenting)return;
  WebView local=RendererHost.create(this);avatar=local;
  local.setWebViewClient(new RendererResourceGuard.Client(){
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest q){return true;}
   @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(v==avatar){releasePreview();avatarError("Renderer ตัวละครหยุดทำงาน");}return true;}
  });
  avatarPanel.addView(local,0,new FrameLayout.LayoutParams(-1,-1));
  // Wait for real measured dimensions before creating model textures.
  local.addOnLayoutChangeListener(avatarLoadListener);loadAvatarWhenSized();
 }
 private final View.OnLayoutChangeListener avatarLoadListener=(v,l,t,r,b,ol,ot,or,ob)->loadAvatarWhenSized();
 private void loadAvatarWhenSized(){
  if(!resumed||previewLoaded||avatar==null||avatarPanel==null||avatarPanel.getWidth()<2||avatarPanel.getHeight()<2||avatar.getWidth()<2||avatar.getHeight()<2)return;
  avatar.removeOnLayoutChangeListener(avatarLoadListener);
  WebView local=avatar;
  try{
   ModelLibrary.load(this,local,model,prefs.getBoolean("physics",true),true);
   previewLoaded=true;resumePreviewProbe();
  }catch(Exception|LinkageError|OutOfMemoryError e){releasePreview();avatarError("เปิดโมเดลไม่ได้");}
 }
 private void suspendPreviewProbe(){previewEpoch++;previewHandler.removeCallbacks(previewProbe);}
 private void resumePreviewProbe(){
  if(!resumed||!presenting||closed||avatar==null||!previewLoaded||previewReady)return;
  suspendPreviewProbe();previewStart=android.os.SystemClock.uptimeMillis();verifyAvatar(avatar,previewEpoch);
 }
 private boolean currentProbe(WebView local,int epoch){return resumed&&presenting&&!closed&&local!=null&&local==avatar&&epoch==previewEpoch&&!previewReady;}
 private void verifyAvatar(WebView local,int epoch){
  if(!currentProbe(local,epoch))return;
  try{local.evaluateJavascript(RendererGate.READY_PROBE,value->{
   if(!currentProbe(local,epoch))return;
   int state=RendererGate.parse(value);
   if(RendererGate.ready(state)){previewReady=true;if(avatarNotice!=null)avatarNotice.setVisibility(View.GONE);return;}
   if(state==-2||state==-3||RendererGate.expired(previewStart,android.os.SystemClock.uptimeMillis())){releasePreview();avatarError("ตัวละครไม่พร้อม · กลับไปเปิดใหม่");return;}
   previewHandler.postDelayed(previewProbe,250);
  });}catch(RuntimeException e){releasePreview();avatarError("ตัวละครไม่พร้อม · กลับไปเปิดใหม่");}
 }
 private void releasePreview(){
  suspendPreviewProbe();previewLoaded=false;previewReady=false;
  WebView old=avatar;avatar=null;if(old!=null)old.removeOnLayoutChangeListener(avatarLoadListener);RendererHost.release(old);
 }
 private void avatarError(String text){if(avatarNotice!=null){avatarNotice.setText(text);avatarNotice.setVisibility(View.VISIBLE);}}
 private void message(String text){if(notice!=null){notice.setText(text);notice.setVisibility(View.VISIBLE);}}
 private void fullscreen(boolean on){
  if(on)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  if(android.os.Build.VERSION.SDK_INT>=30){
   WindowInsetsController c=getWindow().getInsetsController();if(c!=null){if(on){c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);c.hide(WindowInsets.Type.systemBars());}else c.show(WindowInsets.Type.systemBars());}
  }else getWindow().getDecorView().setSystemUiVisibility(on?View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION:0);
 }
 private void installEditor(){
  editor=new SceneEditor();stage.addView(editor,new FrameLayout.LayoutParams(-1,-1));
  editorBar=new LinearLayout(this);editorBar.setOrientation(LinearLayout.HORIZONTAL);editorBar.setGravity(Gravity.CENTER_VERTICAL);editorBar.setPadding(dp(4),0,dp(4),0);editorBar.setBackgroundColor(StudioLayout.BG);
  Spinner selected=new Spinner(this);selected.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"โลโก้","กรอบ","ตัวละคร","หัวข้อ"}));
  editorMode=logoImage!=null?EDIT_LOGO:frameImage!=null?EDIT_FRAME:avatarPanel!=null?EDIT_AVATAR:EDIT_CAPTION;
  selected.setSelection(editorMode);editorBar.addView(selected,new LinearLayout.LayoutParams(0,-1,1));
  selected.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> p,View v,int pos,long id){editorMode=pos;if(editor!=null){editor.cancelGesture();editor.invalidate();}}});
  editorButton("−",()->resizeSelected(-5));editorButton("+",()->resizeSelected(5));editorButton("เสร็จ",this::leave);
  root.addView(editorBar,new FrameLayout.LayoutParams(-1,dp(64),Gravity.BOTTOM));
 }
 private void editorButton(String label,Runnable action){Button b=new Button(this);b.setText(label);StudioStyle.button(b,false);editorBar.addView(b,new LinearLayout.LayoutParams(-2,-1));b.setOnClickListener(v->action.run());}
 private void resizeSelected(int delta){
  if(editorMode==EDIT_LOGO&&logoImage!=null)logoSize.setProgress(logoSize.getProgress()+delta);
  else if(editorMode==EDIT_FRAME&&frameImage!=null)frameSize.setProgress(frameSize.getProgress()+delta);
  else if(editorMode==EDIT_AVATAR&&avatarPanel!=null){avatarWidth.setProgress(avatarWidth.getProgress()+delta);panelPercent=avatarWidth.getProgress()+15;placePanels();}
  else if(editorMode==EDIT_CAPTION&&captionView!=null){captionSize.setProgress(captionSize.getProgress()+(delta>0?2:-2));captionView.setTextSize(captionSize.getProgress()+12);}
  placeDecorations();if(editor!=null)editor.postInvalidateOnAnimation();
 }
 private void moveCaption(boolean top){
  if(captionView==null||composition==null)return;
  int wanted=top?1:0;if(captionPosition.getSelectedItemPosition()==wanted)return;
  captionPosition.setSelection(wanted);composition.removeView(captionView);if(top)composition.addView(captionView,0);else composition.addView(captionView);
 }
 private final class SceneEditor extends View{
  private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
  private final android.graphics.RectF box=new android.graphics.RectF(),initial=new android.graphics.RectF();
  private final int[] targetLocation=new int[2],editorLocation=new int[2];
  private int pointer=-1,startSize,startX,startY,startW,startH;private boolean resize,startLeft;private float downX,downY;
  SceneEditor(){super(PresentationLiveActivity.this);setContentDescription("เลือกองค์ประกอบจากแถบด้านล่างแล้วลาก หรือใช้ปุ่มบวกและลบเพื่อปรับขนาด");setClickable(true);}
  private View target(){return editorMode==EDIT_LOGO?logoImage:editorMode==EDIT_FRAME?frameImage:editorMode==EDIT_AVATAR?avatarPanel:captionView;}
  private boolean bounds(){
   View target=target();if(target==null||stage==null||target.getWidth()<=0||target.getHeight()<=0){box.setEmpty();return false;}
   target.getLocationInWindow(targetLocation);getLocationInWindow(editorLocation);
   int x=targetLocation[0]-editorLocation[0],y=targetLocation[1]-editorLocation[1];box.set(x,y,x+target.getWidth(),y+target.getHeight());return true;
  }
  private float handleX(android.graphics.RectF r){return editorMode==EDIT_AVATAR?(panelLeft?r.right:r.left):r.right;}
  private float handleY(android.graphics.RectF r){return editorMode==EDIT_AVATAR?r.centerY():r.bottom;}
  @Override protected void onDraw(android.graphics.Canvas c){
   super.onDraw(c);if(!bounds())return;
   paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(0xff7044c2);c.drawRect(box,paint);
   if(editorMode!=EDIT_CAPTION){paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor(Color.WHITE);c.drawCircle(handleX(box),handleY(box),dp(10),paint);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setColor(0xff7044c2);c.drawCircle(handleX(box),handleY(box),dp(10),paint);}
  }
  void cancelGesture(){pointer=-1;}
  @Override public boolean performClick(){super.performClick();return true;}
  @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);cancelGesture();}
  @Override public boolean onTouchEvent(MotionEvent e){
   int action=e.getActionMasked();
   if(action==MotionEvent.ACTION_DOWN){
    if(!bounds())return true;
    float x=e.getX(),y=e.getY(),radius=dp(24);resize=editorMode!=EDIT_CAPTION&&Math.abs(x-handleX(box))<=radius&&Math.abs(y-handleY(box))<=radius;
    if(!resize&&!box.contains(x,y))return true;
    initial.set(box);downX=x;downY=y;pointer=e.getPointerId(0);startW=getWidth();startH=getHeight();startLeft=panelLeft;
    startSize=editorMode==EDIT_LOGO?logoSize.getProgress()+5:editorMode==EDIT_FRAME?frameSize.getProgress()+50:panelPercent;
    startX=editorMode==EDIT_LOGO?logoX.getProgress():frameX.getProgress();startY=editorMode==EDIT_LOGO?logoY.getProgress():frameY.getProgress();return true;
   }
   if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP){cancelGesture();return true;}
   if(action==MotionEvent.ACTION_UP){cancelGesture();performClick();return true;}
   if(action!=MotionEvent.ACTION_MOVE||pointer<0)return true;
   int idx=e.findPointerIndex(pointer);if(idx<0||getWidth()!=startW||getHeight()!=startH){cancelGesture();return true;}
   float dx=e.getX(idx)-downX,dy=e.getY(idx)-downY;
   if(editorMode==EDIT_AVATAR&&avatarPanel!=null){
    if(resize){int width=panels.getWidth();int next=StreamGeometry.presentationResize(startSize,startLeft?dx:-dx,width,15,40);avatarWidth.setProgress(next-15);panelPercent=next;}
    else{panelLeft=initial.centerX()+dx<getWidth()/2f;avatarSide.setSelection(panelLeft?1:0);}
    placePanels();
   }else if(editorMode==EDIT_CAPTION){moveCaption(initial.centerY()+dy<getHeight()/2f);}
   else if(editorMode==EDIT_LOGO||editorMode==EDIT_FRAME){
    boolean logo=editorMode==EDIT_LOGO;ImageView image=logo?logoImage:frameImage;if(image==null||image.getDrawable()==null)return true;
    int pct=resize?StreamGeometry.presentationResize(startSize,dx,startW,logo?5:50,logo?35:100):startSize;
    SeekBar sz=logo?logoSize:frameSize,x=logo?logoX:frameX,y=logo?logoY:frameY;sz.setProgress(pct-(logo?5:50));
    int[] r=logo?StreamGeometry.presentationLogo(startW,startH,image.getDrawable().getIntrinsicWidth(),image.getDrawable().getIntrinsicHeight(),pct,0,0):StreamGeometry.presentationFrame(startW,startH,pct,0,0);
    x.setProgress(StreamGeometry.presentationTravel(initial.left+(resize?0:dx),startW-r[2],startX));y.setProgress(StreamGeometry.presentationTravel(initial.top+(resize?0:dy),startH-r[3],startY));placeDecorations();
   }
   postInvalidateOnAnimation();return true;
  }
 }
 private void leave(){
  if(editing&&prefs!=null)prefs.edit().putBoolean("presentationLeft",panelLeft).putInt("presentationPercent",avatarWidth.getProgress()+15).apply();
  editing=false;presenting=false;source=null;
  if(editor!=null)editor.cancelGesture();editor=null;if(editorBar!=null)root.removeView(editorBar);editorBar=null;captionView=null;composition=null;
  stopLiveTarget();
  if(pdfView!=null){pdfView.dispose();pdfView=null;}
  releasePreview();avatarPanel=null;avatarNotice=null;panels=null;slidePanel=null;
  WebView old=browser;browser=null;RendererHost.release(old);
  if(stage!=null){root.removeView(stage);stage=null;}if(frameImage!=null)frameImage.setImageDrawable(null);if(logoImage!=null)logoImage.setImageDrawable(null);frameImage=null;logoImage=null;notice=null;
  root.getChildAt(0).setVisibility(View.VISIBLE);fullscreen(false);StudioStyle.systemBars(this,false);
 }
 @Override public boolean dispatchKeyEvent(KeyEvent event){
  if(presenting&&!editing&&pdfView!=null){
   int key=event.getKeyCode(),direction=key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_PAGE_UP?-1:key==KeyEvent.KEYCODE_DPAD_RIGHT||key==KeyEvent.KEYCODE_PAGE_DOWN||key==KeyEvent.KEYCODE_SPACE?1:0;
   if(direction!=0){if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)pdfView.step(direction);return true;}
  }
  return super.dispatchKeyEvent(event);
 }
 @Override public void onBackPressed(){if(presenting){leave();return;}super.onBackPressed();}
 @Override protected void onPause(){
  resumed=false;suspendPreviewProbe();
  if(liveTarget!=null&&!liveTarget.claimed){sourceFailed=true;stopLiveTarget();avatarError("ยังไม่ได้เริ่มกล้อง · กลับไปเปิดฉากใหม่");}
  if(browser!=null)browser.onPause();if(avatar!=null)avatar.onPause();super.onPause();
 }
 @Override protected void onResume(){
  super.onResume();resumed=true;if(browser!=null)browser.onResume();
  if(avatar!=null){avatar.onResume();if(previewLoaded)resumePreviewProbe();else loadAvatarWhenSized();}
  startLiveWhenSized();
 }
 @Override protected void onDestroy(){closed=true;if(presenting)leave();imageWorker.shutdown();super.onDestroy();}
}
