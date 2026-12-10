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
 private DiagnosticLog log;private TextView status,metrics;private Switch enabled;private Button export,clear,refresh;
 private final Handler main=new Handler(Looper.getMainLooper());
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private TextView text(LinearLayout l,String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(0xff292638);t.setPadding(0,dp(5),0,dp(8));l.addView(t);return t;}
 private Button btn(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->{if(!busy)r.run();});l.addView(b);return b;}
 @Override public void onCreate(Bundle b){super.onCreate(b);log=DiagnosticLog.get(this);
  ScrollView s=new ScrollView(this);LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(18),dp(12),dp(18),dp(18));l.setBackgroundColor(0xfff6f5f9);s.addView(l);setContentView(s);
  text(l,"Diagnostics Center",24);text(l,"APK "+BuildConfig.VERSION_NAME+" · Queue "+HubQueueContract.CAPABILITY,13);text(l,"เก็บข้อมูลในเครื่องเท่านั้น · "+"ปิดเป็นค่าเริ่มต้น"+" · สูงสุด 1 MiB + Log สำคัญ 256 KiB ต่อวัน / 7 วัน (8.75 MiB) · ไม่มีการส่งอัตโนมัติ",14);
  enabled=new Switch(this);enabled.setText("เปิดบันทึกประสิทธิภาพและ Connect");enabled.setChecked(log.enabled());l.addView(enabled);
  enabled.setOnCheckedChangeListener((v,on)->{if(!busy){log.setEnabled(on);HubQueueService.refreshConnection();status.setText(on?"เปิดบันทึกแล้ว · ไปใช้งาน Studio หรือ Creator ตามปกติ":"หยุดบันทึกใหม่ · ข้อมูลเดิมยังอยู่จนกว่าจะลบหรือหมดอายุ");}});
  metrics=text(l,"",15);status=text(l,"พร้อม",14);
  refresh=btn(l,"ตรวจขนาด Log / อัปเดต",this::reload);
  export=btn(l,"ส่งออก Diagnostic Report (.jsonl)",()->new AlertDialog.Builder(this).setTitle("ส่งออกข้อมูลเพื่อวิเคราะห์?").setMessage("รายงานมีรุ่นเครื่อง Android, สถิติประสิทธิภาพ, เวลางาน AI, เหตุการณ์และรหัสออกจากโปรเซส · ไม่มีภาพ เสียง Token ชื่อไฟล์ หรือข้อความข้อผิดพลาดดิบ · ไฟล์จะบันทึกในตำแหน่งที่คุณเลือกเท่านั้น").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกที่บันทึก",(d,v)->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"SBR-Diagnostics.jsonl"),101)).show());
  clear=btn(l,"ลบ Log ทั้งหมด",()->new AlertDialog.Builder(this).setTitle("ลบข้อมูลวิเคราะห์ทั้งหมด?").setMessage("ไม่ลบโมเดลหรือการตั้งค่า Studio").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(d,v)->run("กำลังลบ",()->{log.clear();return "ลบ Log แล้ว";})).show());
  text(l,"Connect: บันทึก FCM, คิว Legacy, Direct QA capability, Lease, Negotiation, Status, GET/PUT, Verify, Journal และ Native ACK พร้อมข้อผิดพลาดแบบรหัส · ไม่มี Token หรือภาพ · อ่านระยะไกลได้เมื่อ Hub รองรับและเปิดสิทธิ์แยกใน Connect",13);
  text(l,"Render updates/s ไม่ใช่ FPS ของเกม · PSS เฉพาะโปรเซสหลัก ไม่รวม WebView renderer ทั้งหมด · CPU เทียบหนึ่งคอร์ จึงเกิน 100% ได้ · AI time เป็นเวลางานรวม ไม่ใช่ inference เพียงอย่างเดียว",13);
  text(l,"บันทึก Runtime ทุก 2 นาที · ค่า RAM/ความร้อนสูงสุดจากตัวอย่างในช่วง · จำนวนเฟรม, Draw Call, Geometry Cache, Vertex Upload และขนาด Buffer · P95 จากตัวอย่างล่าสุด ไม่ใช่ GPU frame time · ยังไม่วัด GPU load, A/V drift หรือ audio underrun",13);
  btn(l,"Renderer Benchmark · 24 / 64 / 128 / 198 / 262 / 320 Layers",()->startActivity(new Intent(this,BenchmarkActivity.class)));
  btn(l,"กลับ Settings",this::finish);reload();
 }
 private interface Work{String call()throws Exception;}
 private void run(String message,Work w){if(busy)return;busy=true;enabled.setEnabled(false);export.setEnabled(false);clear.setEnabled(false);refresh.setEnabled(false);status.setText(message);worker.execute(()->{String result;try{result=w.call();}catch(Exception e){result="ไม่สำเร็จ · ตรวจพื้นที่จัดเก็บและลองใหม่";}final String done=result;main.post(()->{if(closed)return;busy=false;enabled.setEnabled(true);export.setEnabled(true);clear.setEnabled(true);refresh.setEnabled(true);status.setText(done);});});}
 private void reload(){
  if(busy)return;metrics.setText(AvatarService.running?String.format(Locale.US,"Render %.1f updates/s · cap %d\nTracking %.1f FPS · %.1f ms\nPSS %d MiB · Thermal %d",AvatarService.renderFps,AvatarService.renderCap,AvatarService.actualFps,AvatarService.inferenceMs,AvatarService.appPssMb,AvatarService.thermalState):"ไม่มี Studio session ที่กำลังทำงาน");
  run("กำลังตรวจ Log",()->String.format(Locale.US,"พื้นที่ Log %.2f MiB / 8.75 MiB",log.size()/1048576.0));
 }
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req!=101||res!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();run("กำลังส่งออกรายงาน",()->{try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Open failed");log.export(out);}return "ส่งออกแล้ว · นำไฟล์ JSONL มาให้ ChatGPT วิเคราะห์ได้";});}
 @Override protected void onDestroy(){closed=true;worker.shutdown();super.onDestroy();}
}
