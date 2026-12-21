package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.*;
import org.json.JSONObject;

/** One-time pairing and persistent read permission; automatic queue session control. */
public final class HubConnectActivity extends Activity {
 private static final int REQUEST_FILE=81,RESPONSE_FILE=82;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private HubCredentials credentials;private HubBootstrap pending;private LinearLayout page,sections;private TextView status;
 private Button request,accept,health,forget,receive,recoverReceipt,monitorButton;private Switch grant,connect,creatorGrant,publishGrant,diagnosticsGrant;
 private LinearLayout pairingPanel,permissionsCard,permissionPanel,advancedPanel;
 private TextView permissionState,deliveryState,pairingHint;
 private LinearLayout connectColumns,primaryColumn,secondaryColumn;
 private TextView permissionHint;
 private LinearLayout root;private ScrollView settingsScroll;private LiveCreatorPanel monitorPanel;private boolean monitorMode;private LiveRevisionWorkspace revisionWorkspace;private LiveCreatorShell monitorShell;
 private String selectedProject;private File selectedRoot;private LiveRevisionRef selectedRef;private boolean observingProject;private long selectionEpoch;
 private void acceptSelectedRevision(long revision){
  if(selectedProject!=null&&revision>0&&(selectedRef==null||revision>selectedRef.revision))selectedRef=LiveRevisionRef.local(selectedProject,revision);
 }
 private void observeSelectedProject(){
  if(selectedProject==null||observingProject)return;
  observingProject=true;selectedRef=null;long epoch=++selectionEpoch;
  CreatorProjectStore.observeCommits(projectCommit);
  final String id=selectedProject;final File path=selectedRoot;
  worker.execute(()->{long revision=0;try{
   CreatorProjectStore store=new CreatorProjectStore(path,RigDraftArchive.MAX_ARCHIVE);
   java.util.List<CreatorProjectStore.Revision> rows=store.revisions(id);if(!rows.isEmpty())revision=rows.get(0).number;
  }catch(Exception ignored){}final long found=revision;
   ui.post(()->{if(closed||!observingProject||selectionEpoch!=epoch)return;acceptSelectedRevision(found);refresh();});
  });
 }
 private void unobserveSelectedProject(){if(observingProject){observingProject=false;++selectionEpoch;CreatorProjectStore.unobserveCommits(projectCommit);selectedRef=null;}}
 private TextView taskState;private ProgressBar taskBar;private Switch taskNotifications;
 private TextView queueState;private final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
 private final Runnable tick=new Runnable(){public void run(){if(!closed){refresh();ui.postDelayed(this,1000);}}};
 private volatile boolean closed=false;private boolean busy=false;
 private final CreatorProjectStore.CommitListener projectCommit=(path,id,revision)->ui.post(()->{
  if(!observingProject||closed||!path.equals(selectedRoot)||!id.equals(selectedProject))return;
  acceptSelectedRevision(revision);refresh();
 });

