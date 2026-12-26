package com.sbr.avatar;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
/** Single-app RVC batch test with owned, validated ONNX packs. No live routing claims. */
public final class VoiceStudioActivity extends Activity{
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private volatile boolean busy=false,visible=false,closed=false,benchmarkCancelled=false,presetBusy=false,presetCancelled=false;
 private volatile LiveVoiceEngine.LiveSession live;
 private LinearLayout voiceColumns,voiceMain,voiceSettings;
 private Button liveAction,backgroundAction,cancelInstallAction,cancelBenchmarkAction;
 private TextView backgroundState;
 private volatile boolean benchmarkBusy;
 private final Handler ui=new Handler(Looper.getMainLooper());
 private final Runnable controlsTick=new Runnable(){public void run(){if(!closed&&visible){syncVoiceControls();ui.postDelayed(this,750);}}};
 private LinearLayout voicePanel(){
  LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(14),dp(12),dp(14),dp(12));StudioStyle.panel(box);return box;
 }
 private void layoutVoice(){
  if(voiceColumns==null)return;
  boolean wide=StudioLayout.voiceSplit(getResources().getConfiguration().screenWidthDp);
  voiceColumns.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  LinearLayout.LayoutParams left=wide?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2);
  if(wide)left.rightMargin=dp(12);else left.bottomMargin=dp(12);
  voiceMain.setLayoutParams(left);
  voiceSettings.setLayoutParams(wide?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2));
 }
 private void syncVoiceControls(){
  if(liveAction==null||backgroundAction==null)return;
  boolean liveOn=live!=null,bgOn=BackgroundVoiceService.busy;
  String liveLabel=liveOn?"หยุดเสียงสด":"เริ่มเสียงสด",bgLabel=bgOn?"หยุดเสียงเบื้องหลัง":"เริ่มเสียงเบื้องหลัง";
  if(!liveLabel.contentEquals(liveAction.getText())){liveAction.setText(liveLabel);StudioStyle.button(liveAction,!liveOn);}
  if(!bgLabel.contentEquals(backgroundAction.getText()))backgroundAction.setText(bgLabel);
  liveAction.setEnabled(liveOn||!busy&&!bgOn);
  backgroundAction.setEnabled(bgOn||!busy&&!liveOn);
  cancelInstallAction.setVisibility(presetBusy?View.VISIBLE:View.GONE);
  cancelBenchmarkAction.setVisibility(benchmarkBusy?View.VISIBLE:View.GONE);
  String state=bgOn?BackgroundVoiceService.status:"เสียงเบื้องหลัง · หยุดอยู่";
  if(!state.contentEquals(backgroundState.getText()))backgroundState.setText(state);
 }
 @Override public void onConfigurationChanged(android.content.res.Configuration next){super.onConfigurationChanged(next);layoutVoice();}
 private File bank,work,selected;private Spinner list;private SeekBar pitch;private TextView status,pitchValue,storage;private File[] displayed=new File[0];private float[] recording;private MediaPlayer player;private String pending="";
 private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
 private TextView text(String s){TextView t=new TextView(this);t.setText(s);t.setTextColor(StudioLayout.INK);t.setPadding(0,dp(6),0,dp(6));return t;}
 private void msg(String s){runOnUiThread(()->{if(!closed)status.setText(s);});}
 private void button(LinearLayout l,String s,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setOnClickListener(v->{if(!busy&&!BackgroundVoiceService.busy)action.run();else msg("หยุดเสียงเบื้องหลังหรืองานที่กำลังทำก่อน");});StudioStyle.button(b,false);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);l.addView(b,p);}
 private LinearLayout fold(LinearLayout root,String title){
  LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.VERTICAL);group.setVisibility(View.GONE);
  Button b=new Button(this);b.setText(title+" +");StudioStyle.button(b,false);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);root.addView(b,p);root.addView(group,new LinearLayout.LayoutParams(-1,-2));
  b.setOnClickListener(view->{boolean open=group.getVisibility()!=View.VISIBLE;group.setVisibility(open?View.VISIBLE:View.GONE);b.setText(title+(open?" −":" +"));});return group;
 }
 private boolean idle(){if(busy||BackgroundVoiceService.busy||AvatarService.studioOccupied()){msg("หยุดเซสชันอื่นและงานที่กำลังทำก่อน");return false;}return true;}
 @Override public void onCreate(Bundle state){super.onCreate(state);if(SbrApplication.redirectIfRecovery(this))return;if(AvatarService.studioOccupied()){finish();return;}bank=new File(getFilesDir(),"voicePacks");work=new File(getFilesDir(),"voiceWork");bank.mkdirs();work.mkdirs();if(state!=null)pending=state.getString("pending","");
  ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(18),dp(12),dp(18),dp(18));root.setBackgroundColor(StudioLayout.BG);scroll.setFillViewport(true);scroll.addView(root);StudioStyle.content(this,scroll,false);
  TextView title=text("Voice Studio");StudioStyle.title(title);root.addView(title);root.addView(text("แปลงเสียงในเครื่อง"));
  status=text("เลือกแพ็กเสียง");StudioStyle.status(status);root.addView(status);
  voiceColumns=new LinearLayout(this);voiceColumns.setGravity(Gravity.TOP);root.addView(voiceColumns,new LinearLayout.LayoutParams(-1,-2));
  voiceMain=voicePanel();voiceSettings=voicePanel();voiceColumns.addView(voiceMain);voiceColumns.addView(voiceSettings);layoutVoice();
  voiceMain.addView(text("โมเดลเสียง"));storage=text("");voiceMain.addView(storage);list=new Spinner(this);voiceMain.addView(list);
  voiceMain.addView(text("ใช้งานเสียง AI"));
  liveAction=new Button(this);StudioStyle.button(liveAction,true);liveAction.setText("เริ่มเสียงสด");liveAction.setOnClickListener(view->{if(live!=null)stopLive();else startLive(false);});voiceMain.addView(liveAction,new LinearLayout.LayoutParams(-1,-2));
  backgroundAction=new Button(this);StudioStyle.button(backgroundAction,false);backgroundAction.setText("เริ่มเสียงเบื้องหลัง");backgroundAction.setOnClickListener(view->{if(BackgroundVoiceService.busy){try{startService(new Intent(this,BackgroundVoiceService.class).setAction("STOP"));msg("กำลังหยุดเสียงเบื้องหลัง");}catch(Exception ex){msg("หยุดจากแถบแจ้งเตือน");}}else startBackground(false);});voiceMain.addView(backgroundAction,new LinearLayout.LayoutParams(-1,-2));
  backgroundState=text("");voiceMain.addView(backgroundState);
  LinearLayout importTools=fold(voiceMain,"เพิ่มโมเดลเสียง");
  button(importTools,"ติดตั้ง Cool Style",this::pickCool);
  button(importTools,"นำเข้า ONNX ZIP",this::pick);
  Button cancelInstall=new Button(this);cancelInstallAction=cancelInstall;cancelInstall.setAllCaps(false);cancelInstall.setText("ยกเลิกติดตั้ง Cool Style");StudioStyle.button(cancelInstall,false);voiceMain.addView(cancelInstall);cancelInstall.setOnClickListener(v->{if(presetBusy){presetCancelled=true;msg("กำลังยกเลิกการติดตั้ง");}else msg("ไม่มีการติดตั้งที่กำลังทำงาน");});
  LinearLayout packTools=fold(voiceMain,"จัดการโมเดล");
  button(packTools,"ล้างไฟล์ติดตั้ง Cool Style ที่ค้าง",()->{if(!idle()||!CoolVoiceInstaller.STAGING.compareAndSet(false,true))return;try{VoicePack.remove(new File(bank,CoolVoiceInstaller.STAGE));msg("ล้างไฟล์ติดตั้งที่ค้างแล้ว");}finally{CoolVoiceInstaller.STAGING.set(false);}});
  button(packTools,"เปลี่ยนชื่อโมเดล",this::renamePack);
  button(packTools,"รายละเอียดโมเดล",this::details);
  button(packTools,"ดูรูปแบบแพ็ก",()->new AlertDialog.Builder(this).setTitle("SBR Voice Pack").setMessage("ZIP ต้องมีไฟล์ที่ root: contentvec.onnx, rmvpe.onnx, voice.onnx (FP32 RVC f0 ตาม export contract), LICENSE.txt (ถ้ามี)\n\nไม่รองรับ PTH / INDEX หรือการแปลง PTH ในเครื่อง\nใช้เฉพาะไฟล์ที่เชื่อถือได้และมีสิทธิ์ใช้งานทุกส่วน").setPositiveButton("ปิด",null).show());
  button(packTools,"ดูบันทึกสิทธิ์",()->{if(selected==null)return;try(BufferedReader in=new BufferedReader(new FileReader(new File(selected,"rights.txt")))){StringBuilder b=new StringBuilder();String line;while((line=in.readLine())!=null&&b.length()<8000)b.append(line).append('\n');new AlertDialog.Builder(this).setTitle("บันทึกผู้ใช้").setMessage(b.toString()).setPositiveButton("ปิด",null).show();}catch(Exception e){msg("อ่านบันทึกไม่ได้");}});
  button(packTools,"ลบแพ็กที่เลือก",()->{if(!idle()||selected==null)return;File f=selected;new AlertDialog.Builder(this).setTitle("ลบ "+VoicePack.name(f)+" ?").setMessage("คืนพื้นที่ประมาณ "+VoicePack.formatSize(VoicePack.size(f))+" · ไม่ลบไฟล์ ZIP ต้นฉบับ").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(d,v)->{if(!idle())return;VoicePack.remove(f);if(!f.exists()){if(f.getName().equals(selection()))saveSelection("");msg("ลบโมเดลแล้ว");}else msg("ลบไม่ครบ · ตรวจสอบพื้นที่และลองใหม่");reload();}).show();});
  SharedPreferences computePrefs=getSharedPreferences("avatar",MODE_PRIVATE);
  TextView settingsTitle=text("ปรับเสียง");settingsTitle.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);voiceSettings.addView(settingsTitle);
  voiceSettings.addView(text("การประมวลผล AI"));
  Spinner compute=new Spinner(this);compute.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"ประหยัด RAM · 1 thread","สมดุล · สูงสุด 3 threads","เร็ว · สูงสุด 4 threads"}));voiceSettings.addView(compute);compute.setSelection(VoiceMath.profile(computePrefs.getInt("voiceComputeProfile",1)));compute.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View child,int n,long id){computePrefs.edit().putInt("voiceComputeProfile",VoiceMath.profile(n)).apply();}});

  int savedPitch=Math.max(-12,Math.min(12,computePrefs.getInt("streamVoicePitch",0)));pitchValue=text("Pitch "+savedPitch+" semitones");voiceSettings.addView(pitchValue);pitch=new SeekBar(this);pitch.setMax(24);pitch.setProgress(savedPitch+12);voiceSettings.addView(pitch);pitch.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar v){}public void onStopTrackingTouch(SeekBar v){}public void onProgressChanged(SeekBar v,int n,boolean u){pitchValue.setText("Pitch "+(n-12)+" semitones");if(u)computePrefs.edit().putInt("streamVoicePitch",n-12).apply();}});
  LinearLayout testTools=fold(voiceMain,"ทดสอบเสียง");
  button(testTools,"อัดเสียง 4 วินาที",this::record);button(testTools,"ฟังต้นฉบับ",()->play(new File(work,"original.wav")));button(testTools,"แปลงเสียง AI",this::convert);button(testTools,"ฟังผลลัพธ์",()->play(new File(work,"converted.wav")));
  LinearLayout benchmarkTools=fold(voiceSettings,"Benchmark");
  button(benchmarkTools,"ทดสอบความเร็วเสียงสด (Benchmark)",this::benchmark);
  Button cancelBenchmark=new Button(this);cancelBenchmarkAction=cancelBenchmark;cancelBenchmark.setAllCaps(false);cancelBenchmark.setText("ยกเลิก Benchmark");cancelBenchmark.setOnClickListener(v->{benchmarkCancelled=true;});StudioStyle.button(cancelBenchmark,false);benchmarkTools.addView(cancelBenchmark);
  benchmarkTools.addView(text("Benchmark ใช้เสียงที่อัดไว้ ไม่เปิดไมค์เพิ่ม ไม่ส่งเสียงออก และไม่ใช่เสียงสดจริง · เปรียบเทียบช่วง 0.2 / 0.3 / 0.5 / 1 / 2 วินาที"));
  voiceSettings.addView(text("ช่วงเสียงสด"));
  Spinner chunkChoice=new Spinner(this);chunkChoice.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"1 วินาที · ค่าเดิม","500 ms","300 ms · ทดลอง","200 ms · ทดลอง"}));voiceSettings.addView(chunkChoice);
  chunkChoice.setSelection(VoiceMath.liveChunkIndex(computePrefs.getInt("liveVoiceChunkMs",1000)));
  chunkChoice.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View child,int n,long id){computePrefs.edit().putInt("liveVoiceChunkMs",VoiceMath.liveChunkAt(n)).apply();}});
  voiceSettings.addView(text("ใช้ค่าในเซสชันถัดไป · ช่วง 200/300 ms ยังอยู่ระหว่างทดสอบ"));
  LinearLayout quality=fold(voiceSettings,"ความหน่วงและไมโครโฟน");
  CheckBox swift=new CheckBox(this);swift.setText("SwiftF0 · ทดลอง Pitch แบบเบา");swift.setChecked(computePrefs.getBoolean(VoiceMath.SWIFT_PITCH,false));quality.addView(swift);swift.setOnCheckedChangeListener((b,on)->computePrefs.edit().putBoolean(VoiceMath.SWIFT_PITCH,on).apply());
  button(quality,"ติดตั้ง SwiftF0 (135 KB)",()->installSwift());
  CheckBox int8=new CheckBox(this);int8.setText("ContentVec INT8 · ทดลองโมเดลเบา");int8.setChecked(computePrefs.getBoolean(VoiceMath.INT8_CONTENT,false));quality.addView(int8);int8.setOnCheckedChangeListener((b,on)->computePrefs.edit().putBoolean(VoiceMath.INT8_CONTENT,on).apply());
  button(quality,"นำเข้า ContentVec INT8 ของแพ็กที่เลือก",this::pickContentVariant);
  quality.addView(text("ใช้ไฟล์ ONNX ที่สร้างจากเครื่องมือ SBR ของ ContentVec ต้นฉบับเท่านั้น · ไม่เขียนทับโมเดล FP32 · ใช้กับเสียงสดและ Benchmark"));
  quality.addView(text("เลือก SwiftF0 หลังติดตั้ง · ใช้เฉพาะเสียงสดและ Benchmark · ปิดเพื่อใช้ RMVPE เดิม · MIT / Lars Nieradzik"));
  CheckBox shortContext=new CheckBox(this);shortContext.setText("ลด Padding เสียงสด (ทดลอง) · 200 ms รวม");shortContext.setChecked(computePrefs.getBoolean(VoiceMath.SHORT_CONTEXT,true));quality.addView(shortContext);shortContext.setOnCheckedChangeListener((b,on)->computePrefs.edit().putBoolean(VoiceMath.SHORT_CONTEXT,on).apply());
  quality.addView(text("ปิดเพื่อใช้ Padding เดิม 500 ms · ทดสอบ Benchmark และฟังคุณภาพก่อน"));
  CheckBox aec=new CheckBox(this);aec.setText("ลดเสียงย้อนเข้าไมค์ (AEC)");aec.setChecked(computePrefs.getBoolean(VoiceMath.ECHO_CANCEL,false));quality.addView(aec);aec.setOnCheckedChangeListener((b,on)->computePrefs.edit().putBoolean(VoiceMath.ECHO_CANCEL,on).apply());
  CheckBox ns=new CheckBox(this);ns.setText("ลดเสียงรบกวน (NS)");ns.setChecked(computePrefs.getBoolean(VoiceMath.NOISE_SUPPRESS,false));quality.addView(ns);ns.setOnCheckedChangeListener((b,on)->computePrefs.edit().putBoolean(VoiceMath.NOISE_SUPPRESS,on).apply());
  quality.addView(text("ใช้ค่าใหม่ในเซสชันถัดไป · AEC/NS ขึ้นกับอุปกรณ์ ไม่รับประกันตัดเสียงลำโพงได้ทั้งหมด"));
  LinearLayout livePolicy=fold(voiceSettings,"การทำงานเมื่อเครื่องมีภาระสูง");
  CheckBox stopPressure=new CheckBox(this);stopPressure.setText("หยุดเมื่อ AI ตามไม่ทัน 5 ช่วงติดกัน");stopPressure.setChecked(computePrefs.getBoolean(VoiceMath.STOP_ON_PRESSURE,false));livePolicy.addView(stopPressure);stopPressure.setOnCheckedChangeListener((b,on)->computePrefs.edit().putBoolean(VoiceMath.STOP_ON_PRESSURE,on).apply());
  CheckBox stopHeat=new CheckBox(this);stopHeat.setText("หยุดเมื่อ Android แจ้งความร้อนระดับ Severe");stopHeat.setChecked(computePrefs.getBoolean(VoiceMath.STOP_ON_HEAT,false));livePolicy.addView(stopHeat);stopHeat.setOnCheckedChangeListener((b,on)->computePrefs.edit().putBoolean(VoiceMath.STOP_ON_HEAT,on).apply());
  livePolicy.addView(text("ปิดทั้งสอง: แจ้งเตือนและข้ามเสียงเก่า · ไม่ลดคุณภาพเอง · Android ยังจัดการความร้อนตามปกติ · หยุดเมื่อไมค์หรือเสียงออกเสียหาย · ใช้ค่าในเซสชันถัดไป"));
  LinearLayout discordTools=fold(voiceSettings,"ทดสอบเสียงกับ Discord");
  discordTools.addView(text("เสียงออกตาม Android · ลำโพงอาจเกิดเสียงย้อน · Bluetooth อาจหน่วง"));
  discordTools.addView(text("ทดสอบ Discord Audio Capture · เปิดแชร์ทั้งหน้าจอใน Discord ก่อน กลับมาที่หน้านี้และให้ผู้รับยืนยันเสียง · ไม่ใช่ไมโครโฟนเสมือน"));
  button(discordTools,"ทดสอบแชร์เสียงสัญญาณ (ไม่ใช้ไมค์)",this::captureTone);
  button(discordTools,"ทดสอบแชร์เสียง AI ที่แปลงแล้ว",()->confirmCapture(()->play(new File(work,"converted.wav"),true)));
  button(discordTools,"ทดลองแชร์เสียง AI สด",()->confirmCapture(()->startLive(true)));
  button(discordTools,"เริ่มเสียง AI เบื้องหลังสำหรับแชร์",()->confirmCapture(()->startBackground(true)));
  button(testTools,"ส่งออก WAV",()->{if(!new File(work,"converted.wav").isFile()){msg("ยังไม่มีผลลัพธ์");return;}startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/wav").putExtra(Intent.EXTRA_TITLE,"SBR-voice.wav"),82);});button(root,"กลับ",this::onBackPressed);reload();syncVoiceControls();
 }
 private File[] packs(){return StreamVoice.list(getFilesDir());}
 private String selection(){return getSharedPreferences("avatar",MODE_PRIVATE).getString("streamVoicePack","");}
 private void saveSelection(String id){getSharedPreferences("avatar",MODE_PRIVATE).edit().putString("streamVoicePack",id).apply();}
 private void reload(){
  displayed=packs();String[] labels=new String[displayed.length+1];labels[0]="ยังไม่ได้เลือก";String current=selection();int choice=0;long total=0;
  for(int n=0;n<displayed.length;n++){File f=displayed[n];labels[n+1]=VoicePack.label(f);total+=VoicePack.size(f);if(f.getName().equals(current))choice=n+1;}
  list.setOnItemSelectedListener(null);list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,labels));list.setSelection(choice);
  selected=choice==0?null:displayed[choice-1];if(choice==0&&!current.isEmpty())saveSelection("");
  list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View child,int n,long id){if(n!=list.getSelectedItemPosition())return;selected=n>0&&n<=displayed.length?displayed[n-1]:null;saveSelection(selected==null?"":selected.getName());}});
  storage.setText("คลังเสียง "+displayed.length+"/4 · "+VoicePack.formatSize(total)+"\nพื้นที่ว่างในเครื่อง "+VoicePack.formatSize(bank.getUsableSpace()));
 }
 private void renamePack(){
  if(!idle()||selected==null){msg("เลือกโมเดลก่อน");return;}File f=selected;EditText input=new EditText(this);input.setSingleLine(true);input.setText(VoicePack.name(f));input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(48)});
  AlertDialog d=new AlertDialog.Builder(this).setTitle("เปลี่ยนชื่อโมเดล").setView(input).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(x->{if(!idle())return;try{VoicePack.rename(f,input.getText().toString());reload();d.dismiss();msg("บันทึกชื่อแล้ว");}catch(IOException e){input.setError(e.getMessage());}}));d.show();
 }
 private void details(){
  if(selected==null){msg("เลือกโมเดลก่อน");return;}File f=selected;StringBuilder b=new StringBuilder("RVC ONNX · FP32\n");
  for(String file:VoicePack.REQUIRED)b.append(file).append(" · ").append(VoicePack.formatSize(new File(f,file).length())).append('\n');
  b.append("\nขนาดรวม ").append(VoicePack.formatSize(VoicePack.size(f))).append("\nตรวจรูปแบบตอนนำเข้าแล้ว · คุณภาพเสียงต้องทดสอบเอง");
  new AlertDialog.Builder(this).setTitle(VoicePack.name(f)).setMessage(b.toString()).setPositiveButton("ปิด",null).show();
 }
 private void pickCool(){
  if(!idle()||packs().length>=4){msg("หยุดงานหรือลบแพ็กเดิมก่อน");return;}
  for(File pack:packs())if(VoicePack.name(pack).equals("Common Voice · Cool Style")){msg("มีแพ็ก Cool Style แล้ว · เลือกในคลังเสียง");return;}
  if(bank.getUsableSpace()<VoicePack.MARGIN){msg("พื้นที่ว่างไม่พอ");return;}
  new AlertDialog.Builder(this).setTitle("ติดตั้ง Cool Style")
   .setMessage("เลือก SBR-private-voice-onnx.zip ที่ Export ไว้ · ดาวน์โหลด ContentVec และ RMVPE จาก Hugging Face เพิ่มประมาณ 741 MB (แนะนำ Wi-Fi) · ทำต่อได้จากไฟล์ที่ตรวจสอบผ่านแล้ว · ไม่ส่งไฟล์เสียงหรือไมค์ออกจากเครื่อง\n\n"+CoolVoiceInstaller.TERMS+"\n\nกดยืนยันเมื่อได้ตรวจและยอมรับสิทธิ์ของทั้งสามไฟล์แล้ว")
   .setNegativeButton("ยกเลิก",null).setNeutralButton("ยืนยันและทำต่อ",(d,w)->{if(new File(new File(bank,CoolVoiceInstaller.STAGE),"voice.onnx").isFile())installCool(null);else msg("เลือก ZIP ครั้งแรกก่อน");}).setPositiveButton("ยืนยันและเลือก ZIP",(d,w)->{if(!idle())return;pending="cool-style-v1";startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),84);}).show();
 }
 private void installCool(Uri u){
  if(!idle()||packs().length>=4||bank.getUsableSpace()<VoicePack.MARGIN||!CoolVoiceInstaller.STAGING.compareAndSet(false,true)){msg("พื้นที่หรือคลังไม่พร้อม");return;}
  presetCancelled=false;presetBusy=true;busy=true;DiagnosticLog log=DiagnosticLog.get(this);long ticket=log.ticket(),started=SystemClock.elapsedRealtime();worker.execute(()->{
   File tmp=new File(bank,CoolVoiceInstaller.STAGE);String result;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.ERROR;
   try{if(!tmp.isDirectory()&&!tmp.mkdir())throw new IOException("สร้างโฟลเดอร์ไม่ได้");CoolVoiceInstaller.install(u==null?null:getContentResolver().openInputStream(u),tmp,()->!closed&&!presetCancelled,this::msg);msg("ตรวจรูปแบบ ONNX ทั้งสาม");RvcPreview.preflight(getApplicationContext(),new File(tmp,"contentvec.onnx"),new File(tmp,"rmvpe.onnx"),new File(tmp,"voice.onnx"));if(closed||presetCancelled)throw new IOException("ยกเลิกติดตั้ง");File installed=new File(bank,"pack-"+System.currentTimeMillis()+"-"+UUID.randomUUID());if(!tmp.renameTo(installed))throw new IOException("บันทึกแพ็กไม่ได้");saveSelection(installed.getName());outcome=DiagnosticLog.Outcome.OK;result="ติดตั้ง Cool Style แล้ว · อัดเสียงทดสอบก่อนเริ่มเสียงสด";}
   catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;result="RAM ไม่พอสำหรับตรวจโมเดล";}catch(Exception|LinkageError e){if(closed||presetCancelled){outcome=DiagnosticLog.Outcome.CANCELLED;result="ยกเลิกติดตั้ง";}else result="ติดตั้งไม่สำเร็จ: "+e.getMessage();}finally{CoolVoiceInstaller.STAGING.set(false);log.job(ticket,DiagnosticLog.Event.AI_MODEL_DOWNLOAD,outcome,started,0,0);presetBusy=false;busy=false;}
   msg(result);runOnUiThread(()->{if(!closed)reload();});
  });
 }
 private void pick(){if(!idle()||packs().length>=4){msg("หยุดงานหรือลบแพ็กเดิมก่อน · สูงสุด 4 แพ็ก");return;}LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(16),0,dp(16),0);EditText note=new EditText(this);note.setHint("แหล่งที่มาและใบอนุญาตทั้ง 3 โมเดล");box.addView(note);CheckBox agree=new CheckBox(this);agree.setText("ยืนยันสิทธิ์และเชื่อถือแหล่งไฟล์");box.addView(agree);AlertDialog d=new AlertDialog.Builder(this).setTitle("ข้อมูลสิทธิ์แพ็กเสียง").setView(box).setNegativeButton("ยกเลิก",null).setPositiveButton("เลือก ZIP",null).create();d.setOnShowListener(v->d.getButton(-1).setOnClickListener(x->{String s=note.getText().toString().trim();if(!agree.isChecked()||s.length()<5||s.length()>2000){msg("ระบุที่มาและยืนยันสิทธิ์ก่อน");return;}pending=s;d.dismiss();startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),81);}));d.show();}
 private void install(Uri u,String rights){if(!idle())return;busy=true;msg("กำลังตรวจ ZIP และ ONNX");DiagnosticLog log=DiagnosticLog.get(this);long ticket=log.ticket(),started=SystemClock.elapsedRealtime();worker.execute(()->{File tmp=new File(bank,"tmp-"+UUID.randomUUID());String result;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.ERROR;try{if(!tmp.mkdir())throw new IOException("สร้างโฟลเดอร์ไม่ได้");VoicePack.extract(getContentResolver().openInputStream(u),tmp,rights,remaining->!closed&&bank.getUsableSpace()>remaining);msg("ตรวจ signature ของ ONNX · ยังไม่ใช่การทดสอบคุณภาพเสียง");RvcPreview.preflight(getApplicationContext(),new File(tmp,"contentvec.onnx"),new File(tmp,"rmvpe.onnx"),new File(tmp,"voice.onnx"));if(closed)throw new IOException("ยกเลิก");File installed=new File(bank,"pack-"+System.currentTimeMillis()+"-"+UUID.randomUUID());if(!tmp.renameTo(installed))throw new IOException("บันทึกแพ็กไม่ได้");saveSelection(installed.getName());outcome=DiagnosticLog.Outcome.OK;result="นำเข้าและตรวจรูปแบบแล้ว · ทดลองแปลงเสียงเพื่อยืนยัน";}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;result="RAM ไม่พอสำหรับตรวจโมเดล";}catch(Exception|LinkageError e){if(closed)outcome=DiagnosticLog.Outcome.CANCELLED;result="นำเข้าไม่สำเร็จ: "+e.getMessage();}finally{VoicePack.remove(tmp);log.job(ticket,DiagnosticLog.Event.AI_MODEL_IMPORT,outcome,started,0,0);busy=false;}msg(result);runOnUiThread(()->{if(!closed)reload();});});}
 private void record(){if(!idle())return;if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},83);return;}stopPlayer();busy=true;recording=null;new File(work,"original.wav").delete();new File(work,"converted.wav").delete();msg("กำลังอัดเสียง 4 วินาที");worker.execute(()->{AudioRecord ar=null;try{int size=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);if(size<=0)throw new IOException("ไม่รองรับไมค์ 16 kHz");ar=new AudioRecord(MediaRecorder.AudioSource.MIC,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(4096,size*2));if(ar.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("เปิดไมค์ไม่ได้");short[] pcm=new short[64000];ar.startRecording();int n=0;while(n<pcm.length&&visible&&!closed){int k=ar.read(pcm,n,Math.min(1024,pcm.length-n));if(k<=0)throw new IOException("อ่านไมค์ไม่ได้");n+=k;}if(n!=pcm.length||!visible||closed)throw new IOException("ยกเลิกการอัด");float[] f=new float[n];for(int i=0;i<n;i++)f[i]=pcm[i]/32768f;RvcPreview.writeWav(new File(work,"original.wav"),f,0,n,16000);recording=f;msg("อัดเสียงเสร็จ");}catch(Exception e){msg("อัดไม่สำเร็จ: "+e.getMessage());}finally{if(ar!=null){try{ar.stop();}catch(Exception ignored){}ar.release();}busy=false;}});}
 private void convert(){if(!idle()||recording==null||selected==null){msg("อัดเสียงและเลือกแพ็กก่อน");return;}stopPlayer();busy=true;float[] f=recording;File pack=selected,dest=new File(work,"converted.wav");dest.delete();int semitones=pitch.getProgress()-12;int profile=VoiceMath.profile(getSharedPreferences("avatar",MODE_PRIVATE).getInt("voiceComputeProfile",1));long start=SystemClock.elapsedRealtime();DiagnosticLog log=DiagnosticLog.get(this);long ticket=log.ticket();worker.execute(()->{DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;try{RvcPreview.convert(getApplicationContext(),new File(pack,"contentvec.onnx"),new File(pack,"rmvpe.onnx"),new File(pack,"voice.onnx"),f,semitones,profile,dest,this::msg);msg(String.format(Locale.US,"แปลงเสร็จ · %.1f วินาที",(SystemClock.elapsedRealtime()-start)/1000.0));}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;dest.delete();msg("RAM ไม่พอ · ลองโหมดประหยัดหรือปิดแอปอื่น");}catch(Exception|LinkageError e){outcome=DiagnosticLog.Outcome.ERROR;dest.delete();msg("แปลงไม่สำเร็จ: "+e.getMessage());}finally{log.job(ticket,DiagnosticLog.Event.VOICE_CONVERT,outcome,start,0,0);busy=false;}});}
 private void pickContentVariant(){
  if(!idle()||selected==null){msg("เลือกแพ็กเสียงก่อน");return;}
  new AlertDialog.Builder(this).setTitle("นำเข้า ContentVec INT8").setMessage("เลือกเฉพาะไฟล์ที่สร้างจากเครื่องมือ SBR ในเครื่องที่เชื่อถือได้และมีสิทธิ์ใช้งาน · ตรวจ source SHA-256 และเทียบผลกับต้นฉบับ").setNegativeButton("ยกเลิก",null).setPositiveButton("ยืนยันและเลือก",(d,v)->{
   if(!idle()||selected==null)return;
   pending="int8:"+selected.getName();startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),85);
  }).show();
 }
 private void importContentVariant(Uri uri,String target){
  if(!idle()||target==null||!target.startsWith("int8:"))return;
  File pack=null;for(File f:packs())if(f.getName().equals(target.substring(5)))pack=f;
  if(pack==null){msg("ไม่พบแพ็กเดิม");return;}
  final File dir=pack;busy=true;msg("ตรวจ ContentVec INT8 เทียบต้นฉบับ");
  worker.execute(()->{
   File tmp=null;
   try{
    File original=new File(dir,"contentvec.onnx");
    tmp=File.createTempFile("int8-import-",".part",dir);
    try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){
     if(in==null)throw new IOException("เปิดไฟล์ไม่ได้");
     byte[] buf=new byte[65536];long size=0;for(int n;(n=in.read(buf))!=-1;){
      if(closed||!visible)throw new InterruptedIOException("ยกเลิก");
      size+=n;if(size>=original.length()||size>VoicePack.LIMIT||dir.getUsableSpace()<VoicePack.MARGIN)throw new IOException("ขนาดหรือพื้นที่ไม่พอ");
      out.write(buf,0,n);
     }
    }
    RvcPreview.validateContentVariant(getApplicationContext(),original,tmp,new File(dir,"voice.onnx"),()->!closed&&visible);
    if(closed||!visible)throw new InterruptedIOException("ยกเลิก");
    java.nio.file.Files.move(tmp.toPath(),new File(dir,"contentvec-int8.onnx").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    msg("นำเข้า INT8 สำเร็จ · เปิดตัวเลือกและทดสอบ Benchmark/ฟังเสียงจริง");
   }catch(OutOfMemoryError e){msg("RAM ไม่พอสำหรับตรวจ INT8");}
   catch(Exception|LinkageError e){msg("นำเข้า INT8 ไม่สำเร็จ: "+e.getMessage());}
   finally{if(tmp!=null)tmp.delete();busy=false;runOnUiThread(()->{if(!closed)reload();});}
  });
 }
 private void installSwift(){
  if(!idle()||!visible)return;
  new AlertDialog.Builder(this).setTitle("ติดตั้ง SwiftF0 0.3.0").setMessage("ดาวน์โหลดโมเดลวิเคราะห์ระดับเสียง 135 KB จาก GitHub ของ Lars Nieradzik (MIT) · ไม่ส่งเสียงหรือข้อมูลของคุณ · ไม่ลบ RMVPE").setNegativeButton("ยกเลิก",null).setPositiveButton("ติดตั้ง",(d,v)->{
   if(!idle()||!visible)return;
   busy=true;msg("กำลังติดตั้ง SwiftF0");
   worker.execute(()->{
    try{SwiftPitch.install(getApplicationContext(),()->!closed&&visible);msg("ติดตั้ง SwiftF0 แล้ว · เปิดตัวเลือก SwiftF0 และทดสอบ Benchmark");}
    catch(Exception|LinkageError e){msg("ติดตั้ง SwiftF0 ไม่สำเร็จ: "+e.getMessage());}
    finally{busy=false;}
   });
  }).show();
 }
 private void benchmark(){
  if(!idle()||!visible||recording==null||selected==null){msg("อัดเสียง 4 วินาทีและเลือกแพ็กก่อน");return;}
  stopPlayer();busy=true;benchmarkCancelled=false;benchmarkBusy=true;
  final float[] speech=recording;final File pack=selected;final int semitones=pitch.getProgress()-12;
  final int profile=VoiceMath.profile(getSharedPreferences("avatar",MODE_PRIVATE).getInt("voiceComputeProfile",1));
  msg("Benchmark · กำลังโหลดโมเดลครั้งเดียว");
  worker.execute(()->{
   String report="";long loading=SystemClock.elapsedRealtime();
   try(RvcPreview.Engine engine=new RvcPreview.Engine(getApplicationContext(),new File(pack,"contentvec.onnx"),new File(pack,"rmvpe.onnx"),new File(pack,"voice.onnx"),profile,()->!closed&&visible&&!benchmarkCancelled,true)){
    long loadMs=SystemClock.elapsedRealtime()-loading;
    report="โหลดโมเดล "+loadMs+" ms · "+engine.contentName()+" · "+engine.pitchName()+" · Padding รวม "+(getSharedPreferences("avatar",MODE_PRIVATE).getBoolean(VoiceMath.SHORT_CONTEXT,true)?200:500)+" ms";
    for(int length:new int[]{3200,4800,8000,16000,32000}){
     if(closed||!visible||benchmarkCancelled)throw new IOException("ยกเลิก Benchmark");
     // A warm-up followed by at least eight seconds of source windows
     // (minimum five, maximum forty), with per-window deadline statistics.
     float[] warm=VoiceMath.benchmarkWindow(speech,length,0);
     RvcPreview.Audio warmed=engine.run(warm,semitones,ignored->{});StreamVoiceMath.liveAvailable(warmed.samples,warmed.rate,length*3);
     int count=Math.max(5,Math.min(40,(8*RvcPreview.RATE+length-1)/length));
     long[] timings=new long[count];
     long total=0,worst=0,contentTotal=0,pitchTotal=0,synthTotal=0;int misses=0;
     for(int n=0;n<count;n++){
      if(closed||!visible||benchmarkCancelled)throw new IOException("ยกเลิก Benchmark");
      float[] chunk=VoiceMath.benchmarkWindow(speech,length,(long)n*length);
      long started=SystemClock.elapsedRealtime();
      RvcPreview.Audio output=engine.run(chunk,semitones,ignored->{});
      long elapsed=SystemClock.elapsedRealtime()-started;
      StreamVoiceMath.liveAvailable(output.samples,output.rate,length*3);
      timings[n]=elapsed;if(elapsed*RvcPreview.RATE>1000L*length)misses++;total+=elapsed;worst=Math.max(worst,elapsed);contentTotal+=output.contentMs;pitchTotal+=output.pitchMs;synthTotal+=output.synthMs;
     }
     double chunkMs=1000.0*length/RvcPreview.RATE,average=total/(double)count,rtf=average/chunkMs;
     long p95=VoiceMath.percentile(timings,95);
     report+=String.format(Locale.US,"\n%.1f s · เฉลี่ย %.0f ms · P95 %d · สูงสุด %d ms · RTF %.2f · เกินเวลา %d/%d · %s",chunkMs/1000,average,p95,worst,rtf,misses,count,misses==0&&p95<=chunkMs*0.75?"มีเผื่อเวลา":misses==0?"เผื่อเวลาน้อย":"ช้ากว่าเสียงเข้าบางช่วง");
     report+=String.format(Locale.US,"\n  ContentVec %.0f · %s %.0f · Synth %.0f ms",contentTotal/(double)count,engine.pitchName(),pitchTotal/(double)count,synthTotal/(double)count);
     msg(report+"\nกำลังทดสอบ...");
    }
    if(benchmarkCancelled||closed||!visible)throw new IOException("ยกเลิก Benchmark");
    msg(report+"\nเสร็จ · RTF < 1 คือแปลงเร็วกว่าเสียงเข้า · เลือกช่วงสั้นที่สุดที่มีเวลาเผื่อและฟังเสียงจริงแล้ว · 2 s ใช้เทียบผลเท่านั้น · ไม่รวมไมค์ เล่นเสียง Crossfade และเกม");
   }catch(OutOfMemoryError e){msg(report+"\nหยุด · RAM ไม่พอ");}
    catch(Exception|LinkageError e){msg(report+"\nหยุด · "+e.getMessage());}
   finally{busy=false;benchmarkBusy=false;}
  });
 }
 private void confirmCapture(Runnable action){
  if(!idle()||!visible)return;
  if(!LiveVoiceEngine.shareCaptureAllowed(this)){msg("นโยบายเสียง Android ของแอปไม่อนุญาตให้แอปอื่นจับเสียง");return;}
  new AlertDialog.Builder(this).setTitle("อนุญาตให้แอปอื่นจับเสียงนี้?")
   .setMessage("เสียงที่เล่นในโหมดทดสอบอาจถูกส่งไปยังผู้ชมที่กำลังแชร์หน้าจอ หรือถูกแอปอื่นที่ได้รับสิทธิ์จับเสียงบันทึกได้ · ใช้เฉพาะเสียงที่ยินยอมแชร์ · ไม่เปิดการแชร์หน้าจอให้โดยอัตโนมัติ")
   .setNegativeButton("ยกเลิก",null).setPositiveButton("เริ่มทดสอบ",(d,v)->{if(idle()&&visible)action.run();}).show();
 }
 private void captureTone(){
  confirmCapture(()->{
   stopPlayer();busy=true;msg("กำลังสร้างเสียงทดสอบ");
   worker.execute(()->{
    File f=new File(work,"capture-test.wav");String error=null;
    try{
     int rate=16000;float[] samples=new float[rate*4];
     for(int i=0;i<samples.length;i++){
      int part=i%rate;if(part>=rate/2)continue;
      double envelope=Math.min(1,Math.min(part,rate/2-part)/160.0);
      samples[i]=(float)(.16*envelope*Math.sin(2*Math.PI*(i/rate%2==0?440:660)*i/rate));
     }
     RvcPreview.writeWav(f,samples,0,samples.length,rate);
    }catch(Exception e){error=e.getMessage();}
    final String failure=error;
    runOnUiThread(()->{busy=false;if(closed||!visible)return;if(failure!=null){msg("สร้างเสียงทดสอบไม่ได้: "+failure);return;}play(f,true);});
   });
  });
 }
 private void startLive(boolean shareCapture){
  if(!idle()||!visible||selected==null){msg("เลือกแพ็กเสียงและหยุดงานอื่นก่อน");return;}
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},83);return;}
  stopPlayer();busy=true;
  LiveVoiceEngine engine=new LiveVoiceEngine(this,()->!closed&&visible&&!AvatarService.studioOccupied()&&!BackgroundVoiceService.busy,this::msg,()->{live=null;busy=false;});
  LiveVoiceEngine.LiveSession session=engine.new LiveSession(selected,pitch.getProgress()-12,VoiceMath.profile(getSharedPreferences("avatar",MODE_PRIVATE).getInt("voiceComputeProfile",1)),shareCapture);
  live=session;msg("Live Voice · กำลังโหลดโมเดล");
  worker.execute(session::run);
 }
 private void startBackground(boolean shareCapture){
  if(!idle()||!visible||selected==null){msg("เลือกแพ็กเสียงและหยุดงานอื่นก่อน");return;}
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},83);return;}
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},87);msg("อนุญาตแจ้งเตือนเพื่อหยุดเสียงได้ แล้วกดเริ่มใหม่");return;}
  NotificationManager nm=getSystemService(NotificationManager.class);
  if(nm==null||!nm.areNotificationsEnabled()){msg("เปิดการแจ้งเตือนของแอปก่อน");return;}
  stopPlayer();
  Intent i=new Intent(this,BackgroundVoiceService.class).setAction("START").putExtra("share_capture",shareCapture).putExtra("pack",selected.getName()).putExtra("pitch",pitch.getProgress()-12).putExtra("profile",VoiceMath.profile(getSharedPreferences("avatar",MODE_PRIVATE).getInt("voiceComputeProfile",1)));
  if(BackgroundVoiceService.start(this,i))msg(shareCapture?"เริ่มเสียงเบื้องหลังสำหรับแชร์ · ให้ผู้รับยืนยันผล":"เริ่มเสียงเบื้องหลังส่วนตัว · ดูแถบแจ้งเตือน");
  else msg("เริ่มบริการเสียงเบื้องหลังไม่ได้");
 }
 private void stopLive(){LiveVoiceEngine.LiveSession s=live;if(s!=null){s.requestStop();msg("กำลังหยุด Live Voice · รอการประมวลผลช่วงปัจจุบัน");}}
 private void play(File f){play(f,false);}
 private void play(File f,boolean shareCapture){
  if(!visible||closed||!f.isFile()){msg("ยังไม่มีไฟล์เสียงหรือหน้าไม่พร้อม");return;}
  stopPlayer();
  try{
   if(shareCapture)LiveVoiceEngine.requireShareCapture(this);
   player=new MediaPlayer();
   player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).setAllowedCapturePolicy(shareCapture?AudioAttributes.ALLOW_CAPTURE_BY_ALL:AudioAttributes.ALLOW_CAPTURE_BY_NONE).build());
   player.setDataSource(f.getAbsolutePath());player.prepare();
   player.setOnCompletionListener(p->{if(player==p){stopPlayer();if(shareCapture)msg("จบเสียงทดสอบ · ให้ผู้รับยืนยันผล");}});
   if(shareCapture)player.setVolume(.35f,.35f);
   player.start();if(shareCapture)msg("กำลังเล่นเสียงที่อนุญาตให้จับ · ให้ผู้รับยืนยันว่าได้ยิน");
  }catch(Exception e){stopPlayer();msg("เล่นเสียงไม่ได้: "+e.getMessage());}
 }
 private void stopPlayer(){if(player!=null){player.release();player=null;}}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(SbrApplication.recoveryBlocked()||isFinishing())return;if(res!=RESULT_OK||data==null||data.getData()==null)return;Uri u=data.getData();if(req==85){String target=pending;pending="";importContentVariant(u,target);}if(req==81){String note=pending;pending="";install(u,note);}if(req==84){boolean accepted="cool-style-v1".equals(pending);pending="";if(accepted)installCool(u);}if(req==82&&idle()){busy=true;worker.execute(()->{try(InputStream in=new FileInputStream(new File(work,"converted.wav"));OutputStream out=getContentResolver().openOutputStream(u,"w")){if(out==null)throw new IOException();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);msg("ส่งออก WAV แล้ว");}catch(Exception e){msg("ส่งออกไม่ได้");}finally{busy=false;}});}}
 @Override protected void onSaveInstanceState(Bundle b){b.putString("pending",pending);super.onSaveInstanceState(b);}
 @Override protected void onResume(){super.onResume();visible=true;ui.removeCallbacks(controlsTick);if(voiceColumns!=null)controlsTick.run();}
 @Override protected void onPause(){visible=false;ui.removeCallbacks(controlsTick);benchmarkCancelled=true;if(presetBusy)presetCancelled=true;stopLive();stopPlayer();super.onPause();}
 @Override public void onBackPressed(){if(live!=null){stopLive();return;}if(busy){msg("งานกำลังดำเนินการ");return;}super.onBackPressed();}
 @Override protected void onDestroy(){closed=true;visible=false;ui.removeCallbacks(controlsTick);stopLive();stopPlayer();worker.shutdown();super.onDestroy();}
}
