package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

/** Foreground manual selection. Source bitmap is immutable; exports are separate aligned layers. */
public final class ImageCutoutActivity extends Activity {
 private static final int PICK=90,PNG=91,MASK=92,ZIP=93,IMPORT_GRAY_MASK=94,IMPORT_ALPHA_MASK=95;
 private static final long INPUT_MAX=24L*1024*1024,PNG_MAX=2L*1024*1024;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private volatile boolean closed,cancelled;private boolean busy;
 private File work,readyZip;
 private Bitmap source,result,originalSource;private byte[] mask,aiMask;
 private boolean inpaintResult;
 private final ArrayList<Float> points=new ArrayList<>(),samPoints=new ArrayList<>(),samLabels=new ArrayList<>();
 private int pointMode=0;
 private final SamEmbeddingCache samCache=new SamEmbeddingCache();
 private final ImageViewport viewport=new ImageViewport();
 private LinearLayout[] stages;
 private Spinner stageSelector;private TextView zoomLabel;
 private LinearLayout common;
 private CreatorProjectStore projectStore;private String projectId,projectName;private long projectRevision;
 private TextView projectStatus;private Spinner modeSelector;private boolean restoring;
 private LinearLayout page,controls,workspace,canvasPane;private ScrollView toolsScroll;private CutView canvas;private TextView status,layerStatus,featherLabel;
 private Spinner kind;private CheckBox invert;private SeekBar feather;private Button cancel;private boolean showResult;
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private boolean idle(){if(busy||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){status.setText("หยุด Studio หรืองานที่กำลังทำก่อน");return false;}return true;}
 private TextView label(LinearLayout l,String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(0xff292638);v.setPadding(0,dp(5),0,dp(5));l.addView(v);return v;}
 private Button btn(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->{if(idle())r.run();});l.addView(b);StudioStyle.sectionButton(b,false);return b;}
 private void setEnabledTree(View v,boolean enabled){v.setEnabled(enabled);if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)setEnabledTree(g.getChildAt(i),enabled);}}
 private void busy(boolean b,String s){busy=b;status.setText(s);setEnabledTree(controls,!b);setEnabledTree(common,!b);cancel.setEnabled(b);canvas.invalidate();}
 private LinearLayout column(LinearLayout parent){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);parent.addView(l);return l;}
 private void showStage(int n){if(stages==null)return;for(int i=0;i<stages.length;i++)stages[i].setVisibility(i==n?View.VISIBLE:View.GONE);}
 private void updateZoom(){if(zoomLabel!=null)zoomLabel.setText(String.format(Locale.US,"%.1f×",viewport.zoom));}
 private void resetZoom(){viewport.reset();updateZoom();if(canvas!=null)canvas.invalidate();}
 @Override public void onCreate(Bundle state){super.onCreate(state);if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){finish();return;}
  projectStore=new CreatorProjectStore(new File(getFilesDir(),"creator-projects-v1"));
  work=new File(getCacheDir(),"cutout-"+UUID.randomUUID());if(!work.mkdir()){finish();return;}
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setBackgroundColor(StudioLayout.BG);
  label(root,"Image & Mask Editor",24).setTypeface(Typeface.DEFAULT,Typeface.BOLD);status=label(root,"เลือกภาพต้นฉบับ",15);
  workspace=new LinearLayout(this);root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
  canvasPane=new LinearLayout(this);canvasPane.setOrientation(LinearLayout.VERTICAL);canvasPane.setPadding(dp(4),dp(4),dp(4),dp(4));canvasPane.setBackground(StudioStyle.shape(this,StudioLayout.RAIL,12,0));workspace.addView(canvasPane);
  canvas=new CutView();canvasPane.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout zoomBar=new LinearLayout(this);zoomBar.setOrientation(LinearLayout.HORIZONTAL);canvasPane.addView(zoomBar,new LinearLayout.LayoutParams(-1,-2));
  Button zoomOut=new Button(this);zoomOut.setText("−");StudioStyle.button(zoomOut,false);zoomBar.addView(zoomOut,new LinearLayout.LayoutParams(0,dp(48),1));zoomOut.setOnClickListener(v->{if(idle())canvas.zoomBy(1/1.5f);});
  zoomLabel=new TextView(this);zoomLabel.setGravity(Gravity.CENTER);zoomLabel.setTextColor(Color.WHITE);zoomLabel.setText("1.0×");zoomBar.addView(zoomLabel,new LinearLayout.LayoutParams(0,dp(48),1));
  Button zoomIn=new Button(this);zoomIn.setText("+");StudioStyle.button(zoomIn,false);zoomBar.addView(zoomIn,new LinearLayout.LayoutParams(0,dp(48),1));zoomIn.setOnClickListener(v->{if(idle())canvas.zoomBy(1.5f);});
  Button fit=new Button(this);fit.setText("Fit");StudioStyle.button(fit,false);zoomBar.addView(fit,new LinearLayout.LayoutParams(0,dp(48),1));fit.setOnClickListener(v->{if(idle())resetZoom();});
  toolsScroll=new ScrollView(this);toolsScroll.setFillViewport(true);workspace.addView(toolsScroll);
  page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(12),dp(8),dp(12),dp(12));StudioStyle.panel(page);toolsScroll.addView(page);
  label(page,"เครื่องมือ · Polygon / PNG Mask / เลเยอร์",16).setTypeface(Typeface.DEFAULT,Typeface.BOLD);
  cancel=new Button(this);cancel.setText("ยกเลิกงาน");StudioStyle.button(cancel,false);cancel.setEnabled(false);cancel.setOnClickListener(v->{cancelled=true;status.setText("กำลังยกเลิก");});root.addView(cancel);
  common=column(page);
  label(common,"บีบสองนิ้วเพื่อซูม · ลากเพื่อเลื่อนเมื่อซูม · แตะเพื่อเลือกจุด",12);
  projectStatus=label(common,"โปรเจกต์: ยังไม่ได้บันทึก",14);
  btn(common,"บันทึกโปรเจกต์ / เวอร์ชันใหม่",this::saveProject);
  btn(common,"เปิดโปรเจกต์ / กู้คืนเวอร์ชัน",this::openProjects);
  btn(common,"นำเข้าภาพใหม่",this::pick);
  btn(common,"สลับภาพทำงาน / ผลลัพธ์",()->{if(result==null){status.setText("ยังไม่มีผลลัพธ์");return;}showResult=!showResult;canvas.invalidate();});
  controls=column(page);stageSelector=new Spinner(this);
  stageSelector.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"1 · นำเข้า Mask","2 · แยกชิ้นส่วน","3 · ภาพทำงาน / ผลเดิม","4 · เลเยอร์และส่งออก"}));controls.addView(stageSelector);
  stages=new LinearLayout[4];for(int i=0;i<4;i++)stages[i]=column(controls);
  LinearLayout bg=stages[0],sel=stages[1],fill=stages[2],output=stages[3];
  label(bg,"นำเข้า Mask ที่ตรงกับขนาดภาพต้นฉบับ",18);
  btn(bg,"นำเข้า PNG Mask ขาว–ดำ",()->pickMask(false));
  btn(bg,"นำเข้า Alpha จาก PNG",()->pickMask(true));
  label(bg,"ขาว = เก็บ · ดำ = ตัด · Alpha โปร่งใส = ตัด · ไม่ปรับขนาดหรือพิกัดอัตโนมัติ",13);
  if(BuildConfig.LEGACY_IMAGE_AI)btn(bg,"AI ลบพื้นหลัง (Legacy)",this::runAi);
  btn(bg,"ดู Mask พื้นหลังล่าสุด",()->{if(aiMask==null||source==null){status.setText("ยังไม่มี Mask พื้นหลัง");return;}final Bitmap src=source;final byte[] a=aiMask;invalidateResult();job(DiagnosticLog.Event.IMAGE_MASK_PREVIEW,"กำลังแสดง Mask AI",()->applyMask(src,a,"Mask AI"));});
  btn(bg,"ล้าง Mask พื้นหลัง",()->{aiMask=null;invalidateResult();status.setText("ล้าง Mask AI แล้ว");});
  label(bg,"Mask ที่นำเข้าใช้ร่วมกับ Polygon ได้ · ใช้ผล PNG จาก Hub หรือเครื่องมือที่คุณเลือก",13);
  btn(bg,"ไปแยกชิ้นส่วน",()->stageSelector.setSelection(1));
  label(sel,"แยกชิ้นส่วน · Polygon",18);
  Spinner modes=new Spinner(this);modeSelector=modes;modes.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,BuildConfig.LEGACY_IMAGE_AI?new String[]{"Polygon","MobileSAM · จุดเก็บ (+)","MobileSAM · จุดตัด (-)"}:new String[]{"Polygon"}));sel.addView(modes);
  LinearLayout polyTools=column(sel),samTools=column(sel);
  modes.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int i,long id){pointMode=i;polyTools.setVisibility(i==0?View.VISIBLE:View.GONE);samTools.setVisibility(i==0?View.GONE:View.VISIBLE);canvas.invalidate();}});
  btn(sel,"ย้อนจุดล่าสุด",()->{if(pointMode==0){if(points.size()>=2){points.remove(points.size()-1);points.remove(points.size()-1);}}else if(!samLabels.isEmpty()){samLabels.remove(samLabels.size()-1);samPoints.remove(samPoints.size()-1);samPoints.remove(samPoints.size()-1);}invalidateResult();});
  btn(sel,"ล้างจุดของเครื่องมือที่เลือก",()->{if(pointMode==0)points.clear();else{samPoints.clear();samLabels.clear();}invalidateResult();});
  invert=new CheckBox(this);invert.setText("กลับด้าน Polygon");polyTools.addView(invert);invert.setOnCheckedChangeListener((b,v)->{if(!restoring)invalidateResult();});
  featherLabel=label(polyTools,"Feather 0 px",14);feather=new SeekBar(this);feather.setMax(ImageMaskEngine.MAX_FEATHER);polyTools.addView(feather);
  feather.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int v,boolean user){featherLabel.setText("Feather "+v+" px");if(user)invalidateResult();}});
  btn(polyTools,"สร้าง Polygon Mask",this::render);
  label(polyTools,"แตะขอบอย่างน้อย 3 จุด สูงสุด 128 จุด",12);
  btn(samTools,"สร้าง Mask จากจุด MobileSAM",this::runSam);
  label(samTools,"แตะ + เพื่อเก็บ และ - เพื่อตัด · สูงสุด 32 จุด · ไม่จำแนกชื่ออวัยวะเอง",12);
  samTools.setVisibility(View.GONE);
  btn(sel,"ไปเก็บเลเยอร์",()->stageSelector.setSelection(3));
  label(fill,"ภาพทำงาน / ผลเติมเดิม",18);
  if(BuildConfig.LEGACY_IMAGE_AI){
   btn(fill,"เติมพื้นที่ Polygon ด้านใน (Legacy)",()->startInpaint(true));
   btn(fill,"เติมพื้นที่ Mask ผลล่าสุด (Legacy)",()->startInpaint(false));
   label(fill,"MI-GAN สร้างพิกเซลใหม่ ไม่ใช่กู้ภาพที่ซ่อนอยู่จริง",13);
  }else label(fill,"การสร้างรายละเอียดภาพใหม่ต้องทำในเครื่องมือภายนอก · ผลเติมที่บันทึกไว้เดิมยังเปิดได้",13);
  btn(fill,"ใช้ผลเติมเป็นภาพทำงาน",this::adoptInpaint);
  btn(fill,"คืนภาพต้นฉบับ",this::restoreOriginal);

  btn(fill,"กลับไปเลือกชิ้นส่วน",()->stageSelector.setSelection(1));
  label(output,"ชุดเลเยอร์สำหรับ Creator",18);
  kind=new Spinner(this);kind.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,AlignedRigSource.ORDER));output.addView(kind);
  btn(output,"เก็บผลลัพธ์เป็นเลเยอร์ที่เลือก",this::saveLayer);
  btn(output,"ลบเลเยอร์ที่เลือก",this::deleteLayer);
  layerStatus=label(output,"ยังไม่มีเลเยอร์",13);
  btn(output,"ตรวจชุดเลเยอร์",this::prepareZip);
  btn(output,"ส่งออก ZIP ที่ตรวจแล้ว",()->{if(readyZip==null||!readyZip.isFile()){status.setText("ตรวจชุดเลเยอร์ก่อน");return;}createFile(ZIP,"application/zip","SBR-aligned-layers.zip");});
  btn(output,"ส่งออก PNG",()->exportRequest(PNG,inpaintResult?"inpainted.png":"cutout.png"));
  btn(output,"ส่งออก Mask",()->exportRequest(MASK,inpaintResult?"inpaint-hole-mask.png":"mask.png"));
  label(output,"ต้องมี body / face / eyeL / eyeR / mouth · บันทึกโปรเจกต์เพื่อกลับมาทำต่อ · ส่งออก ZIP เมื่อพร้อมทำ Rig",13);
  btn(output,"กลับไปแยกชิ้นส่วน",()->stageSelector.setSelection(1));
  stageSelector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int i,long id){showStage(i);}});showStage(0);
  if(BuildConfig.LEGACY_IMAGE_AI)btn(controls,"คืน RAM ของ MobileSAM",()->{samCache.clear();status.setText("ล้างผลวิเคราะห์ภาพชั่วคราวแล้ว");});
  btn(controls,"กลับ Creator",this::onBackPressed);
  layoutWorkspace(getResources().getConfiguration());setContentView(root);
  worker.execute(()->{try{projectStore.cleanup();}catch(Exception ignored){}});
 }
 private void layoutWorkspace(android.content.res.Configuration c){
  if(workspace==null)return;boolean wide=StudioLayout.rail(c.screenWidthDp,c.screenHeightDp);workspace.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  LinearLayout.LayoutParams canvasSize=wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1.2f);
  if(wide)canvasSize.rightMargin=dp(8);else canvasSize.bottomMargin=dp(8);
  canvasPane.setLayoutParams(canvasSize);toolsScroll.setLayoutParams(wide?new LinearLayout.LayoutParams(dp(StudioLayout.imageInspectorWidth(c.screenWidthDp)),-1):new LinearLayout.LayoutParams(-1,0,1));
 }
 @Override public void onConfigurationChanged(android.content.res.Configuration c){super.onConfigurationChanged(c);if(canvas!=null){canvas.tap=false;canvas.multi=true;canvas.dragging=false;}layoutWorkspace(c);}
 private void updateProjectLabel(){projectStatus.setText(projectId==null?"โปรเจกต์: ยังไม่ได้บันทึก":"โปรเจกต์: "+projectName+" · เวอร์ชันที่เปิด "+projectRevision+" (บันทึกอีกครั้งเพื่อเก็บการเปลี่ยนแปลง)");}
 private static float[] floats(ArrayList<Float> list){float[] a=new float[list.size()];for(int i=0;i<a.length;i++)a[i]=list.get(i);return a;}
 private static void copyPoints(ArrayList<Float> dest,float[] a){dest.clear();for(float f:a)dest.add(f);}
 private void saveProject(){
  if(source==null){status.setText("นำเข้าภาพก่อนบันทึก");return;}
  if(projectId!=null){saveRevision(projectId,projectName);return;}
  EditText name=new EditText(this);name.setSingleLine(true);name.setHint("ชื่อโปรเจกต์");name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
  AlertDialog d=new AlertDialog.Builder(this).setTitle("สร้างโปรเจกต์ในเครื่อง").setView(name).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{String n=name.getText().toString().trim();if(n.isEmpty()){name.setError("ระบุชื่อ");return;}if(!idle())return;d.dismiss();saveRevision(CreatorProjectStore.newId(),n);}));d.show();
 }
 private void saveRevision(String id,String name){
  if(!idle()||source==null)return;ImageProjectArchive.State s=new ImageProjectArchive.State();s.name=name;s.source=source;s.original=originalSource;s.result=result;s.background=aiMask;s.mask=mask;s.polygon=floats(points);s.sam=floats(samPoints);s.labels=floats(samLabels);s.inverted=invert.isChecked();s.feather=feather.getProgress();s.mode=pointMode;s.stage=Math.max(0,stageSelector.getSelectedItemPosition());s.kind=Math.max(0,kind.getSelectedItemPosition());s.inpaint=inpaintResult;s.preview=showResult&&result!=null;
  final File current=work;
  job(DiagnosticLog.Event.PROJECT_SAVE,"กำลังบันทึกโปรเจกต์",()->{
   CreatorProjectStore.Revision rev=projectStore.save(id,f->ImageProjectArchive.save(f,s,current,()->closed||cancelled));
   runOnUiThread(()->{if(!closed){projectId=id;projectName=name;projectRevision=rev.number;updateProjectLabel();}});
   return "บันทึกเวอร์ชัน "+rev.number+" แล้ว · เก็บย้อนหลังสูงสุด 3 เวอร์ชัน";
  });
 }
 private void openProjects(){
  job(DiagnosticLog.Event.PROJECT_OPEN,"กำลังอ่านคลังโปรเจกต์",()->{
   List<CreatorProjectStore.Revision> projects=projectStore.projects();ArrayList<String> labels=new ArrayList<>();
   for(CreatorProjectStore.Revision r:projects){check();String title;try{title=ImageProjectArchive.title(r.file);}catch(Exception ex){title="โปรเจกต์ "+r.id.substring(0,8)+" (เวอร์ชันล่าสุดอ่านไม่ได้)";}labels.add(title+" · v"+r.number);}
   runOnUiThread(()->{if(closed||cancelled)return;if(projects.isEmpty()){status.setText("ยังไม่มีโปรเจกต์");return;}
    new AlertDialog.Builder(this).setTitle("โปรเจกต์ที่บันทึกไว้").setItems(labels.toArray(new String[0]),(d,i)->projectActions(projects.get(i).id,labels.get(i))).setNegativeButton("ปิด",null).show();});
   return projects.isEmpty()?"ยังไม่มีโปรเจกต์":"พบ "+projects.size()+" โปรเจกต์";
  });
 }
 private void projectActions(String id,String name){
  if(!idle())return;new AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"เปิดเวอร์ชันที่บันทึก","ลบโปรเจกต์และประวัติ"},(d,i)->{if(i==0)chooseRevision(id);else new AlertDialog.Builder(this).setTitle("ลบโปรเจกต์ทั้งหมด?").setMessage("ลบทุกเวอร์ชันในเครื่อง · ไม่ลบโมเดลที่ส่งออกแล้ว").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(a,b)->{
   if(idle())job(DiagnosticLog.Event.PROJECT_DELETE,"กำลังลบโปรเจกต์",()->{projectStore.delete(id);runOnUiThread(()->{if(!closed&&id.equals(projectId)){projectId=projectName=null;projectRevision=0;updateProjectLabel();}});return "ลบโปรเจกต์แล้ว";});
  }).show();}).setNegativeButton("ปิด",null).show();
 }
 private void chooseRevision(String id){
  if(!idle())return;
  job(DiagnosticLog.Event.PROJECT_OPEN,"กำลังอ่านประวัติ",()->{
   List<CreatorProjectStore.Revision> revisions=projectStore.revisions(id);String[] labels=new String[revisions.size()];
   for(int i=0;i<labels.length;i++){CreatorProjectStore.Revision r=revisions.get(i);labels[i]="เวอร์ชัน "+r.number+(i==0?" · ล่าสุด":"")+" · "+new java.text.SimpleDateFormat("dd/MM HH:mm",Locale.getDefault()).format(new Date(r.file.lastModified()));}
   runOnUiThread(()->{if(closed||cancelled)return;new AlertDialog.Builder(this).setTitle("เลือกเวอร์ชัน").setItems(labels,(d,i)->confirmRestore(revisions.get(i))).setNegativeButton("ปิด",null).show();});return "เลือกเวอร์ชันที่จะเปิด";
  });
 }
 private void confirmRestore(CreatorProjectStore.Revision rev){
  if(!idle())return;new AlertDialog.Builder(this).setTitle("เปิดเวอร์ชัน "+rev.number+"?").setMessage("งานปัจจุบันที่ยังไม่ได้บันทึกจะถูกแทนที่เมื่อเปิดสำเร็จ · หากเวอร์ชันนี้เสียหายสามารถลองเปิดเวอร์ชันก่อนหน้าได้").setNegativeButton("ยกเลิก",null).setPositiveButton("เปิด",(d,v)->{if(idle())restoreRevision(rev);}).show();
 }
 private static void removeWork(File dir){if(dir==null)return;File[] fs=dir.listFiles();if(fs!=null)for(File f:fs)f.delete();dir.delete();}
 private void restoreRevision(CreatorProjectStore.Revision rev){
  final File previousWork=work;
  job(DiagnosticLog.Event.PROJECT_OPEN,"กำลังตรวจและกู้คืนโปรเจกต์",()->{
   File next=new File(getCacheDir(),"cutout-"+UUID.randomUUID());if(!next.mkdir())throw new IOException("สร้างพื้นที่เปิดโปรเจกต์ไม่ได้");
   ImageProjectArchive.State loaded=null;boolean published=false;
   try{
    loaded=ImageProjectArchive.load(rev.file,next,()->closed||cancelled);check();final ImageProjectArchive.State s=loaded;
    runOnUiThread(()->{
     if(closed||cancelled){s.recycle();removeWork(next);return;}
     Bitmap old=source,backup=originalSource;invalidateResult();source=s.source;originalSource=s.original;aiMask=s.background;samCache.clear();
     work=next;readyZip=null;projectId=rev.id;projectName=s.name;projectRevision=rev.number;restoring=true;
     copyPoints(points,s.polygon);copyPoints(samPoints,s.sam);copyPoints(samLabels,s.labels);pointMode=BuildConfig.LEGACY_IMAGE_AI?s.mode:0;modeSelector.setSelection(pointMode);invert.setChecked(s.inverted);feather.setProgress(s.feather);stageSelector.setSelection(s.stage);kind.setSelection(s.kind);
     result=s.result;mask=s.mask;inpaintResult=s.inpaint;showResult=s.preview;restoring=false;resetZoom();updateProjectLabel();refreshLayers();
     if(old!=null)old.recycle();if(backup!=null&&backup!=old)backup.recycle();
     worker.execute(()->removeWork(previousWork));
    });published=true;return "เปิดเวอร์ชัน "+rev.number+" แล้ว · ตรวจไฟล์และ Mask ผ่าน";
   }finally{if(!published){if(loaded!=null)loaded.recycle();removeWork(next);}}
  });
 }
 private void invalidateResult(){Bitmap previous=result;result=null;mask=null;inpaintResult=false;showResult=false;if(previous!=null)previous.recycle();if(canvas!=null)canvas.invalidate();}
 private void refreshLayers(){StringBuilder s=new StringBuilder();for(String k:AlignedRigSource.ORDER){File f=new File(work,k+".png");if(f.isFile()){if(s.length()>0)s.append(", ");s.append(k);}}layerStatus.setText(s.length()==0?"ยังไม่มีเลเยอร์":"เลเยอร์: "+s);}
 private void pick(){if(source!=null)new AlertDialog.Builder(this).setTitle("เปลี่ยนภาพต้นฉบับ?").setMessage("จะเริ่มโปรเจกต์ใหม่เมื่อโหลดภาพสำเร็จ · บันทึกงานเดิมก่อนหากต้องการกลับมาทำต่อ").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือก",(d,w)->pickFile()).show();else pickFile();}
 private void pickFile(){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),PICK);}
 private void check()throws IOException{ImageMaskEngine.check(()->cancelled||closed||Thread.currentThread().isInterrupted());}
 private interface Work {String run()throws Exception;}
 private void job(DiagnosticLog.Event event,String text,Work workItem){cancelled=false;busy(true,text);
  final DiagnosticLog log=DiagnosticLog.get(this);final long ticket=log.ticket(),started=android.os.SystemClock.elapsedRealtime();final int w=source==null?0:source.getWidth(),h=source==null?0:source.getHeight();
  worker.execute(()->{String done;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;
   try{done=workItem.run();}catch(InterruptedIOException e){outcome=DiagnosticLog.Outcome.CANCELLED;done="ยกเลิกแล้ว";}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;samCache.clear();done="RAM ไม่พอ · ปิดแอปอื่นแล้วลองใหม่";}catch(LinkageError e){outcome=DiagnosticLog.Outcome.NATIVE_ERROR;done="ONNX Runtime ไม่พร้อมใช้งาน";}catch(Exception e){outcome=DiagnosticLog.Outcome.ERROR;String m=e.getMessage();done=m==null?"ทำงานไม่สำเร็จ":"ไม่สำเร็จ: "+m;}
   log.job(ticket,event,outcome,started,event==DiagnosticLog.Event.IMAGE_IMPORT?0:w,event==DiagnosticLog.Event.IMAGE_IMPORT?0:h);
   final String msg=done;runOnUiThread(()->{if(!closed){busy(false,msg);refreshLayers();}});});
 }
 private void load(Uri uri){job(DiagnosticLog.Event.IMAGE_IMPORT,"กำลังอ่านภาพ",()->{
  File tmp=new File(work,"source.tmp");Bitmap loaded=null;boolean delivered=false;
  try{
   try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){if(in==null)throw new IOException("เปิดภาพไม่ได้");byte[] b=new byte[65536];long total=0;int n;while((n=in.read(b))!=-1){check();if(n>INPUT_MAX-total)throw new IOException("ไฟล์ภาพเกิน 24 MiB");out.write(b,0,n);total+=n;}}
   BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getPath(),bounds);
   if(!"image/png".equals(bounds.outMimeType)&&!"image/jpeg".equals(bounds.outMimeType))throw new IOException("รองรับ PNG/JPG เท่านั้น");
   ImageMaskEngine.count(bounds.outWidth,bounds.outHeight);check();
   BitmapFactory.Options opts=new BitmapFactory.Options();opts.inPreferredConfig=Bitmap.Config.ARGB_8888;opts.inScaled=false;
   loaded=BitmapFactory.decodeFile(tmp.getPath(),opts);if(loaded==null)throw new IOException("ถอดรหัสภาพไม่ได้");ImageMaskEngine.count(loaded.getWidth(),loaded.getHeight());check();
   // The previous working set is discarded only after a successful decode.
   for(String k:AlignedRigSource.ORDER)Files.deleteIfExists(new File(work,k+".png").toPath());
   Files.deleteIfExists(new File(work,"aligned.zip").toPath());
   final Bitmap next=loaded;runOnUiThread(()->{if(closed){next.recycle();return;}Bitmap previous=source,backup=originalSource;source=next;originalSource=null;projectId=projectName=null;projectRevision=0;updateProjectLabel();samCache.clear();resetZoom();aiMask=null;readyZip=null;points.clear();samPoints.clear();samLabels.clear();invalidateResult();if(previous!=null)previous.recycle();if(backup!=null&&backup!=previous)backup.recycle();refreshLayers();});delivered=true;
   return "ภาพ "+loaded.getWidth()+" × "+loaded.getHeight()+" · แตะตามขอบชิ้นส่วน (ใช้พิกัดพิกเซลเดิม)";
  }finally{tmp.delete();if(!delivered&&loaded!=null)loaded.recycle();}
 });}
 private void pickMask(boolean alpha){
  if(source==null){status.setText("นำเข้าภาพต้นฉบับก่อน");return;}
  startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png"),alpha?IMPORT_ALPHA_MASK:IMPORT_GRAY_MASK);
 }
 private void importMask(Uri uri,boolean alpha){
  if(source==null)return;
  final Bitmap src=source;
  job(DiagnosticLog.Event.IMAGE_MASK_PREVIEW,"กำลังตรวจ PNG Mask",()->{
   File tmp=new File(work,"mask-import.tmp");Bitmap decoded=null;
   try{
    try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){
     if(in==null)throw new IOException("เปิด Mask ไม่ได้");byte[] b=new byte[65536];long total=0;int n;
     while((n=in.read(b))!=-1){check();if(n>INPUT_MAX-total)throw new IOException("Mask เกิน 24 MiB");out.write(b,0,n);total+=n;}
    }
    BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getPath(),bounds);
    int w=src.getWidth(),h=src.getHeight();ImageMaskEngine.count(bounds.outWidth,bounds.outHeight);
    if(!"image/png".equals(bounds.outMimeType)||bounds.outWidth!=w||bounds.outHeight!=h)throw new IOException("ต้องเป็น PNG ขนาดตรงกับภาพต้นฉบับ");
    BitmapFactory.Options opts=new BitmapFactory.Options();opts.inPreferredConfig=Bitmap.Config.ARGB_8888;opts.inScaled=false;
    decoded=BitmapFactory.decodeFile(tmp.getPath(),opts);if(decoded==null||decoded.getWidth()!=w||decoded.getHeight()!=h)throw new IOException("อ่าน Mask ไม่ได้");
    byte[] a=new byte[ImageMaskEngine.count(w,h)];int[] row=new int[w];boolean visible=false;
    for(int y=0;y<h;y++){check();decoded.getPixels(row,0,w,0,y,w,1);ImageMaskEngine.importMaskRow(row,a,y*w,w,alpha);for(int x=0;x<w;x++)visible|=(a[y*w+x]&255)>0;}
    if(!visible)throw new IOException("Mask ไม่มีพื้นที่เก็บ");check();
    String message=applyMask(src,a,"PNG Mask");
    runOnUiThread(()->{if(!closed&&!cancelled)aiMask=a;});
    return message;
   }finally{tmp.delete();if(decoded!=null)decoded.recycle();}
  });
 }
 private void startInpaint(boolean polygon){
  if(!BuildConfig.LEGACY_IMAGE_AI){status.setText("Local Image AI ปิดใน Build นี้");return;}
  if(source==null){status.setText("นำเข้าภาพก่อน");return;}
  if(polygon&&points.size()<6){status.setText("แตะขอบพื้นที่เติมในโหมด Polygon อย่างน้อย 3 จุด");return;}
  if(!polygon&&(mask==null||inpaintResult)){status.setText("สร้าง Mask ของชิ้นส่วนก่อนเติมภาพ");return;}
  final Bitmap src=source;final byte[] selection=polygon?null:mask;final float[] xy=new float[points.size()];for(int i=0;i<xy.length;i++)xy[i]=points.get(i);
  new AlertDialog.Builder(this).setTitle("เติมภาพในพื้นที่ที่เลือก?").setMessage("MI-GAN จะสร้างสีและรายละเอียดใหม่ในบริเวณที่เลือก (ไม่เกินครึ่งภาพ) พื้นที่นอก Mask คงเดิม · ผลลัพธ์ใหม่ยังไม่แก้ต้นฉบับ").setNegativeButton("ยกเลิก",null).setPositiveButton("เติมภาพ",(d,v)->{
   if(!idle())return;samCache.clear();invalidateResult();
   job(DiagnosticLog.Event.IMAGE_INPAINT,"กำลังเตรียม Inpainting",()->{
    int w=src.getWidth(),h=src.getHeight();byte[] raw=polygon?ImageMaskEngine.polygon(w,h,xy,false,0,()->cancelled||closed):selection;
    byte[] hole=InpaintMath.hole(raw,w,h,()->cancelled||closed);
    Bitmap out=InpaintInference.run(this,src,hole,()->cancelled||closed,s->runOnUiThread(()->{if(!closed&&!cancelled)status.setText(s);}));
    try{check();}catch(Exception e){out.recycle();throw e;}
    runOnUiThread(()->{if(closed){out.recycle();return;}result=out;mask=hole;inpaintResult=true;showResult=true;canvas.invalidate();});
    return "เติมภาพแล้ว · ตรวจผลก่อนใช้เป็นภาพทำงานหรือส่งออก PNG";
   });
  }).show();
 }
 private void resetSourceMasks(){samCache.clear();aiMask=null;points.clear();samPoints.clear();samLabels.clear();invalidateResult();}
 private void adoptInpaint(){
  if(!inpaintResult||result==null){status.setText("ต้องสร้างผล Inpainting ก่อน");return;}
  new AlertDialog.Builder(this).setTitle("ใช้ผลเติมภาพเป็นภาพทำงาน?").setMessage("เปลี่ยนเฉพาะภาพทำงานโดยรักษาต้นฉบับไว้ในหน่วยความจำ · ล้าง Mask และจุดเลือกเดิม · เลเยอร์ที่เก็บไว้ไม่ถูกเปลี่ยนและต้องตรวจความสอดคล้องเอง").setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้ผล",(d,v)->{
   if(!idle()||!inpaintResult||result==null)return;
   Bitmap next=result;result=null;Bitmap previous=source;if(originalSource==null)originalSource=previous;else if(previous!=originalSource)previous.recycle();source=next;resetSourceMasks();status.setText("ใช้ภาพเติมเป็นภาพทำงานแล้ว · เลือกชิ้นส่วนใหม่เพื่อสร้างเลเยอร์");
  }).show();
 }
 private void restoreOriginal(){
  if(originalSource==null){status.setText("ยังใช้ภาพต้นฉบับอยู่");return;}
  new AlertDialog.Builder(this).setTitle("คืนภาพต้นฉบับ?").setMessage("ทิ้งการเติมภาพที่ยังไม่ได้ส่งออก · เลเยอร์ที่เก็บไว้จะไม่เปลี่ยน").setNegativeButton("ยกเลิก",null).setPositiveButton("คืนภาพ",(d,v)->{
   if(!idle()||originalSource==null)return;Bitmap previous=source;source=originalSource;originalSource=null;resetSourceMasks();if(previous!=source)previous.recycle();status.setText("คืนภาพต้นฉบับแล้ว");
  }).show();
 }
 private void runSam(){
  if(!BuildConfig.LEGACY_IMAGE_AI){status.setText("Local Image AI ปิดใน Build นี้");return;}
  if(source==null||samLabels.isEmpty()||!samLabels.contains(1f)){status.setText("นำเข้าภาพและแตะจุดเก็บก่อน");return;}
  final Bitmap src=source;float[] xy=new float[samPoints.size()],tags=new float[samLabels.size()];for(int i=0;i<xy.length;i++)xy[i]=samPoints.get(i);for(int i=0;i<tags.length;i++)tags[i]=samLabels.get(i);
  final byte[] background=aiMask;final long ticket=samCache.ticket();invalidateResult();
  job(DiagnosticLog.Event.IMAGE_SAM,"กำลังเตรียม MobileSAM",()->{
   byte[] a=SamMaskInference.run(this,src,xy,tags,samCache,ticket,()->cancelled||closed,s->runOnUiThread(()->{if(!closed&&!cancelled)status.setText(s);}));
   if(background!=null)AnimeMaskMath.intersect(a,background,()->cancelled||closed);
   return applyMask(src,a,background==null?"MobileSAM":"MobileSAM + ISNet");
  });
 }
 private void runAi(){
  if(!BuildConfig.LEGACY_IMAGE_AI){status.setText("Local Image AI ปิดใน Build นี้");return;}
  if(source==null){status.setText("นำเข้าภาพก่อน");return;}
  final Bitmap src=source;samCache.clear();aiMask=null;invalidateResult();
  job(DiagnosticLog.Event.IMAGE_ISNET,"กำลังเตรียม AI",()->{byte[] a=AnimeMaskInference.run(this,src,()->cancelled||closed,s->runOnUiThread(()->{if(!closed&&!cancelled)status.setText(s);}));
   check();String message=applyMask(src,a,"AI ลบพื้นหลัง");runOnUiThread(()->{if(!closed)aiMask=a;});return message;
  });
 }
 private void render(){if(source==null||points.size()<6){status.setText("เลือกภาพและแตะอย่างน้อย 3 จุด");return;}
  final Bitmap src=source;final byte[] base=aiMask;float[] xy=new float[points.size()];for(int i=0;i<xy.length;i++)xy[i]=points.get(i);boolean inv=invert.isChecked();int blur=feather.getProgress();invalidateResult();
  job(DiagnosticLog.Event.IMAGE_POLYGON,"กำลังสร้าง Mask",()->{byte[] a=ImageMaskEngine.polygon(src.getWidth(),src.getHeight(),xy,inv,blur,()->cancelled||closed);
   if(base!=null)AnimeMaskMath.intersect(a,base,()->cancelled||closed);
   return applyMask(src,a,base==null?"Polygon":"Mask + Polygon");
  });
 }
 private String applyMask(Bitmap src,byte[] a,String mode)throws Exception{
   int w=src.getWidth(),h=src.getHeight();if(a.length!=ImageMaskEngine.count(w,h))throw new IOException("ขนาด Mask ไม่ตรง");
   Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);boolean delivered=false,nonempty=false,transparent=false;
   try{int[] row=new int[w];for(int y=0;y<h;y++){check();src.getPixels(row,0,w,0,y,w,1);ImageMaskEngine.applyRow(row,a,y*w,w);for(int px:row){nonempty|=(px>>>24)>0;transparent|=(px>>>24)<255;}out.setPixels(row,0,w,0,y,w,1);}
    if(!nonempty)throw new IOException("ผลลัพธ์ไม่มีพิกเซลที่มองเห็น");check();final boolean hasAlpha=transparent;
    runOnUiThread(()->{if(closed||cancelled){out.recycle();return;}invalidateResult();result=out;mask=a;showResult=true;canvas.invalidate();});delivered=true;
    return hasAlpha?mode+" · สร้าง PNG โปร่งใสแล้ว":"ผลลัพธ์ทึบทั้งภาพ · ตรวจภาพและ Mask";
   }finally{if(!delivered)out.recycle();}
 }
 private void exportRequest(int req,String filename){if(result==null||mask==null){status.setText("สร้าง Mask ก่อนส่งออก");return;}createFile(req,"image/png",filename);}
 private void createFile(int req,String mime,String filename){startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,filename),req);}
 private void saveLayer(){if(inpaintResult){status.setText("ใช้ผลเติมภาพเป็นภาพทำงาน แล้วแยกชิ้นส่วนก่อนเก็บเลเยอร์");return;}if(result==null){status.setText("สร้าง Mask ก่อนเก็บเลเยอร์");return;}String k=AlignedRigSource.ORDER[kind.getSelectedItemPosition()];File dest=new File(work,k+".png");if(dest.exists())new AlertDialog.Builder(this).setTitle("แทนที่ "+k+" ในชุดชั่วคราว?").setNegativeButton("ยกเลิก",null).setPositiveButton("แทนที่",(d,w)->save(k)).show();else save(k);}
 private void save(String k){final Bitmap current=result;if(current==null)return;readyZip=null;job(DiagnosticLog.Event.LAYER_SAVE,"กำลังเก็บเลเยอร์ "+k,()->{
  File temp=new File(work,"layer.tmp"),dest=new File(work,k+".png");
  try{
   boolean transparent=false;int[] row=new int[current.getWidth()];for(int y=0;y<current.getHeight();y++){check();current.getPixels(row,0,row.length,0,y,row.length,1);for(int px:row)if((px>>>24)<255)transparent=true;}
   if(!transparent)throw new IOException("เลเยอร์ต้องมีส่วนโปร่งใส");
   try(FileOutputStream out=new FileOutputStream(temp)){if(!current.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("เข้ารหัส PNG ไม่ได้");out.getFD().sync();}
   if(temp.length()>PNG_MAX)throw new IOException("PNG เกิน 2 MiB · ใช้ภาพต้นฉบับความละเอียดต่ำลง");
   long total=temp.length();for(String name:AlignedRigSource.ORDER)if(!name.equals(k))total+=new File(work,name+".png").length();if(total>AlignedRigSource.MAX_TOTAL)throw new IOException("ชุดเลเยอร์เกิน 12 MiB");
   check();Files.move(temp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);return "เก็บ "+k+" แล้ว";
  }finally{temp.delete();}
 });}
 private void deleteLayer(){String k=AlignedRigSource.ORDER[kind.getSelectedItemPosition()];if(!new File(work,k+".png").isFile()){status.setText("ยังไม่มี "+k);return;}new AlertDialog.Builder(this).setTitle("ลบ "+k+" จากชุดชั่วคราว?").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(d,v)->job(DiagnosticLog.Event.LAYER_DELETE,"กำลังลบ",()->{Files.deleteIfExists(new File(work,k+".png").toPath());runOnUiThread(()->readyZip=null);return "ลบแล้ว";})).show();}
 private void prepareZip(){readyZip=null;job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังตรวจชุดเลเยอร์ด้วย Creator",()->{
  for(String k:AlignedRigSource.REQUIRED)if(!new File(work,k+".png").isFile())throw new IOException("ขาด "+k);
  File zip=new File(work,"aligned.zip");boolean ready=false;
  try{
   try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(zip))){byte[] b=new byte[65536];for(String k:AlignedRigSource.ORDER){File f=new File(work,k+".png");if(!f.isFile())continue;check();out.putNextEntry(new ZipEntry(k+".png"));try(InputStream in=new FileInputStream(f)){int n;while((n=in.read(b))!=-1){check();out.write(b,0,n);}}out.closeEntry();}}
   ArrayList<org.json.JSONObject> layers=new ArrayList<>();ArrayList<Bitmap> textures=new ArrayList<>();
   try{AlignedRigImport.prepare(new FileInputStream(zip),layers,textures);}finally{for(Bitmap b:textures)b.recycle();}
   check();ready=true;runOnUiThread(()->{if(closed)return;readyZip=zip;});return "ผ่านการตรวจ Creator/MeshPack · กดส่งออก ZIP เพื่อบันทึก";
  }finally{if(!ready)zip.delete();}
 });}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(res!=RESULT_OK||data==null||data.getData()==null||busy)return;Uri uri=data.getData();
  if(req==PICK){load(uri);return;}
  if(req==IMPORT_GRAY_MASK||req==IMPORT_ALPHA_MASK){importMask(uri,req==IMPORT_ALPHA_MASK);return;}
  if(req==ZIP){final File zip=readyZip;readyZip=null;if(zip==null||!zip.isFile())return;job(DiagnosticLog.Event.EXPORT_ZIP,"กำลังส่งออก ZIP",()->{try(InputStream in=new FileInputStream(zip);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("เปิดปลายทางไม่ได้");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){check();out.write(b,0,n);}}finally{zip.delete();}return "ส่งออก ZIP แล้ว · นำเข้าใน Creator > ZIP layers";});return;}
  if((req==PNG||req==MASK)&&result!=null&&mask!=null){final Bitmap bitmap=result;final byte[] alpha=mask;
   job(DiagnosticLog.Event.EXPORT_PNG,"กำลังส่งออก PNG",()->{Bitmap output=bitmap;try{
    if(req==MASK){int w=bitmap.getWidth(),h=bitmap.getHeight();output=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);int[] row=new int[w];for(int y=0;y<h;y++){check();ImageMaskEngine.maskRow(row,alpha,y*w,w);output.setPixels(row,0,w,0,y,w,1);}}
    check();try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null||!output.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("ส่งออก PNG ไม่สำเร็จ");}return "ส่งออก PNG แล้ว";
   }finally{if(output!=bitmap)output.recycle();}});
  }
 }
 @Override protected void onStop(){super.onStop();samCache.clear();if(busy)cancelled=true;}
 @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)samCache.clear();}
 @Override public void onLowMemory(){super.onLowMemory();samCache.clear();}
 @Override public void onBackPressed(){if(busy){cancelled=true;status.setText("กำลังยกเลิกงาน");return;}new AlertDialog.Builder(this).setTitle("ออกจาก Image Editor?").setMessage("การแก้ไขหลังบันทึกล่าสุดจะหาย · โปรเจกต์ที่บันทึกและไฟล์ส่งออกแล้วไม่ถูกลบ").setNegativeButton("อยู่ต่อ",null).setPositiveButton("ออก",(d,w)->super.onBackPressed()).show();}
 @Override protected void onDestroy(){closed=true;cancelled=true;samCache.clear();final File dir=work;final Bitmap a=source,b=result,c=originalSource;source=result=originalSource=null;mask=aiMask=null;worker.execute(()->{if(a!=null)a.recycle();if(b!=null&&b!=a)b.recycle();if(c!=null&&c!=a&&c!=b)c.recycle();if(dir!=null){File[] fs=dir.listFiles();if(fs!=null)for(File f:fs)f.delete();dir.delete();}});worker.shutdown();super.onDestroy();}
 private final class CutView extends View{
  final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);final RectF area=new RectF();float downX,downY,lastX,lastY,lastFocusX,lastFocusY;boolean tap,multi,dragging;
  final ScaleGestureDetector pinch;
  CutView(){super(ImageCutoutActivity.this);setContentDescription("พื้นที่เลือกจุดและซูมภาพ");pinch=new ScaleGestureDetector(ImageCutoutActivity.this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){public boolean onScale(ScaleGestureDetector d){viewport.zoomAt(d.getScaleFactor(),d.getFocusX(),d.getFocusY());updateZoom();invalidate();return true;}});pinch.setQuickScaleEnabled(false);}
  void layoutImage(){if(source!=null){viewport.layout(getWidth(),getHeight(),source.getWidth(),source.getHeight());area.set(viewport.left,viewport.top,viewport.left+viewport.width,viewport.top+viewport.height);}}
  void zoomBy(float factor){if(source==null)return;layoutImage();viewport.zoomAt(factor,getWidth()/2f,getHeight()/2f);updateZoom();invalidate();}
  @Override protected void onDraw(Canvas c){super.onDraw(c);c.drawColor(StudioLayout.RAIL);Bitmap b=showResult&&result!=null?result:source;if(b==null)return;
   layoutImage();float scale=viewport.scale;
   int save=c.save();c.clipRect(area);int step=Math.max(1,dp(12));for(int y=Math.max(0,(int)area.top);y<Math.min(getHeight(),area.bottom);y+=step)for(int x=Math.max(0,(int)area.left);x<Math.min(getWidth(),area.right);x+=step){paint.setColor(((x/step+y/step)&1)==0?0xffffffff:0xffdcd9e3);c.drawRect(x,y,x+step,y+step,paint);}
   paint.setColor(0xffffffff);c.drawBitmap(b,null,area,paint);
   if(!showResult&&pointMode==0&&points.size()>=2){Path path=new Path();path.moveTo(area.left+points.get(0)*scale,area.top+points.get(1)*scale);for(int i=2;i<points.size();i+=2)path.lineTo(area.left+points.get(i)*scale,area.top+points.get(i+1)*scale);if(points.size()>=6)path.close();paint.setColor(0xff8b50e5);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));c.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);for(int i=0;i<points.size();i+=2)c.drawCircle(area.left+points.get(i)*scale,area.top+points.get(i+1)*scale,dp(3),paint);}
   if(!showResult&&pointMode!=0){for(int i=0;i<samLabels.size();i++){float x=area.left+samPoints.get(i*2)*scale,y=area.top+samPoints.get(i*2+1)*scale;paint.setColor(samLabels.get(i)==1f?0xff168b60:0xffd04a52);c.drawCircle(x,y,dp(7),paint);paint.setColor(0xffffffff);paint.setStrokeWidth(dp(2));c.drawLine(x-dp(4),y,x+dp(4),y,paint);if(samLabels.get(i)==1f)c.drawLine(x,y-dp(4),x,y+dp(4),paint);}}
   c.restoreToCount(save);
  }
  @Override public boolean onTouchEvent(MotionEvent ev){
   if(busy||source==null)return false;layoutImage();
   int action=ev.getActionMasked();
   if(action==MotionEvent.ACTION_DOWN){downX=lastX=ev.getX();downY=lastY=ev.getY();tap=viewport.contains(downX,downY);multi=false;dragging=false;if(!tap)return false;getParent().requestDisallowInterceptTouchEvent(true);}
   if(action==MotionEvent.ACTION_POINTER_DOWN){tap=false;multi=true;lastFocusX=pinch.getFocusX();lastFocusY=pinch.getFocusY();}
   pinch.onTouchEvent(ev);
   if(action==MotionEvent.ACTION_POINTER_DOWN){lastFocusX=pinch.getFocusX();lastFocusY=pinch.getFocusY();}
   if(action==MotionEvent.ACTION_MOVE){
    if(ev.getPointerCount()>1){float x=pinch.getFocusX(),y=pinch.getFocusY();if(multi)viewport.pan(x-lastFocusX,y-lastFocusY);lastFocusX=x;lastFocusY=y;tap=false;multi=true;invalidate();}
    else if(!multi){float x=ev.getX(),y=ev.getY();if(Math.hypot(x-downX,y-downY)>dp(8)){tap=false;dragging=true;}if(dragging){viewport.pan(x-lastX,y-lastY);invalidate();}lastX=x;lastY=y;}
   }
   if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
    getParent().requestDisallowInterceptTouchEvent(false);layoutImage();
    if(action==MotionEvent.ACTION_UP&&tap&&!multi&&!showResult&&viewport.contains(ev.getX(),ev.getY())){
     float x=viewport.imageX(ev.getX()),y=viewport.imageY(ev.getY());
     if(pointMode==0&&points.size()<ImageMaskEngine.MAX_POINTS*2){points.add(x);points.add(y);invalidateResult();status.setText("จุด Polygon "+points.size()/2+" / "+ImageMaskEngine.MAX_POINTS);}
     else if(pointMode!=0&&samLabels.size()<SamMaskMath.MAX_POINTS){samPoints.add(x);samPoints.add(y);samLabels.add(pointMode==1?1f:0f);invalidateResult();status.setText("จุด MobileSAM "+samLabels.size()+" / "+SamMaskMath.MAX_POINTS);}
     performClick();
    }tap=false;multi=false;dragging=false;
   }
   return true;
  }
  @Override public boolean performClick(){super.performClick();return true;}
 }
}
