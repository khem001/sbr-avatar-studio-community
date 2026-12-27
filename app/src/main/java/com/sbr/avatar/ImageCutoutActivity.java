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
 private static final int PICK=90,PNG=91,MASK=92,ZIP=93,IMPORT_GRAY_MASK=94,IMPORT_ALPHA_MASK=95,IMPORT_SAM_ENCODER=96,IMPORT_SAM_DECODER=97,IMPORT_ISNET=98,IMPORT_MIGAN=99,IMPORT_LAYER_PLAN=100,EXPORT_LAYER_BATCH=101,IMPORT_REPAIR_PLAN=102,EXPORT_LAYER_REVIEW=103,EXPORT_LAYER_IDENTITY=104,EXPORT_LAYER_REGISTRATION=105,GUIDED_CREATOR=106,IMPORT_DEPTH=107,EXPORT_STRUCTURE=108,IMPORT_DEPTH_MODEL=109,EXPORT_FACE_HINTS=110,IMPORT_SEMANTIC=111,IMPORT_SEMANTIC_MODEL=112;
 private static final long INPUT_MAX=24L*1024*1024,EDITOR_INPUT_MAX=68L*1024*1024,PNG_MAX=2L*1024*1024;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private DiagnosticLog.MemoryTrack editorMemory;
 private volatile boolean closed,cancelled;private boolean busy;
 private File work,readyZip,batchReady;
 private SamLayerBatch.Snapshot batchSnapshot;
 private String batchRegistration,guidedToken,guidedSource,guidedModel;
 private String guidedModelHash,structureReport;
 private String faceHints;
 private Bitmap source,result,originalSource;private byte[] mask,backgroundMask;
 private boolean inpaintResult;
 private final ArrayList<Float> points=new ArrayList<>(),legacyPromptPoints=new ArrayList<>(),legacyPromptLabels=new ArrayList<>();
 private int pointMode;private Spinner pointModeSelector;private final SamEmbeddingCache samCache=new SamEmbeddingCache();private final SemanticLayerPlan.Cache semanticCache=new SemanticLayerPlan.Cache();
 private final ImageViewport viewport=new ImageViewport();
 private LinearLayout[] stages;
 private Spinner stageSelector;private TextView zoomLabel;private Button pixelButton;private boolean pixelInspect;
 private LinearLayout common;
 private CreatorProjectStore projectStore;private String projectId,projectName;private long projectRevision;
 private TextView projectStatus;private boolean restoring;
 private LinearLayout page,controls,workspace,canvasPane;private ScrollView toolsScroll;private WorkspacePanels workspacePanels;private CutView canvas;private TextView status,layerStatus,featherLabel,imageUsage;private Button focusButton;
 private Spinner kind;private CheckBox invert;private SeekBar feather;private Button cancel;private boolean showResult;
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private boolean idle(){if(closed||busy||!AvatarService.editorActive(this)||AvatarService.liveOccupied()||BackgroundVoiceService.busy){status.setText("หยุด Studio หรืองานที่กำลังทำก่อน");return false;}return true;}
 private TextView label(LinearLayout l,String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(StudioLayout.INK);v.setPadding(0,dp(5),0,dp(5));l.addView(v);return v;}
 private Button btn(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->{if(idle())r.run();});l.addView(b);StudioStyle.sectionButton(b,false);return b;}
 private void setEnabledTree(View v,boolean enabled){v.setEnabled(enabled);if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)setEnabledTree(g.getChildAt(i),enabled);}}
 private void busy(boolean b,String s){busy=b;status.setText(s);setEnabledTree(controls,!b);setEnabledTree(common,!b);cancel.setEnabled(b);cancel.setVisibility(b?View.VISIBLE:View.GONE);canvas.invalidate();}
 private LinearLayout column(LinearLayout parent){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);parent.addView(l);return l;}
 private void showStage(int n){if(stages==null)return;for(int i=0;i<stages.length;i++)stages[i].setVisibility(i==n?View.VISIBLE:View.GONE);if(toolsScroll!=null)toolsScroll.scrollTo(0,0);}
 private void updateZoom(){if(zoomLabel!=null){String next=source==null?"—":String.format(Locale.US,"%.0f%%",viewport.scale*100f);if(!next.contentEquals(zoomLabel.getText()))zoomLabel.setText(next);}}
 private void resetZoom(){viewport.reset();pixelInspect=false;if(pixelButton!=null)StudioStyle.button(pixelButton,false);if(canvas!=null){canvas.layoutImage();canvas.invalidate();}updateZoom();}
 @Override public void onCreate(Bundle state){super.onCreate(state);if(SbrApplication.redirectIfRecovery(this))return;if(!AvatarService.enterEditor(this)){finish();return;}
  editorMemory=DiagnosticLog.get(this).trackMemory(DiagnosticLog.MemoryScope.IMAGE_EDITOR);
  if(editorMemory!=null)editorMemory.mark(DiagnosticStore.MemoryPhase.BEFORE);
  projectStore=new CreatorProjectStore(new File(getFilesDir(),"creator-projects-v1"));
  work=new File(getCacheDir(),"cutout-"+UUID.randomUUID());if(!work.mkdir()){finish();return;}
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setBackgroundColor(StudioLayout.BG);
  LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);root.addView(header);
  Button back=new Button(this);back.setText("‹");back.setContentDescription("กลับ");StudioStyle.button(back,false);back.setOnClickListener(v->onBackPressed());header.addView(back,new LinearLayout.LayoutParams(-2,-2));
  TextView title=label(header,"Image Editor",22);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);title.setPadding(dp(10),dp(5),0,dp(5));title.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
  status=label(root,"เลือกภาพต้นฉบับ",14);StudioStyle.status(status);
  workspacePanels=new WorkspacePanels(this,"image");
  LinearLayout workspaceBar=new LinearLayout(this);workspaceBar.setOrientation(LinearLayout.HORIZONTAL);root.addView(workspaceBar);
  Button workspaceButton=new Button(this);workspaceButton.setText("แผงเครื่องมือ");StudioStyle.button(workspaceButton,false);workspaceButton.setOnClickListener(v->{if(idle())workspacePanels.show(false,()->layoutWorkspace(getResources().getConfiguration()));});workspaceBar.addView(workspaceButton,new LinearLayout.LayoutParams(0,-2,1));
  focusButton=new Button(this);focusButton.setText("ขยาย Canvas");StudioStyle.button(focusButton,false);focusButton.setContentDescription("ขยาย Canvas หรือคืนแผง");focusButton.setOnClickListener(v->{if(idle()){workspacePanels.toggleFocus(()->layoutWorkspace(getResources().getConfiguration()));}});workspaceBar.addView(focusButton,new LinearLayout.LayoutParams(-2,-2));
  workspace=new LinearLayout(this);root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
  canvasPane=new LinearLayout(this);canvasPane.setOrientation(LinearLayout.VERTICAL);canvasPane.setPadding(dp(4),dp(4),dp(4),dp(4));canvasPane.setBackground(StudioStyle.shape(this,StudioLayout.RAIL,12,0));workspace.addView(canvasPane);
  canvas=new CutView();canvasPane.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout zoomBar=new LinearLayout(this);zoomBar.setOrientation(LinearLayout.HORIZONTAL);canvasPane.addView(zoomBar,new LinearLayout.LayoutParams(-1,-2));
  Button zoomOut=new Button(this);zoomOut.setText("−");StudioStyle.button(zoomOut,false);zoomBar.addView(zoomOut,new LinearLayout.LayoutParams(0,dp(48),1));zoomOut.setOnClickListener(v->{if(idle())canvas.zoomBy(1/1.5f);});
  zoomLabel=new TextView(this);zoomLabel.setGravity(Gravity.CENTER);zoomLabel.setTextColor(Color.WHITE);zoomLabel.setText("—");zoomLabel.setContentDescription("ขนาดที่แสดงเทียบกับพิกเซลต้นฉบับ");zoomBar.addView(zoomLabel,new LinearLayout.LayoutParams(0,dp(48),1));
  Button zoomIn=new Button(this);zoomIn.setText("+");StudioStyle.button(zoomIn,false);zoomBar.addView(zoomIn,new LinearLayout.LayoutParams(0,dp(48),1));zoomIn.setOnClickListener(v->{if(idle())canvas.zoomBy(1.5f);});
  Button fit=new Button(this);fit.setText("Fit");StudioStyle.button(fit,false);zoomBar.addView(fit,new LinearLayout.LayoutParams(0,dp(48),1));fit.setOnClickListener(v->{if(idle()){pixelInspect=false;StudioStyle.button(pixelButton,false);resetZoom();}});
  pixelButton=new Button(this);pixelButton.setText("1:1");pixelButton.setContentDescription("ตรวจพิกเซลจริง 100% หรือ 200%");StudioStyle.button(pixelButton,false);zoomBar.addView(pixelButton,new LinearLayout.LayoutParams(0,dp(48),1));
  pixelButton.setOnClickListener(v->{if(!idle()||source==null)return;canvas.layoutImage();float next=pixelInspect&&viewport.scale>=.99f&&viewport.scale<1.99f?2f:1f;pixelInspect=true;viewport.pixelScale(next);StudioStyle.button(pixelButton,true);updateZoom();canvas.invalidate();});
  toolsScroll=new ScrollView(this);toolsScroll.setFillViewport(true);workspace.addView(toolsScroll);
  page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(12),dp(8),dp(12),dp(12));StudioStyle.panel(page);toolsScroll.addView(page);
  label(page,"เครื่องมือ",16).setTypeface(Typeface.DEFAULT,Typeface.BOLD);
  imageUsage=label(page,"ยังไม่มีภาพ · แก้ภาพสูงสุด 4096 × 4096",12);
  cancel=new Button(this);cancel.setText("ยกเลิกงาน");StudioStyle.button(cancel,false);cancel.setEnabled(false);cancel.setVisibility(View.GONE);cancel.setOnClickListener(v->{cancelled=true;status.setText("กำลังยกเลิก");});root.addView(cancel);
  common=column(page);
  label(common,"ซูมด้วยสองนิ้ว · 1:1 ตรวจพิกเซลจริง · Fit กลับภาพรวม",12);
  projectStatus=label(common,"โปรเจกต์: ยังไม่ได้บันทึก",14);
  StudioStyle.button(btn(common,"บันทึกโปรเจกต์",this::saveProject),false);
  btn(common,"ไฟล์ / โปรเจกต์",()->new AlertDialog.Builder(this).setTitle("ไฟล์และโปรเจกต์").setItems(new String[]{"นำเข้าภาพใหม่","เปิดโปรเจกต์ / กู้คืนเวอร์ชัน"},(d,n)->{if(!idle())return;if(n==0)pick();else openProjects();}).setNegativeButton("ปิด",null).show());
  btn(common,"สลับต้นฉบับทำงาน / ผลลัพธ์",()->{if(result==null){status.setText("ยังไม่มีผลลัพธ์");return;}showResult=!showResult;canvas.invalidate();});
  StudioStyle.button(btn(common,"One Click · สร้างตัวละคร AI",this::batchWorkflow),true);
  btn(common,"โมเดล AI / คืน RAM",this::samModels);
  controls=column(page);stageSelector=new Spinner(this);
  stageSelector.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"พื้นหลัง / Mask","แยกชิ้นส่วน","เติมภาพ","Layers / ส่งออก"}));controls.addView(stageSelector);
  stages=new LinearLayout[4];for(int i=0;i<4;i++)stages[i]=column(controls);
  LinearLayout bg=stages[0],sel=stages[1],fill=stages[2],output=stages[3];
  label(bg,"นำเข้า Mask ที่ตรงกับขนาดภาพต้นฉบับ",18);
  btn(bg,"แยกพื้นหลัง AI · ISNet",this::runBackground);
  btn(bg,"นำเข้า Mask",()->new AlertDialog.Builder(this).setTitle("ประเภท Mask").setItems(new String[]{"PNG ขาว–ดำ","Alpha จาก PNG"},(d,n)->{if(idle())pickMask(n==1);}).setNegativeButton("ยกเลิก",null).show());
  label(bg,"ขาว = เก็บ · ดำ = ตัด · Alpha โปร่งใส = ตัด · ไม่ปรับขนาดหรือพิกัดอัตโนมัติ",13);
  btn(bg,"ดู Mask พื้นหลังล่าสุด",()->{if(backgroundMask==null||source==null){status.setText("ยังไม่มี Mask พื้นหลัง");return;}final Bitmap src=source;final byte[] a=backgroundMask;invalidateResult();job(DiagnosticLog.Event.IMAGE_MASK_PREVIEW,"กำลังแสดง Mask พื้นหลัง",()->applyMask(src,a,"Mask พื้นหลัง"));});
  btn(bg,"ล้าง Mask พื้นหลัง",()->{backgroundMask=null;invalidateResult();status.setText("ล้าง Mask พื้นหลัง แล้ว");});
  label(sel,"แยกชิ้นส่วน",18);
  pointModeSelector=new Spinner(this);pointModeSelector.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Polygon","MobileSAM + เก็บ","MobileSAM − ตัด"}));sel.addView(pointModeSelector);
  LinearLayout polyTools=column(sel),samTools=column(sel);
  samTools.setVisibility(View.GONE);
  pointModeSelector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int i,long id){pointMode=i;polyTools.setVisibility(i==0?View.VISIBLE:View.GONE);samTools.setVisibility(i==0?View.GONE:View.VISIBLE);canvas.invalidate();}});
  btn(polyTools,"ย้อนจุดล่าสุด",()->{if(points.size()>=2){points.remove(points.size()-1);points.remove(points.size()-1);}invalidateResult();});
  btn(polyTools,"ล้างจุด Polygon",()->{points.clear();invalidateResult();});
  label(samTools,"เลือกจุด + / − บนภาพ · ไม่จำแนกชื่อชิ้นส่วนหรือสร้างภาพส่วนที่ถูกบัง",12);
  btn(samTools,"ย้อนจุด AI ล่าสุด",()->{int n=legacyPromptLabels.size();if(n>0){legacyPromptLabels.remove(n-1);legacyPromptPoints.remove(2*n-1);legacyPromptPoints.remove(2*n-2);invalidateResult();}});
  btn(samTools,"ล้างจุด AI",()->{legacyPromptPoints.clear();legacyPromptLabels.clear();invalidateResult();});
  btn(samTools,"สร้าง Mask ด้วย MobileSAM",this::runSam);
  invert=new CheckBox(this);invert.setText("กลับด้าน Polygon");polyTools.addView(invert);invert.setOnCheckedChangeListener((b,v)->{if(!restoring)invalidateResult();});
  featherLabel=label(polyTools,"Feather 0 px",14);feather=new SeekBar(this);feather.setMax(ImageMaskEngine.MAX_FEATHER);polyTools.addView(feather);
  feather.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int v,boolean user){featherLabel.setText("Feather "+v+" px");if(user)invalidateResult();}});
  btn(polyTools,"สร้าง Polygon Mask",this::render);
  label(polyTools,"แตะขอบอย่างน้อย 3 จุด สูงสุด 512 จุด",12);
  label(fill,"ภาพทำงาน / เติมส่วนที่เลือก",18);
  label(fill,"สร้าง Mask ของพื้นที่ที่จะเติมก่อน · AI สร้างพิกเซลใหม่ ไม่ใช่การกู้ภาพต้นฉบับ · ทดลองส่วนตัวเท่านั้น",13);
  btn(fill,"เติมพื้นที่ที่เลือก · MI-GAN",this::runInpaint);
  btn(fill,"ใช้ผลเติมเป็นภาพทำงาน",this::adoptInpaint);
  btn(fill,"คืนภาพต้นฉบับ",this::restoreOriginal);

  label(output,"เลเยอร์ที่ทำมือ",18);
  label(output,"ชุดทำมือแบบเดิม ≤ 2048 · งาน 4K ใช้ One Click แบบผูกภาพ หรือส่งออก PNG ต้นฉบับ",12);
  kind=new Spinner(this);kind.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,AlignedRigSource.ORDER));output.addView(kind);
  btn(output,"เก็บผลลัพธ์เป็นเลเยอร์ที่เลือก",this::saveLayer);
  btn(output,"ลบเลเยอร์ที่เลือก",this::deleteLayer);
  layerStatus=label(output,"ยังไม่มีเลเยอร์",13);
  btn(output,"ตรวจชุดเลเยอร์",this::prepareZip);
  StudioStyle.button(btn(output,"สร้างโมเดล SBR จากชุดเลเยอร์",this::openIkiEditor),true);
  btn(output,"ส่งออกไฟล์",()->new AlertDialog.Builder(this).setTitle("รูปแบบไฟล์").setItems(new String[]{"ZIP ชุดเลเยอร์ที่ตรวจแล้ว","PNG ผลลัพธ์","PNG Mask"},(d,n)->{if(!idle())return;if(n==0){if(readyZip==null||!readyZip.isFile()){status.setText("ตรวจชุดเลเยอร์ก่อน");return;}createFile(ZIP,"application/zip","SBR-aligned-layers.zip");}else if(n==1)exportRequest(PNG,inpaintResult?"inpainted.png":"cutout.png");else exportRequest(MASK,inpaintResult?"inpaint-hole-mask.png":"mask.png");}).setNegativeButton("ปิด",null).show());
  label(output,"ต้องมี body / face / eyeL / eyeR / mouth · บันทึกโปรเจกต์เพื่อกลับมาทำต่อ · ส่งออก ZIP เมื่อพร้อมทำ Rig",13);
  stageSelector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int i,long id){showStage(i);}});showStage(0);
  layoutWorkspace(getResources().getConfiguration());StudioStyle.content(this,root,false);
  worker.execute(()->{try{projectStore.cleanup();}catch(Exception ignored){}});
  String requested=getIntent().getStringExtra("project_id");if(requested!=null){if(ProjectSelection.valid(requested))chooseRevision(requested);else status.setText("รหัสโปรเจกต์ไม่ถูกต้อง");}
 }
 private void layoutWorkspace(android.content.res.Configuration c){
  if(workspace!=null)EditorLayoutViews.image(c,workspace,canvasPane,toolsScroll,workspacePanels);
  if(focusButton!=null)focusButton.setText(workspacePanels.focused()?"คืนแผง":"ขยาย Canvas");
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
  if(!idle()||source==null)return;ImageProjectArchive.State s=new ImageProjectArchive.State();s.name=name;s.source=source;s.original=originalSource;s.result=result;s.background=backgroundMask;s.mask=mask;s.polygon=floats(points);s.sam=floats(legacyPromptPoints);s.labels=floats(legacyPromptLabels);s.inverted=invert.isChecked();s.feather=feather.getProgress();s.mode=pointMode;s.stage=Math.max(0,stageSelector.getSelectedItemPosition());s.kind=Math.max(0,kind.getSelectedItemPosition());s.inpaint=inpaintResult;s.preview=showResult&&result!=null;
  final File current=work;
  job(DiagnosticLog.Event.PROJECT_SAVE,"กำลังบันทึกโปรเจกต์",()->{
   CreatorProjectStore.Revision rev=projectStore.save(id,f->ImageProjectArchive.save(f,s,current,()->closed||cancelled));
   runOnUiThread(()->{if(!closed){projectId=id;projectName=name;projectRevision=rev.number;updateProjectLabel();}});
   return "บันทึกเวอร์ชัน "+rev.number+" แล้ว";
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
  if(!idle())return;new AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"เปิดเวอร์ชันที่บันทึก","ลบเวอร์ชันเก่า","ลบโปรเจกต์และประวัติ"},(d,i)->{if(i==0)chooseRevision(id);else if(i==1)chooseHistoricalDelete(id);else new AlertDialog.Builder(this).setTitle("ลบโปรเจกต์ทั้งหมด?").setMessage("ลบทุกเวอร์ชันในเครื่อง · ไม่ลบโมเดลที่ส่งออกแล้ว").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(a,b)->{
   if(idle())job(DiagnosticLog.Event.PROJECT_DELETE,"กำลังลบโปรเจกต์",()->{projectStore.delete(id);runOnUiThread(()->{if(!closed&&id.equals(projectId)){projectId=projectName=null;projectRevision=0;updateProjectLabel();}});return "ลบโปรเจกต์แล้ว";});
  }).show();}).setNegativeButton("ปิด",null).show();
 }
 private void chooseHistoricalDelete(String id){
  if(!idle())return;
  job(DiagnosticLog.Event.PROJECT_OPEN,"กำลังอ่านประวัติ",()->{
   List<CreatorProjectStore.Revision> rows=projectStore.revisions(id);
   if(rows.size()<2)return "ไม่มีเวอร์ชันเก่าที่ลบได้";
   long latest=rows.get(0).number;ArrayList<CreatorProjectStore.Revision> candidates=new ArrayList<>();
   ArrayList<String> labels=new ArrayList<>();
   for(int i=1;i<rows.size();i++){check();CreatorProjectStore.Revision row=rows.get(i);candidates.add(row);
    labels.add("เวอร์ชัน "+row.number+" · "+String.format(Locale.ROOT,"%.2f MiB",row.file.length()/1048576.0));}
   runOnUiThread(()->{if(closed||cancelled)return;
    new AlertDialog.Builder(this).setTitle("เลือกเวอร์ชันเก่าที่จะลบ").setItems(labels.toArray(new String[0]),(d,i)->{
     CreatorProjectStore.Revision row=candidates.get(i);
     if(!idle())return;if(id.equals(projectId)&&row.number==projectRevision){status.setText("ปิดหรือเปลี่ยนเวอร์ชันที่กำลังเปิดก่อน");return;}
     new AlertDialog.Builder(this).setTitle("ลบเวอร์ชัน "+row.number+"?").setMessage("ลบเฉพาะเวอร์ชันนี้ · คงเวอร์ชันล่าสุดและโมเดลที่ส่งออกไว้").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(a,b)->{
      if(!idle()||id.equals(projectId)&&row.number==projectRevision)return;
      job(DiagnosticLog.Event.PROJECT_DELETE,"กำลังลบเวอร์ชัน",()->{check();projectStore.deleteHistorical(id,latest,row.number);return "ลบเวอร์ชัน "+row.number+" แล้ว";});
     }).show();
    }).setNegativeButton("ปิด",null).show();
   });return "เลือกเวอร์ชันเก่าที่จะลบ";
  });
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
    loaded=ImageProjectArchive.load(rev.file,next,()->closed||cancelled,(w,h)->editorMemory(w,h,true));check();final ImageProjectArchive.State s=loaded;
    runOnUiThread(()->{
     if(closed||cancelled){s.recycle();removeWork(next);return;}
     Bitmap old=source,backup=originalSource;invalidateResult();source=s.source;originalSource=s.original;backgroundMask=s.background;
     work=next;faceHints=null;readyZip=null;batchReady=null;batchSnapshot=null;batchRegistration=null;structureReport=null;guidedToken=guidedSource=guidedModel=guidedModelHash=null;projectId=rev.id;projectName=s.name;projectRevision=rev.number;restoring=true;
     copyPoints(points,s.polygon);copyPoints(legacyPromptPoints,s.sam);copyPoints(legacyPromptLabels,s.labels);samCache.clear();semanticCache.clear();pointMode=Math.max(0,Math.min(2,s.mode));pointModeSelector.setSelection(pointMode);invert.setChecked(s.inverted);feather.setProgress(s.feather);stageSelector.setSelection(s.stage);kind.setSelection(s.kind);
     result=s.result;mask=s.mask;inpaintResult=s.inpaint;showResult=s.preview;restoring=false;resetZoom();updateProjectLabel();refreshLayers();
     if(old!=null)old.recycle();if(backup!=null&&backup!=old)backup.recycle();
     worker.execute(()->removeWork(previousWork));
    });published=true;return "เปิดเวอร์ชัน "+rev.number+" แล้ว · ตรวจไฟล์และ Mask ผ่าน";
   }finally{if(!published){if(loaded!=null)loaded.recycle();removeWork(next);}}
  });
 }
 private void invalidateResult(){Bitmap previous=result;result=null;mask=null;inpaintResult=false;showResult=false;if(previous!=null)previous.recycle();updateImageUsage();if(canvas!=null)canvas.invalidate();}
 private void updateImageUsage(){
  if(imageUsage==null)return;
  if(source==null||source.isRecycled()){imageUsage.setText("ยังไม่มีภาพ · แก้ภาพสูงสุด 4096 × 4096");return;}
  long bytes=0;java.util.Set<Bitmap> seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Bitmap,Boolean>());
  for(Bitmap b:new Bitmap[]{source,originalSource,result})if(b!=null&&!b.isRecycled()&&seen.add(b))bytes+=b.getAllocationByteCount();
  if(mask!=null)bytes+=mask.length;if(backgroundMask!=null&&backgroundMask!=mask)bytes+=backgroundMask.length;
  imageUsage.setText("ภาพ "+source.getWidth()+" × "+source.getHeight()+" · Bitmap/Mask ที่ถืออยู่ "+CreatorTextureUsage.mib(bytes)+" MiB\nไม่รวม RAM ทั้งแอปหรือ GPU"+(manualHigh()?"\n4K · Polygon / MobileSAM / PNG · One Click · AnimeSeg / แผน JSON ที่ผูกภาพ":""));
 }
 private void refreshLayers(){updateImageUsage();StringBuilder s=new StringBuilder();for(String k:AlignedRigSource.ORDER){File f=new File(work,k+".png");if(f.isFile()){if(s.length()>0)s.append(", ");s.append(k);}}layerStatus.setText(s.length()==0?"ยังไม่มีเลเยอร์":"เลเยอร์: "+s);}
 private void pick(){if(source!=null)new AlertDialog.Builder(this).setTitle("เปลี่ยนภาพต้นฉบับ?").setMessage("จะเริ่มโปรเจกต์ใหม่เมื่อโหลดภาพสำเร็จ · บันทึกงานเดิมก่อนหากต้องการกลับมาทำต่อ").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือก",(d,w)->pickFile()).show();else pickFile();}
 private void pickFile(){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),PICK);}
 private boolean manualHigh(){return source!=null&&ImageMaskEngine.highResolution(source.getWidth(),source.getHeight());}
 private boolean aiSizeReady(){
  if(!manualHigh())return true;
  status.setText("เครื่องมือนี้ใช้ชุดเดิม ≤ 2048 · หากต้องการคง 4K ให้ใช้ One Click แบบผูกภาพ / PNG หรือ PSD ใน Creator");return false;
 }
 private void editorMemory(int w,int h,boolean restore)throws IOException{
  int pixels=ImageMaskEngine.editorCount(w,h);
  if(!ImageMaskEngine.highResolution(w,h))return;
  ActivityManager am=getSystemService(ActivityManager.class);if(am==null)throw new IOException("ตรวจ RAM ไม่ได้");
  ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();am.getMemoryInfo(info);
  if(!CreatorMemoryBudget.permitEditor(info.availMem,info.threshold,info.lowMemory,pixels,restore))
   throw new IOException("RAM สำหรับภาพ 4K: ต้องการสำรอง "+CreatorMemoryBudget.editorReserve(pixels,restore)/1048576+" MiB เหนือเกณฑ์ Android");
 }
 private void check()throws IOException{ImageMaskEngine.check(()->cancelled||closed||Thread.currentThread().isInterrupted());}
 private interface Work {String run()throws Exception;}
 private void job(DiagnosticLog.Event event,String text,Work workItem){if(!idle())return;cancelled=false;busy(true,text);
  final DiagnosticLog log=DiagnosticLog.get(this);final long ticket=log.ticket(),started=android.os.SystemClock.elapsedRealtime();final int w=source==null?0:source.getWidth(),h=source==null?0:source.getHeight();
  log.job(ticket,event,DiagnosticLog.Outcome.START,started,event==DiagnosticLog.Event.IMAGE_IMPORT?0:w,event==DiagnosticLog.Event.IMAGE_IMPORT?0:h);
  worker.execute(()->{String done;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;
   try{done=workItem.run();}catch(InterruptedIOException e){outcome=DiagnosticLog.Outcome.CANCELLED;done="ยกเลิกแล้ว";}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;done="RAM ไม่พอ · ปิดแอปอื่นแล้วลองใหม่";}catch(LinkageError e){outcome=DiagnosticLog.Outcome.NATIVE_ERROR;done="ระบบประมวลผลภาพไม่พร้อมใช้งาน";}catch(Exception e){outcome=DiagnosticLog.Outcome.ERROR;String m=e.getMessage();done=m==null?"ทำงานไม่สำเร็จ":"ไม่สำเร็จ: "+m;}
   if(outcome==DiagnosticLog.Outcome.OK&&editorMemory!=null)editorMemory.mark(DiagnosticStore.MemoryPhase.READY);
   log.job(ticket,event,outcome,started,event==DiagnosticLog.Event.IMAGE_IMPORT?0:w,event==DiagnosticLog.Event.IMAGE_IMPORT?0:h);
   final String msg=done;runOnUiThread(()->{if(!closed){busy(false,msg);refreshLayers();}});});
 }
 private void load(Uri uri){job(DiagnosticLog.Event.IMAGE_IMPORT,"กำลังอ่านภาพ",()->{
  File tmp=new File(work,"source.tmp");Bitmap loaded=null;boolean delivered=false;
  try{
   try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){if(in==null)throw new IOException("เปิดภาพไม่ได้");byte[] b=new byte[65536];long total=0;int n;while((n=in.read(b))!=-1){check();if(n>EDITOR_INPUT_MAX-total)throw new IOException("ไฟล์ภาพเกิน 68 MiB");out.write(b,0,n);total+=n;}}
   BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getPath(),bounds);
   if(!"image/png".equals(bounds.outMimeType)&&!"image/jpeg".equals(bounds.outMimeType))throw new IOException("รองรับ PNG/JPG เท่านั้น");
   editorMemory(bounds.outWidth,bounds.outHeight,false);check();
   BitmapFactory.Options opts=new BitmapFactory.Options();opts.inPreferredConfig=Bitmap.Config.ARGB_8888;opts.inScaled=false;
   loaded=BitmapFactory.decodeFile(tmp.getPath(),opts);if(loaded==null)throw new IOException("ถอดรหัสภาพไม่ได้");ImageMaskEngine.editorCount(loaded.getWidth(),loaded.getHeight());check();
   // The previous working set is discarded only after a successful decode.
   for(String k:AlignedRigSource.ORDER)Files.deleteIfExists(new File(work,k+".png").toPath());
   Files.deleteIfExists(new File(work,"aligned.zip").toPath());
   final Bitmap next=loaded;runOnUiThread(()->{if(closed){next.recycle();return;}Bitmap previous=source,backup=originalSource;source=next;faceHints=null;samCache.clear();semanticCache.clear();originalSource=null;projectId=projectName=null;projectRevision=0;updateProjectLabel();resetZoom();backgroundMask=null;readyZip=null;clearBatch();points.clear();legacyPromptPoints.clear();legacyPromptLabels.clear();invalidateResult();if(previous!=null)previous.recycle();if(backup!=null&&backup!=previous)backup.recycle();refreshLayers();});delivered=true;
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
     while((n=in.read(b))!=-1){check();if(n>EDITOR_INPUT_MAX-total)throw new IOException("Mask เกิน 68 MiB");out.write(b,0,n);total+=n;}
    }
    BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getPath(),bounds);
    int w=src.getWidth(),h=src.getHeight();ImageMaskEngine.editorCount(bounds.outWidth,bounds.outHeight);editorMemory(w,h,false);
    if(!"image/png".equals(bounds.outMimeType)||bounds.outWidth!=w||bounds.outHeight!=h)throw new IOException("ต้องเป็น PNG ขนาดตรงกับภาพต้นฉบับ");
    BitmapFactory.Options opts=new BitmapFactory.Options();opts.inPreferredConfig=Bitmap.Config.ARGB_8888;opts.inScaled=false;
    decoded=BitmapFactory.decodeFile(tmp.getPath(),opts);if(decoded==null||decoded.getWidth()!=w||decoded.getHeight()!=h)throw new IOException("อ่าน Mask ไม่ได้");
    byte[] a=new byte[ImageMaskEngine.editorCount(w,h)];int[] row=new int[w];boolean visible=false;
    for(int y=0;y<h;y++){check();decoded.getPixels(row,0,w,0,y,w,1);ImageMaskEngine.importMaskRow(row,a,y*w,w,alpha);for(int x=0;x<w;x++)visible|=(a[y*w+x]&255)>0;}
    if(!visible)throw new IOException("Mask ไม่มีพื้นที่เก็บ");check();
    String message=applyMask(src,a,"PNG Mask");
    runOnUiThread(()->{if(!closed&&!cancelled)backgroundMask=a;});
    return message;
   }finally{tmp.delete();if(decoded!=null)decoded.recycle();}
  });
 }
 private void resetSourceMasks(){faceHints=null;clearBatch();samCache.clear();semanticCache.clear();backgroundMask=null;points.clear();legacyPromptPoints.clear();legacyPromptLabels.clear();invalidateResult();}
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
 private void samModels(){
  PinnedSamModels models=new PinnedSamModels(new File(getFilesDir(),"pinned-sam-v1"));
  PinnedSamModels.Kind[] types=PinnedSamModels.Kind.values();
  String[] labels={"MobileSAM Encoder","MobileSAM Decoder","ISNet พื้นหลัง","MI-GAN เติมภาพ (ทดลองส่วนตัว)","Depth Anything V2 Small (ทดลอง)","AnimeSeg ONNX 12 คลาส (ทดลองส่วนตัว)"};
  String[] items=new String[types.length+1];
  for(int i=0;i<types.length;i++)items[i]=labels[i]+(models.file(types[i]).isFile()?" · พบไฟล์":" · ยังไม่มี");
  items[types.length]="ตั้งค่า AnimeSeg · "+new SemanticInference.Settings(this).label();
  new AlertDialog.Builder(this).setTitle("โมเดล AI ในเครื่อง").setItems(items,(d,i)->{
   if(!idle())return;
   if(i==types.length){semanticSettings();return;}
   PinnedSamModels.Kind k=types[i];
   new AlertDialog.Builder(this).setTitle(labels[i]).setMessage(k.name+"\nต้องตรง SHA-256 · ไม่มีส่งภาพหรือดาวน์โหลดอัตโนมัติ · ตรวจสิทธิ์ไฟล์ก่อนใช้")
    .setPositiveButton("นำเข้า ONNX",(dd,j)->{
     if(!idle())return;
     int req=new int[]{IMPORT_SAM_ENCODER,IMPORT_SAM_DECODER,IMPORT_ISNET,IMPORT_MIGAN,IMPORT_DEPTH_MODEL,IMPORT_SEMANTIC_MODEL}[i];startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),req);
    }).setNeutralButton("แหล่งโมเดล",(dd,j)->{if(!idle())return;try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(k.url)));}catch(ActivityNotFoundException e){status.setText("เปิดเบราว์เซอร์ไม่ได้");}})
    .setNegativeButton("ปิด",null).show();
  }).setNeutralButton("คืน RAM",(d,j)->{if(idle()){samCache.clear();semanticCache.clear();status.setText("ล้างผลวิเคราะห์ภาพแล้ว");}}).setNegativeButton("ปิด",null).show();
 }
 private void semanticSettings(){
  if(!idle())return;
  android.content.SharedPreferences prefs=getSharedPreferences("avatar",MODE_PRIVATE);
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);int padding=StudioStyle.dp(this,18);form.setPadding(padding,padding,padding,padding);
  label(form,"CPU Threads · ใช้เมื่อเริ่มงานใหม่",15);
  int[] choices={1,2,4,6,8};int processors=Math.max(1,Runtime.getRuntime().availableProcessors());
  int selected=prefs.getInt(CreatorMemoryBudget.SEMANTIC_THREADS,2),index=1;
  String[] titles=new String[choices.length];for(int n=0;n<choices.length;n++){titles[n]=choices[n]+" threads"+(choices[n]>processors?" · ใช้ได้ "+processors:"");if(choices[n]==selected)index=n;}
  Spinner threads=new Spinner(this);threads.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,titles));threads.setSelection(index);form.addView(threads);
  CheckBox trial=new CheckBox(this);trial.setText("ทดลองใช้ RAM สำรอง 3 GiB แทน 4 GiB");trial.setChecked(prefs.getBoolean(CreatorMemoryBudget.SEMANTIC_TRIAL_RAM,false));form.addView(trial);
  label(form,"RAM สำรองเหนือเกณฑ์ Android · ไม่ใช่ RAM ที่โมเดลใช้จริง · โหมดทดลองอาจถูกระบบปิดเมื่อ RAM ไม่พอ",13);
  CheckBox fresh=new CheckBox(this);fresh.setText("ล้าง Semantic Cache เพื่อทดสอบรันใหม่");form.addView(fresh);
  label(form,"คงโมเดล FP32 768 และ 12 คลาสเดิม · เปรียบเทียบเวลาจากผลและ Diagnostics",13);
  new AlertDialog.Builder(this).setTitle("AnimeSeg · การประมวลผล").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้ค่า",(d,n)->{
   if(!idle())return;
   prefs.edit().putInt(CreatorMemoryBudget.SEMANTIC_THREADS,choices[threads.getSelectedItemPosition()]).putBoolean(CreatorMemoryBudget.SEMANTIC_TRIAL_RAM,trial.isChecked()).apply();
   if(fresh.isChecked())semanticCache.clear();
   status.setText(new SemanticInference.Settings(this).label()+(fresh.isChecked()?" · ล้าง Cache แล้ว":" · ใช้ Cache เดิมได้"));
  }).show();
 }
 private void importPinned(Uri uri,PinnedSamModels.Kind k){
  job(DiagnosticLog.Event.AI_MODEL_IMPORT,"กำลังตรวจโมเดล",()->{
   try(InputStream in=getContentResolver().openInputStream(uri)){new PinnedSamModels(new File(getFilesDir(),"pinned-sam-v1")).install(k,in,()->closed||cancelled);}
   samCache.clear();semanticCache.clear();return "บันทึกโมเดลที่ตรง SHA-256 แล้ว";
  });
 }
 private void aiProgress(String msg){runOnUiThread(()->{if(!closed&&!cancelled)status.setText(msg);});}
 private void runBackground(){if(!aiSizeReady())return;
  if(source==null){status.setText("นำเข้าภาพก่อน");return;}
  final Bitmap src=source;
  job(DiagnosticLog.Event.IMAGE_ISNET,"ISNet",()->{
   samCache.clear();
   byte[] alpha=AnimeMaskInference.run(this,src,()->closed||cancelled,this::aiProgress);
   String msg=applyMask(src,alpha,"ISNet · Soft Alpha");
   runOnUiThread(()->{if(!closed&&!cancelled&&source==src)backgroundMask=alpha;});
   return msg;
  });
 }
 private void runInpaint(){if(!aiSizeReady())return;
  if(source==null||mask==null||result==null||inpaintResult){status.setText("สร้าง Mask ของพื้นที่ที่จะเติมก่อน");return;}
  new AlertDialog.Builder(this).setTitle("เติมภาพในพื้นที่ Mask?").setMessage("สร้างภาพใหม่เฉพาะพื้นที่ Mask ตั้งแต่ 128 ขึ้นไป ไม่เกิน 50% ของภาพ · พื้นที่นอก Mask คงเดิม · ทดลองส่วนตัว ไม่รับประกันรายละเอียดเดิม")
   .setNegativeButton("ยกเลิก",null).setPositiveButton("เติมภาพ",(d,v)->{
    if(!idle()||source==null||mask==null||inpaintResult)return;
    final Bitmap src=source;final byte[] selected=mask;
    job(DiagnosticLog.Event.IMAGE_INPAINT,"MI-GAN",()->{
     byte[] hole=InpaintMath.hole(selected,src.getWidth(),src.getHeight(),()->closed||cancelled);
     samCache.clear();
     Bitmap out=InpaintInference.run(this,src,hole,()->closed||cancelled,this::aiProgress);
     runOnUiThread(()->{if(closed||cancelled||source!=src){out.recycle();return;}invalidateResult();result=out;mask=hole;inpaintResult=true;showResult=true;updateImageUsage();canvas.invalidate();});
     return "เติมภาพแล้ว · ตรวจผลก่อนใช้เป็นภาพทำงาน";
    });
   }).show();
 }
 private void clearBatch(){if(batchSnapshot!=null)batchSnapshot.discard();batchSnapshot=null;batchReady=null;batchRegistration=null;structureReport=null;guidedToken=guidedSource=guidedModel=guidedModelHash=null;}
 private void batchWorkflow(){
  boolean high=manualHigh();
  String phase=guidedModel!=null?"บันทึกโมเดลแล้ว · "+guidedModel:batchSnapshot!=null?(batchRegistration!=null?"ชุด Layer ยืนยันแล้ว · พร้อมเปิด Creator":"แยก Layer แล้ว · ต้องตรวจภาพ"):source!=null?"เลือกวิธีสร้างแผน":"ยังไม่ได้เปิดภาพ";
  ArrayList<String> names=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
  if(batchSnapshot!=null){
   names.add("ตรวจภาพ Layer และสร้าง Rig");actions.add(this::reviewBatchImages);
   names.add("รายงานคุณภาพ / แก้เฉพาะ Layer");actions.add(this::batchReview);
  }
  if(source!=null){
   names.add("AI สร้างแผน Layer จากใบหน้าและร่างกาย");actions.add(this::guidedPlanTools);
   names.add("AI ตรวจจุดใบหน้าจากภาพ");actions.add(this::faceHintTools);
   if(high){names.add("สำเนา 2048 · สำหรับเครื่องมือเดิมเท่านั้น");actions.add(this::aiCopy);}
   names.add(high?"AnimeSeg ในเครื่อง · แผนจากต้นฉบับ 4K (ทดลอง)":"AnimeSeg ในเครื่อง · ทดลองสร้างแผน");actions.add(this::localSemantic);
   names.add("นำเข้า Semantic Map · ใบหน้า/ผม/เสื้อผ้า");actions.add(()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png"),IMPORT_SEMANTIC));
   names.add(high?"นำเข้าแผน JSON /2 ผูกภาพต้นฉบับ":"นำเข้าแผนแยก Layer (JSON)");actions.add(()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),IMPORT_LAYER_PLAN));
  }else{names.add("เปิดภาพ");actions.add(this::pick);}
  names.add("งานที่บันทึกไว้ / ทำต่อ");actions.add(this::batchRecovery);
  if(batchSnapshot!=null){
   names.add("ทดลองแยกดวงตา · สีพื้นเรียบ");actions.add(this::splitFlatEyeTools);
   names.add("ทดลองเติมส่วน Layer ที่ถูกบัง");actions.add(this::hiddenLayerTools);
   names.add("วิเคราะห์โครงสร้าง 2.5D / Depth");actions.add(this::structureTools);
   names.add("ส่งออกชุด Layer (.sbrlayers)");actions.add(()->createFile(EXPORT_LAYER_BATCH,"application/json","SBR-AI-layers.sbrlayers"));
  }
  names.add("ข้อมูลแผนและหลักฐานสำหรับ GPT");actions.add(this::batchAgentTools);
  new AlertDialog.Builder(this).setTitle("One Click · "+phase).setItems(names.toArray(new String[0]),(d,i)->{if(idle())actions.get(i).run();}).setNegativeButton("ปิด",null).show();
 }
 private void aiCopy(){
  if(!idle()||!manualHigh())return;
  final Bitmap src=source;
  new AlertDialog.Builder(this).setTitle("สร้างโปรเจกต์สำเนาสำหรับ AI?").setMessage("คงไฟล์ต้นฉบับและโปรเจกต์ที่บันทึกไว้ · งานแก้ไขที่ยังไม่ได้บันทึกจะไม่ถูกย้าย · สำเนาใหม่ใช้ภาพทำงาน ไม่รวม Mask หรือ Layer เดิม")
   .setNegativeButton("ยกเลิก",null).setPositiveButton("สร้างสำเนา",(d,v)->{
    if(!idle()||source!=src)return;
    job(DiagnosticLog.Event.IMAGE_IMPORT,"กำลังสร้างสำเนา",()->{
     int[] size=ImageMaskEngine.aiCopySize(src.getWidth(),src.getHeight());Bitmap next=Bitmap.createScaledBitmap(src,size[0],size[1],true);
     boolean delivered=false;try{
      check();File newWork=new File(getCacheDir(),"cutout-"+UUID.randomUUID());if(!newWork.mkdir())throw new IOException("สร้างพื้นที่สำเนาไม่ได้");
      final File previous=work;
      runOnUiThread(()->{
       if(closed||cancelled||source!=src){next.recycle();removeWork(newWork);return;}
       Bitmap backup=originalSource;resetSourceMasks();source=next;originalSource=null;work=newWork;readyZip=null;projectId=projectName=null;projectRevision=0;
       src.recycle();if(backup!=null&&backup!=src)backup.recycle();resetZoom();updateProjectLabel();refreshLayers();worker.execute(()->removeWork(previous));
      });delivered=true;return "สำเนา "+size[0]+" × "+size[1]+" · พร้อมสร้าง AI";
     }finally{if(!delivered)next.recycle();}
    });
   }).show();
 }
 private void guidedPlanTools(){
  final Bitmap src=source;final byte[] bg=backgroundMask;if(src==null)return;
  new AlertDialog.Builder(this).setTitle("AI แผนเริ่มต้น 5–7 Layer").setMessage("ตรวจใบหน้าและท่าร่างกายจากภาพ · หากเห็นแขนห้อยและมีหลักฐานเพียงพอจะเสนอ Layer แขนเพิ่ม · ยังไม่แยกผมหรือเสื้อผ้าซับซ้อน · เลือกว่าด้าน L อยู่ด้านใดของภาพตามชื่อ Rig")
   .setNegativeButton("ยกเลิก",null).setNeutralButton("L ซ้ายภาพ",(d,v)->{if(idle()&&source==src)draftGuidedPlan(src,bg,false);})
   .setPositiveButton("L ขวาภาพ",(d,v)->{if(idle()&&source==src)draftGuidedPlan(src,bg,true);}).show();
 }
 private boolean admitOriginalLandmarks(Bitmap src)throws IOException{
  int w=src.getWidth(),h=src.getHeight();
  boolean original=ImageMaskEngine.highResolution(w,h);
  if(original){
   if(!IkiCreatorActivity.highResources(this))throw new IOException("Landmark 4K ต้องใช้ Creator RAM tier สูง");
   editorMemory(w,h,false);
  }
  return original;
 }
 private void draftGuidedPlan(Bitmap src,byte[] bg,boolean leftRight){
  job(DiagnosticLog.Event.IMAGE_SAM,"กำลังสร้างแผนจากจุดใบหน้า",()->{
   samCache.clear();int w=src.getWidth(),h=src.getHeight();boolean original=admitOriginalLandmarks(src);String sha=LayerSourceIdentity.pixels(w,h,(y,row)->src.getPixels(row,0,row.length,0,y,row.length,1),()->closed||cancelled);
   String bgHash=LayerSourceIdentity.mask(w,h,bg,()->closed||cancelled);
   org.json.JSONObject hints=FaceHintInference.run(this,src,()->closed||cancelled,original).put("source_sha256",sha);
   float[][] pose=null;String poseStatus="ไม่พบจุดร่างกายที่ใช้ได้";
   try{aiProgress("ตรวจหัวไหล่และแขนจากภาพ");pose=BodyHintInference.run(this,src,()->closed||cancelled,original);if(pose!=null)poseStatus="ตรวจพบจุดร่างกาย · ผ่านเกณฑ์เฉพาะจุดที่เหมาะสม";}
   catch(Exception e){check();poseStatus="ใช้แผนใบหน้าแทน · ตัวตรวจท่าร่างกายไม่พร้อม";}
   check();
   LayerPromptPlan proposed=GuidedLayerPlan.create(hints,w,h,sha,bgHash,leftRight,pose,original);
   // If optional arm/torso points fall outside the source foreground, keep
   // the proven five-role path rather than attempting invalid segmentation.
   if(!guidedPointsValid(proposed,src,bg)){proposed=GuidedLayerPlan.create(hints,w,h,sha,bgHash,leftRight,null,original);poseStatus="จุดท่าร่างกายไม่ตรงภาพ · ใช้แผนใบหน้าแทน";}
   if(!guidedPointsValid(proposed,src,bg))throw new IOException("จุดเสนออยู่นอกตัวละคร · ใช้แผน GPT หรือกำหนดจุดเอง");
   final LayerPromptPlan plan=proposed;final String note=poseStatus;
   hints.put("guided_plan_roles",plan.layers.size()).put("body_pose_status",note).put("guided_plan_json",plan.boundJson(sha,bgHash,null)).put("character_left_is_right",leftRight);
   if(pose!=null){org.json.JSONArray rows=new org.json.JSONArray();for(int i=0;i<pose.length;i++)if(pose[i]!=null)rows.put(new org.json.JSONObject().put("id",BodyHintMath.IDS[i]).put("xy",new org.json.JSONArray().put(pose[i][0]).put(pose[i][1])));hints.put("body_landmarks",rows);}
   previewGuidedPlan(src,bg,plan,note,hints.toString());
   return "เตรียมแผน "+plan.layers.size()+" Layer แล้ว · ตรวจตำแหน่งก่อนรัน MobileSAM";
  });
 }
 private void localSemantic(){
  if(!idle()||source==null)return;
  PinnedSamModels models=new PinnedSamModels(new File(getFilesDir(),"pinned-sam-v1"));
  if(!models.file(PinnedSamModels.Kind.SEMANTIC).isFile()){
   new AlertDialog.Builder(this).setTitle("ยังไม่ได้ติดตั้ง AnimeSeg ONNX").setMessage("นำเข้าไฟล์ body-skin.onnx ที่ได้รับสิทธิ์จากเมนูโมเดล AI ในเครื่อง · 468 MB · รุ่นทดลอง ไม่รวมใน APK")
    .setNegativeButton("ยกเลิก",null).setPositiveButton("โมเดล AI",(d,v)->{if(idle())samModels();}).show();return;
  }
  final Bitmap src=source;final byte[] bg=backgroundMask;
  new AlertDialog.Builder(this).setTitle("AnimeSeg ONNX · ในเครื่อง").setMessage(new SemanticInference.Settings(this).label()+" · 12 คลาส · ต้องตรวจผลก่อนสร้าง Layer · ยังไม่ยืนยันความเข้ากันได้กับ Android · ใช้เฉพาะไฟล์ที่ได้รับสิทธิ์")
   .setNegativeButton("ยกเลิก",null).setNeutralButton("L ซ้ายภาพ",(d,v)->{if(idle()&&source==src&&backgroundMask==bg)semanticHairChoice(null,src,bg,false);})
   .setPositiveButton("L ขวาภาพ",(d,v)->{if(idle()&&source==src&&backgroundMask==bg)semanticHairChoice(null,src,bg,true);}).show();
 }
 private void confirmSemantic(Uri uri){
  final Bitmap src=source;final byte[] bg=backgroundMask;if(src==null)return;
  new AlertDialog.Builder(this).setTitle("Semantic Map · AnimeSeg 12 สี").setMessage("ยืนยันว่า PNG สีทึบมาจากภาพเดียวกัน ขนาดตรงกัน ไม่ปรับสีหรือย่อขยาย · โปรแกรมไม่ได้รัน AnimeSeg เอง · จะลองตรวจใบหน้าและแขนร่วมด้วย · ภาพใหญ่ใช้ภาพวิเคราะห์ย่อโดยรักษาพิกัดต้นฉบับ · คิ้วและจมูกจะเพิ่มเมื่อมีหลักฐานตำแหน่งเพียงพอ · ผมทั้งชุดอาจเสนอเป็น hair_front เพียงชั้นเดียว ต้องตรวจลำดับและส่วนที่ถูกบังเอง")
   .setNegativeButton("ยกเลิก",null).setNeutralButton("L ซ้ายภาพ",(d,v)->{if(idle()&&source==src&&backgroundMask==bg)semanticHairChoice(uri,src,bg,false);})
   .setPositiveButton("L ขวาภาพ",(d,v)->{if(idle()&&source==src&&backgroundMask==bg)semanticHairChoice(uri,src,bg,true);}).show();
 }
 private void semanticHairChoice(Uri uri,Bitmap src,byte[] bg,boolean leftRight){
  new AlertDialog.Builder(this).setTitle("เลือกการใช้ข้อมูลผม").setMessage("แผนที่มี hair_main ไม่แยกด้านหน้า/หลัง หากไม่แน่ใจ ให้ไม่เพิ่มผมก่อน")
   .setNegativeButton("ยกเลิก",null).setNeutralButton("ไม่เพิ่มผม",(d,v)->{if(idle()&&source==src&&backgroundMask==bg)draftSemantic(uri,src,bg,leftRight,false);})
   .setPositiveButton("ทดลองผมหน้า / ปอยข้าง",(d,v)->{if(idle()&&source==src&&backgroundMask==bg)draftSemantic(uri,src,bg,leftRight,true);}).show();
 }
 private void draftSemantic(Uri uri,Bitmap src,byte[] bg,boolean leftRight,boolean hairFront){
  job(DiagnosticLog.Event.IMAGE_SAM,"กำลังตรวจ Semantic Map",()->{
   samCache.clear();int w=src.getWidth(),h=src.getHeight();
   boolean original=ImageMaskEngine.highResolution(w,h),high=IkiCreatorActivity.highResources(this);
   if(original){
    if(!high)throw new IOException("Semantic 4K ต้องใช้ Creator RAM tier สูง");
    editorMemory(w,h,uri!=null);
   }
   String sha=LayerSourceIdentity.pixels(w,h,(y,row)->src.getPixels(row,0,row.length,0,y,row.length,1),()->closed||cancelled);
   byte[] labels;String localMetrics="";
   if(uri==null){
     DiagnosticLog diagnostics=DiagnosticLog.get(this);long semanticTicket=diagnostics.ticket();
    SemanticInference.Result inference=SemanticInference.run(this,src,sha,semanticCache,()->closed||cancelled,this::aiProgress);
     diagnostics.semantic(semanticTicket,inference.verifyMs,inference.prepareMs,inference.loadMs,inference.inferenceMs,inference.projectMs,inference.pssBeforeKiB,inference.pssLoadedKiB,inference.pssOutputKiB,inference.threads,inference.trial,inference.admissionHeadroomMiB);
    labels=inference.labels;localMetrics=inference.summary();aiProgress(localMetrics);
   }else{
   File tmp=File.createTempFile("semantic-",".tmp",work);
   labels=new byte[original?ImageMaskEngine.editorCount(w,h):ImageMaskEngine.count(w,h)];
   try{
    try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(tmp)){
     if(in==null)throw new IOException("เปิด Semantic Map ไม่ได้");byte[] buffer=new byte[65536];int n;long total=0;
     while((n=in.read(buffer))!=-1){check();if(n>INPUT_MAX-total)throw new IOException("Semantic map file budget");out.write(buffer,0,n);total+=n;}
    }
    BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getPath(),bounds);
    if(!"image/png".equals(bounds.outMimeType)||bounds.outWidth!=w||bounds.outHeight!=h)throw new IOException("Semantic PNG ต้องตรงขนาดต้นฉบับ");
    BitmapFactory.Options opt=new BitmapFactory.Options();opt.inPreferredConfig=Bitmap.Config.ARGB_8888;opt.inScaled=false;
    Bitmap bitmap=BitmapFactory.decodeFile(tmp.getPath(),opt);if(bitmap==null)throw new IOException("Semantic decode");
    try{int[] row=new int[w];for(int y=0;y<h;y++){check();bitmap.getPixels(row,0,w,0,y,w,1);for(int x=0;x<w;x++)labels[y*w+x]=(byte)SemanticLayerPlan.label(row[x]);}}
    finally{bitmap.recycle();}
   }finally{tmp.delete();}
   }
   String bgHash=LayerSourceIdentity.mask(w,h,bg,()->closed||cancelled);
   String mapHash=LayerSourceIdentity.mask(w,h,labels,()->closed||cancelled);
   LayerPromptPlan plan=SemanticLayerPlan.create(labels,w,h,sha,bgHash,leftRight,hairFront,true,high,()->closed||cancelled);
   boolean facialFallback=false;
   if(!guidedPointsValid(plan,src,bg)){
    // A weak optional facial proposal must not prevent the original
    // verified five-role plan from being used. Required points still
    // go through exactly the same source/background validation.
    plan=SemanticLayerPlan.create(labels,w,h,sha,bgHash,leftRight,hairFront,false,high,()->closed||cancelled);
    facialFallback=true;
    if(!guidedPointsValid(plan,src,bg))throw new IOException("Semantic Map มีจุดนอกตัวละคร · ตรวจภาพต้นทางและ Mask");
   }
   int details=0;for(LayerPromptPlan.Layer l:plan.layers)if(l.role.equals("nose")||l.role.startsWith("brow_"))details++;
   LayerPromptPlan combined=plan;String hintJson=null,note=(uri==null?"AnimeSeg ONNX ในเครื่อง":"Semantic Map นำเข้า")+" · "+mapHash.substring(0,12)+" · ผม/เสื้อผ้าเป็นข้อเสนอ · คิ้ว/จมูก "+details+" Layer"+(facialFallback?" (ข้ามจุดเสริมที่ไม่ตรง Mask)":"");
   // Optional existing inference, sequential sessions, no new provider.
   // If either detector is unavailable or disagrees, retain the valid map.
   try{
    admitOriginalLandmarks(src);
    aiProgress("ตรวจใบหน้าและแขนร่วมกับ Semantic Map");
    org.json.JSONObject hints=FaceHintInference.run(this,src,()->closed||cancelled,original).put("source_sha256",sha);
    float[][] pose=BodyHintInference.run(this,src,()->closed||cancelled,original);
    LayerPromptPlan observed=GuidedLayerPlan.create(hints,w,h,sha,bgHash,leftRight,pose,original);
    LayerPromptPlan candidate=SemanticLayerPlan.mergeObservedArms(plan,observed,labels,high,()->closed||cancelled);
    if(candidate!=plan&&guidedPointsValid(candidate,src,bg)){
     org.json.JSONArray rows=new org.json.JSONArray();
     if(pose!=null)for(int i=0;i<pose.length;i++)if(pose[i]!=null)rows.put(new org.json.JSONObject().put("id",BodyHintMath.IDS[i]).put("xy",new org.json.JSONArray().put(pose[i][0]).put(pose[i][1])));
     hints.put("guided_plan_roles",candidate.layers.size()).put("body_pose_status","Semantic + landmark").put("guided_plan_json",candidate.boundJson(sha,bgHash,null)).put("character_left_is_right",leftRight).put("body_landmarks",rows);
     hintJson=hints.toString();combined=candidate;note+=" · เพิ่มแขนจากหลักฐานร่วม "+(combined.layers.size()-plan.layers.size())+" Layer";
    }else note+=" · ไม่มีแขนที่ผ่านหลักฐานร่วม";
   }catch(Exception e){check();note+=" · ใช้ Semantic Map เท่านั้น (Landmark ไม่พร้อมหรือไม่ตรง)";}
   check();previewGuidedPlan(src,bg,combined,note+" · ต้องตรวจ Layer"+(localMetrics.isEmpty()?"":"\n"+localMetrics),hintJson);
   return "เตรียมแผนจาก Semantic Map "+combined.layers.size()+" Layer แล้ว";
  });
 }
 private void previewGuidedPlan(Bitmap src,byte[] bg,LayerPromptPlan plan,String note,String hintJson)throws Exception{
   int w=src.getWidth(),h=src.getHeight();
   float scale=Math.min(1f,640f/Math.max(w,h));Bitmap thumb=Bitmap.createScaledBitmap(src,Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)),true);
   Bitmap marked=thumb.copy(Bitmap.Config.ARGB_8888,true);if(thumb!=src)thumb.recycle();if(marked==null)throw new IOException("Plan preview unavailable");
   try{
    Canvas cv=new Canvas(marked);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setTextSize(16);paint.setStrokeWidth(3);
    for(LayerPromptPlan.Layer l:plan.layers)for(int k=0;k<l.tags.length;k++){if(l.tags[k]!=1)continue;float x=l.xy[k*2]*marked.getWidth()/w,y=l.xy[k*2+1]*marked.getHeight()/h;paint.setColor(Color.WHITE);cv.drawCircle(x,y,7,paint);paint.setColor(0xff6e31bd);cv.drawCircle(x,y,5,paint);paint.setColor(Color.BLACK);paint.setStyle(Paint.Style.STROKE);cv.drawText(l.role,x+8,y,paint);paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);cv.drawText(l.role,x+8,y,paint);}
    check();
   }catch(Exception|OutOfMemoryError e){marked.recycle();throw e;}
   runOnUiThread(()->{
    if(closed||cancelled||source!=src||backgroundMask!=bg){marked.recycle();return;}faceHints=hintJson;
    ImageView view=new ImageView(this);view.setImageBitmap(marked);view.setAdjustViewBounds(true);view.setMaxHeight(dp(420));view.setScaleType(ImageView.ScaleType.FIT_CENTER);
    AlertDialog dlg=new AlertDialog.Builder(this).setTitle("ตรวจจุดที่ AI เสนอ").setMessage(note+" · "+plan.layers.size()+" Layer\nจุดม่วงคือจุดเก็บ · ยังไม่ใช่ Mask หรือ Rig ที่ยืนยันแล้ว · ถ้าไม่ตรงให้ใช้แผน JSON").setView(view)
     .setNegativeButton("ยกเลิก",null).setPositiveButton("ยืนยันแยก Layer",(d,v)->{if(idle()&&source==src&&backgroundMask==bg)runLayerBatch(src,plan,null);}).create();
    dlg.setOnDismissListener(d->{view.setImageDrawable(null);marked.recycle();});dlg.show();
   });
 }
 private boolean guidedPointsValid(LayerPromptPlan plan,Bitmap src,byte[] bg)throws IOException{
  int w=src.getWidth();
  for(LayerPromptPlan.Layer l:plan.layers)for(int k=0;k<l.tags.length;k++){
   check();if(l.tags[k]!=1)continue;
   int x=(int)l.xy[k*2],y=(int)l.xy[k*2+1];
   if((src.getPixel(x,y)>>>24)<=32||bg!=null&&(bg[y*w+x]&255)<=32)return false;
  }
  return true;
 }
 private void splitFlatEyeTools(){
  final SamLayerBatch.Snapshot snap=batchSnapshot;if(snap==null)return;
  java.util.List<String> roles=new java.util.ArrayList<>(),titles=new java.util.ArrayList<>();
  for(String side:new String[]{"L","R"}){
   String eye="eye_"+side,iris="iris_"+side;
   if(!snap.files.containsKey(eye)||snap.files.containsKey("pupil_"+side)||snap.files.containsKey("highlight_"+side))continue;
   boolean hasIris=snap.files.containsKey(iris);
   if(!hasIris&&!snap.files.containsKey("lash_"+side)&&!snap.files.containsKey("lash_lower_"+side)){
    roles.add("lid:"+eye);titles.add("ขอบตาบน / ล่าง · "+side);
   }
   roles.add(hasIris?iris:eye);titles.add((hasIris?"รูม่านตา / แสงสะท้อน · ":"ตาขาว / ม่านตา · ")+side);
  }
  if(roles.isEmpty()){status.setText("ไม่มีตาที่แยกได้เพิ่มเติม");return;}
  new AlertDialog.Builder(this).setTitle("แยกดวงตา · เฉพาะสีพื้นเรียบ").setItems(titles.toArray(new String[0]),(dialog,i)->{
   if(!idle()||batchSnapshot!=snap)return;String selected=roles.get(i);boolean lids=selected.startsWith("lid:");
   String role=lids?selected.substring(4):selected;boolean detail=role.startsWith("iris_");
   job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังตรวจพิกเซลดวงตา",()->{
    SamLayerBatch.Snapshot candidate=detail?SamLayerBatch.splitIris(this,snap,role,samCache,work,()->closed||cancelled,this::aiProgress):SamLayerBatch.splitEye(this,snap,role,samCache,work,()->closed||cancelled,this::aiProgress,lids);
    java.util.List<Bitmap> images=new java.util.ArrayList<>();java.util.List<String> labels=new java.util.ArrayList<>();boolean delivered=false;
    try{
     int[] frame=snap.frames.get(role);
     images.add(hiddenPreview(snap.files.get(role),frame,frame));labels.add("ภาพเดิม");
     images.add(hiddenPreview(candidate.files.get(role),candidate.frames.get(role),frame));labels.add(lids?"ช่องเปิดตา · พิกเซลเดิม":"พื้นสีที่อนุมาน");
     for(String key:candidate.files.keySet())if(!snap.files.containsKey(key)){
      images.add(hiddenPreview(candidate.files.get(key),candidate.frames.get(key),frame));labels.add(key+" · พิกเซลเดิม");
     }
     check();
     runOnUiThread(()->{
      if(closed||cancelled||batchSnapshot!=snap){candidate.discard();for(Bitmap image:images)image.recycle();return;}
      LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);ScrollView scroll=new ScrollView(this);scroll.addView(rows);
      for(int k=0;k<images.size();k++){label(rows,labels.get(k),14);ImageView img=new ImageView(this);img.setImageBitmap(images.get(k));img.setBackgroundColor(0xff78747f);img.setScaleType(ImageView.ScaleType.FIT_CENTER);rows.addView(img,new LinearLayout.LayoutParams(-1,dp(140)));}
      final boolean[] accepted={false};
      AlertDialog d=new AlertDialog.Builder(this).setTitle("ตรวจผลแยก "+role).setMessage(lids?"ภาพประกอบตรงกับ PNG เดิม · แยกเส้นขอบโดยไม่เติมสี · ต้องตรวจการกะพริบใน Rig":"ภาพประกอบเมื่อมองตรงตรงกับ PNG เดิม · พื้นที่ถูกบังเป็นสีอนุมาน · ต้องตรวจการขยับสายตาใน Rig").setView(scroll)
       .setNegativeButton("เก็บชุดเดิม",null).setPositiveButton("ใช้ผลและตรวจภาพ",(dd,v)->{
        if(!idle()||batchSnapshot!=snap||source!=snap.source||snap.plan.useBackground&&backgroundMask!=snap.background)return;
        accepted[0]=true;clearBatch();batchSnapshot=candidate;batchReady=candidate.bundle;reviewBatchImages();
       }).create();
      d.setOnDismissListener(dd->{for(Bitmap image:images)image.recycle();if(!accepted[0])candidate.discard();});d.show();
     });delivered=true;return "ตรวจผลแยกตาแล้ว · รอยืนยัน";
    }finally{if(!delivered){candidate.discard();for(Bitmap image:images)image.recycle();}}
   });
  }).setNegativeButton("ปิด",null).show();
 }
 private void hiddenLayerTools(){
  final SamLayerBatch.Snapshot snap=batchSnapshot;if(snap==null)return;
  String[] roles=snap.files.keySet().toArray(new String[0]);
  new AlertDialog.Builder(this).setTitle("เลือก Layer ที่ต้องการเติม").setItems(roles,(d,i)->{
   if(!idle()||batchSnapshot!=snap)return;String target=roles[i];
   String[] covers=java.util.Arrays.stream(roles).filter(role->!role.equals(target)).toArray(String[]::new);
   new AlertDialog.Builder(this).setTitle("เลือกชิ้นส่วนที่บัง "+target).setItems(covers,(dd,j)->{
    if(!idle()||batchSnapshot!=snap)return;
    String cover=covers[j];String[] radii={"8 px","16 px","32 px"};
    new AlertDialog.Builder(this).setTitle("ขยายบริเวณใกล้ขอบ · MI-GAN ทดลอง").setItems(radii,(ddd,k)->{if(idle()&&batchSnapshot==snap)generateHidden(snap,target,cover,new int[]{8,16,32}[k]);})
     .setNegativeButton("ยกเลิก",null).show();
   }).setNegativeButton("ยกเลิก",null).show();
  }).setNegativeButton("ยกเลิก",null).show();
 }
 // Common output-space preview so an expanded frame cannot disguise a
 // change of scale or placement between the before and after images.
 private Bitmap hiddenPreview(File file,int[] frame,int[] common)throws IOException{
  float scale=Math.min(1f,384f/Math.max(common[2],common[3]));
  BitmapFactory.Options opt=new BitmapFactory.Options();opt.inSampleSize=1;
  while(Math.max(frame[2],frame[3])/opt.inSampleSize>768)opt.inSampleSize*=2;
  Bitmap src=BitmapFactory.decodeFile(file.getPath(),opt);if(src==null)throw new IOException("Hidden preview decode");
  Bitmap out=null;boolean ok=false;
  try{
   out=Bitmap.createBitmap(Math.max(1,Math.round(common[2]*scale)),Math.max(1,Math.round(common[3]*scale)),Bitmap.Config.ARGB_8888);
   float x=(frame[0]-common[0])*scale,y=(frame[1]-common[1])*scale;
   new Canvas(out).drawBitmap(src,null,new android.graphics.RectF(x,y,x+frame[2]*scale,y+frame[3]*scale),new Paint(Paint.FILTER_BITMAP_FLAG));
   ok=true;return out;
  }finally{src.recycle();if(!ok&&out!=null)out.recycle();}
 }
 private void generateHidden(SamLayerBatch.Snapshot snap,String target,String cover,int radius){
  job(DiagnosticLog.Event.IMAGE_INPAINT,"กำลังเติมชิ้นส่วนที่ถูกบัง",()->{
   samCache.clear();HiddenLayerRepair.Candidate candidate=HiddenLayerRepair.run(this,snap,target,cover,radius,work,()->closed||cancelled,this::aiProgress);
   Bitmap before=null,after=null;boolean delivered=false;
   try{
    BitmapFactory.Options opt=new BitmapFactory.Options();opt.inSampleSize=1;while(Math.max(snap.plan.width,snap.plan.height)/opt.inSampleSize>384)opt.inSampleSize*=2;
    if(snap.plan.originalPixels()){
     before=hiddenPreview(snap.files.get(target),snap.frames.get(target),candidate.frame);
     after=hiddenPreview(candidate.file,candidate.frame,candidate.frame);
    }else{
     before=BitmapFactory.decodeFile(snap.files.get(target).getPath(),opt);after=BitmapFactory.decodeFile(candidate.file.getPath(),opt);
    }
    if(before==null||after==null)throw new IOException("Candidate preview");
    check();final Bitmap a=before,b=after;runOnUiThread(()->{
     if(closed||cancelled||batchSnapshot!=snap){candidate.file.delete();a.recycle();b.recycle();return;}
     LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);ScrollView scroll=new ScrollView(this);scroll.addView(rows);
     for(int i=0;i<2;i++){label(rows,i==0?"ก่อนเติม":"หลังเติม · ภาพที่ AI สร้างขึ้น",14);ImageView img=new ImageView(this);img.setImageBitmap(i==0?a:b);img.setBackgroundColor(0xff78747f);img.setScaleType(ImageView.ScaleType.FIT_CENTER);rows.addView(img,new LinearLayout.LayoutParams(-1,dp(180)));}
     final boolean[] accepted={false};
     AlertDialog dlg=new AlertDialog.Builder(this).setTitle(target+" · เติม "+candidate.pixels+" px").setMessage("ผลเป็นการคาดเดา ไม่ใช่รายละเอียดจริงของภาพเดิม · ยืนยันเพื่อสร้างชุดใหม่โดยคง Layer อื่นไว้").setView(scroll)
      .setNegativeButton("ทิ้งผล",null).setPositiveButton("ใช้ผลเติม",(d,v)->{if(idle()&&batchSnapshot==snap){accepted[0]=true;acceptHidden(snap,candidate);}}).create();
     dlg.setOnDismissListener(d->{a.recycle();b.recycle();if(!accepted[0])candidate.file.delete();});dlg.show();
    });delivered=true;return "สร้างตัวอย่างแล้ว · ตรวจและยืนยันก่อนเปลี่ยนชุด";
   }finally{if(!delivered){candidate.file.delete();if(before!=null)before.recycle();if(after!=null)after.recycle();}}
  });
 }
 private void acceptHidden(SamLayerBatch.Snapshot snap,HiddenLayerRepair.Candidate candidate){
  job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังตรวจชุด Layer ที่เติมแล้ว",()->{
   try{
    SamLayerBatch.Snapshot next=SamLayerBatch.acceptHidden(this,snap,candidate,samCache,work,()->closed||cancelled,this::aiProgress);
    runOnUiThread(()->{if(closed||cancelled||batchSnapshot!=snap){next.discard();return;}clearBatch();batchSnapshot=next;batchReady=next.bundle;});
    return "ปรับเฉพาะ "+candidate.role+" แล้ว · ตรวจรายงานและ Rig ก่อนบันทึก";
   }finally{candidate.file.delete();}
  });
 }
 private void faceHintTools(){
  final Bitmap src=source;if(src==null)return;
  new AlertDialog.Builder(this).setTitle("AI · จุดใบหน้าจากภาพ").setItems(new String[]{"วิเคราะห์ใบหน้าในเครื่อง","ส่งออกผลจุดใบหน้า JSON สำหรับ GPT"},(d,i)->{
   if(!idle()||source!=src)return;
   if(i==1){if(faceHints==null){status.setText("วิเคราะห์ใบหน้าก่อน");return;}createFile(EXPORT_FACE_HINTS,"application/json","SBR-face-hints.json");return;}
   job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังตรวจจุดใบหน้าด้วย MediaPipe",()->{
    samCache.clear();boolean original=admitOriginalLandmarks(src);String sha=LayerSourceIdentity.pixels(src.getWidth(),src.getHeight(),(y,row)->src.getPixels(row,0,row.length,0,y,row.length,1),()->closed||cancelled);
    org.json.JSONObject result=FaceHintInference.run(this,src,()->closed||cancelled,original).put("source_sha256",sha);
    final String json=result.toString();check();runOnUiThread(()->{if(!closed&&!cancelled&&source==src)faceHints=json;});
    return "พบจุดใบหน้า "+result.getJSONArray("landmarks").length()+" จุด · ตรวจภาพและส่งออกให้ GPT · ไม่ใช่ผลแยก Layer";
   });
  }).setNegativeButton("ปิด",null).show();
 }
 private void structureTools(){
  if(batchSnapshot==null)return;
  new AlertDialog.Builder(this).setTitle("โครงสร้าง Layer · 2.5D").setItems(new String[]{"ดูจุดยึดและชิ้นส่วนที่ซ้อนกัน","AI วิเคราะห์ Depth ในเครื่อง","นำเข้า Depth PNG จากภาพเดียวกัน","ส่งออกรายงานโครงสร้าง JSON"},(d,i)->{
   if(!idle()||batchSnapshot==null)return;
   if(i==1){runLocalDepth();return;}
   if(i==2){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png"),IMPORT_DEPTH);return;}
   if(i==3){createFile(EXPORT_STRUCTURE,"application/json","SBR-layer-structure.json");return;}
   try{
    org.json.JSONObject info=structureJson();
    org.json.JSONArray orders=info.getJSONArray("depth_order_candidates"),edges=info.getJSONArray("candidate_attachments"),overlaps=info.getJSONArray("overlaps");
    StringBuilder msg=new StringBuilder("Depth: "+info.getString("depth")+"\nจุดยึดเป็นข้อเสนอจากชื่อ Layer ไม่ใช่ข้อต่อที่ AI ตรวจพบ\n");
    for(int j=0;j<edges.length();j++){org.json.JSONObject e=edges.getJSONObject(j);msg.append(e.getString("child")).append(" → ").append(e.getString("candidate_parent")).append("\n");}
    msg.append("คู่ที่ซ้อนกัน: ").append(overlaps.length()).append("\n");
    for(int j=0;j<orders.length();j++){org.json.JSONObject e=orders.getJSONObject(j);msg.append(e.getString("front_candidate")).append(" อาจอยู่หน้า ").append(e.getString("back_candidate")).append("\n");}
    msg.append("ต้องตรวจภาพจริง · ไม่ปรับ Rig หรือ Layer order อัตโนมัติ");
    new AlertDialog.Builder(this).setTitle("ผลวิเคราะห์โครงสร้าง").setMessage(msg.toString()).setPositiveButton("ปิด",null).show();
   }catch(Exception e){status.setText("อ่านรายงานโครงสร้างไม่ได้");}
  }).setNegativeButton("ปิด",null).show();
 }
 private org.json.JSONObject structureJson()throws Exception{
  if(batchSnapshot==null)throw new IOException("No layer batch");
  org.json.JSONObject base=new org.json.JSONObject(batchSnapshot.reportJson);
  org.json.JSONObject info=structureReport==null?base.getJSONObject("structure"):new org.json.JSONObject(structureReport);
  return info.put("bundle_sha256",batchSnapshot.bundleHash).put("source_sha256",base.getString("source_sha256"));
 }
 private void confirmDepth(Uri uri){
  final SamLayerBatch.Snapshot snap=batchSnapshot;if(snap==null)return;
  new AlertDialog.Builder(this).setTitle("ยืนยัน Depth จากภาพเดียวกัน").setMessage("PNG เทาโปร่งแสงไม่ได้ ต้องตรงขนาดภาพเดิมทุกพิกเซล · ระบุว่าสีสว่างหรือมืดหมายถึงใกล้ · เป็นข้อมูลที่คุณนำเข้า ไม่ใช่ AI รันบนเครื่อง")
   .setNegativeButton("ยกเลิก",null).setNeutralButton("มืด = ใกล้",(d,v)->{if(idle()&&batchSnapshot==snap)analyzeDepth(uri,snap,false);})
   .setPositiveButton("สว่าง = ใกล้",(d,v)->{if(idle()&&batchSnapshot==snap)analyzeDepth(uri,snap,true);}).show();
 }
 private void runLocalDepth(){
  final SamLayerBatch.Snapshot snap=batchSnapshot;final Bitmap src=source;if(snap==null||src==null||snap.source!=src)return;
  job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังประเมินความลึกด้วย AI",()->{
   samCache.clear();String expected=new org.json.JSONObject(snap.reportJson).getString("source_sha256");
   String actual=LayerSourceIdentity.pixels(src.getWidth(),src.getHeight(),(y,row)->src.getPixels(row,0,row.length,0,y,row.length,1),()->closed||cancelled);
   if(!expected.equals(actual))throw new IOException("Depth source changed");
   byte[] depth=DepthInference.run(this,src,()->closed||cancelled,this::aiProgress,snap.plan.originalPixels());
   return publishDepthReview(snap,depth,true,"local_pinned_model",DepthMath.SHA);
  });
 }
 private void analyzeDepth(Uri uri,SamLayerBatch.Snapshot snap,boolean brightNear){
  job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังวิเคราะห์ Depth และ Layer",()->{
   int w=snap.plan.width,h=snap.plan.height;
   if(snap.plan.originalPixels()){if(!IkiCreatorActivity.highResources(this))throw new IOException("Depth 4K ต้องใช้ Creator RAM tier สูง");editorMemory(w,h,true);}
   File tmp=File.createTempFile("depth-",".tmp",work);
   try{
    try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(tmp)){
     if(in==null)throw new IOException("เปิด Depth ไม่ได้");byte[] buf=new byte[65536];int n;long total=0;
     while((n=in.read(buf))!=-1){check();if(n>INPUT_MAX-total)throw new IOException("Depth file budget");out.write(buf,0,n);total+=n;}
    }
    BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getPath(),bounds);
    if(!"image/png".equals(bounds.outMimeType)||bounds.outWidth!=w||bounds.outHeight!=h)throw new IOException("Depth PNG ต้องตรงขนาดภาพเดิม");
    byte[] depth=new byte[snap.plan.originalPixels()?ImageMaskEngine.editorCount(w,h):ImageMaskEngine.count(w,h)];int[] row=new int[w];Bitmap bitmap=BitmapFactory.decodeFile(tmp.getPath());if(bitmap==null)throw new IOException("Depth decode");
    try{
     for(int y=0;y<h;y++){check();bitmap.getPixels(row,0,w,0,y,w,1);for(int x=0;x<w;x++){int v=row[x],r=(v>>>16)&255;if((v>>>24)!=255||r!=((v>>>8)&255)||r!=(v&255))throw new IOException("Depth ต้องเป็น PNG เทาทึบ");depth[y*w+x]=(byte)r;}}
    }finally{bitmap.recycle();}
    return publishDepthReview(snap,depth,brightNear,"user_confirmed_not_verified",null);
   }finally{tmp.delete();}
  });
 }
 private String publishDepthReview(SamLayerBatch.Snapshot snap,byte[] depth,boolean brightNear,String alignment,String modelHash)throws Exception{
    int w=snap.plan.width,h=snap.plan.height;
    boolean original=snap.plan.originalPixels();
    if(original){if(!IkiCreatorActivity.highResources(this))throw new IOException("Depth review RAM tier");editorMemory(w,h,true);}
    long stored=0;
    String depthHash=LayerSourceIdentity.mask(w,h,depth,()->closed||cancelled);
    if(!snap.bundleHash.equals(MeshRevision.hashIkiSource(new FileInputStream(snap.bundle))))throw new IOException("Layer bundle changed");
    ArrayList<LayerAlphaReview.Stats> stats=new ArrayList<>();
    for(Map.Entry<String,File> e:snap.files.entrySet()){
     check();File f=e.getValue();if(!f.isFile()||f.length()>snap.plan.pngBytes()||!snap.hashes.get(e.getKey()).equals(MeshRevision.hash(new FileInputStream(f))))throw new IOException("Layer changed");
     int[] frame=LayerAlphaReview.checkedFrame(w,h,snap.frames.get(e.getKey()));
     int fw=frame[2],fh=frame[3];
     if((stored+=(long)fw*fh)>LayerPromptPlan.MAX_PIXELS)throw new IOException("Depth layer pixel budget");
     Bitmap b=BitmapFactory.decodeFile(f.getPath());if(b==null)throw new IOException("Layer decode");
     try{
      if(b.getWidth()!=fw||b.getHeight()!=fh)throw new IOException("Layer frame");
      int[] row=new int[fw];LayerAlphaReview.Stats s=new LayerAlphaReview.Stats(e.getKey(),w,h);
      for(int y=0;y<fh;y++){check();b.getPixels(row,0,fw,0,y,fw,1);s.row(frame[1]+y,frame[0],row);}stats.add(s);
     }finally{b.recycle();}
    }
    org.json.JSONObject report=LayerStructureReview.analyze(stats,depth,brightNear,()->closed||cancelled,original).put("depth_sha256",depthHash).put("alignment",alignment);
    if(modelHash!=null)report.put("depth_model_sha256",modelHash).put("depth","local_depth_anything_v2_small").put("preprocessing","fixed_518_letterbox_bilinear_p2_p98_pilot");
    final String json=report.toString();check();runOnUiThread(()->{if(!closed&&!cancelled&&batchSnapshot==snap)structureReport=json;});
    return "วิเคราะห์ Depth แล้ว · "+report.getJSONArray("depth_order_candidates").length()+" คู่ที่อาจอยู่หน้า–หลัง · เปิดรายงานเพื่อตรวจ";
 }
 private void reviewBatchImages(){
  final SamLayerBatch.Snapshot snap=batchSnapshot;if(snap==null)return;
  job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังเตรียมภาพตัวอย่าง Layer",()->{
   ArrayList<Bitmap> thumbs=new ArrayList<>();boolean delivered=false;
   try{
    for(Map.Entry<String,File> e:snap.files.entrySet()){
     check();File f=e.getValue();if(!f.isFile()||f.length()>snap.plan.pngBytes()||!snap.hashes.get(e.getKey()).equals(MeshRevision.hash(new FileInputStream(f))))throw new IOException("Layer hash mismatch");
     BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(f.getPath(),bounds);
     int[] frame=snap.frames.get(e.getKey());
     if(frame==null||bounds.outWidth!=frame[2]||bounds.outHeight!=frame[3])throw new IOException("Layer frame mismatch");
     BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;options.inSampleSize=1;
     while(Math.max(bounds.outWidth,bounds.outHeight)/options.inSampleSize>384)options.inSampleSize*=2;
     Bitmap thumb=BitmapFactory.decodeFile(f.getPath(),options);if(thumb==null)throw new IOException("Layer preview unavailable");thumbs.add(thumb);
    }
    check();runOnUiThread(()->{
     if(closed||cancelled||batchSnapshot!=snap){for(Bitmap b:thumbs)b.recycle();return;}
     ScrollView scroll=new ScrollView(this);LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);rows.setPadding(dp(12),dp(8),dp(12),dp(8));scroll.addView(rows);
     label(rows,"ตรวจภาพทุกชิ้นก่อนสร้าง Rig · ภาพย่ออาจไม่แสดงข้อผิดพลาดขนาดเล็ก ต้องตรวจโมเดลจริงใน Creator อีกครั้ง",14);
     try{
      org.json.JSONObject evidence=new org.json.JSONObject(snap.reportJson);
      org.json.JSONObject structure=evidence.optJSONObject("structure");
      if(structure!=null){
       org.json.JSONArray warnings=structure.optJSONArray("warnings");
       if(warnings!=null&&warnings.length()>0){
        label(rows,"ตรวจโครงสร้างก่อนสร้าง Rig · "+warnings.length()+" รายการ",14);
        for(int k=0;k<Math.min(12,warnings.length());k++)label(rows,warnings.optString(k),12);
       }
      }
     }catch(org.json.JSONException ignored){}
     int i=0;for(String role:snap.files.keySet()){
      int[] frame=snap.frames.get(role);
      label(rows,role+(snap.plan.originalPixels()?" · "+frame[2]+" × "+frame[3]+" @ "+frame[0]+", "+frame[1]:""),14);ImageView img=new ImageView(this);img.setImageBitmap(thumbs.get(i++));img.setBackgroundColor(0xff78747f);img.setScaleType(ImageView.ScaleType.FIT_CENTER);
      rows.addView(img,new LinearLayout.LayoutParams(-1,dp(180)));
     }
     label(rows,snap.report,12);

     AlertDialog dialog=new AlertDialog.Builder(this).setTitle("ตรวจชุด Layer").setView(scroll).setNegativeButton("กลับไปแก้",null).setNeutralButton("เสนอซ่อม Layer",(d,v)->{if(idle()&&batchSnapshot==snap)semanticRepairTools(snap);}).setPositiveButton("ยืนยันและสร้าง Rig",(d,v)->{if(idle()&&batchSnapshot==snap)registerReviewedBatch(true);}).create();
     dialog.setOnDismissListener(d->{for(Bitmap b:thumbs)b.recycle();});dialog.show();
    });delivered=true;return "ตรวจภาพตัวอย่างแล้ว · ยืนยันก่อนสร้าง Rig";
   }finally{if(!delivered)for(Bitmap b:thumbs)b.recycle();}
  });
 }
 private void batchAgentTools(){
  new AlertDialog.Builder(this).setTitle("GPT Creator · Layer handoff").setItems(new String[]{"ส่งออกข้อมูลภาพสำหรับแผน GPT","ยืนยันชุด Layer ที่ตรวจภาพแล้วและเก็บต้นฉบับสำหรับ Rig","ส่งออกหลักฐานเตรียม Rig"},(d,i)->{
   if(!idle())return;
   if(i==0){if(source==null){status.setText("นำเข้าภาพก่อน");return;}createFile(EXPORT_LAYER_IDENTITY,"application/json","SBR-layer-source.json");}
   else if(i==1)registerReviewedBatch(false);
   else{if(batchRegistration==null){status.setText("ยังไม่ได้ยืนยันชุด Layer");return;}createFile(EXPORT_LAYER_REGISTRATION,"application/json","SBR-layer-registration.json");}
  }).setNegativeButton("ปิด",null).show();
 }
 private void registerReviewedBatch(boolean launch){
  final SamLayerBatch.Snapshot snapshot=batchSnapshot;
  if(snapshot==null){status.setText("ยังไม่มีชุด AI");return;}
  new AlertDialog.Builder(this).setTitle("ยืนยันตรวจภาพ Layer แล้ว?").setMessage(launch?"ยืนยันชุดนี้เพื่อเก็บต้นฉบับและเปิด Creator สร้าง Rig โดยอัตโนมัติ · ตรวจโมเดลจริงและยืนยันสิทธิ์ก่อนบันทึก":"ยืนยันเฉพาะเมื่อได้ตรวจภาพจริงของทุก Layer และยอมรับผลแล้ว · จะเก็บชุดต้นฉบับตาม SHA-256 ในคลัง Iki · ไม่สร้างหรือเปิดใช้งานโมเดลเอง และไม่เพิ่มสิทธิ์ Connect")
   .setNegativeButton("ยกเลิก",null).setPositiveButton(launch?"สร้าง Rig":"ยืนยันและเก็บ",(d,v)->{
    if(!idle()||batchSnapshot!=snapshot)return;
    job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังเก็บต้นฉบับที่ตรวจแล้ว",()->{
     if(launch&&snapshot.plan.needsHighResources()&&!IkiCreatorActivity.highResources(this))throw new IOException("RAM tier สูงไม่พร้อมสำหรับสร้าง Rig ของชุดนี้");
     String expected=snapshot.bundleHash;
     if(!expected.equals(MeshRevision.hashIkiSource(new FileInputStream(snapshot.bundle))))throw new IOException("Layer bundle changed");
     check();
     String hash=IkiLayerBundle.retain(new File(getFilesDir(),"iki-source-v1"),snapshot.bundle);
     if(!expected.equals(hash))throw new IOException("Source identity mismatch");
     File retained=IkiLayerBundle.verified(new File(getFilesDir(),"iki-source-v1"),hash);check();
     org.json.JSONObject evidence=new org.json.JSONObject(snapshot.reportJson);String image=evidence.getString("source_sha256");
     String bgHash=evidence.isNull("background_sha256")?null:evidence.getString("background_sha256");
     String optionalHints=null;if(launch)try{optionalHints=GuidedLayerPlan.rigHints(faceHints,snapshot.plan,image,bgHash,hash);}catch(Exception ignored){}
     final String jointHints=optionalHints;
     String receipt=new org.json.JSONObject().put("format","sbr-layer-registration/1").put("visual_accepted",true).put("source_sha256",hash).put("image_sha256",image).put("bytes",snapshot.bundle.length()).put("rig_created",false).toString();
     final String token=launch?CreatorBatchHandoff.stage(getCacheDir(),retained,hash,()->closed||cancelled):null;
     runOnUiThread(()->{
      if(closed||cancelled||batchSnapshot!=snapshot||isFinishing()){
       if(token!=null)try{CreatorBatchHandoff.file(getCacheDir(),token).delete();}catch(IOException ignored){}return;
      }
      batchRegistration=receipt;
      if(token!=null){
       guidedToken=token;guidedSource=hash;guidedModel=null;guidedModelHash=null;
       try{startActivityForResult(new Intent(this,IkiCreatorActivity.class).putExtra(CreatorBatchHandoff.TOKEN,token).putExtra(CreatorBatchHandoff.SOURCE,hash).putExtra("guided_arm_hints",jointHints),GUIDED_CREATOR);}
       catch(Exception e){try{CreatorBatchHandoff.file(getCacheDir(),token).delete();}catch(IOException ignored){}guidedToken=null;guidedSource=null;status.setText("เปิด Creator ไม่สำเร็จ");}
      }
     });
     return launch?"เก็บต้นฉบับแล้ว · ตรวจ Rig และบันทึกใน Creator":"เก็บต้นฉบับที่ตรวจแล้ว · ส่งออกหลักฐานสำหรับ GPT";
    });
   }).show();
 }
 private void exportAgentJson(Uri uri,boolean identity){
  final Bitmap src=source;final byte[] bg=backgroundMask;final SamLayerBatch.Snapshot snapshot=batchSnapshot;final String registered=batchRegistration;
  if(identity&&src==null||!identity&&registered==null)return;
  job(DiagnosticLog.Event.EXPORT_ZIP,"กำลังส่งออกข้อมูล GPT",()->{
   String json=registered;
   if(identity){
    int w=src.getWidth(),h=src.getHeight();String hash=LayerSourceIdentity.pixels(w,h,(y,row)->src.getPixels(row,0,w,0,y,w,1),()->closed||cancelled);
    String bgHash=LayerSourceIdentity.mask(w,h,bg,()->closed||cancelled);
    json=new org.json.JSONObject().put("format","sbr-layer-source/1").put("width",w).put("height",h).put("source_sha256",hash).put("background_sha256",bgHash==null?org.json.JSONObject.NULL:bgHash).put("parent_bundle_sha256",snapshot==null?org.json.JSONObject.NULL:snapshot.bundleHash).toString();
   }
   check();try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("เปิดปลายทางไม่ได้");out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
   return "ส่งออกข้อมูล GPT แล้ว";
  });
 }
 private void semanticRepairTools(SamLayerBatch.Snapshot snap){
  if(!idle()||source!=snap.source||batchSnapshot!=snap)return;
   try{
   org.json.JSONObject report=new org.json.JSONObject(snap.reportJson);org.json.JSONArray rows=report.getJSONArray("layers");
   ArrayList<String> roles=new ArrayList<>();
   for(int j=0;j<rows.length();j++){org.json.JSONObject row=rows.getJSONObject(j);if(!row.has("eye_split")&&!row.has("reconstruction")&&row.getInt("positive_missing")+row.getInt("negative_retained")>0&&(!snap.plan.originalPixels()||row.has("failed_prompt_indices")))roles.add(row.getString("role"));}
   ArrayList<String> labels=new ArrayList<>();for(String role:roles)labels.add(role+" · ปรับ Mask");
   int maskCount=roles.size();
   for(int j=0;j<rows.length();j++){org.json.JSONObject row=rows.getJSONObject(j);if(SamLayerBatch.colorRepairEligible(row)){String role=row.getString("role");roles.add(role);labels.add(role+" · คืนสีต้นฉบับ");}}
   int colorCount=roles.size();
   if(snap.background!=null)for(int j=0;j<rows.length();j++){org.json.JSONObject row=rows.getJSONObject(j);if(SamLayerBatch.edgeRepairEligible(row)){String role=row.getString("role");roles.add(role);labels.add(role+" · แก้สีพื้นหลังติดขอบ");}}
   if(roles.isEmpty()){status.setText(snap.plan.originalPixels()?"ไม่มีจุดซ่อมที่มีหลักฐาน · ใช้แผน JSON หากต้องการแก้เพิ่มเติม":"ไม่มีจุดที่ซ่อมได้จากหลักฐานปัจจุบัน");return;}
   new AlertDialog.Builder(this).setTitle("เสนอซ่อมเฉพาะ Layer").setItems(labels.toArray(new String[0]),(d,v)->{
    if(idle()&&batchSnapshot==snap){if(v<maskCount)runSemanticRepair(snap,roles.get(v));else runColorRepair(snap,roles.get(v),v>=colorCount);}
   }).setNegativeButton("ยกเลิก",null).show();
  }catch(Exception e){status.setText("อ่านรายงานไม่ได้");}
 }
 private void runColorRepair(SamLayerBatch.Snapshot snap,String role,boolean edge){
  if(source!=snap.source||snap.plan.useBackground&&backgroundMask!=snap.background)return;
  String action=edge?"แก้สีพื้นหลังติดขอบ":"คืนสีต้นฉบับ";
  job(DiagnosticLog.Event.IMAGE_SAM,action+" "+role,()->{
   SamLayerBatch.Snapshot candidate=SamLayerBatch.restoreColor(this,snap,role,edge,samCache,work,()->closed||cancelled,this::aiProgress);
   boolean offered=false;
   try{
    check();runOnUiThread(()->{
     if(closed||cancelled||batchSnapshot!=snap||source!=snap.source||snap.plan.useBackground&&backgroundMask!=snap.background){candidate.discard();return;}
     final boolean[] accepted={false};
     AlertDialog d=new AlertDialog.Builder(this).setTitle(action+" · "+role).setMessage(candidate.report+(edge?"\nแก้สีเฉพาะขอบที่มีหลักฐานจาก Mask และสีข้างเคียง ไม่เปลี่ยน Alpha":"\nแก้เฉพาะสีพิกเซลทึบ ไม่เปลี่ยนขอบหรือภาพที่ AI เติม")+" · ตรวจภาพอีกครั้งก่อนสร้าง Rig")
      .setNegativeButton("เก็บชุดเดิม",null).setPositiveButton("ใช้ผลและตรวจภาพ",(dialog,v)->{
       if(!idle()||batchSnapshot!=snap||source!=snap.source||snap.plan.useBackground&&backgroundMask!=snap.background)return;
       accepted[0]=true;clearBatch();batchSnapshot=candidate;batchReady=candidate.bundle;reviewBatchImages();
      }).create();
     d.setOnDismissListener(dialog->{if(!accepted[0])candidate.discard();});d.show();
    });offered=true;return "เสนอผลซ่อมสีแล้ว · รอเลือกผล";
   }finally{if(!offered)candidate.discard();}
  });
 }
 private void runSemanticRepair(SamLayerBatch.Snapshot snap,String role){
  final Bitmap src=source;final byte[] bg=snap.background;
  if(src!=snap.source||snap.plan.useBackground&&backgroundMask!=bg)return;
  job(DiagnosticLog.Event.IMAGE_SAM,"กำลังทดลองซ่อม "+role,()->{
   int w=src.getWidth(),h=src.getHeight();String sha=LayerSourceIdentity.pixels(w,h,(y,row)->src.getPixels(row,0,w,0,y,w,1),()->closed||cancelled);
   org.json.JSONObject before=new org.json.JSONObject(snap.reportJson);
   if(!sha.equals(before.getString("source_sha256")))throw new IOException("ภาพต้นทางเปลี่ยน");
   if(snap.plan.originalPixels()){
    if(!IkiCreatorActivity.highResources(this))throw new IOException("Semantic repair RAM tier");
    editorMemory(w,h,false);
   }
   byte[] labels=semanticCache.get(semanticCache.ticket(),sha,SemanticInference.CACHE_KEY,w,h);
   if(labels==null)throw new IOException("ไม่มีผล AnimeSeg ใน RAM · ใช้ AnimeSeg ในเครื่องกับภาพเดิมก่อน หรือใช้แผนแก้ JSON");
   LayerPromptPlan plan=SemanticLayerPlan.repairProposal(snap.plan,before,labels,role,()->closed||cancelled);
   if(!guidedPointsValid(plan,src,bg))throw new IOException("จุดซ่อมไม่ตรงภาพ");
   SamLayerBatch.Snapshot candidate=SamLayerBatch.run(this,src,bg,plan,samCache,work,snap,()->closed||cancelled,this::aiProgress);
   boolean offered=false;
   try{
    if(!SemanticLayerPlan.repairImproves(before,new org.json.JSONObject(candidate.reportJson),role))return "ผลตรวจไม่ดีขึ้น · เก็บชุดเดิม";
    check();runOnUiThread(()->{
     if(closed||cancelled||batchSnapshot!=snap||source!=src||snap.plan.useBackground&&backgroundMask!=bg){candidate.discard();return;}
     final boolean[] accepted={false};
     AlertDialog d=new AlertDialog.Builder(this).setTitle("ผลตรวจดีขึ้น · "+role).setMessage(candidate.report+"\nชุดเดิมยังอยู่จนกว่าจะยืนยัน · ต้องตรวจภาพทุก Layer อีกครั้ง")
      .setNegativeButton("เก็บชุดเดิม",null).setPositiveButton("ใช้ผลและตรวจภาพ",(dialog,v)->{
       if(!idle()||batchSnapshot!=snap||source!=src||snap.plan.useBackground&&backgroundMask!=bg)return;
       accepted[0]=true;clearBatch();batchSnapshot=candidate;batchReady=candidate.bundle;reviewBatchImages();
      }).create();
     d.setOnDismissListener(dialog->{if(!accepted[0])candidate.discard();});d.show();
    });offered=true;return "ทดลองซ่อมแล้ว · รอเลือกผล";
   }finally{if(!offered)candidate.discard();}
  });
 }
 private void batchReview(){
  if(batchSnapshot==null){status.setText("ยังไม่มีชุด AI ที่ตรวจได้");return;}
  final SamLayerBatch.Snapshot snapshot=batchSnapshot;
  new AlertDialog.Builder(this).setTitle("AI Layer · รายงานคุณภาพ").setMessage(snapshot.report+"\nต้องตรวจภาพจริง · คำเตือนไม่ใช่ผลยืนยันความผิดพลาด")
   .setNeutralButton("ส่งออกรายงาน JSON",(d,v)->{if(idle())createFile(EXPORT_LAYER_REVIEW,"application/json","SBR-layer-review.json");})
   .setNegativeButton("ปิด",null).setPositiveButton("นำเข้าแผนแก้ / เพิ่ม Layer",(d,v)->{if(idle())startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),IMPORT_REPAIR_PLAN);}).show();
 }
 private File recoveryRoot(){return new File(getFilesDir(),"layer-batch-recovery-v1");}
 private File extensionRecoveryRoot(){return new File(getFilesDir(),"layer-extension-recovery-v1");}
 private void batchRecovery(){
  new AlertDialog.Builder(this).setTitle("งานแยก Layer ที่บันทึกไว้").setItems(new String[]{"ทำต่อจากงานสร้างชุดใหม่","ทำต่อจากงานเพิ่ม Layer","ลบ Checkpoint สร้างชุดใหม่","ลบ Checkpoint เพิ่ม Layer"},(d,i)->{
   if(!idle())return;
   if(i<2)resumeLayerBatch(i==1);
   else{
    final File root=i==3?extensionRecoveryRoot():recoveryRoot();
    new AlertDialog.Builder(this).setTitle("ลบงานที่บันทึกไว้?").setMessage("ลบเฉพาะ Checkpoint ที่เลือก ไม่ลบชุดที่เปิดอยู่ โมเดล หรือโปรเจกต์ที่บันทึกแล้ว").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(dd,v)->{
     if(idle())job(DiagnosticLog.Event.LAYER_DELETE,"กำลังลบ Checkpoint",()->{LayerBatchCheckpoint.discard(root);return "ลบ Checkpoint แล้ว";});
    }).show();
   }
  }).setNegativeButton("ปิด",null).show();
 }
 private void resumeLayerBatch(boolean extension){
  if(source==null){status.setText("เปิดภาพเดิมและ Mask พื้นหลังเดิมก่อนทำต่อ");return;}
  final Bitmap src=source;final byte[] bg=backgroundMask;final SamLayerBatch.Snapshot prior=extension?batchSnapshot:null;
  final File root=extension?extensionRecoveryRoot():recoveryRoot();
  if(extension&&prior==null){status.setText("เปิดชุด Layer ต้นฉบับที่ตรงกันก่อนทำต่อ · หากเป็นงานสร้างชุดใหม่ให้กู้คืนชุดนั้นก่อน");return;}
  job(DiagnosticLog.Event.IMAGE_SAM,"กำลังตรวจงานเดิม",()->{
   if(!LayerBatchCheckpoint.exists(root))throw new IOException("ยังไม่มี Checkpoint");
   int w=src.getWidth(),h=src.getHeight();LayerPromptPlan plan=LayerBatchCheckpoint.readPlan(root,w,h);
   if(plan.needsHighResources()&&!IkiCreatorActivity.highResources(this))throw new IOException("RAM tier สูงไม่พร้อม");
   String image=LayerSourceIdentity.pixels(w,h,(y,row)->src.getPixels(row,0,w,0,y,w,1),()->closed||cancelled);
   String maskHash=LayerSourceIdentity.mask(w,h,plan.useBackground?bg:null,()->closed||cancelled);
   plan.bind(image,maskHash,prior==null?null:prior.bundleHash);
   if(extension&&(!plan.extensionOf(prior.plan,prior.bundleHash)||!prior.bundleHash.equals(MeshRevision.hashIkiSource(new FileInputStream(prior.bundle)))))throw new IOException("ชุดต้นฉบับไม่ตรง Checkpoint");
   runOnUiThread(()->{if(closed||cancelled||source!=src||backgroundMask!=bg||extension&&batchSnapshot!=prior)return;new AlertDialog.Builder(this).setTitle("ทำต่อจาก Checkpoint?").setMessage("ยืนยันภาพและแผนเดิมที่ตรง SHA-256 แล้ว · ใช้ PNG ที่บันทึกสำเร็จ และรันเฉพาะส่วนที่ยังไม่เสร็จ · ต้องตรวจภาพอีกครั้ง").setNegativeButton("ยกเลิก",null).setPositiveButton("ทำต่อ",(d,v)->{if(idle()&&source==src&&backgroundMask==bg&&(!extension||batchSnapshot==prior))runLayerBatch(src,plan,prior);}).show();});
   return "ตรวจงานเดิมแล้ว · ยืนยันเพื่อทำต่อ";
  });
 }
 private void importLayerPlan(Uri uri,boolean repair){
  if(source==null)return;
  final Bitmap src=source;final SamLayerBatch.Snapshot prior=repair?batchSnapshot:null;
  if(repair&&prior==null){status.setText("ยังไม่มีชุด AI สำหรับแก้");return;}
  job(DiagnosticLog.Event.IMAGE_SAM,"กำลังตรวจแผนเลเยอร์",()->{
   final LayerPromptPlan plan;try(InputStream in=getContentResolver().openInputStream(uri)){plan=LayerPromptPlan.read(in,src.getWidth(),src.getHeight(),ImageMaskEngine.highResolution(src.getWidth(),src.getHeight()));}
   if(plan.useBackground&&backgroundMask==null)throw new IOException("แผนต้องใช้ Mask พื้นหลัง แต่ยังไม่มี");
   if(plan.needsHighResources()&&!IkiCreatorActivity.highResources(this))throw new IOException("ชุดนี้ต้องใช้ RAM tier สูงของ Creator");
   int w=src.getWidth(),h=src.getHeight();plan.bind(LayerSourceIdentity.pixels(w,h,(y,row)->src.getPixels(row,0,w,0,y,w,1),()->closed||cancelled),LayerSourceIdentity.mask(w,h,plan.useBackground?backgroundMask:null,()->closed||cancelled),prior==null?null:prior.bundleHash);
   boolean extension=prior!=null&&plan.extensionOf(prior.plan,prior.bundleHash);
   StringBuilder roles=new StringBuilder();for(LayerPromptPlan.Layer l:plan.layers)roles.append(l.role).append(" · ").append(l.tags.length).append(" จุด\n");
   runOnUiThread(()->{if(closed||cancelled||source!=src)return;new AlertDialog.Builder(this).setTitle("ตรวจแผน AI ก่อนเริ่ม").setMessage("ยืนยันว่าแผนสร้างจากภาพนี้ ("+plan.width+" × "+plan.height+")\n"+roles+(extension?"\nเพิ่มเฉพาะ Layer ใหม่ · ใช้ PNG เดิมที่ตรวจ SHA แล้ว":"")+"\nชื่อชิ้นส่วนมาจากแผน ไม่ใช่ AI จำแนกเอง · ผลอาจซ้อนกันและไม่เติมส่วนถูกบัง")
    .setNegativeButton("ยกเลิก",null).setPositiveButton("เริ่มแยก",(d,v)->{if(!idle()||source!=src||prior!=null&&batchSnapshot!=prior)return;runLayerBatch(src,plan,prior);}).show();});
   return "ตรวจโครงสร้างแผนแล้ว · ยืนยันก่อนเริ่ม";
  });
 }
 private void runLayerBatch(Bitmap src,LayerPromptPlan plan,SamLayerBatch.Snapshot prior){
  final byte[] bg=backgroundMask;final File dir=work;
  job(DiagnosticLog.Event.IMAGE_SAM,"กำลังแยกชุดเลเยอร์ AI",()->{
   SamLayerBatch.Snapshot next=SamLayerBatch.run(this,src,bg,plan,samCache,dir,prior,()->closed||cancelled,this::aiProgress);
   runOnUiThread(()->{if(closed||cancelled||source!=src||backgroundMask!=bg||prior!=null&&batchSnapshot!=prior){next.discard();return;}clearBatch();batchSnapshot=next;batchReady=next.bundle;});
   return "สร้างชุด AI "+plan.layers.size()+" เลเยอร์แล้ว · เปิดรายงานและตรวจภาพ";
  });
 }
 private void runSam(){
  if(source==null||!legacyPromptLabels.contains(1f)){status.setText("นำเข้าภาพและแตะจุด + ก่อน");return;}
  final Bitmap src=source;final byte[] base=backgroundMask;final float[] xy=floats(legacyPromptPoints),tags=floats(legacyPromptLabels);final long ticket=samCache.ticket();
  invalidateResult();
  job(DiagnosticLog.Event.IMAGE_SAM,"MobileSAM",()->{
   editorMemory(src.getWidth(),src.getHeight(),false);
   boolean high=ImageMaskEngine.highResolution(src.getWidth(),src.getHeight());
   byte[] a=SamMaskInference.run(this,src,xy,tags,samCache,ticket,()->closed||cancelled,msg->runOnUiThread(()->{if(!closed&&!cancelled)status.setText(msg);}),high);
   if(base!=null)ImageMaskEngine.intersect(a,base,()->closed||cancelled);
   return applyMask(src,a,high?"MobileSAM · Mask ขยายจาก 2048 · สีต้นฉบับ":"MobileSAM");
  });
 }
 private void render(){if(source==null||points.size()<6){status.setText("เลือกภาพและแตะอย่างน้อย 3 จุด");return;}
  final Bitmap src=source;final byte[] base=backgroundMask;float[] xy=new float[points.size()];for(int i=0;i<xy.length;i++)xy[i]=points.get(i);boolean inv=invert.isChecked();int blur=feather.getProgress();invalidateResult();
  job(DiagnosticLog.Event.IMAGE_POLYGON,"กำลังสร้าง Mask",()->{editorMemory(src.getWidth(),src.getHeight(),false);byte[] a=ImageMaskEngine.polygon(src.getWidth(),src.getHeight(),xy,inv,blur,()->cancelled||closed);
   if(base!=null)ImageMaskEngine.intersect(a,base,()->cancelled||closed);
   return applyMask(src,a,base==null?"Polygon":"Mask + Polygon");
  });
 }
 private String applyMask(Bitmap src,byte[] a,String mode)throws Exception{
   int w=src.getWidth(),h=src.getHeight();editorMemory(w,h,false);if(a.length!=ImageMaskEngine.editorCount(w,h))throw new IOException("ขนาด Mask ไม่ตรง");
   Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);boolean delivered=false,nonempty=false,transparent=false;
   try{int[] row=new int[w];for(int y=0;y<h;y++){check();src.getPixels(row,0,w,0,y,w,1);ImageMaskEngine.applyRow(row,a,y*w,w);for(int px:row){nonempty|=(px>>>24)>0;transparent|=(px>>>24)<255;}out.setPixels(row,0,w,0,y,w,1);}
    if(!nonempty)throw new IOException("ผลลัพธ์ไม่มีพิกเซลที่มองเห็น");check();final boolean hasAlpha=transparent;
    runOnUiThread(()->{if(closed||cancelled){out.recycle();return;}invalidateResult();result=out;mask=a;showResult=true;updateImageUsage();canvas.invalidate();});delivered=true;
    return hasAlpha?mode+" · สร้าง PNG โปร่งใสแล้ว":"ผลลัพธ์ทึบทั้งภาพ · ตรวจภาพและ Mask";
   }finally{if(!delivered)out.recycle();}
 }
 private void exportRequest(int req,String filename){if(result==null||mask==null){status.setText("สร้าง Mask ก่อนส่งออก");return;}createFile(req,"image/png",filename);}
 private void createFile(int req,String mime,String filename){startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,filename),req);}
 private void saveLayer(){if(!aiSizeReady())return;if(inpaintResult){status.setText("ใช้ผลเติมภาพเป็นภาพทำงาน แล้วแยกชิ้นส่วนก่อนเก็บเลเยอร์");return;}if(result==null){status.setText("สร้าง Mask ก่อนเก็บเลเยอร์");return;}String k=AlignedRigSource.ORDER[kind.getSelectedItemPosition()];File dest=new File(work,k+".png");if(dest.exists())new AlertDialog.Builder(this).setTitle("แทนที่ "+k+" ในชุดชั่วคราว?").setNegativeButton("ยกเลิก",null).setPositiveButton("แทนที่",(d,w)->save(k)).show();else save(k);}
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
 private void openIkiEditor(){if(!aiSizeReady())return;
  if(!idle()||readyZip==null||!readyZip.isFile()){status.setText("ตรวจชุดเลเยอร์ก่อนสร้าง SBR Mesh V3");return;}
  final File sourceZip=readyZip;
  job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังเตรียมชุดเลเยอร์ Iki",()->{
   File target=new File(getCacheDir(),"iki-aligned-handoff.json"),temp=File.createTempFile("iki-handoff-",".tmp",getCacheDir());
   try{
    Map<String,byte[]> layers=AlignedRigSource.read(new FileInputStream(sourceZip));
    org.json.JSONArray list=new org.json.JSONArray();
    for(String kind:AlignedRigSource.ORDER){
     check();byte[] png=layers.get(kind);if(png==null)continue;
     // Accessory and neck cannot be auto-merged without a user decision. Reject rather than drop.
     String role=IkiPsdRoles.role(kind);
     if(kind.equals("neck")||kind.equals("accessory"))throw new IOException("แยก neck/accessory ไว้ใน SBR Mesh หรือรวมกับ body/hair ด้วยตนเองก่อนส่ง Iki");
     list.put(new org.json.JSONObject().put("name",role+".png").put("png",java.util.Base64.getEncoder().encodeToString(png)));
    }
    byte[] data=new org.json.JSONObject().put("format","sbrlayers/1").put("layers",list).put("warnings",new org.json.JSONArray()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    if(data.length>IkiPsdImport.MAX_BUNDLE)throw new IOException("Iki layer bundle size");
    try(FileOutputStream out=new FileOutputStream(temp)){out.write(data);out.getFD().sync();}
    check();Files.move(temp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    runOnUiThread(()->{if(closed||cancelled||isFinishing()){target.delete();return;}try{startActivity(new Intent(this,IkiCreatorActivity.class).putExtra("local_iki_handoff",true));}catch(Exception e){target.delete();status.setText("เปิด SBR Creator ไม่สำเร็จ");}});
    return "ส่งชุดเลเยอร์ไป SBR Creator แล้ว";
   }finally{temp.delete();}
  });
 }
 private void prepareZip(){if(!aiSizeReady())return;readyZip=null;job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังตรวจชุดเลเยอร์ด้วย Creator",()->{
  for(String k:AlignedRigSource.REQUIRED)if(!new File(work,k+".png").isFile())throw new IOException("ขาด "+k);
  File zip=new File(work,"aligned.zip");boolean ready=false;
  try{
   try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(zip))){byte[] b=new byte[65536];for(String k:AlignedRigSource.ORDER){File f=new File(work,k+".png");if(!f.isFile())continue;check();out.putNextEntry(new ZipEntry(k+".png"));try(InputStream in=new FileInputStream(f)){int n;while((n=in.read(b))!=-1){check();out.write(b,0,n);}}out.closeEntry();}}
   ArrayList<org.json.JSONObject> layers=new ArrayList<>();ArrayList<Bitmap> textures=new ArrayList<>();
   try{AlignedRigImport.prepare(new FileInputStream(zip),layers,textures);}finally{for(Bitmap b:textures)b.recycle();}
   check();ready=true;runOnUiThread(()->{if(closed)return;readyZip=zip;});return "ผ่านการตรวจ Creator/MeshPack · กดส่งออก ZIP เพื่อบันทึก";
  }finally{if(!ready)zip.delete();}
 });}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(SbrApplication.recoveryBlocked()||isFinishing()||closed||!AvatarService.editorActive(this))return;
  if(req==GUIDED_CREATOR){
   final String token=guidedToken,expected=guidedSource;guidedToken=null;guidedSource=null;
   if(token!=null)try{CreatorBatchHandoff.file(getCacheDir(),token).delete();}catch(IOException ignored){}
   if(res!=RESULT_OK||data==null){status.setText("กลับจาก Creator · ยังไม่มีผลบันทึกที่ยืนยันได้");return;}
   final String model=data.getStringExtra("model"),hash=data.getStringExtra(CreatorBatchHandoff.MODEL_HASH);
   if(!idle())return;
   job(DiagnosticLog.Event.LAYER_VALIDATE,"กำลังตรวจโมเดลที่บันทึก",()->{
    CreatorBatchHandoff.requireReceipt(token,expected,data.getStringExtra(CreatorBatchHandoff.TOKEN),data.getStringExtra(CreatorBatchHandoff.SOURCE),hash);
    CreatorBatchHandoff.requireSource(expected,ModelLibrary.ikiSourceHash(this,model));
    if(!hash.equals(ModelLibrary.runtimeRightsHash(this,model))||!hash.equals(MeshRevision.hashIkiFile(ModelLibrary.ikiFile(this,model))))throw new IOException("Model receipt hash mismatch");
    check();runOnUiThread(()->{if(!closed&&!cancelled){guidedModel=model;guidedModelHash=hash;}});
    return "สร้างและบันทึกโมเดลแล้ว · ตรวจต้นฉบับและ SHA-256 ตรงกัน";
   });return;
  }
  if(res!=RESULT_OK||data==null||data.getData()==null||busy)return;Uri uri=data.getData();
  if(req==PICK){load(uri);return;}
  if(req==IMPORT_DEPTH_MODEL){importPinned(uri,PinnedSamModels.Kind.DEPTH);return;}
  if(req==IMPORT_DEPTH){confirmDepth(uri);return;}
  if(req==IMPORT_SEMANTIC_MODEL){importPinned(uri,PinnedSamModels.Kind.SEMANTIC);return;}
  if(req==IMPORT_SEMANTIC){confirmSemantic(uri);return;}
  if(req==EXPORT_FACE_HINTS){final String json=faceHints;final Bitmap src=source;if(json==null||src==null)return;job(DiagnosticLog.Event.EXPORT_ZIP,"กำลังส่งออกจุดใบหน้า",()->{String sha=LayerSourceIdentity.pixels(src.getWidth(),src.getHeight(),(y,row)->src.getPixels(row,0,row.length,0,y,row.length,1),()->closed||cancelled);if(!sha.equals(new org.json.JSONObject(json).getString("source_sha256")))throw new IOException("Face hint source changed");check();try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("เปิดปลายทางไม่ได้");out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));}return "ส่งออกจุดใบหน้าแล้ว";});return;}
  if(req==EXPORT_STRUCTURE){if(batchSnapshot==null)return;job(DiagnosticLog.Event.EXPORT_ZIP,"กำลังส่งออกรายงานโครงสร้าง",()->{String json=structureJson().toString();check();try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("เปิดปลายทางไม่ได้");out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));}return "ส่งออกรายงานโครงสร้างแล้ว";});return;}
  if(req==IMPORT_LAYER_PLAN||req==IMPORT_REPAIR_PLAN){importLayerPlan(uri,req==IMPORT_REPAIR_PLAN);return;}
  if(req==EXPORT_LAYER_IDENTITY||req==EXPORT_LAYER_REGISTRATION){exportAgentJson(uri,req==EXPORT_LAYER_IDENTITY);return;}
  if(req==EXPORT_LAYER_REVIEW){final SamLayerBatch.Snapshot s=batchSnapshot;if(s==null)return;job(DiagnosticLog.Event.EXPORT_ZIP,"กำลังส่งออกรายงาน",()->{check();try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("เปิดปลายทางไม่ได้");out.write(s.reportJson.getBytes(java.nio.charset.StandardCharsets.UTF_8));}return "ส่งออกรายงาน JSON แล้ว";});return;}
  if(req==EXPORT_LAYER_BATCH){final File file=batchReady;if(file==null||!file.isFile())return;job(DiagnosticLog.Event.EXPORT_ZIP,"กำลังส่งออกชุด AI",()->{try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("เปิดปลายทางไม่ได้");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){check();out.write(b,0,n);}}return "ส่งออกชุด AI แล้ว";});return;}
  if(req>=IMPORT_SAM_ENCODER&&req<=IMPORT_MIGAN){importPinned(uri,PinnedSamModels.Kind.values()[req-IMPORT_SAM_ENCODER]);return;}
  if(req==IMPORT_GRAY_MASK||req==IMPORT_ALPHA_MASK){importMask(uri,req==IMPORT_ALPHA_MASK);return;}
  if(req==ZIP){final File zip=readyZip;readyZip=null;if(zip==null||!zip.isFile())return;job(DiagnosticLog.Event.EXPORT_ZIP,"กำลังส่งออก ZIP",()->{try(InputStream in=new FileInputStream(zip);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("เปิดปลายทางไม่ได้");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){check();out.write(b,0,n);}}finally{zip.delete();}return "ส่งออก ZIP แล้ว · นำเข้าใน Creator > ZIP layers";});return;}
  if((req==PNG||req==MASK)&&result!=null&&mask!=null){final Bitmap bitmap=result;final byte[] alpha=mask;
   job(DiagnosticLog.Event.EXPORT_PNG,"กำลังส่งออก PNG",()->{Bitmap output=bitmap;try{
    if(req==MASK){int w=bitmap.getWidth(),h=bitmap.getHeight();editorMemory(w,h,false);output=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);int[] row=new int[w];for(int y=0;y<h;y++){check();ImageMaskEngine.maskRow(row,alpha,y*w,w);output.setPixels(row,0,w,0,y,w,1);}}
    check();try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null||!output.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("ส่งออก PNG ไม่สำเร็จ");}return "ส่งออก PNG แล้ว";
   }finally{if(output!=bitmap)output.recycle();}});
  }
 }
 @Override protected void onStop(){super.onStop();samCache.clear();semanticCache.clear();if(busy)cancelled=true;}
 @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW){samCache.clear();semanticCache.clear();}}
 @Override public void onLowMemory(){super.onLowMemory();samCache.clear();semanticCache.clear();}
 @Override public void onBackPressed(){if(isFinishing()||SbrApplication.recoveryBlocked()){super.onBackPressed();return;}if(busy){cancelled=true;status.setText("กำลังยกเลิกงาน");return;}new AlertDialog.Builder(this).setTitle("ออกจาก Image Editor?").setMessage("การแก้ไขหลังบันทึกล่าสุดจะหาย · โปรเจกต์ที่บันทึกและไฟล์ส่งออกแล้วไม่ถูกลบ").setNegativeButton("อยู่ต่อ",null).setPositiveButton("ออก",(d,w)->super.onBackPressed()).show();}
 @Override protected void onDestroy(){closed=true;cancelled=true;samCache.clear();semanticCache.clear();final File dir=work;final Bitmap a=source,b=result,c=originalSource;source=result=originalSource=null;mask=backgroundMask=null;worker.execute(()->{try{if(a!=null)a.recycle();if(b!=null&&b!=a)b.recycle();if(c!=null&&c!=a&&c!=b)c.recycle();if(dir!=null){File[] fs=dir.listFiles();if(fs!=null)for(File f:fs)f.delete();dir.delete();}}finally{try{if(editorMemory!=null)editorMemory.mark(DiagnosticStore.MemoryPhase.AFTER);}finally{runOnUiThread(()->AvatarService.leaveEditor(this));}}});worker.shutdown();super.onDestroy();}
 private final class CutView extends View{
  final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);final RectF area=new RectF();float downX,downY,lastX,lastY,lastFocusX,lastFocusY;boolean tap,multi,dragging;
  final ScaleGestureDetector pinch;
  CutView(){super(ImageCutoutActivity.this);setContentDescription("พื้นที่เลือกจุดและซูมภาพ");pinch=new ScaleGestureDetector(ImageCutoutActivity.this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){public boolean onScale(ScaleGestureDetector d){viewport.zoomAt(d.getScaleFactor(),d.getFocusX(),d.getFocusY());updateZoom();invalidate();return true;}});pinch.setQuickScaleEnabled(false);}
  void layoutImage(){if(source!=null){viewport.layout(getWidth(),getHeight(),source.getWidth(),source.getHeight());area.set(viewport.left,viewport.top,viewport.left+viewport.width,viewport.top+viewport.height);}}
  void zoomBy(float factor){if(source==null)return;layoutImage();viewport.zoomAt(factor,getWidth()/2f,getHeight()/2f);updateZoom();invalidate();}
  @Override protected void onDraw(Canvas c){super.onDraw(c);c.drawColor(StudioLayout.RAIL);Bitmap b=showResult&&result!=null?result:source;if(b==null)return;
   layoutImage();float scale=viewport.scale;
   int save=c.save();c.clipRect(area);int step=Math.max(1,dp(12));for(int y=Math.max(0,(int)area.top);y<Math.min(getHeight(),area.bottom);y+=step)for(int x=Math.max(0,(int)area.left);x<Math.min(getWidth(),area.right);x+=step){paint.setColor(((x/step+y/step)&1)==0?0xffffffff:0xffdcd9e3);c.drawRect(x,y,x+step,y+step,paint);}
   paint.setColor(0xffffffff);paint.setFilterBitmap(!pixelInspect);c.drawBitmap(b,null,area,paint);paint.setFilterBitmap(true);
   updateZoom();
   if(pointMode==0&&!showResult&&points.size()>=2){Path path=new Path();path.moveTo(area.left+points.get(0)*scale,area.top+points.get(1)*scale);for(int i=2;i<points.size();i+=2)path.lineTo(area.left+points.get(i)*scale,area.top+points.get(i+1)*scale);if(points.size()>=6)path.close();paint.setColor(0xff8b50e5);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));c.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);for(int i=0;i<points.size();i+=2)c.drawCircle(area.left+points.get(i)*scale,area.top+points.get(i+1)*scale,dp(3),paint);}
   if(pointMode!=0&&!showResult)for(int i=0;i<legacyPromptLabels.size();i++){float x=area.left+legacyPromptPoints.get(2*i)*scale,y=area.top+legacyPromptPoints.get(2*i+1)*scale;paint.setColor(legacyPromptLabels.get(i)==1f?0xff168b60:0xffd04a52);c.drawCircle(x,y,dp(7),paint);paint.setColor(Color.WHITE);paint.setStrokeWidth(dp(2));c.drawLine(x-dp(4),y,x+dp(4),y,paint);if(legacyPromptLabels.get(i)==1f)c.drawLine(x,y-dp(4),x,y+dp(4),paint);}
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
     else if(pointMode!=0&&legacyPromptLabels.size()<SamMaskMath.MAX_POINTS){legacyPromptPoints.add(x);legacyPromptPoints.add(y);legacyPromptLabels.add(pointMode==1?1f:0f);invalidateResult();status.setText("จุด MobileSAM "+legacyPromptLabels.size()+" / "+SamMaskMath.MAX_POINTS);}
     performClick();
    }tap=false;multi=false;dragging=false;
   }
   return true;
  }
  @Override public boolean performClick(){super.performClick();return true;}
 }
}
