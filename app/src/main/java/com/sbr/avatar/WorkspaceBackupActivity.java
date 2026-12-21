package com.sbr.avatar;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Owner initiated SAF export and verification. Restore is explicit and never overwrites existing files. */
public final class WorkspaceBackupActivity extends Activity {
 private static final int EXPORT=181,VERIFY=182,RESTORE=183;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private volatile boolean closed,cancelled;private boolean busy;private TextView status,storage;private Button export,verify,restore,cancel,refreshStorage;private boolean scanning;
 private boolean idle(){return !HubQueueService.running&&!AvatarService.running&&!AvatarService.streamFinalizing&&!BackgroundVoiceService.busy;}
 private int dp(int n){return StudioStyle.dp(this,n);}
 private void text(LinearLayout l,String value,int size){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(StudioLayout.INK);if(size>=23)StudioStyle.title(t);t.setPadding(0,dp(6),0,dp(12));l.addView(t);}
 private Button button(LinearLayout l,String label,boolean primary,Runnable action){Button b=new Button(this);b.setText(label);StudioStyle.button(b,primary);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);l.addView(b,lp);b.setOnClickListener(v->action.run());return b;}
 @Override public void onCreate(Bundle b){super.onCreate(b);if(SbrApplication.redirectIfRecovery(this))return;getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
  ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(18),dp(14),dp(18),dp(18));root.setBackgroundColor(StudioLayout.BG);scroll.setFillViewport(true);scroll.addView(root);StudioStyle.content(this,scroll,false);
  text(root,"Storage & Backup",24);
  text(root,"พื้นที่ไฟล์ในเครื่อง",14);
  storage=new TextView(this);storage.setText("ยังไม่ได้ตรวจพื้นที่");StudioStyle.status(storage);root.addView(storage);
  refreshStorage=button(root,"ตรวจพื้นที่ในเครื่อง",false,()->scanStorage());text(root,"สำรองโมเดล โปรเจกต์ และประวัติ",14);
  if(BuildConfig.IKI_CREATOR_ENABLED)text(root,"รวม Iki Rig Draft และ Layer ต้นฉบับที่อ้างอิง",14);
  text(root,"ZIP ไม่เข้ารหัส · ไม่เขียนทับข้อมูลเดิม",14);
  button(root,"รายละเอียด Backup",false,()->new AlertDialog.Builder(this).setTitle("Workspace Backup").setMessage("ตรวจ SHA-256 และโครงสร้างก่อนกู้คืน แล้วเปิดโมเดลตรวจอีกครั้ง\nไม่รวมข้อมูลจับคู่ Token กุญแจ แพ็กเสียง หรือ Checkpoint แยก Layer\nใช้ไฟล์ของตนเองและเก็บในพื้นที่ที่ควบคุมได้").setPositiveButton("ปิด",null).show());
  status=new TextView(this);status.setText("พร้อม");StudioStyle.status(status);root.addView(status);
  export=button(root,"สร้างไฟล์สำรอง ZIP",true,()->choose(EXPORT));
  verify=button(root,"ตรวจสอบไฟล์สำรอง",false,()->choose(VERIFY));
  restore=button(root,"กู้คืนจาก ZIP",false,()->new AlertDialog.Builder(this).setTitle("กู้คืน Workspace").setMessage("นำเข้าโมเดลและโปรเจกต์ที่ตรวจสอบแล้ว โดยข้ามชื่อซ้ำ ไม่กู้คืน Token การจับคู่หรือการตั้งค่า กรุณาใช้ไฟล์ของคุณเองและยืนยันสิทธิ์เดิม").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือก ZIP",(d,n)->choose(RESTORE)).show());
  cancel=button(root,"ยกเลิกงาน",false,()->cancelled=true);cancel.setEnabled(false);
  button(root,"กลับ",false,this::onBackPressed);
  scanStorage();
 }
 private String size(long bytes){return String.format(java.util.Locale.ROOT,"%.2f MiB",bytes/1048576.0);}
 private void scanStorage(){
  if(closed||busy||scanning)return;
  scanning=true;refreshStorage.setEnabled(false);storage.setText("กำลังตรวจพื้นที่ในเครื่อง");
  worker.execute(()->{String result;
   try{
    LocalStorageInventory.Snapshot s=LocalStorageInventory.scan(getFilesDir(),()->closed);
    String[] labels={"โมเดล","โปรเจกต์ภาพ / Revision","Rig Draft / Revision","Inbox รับส่งไฟล์","Diagnostics","Texture V2 / Revision","Layer ต้นฉบับ Iki","Iki Rig Draft","Checkpoint สร้าง Layer","Checkpoint เพิ่ม Layer"};
    StringBuilder summary=new StringBuilder("พื้นที่ว่างบนอุปกรณ์: ").append(size(s.free));
    for(int i=0;i<labels.length;i++)summary.append("\n").append(labels[i]).append(": ").append(s.complete[i]?"":"อย่างน้อย ").append(size(s.bytes[i])).append(s.complete[i]?"":" (ตรวจไม่ครบ)");
    result=summary.append("\nข้อมูล ณ เวลาตรวจ · ไม่รวมโฟลเดอร์อื่นและพื้นที่ Cloud").toString();
   }catch(Exception e){result="ตรวจพื้นที่ไม่ได้ · ลองอีกครั้ง";}
   final String value=result;runOnUiThread(()->{if(!closed){scanning=false;storage.setText(value);refreshStorage.setEnabled(!busy);}});
  });
 }
 private void choose(int request){if(busy)return;if(request!=VERIFY&&!idle()){status.setText("หยุด Connect, Studio และเสียง AI ก่อนสำรองหรือกู้คืน");return;}
  try{Intent i=new Intent(request==EXPORT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(request==EXPORT?"application/zip":"*/*");if(request==EXPORT)i.putExtra(Intent.EXTRA_TITLE,"SBR-workspace-"+System.currentTimeMillis()+".zip");startActivityForResult(i,request);}catch(Exception e){status.setText("เปิดตัวเลือกไฟล์ไม่ได้");}
 }
 private ArrayList<WorkspaceBackup.Item> items()throws Exception{
  ArrayList<WorkspaceBackup.Item> result=new ArrayList<>(WorkspaceBackup.collect(getFilesDir()));JSONObject rights=new JSONObject(),revisions=new JSONObject();
  Set<String> visible=new HashSet<>(ModelLibrary.ids(this));result.removeIf(i->i.name.startsWith("models/")&&!visible.contains(i.name.substring(7)));
  for(WorkspaceBackup.Item i:result)if(i.name.startsWith("models/")){String id=i.name.substring(7);rights.put(id,ModelLibrary.rights(this,id));revisions.put(id,ModelLibrary.revisionInfo(this,id));}
  Set<String> sourceHashes=new TreeSet<>();
  for(String id:visible)if(ModelLibrary.iki(id)){String hash=ModelLibrary.ikiSourceHash(this,id);if(hash!=null)sourceHashes.add(hash);}
  File draftRoot=new File(getFilesDir(),"iki-rig-draft-v1");IkiDraftStore draftStore=new IkiDraftStore(draftRoot);
  if(draftStore.exists()){
   IkiDraftStore.Draft draft=draftStore.open();
   if(draft.parent!=null&&(!visible.contains(draft.parent)||!draft.parentHash.equals(ModelLibrary.runtimeRightsHash(this,draft.parent))||!draft.parentHash.equals(MeshRevision.hashIkiFile(ModelLibrary.ikiFile(this,draft.parent)))))throw new IOException("Draft parent unavailable");
   try(IkiSplitModel checked=IkiSplitModel.open(draft.file,()->closed||cancelled)){}
   result.add(new WorkspaceBackup.Item("iki-rig-draft-v1/current",new File(draftRoot,"current")));
   result.add(new WorkspaceBackup.Item("iki-rig-draft-v1/"+draft.file.getName(),draft.file));
   if(draft.source!=null)sourceHashes.add(draft.source);
  }
  for(String hash:sourceHashes){File source=IkiLayerBundle.verified(new File(getFilesDir(),"iki-source-v1"),hash);result.add(new WorkspaceBackup.Item("iki-source-v1/"+hash+".json",source));}
  JSONObject metadata=new JSONObject().put("rights",rights).put("revisions",revisions);
  JSONObject settings=new JSONObject(),panels=new JSONObject();SharedPreferences a=getSharedPreferences("avatar",MODE_PRIVATE),p=getSharedPreferences("workspace_panels_v1",MODE_PRIVATE);
  Set<String> keys=new HashSet<>(Arrays.asList("performanceProfile","physics","body","hands","lipSensitivity","head","eye","trackingQualityRC9","adaptiveMeshV3","adaptivePerformanceV37","size","corner","smartBounds","locked","studioRailCollapsed","streamAspect","streamQuality","streamFrame","streamTracking","streamKey","streamCorner","streamSize","streamAudioMode","streamVoicePitch","streamMicGain","streamNoise","voiceComputeProfile","streamVoiceDuration"));
  for(Map.Entry<String,?> e:a.getAll().entrySet())if(keys.contains(e.getKey())&&(e.getValue() instanceof Number||e.getValue() instanceof Boolean))settings.put(e.getKey(),e.getValue());
  for(Map.Entry<String,?> e:p.getAll().entrySet())if(e.getKey().matches("(model|image|live)\\.(layers|tools|layersPercent|toolsPercent|hideLayers|hideTools)")&&(e.getValue() instanceof Number||e.getValue() instanceof Boolean))panels.put(e.getKey(),e.getValue());
  result.add(new WorkspaceBackup.Item("model-metadata.json",metadata.toString().getBytes(StandardCharsets.UTF_8)));
  result.add(new WorkspaceBackup.Item("workspace-settings.json",new JSONObject().put("version",BuildConfig.VERSION_NAME).put("avatar",settings).put("panels",panels).toString().getBytes(StandardCharsets.UTF_8)));return result;
 }
 @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(SbrApplication.recoveryBlocked()||isFinishing())return;if(busy||result!=RESULT_OK||data==null||data.getData()==null||(req!=EXPORT&&req!=VERIFY&&req!=RESTORE))return;if(req!=VERIFY&&!idle()){status.setText("หยุดเซสชันก่อนสำรองหรือกู้คืน");return;}Uri uri=data.getData();busy=true;cancelled=false;refreshStorage.setEnabled(false);export.setEnabled(false);verify.setEnabled(false);restore.setEnabled(false);cancel.setEnabled(true);status.setText(req==EXPORT?"กำลังสำรองข้อมูล":req==RESTORE?"กำลังกู้คืน Workspace":"กำลังตรวจสอบ SHA-256");
  worker.execute(()->{String message;try{
   if(req==EXPORT){ArrayList<WorkspaceBackup.Item> list=items();long size=WorkspaceBackup.estimate(list);try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();WorkspaceBackup.write(out,list,()->closed||cancelled||!idle());}
    message="สำรองแล้ว "+list.size()+" รายการ · "+(size/1048576)+" MiB ก่อนบีบอัด · กดตรวจสอบไฟล์สำรองอีกครั้ง";
   }else if(req==RESTORE){try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException();WorkspaceRestore.Result restored=WorkspaceRestore.restore(this,in,()->closed||cancelled||!idle());message="กู้คืนโมเดล "+restored.models+" · โปรเจกต์ "+restored.projects+" · Iki Rig Draft "+restored.drafts+" · ข้ามรายการซ้ำ "+restored.skipped+" · ไม่กู้คืนการตั้งค่าหรือการจับคู่";}}
   else{try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException();int n=WorkspaceBackup.verify(in,()->closed||cancelled);message="ตรวจ SHA-256 ผ่าน "+n+" รายการ · ยังไม่ใช่การทดสอบกู้คืน";}}
  }catch(Exception e){message=cancelled?"ยกเลิกแล้ว · หากเป็นไฟล์ส่งออกอาจไม่สมบูรณ์":"ไม่สำเร็จ · ตรวจพื้นที่และไฟล์อีกครั้ง · อย่าใช้ไฟล์ที่ยังไม่ผ่านการตรวจ";}
  final String msg=message;runOnUiThread(()->{if(!closed){if(SbrApplication.redirectIfRecovery(this))return;busy=false;export.setEnabled(true);verify.setEnabled(true);restore.setEnabled(true);cancel.setEnabled(false);status.setText(msg);refreshStorage.setEnabled(!scanning);scanStorage();}});});
 }
 @Override public void onBackPressed(){if(busy){new AlertDialog.Builder(this).setMessage("ยกเลิกงานปัจจุบัน?").setNegativeButton("ทำต่อ",null).setPositiveButton("ยกเลิก",(d,n)->cancelled=true).show();return;}super.onBackPressed();}
 @Override protected void onDestroy(){closed=true;cancelled=true;worker.shutdownNow();super.onDestroy();}
}
