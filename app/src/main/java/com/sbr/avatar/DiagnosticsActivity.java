package com.sbr.avatar;
import android.app.*;
import android.content.*;
import android.os.*;
import android.net.Uri;
import android.widget.*;
import java.io.*;
import java.util.Locale;
import java.util.concurrent.*;

public final class DiagnosticsActivity extends Activity {
 private final ExecutorService worker=Executors.newSingleThreadExecutor();private volatile boolean closed;private boolean busy;
 private DiagnosticLog log;private TextView status,metrics;private Switch enabled;private Button export,clear,refresh,policyButton;private int exportDays=7;private String exportFilter="all";
 private final Handler main=new Handler(Looper.getMainLooper());
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private TextView text(LinearLayout l,String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(StudioLayout.INK);t.setPadding(0,dp(5),0,dp(8));l.addView(t);return t;}
 private Button btn(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);StudioStyle.button(b,false);b.setOnClickListener(v->{if(!busy)r.run();});l.addView(b);return b;}
 @Override public void onCreate(Bundle b){super.onCreate(b);if(SbrApplication.redirectIfRecovery(this))return;log=DiagnosticLog.get(this);
  if(b!=null){exportDays=b.getInt("exportDays",7);exportFilter=b.getString("exportFilter","all");}
  ScrollView s=new ScrollView(this);LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(18),dp(12),dp(18),dp(18));l.setBackgroundColor(StudioLayout.BG);s.setFillViewport(true);s.addView(l);StudioStyle.content(this,s,false);
  StudioStyle.title(text(l,"Diagnostics Center",24));text(l,"APK "+BuildConfig.VERSION_NAME+" · Queue "+HubQueueContract.CAPABILITY,13);
  text(l,"Android "+Build.VERSION.RELEASE+" · API "+Build.VERSION.SDK_INT+" · Target "+getApplicationInfo().targetSdkVersion+" · Page "+(android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE)/1024)+" KiB",13);text(l,"เก็บข้อมูลในเครื่อง · ไม่มีการส่งอัตโนมัติ · พื้นที่เป็นเพดาน ไม่จองล่วงหน้า",14);
  enabled=new Switch(this);enabled.setText("เปิดบันทึกตามเหตุการณ์");enabled.setChecked(log.enabled());l.addView(enabled);
  enabled.setOnCheckedChangeListener((v,on)->{if(!busy){log.setEnabled(on);HubQueueService.refreshConnection();status.setText(on?"เปิดบันทึกแล้ว · ไปใช้งาน Studio หรือ Creator ตามปกติ":"หยุดบันทึกใหม่ · ข้อมูลเดิมยังอยู่จนกว่าจะลบหรือหมดอายุ");}});
  metrics=text(l,"",15);status=text(l,"พร้อม",14);StudioStyle.status(status);
  policyButton=btn(l,"พื้นที่ / ระยะเวลา / ประเภท Log",this::policyDialog);
  refresh=btn(l,"ตรวจขนาด Log / อัปเดต",this::reload);
  btn(l,"ตรวจสาเหตุที่แอปปิดครั้งล่าสุด",this::exitHistory);
  export=btn(l,"ส่งออก Diagnostic Report (.jsonl)",this::exportDialog);
  clear=btn(l,"ลบ Log ทั้งหมด",()->new AlertDialog.Builder(this).setTitle("ลบข้อมูลวิเคราะห์ทั้งหมด?").setMessage("ไม่ลบโมเดลหรือการตั้งค่า Studio").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(d,v)->run("กำลังลบ",()->{log.clear();return "ลบ Log แล้ว";})).show());
  StudioStyle.button(export,true);
  LinearLayout notes=new LinearLayout(this);notes.setOrientation(LinearLayout.VERTICAL);notes.setVisibility(android.view.View.GONE);
  Button details=btn(l,"รายละเอียดการวัด +",()->{});
  details.setOnClickListener(view->{boolean shown=notes.getVisibility()==android.view.View.VISIBLE;notes.setVisibility(shown?android.view.View.GONE:android.view.View.VISIBLE);details.setText(shown?"รายละเอียดการวัด +":"รายละเอียดการวัด −");});l.addView(notes);
  text(notes,"Connect: บันทึก FCM, คิว Legacy, Direct QA capability, Lease, Negotiation, Status, GET/PUT, Verify, Journal และ Native ACK พร้อมข้อผิดพลาดแบบรหัส · ไม่มี Token หรือภาพ · อ่านระยะไกลได้เมื่อ Hub รองรับและเปิดสิทธิ์แยกใน Connect",13);
  text(notes,"Render updates/s ไม่ใช่ FPS ของเกม · PSS เฉพาะโปรเซสหลัก ไม่รวม WebView renderer ทั้งหมด · CPU เทียบหนึ่งคอร์ จึงเกิน 100% ได้ · AI time เป็นเวลางานรวม ไม่ใช่ inference เพียงอย่างเดียว",13);
  text(notes,"บันทึกเมื่อเริ่มงาน เปลี่ยนสถานะ พบความผิดปกติ และจบงาน · มีสรุปสำรองเฉพาะเซสชันที่ทำงาน · RAM ใช้ตัวอย่างจาก Monitor เดิม · P95/P99 คือช่วงห่างของ draw callback ไม่ใช่เวลาแสดงผลจริง · เวลาส่งคำสั่งวาดไม่ใช่ GPU time · PSS หลังปิดเป็นเพียงค่าที่สังเกตได้ ไม่ยืนยันว่า RAM คืนหมด",13);
  text(notes,"Log ใหม่: Batch รายท่า/ไฟล์ · Voice/Camera Timeline · Model Complexity · Frame Pacing · RAM checkpoints · ส่งออกในเครื่องตามหมวดเดิม · ไม่เพิ่มสิทธิ์อ่านระยะไกล",13);
  btn(l,"กลับ Settings",this::finish);reload();
 }
 /** Explicit local diagnostic only; no polling, new log files or raw exit descriptions. */
 private void exitHistory(){
  if(busy)return;
  if(Build.VERSION.SDK_INT<30){status.setText("Android รุ่นนี้ไม่รองรับประวัติการปิดโปรเซส");return;}
  run("กำลังตรวจประวัติระบบ",()->{
   ActivityManager manager=getSystemService(ActivityManager.class);
   if(manager==null)return "อ่านประวัติระบบไม่ได้";
   java.util.List<ApplicationExitInfo> history=manager.getHistoricalProcessExitReasons(getPackageName(),0,8);
   if(history.isEmpty())return "ระบบไม่มีประวัติการปิดโปรเซส";
   StringBuilder result=new StringBuilder("ประวัติการปิดโปรเซสล่าสุด (ข้อมูลจาก Android)");
   java.text.DateFormat date=java.text.DateFormat.getDateTimeInstance();
   for(ApplicationExitInfo info:history){
    String reason=DiagnosticStore.exitReasonLabel(info.getReason(),info.getDescription());
    result.append('\n').append(date.format(new java.util.Date(info.getTimestamp()))).append(" · ").append(reason);
    if(info.getPss()>0)result.append(" · PSS ").append(info.getPss()/1024).append(" MiB");
   }
   return result.toString();
  });
 }
 private String usage()throws IOException{
  DiagnosticStore.Policy p=log.policy();
  return String.format(Locale.US,"พื้นที่ %.2f / %d MiB · %d วัน · ตามเหตุการณ์\nทิ้งจากคิว/เขียนไม่สำเร็จ %d รายการ · หมุนเวียน %.2f MiB (โปรเซสนี้)",log.size()/1048576.0,p.bytes/1048576,p.days,log.dropped(),log.evicted()/1048576.0);
 }
 private void policyDialog(){
  DiagnosticStore.Policy current=log.policy();LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(18),dp(8),dp(18),dp(12));
  Spinner presets=new Spinner(this);presets.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"กำหนดเอง","ประหยัด · 50 MiB","ปกติ · 250 MiB","นักพัฒนา · 1 GiB","ละเอียด · 5 GiB"}));form.addView(presets);
  EditText size=number(form,"พื้นที่สูงสุด (50–5120 MiB)",current.bytes/1048576),days=number(form,"ระยะเวลา (1–180 วัน)",current.days);
  String[] groups={"ประสิทธิภาพ / Renderer","Creator / ภาพ / AI Model","เสียง AI","Connect","เซสชัน / อื่น ๆ"};CheckBox[] checks=new CheckBox[groups.length];for(int i=0;i<groups.length;i++){checks[i]=new CheckBox(this);checks[i].setText(groups[i]);checks[i].setChecked((current.groups&(1<<i))!=0);form.addView(checks[i]);}
  presets.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> p){}public void onItemSelected(android.widget.AdapterView<?> p,android.view.View v,int i,long id){if(i==0)return;size.setText(""+new int[]{0,50,250,1024,5120}[i]);days.setText(""+new int[]{0,7,30,90,180}[i]);}});
  text(form,"เมื่อใช้ค่าใหม่ ระบบจะลบ Log ที่เกินระยะเวลาหรือพื้นที่ · ส่งออกก่อนหากต้องการเก็บไว้",13);
  ScrollView scroll=new ScrollView(this);scroll.addView(form);
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("ตั้งค่า Log ในเครื่อง").setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้ค่า",null).create();
  dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   try{int mb=Integer.parseInt(size.getText().toString()),ret=Integer.parseInt(days.getText().toString()),mask=0;
    if(mb<50||mb>5120)throw new IllegalArgumentException();for(int i=0;i<checks.length;i++)if(checks[i].isChecked())mask|=1<<i;
    DiagnosticStore.Policy next=new DiagnosticStore.Policy(mb*DiagnosticStore.MIB,ret,15,mask);dialog.dismiss();run("กำลังใช้ค่า Log",()->{log.configure(next);return usage();});
   }catch(IllegalArgumentException e){Toast.makeText(this,"ตรวจค่าพื้นที่และระยะเวลา",Toast.LENGTH_SHORT).show();}
  }));dialog.show();
 }
 private EditText number(LinearLayout form,String title,long value){text(form,title,13);EditText n=new EditText(this);n.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);n.setSingleLine(true);n.setText(""+value);form.addView(n);return n;}
 private void exportDialog(){
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(18),0,dp(18),dp(8));
  text(form,"เลือกช่วงเวลาและประเภท · ไม่มีภาพ เสียง หรือ Token",14);
  Spinner period=new Spinner(this);period.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"24 ชั่วโมง","7 วัน","30 วัน","ทั้งหมด"}));period.setSelection(1);form.addView(period);
  Spinner filter=new Spinner(this);filter.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"ทั้งหมด","ข้อผิดพลาด","ประสิทธิภาพ","Connect","Creator","เสียง AI"}));form.addView(filter);
  new AlertDialog.Builder(this).setTitle("ส่งออก Log").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกที่บันทึก",(d,v)->{
   exportDays=new int[]{1,7,30,0}[period.getSelectedItemPosition()];exportFilter=new String[]{"all","errors","performance","connect","creator","voice"}[filter.getSelectedItemPosition()];
   startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"SBR-Diagnostics.jsonl"),101);
  }).show();
 }
 private interface Work{String call()throws Exception;}
 private void run(String message,Work w){if(busy)return;busy=true;enabled.setEnabled(false);export.setEnabled(false);clear.setEnabled(false);refresh.setEnabled(false);policyButton.setEnabled(false);status.setText(message);worker.execute(()->{String result;try{result=w.call();}catch(Exception e){result="ไม่สำเร็จ · ตรวจพื้นที่จัดเก็บและลองใหม่";}final String done=result;main.post(()->{if(closed)return;busy=false;enabled.setEnabled(true);export.setEnabled(true);clear.setEnabled(true);refresh.setEnabled(true);policyButton.setEnabled(true);status.setText(done);});});}
 private void reload(){
  if(busy)return;metrics.setText(AvatarService.running?String.format(Locale.US,"Render %.1f updates/s · cap %d\nTracking %.1f FPS · %.1f ms\nPSS %d MiB · Thermal %d",AvatarService.renderFps,AvatarService.renderCap,AvatarService.actualFps,AvatarService.inferenceMs,AvatarService.appPssMb,AvatarService.thermalState):"ไม่มี Studio session ที่กำลังทำงาน");
  run("กำลังตรวจ Log",()->usage());
 }
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(SbrApplication.recoveryBlocked()||isFinishing())return;if(req!=101||res!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();run("กำลังส่งออกรายงาน",()->{try(OutputStream raw=getContentResolver().openOutputStream(uri,"wt")){if(raw==null)throw new IOException("Open failed");try(BufferedOutputStream out=new BufferedOutputStream(raw,65536)){log.export(out,exportDays,exportFilter);}}return "ส่งออกแล้ว · นำไฟล์ JSONL มาให้ ChatGPT วิเคราะห์ได้";});}
 @Override protected void onSaveInstanceState(Bundle out){out.putInt("exportDays",exportDays);out.putString("exportFilter",exportFilter);super.onSaveInstanceState(out);}
 @Override protected void onDestroy(){closed=true;worker.shutdown();super.onDestroy();}
}