 private String notice="";
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private TextView label(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(StudioLayout.INK);v.setPadding(0,dp(5),0,dp(8));page.addView(v);return v;}
 private Button btn(String s,Runnable run){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->{if(!busy)run.run();});LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);page.addView(b,p);StudioStyle.button(b,false);return b;}
 private Switch setting(String title,Runnable action){Switch v=new Switch(this);v.setText(title);v.setTextSize(15);v.setTextColor(StudioLayout.INK);v.setMinimumHeight(dp(56));v.setPadding(dp(4),dp(8),dp(4),dp(8));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);page.addView(v,p);v.setOnClickListener(b->{if(!busy)action.run();refresh();});return v;}
 private static void checked(Switch v,boolean value){if(v.isChecked()!=value)v.setChecked(value);}
 private void section(String title){page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(14),dp(10),dp(14),dp(12));StudioStyle.panel(page);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);sections.addView(page,p);label(title,18).setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);}
 private void browser(String path){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(HubBootstrap.ORIGIN+path)));}catch(Exception e){show("ไม่พบเบราว์เซอร์");}}
 private boolean idle(){return !AvatarService.running&&!AvatarService.streamFinalizing&&!BackgroundVoiceService.busy;}
 @Override public void onCreate(Bundle saved){super.onCreate(saved);if(SbrApplication.redirectIfRecovery(this))return;
  if(!HubBootstrap.enabled()){finish();return;}
  credentials=new HubCredentials(this);
  String chosen=getIntent().getStringExtra("live_project_id");if(chosen!=null){if(!idle()||!ProjectSelection.valid(chosen)||!HubQueueService.running||!credentials.creatorGranted()){finish();return;}selectedProject=chosen;selectedRoot=new File(getFilesDir(),"rig-drafts-v1");}
  ScrollView scroll=new ScrollView(this);settingsScroll=scroll;page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(12),dp(6),dp(12),dp(12));page.setBackgroundColor(StudioLayout.BG);scroll.setFillViewport(true);scroll.addView(page);sections=page;root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  installSystemBarInsets();setContentView(root);root.requestApplyInsets();
  // Keep the permission and transport logic intact; only group the existing controls.
  LinearLayout header=page;
  LinearLayout titleRow=new LinearLayout(this);titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
  Button back=new Button(this);back.setText("‹");back.setContentDescription("กลับ");StudioStyle.button(back,false);back.setOnClickListener(v->onBackPressed());titleRow.addView(back,new LinearLayout.LayoutParams(-2,-2));
  TextView title=new TextView(this);title.setText("Connect Hub");StudioStyle.title(title);titleRow.addView(title,new LinearLayout.LayoutParams(0,-2,1));header.addView(titleRow);
  connectColumns=new LinearLayout(this);header.addView(connectColumns,new LinearLayout.LayoutParams(-1,-2));
  primaryColumn=new LinearLayout(this);primaryColumn.setOrientation(LinearLayout.VERTICAL);connectColumns.addView(primaryColumn);
  secondaryColumn=new LinearLayout(this);secondaryColumn.setOrientation(LinearLayout.VERTICAL);connectColumns.addView(secondaryColumn);layoutConnect(getResources().getConfiguration());
  sections=primaryColumn;
  section("Connect");
  status=label("",17);StudioStyle.status(status);status.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
  permissionState=label("",14);deliveryState=label("",14);queueState=label("",15);
  taskState=label("",14);taskState.setOnClickListener(v->browser("/"));taskBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);taskBar.setProgressTintList(android.content.res.ColorStateList.valueOf(StudioLayout.PURPLE));taskBar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(StudioLayout.PURPLE));page.addView(taskBar,new LinearLayout.LayoutParams(-1,dp(8)));
  connect=setting("เชื่อมต่อ ChatGPT",this::toggleSession);
  monitorButton=btn("เปิด Live Monitor",()->showMonitor(true));StudioStyle.button(monitorButton,true);
  btn("จัดการอุปกรณ์บน Hub",()->browser("/devices"));
  section("จับคู่อุปกรณ์");pairingPanel=page;
  pairingHint=label("",14);
  request=btn("สร้างไฟล์คำขอจับคู่",this::makeRequest);
  accept=btn("นำเข้าไฟล์ตอบกลับ (.json)",this::pickResponse);
  sections=secondaryColumn;
  section("สิทธิ์ในแอป");
  permissionsCard=page;permissionPanel=new LinearLayout(this);permissionPanel.setOrientation(LinearLayout.VERTICAL);permissionsCard.addView(permissionPanel,new LinearLayout.LayoutParams(-1,-2));page=permissionPanel;
  grant=setting("อ่านข้อมูล",this::toggleGrant);
  creatorGrant=setting("สร้างและแก้ไขโมเดล",this::toggleCreator);
  publishGrant=setting("เพิ่มโมเดลเข้าคลัง",this::togglePublish);
  diagnosticsGrant=setting("อนุญาตอ่าน Log ระยะไกล",this::toggleDiagnostics);
  permissionHint=label("",13);
  page=permissionsCard;
  section("เครื่องมือ");
  taskNotifications=setting("แจ้งเตือนความคืบหน้า Connect",()->{boolean enabled=taskNotifications.isChecked();HubTaskNotice.setEnabled(this,enabled);if(enabled&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},83);});
  LinearLayout advancedCard=page;
  Button advancedToggle=btn("รายละเอียดและการกู้คืน +",()->{});
  advancedPanel=new LinearLayout(this);advancedPanel.setOrientation(LinearLayout.VERTICAL);advancedPanel.setVisibility(android.view.View.GONE);advancedCard.addView(advancedPanel,new LinearLayout.LayoutParams(-1,-2));page=advancedPanel;
  advancedToggle.setOnClickListener(v->{boolean open=advancedPanel.getVisibility()!=android.view.View.VISIBLE;advancedPanel.setVisibility(open?android.view.View.VISIBLE:android.view.View.GONE);advancedToggle.setText(open?"รายละเอียดและการกู้คืน −":"รายละเอียดและการกู้คืน +");});
  receive=btn("รับคำสั่งด้วยตนเอง",()->{HubQueueService.signal();show("ขอตรวจคิวด้วยตนเองแล้ว");});
  recoverReceipt=btn("กู้ Receipt เดิม (ไม่ส่งไฟล์ซ้ำ)",()->{HubQueueService.signalReceiptRecovery();show("ขอตรวจ Receipt ของคำสั่งเดิมแล้ว");});
  health=btn("ตรวจสอบ Hub / FCM ใหม่",this::checkHealth);
  btn("ตรวจประสิทธิภาพและปัญหา",()->startActivity(new Intent(this,DiagnosticsActivity.class)));
  label("APK "+BuildConfig.VERSION_NAME+" · "+HubQueueContract.CAPABILITY,12).setTextColor(StudioLayout.MUTED);
  forget=btn("ลืมการจับคู่ในแอป",this::forgetDialog);StudioStyle.destructiveButton(forget);
  page=advancedCard;
  refresh();if(selectedProject!=null||getIntent().getBooleanExtra("live_monitor",false))showMonitor(true);
 }
 private void layoutConnect(android.content.res.Configuration c){
  if(connectColumns==null)return;
  boolean wide=StudioLayout.rail(c.screenWidthDp,c.screenHeightDp);
  connectColumns.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  connectColumns.setGravity(android.view.Gravity.TOP);
  LinearLayout.LayoutParams a=wide?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2);
  a.rightMargin=wide?dp(16):0;primaryColumn.setLayoutParams(a);
  secondaryColumn.setLayoutParams(wide?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2));
 }
 /** One inset owner for both Connect settings and Live Monitor.
  * Android 15 enforces edge-to-edge for target 35; keep controls inside
  * system bars and cutouts without adding fixed dp padding on top. */
 private void installSystemBarInsets(){
  if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
  else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
  root.setOnApplyWindowInsetsListener((v,i)->{
   if(Build.VERSION.SDK_INT>=30){
    android.graphics.Insets safe=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
    v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
   }else{
    android.view.DisplayCutout cut=i.getDisplayCutout();
    v.setPadding(Math.max(i.getSystemWindowInsetLeft(),cut==null?0:cut.getSafeInsetLeft()),
     Math.max(i.getSystemWindowInsetTop(),cut==null?0:cut.getSafeInsetTop()),
     Math.max(i.getSystemWindowInsetRight(),cut==null?0:cut.getSafeInsetRight()),
     Math.max(i.getSystemWindowInsetBottom(),cut==null?0:cut.getSafeInsetBottom()));
   }
   return i;
  });
  styleSystemBars(false);
 }
 private void styleSystemBars(boolean dark){
  int color=dark?StudioLayout.DARK_BG:StudioLayout.BG;
  root.setBackgroundColor(color);
  getWindow().setStatusBarColor(color);getWindow().setNavigationBarColor(color);
  if(Build.VERSION.SDK_INT>=30){
   WindowInsetsController controller=getWindow().getInsetsController();
   int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
   if(controller!=null)controller.setSystemBarsAppearance(dark?0:mask,mask);
  }else{
   View decor=getWindow().getDecorView();
   int mask=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
   decor.setSystemUiVisibility((decor.getSystemUiVisibility()&~mask)|(dark?0:mask));
  }
 }
 private void showMonitor(boolean show){
  if(show&&!idle()){show("พักการแสดงผลโมเดลระหว่างใช้ Studio / Voice");return;}
  if(monitorMode==show)return;monitorMode=show;monitorShell=null;if(revisionWorkspace!=null){revisionWorkspace.close();revisionWorkspace=null;}
  root.removeAllViews();
  root.setOrientation(LinearLayout.VERTICAL);styleSystemBars(show);root.requestApplyInsets();
  if(!show){monitorPanel=null;root.addView(settingsScroll,new LinearLayout.LayoutParams(-1,0,1));refresh();return;}
  monitorShell=new LiveCreatorShell(this,()->showMonitor(false),()->{HubQueueService.stop(this);show("ปิด Connect แล้ว");},()->{if(HubQueueService.running||!idle()){Toast.makeText(this,"ปิด Connect และ Studio ก่อนเปิด Replay",Toast.LENGTH_LONG).show();return;}startActivity(new Intent(this,ReplayActivity.class));});
  revisionWorkspace=monitorShell.revision;if(selectedProject!=null){revisionWorkspace.selectProject(selectedProject);monitorShell.selectedProject();}monitorPanel=monitorShell.panel;root.addView(monitorShell,new LinearLayout.LayoutParams(-1,0,1));refresh();
 }
 @Override public void onConfigurationChanged(android.content.res.Configuration c){super.onConfigurationChanged(c);layoutConnect(c);if(monitorShell!=null)monitorShell.layout(c);root.requestApplyInsets();}
 private void show(String s){notice=s;refresh();}
 private static void changed(TextView view,String value){if(!value.contentEquals(view.getText()))view.setText(value);}
 private static void visible(android.view.View view,boolean value){int next=value?android.view.View.VISIBLE:android.view.View.GONE;if(view.getVisibility()!=next)view.setVisibility(next);}
 private void toggleSession(){
  if(HubQueueService.running){HubQueueService.stop(this);show("กำลังหยุด Connect");return;}
  if(!credentials.exists()){makeRequest();return;}
  if(!credentials.readGranted()){toggleGrant();return;}
  try{show(HubQueueService.start(this)?"กำลังเปิด Connect":"เริ่ม Connect ไม่สำเร็จ");}catch(Exception e){show("เริ่ม Connect ไม่สำเร็จ");}
 }
 private void refresh(){if(closed||status==null)return;
  boolean paired=credentials.exists(),allowed=credentials.readGranted(),creator=credentials.creatorGranted(),running=HubQueueService.running;
  boolean fresh=pending!=null&&pending.fresh(System.currentTimeMillis());
  String state=paired?"มีข้อมูลจับคู่ในเครื่อง":"ยังไม่ได้จับคู่";
  if(!paired&&fresh)state="รอนำเข้าไฟล์ตอบกลับจาก Hub";
  if(running)state="Connect เปิดอยู่";else if(paired)state="Connect ปิดอยู่ · จับคู่แล้ว";if(!notice.isEmpty())state+="\n"+notice;changed(status,state);status.setTextColor(running?StudioLayout.PURPLE:StudioLayout.INK);
  changed(permissionState,paired?(creator?"สิทธิ์ในแอป: สร้างและแก้ไข Draft"+(credentials.publishGranted()?" · เพิ่มโมเดลเข้าคลังได้":""):allowed?"สิทธิ์ในแอป: อ่านข้อมูล":"สิทธิ์ในแอป: ยังไม่ได้อนุญาต"):"ต้องจับคู่ก่อนอนุญาตสิทธิ์");
  changed(deliveryState,HubWakePolicy.deliveryLabel(BuildConfig.FIREBASE_ENABLED,running,HubQueueService.delivery,HubQueueService.receivedFcm));
  changed(queueState,!running&&credentials.timedOut()?"Android พัก Connect · เปิดใหม่ได้โดยใช้สิทธิ์เดิม":HubQueueService.status);
  visible(queueState,running||credentials.timedOut());visible(deliveryState,paired);visible(permissionState,paired);
  changed(pairingHint,fresh?"1. เปิด Hub และนำเข้าไฟล์คำขอ\n2. บันทึกไฟล์ตอบกลับที่เข้ารหัส แล้วนำเข้าที่นี่":"เริ่มสร้างไฟล์คำขอจับคู่ แล้วเปิด Hub เพื่อยืนยันอุปกรณ์");
  visible(pairingPanel,!paired);visible(accept,!paired&&fresh);
  changed(request,fresh?"สร้างคำขอใหม่":"สร้างไฟล์คำขอจับคู่");
  request.setEnabled(!busy&&!paired&&idle());accept.setEnabled(!busy&&!paired&&fresh&&idle());
  visible(connect,paired);visible(receive,paired&&running);if(recoverReceipt!=null)visible(recoverReceipt,paired&&running&&creator);visible(monitorButton,paired);
  HubTaskProgress.View task=HubTaskNotice.snapshot();boolean showTask=allowed&&running&&task.visible;visible(taskState,showTask);visible(taskBar,showTask&&task.active);if(showTask){changed(taskState,task.title+"\n"+task.detail+"\nอัปเดต "+new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.getDefault()).format(new java.util.Date(task.updated*1000))+" · แตะเพื่อจัดการบน Hub");taskBar.setIndeterminate(!task.determinate());if(task.determinate())taskBar.setProgress(task.percent());}checked(taskNotifications,HubTaskNotice.enabled(this)&&(Build.VERSION.SDK_INT<33||checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==android.content.pm.PackageManager.PERMISSION_GRANTED));
  checked(connect,running);connect.setEnabled(!busy&&(running||allowed));receive.setEnabled(!busy&&running);monitorButton.setEnabled(!busy&&idle());
  health.setEnabled(!busy&&paired);forget.setEnabled(!busy&&!running&&idle()&&(paired||pending!=null));
  visible(permissionsCard,paired);visible(permissionPanel,paired);
  checked(grant,allowed);checked(creatorGrant,creator);checked(publishGrant,credentials.publishGranted());checked(diagnosticsGrant,!credentials.diagnosticsGrant().isEmpty());diagnosticsGrant.setEnabled(!busy&&allowed);
  grant.setEnabled(!busy&&paired);creatorGrant.setEnabled(!busy&&allowed&&(!running||creator));publishGrant.setEnabled(!busy&&creator&&(!running||credentials.publishGranted()));
  visible(permissionHint,running||!allowed||!creator);
  changed(permissionHint,running?"เพิกถอนสิทธิ์ได้ทันที · ปิด Connect ก่อนเพิ่มสิทธิ์":!allowed?"เปิดสิทธิ์อ่านก่อนเชื่อมต่อ":!creator?"เปิดสิทธิ์ Creator เพื่อแก้โมเดล":"");
  if(!allowed)HubQueueService.clearMonitor();if(!creator)HubQueueService.clearRevision();
  LiveRevisionRef actual=HubQueueService.monitorRevision(),shown=selectedProject==null?actual:selectedRef;
  LiveCreatorReview review=HubQueueService.monitorReview();
  if(selectedProject!=null&&(shown==null||!review.matches(shown.project,shown.revision)))review=LiveCreatorReview.empty();
  if(monitorPanel!=null)monitorPanel.render(HubQueueService.monitorSnapshot(),HubQueueService.status,allowed,review,shown,creator&&running);
  if(revisionWorkspace!=null)revisionWorkspace.update(shown,creator&&running,false);
 }
 @Override protected void onResume(){super.onResume();observeSelectedProject();if(revisionWorkspace!=null)revisionWorkspace.resume();ui.removeCallbacks(tick);tick.run();HubQueueService.signal();}
 @Override protected void onPause(){unobserveSelectedProject();if(revisionWorkspace!=null)revisionWorkspace.pause();ui.removeCallbacks(tick);super.onPause();}
 private void toggleDiagnostics(){
  if(!credentials.diagnosticsGrant().isEmpty()){try{credentials.grantDiagnostics(false);HubQueueService.refreshConnection();show("เพิกถอนสิทธิ์อ่าน Log แล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}return;}
  new AlertDialog.Builder(this).setTitle("อนุญาตอ่าน Diagnostics ผ่าน Hub")
   .setMessage("ให้ Hub ที่จับคู่ไว้ขออ่าน Log ที่กรองแล้วตามคำสั่งได้ย้อนหลังไม่เกิน 7 วัน เมื่อเปิดบันทึก Diagnostics ไม่รวมภาพ เสียง ชื่อไฟล์ รหัสผ่าน หรือ Token ไม่ส่งอัตโนมัติ ยกเลิกได้ทุกเวลา")
   .setNegativeButton("ยกเลิก",null).setPositiveButton("อนุญาต",(d,w)->{try{credentials.grantDiagnostics(true);HubQueueService.refreshConnection();show("บันทึกสิทธิ์อ่าน Log แล้ว · ต้องใช้ Hub ที่รองรับ");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}}).show();
 }
 private void togglePublish(){
  if(!credentials.creatorGranted())return;
  if(credentials.publishGranted()){try{credentials.grantPublish(null);HubQueueService.signal();show("ยกเลิกสิทธิ์เพิ่มโมเดลแล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}return;}
  if(HubQueueService.running)return;
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);
  EditText rights=new EditText(this);rights.setHint("เช่น ภาพที่สร้างเอง หรือภาพที่ได้รับอนุญาตให้ดัดแปลง");rights.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1500)});form.addView(rights);
  CheckBox confirm=new CheckBox(this);confirm.setText("ยืนยันว่ามีสิทธิ์ใช้และดัดแปลงภาพในขอบเขตที่ระบุ รวมถึงการนำเข้าคลังผ่าน ChatGPT");form.addView(confirm);
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("ให้สิทธิ์เพิ่มโมเดลเข้าคลัง").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("อนุญาต",null).create();
  dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{if(!confirm.isChecked()){rights.setError("กรุณายืนยันสิทธิ์");return;}try{credentials.grantPublish(rights.getText().toString());dialog.dismiss();show("บันทึกสิทธิ์เพิ่มโมเดลแล้ว");}catch(Exception e){rights.setError("ระบุที่มาและขอบเขตสิทธิ์อย่างน้อย 5 ตัวอักษร");}}));dialog.show();
 }
 private void toggleCreator(){
  if(credentials.creatorGranted()){try{credentials.grantCreator(false);HubQueueService.signal();show("ยกเลิกสิทธิ์ Creator แล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}return;}
  if(HubQueueService.running)return;
  new AlertDialog.Builder(this).setTitle("ให้สิทธิ์สร้างและแก้ไขโมเดล").setMessage("ให้ ChatGPT ผ่าน Hub ที่จับคู่ไว้รับและส่งภาพ PNG สร้างและแก้ Rig Draft ในเครื่อง ส่งภาพเลเยอร์และข้อมูล Mesh ออกตามคำสั่ง และย้อนรุ่นที่ยังเก็บไว้ได้ ไม่แก้ทับโมเดลที่เล่นอยู่ ไม่มีการลบโปรเจกต์ ยกเลิกได้ทันที").setNegativeButton("ยกเลิก",null).setPositiveButton("อนุญาต",(x,y)->{try{credentials.grantCreator(true);show("อนุญาต Creator แล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}}).show();
 }
 private void toggleGrant(){
  if(credentials.readGranted()){try{credentials.grantRead(false);HubReconnectNotice.clear(this);HubQueueService.clearMonitor();HubQueueService.stop(this);show("ยกเลิกสิทธิ์อ่านแล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}return;}
  new AlertDialog.Builder(this).setTitle("อนุญาต Connect อ่านข้อมูลในเครื่อง").setMessage("อนุญาตครั้งเดียวสำหรับรายชื่อโปรเจกต์ รุ่น รายชื่อโมเดล และสรุป Mesh ส่งผ่าน Hub ที่จับคู่ไว้โดยอัตโนมัติเมื่อเปิด Connect สามารถยกเลิกได้ ไม่รวมภาพ เสียง หรือแก้ไขไฟล์").setNegativeButton("ยกเลิก",null).setPositiveButton("อนุญาต",(x,y)->{try{credentials.grantRead(true);show("บันทึกสิทธิ์แล้ว · เปิด Connect ได้");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}}).show();
 }
 private void setBusy(boolean b,String s){busy=b;show(s);}
 private void makeRequest(){
  if(!idle()||credentials.exists()){show("หยุด Studio และล้างการจับคู่เดิมก่อน");return;}setBusy(true,"กำลังสร้างกุญแจชั่วคราว");
  worker.execute(()->{try{HubBootstrap draft=new HubBootstrap();runOnUiThread(()->{if(closed)return;pending=draft;setBusy(false,"เลือกตำแหน่งบันทึกคำขอ (ไม่มี Token)");Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"SBR-Avatar-Hub-Setup.json");try{startActivityForResult(pick,REQUEST_FILE);}catch(Exception e){show("เปิดตัวเลือกไฟล์ไม่ได้");}});}catch(Exception e){runOnUiThread(()->{if(!closed)setBusy(false,"สร้างกุญแจไม่สำเร็จ");});}});
 }
 private void pickResponse(){if(!idle()||pending==null||!pending.fresh(System.currentTimeMillis())){show("สร้างคำขอใหม่ก่อน");return;}try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),RESPONSE_FILE);}catch(Exception e){show("เปิดตัวเลือกไฟล์ไม่ได้");}}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(SbrApplication.recoveryBlocked()||isFinishing())return;if(res!=RESULT_OK||data==null||data.getData()==null||busy)return;
  if(pending==null)return;
  final Uri uri=data.getData();final HubBootstrap setup=pending;
  if(req==REQUEST_FILE){setBusy(true,"กำลังบันทึกคำขอสาธารณะ");worker.execute(()->{boolean ok=false;try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();JSONObject payload=new JSONObject().put("app_id",HubBootstrap.APP).put("public_key",setup.publicKey()).put("challenge",setup.challenge).put("wrap_hash",HubBootstrap.HASH);out.write(payload.toString().getBytes(StandardCharsets.UTF_8));ok=true;}catch(Exception ignored){}final boolean saved=ok;runOnUiThread(()->{if(!closed)setBusy(false,saved?"บันทึกคำขอแล้ว · เปิด Hub เพื่อรับไฟล์ตอบกลับ":"บันทึกคำขอไม่ได้");});});}
  else if(req==RESPONSE_FILE)new AlertDialog.Builder(this).setTitle("จับคู่กับ Hub ใหม่?").setMessage("จะอ่านเฉพาะไฟล์ตอบกลับที่เข้ารหัสตรงกับคำขอนี้ และส่ง pairing code ไปยัง "+HubBootstrap.ORIGIN+" เท่านั้น").setNegativeButton("ยกเลิก",null).setPositiveButton("จับคู่",(d,w)->performPair(uri,setup)).show();
 }
 private void performPair(Uri uri,HubBootstrap setup){
  if(!idle()||credentials.exists()||pending!=setup||!setup.fresh(System.currentTimeMillis())){show("คำขอหมดอายุหรือ Studio ทำงานอยู่");return;}
  // Consume locally before any network attempt. A lost pair response requires a fresh code.
  pending=null;setBusy(true,"กำลังตรวจ envelope และจับคู่ผ่าน HTTPS");
  worker.execute(()->{String message;byte[] raw=null,plaintext=null;try{
   raw=HubTransport.read(getContentResolver().openInputStream(uri),HubBootstrap.MAX_ENVELOPE);String json=new String(raw,StandardCharsets.UTF_8).trim();
   // Accept an outer JSON file or the existing relay's base64url-encoded JSON envelope.
   if(!json.startsWith("{"))json=new String(HubBootstrap.decode(json,HubBootstrap.MAX_ENVELOPE),StandardCharsets.UTF_8);
   JSONObject envelope=new JSONObject(json);
   if(envelope.has("origin")&&!HubBootstrap.ORIGIN.equals(envelope.getString("origin"))||envelope.has("app_id")&&!HubBootstrap.APP.equals(envelope.getString("app_id"))||envelope.has("challenge")&&!setup.challenge.equals(envelope.getString("challenge"))||envelope.has("wrap_hash")&&!HubBootstrap.HASH.equals(envelope.getString("wrap_hash")))throw new IOException("Wrong bootstrap metadata");
   plaintext=setup.unwrap(envelope.getString("wrapped_key"),envelope.getString("iv"),envelope.getString("ciphertext"),System.currentTimeMillis());
   JSONObject bootstrap=new JSONObject(new String(plaintext,StandardCharsets.UTF_8));
   if(!HubBootstrap.matching(bootstrap.getString("origin"),bootstrap.getString("app_id"),bootstrap.getString("challenge"),setup.challenge,bootstrap.getString("protocol"))||!HubBootstrap.unexpired(bootstrap.getLong("expires"),System.currentTimeMillis())||!HubBootstrap.token(bootstrap.getString("service_token"))||!HubBootstrap.token(bootstrap.getString("pairing_code")))throw new IOException("Invalid bootstrap");
   String name=(Build.MANUFACTURER+" "+Build.MODEL+" · Avatar").replaceAll("[\\p{Cntrl}]"," ");if(name.length()>80)name=name.substring(0,80);
   if(closed)throw new IOException("Closed");
   JSONObject paired=HubTransport.pair(bootstrap,name);
   credentials.save(paired);message="บันทึก installation ที่ Hub ส่งกลับแล้ว · เปิด Device Manager เพื่อยืนยัน แล้วกด Health";
  }catch(Exception e){message=publicError(e,"จับคู่ไม่สำเร็จ · สร้างคำขอใหม่และตรวจรูปแบบไฟล์/สิทธิ์ใน Hub");}
  finally{if(raw!=null)Arrays.fill(raw,(byte)0);if(plaintext!=null)Arrays.fill(plaintext,(byte)0);}
  final String msg=message;runOnUiThread(()->{if(!closed)setBusy(false,msg);});});
 }
 private static String publicError(Exception e,String fallback){String m=e.getMessage();return m!=null&&m.matches("Hub HTTP [0-9]{3}")?fallback+" ("+m+")":fallback;}
 private void checkHealth(){
  if(HubQueueService.running){HubQueueService.refreshConnection();show("ขอตรวจสถานะ Hub และลงทะเบียน FCM ใหม่แล้ว");return;}setBusy(true,"กำลังตรวจ Hub");
  worker.execute(()->{String message;try{JSONObject reply=HubTransport.health(credentials.read());String state=reply.optString("state",reply.optString("status",""));
   if("active".equals(state))message=HubWakePolicy.supported(reply)?"Hub พร้อมลงทะเบียน FCM · เปิดเชื่อมต่อเพื่อเริ่ม":"Hub เชื่อมต่อได้ · ฝั่งเว็บยังไม่เปิด FCM";
   else if("pending".equals(state)||"pending_confirmation".equals(state))message="Hub ตอบ Health · รอยืนยันใน Device Manager";
   else if("revoked".equals(state)||"expired".equals(state))message="Hub ตอบ Health · การเชื่อมต่อถูกเพิกถอนหรือหมดอายุ";
   else message="Hub ตอบ Health (HTTP 2xx JSON) · ตรวจสถานะ installation ใน Device Manager";
  }catch(Exception e){message=publicError(e,"Health ไม่ผ่าน · ตรวจอินเทอร์เน็ต สิทธิ์และการยืนยันบน Hub");}
   final String msg=message;runOnUiThread(()->{if(!closed)setBusy(false,msg);});});
 }
 private void forgetDialog(){if(!idle()||HubQueueService.running)return;new AlertDialog.Builder(this).setTitle("ลืมการจับคู่ในเครื่อง?").setMessage("ล้างไฟล์รับส่งชั่วคราว ไม่ลบโมเดลหรือ Draft ไม่ revoke อุปกรณ์บนเว็บโดยอัตโนมัติ กรุณา revoke installation เดิมจาก Device Manager ด้วย").setNegativeButton("ยกเลิก",null).setPositiveButton("ลืม",(d,w)->{if(!idle()||HubQueueService.running){show("รอให้ Studio และ Connect หยุดก่อน");return;}pending=null;HubQueueService.stop(this);try{credentials.forget();HubReconnectNotice.clear(this);HubQueueService.clearMonitor();setBusy(true,"กำลังล้างไฟล์รับส่งชั่วคราว");worker.execute(()->{String msg;try{HubAssetInbox.clearAll(new File(getFilesDir(),"connect-assets-v1"));msg="ล้างการจับคู่และไฟล์รับส่งแล้ว";}catch(Exception e){msg="ล้างการจับคู่แล้ว แต่ไฟล์ชั่วคราวล้างไม่ครบ";}final String result=msg;runOnUiThread(()->{if(!closed)setBusy(false,result);});});}catch(Exception e){show("ล้างข้อมูลไม่สำเร็จ");}}).show();}
 @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] results){super.onRequestPermissionsResult(requestCode,permissions,results);if(SbrApplication.recoveryBlocked()||isFinishing())return;if(requestCode==83&&results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)HubTaskNotice.setEnabled(this,true);refresh();}
 @Override public void onBackPressed(){if(busy)return;if(monitorMode){showMonitor(false);return;}super.onBackPressed();}
 @Override protected void onDestroy(){unobserveSelectedProject();if(revisionWorkspace!=null)revisionWorkspace.close();closed=true;pending=null;ui.removeCallbacks(tick);worker.shutdown();super.onDestroy();}
}
