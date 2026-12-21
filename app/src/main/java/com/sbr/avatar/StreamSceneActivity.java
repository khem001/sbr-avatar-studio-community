package com.sbr.avatar;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Point;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;

/** Actual model preview on a neutral background; no live game capture or additional encoder. */
public final class StreamSceneActivity extends Activity {
 private SharedPreferences p;private WebView web;private FrameLayout scene;private TextView hint;
 private int[] b,output,content,rect;private int nx,ny,size,corner;private float dx,dy;private boolean down=false,closed=false,loaded=false;
 private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
 @Override public void onCreate(Bundle state){
  super.onCreate(state);if(SbrApplication.redirectIfRecovery(this))return;if(AvatarService.running||AvatarService.streamFinalizing){finish();return;}
  p=getSharedPreferences("avatar",0);String id=getIntent().getStringExtra("model");if(!ModelLibrary.iki(id)||!ModelLibrary.ids(this).contains(id)){Toast.makeText(this,"เลือกโมเดล SBR Mesh V3 ก่อน",Toast.LENGTH_SHORT).show();finish();return;}
  int profile=StreamGeometry.profile(p.getInt("streamQuality",0)),frame=StreamGeometry.clamp(p.getInt("streamFrame",1),0,3);
  Point sc=new Point();getWindowManager().getDefaultDisplay().getRealSize(sc);
  output=StreamGeometry.output(sc.x,sc.y,profile,p.getInt("streamAspect",0),2,2);content=StreamGeometry.fit(sc.x,sc.y,output[0],output[1]);b=StreamGeometry.buffer(profile,frame);
  nx=p.getInt("streamX",-1);ny=p.getInt("streamY",-1);size=p.getInt("streamSize",20);corner=p.getInt("streamCorner",0);
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(16),dp(16),dp(16),dp(16));root.setBackgroundColor(StudioLayout.BG);
  TextView title=new TextView(this);title.setText("Scene Layout · "+output[0]+" × "+output[1]);StudioStyle.title(title);root.addView(title);
  hint=new TextView(this);hint.setText("ลากตัวละครไปยังตำแหน่งที่ต้องการ · พื้นเทาแทนภาพเกม (ไม่ใช่ภาพจับจอจริง)");root.addView(hint);
  FrameLayout area=new FrameLayout(this);root.addView(area,new LinearLayout.LayoutParams(-1,0,1));scene=new FrameLayout(this);scene.setBackgroundColor(0xff171920);FrameLayout.LayoutParams sp=new FrameLayout.LayoutParams(1,1,Gravity.CENTER);area.addView(scene,sp);
  View game=new View(this);game.setBackgroundColor(0xff52596a);scene.addView(game,new FrameLayout.LayoutParams(1,1));
  web=RendererHost.create(this);web.setWebViewClient(new RendererResourceGuard.Client(){
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest q){return true;}
   @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){if(v==web){web=null;RendererHost.release(v);hint.setText("Renderer หยุดทำงาน · กลับไปเปิดใหม่");}return true;}
  });scene.addView(web,new FrameLayout.LayoutParams(1,1));
  View touch=new View(this);touch.setContentDescription("ลากเพื่อจัดตำแหน่งตัวละคร");scene.addView(touch,new FrameLayout.LayoutParams(-1,-1));touch.setOnTouchListener((v,e)->move(e));
  SeekBar zoom=new SeekBar(this);zoom.setMax(23);zoom.setProgress(StreamGeometry.clamp(size,12,35)-12);root.addView(zoom);zoom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar v){}public void onStopTrackingTouch(SeekBar v){save();}public void onProgressChanged(SeekBar v,int n,boolean user){size=n+12;place();}});
  Button reset=new Button(this);reset.setText("คืนตำแหน่ง");StudioStyle.button(reset,false);root.addView(reset);reset.setOnClickListener(v->{nx=ny=-1;place();save();});
  Button done=new Button(this);done.setText("บันทึกตำแหน่งและกลับ");StudioStyle.button(done,true);root.addView(done);done.setOnClickListener(v->{save();finish();});
  StudioStyle.content(this,root,false);
  final String modelId=id;
  scene.addOnLayoutChangeListener((vv,x,y,rr,bb,ox,oy,orr,obb)->{if(closed||scene.getWidth()<4||scene.getHeight()<4)return;FrameLayout.LayoutParams gp=(FrameLayout.LayoutParams)game.getLayoutParams();int gw=scaleX(content[0]),gh=scaleY(content[1]);if(gp.width!=gw||gp.height!=gh){gp.width=gw;gp.height=gh;gp.leftMargin=scaleX((output[0]-content[0])/2);gp.topMargin=scaleY((output[1]-content[1])/2);game.setLayoutParams(gp);}place();if(!loaded){loaded=true;web.post(()->{if(!closed&&web!=null)try{ModelLibrary.loadStream(this,web,modelId,frame,true);}catch(Exception ex){hint.setText("โหลดโมเดลไม่ได้: "+ex.getMessage());}});}});
  area.addOnLayoutChangeListener((v,x,y,rr,bb,ox,oy,orr,obb)->{int w=area.getWidth(),h=area.getHeight();if(w<4||h<4)return;int[] f=StreamGeometry.fit(output[0],output[1],w,h);FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)scene.getLayoutParams();if(lp.width!=f[0]||lp.height!=f[1]){lp.width=f[0];lp.height=f[1];scene.setLayoutParams(lp);}});
 }
 private int scaleX(int n){return Math.round(n*scene.getWidth()/(float)output[0]);}
 private int scaleY(int n){return Math.round(n*scene.getHeight()/(float)output[1]);}
 private void place(){
  if(web==null||scene.getWidth()<2||scene.getHeight()<2)return;
  rect=StreamGeometry.scene(output[0],output[1],content[0],content[1],size,corner,nx,ny,b[0],b[1]);
  FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)web.getLayoutParams();int ww=Math.max(1,scaleX(rect[2])),hh=Math.max(1,scaleY(rect[3]));
  if(lp.width!=ww||lp.height!=hh){lp.width=ww;lp.height=hh;web.setLayoutParams(lp);}
  web.setTranslationX(scaleX(rect[0]));web.setTranslationY(scaleY(output[1]-rect[1]-rect[3]));
 }
 private boolean move(MotionEvent e){
  if(rect==null)return true;
  if(e.getActionMasked()==MotionEvent.ACTION_DOWN){dx=e.getX()-scaleX(rect[0]);dy=e.getY()-scaleY(output[1]-rect[1]-rect[3]);down=true;return true;}
  if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&down){
   int[] lo=StreamGeometry.scene(output[0],output[1],content[0],content[1],size,corner,0,0,b[0],b[1]),hi=StreamGeometry.scene(output[0],output[1],content[0],content[1],size,corner,1000,1000,b[0],b[1]);
   float x=(e.getX()-dx)*output[0]/Math.max(1,scene.getWidth()),y=output[1]-(e.getY()-dy)*output[1]/Math.max(1,scene.getHeight())-rect[3];
   nx=StreamGeometry.clamp(Math.round((x-lo[0])*1000/Math.max(1,hi[0]-lo[0])),0,1000);ny=StreamGeometry.clamp(Math.round((y-lo[1])*1000/Math.max(1,hi[1]-lo[1])),0,1000);place();return true;
  }
  if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){down=false;save();}return true;
 }
 private void save(){if(p!=null)p.edit().putInt("streamX",nx).putInt("streamY",ny).putInt("streamSize",size).apply();}
 @Override protected void onPause(){save();if(web!=null)web.onPause();super.onPause();}
 @Override protected void onResume(){super.onResume();if(web!=null)web.onResume();}
 @Override protected void onDestroy(){closed=true;if(web!=null){WebView old=web;web=null;RendererHost.release(old);}super.onDestroy();}
}
