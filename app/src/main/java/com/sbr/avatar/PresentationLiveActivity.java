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
 private TextView frameLabel,logoLabel;
 private Uri frameUri,logoUri;
 private SeekBar logoX,logoY,logoSize,captionSize;
 private Spinner captionPosition,captionColor;
 private CheckBox logoAbove;
 private EditText templateName;
 private final ExecutorService imageWorker=Executors.newSingleThreadExecutor();
 private boolean preparing;
 private static final int PICK_FRAME=711,PICK_LOGO=712;
 private static final String TEMPLATE_PREFIX="presentationTemplate:";
 private FrameLayout avatarPanel;
 private WebView avatar;
 private TextView avatarNotice;
 private Spinner avatarSide;
 private SeekBar avatarWidth;
 private CheckBox showAvatar;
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
 private boolean presenting,closed;
 private int dp(int n){return StudioStyle.dp(this,n);}
 private TextView label(String text){TextView v=new TextView(this);v.setText(text);v.setTextColor(StudioLayout.INK);v.setTextSize(14);return v;}
 @Override public void onCreate(Bundle state){
  super.onCreate(state);if(SbrApplication.redirectIfRecovery(this))return;
  prefs=getSharedPreferences("avatar",MODE_PRIVATE);model=getIntent().getStringExtra("model");
  if(!ModelLibrary.iki(model)||!ModelLibrary.ids(this).contains(model))model="";
  root=new FrameLayout(this);root.setBackgroundColor(StudioLayout.DARK_BG);
  ScrollView scroll=new ScrollView(this);setup=new LinearLayout(this);setup.setOrientation(LinearLayout.VERTICAL);setup.setPadding(dp(20),dp(20),dp(20),dp(20));setup.setBackgroundColor(StudioLayout.BG);
  scroll.addView(setup);root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
  TextView heading=label("Presentation Live · Canva");StudioStyle.title(heading);setup.addView(heading);
  setup.addView(label("ทดลองเปิดลิงก์ View หรือ Embed ที่คุณมีสิทธิ์ดู · ไม่เปลี่ยนสิทธิ์แชร์งาน Canva"));
  link=new EditText(this);link.setSingleLine(true);link.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);link.setHint("https://www.canva.com/design/…/view");link.setSaveEnabled(false);setup.addView(link);
  title=new EditText(this);title.setSingleLine(true);title.setHint("ชื่อหัวข้อ (ไม่บังคับ)");title.setSaveEnabled(false);setup.addView(title);
  aspect=new Spinner(this);aspect.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"16:9","3:2","เต็มพื้นที่หน้าจอ"}));setup.addView(aspect);aspect.setSelection(StreamGeometry.clamp(prefs.getInt("presentationAspect",0),0,2));
  frame=new CheckBox(this);frame.setText("แสดงกรอบสีม่วง");frame.setChecked(prefs.getBoolean("presentationFrame",true));setup.addView(frame);
  showAvatar=new CheckBox(this);showAvatar.setText("แสดงตัวละครตัวอย่าง · "+ModelLibrary.label(model));showAvatar.setEnabled(!model.isEmpty());showAvatar.setChecked(!model.isEmpty()&&prefs.getBoolean("presentationAvatar",true));setup.addView(showAvatar);
  avatarSide=new Spinner(this);avatarSide.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"ขวา","ซ้าย"}));avatarSide.setSelection(prefs.getBoolean("presentationLeft",false)?1:0);setup.addView(avatarSide);
  TextView widthLabel=label("พื้นที่ตัวละคร");setup.addView(widthLabel);avatarWidth=new SeekBar(this);avatarWidth.setMax(25);avatarWidth.setProgress(StreamGeometry.clamp(prefs.getInt("presentationPercent",20),15,40)-15);setup.addView(avatarWidth);
  widthLabel.setText("พื้นที่ตัวละคร "+(avatarWidth.getProgress()+15)+"%");avatarWidth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int n,boolean user){widthLabel.setText("พื้นที่ตัวละคร "+(n+15)+"%");}});
  frameLabel=label("กรอบ PNG: ไม่ได้เลือก");setup.addView(frameLabel);
  button("เลือกกรอบ PNG",()->pick(PICK_FRAME));button("นำกรอบ PNG ออก",()->{frameUri=null;assetLabels();});
  logoLabel=label("โลโก้ PNG: ไม่ได้เลือก");setup.addView(logoLabel);
  button("เลือกโลโก้ PNG",()->pick(PICK_LOGO));button("นำโลโก้ออก",()->{logoUri=null;assetLabels();});
  logoX=slider("ตำแหน่งโลโก้ X (%)",0,100,100);logoY=slider("ตำแหน่งโลโก้ Y (%)",0,100,0);logoSize=slider("ความกว้างโลโก้ (%)",5,35,12);
  logoAbove=new CheckBox(this);logoAbove.setText("โลโก้อยู่เหนือกรอบ PNG");logoAbove.setChecked(true);setup.addView(logoAbove);
  captionPosition=choice("ตำแหน่งหัวข้อ",new String[]{"ด้านล่าง","ด้านบน"});
  captionColor=choice("สีข้อความ",new String[]{"ขาว","ครีม","ม่วงอ่อน"});
  captionSize=slider("ขนาดข้อความ",12,32,16);
  templateName=new EditText(this);templateName.setSingleLine(true);templateName.setHint("ชื่อ Template");setup.addView(templateName);
  button("บันทึก Template",this::saveTemplate);button("เปิด / ลบ Template",this::chooseTemplate);
  button("ดูตัวอย่างฉาก (ไม่เปิด Canva)",()->open(true));
  Button start=new Button(this);start.setText("เปิดหน้าจอนำเสนอ");StudioStyle.button(start,true);setup.addView(start);start.setOnClickListener(v->open(false));
  setup.addView(label("ทดลองตัวละครจาก Iki Engine · ยังไม่เปิดกล้องหรือเสียง AI · แชร์หน้าจอผ่าน Discord ด้วยตนเองหลังตรวจภาพ · กด Back เพื่อกลับ"));
  StudioStyle.content(this,root,false);
 }
 private void button(String name,Runnable run){Button b=new Button(this);b.setText(name);StudioStyle.button(b,false);setup.addView(b);b.setOnClickListener(v->{if(!preparing&&!presenting)run.run();});}
 private Spinner choice(String name,String[] options){setup.addView(label(name));Spinner s=new Spinner(this);s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));setup.addView(s);return s;}
 private SeekBar slider(String name,int min,int max,int initial){
  TextView l=label(name+" "+initial);setup.addView(l);SeekBar s=new SeekBar(this);s.setMax(max-min);s.setProgress(initial-min);setup.addView(s);
  s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int n,boolean user){l.setText(name+" "+(n+min));}});return s;
 }
 private void pick(int request){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("image/png");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);try{startActivityForResult(i,request);}catch(android.content.ActivityNotFoundException e){toast("ไม่พบตัวเลือกไฟล์");}}
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);if(closed||root==null||result!=RESULT_OK||data==null||(request!=PICK_FRAME&&request!=PICK_LOGO))return;
  Uri u=data.getData();if(u==null||!"content".equals(u.getScheme()))return;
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
    j.put("frameUri",frameUri==null?"":frameUri.toString());j.put("logoUri",logoUri==null?"":logoUri.toString());j.put("x",logoX.getProgress());j.put("y",logoY.getProgress());j.put("size",logoSize.getProgress());j.put("above",logoAbove.isChecked());j.put("caption",title.getText().toString());j.put("captionSize",captionSize.getProgress());j.put("captionPosition",captionPosition.getSelectedItemPosition());j.put("captionColor",captionColor.getSelectedItemPosition());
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
   frameUri=assetUri(j.optString("frameUri"));logoUri=assetUri(j.optString("logoUri"));logoX.setProgress(j.optInt("x",100));logoY.setProgress(j.optInt("y",0));logoSize.setProgress(j.optInt("size",7));logoAbove.setChecked(j.optBoolean("above",true));title.setText(j.optString("caption"));captionSize.setProgress(j.optInt("captionSize",4));captionPosition.setSelection(StreamGeometry.clamp(j.optInt("captionPosition"),0,1));captionColor.setSelection(StreamGeometry.clamp(j.optInt("captionColor"),0,2));templateName.setText(name);assetLabels();
  }catch(org.json.JSONException e){toast("อ่าน Template ไม่สำเร็จ");}
 }
 private Bitmap readAsset(Uri u,int target)throws IOException{
  if(u==null)return null;
  ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=getContentResolver().openInputStream(u)){
   if(in==null)throw new IOException("PNG unavailable");byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){if(Thread.currentThread().isInterrupted()||n<=0||n>PngLayer.CREATOR_MAX_BYTES-out.size())throw new IOException("PNG size or cancelled");out.write(buffer,0,n);}
  }
  byte[] data=out.toByteArray();PngLayer.inspectCreator(data);
  BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,bounds);
  BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;options.inScaled=false;options.inSampleSize=1;
  while(Math.max(bounds.outWidth,bounds.outHeight)/(options.inSampleSize*2)>=Math.max(1,target))options.inSampleSize*=2;
  Bitmap b=BitmapFactory.decodeByteArray(data,0,data.length,options);if(b==null)throw new IOException("PNG decode");return b;
 }
 private void open(boolean preview){
  if(closed||presenting||preparing||root==null)return;
  String url=preview?null:PresentationSource.open(link.getText().toString());if(!preview&&url==null){link.setError("ใช้ลิงก์ Canva แบบ /view เท่านั้น");return;}
  if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("หยุดเซสชันตัวละครหรือเสียงก่อน");return;}
  if(frameUri==null&&logoUri==null){show(url,null,null);return;}
  preparing=true;setSetupEnabled(false);Uri f=frameUri,l=logoUri;
  android.util.DisplayMetrics dm=getResources().getDisplayMetrics();int target=Math.max(dm.widthPixels,dm.heightPixels);
  imageWorker.execute(()->{
   Bitmap fb=null,lb=null;try{fb=readAsset(f,target);lb=readAsset(l,Math.max(1,target*35/100));}
   catch(Exception|OutOfMemoryError e){if(fb!=null)fb.recycle();if(lb!=null)lb.recycle();runOnUiThread(()->{if(!closed){preparing=false;setSetupEnabled(true);toast("เปิด PNG ไม่ได้ · ตรวจไฟล์หรือเลือกใหม่");}});return;}
   final Bitmap readyFrame=fb,readyLogo=lb;runOnUiThread(()->{if(closed){if(readyFrame!=null)readyFrame.recycle();if(readyLogo!=null)readyLogo.recycle();return;}preparing=false;setSetupEnabled(true);show(url,readyFrame,readyLogo);});
  });
 }
 private void setSetupEnabled(boolean enabled){for(int i=0;i<setup.getChildCount();i++){View v=setup.getChildAt(i);v.setEnabled(enabled);if(v==showAvatar&&model.isEmpty())v.setEnabled(false);}}
 @android.annotation.SuppressLint("SetJavaScriptEnabled")
 private void show(String url,Bitmap frameBitmap,Bitmap logoBitmap){
  if(closed||presenting||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){if(frameBitmap!=null)frameBitmap.recycle();if(logoBitmap!=null)logoBitmap.recycle();toast("หยุดเซสชันเดิมก่อน");return;}
  boolean withAvatar=showAvatar.isChecked()&&!model.isEmpty()&&ModelLibrary.ids(this).contains(model);
  panelPercent=withAvatar?avatarWidth.getProgress()+15:0;panelLeft=avatarSide.getSelectedItemPosition()==1;
  prefs.edit().putInt("presentationAspect",aspect.getSelectedItemPosition()).putBoolean("presentationFrame",frame.isChecked()).putBoolean("presentationAvatar",showAvatar.isChecked()).putBoolean("presentationLeft",panelLeft).putInt("presentationPercent",avatarWidth.getProgress()+15).apply();
  source=url;presenting=true;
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
   @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(v==browser){browser=null;slidePanel=null;RendererHost.release(v);message("Browser หยุดทำงาน · กด Back เพื่อเปิดใหม่");}return true;}
  });
  }
  stage=new FrameLayout(this);stage.setBackgroundColor(frame.isChecked()?StudioLayout.PURPLE:StudioLayout.DARK_BG);
  LinearLayout composition=new LinearLayout(this);composition.setOrientation(LinearLayout.VERTICAL);if(frame.isChecked())composition.setPadding(dp(6),dp(6),dp(6),dp(6));stage.addView(composition,new FrameLayout.LayoutParams(-1,-1));
  panels=new FrameLayout(this);panels.setBackgroundColor(StudioLayout.DARK_BG);composition.addView(panels,new LinearLayout.LayoutParams(-1,0,1));
  if(browser!=null)slidePanel=browser;
  else{TextView placeholder=new TextView(this);placeholder.setText("พื้นที่สไลด์ Canva · Preview");placeholder.setTextColor(StudioLayout.INK);placeholder.setGravity(Gravity.CENTER);placeholder.setBackgroundColor(Color.WHITE);slidePanel=placeholder;}
  panels.addView(slidePanel,new FrameLayout.LayoutParams(1,-1));
  if(withAvatar){
   avatarPanel=new FrameLayout(this);avatarPanel.setBackgroundColor(StudioLayout.DARK_PANEL);panels.addView(avatarPanel,new FrameLayout.LayoutParams(1,-1));
   avatarNotice=new TextView(this);avatarNotice.setTextColor(Color.WHITE);avatarNotice.setGravity(Gravity.CENTER);avatarNotice.setText("กำลังโหลดตัวละคร");avatarPanel.addView(avatarNotice,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
  }
  panels.addOnLayoutChangeListener(panelListener);
  String caption=title.getText().toString().trim();if(!caption.isEmpty()){
   TextView bar=new TextView(this);bar.setText(caption);bar.setTextColor(new int[]{Color.WHITE,0xffffe7be,0xffddcaff}[captionColor.getSelectedItemPosition()]);bar.setTextSize(captionSize.getProgress()+12);bar.setGravity(Gravity.CENTER);bar.setPadding(dp(8),dp(4),dp(8),dp(4));bar.setMaxLines(1);bar.setEllipsize(android.text.TextUtils.TruncateAt.END);bar.setBackgroundColor(StudioLayout.DARK_PANEL);if(captionPosition.getSelectedItemPosition()==1)composition.addView(bar,0);else composition.addView(bar);
  }
  if(frameBitmap!=null){frameImage=new ImageView(this);frameImage.setImageBitmap(frameBitmap);frameImage.setScaleType(ImageView.ScaleType.FIT_XY);frameImage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);stage.addView(frameImage,new FrameLayout.LayoutParams(-1,-1));}
  if(logoBitmap!=null){logoImage=new ImageView(this);logoImage.setImageBitmap(logoBitmap);logoImage.setScaleType(ImageView.ScaleType.FIT_CENTER);logoImage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);stage.addView(logoImage,new FrameLayout.LayoutParams(1,1));if(frameImage!=null&&!logoAbove.isChecked())frameImage.bringToFront();}
  stage.addOnLayoutChangeListener(decorationListener);
  notice=new TextView(this);notice.setTextColor(Color.WHITE);notice.setBackgroundColor(StudioLayout.DARK_PANEL);notice.setPadding(dp(12),dp(8),dp(12),dp(8));notice.setVisibility(View.GONE);stage.addView(notice,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
  FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER);root.addView(stage,lp);
  root.getChildAt(0).setVisibility(View.GONE);
  root.addOnLayoutChangeListener(layoutListener);fit();fullscreen(true);if(browser!=null)browser.loadUrl(source);if(withAvatar)openAvatar();
 }
 private final View.OnLayoutChangeListener decorationListener=(v,l,t,r,b,ol,ot,or,ob)->placeLogo();
 private void placeLogo(){
  if(logoImage==null||stage==null||logoImage.getDrawable()==null)return;
  int[] r=StreamGeometry.presentationLogo(stage.getWidth(),stage.getHeight(),logoImage.getDrawable().getIntrinsicWidth(),logoImage.getDrawable().getIntrinsicHeight(),logoSize.getProgress()+5,logoX.getProgress(),logoY.getProgress());
  FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)logoImage.getLayoutParams();if(lp.width!=r[2]||lp.height!=r[3]||lp.leftMargin!=r[0]||lp.topMargin!=r[1]){lp.width=r[2];lp.height=r[3];lp.leftMargin=r[0];lp.topMargin=r[1];logoImage.setLayoutParams(lp);}
 }
 private final View.OnLayoutChangeListener panelListener=(v,l,t,r,b,ol,ot,or,ob)->placePanels();
 private void placePanels(){
  if(panels==null||panels.getWidth()<1)return;
  int[] bounds=StreamGeometry.presentationPanels(panels.getWidth(),panelPercent,panelLeft);
  place(slidePanel,bounds[0],bounds[1]);place(avatarPanel,bounds[2],bounds[3]);
 }
 private void place(View v,int x,int w){
  if(v==null)return;FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)v.getLayoutParams();
  if(lp.width!=w||lp.leftMargin!=x){lp.width=w;lp.leftMargin=x;v.setLayoutParams(lp);}
 }
 private void openAvatar(){
  if(avatarPanel==null||!presenting)return;
  WebView local=RendererHost.create(this);avatar=local;
  local.setWebViewClient(new RendererResourceGuard.Client(){
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest q){return true;}
   @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(v==avatar){avatar=null;RendererHost.release(v);avatarError("Renderer ตัวละครหยุดทำงาน");}return true;}
  });
  avatarPanel.addView(local,0,new FrameLayout.LayoutParams(-1,-1));
  // Wait for real measured dimensions before creating model textures.
  local.addOnLayoutChangeListener(avatarLoadListener);loadAvatarWhenSized();
 }
 private final View.OnLayoutChangeListener avatarLoadListener=(v,l,t,r,b,ol,ot,or,ob)->loadAvatarWhenSized();
 private void loadAvatarWhenSized(){
  if(avatar==null||avatarPanel==null||avatarPanel.getWidth()<2||avatarPanel.getHeight()<2||avatar.getWidth()<2||avatar.getHeight()<2)return;
  avatar.removeOnLayoutChangeListener(avatarLoadListener);
  WebView local=avatar;
  try{
   ModelLibrary.load(this,local,model,prefs.getBoolean("physics",true),true);
   verifyAvatar(local,android.os.SystemClock.uptimeMillis());
  }catch(Exception|LinkageError|OutOfMemoryError e){avatar=null;RendererHost.release(local);avatarError("เปิดโมเดลไม่ได้");}
 }
 private void verifyAvatar(WebView local,long start){
  if(!presenting||local!=avatar||closed)return;
  local.evaluateJavascript(RendererGate.READY_PROBE,value->{
   if(!presenting||local!=avatar||closed)return;
   int state=RendererGate.parse(value);
   if(RendererGate.ready(state)){if(avatarNotice!=null)avatarNotice.setVisibility(View.GONE);return;}
   if(state==-2||state==-3||RendererGate.expired(start,android.os.SystemClock.uptimeMillis())){avatar=null;RendererHost.release(local);avatarError("ตัวละครไม่พร้อม · กลับไปเปิดใหม่");return;}
   local.postDelayed(()->verifyAvatar(local,start),250);
  });
 }
 private void avatarError(String text){if(avatarNotice!=null){avatarNotice.setText(text);avatarNotice.setVisibility(View.VISIBLE);}}
 private final View.OnLayoutChangeListener layoutListener=(v,l,t,r,b,ol,ot,or,ob)->fit();
 private void fit(){
  if(stage==null||root.getWidth()<4||root.getHeight()<4)return;
  int w=root.getWidth()-root.getPaddingLeft()-root.getPaddingRight(),h=root.getHeight()-root.getPaddingTop()-root.getPaddingBottom();if(w<4||h<4)return;
  int selection=aspect.getSelectedItemPosition();int[] size=selection==2?new int[]{w,h}:StreamGeometry.fit(selection==1?3:16,selection==1?2:9,w,h);
  FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)stage.getLayoutParams();if(lp.width!=size[0]||lp.height!=size[1]){lp.width=size[0];lp.height=size[1];stage.setLayoutParams(lp);}
 }
 private void message(String text){if(notice!=null){notice.setText(text);notice.setVisibility(View.VISIBLE);}}
 private void fullscreen(boolean on){
  if(on)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  if(android.os.Build.VERSION.SDK_INT>=30){
   WindowInsetsController c=getWindow().getInsetsController();if(c!=null){if(on){c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);c.hide(WindowInsets.Type.systemBars());}else c.show(WindowInsets.Type.systemBars());}
  }else getWindow().getDecorView().setSystemUiVisibility(on?View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION:0);
 }
  private void leave(){
  presenting=false;source=null;root.removeOnLayoutChangeListener(layoutListener);
  if(panels!=null)panels.removeOnLayoutChangeListener(panelListener);if(avatar!=null)avatar.removeOnLayoutChangeListener(avatarLoadListener);
  WebView local=avatar;avatar=null;RendererHost.release(local);avatarPanel=null;avatarNotice=null;panels=null;slidePanel=null;
  WebView old=browser;browser=null;RendererHost.release(old);
  if(stage!=null){stage.removeOnLayoutChangeListener(decorationListener);root.removeView(stage);stage=null;}if(frameImage!=null)frameImage.setImageDrawable(null);if(logoImage!=null)logoImage.setImageDrawable(null);frameImage=null;logoImage=null;notice=null;
  root.getChildAt(0).setVisibility(View.VISIBLE);fullscreen(false);StudioStyle.systemBars(this,false);
 }
 @Override public void onBackPressed(){if(presenting){leave();return;}super.onBackPressed();}
 @Override protected void onPause(){if(browser!=null)browser.onPause();if(avatar!=null)avatar.onPause();super.onPause();}
 @Override protected void onResume(){super.onResume();if(browser!=null)browser.onResume();if(avatar!=null)avatar.onResume();}
 @Override protected void onDestroy(){closed=true;imageWorker.shutdownNow();if(presenting)leave();super.onDestroy();}
}
