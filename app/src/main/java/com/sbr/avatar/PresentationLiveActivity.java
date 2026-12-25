package com.sbr.avatar;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.*;
import android.webkit.*;
import android.widget.*;

/** First on-device presentation probe. Never captures a screen or attaches a native bridge. */
public final class PresentationLiveActivity extends Activity {
 private FrameLayout root,stage,panels;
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
  Button start=new Button(this);start.setText("เปิดหน้าจอนำเสนอ");StudioStyle.button(start,true);setup.addView(start);start.setOnClickListener(v->open());
  setup.addView(label("ทดลองตัวละครจาก Iki Engine · ยังไม่เปิดกล้องหรือเสียง AI · แชร์หน้าจอผ่าน Discord ด้วยตนเองหลังตรวจภาพ · กด Back เพื่อกลับ"));
  StudioStyle.content(this,root,false);
 }
 @android.annotation.SuppressLint("SetJavaScriptEnabled")
 private void open(){
  if(closed||presenting||root==null)return;
  String url=PresentationSource.open(link.getText().toString());if(url==null){link.setError("ใช้ลิงก์ Canva แบบ /view เท่านั้น");return;}
  if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){Toast.makeText(this,"หยุดเซสชันตัวละครหรือเสียงก่อน",Toast.LENGTH_SHORT).show();return;}
  boolean withAvatar=showAvatar.isChecked()&&!model.isEmpty()&&ModelLibrary.ids(this).contains(model);
  panelPercent=withAvatar?avatarWidth.getProgress()+15:0;panelLeft=avatarSide.getSelectedItemPosition()==1;
  prefs.edit().putInt("presentationAspect",aspect.getSelectedItemPosition()).putBoolean("presentationFrame",frame.isChecked()).putBoolean("presentationAvatar",showAvatar.isChecked()).putBoolean("presentationLeft",panelLeft).putInt("presentationPercent",avatarWidth.getProgress()+15).apply();
  source=url;presenting=true;
  android.view.inputmethod.InputMethodManager ime=getSystemService(android.view.inputmethod.InputMethodManager.class);if(ime!=null)ime.hideSoftInputFromWindow(link.getWindowToken(),0);link.clearFocus();title.clearFocus();
  // Shared host lifecycle, separate network-enabled presentation profile.
  // No JavaScript interface, local file access, mixed content or permission grants.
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
   @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(v==browser){browser=null;RendererHost.release(v);message("Browser หยุดทำงาน · กด Back เพื่อเปิดใหม่");}return true;}
  });
  stage=new FrameLayout(this);stage.setBackgroundColor(frame.isChecked()?StudioLayout.PURPLE:StudioLayout.DARK_BG);
  LinearLayout composition=new LinearLayout(this);composition.setOrientation(LinearLayout.VERTICAL);if(frame.isChecked())composition.setPadding(dp(6),dp(6),dp(6),dp(6));stage.addView(composition,new FrameLayout.LayoutParams(-1,-1));
  panels=new FrameLayout(this);panels.setBackgroundColor(StudioLayout.DARK_BG);composition.addView(panels,new LinearLayout.LayoutParams(-1,0,1));
  panels.addView(browser,new FrameLayout.LayoutParams(1,-1));
  if(withAvatar){
   avatarPanel=new FrameLayout(this);avatarPanel.setBackgroundColor(StudioLayout.DARK_PANEL);panels.addView(avatarPanel,new FrameLayout.LayoutParams(1,-1));
   avatarNotice=new TextView(this);avatarNotice.setTextColor(Color.WHITE);avatarNotice.setGravity(Gravity.CENTER);avatarNotice.setText("กำลังโหลดตัวละคร");avatarPanel.addView(avatarNotice,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
  }
  panels.addOnLayoutChangeListener(panelListener);
  String caption=title.getText().toString().trim();if(!caption.isEmpty()){
   TextView bar=new TextView(this);bar.setText(caption);bar.setTextColor(Color.WHITE);bar.setTextSize(16);bar.setGravity(Gravity.CENTER);bar.setPadding(dp(8),dp(4),dp(8),dp(4));bar.setMaxLines(1);bar.setEllipsize(android.text.TextUtils.TruncateAt.END);bar.setBackgroundColor(StudioLayout.DARK_PANEL);composition.addView(bar);
  }
  notice=new TextView(this);notice.setTextColor(Color.WHITE);notice.setBackgroundColor(StudioLayout.DARK_PANEL);notice.setPadding(dp(12),dp(8),dp(12),dp(8));notice.setVisibility(View.GONE);stage.addView(notice,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
  FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER);root.addView(stage,lp);
  root.getChildAt(0).setVisibility(View.GONE);
  root.addOnLayoutChangeListener(layoutListener);fit();fullscreen(true);browser.loadUrl(source);if(withAvatar)openAvatar();
 }
 private final View.OnLayoutChangeListener panelListener=(v,l,t,r,b,ol,ot,or,ob)->placePanels();
 private void placePanels(){
  if(panels==null||panels.getWidth()<1)return;
  int[] bounds=StreamGeometry.presentationPanels(panels.getWidth(),panelPercent,panelLeft);
  place(browser,bounds[0],bounds[1]);place(avatarPanel,bounds[2],bounds[3]);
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
  avatarPanel.addOnLayoutChangeListener(avatarLoadListener);loadAvatarWhenSized();
 }
 private final View.OnLayoutChangeListener avatarLoadListener=(v,l,t,r,b,ol,ot,or,ob)->loadAvatarWhenSized();
 private void loadAvatarWhenSized(){
  if(avatar==null||avatarPanel==null||avatarPanel.getWidth()<2||avatarPanel.getHeight()<2||avatar.getWidth()<2||avatar.getHeight()<2)return;
  avatarPanel.removeOnLayoutChangeListener(avatarLoadListener);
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
  if(panels!=null)panels.removeOnLayoutChangeListener(panelListener);if(avatarPanel!=null)avatarPanel.removeOnLayoutChangeListener(avatarLoadListener);
  WebView local=avatar;avatar=null;RendererHost.release(local);avatarPanel=null;avatarNotice=null;panels=null;
  WebView old=browser;browser=null;RendererHost.release(old);
  if(stage!=null){root.removeView(stage);stage=null;}notice=null;
  root.getChildAt(0).setVisibility(View.VISIBLE);fullscreen(false);StudioStyle.systemBars(this,false);
 }
 @Override public void onBackPressed(){if(presenting){leave();return;}super.onBackPressed();}
 @Override protected void onPause(){if(browser!=null)browser.onPause();if(avatar!=null)avatar.onPause();super.onPause();}
 @Override protected void onResume(){super.onResume();if(browser!=null)browser.onResume();if(avatar!=null)avatar.onResume();}
 @Override protected void onDestroy(){closed=true;if(presenting)leave();super.onDestroy();}
}
