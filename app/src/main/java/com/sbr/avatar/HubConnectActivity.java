package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.view.WindowManager;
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
 private Button request,accept,health,forget,grant,connect,disconnect,creatorGrant,publishGrant;
 private HubPosePreview posePreview;
 private LinearLayout root;private ScrollView settingsScroll;private FrameLayout previewHost;private LiveCreatorPanel monitorPanel;private boolean monitorMode;private LiveRevisionWorkspace revisionWorkspace;
 private TextView queueState;private Switch fallbackSwitch;private final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
 private final Runnable tick=new Runnable(){public void run(){if(!closed){refresh();ui.postDelayed(this,1000);}}};
 private volatile boolean closed=false;private boolean busy=false;
 private String notice="";
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private TextView label(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(0xff292638);v.setPadding(0,dp(5),0,dp(8));page.addView(v);return v;}
 private Button btn(String s,Runnable run){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->{if(!busy)run.run();});page.addView(b);StudioStyle.sectionButton(b,false);return b;}
 private void section(String title){page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(14),dp(10),dp(14),dp(12));StudioStyle.panel(page);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);sections.addView(page,p);label(title,19).setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);}
 private void browser(String path){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(HubBootstrap.ORIGIN+path)));}catch(Exception e){show("ไม่พบเบราว์เซอร์");}}
 private boolean idle(){return !AvatarService.running&&!AvatarService.streamFinalizing&&!BackgroundVoiceService.busy;}
 @Override public void onCreate(Bundle saved){super.onCreate(saved);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  if(!HubBootstrap.enabled()){finish();return;}
  credentials=new HubCredentials(this);if(!idle()){finish();return;}
  ScrollView scroll=new ScrollView(this);settingsScroll=scroll;page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(18),dp(14),dp(18),dp(16));page.setBackgroundColor(0xfff6f5f9);scroll.addView(page);sections=page;root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);previewHost=new FrameLayout(this);previewHost.setVisibility(android.view.View.GONE);LinearLayout.LayoutParams previewSize=new LinearLayout.LayoutParams(dp(280),dp(355));previewSize.gravity=android.view.Gravity.CENTER_HORIZONTAL;root.addView(previewHost,previewSize);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);posePreview=new HubPosePreview(this,previewHost);
  section("SBR Connect Hub");label("Avatar · sbr-hub/1",14);status=label("",16);
  btn("Live Creator Monitor",()->showMonitor(true));
  btn("เปิด Avatar Creator Studio",()->browser("/avatar"));btn("เปิด Device Manager",()->browser("/devices"));
  section("จับคู่อุปกรณ์ · ไฟล์เข้ารหัส");
  label("1. สร้างไฟล์คำขอที่มีเฉพาะ public key และ challenge\n2. ใช้หน้าเจ้าของ Hub เพื่อส่งคำขอไป bootstrap\n3. นำไฟล์ตอบกลับที่เข้ารหัสกลับมาแอปนี้ภายใน 10 นาที\n4. ยืนยัน installation ใน Device Manager แล้วกด Health",14);
  label("หน้าเว็บต้องรองรับการส่งออก encrypted bootstrap สำหรับ Avatar ตาม Contract 1 · ยังไม่ได้ยืนยันว่าหน้า production มีปุ่มนี้",13);
  request=btn("สร้างและส่งออกคำขอจับคู่",this::makeRequest);
  accept=btn("นำเข้า encrypted bootstrap (.json)",this::pickResponse);
  health=btn("ตรวจสอบ Health ผ่าน HTTPS",this::checkHealth);
  forget=btn("ลืมการจับคู่ในแอป",this::forgetDialog);
  section("สิทธิ์และการเชื่อมต่อ");
  queueState=label("",15);
  label("อนุญาตครั้งเดียวสำหรับอ่านรายชื่อโปรเจกต์ รุ่น และสรุป Mesh จากเครื่อง · ส่งผลกลับอัตโนมัติเมื่อ Hub รองรับคิว · สิทธิ์อ่านพื้นฐานไม่รวมภาพ ไมค์ หรือการเขียนทับไฟล์",14);
  grant=btn("อนุญาตสิทธิ์อ่าน",this::toggleGrant);
  creatorGrant=btn("อนุญาต Creator",this::toggleCreator);
  publishGrant=btn("อนุญาตเพิ่มโมเดลเข้าคลัง",this::togglePublish);
  label("เพิ่มเฉพาะสำเนาโมเดลที่ผ่านการตรวจ ไม่เปลี่ยนตัวละครที่กำลังใช้งาน · ต้องระบุสิทธิ์ภาพด้วยตนเองครั้งเดียวสำหรับงานที่อนุญาต",13);
  label("Preview และ Pose Test: เปิดหน้า Connect ไว้เพื่อเรนเดอร์ภาพจริง · ไม่เปิดกล้องหรือไมค์",13);
  label("AI หลัก: ChatGPT ผ่านปลั๊กอิน · แอปใช้เครื่องมือพิกเซลและ Rig ตามคำสั่ง · Local Image AI เป็นทางเลือก Legacy ตอน Build เท่านั้น ไม่เรียกผ่าน Connect",14);
  connect=btn("เปิด Connect",()->{if(!idle()||!credentials.readGranted())return;try{startForegroundService(new Intent(this,HubQueueService.class).setAction("START"));show("กำลังเปิด Connect");}catch(Exception e){show("เริ่ม Connect ไม่สำเร็จ");}});
  disconnect=btn("ปิด Connect",()->{stopService(new Intent(this,HubQueueService.class));show("ปิด Connect แล้ว");});
  StudioStyle.button(connect,true);
  section("การรับคำสั่ง");fallbackSwitch=new Switch(this);fallbackSwitch.setText("Polling สำรองทุก 60 วินาที (ค่าเริ่มต้นปิด)");fallbackSwitch.setChecked(credentials.fallbackPolling());page.addView(fallbackSwitch);
  fallbackSwitch.setOnCheckedChangeListener((v,checked)->{credentials.fallbackPolling(checked);HubQueueService.signal();});
  label("FCM เป็นหลัก · ดึงคิวเมื่อมีสัญญาณหรือเปิด Connect · ไม่ตรวจต่อเนื่องเมื่อคิวว่างและปิด Polling สำรอง · ต้องอาศัย Hub ที่รองรับ FCM",13);
  label("Connect ยังใช้บริการที่มีการแจ้งเตือนเมื่อสลับแอป · ไม่เริ่มเองหลังรีบูตหรือถูกระบบปิด",13);
  btn("กลับ",this::onBackPressed);refresh();if(getIntent().getBooleanExtra("live_monitor",false))showMonitor(true);
 }
 private void showMonitor(boolean show){
  if(monitorMode==show)return;monitorMode=show;if(revisionWorkspace!=null){revisionWorkspace.close();revisionWorkspace=null;}
  android.view.ViewGroup parent=(android.view.ViewGroup)previewHost.getParent();if(parent!=null)parent.removeView(previewHost);root.removeAllViews();
  root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(show?0xff13111e:0xfff6f5f9);
  if(!show){monitorPanel=null;LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(280),dp(355));size.gravity=android.view.Gravity.CENTER_HORIZONTAL;root.addView(previewHost,size);root.addView(settingsScroll,new LinearLayout.LayoutParams(-1,0,1));refresh();return;}
  boolean wide=getResources().getConfiguration().screenWidthDp>=840;
  LinearLayout workspace=new LinearLayout(this);workspace.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);workspace.setPadding(dp(10),dp(10),dp(10),dp(10));root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
  FrameLayout canvas=new FrameLayout(this);canvas.setBackground(StudioStyle.shape(this,0xff191625,14,0xff41354f));
  TextView empty=new TextView(this);empty.setText("Canvas · Live Revision\nรอ Draft ที่บันทึกจริงหรือ Pose Preview");empty.setTextColor(0xffcbbbe7);empty.setTextSize(16);empty.setGravity(android.view.Gravity.CENTER);canvas.addView(empty,new FrameLayout.LayoutParams(-1,-1));canvas.addView(previewHost,new FrameLayout.LayoutParams(-1,-1));
  revisionWorkspace=new LiveRevisionWorkspace(this,canvas);
  if(wide){LinearLayout.LayoutParams side=new LinearLayout.LayoutParams(0,-1,0.8f);side.rightMargin=dp(10);workspace.addView(revisionWorkspace.layers(),side);}
  LinearLayout.LayoutParams canvasSize=wide?new LinearLayout.LayoutParams(0,-1,1.8f):new LinearLayout.LayoutParams(-1,0,1.2f);if(wide)canvasSize.rightMargin=dp(10);else canvasSize.bottomMargin=dp(6);workspace.addView(canvas,canvasSize);
  if(!wide){LinearLayout.LayoutParams side=new LinearLayout.LayoutParams(-1,0,1f);side.bottomMargin=dp(6);workspace.addView(revisionWorkspace.layers(),side);}
  monitorPanel=new LiveCreatorPanel(this,()->showMonitor(false),()->{stopService(new Intent(this,HubQueueService.class));show("ปิด Connect แล้ว");},()->{if(HubQueueService.running||!idle()){Toast.makeText(this,"ปิด Connect และ Studio ก่อนเปิด Replay",Toast.LENGTH_LONG).show();return;}startActivity(new Intent(this,ReplayActivity.class));});workspace.addView(monitorPanel,wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));refresh();
 }
 private void show(String s){notice=s;refresh();}
 private void refresh(){if(closed||status==null)return;String state=credentials.exists()?"มีข้อมูลจับคู่ในเครื่อง · ยังไม่รับรองสถานะบนเว็บ":"ยังไม่ได้จับคู่";
  if(pending!=null&&pending.fresh(System.currentTimeMillis()))state+="\nมีคำขอจับคู่รอตอบกลับ";
  if(!notice.isEmpty())state+="\n"+notice;status.setText(state);
  request.setEnabled(!busy&&!credentials.exists());accept.setEnabled(!busy&&!credentials.exists()&&pending!=null&&pending.fresh(System.currentTimeMillis()));
  health.setEnabled(!busy&&credentials.exists());forget.setEnabled(!busy&&(credentials.exists()||pending!=null));
  boolean allowed=credentials.readGranted();if(!allowed)HubQueueService.clearMonitor();if(!credentials.creatorGranted())HubQueueService.clearRevision();if(monitorPanel!=null)monitorPanel.render(HubQueueService.monitorSnapshot(),HubQueueService.status,allowed,HubQueueService.monitorReview(),HubQueueService.monitorRevision(),credentials.creatorGranted()&&HubQueueService.running);
  if(revisionWorkspace!=null)revisionWorkspace.update(HubQueueService.monitorRevision(),credentials.creatorGranted()&&HubQueueService.running,previewHost.getVisibility()==android.view.View.VISIBLE);
  queueState.setText(HubQueueService.status);grant.setText(credentials.readGranted()?"ยกเลิกสิทธิ์อ่าน":"อนุญาตสิทธิ์อ่าน");grant.setEnabled(!busy&&credentials.exists());
  creatorGrant.setText(credentials.creatorGranted()?"ยกเลิกสิทธิ์ Creator":"อนุญาต Creator");creatorGrant.setEnabled(!busy&&credentials.readGranted()&&!HubQueueService.running);
  publishGrant.setText(credentials.publishGranted()?"ยกเลิกสิทธิ์เพิ่มโมเดล":"อนุญาตเพิ่มโมเดลเข้าคลัง");publishGrant.setEnabled(!busy&&credentials.creatorGranted()&&!HubQueueService.running);
  connect.setEnabled(!busy&&idle()&&credentials.readGranted()&&!HubQueueService.running);disconnect.setEnabled(HubQueueService.running);forget.setEnabled(!busy&&!HubQueueService.running&&(credentials.exists()||pending!=null));
 }
 @Override protected void onResume(){super.onResume();if(posePreview!=null)posePreview.attach();if(revisionWorkspace!=null)revisionWorkspace.resume();ui.removeCallbacks(tick);tick.run();HubQueueService.signal();}
 @Override protected void onPause(){if(revisionWorkspace!=null)revisionWorkspace.pause();if(posePreview!=null)posePreview.detach();ui.removeCallbacks(tick);super.onPause();}
 private void togglePublish(){
  if(HubQueueService.running||!credentials.creatorGranted())return;
  if(credentials.publishGranted()){try{credentials.grantPublish(null);show("ยกเลิกสิทธิ์เพิ่มโมเดลแล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}return;}
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);
  EditText rights=new EditText(this);rights.setHint("ที่มาและขอบเขตสิทธิ์ของภาพที่อนุญาต");rights.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1500)});form.addView(rights);
  CheckBox confirm=new CheckBox(this);confirm.setText("ยืนยันว่ามีสิทธิ์ใช้และดัดแปลงภาพในขอบเขตที่ระบุ รวมถึงการนำเข้าคลังผ่าน ChatGPT");form.addView(confirm);
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("อนุญาตเพิ่มโมเดลครั้งเดียว").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("อนุญาต",null).create();
  dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{if(!confirm.isChecked()){rights.setError("กรุณายืนยันสิทธิ์");return;}try{credentials.grantPublish(rights.getText().toString());dialog.dismiss();show("บันทึกสิทธิ์เพิ่มโมเดลแล้ว");}catch(Exception e){rights.setError("ระบุที่มาและขอบเขตสิทธิ์อย่างน้อย 5 ตัวอักษร");}}));dialog.show();
 }
 private void toggleCreator(){
  if(HubQueueService.running)return;
  if(credentials.creatorGranted()){try{credentials.grantCreator(false);show("ยกเลิกสิทธิ์ Creator แล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}return;}
  new AlertDialog.Builder(this).setTitle("อนุญาต Creator ครั้งเดียว").setMessage("ให้ ChatGPT ผ่าน Hub ที่จับคู่ไว้รับและส่งภาพ PNG สร้างและแก้ Rig Draft ในเครื่อง ส่งภาพเลเยอร์และข้อมูล Mesh ออกตามคำสั่ง และย้อนรุ่นที่ยังเก็บไว้ได้ ไม่แก้ทับโมเดลที่เล่นอยู่ ไม่มีการลบโปรเจกต์ ยกเลิกได้หลังปิด Connect").setNegativeButton("ยกเลิก",null).setPositiveButton("อนุญาต",(x,y)->{try{credentials.grantCreator(true);show("อนุญาต Creator แล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}}).show();
 }
 private void toggleGrant(){
  if(credentials.readGranted()){try{credentials.grantRead(false);HubQueueService.clearMonitor();stopService(new Intent(this,HubQueueService.class));show("ยกเลิกสิทธิ์อ่านแล้ว");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}return;}
  new AlertDialog.Builder(this).setTitle("อนุญาต Connect อ่านข้อมูลในเครื่อง").setMessage("อนุญาตครั้งเดียวสำหรับรายชื่อโปรเจกต์ รุ่น รายชื่อโมเดล และสรุป Mesh ส่งผ่าน Hub ที่จับคู่ไว้โดยอัตโนมัติเมื่อเปิด Connect สามารถยกเลิกได้ ไม่รวมภาพ เสียง หรือแก้ไขไฟล์").setNegativeButton("ยกเลิก",null).setPositiveButton("อนุญาต",(x,y)->{try{credentials.grantRead(true);show("บันทึกสิทธิ์แล้ว · เปิด Connect ได้");}catch(Exception e){show("บันทึกสิทธิ์ไม่สำเร็จ");}}).show();
 }
 private void setBusy(boolean b,String s){busy=b;show(s);}
 private void makeRequest(){
  if(!idle()||credentials.exists()){show("หยุด Studio และล้างการจับคู่เดิมก่อน");return;}setBusy(true,"กำลังสร้างกุญแจชั่วคราว");
  worker.execute(()->{try{HubBootstrap draft=new HubBootstrap();runOnUiThread(()->{if(closed)return;pending=draft;setBusy(false,"เลือกตำแหน่งบันทึกคำขอ (ไม่มี Token)");Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"SBR-Avatar-Hub-Setup.json");try{startActivityForResult(pick,REQUEST_FILE);}catch(Exception e){show("เปิดตัวเลือกไฟล์ไม่ได้");}});}catch(Exception e){runOnUiThread(()->{if(!closed)setBusy(false,"สร้างกุญแจไม่สำเร็จ");});}});
 }
 private void pickResponse(){if(!idle()||pending==null||!pending.fresh(System.currentTimeMillis())){show("สร้างคำขอใหม่ก่อน");return;}try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),RESPONSE_FILE);}catch(Exception e){show("เปิดตัวเลือกไฟล์ไม่ได้");}}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(res!=RESULT_OK||data==null||data.getData()==null||busy)return;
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
  if(!idle()){show("หยุด Studio ก่อนตรวจสอบ");return;}setBusy(true,"กำลังตรวจ Health");
  worker.execute(()->{String message;try{JSONObject reply=HubTransport.health(credentials.read());String state=reply.optString("state",reply.optString("status",""));
   if("active".equals(state))message="Hub ตอบ Health · active";
   else if("pending".equals(state)||"pending_confirmation".equals(state))message="Hub ตอบ Health · รอยืนยันใน Device Manager";
   else if("revoked".equals(state)||"expired".equals(state))message="Hub ตอบ Health · การเชื่อมต่อถูกเพิกถอนหรือหมดอายุ";
   else message="Hub ตอบ Health (HTTP 2xx JSON) · ตรวจสถานะ installation ใน Device Manager";
  }catch(Exception e){message=publicError(e,"Health ไม่ผ่าน · ตรวจอินเทอร์เน็ต สิทธิ์และการยืนยันบน Hub");}
   final String msg=message;runOnUiThread(()->{if(!closed)setBusy(false,msg);});});
 }
 private void forgetDialog(){new AlertDialog.Builder(this).setTitle("ลืมการจับคู่ในเครื่อง?").setMessage("ล้างไฟล์รับส่งชั่วคราว ไม่ลบโมเดลหรือ Draft ไม่ revoke อุปกรณ์บนเว็บโดยอัตโนมัติ กรุณา revoke installation เดิมจาก Device Manager ด้วย").setNegativeButton("ยกเลิก",null).setPositiveButton("ลืม",(d,w)->{pending=null;stopService(new Intent(this,HubQueueService.class));try{credentials.forget();HubQueueService.clearMonitor();setBusy(true,"กำลังล้างไฟล์รับส่งชั่วคราว");worker.execute(()->{String msg;try{HubAssetInbox.clearAll(new File(getFilesDir(),"connect-assets-v1"));msg="ล้างการจับคู่และไฟล์รับส่งแล้ว";}catch(Exception e){msg="ล้างการจับคู่แล้ว แต่ไฟล์ชั่วคราวล้างไม่ครบ";}final String result=msg;runOnUiThread(()->{if(!closed)setBusy(false,result);});});}catch(Exception e){show("ล้างข้อมูลไม่สำเร็จ");}}).show();}
 @Override public void onBackPressed(){if(busy)return;if(monitorMode){showMonitor(false);return;}super.onBackPressed();}
 @Override protected void onDestroy(){if(revisionWorkspace!=null)revisionWorkspace.close();if(posePreview!=null)posePreview.detach();closed=true;pending=null;ui.removeCallbacks(tick);worker.shutdown();super.onDestroy();}
}
