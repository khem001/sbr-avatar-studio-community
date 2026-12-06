package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputFilter;
import android.widget.*;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;

/** Model storage only. Assignments are preferences for future verified task adapters. */
public final class AiModelCenterActivity extends Activity{
 private static final int IMPORT=86;
 private static final String[] ROLE_LABELS={"ลบพื้นหลัง","สร้าง Mask ตามจุด","จำแนกชิ้นส่วน","เติมภาพส่วนที่ถูกบัง","ปรับโมเดล"};
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private volatile boolean cancelled,closed;private boolean busy;
 private AiModelBank bank;private LinearLayout page,controls;private TextView status,storage;private Spinner models;private ProgressBar progress;private Button cancel;
 private List<AiModelBank.Item> items=new ArrayList<>();private String pendingName="",pendingRole="",pendingRights="";
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private static String size(long bytes){return String.format(Locale.US,"%.1f MiB",bytes/(double)AiModelFiles.MIB);}
 private TextView label(LinearLayout l,String s,int n){TextView v=new TextView(this);v.setText(s);v.setTextSize(n);v.setTextColor(0xff292638);v.setPadding(0,dp(5),0,dp(8));l.addView(v);return v;}
 private Button button(LinearLayout l,String title,Runnable r){Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setOnClickListener(v->r.run());l.addView(b);return b;}
 private boolean idle(){if(busy||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){status.setText("หยุด Studio หรือรอให้งานเดิมสิ้นสุดก่อน");return false;}return true;}
 private void enable(boolean enabled){for(int i=0;i<controls.getChildCount();i++)controls.getChildAt(i).setEnabled(enabled);cancel.setEnabled(!enabled);}
 @Override public void onCreate(Bundle saved){super.onCreate(saved);if(!BuildConfig.LEGACY_IMAGE_AI){finish();return;}bank=new AiModelBank(this);
  if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){finish();return;}
  if(saved!=null){pendingName=saved.getString("name","");pendingRole=saved.getString("role","");pendingRights=saved.getString("rights","");}
  ScrollView scroll=new ScrollView(this);page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(18),dp(14),dp(18),dp(16));page.setBackgroundColor(0xfff6f5f9);scroll.addView(page);setContentView(scroll);
  label(page,"Local AI Model Center",25);label(page,"คลังโมเดลภาพในเครื่อง · แยกจาก Voice Studio · ไม่ส่งภาพหรือโมเดลไป Hub",14);
  label(page,"รองรับ ISNet, MobileSAM และ MI-GAN · ต้องตรง SHA-256 · โมเดลหน้าที่อื่นยังจัดเก็บเท่านั้น",13);
  storage=label(page,"",14);status=label(page,"กำลังตรวจคลัง",15);
  progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(1000);page.addView(progress);cancel=button(page,"ยกเลิกงาน",()->{cancelled=true;status.setText("กำลังยกเลิกเมื่อการอ่านรอบปัจจุบันสิ้นสุด");});
  controls=new LinearLayout(this);controls.setOrientation(LinearLayout.VERTICAL);page.addView(controls);
  models=new Spinner(this);controls.addView(models);
  button(controls,"นำเข้า ONNX จากเครื่อง",()->form(false));
  button(controls,"ดาวน์โหลด ONNX จาก Hugging Face",()->form(true));
  button(controls,"ดาวน์โหลด Anime Segmentation ที่รองรับ (เบราว์เซอร์)",()->{if(!idle())return;new AlertDialog.Builder(this).setTitle("ISNet Anime Segmentation · ประมาณ 176 MB").setMessage("ไฟล์ต้นทาง skytnt/anime-seg · Apache-2.0 ตาม model card ปัจจุบัน · ดาวน์โหลดไฟล์ ONNX ที่ตรึง commit แล้วนำเข้า เลือกหน้าที่ลบพื้นหลัง และตั้งเป็นโมเดลที่เลือก\n\nSHA-256: "+AnimeMaskMath.SHA).setNegativeButton("ยกเลิก",null).setPositiveButton("ดาวน์โหลด",(d,v)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(AnimeMaskMath.URL)));}catch(Exception e){status.setText("เปิดเบราว์เซอร์ไม่ได้");}}).show();});
  button(controls,"ดาวน์โหลด MobileSAM Encoder (28.2 MB)",()->downloadSam(true));
  button(controls,"ดาวน์โหลด MobileSAM Decoder (16.5 MB)",()->downloadSam(false));
  button(controls,"ดาวน์โหลด MI-GAN Inpainting (28.1 MB)",this::downloadInpaint);
  button(controls,"เปิด Hugging Face",()->{if(!idle())return;try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://huggingface.co/models?library=onnx")));}catch(Exception e){status.setText("เปิดเบราว์เซอร์ไม่ได้");}});
  button(controls,"รายละเอียด / ที่มา / SHA-256",this::details);
  button(controls,"เลือกเป็นโมเดลสำหรับหน้าที่นี้",this::assign);
  button(controls,"ตรวจ SHA-256 และโครงสร้างไฟล์ซ้ำ",this::verify);
  button(controls,"ลบโมเดลที่เลือก",this::remove);
  label(page,"จำกัด 1 GiB/ไฟล์, 4 GiB/คลัง, 12 โมเดล · สำรองพื้นที่ว่างอย่างน้อย 512 MiB · ไม่มีการดาวน์โหลดอัตโนมัติหรือไฟล์ AI ที่แถมมา",13);
  button(controls,"กลับ Creator",this::onBackPressed);
  job("กำลังตรวจไฟล์ชั่วคราว",t->{bank.cleanup();return "พร้อมใช้งาน";});
 }
 @Override protected void onSaveInstanceState(Bundle b){b.putString("name",pendingName);b.putString("role",pendingRole);b.putString("rights",pendingRights);super.onSaveInstanceState(b);}
 private void downloadInpaint(){
  if(!idle())return;
  new AlertDialog.Builder(this).setTitle("MI-GAN Pipeline v2").setMessage("ดาวน์โหลด ONNX จาก andraniksargsyan/migan · นำเข้าเป็นหน้าที่เติมภาพส่วนที่ถูกบัง แล้วตั้งเป็นโมเดลที่เลือก · ใช้ส่วนตัวและตรวจสิทธิ์ weights ก่อนเผยแพร่\n\nSHA-256: "+InpaintMath.SHA).setNegativeButton("ยกเลิก",null).setPositiveButton("ดาวน์โหลด",(d,v)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(InpaintMath.URL)));}catch(Exception e){status.setText("เปิดเบราว์เซอร์ไม่ได้");}}).show();
 }
 private void downloadSam(boolean encoder){
  if(!idle())return;String sha=encoder?SamMaskMath.ENC_SHA:SamMaskMath.DEC_SHA,url=encoder?SamMaskMath.ENC_URL:SamMaskMath.DEC_URL;
  new AlertDialog.Builder(this).setTitle("MobileSAM "+(encoder?"Encoder":"Decoder")).setMessage("ดาวน์โหลดทั้งสองไฟล์จาก Acly/MobileSAM แล้วนำเข้าเป็นหน้าที่สร้าง Mask ตามจุด · แอปตรวจ hash ทั้งคู่โดยอัตโนมัติ ไม่ต้องเลือกเป็นโมเดลหลัก\n\nSHA-256: "+sha).setNegativeButton("ยกเลิก",null).setPositiveButton("ดาวน์โหลด",(d,v)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){status.setText("เปิดเบราว์เซอร์ไม่ได้");}}).show();
 }
 private String roleLabel(String role){for(int i=0;i<AiModelFiles.ROLES.length;i++)if(AiModelFiles.ROLES[i].equals(role))return ROLE_LABELS[i];return role;}
 private AiModelBank.Item choice(){int n=models.getSelectedItemPosition();return n>0&&n<=items.size()?items.get(n-1):null;}
 private void reload(){AiModelBank.Item old=choice();String id=old==null?"":old.id;items=bank.list();ArrayList<String> names=new ArrayList<>();names.add("เลือกโมเดล");int idx=0;
  for(int i=0;i<items.size();i++){AiModelBank.Item m=items.get(i);names.add(m.name+" · "+roleLabel(m.role)+" · "+size(m.bytes)+(bank.selected(m.role).equals(m.id)?" · เลือกแล้ว":""));if(m.id.equals(id))idx=i+1;}
  models.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names));models.setSelection(idx);
  storage.setText("คลัง "+bank.count()+"/12 · "+size(bank.used())+" / 4096 MiB\nพื้นที่ว่างในเครื่อง "+size(bank.root.getUsableSpace()));
 }
 private interface Work {String run(AiModelFiles.Transfer t)throws Exception;}
 private void job(String message,Work w){
  busy=true;cancelled=false;enable(false);progress.setProgress(0);progress.setIndeterminate(true);status.setText(message);
  worker.execute(()->{String result;try{
   result=w.run(new AiModelFiles.Transfer(){long last;
    public boolean cancelled(){return cancelled||closed||Thread.currentThread().isInterrupted();}
    public void progress(long n,long total){long now=android.os.SystemClock.elapsedRealtime();if(now-last<150&&n!=total)return;last=now;runOnUiThread(()->{if(closed||cancelled)return;progress.setIndeterminate(total<=0);if(total>0)progress.setProgress((int)Math.min(1000,n*1000/total));status.setText(size(n)+(total>0?" / "+size(total):""));});}
   });
  }catch(InterruptedIOException e){result="ยกเลิกแล้ว · ไม่บันทึกไฟล์ไม่ครบ";}
  catch(Exception e){String m=e.getMessage();result=m!=null&&m.length()<180&&!m.contains("://")?"ไม่สำเร็จ: "+m:"ดำเนินการไม่สำเร็จ · ตรวจไฟล์และพื้นที่";}
  final String done=result;runOnUiThread(()->{if(closed)return;busy=false;enable(true);progress.setIndeterminate(false);progress.setProgress(0);reload();status.setText(done);});
  });
 }
 private EditText field(LinearLayout l,String hint,int max){EditText e=new EditText(this);e.setHint(hint);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});l.addView(e);return e;}
 private void form(boolean online){
  if(!idle())return;
  ScrollView scroll=new ScrollView(this);LinearLayout f=new LinearLayout(this);f.setOrientation(LinearLayout.VERTICAL);f.setPadding(dp(16),dp(6),dp(16),dp(8));scroll.addView(f);
  EditText name=field(f,"ชื่อโมเดล",80);Spinner role=new Spinner(this);role.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,ROLE_LABELS));f.addView(role);
  EditText rights=field(f,"ที่มาและ License ของ weights",2000);CheckBox trust=new CheckBox(this);trust.setText("ตรวจที่มาแล้วและมีสิทธิ์ใช้งานไฟล์นี้");f.addView(trust);
  EditText url=null,bytes=null,sha=null;if(online){label(f,"ใช้ URL resolve/<commit 40 ตัว>/file.onnx พร้อมขนาดจริงเป็น bytes และ SHA-256 ของไฟล์จากแหล่งต้นทาง",13);url=field(f,"https://huggingface.co/…",2048);bytes=field(f,"จำนวน bytes",12);bytes.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);sha=field(f,"SHA-256 (64 ตัว)",64);}
  final EditText link=url,length=bytes,hash=sha;
  AlertDialog d=new AlertDialog.Builder(this).setTitle(online?"ดาวน์โหลดโมเดล (public HF)":"นำเข้าไฟล์ ONNX").setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton(online?"ดาวน์โหลด":"เลือกไฟล์",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{
   if(!idle())return;String n=name.getText().toString().trim(),r=AiModelFiles.ROLES[role.getSelectedItemPosition()],note=rights.getText().toString().trim();
   if(n.isEmpty()){name.setError("ระบุชื่อ");return;}if(note.length()<5||!trust.isChecked()){rights.setError("ระบุที่มาและยืนยันสิทธิ์");return;}
   if(online){try{URI u=AiModelFiles.initialUrl(link.getText().toString());long expected=Long.parseLong(length.getText().toString());String digest=AiModelFiles.sha(hash.getText().toString().trim());if(expected<64)throw new IOException("ระบุขนาดเป็น bytes");AiModelFiles.size(expected,AiModelFiles.limit(bank.used(),bank.root.getUsableSpace()));d.dismiss();
    job("กำลังดาวน์โหลดโมเดล",t->{AiModelBank.Item m=bank.install(n,r,note,u.toString(),expected,digest,()->AiModelBank.download(u,expected,t),t);return "ดาวน์โหลดและตรวจ SHA-256 แล้ว: "+m.name;});
   }catch(Exception e){link.setError("ตรวจ URL, ขนาด, SHA-256 และพื้นที่ว่าง");}}
   else{pendingName=n;pendingRole=r;pendingRights=note;d.dismiss();try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),IMPORT);}catch(Exception e){status.setText("เปิดตัวเลือกไฟล์ไม่ได้");}}
  }));d.show();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);
  if(request!=IMPORT)return;String name=pendingName,role=pendingRole,rights=pendingRights;pendingName=pendingRole=pendingRights="";
  if(result!=RESULT_OK||data==null||data.getData()==null||!idle()||!AiModelFiles.role(role)||rights.length()<5)return;
  Uri uri=data.getData();job("กำลังนำเข้าไฟล์",t->{long expected=-1;String filename="";
   try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){if(c!=null&&c.moveToFirst()){if(!c.isNull(0))filename=c.getString(0);if(!c.isNull(1)&&c.getLong(1)>0)expected=c.getLong(1);}}
   if(!filename.toLowerCase(Locale.ROOT).endsWith(".onnx"))throw new IOException("เลือกไฟล์ .onnx เท่านั้น");
   String origin="Local file: "+filename;if(origin.length()>2048)origin=origin.substring(0,2048);
   AiModelBank.Item m=bank.install(name,role,rights,origin,expected,null,()->getContentResolver().openInputStream(uri),t);return "นำเข้าแล้ว: "+m.name+" · บันทึก SHA-256 ในเครื่อง";
  });
 }
 private void details(){AiModelBank.Item m=choice();if(m==null){status.setText("เลือกโมเดลก่อน");return;}
  new AlertDialog.Builder(this).setTitle(m.name).setMessage(roleLabel(m.role)+"\n"+size(m.bytes)+" ("+m.bytes+" bytes)\nSHA-256: "+m.sha+"\nที่มา: "+m.source+"\nสิทธิ์: "+m.rights+"\n\n"+("background".equals(m.role)&&AnimeMaskMath.SHA.equals(m.sha)?"ตรงกับ ISNet รุ่นที่รองรับ · ตรวจ SHA-256 ซ้ำก่อนรันจริง":SamMaskMath.known(m.role,m.sha)?"ตรงกับ MobileSAM · ต้องนำเข้าทั้ง Encoder และ Decoder":InpaintMath.known(m.role,m.sha)?"ตรงกับ MI-GAN รุ่นที่รองรับ · ตรวจ SHA-256 ก่อนรัน":"จัดเก็บเท่านั้น · ยังไม่มี adapter ที่รองรับ")).setPositiveButton("ปิด",null).show();
 }
 private void assign(){if(!idle())return;AiModelBank.Item m=choice();if(m==null){status.setText("เลือกโมเดลก่อน");return;}try{bank.select(m);reload();status.setText("บันทึกตัวเลือก "+roleLabel(m.role)+" แล้ว"+("background".equals(m.role)&&AnimeMaskMath.SHA.equals(m.sha)?" · เปิด Image & Mask Editor เพื่อทดลอง AI":SamMaskMath.known(m.role,m.sha)?" · MobileSAM ใช้คู่ไฟล์ที่ตรง hash โดยอัตโนมัติ":InpaintMath.known(m.role,m.sha)?" · เปิด Image & Mask Editor เพื่อทดลองเติมภาพ":" · ยังไม่มี adapter ที่รองรับ"));}catch(Exception e){status.setText("บันทึกตัวเลือกไม่สำเร็จ");}}
 private void verify(){if(!idle())return;AiModelBank.Item m=choice();if(m==null){status.setText("เลือกโมเดลก่อน");return;}job("กำลังตรวจ SHA-256",t->{bank.verify(m,t);return "SHA-256 ตรงกับข้อมูลตอนนำเข้า · envelope ผ่าน · ยังไม่ทดสอบ inference";});}
 private void remove(){if(!idle())return;AiModelBank.Item m=choice();if(m==null){status.setText("เลือกโมเดลก่อน");return;}new AlertDialog.Builder(this).setTitle("ลบ "+m.name+"?").setMessage("คืนพื้นที่ "+size(m.bytes)+" · ไม่ลบต้นฉบับ ไม่กระทบโมเดลเสียงและตัวละคร").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(d,v)->{if(idle())job("กำลังลบโมเดล",t->{bank.delete(m);return "ลบโมเดลแล้ว";});}).show();}
 @Override protected void onStop(){super.onStop();if(busy)cancelled=true;}
 @Override public void onBackPressed(){if(busy){cancelled=true;status.setText("กำลังยกเลิกงาน");}else super.onBackPressed();}
 @Override protected void onDestroy(){closed=true;cancelled=true;worker.shutdown();super.onDestroy();}
}
