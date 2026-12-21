package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Explicit local read-only replay of retained Draft revisions; no camera, mic, or Hub requests. */
public final class ReplayActivity extends Activity {
 private static final int SAVE_MP4=93;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private volatile boolean visible,closed;private volatile long epoch,copyEpoch;
 private boolean busy,choosingFile,copying;private File prepared;
 private CreatorProjectStore store;private HubPosePreview renderer;
 private TextView title,state;private ImageView image;private Bitmap displayed;private Button choose,prev,next,play,export,cancel,clearHistory;
 private String requestedProject,project="";private long[] revisions=new long[0];private int selected;
 private int dp(int n){return StudioStyle.dp(this,n);}
 private boolean idle(){return !HubQueueService.running&&!AvatarService.running&&!AvatarService.streamFinalizing&&!BackgroundVoiceService.busy;}
 private boolean allowed(long ticket){PowerManager pm=getSystemService(PowerManager.class);return !closed&&visible&&epoch==ticket&&idle()&&(pm==null||pm.getCurrentThermalStatus()<PowerManager.THERMAL_STATUS_SEVERE);}
 @Override public void onCreate(Bundle b){super.onCreate(b);if(SbrApplication.redirectIfRecovery(this))return;getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  if(!idle()){Toast.makeText(this,"ปิด Connect และ Studio ก่อนเปิด Replay",Toast.LENGTH_LONG).show();finish();return;}
  store=new CreatorProjectStore(new File(getFilesDir(),"rig-drafts-v1"),RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);requestedProject=getIntent().getStringExtra("project_id");
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setBackgroundColor(StudioLayout.DARK_BG);
  title=label("Replay · Revision Timeline",20);root.addView(title);state=label("เลือกโปรเจกต์ในเครื่อง",13);root.addView(state);
  choose=button("เลือกโปรเจกต์",this::chooseProject);root.addView(choose);
  FrameLayout canvas=new FrameLayout(this);canvas.setBackground(StudioStyle.shape(this,0xff191625,12,0xff41354f));root.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));
  image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);canvas.addView(image,new FrameLayout.LayoutParams(-1,-1));
  FrameLayout host=new FrameLayout(this);host.setVisibility(View.GONE);int w=Math.min(480,getResources().getDisplayMetrics().widthPixels),h=Math.min(640,getResources().getDisplayMetrics().heightPixels/2);FrameLayout.LayoutParams hp=new FrameLayout.LayoutParams(w,h,Gravity.CENTER);canvas.addView(host,hp);renderer=new HubPosePreview(this,host);
  LinearLayout nav=new LinearLayout(this);prev=button("ก่อนหน้า",()->showRevision(selected-1));next=button("ถัดไป",()->showRevision(selected+1));play=button("เล่นย้อนหลัง",this::play);for(Button v:new Button[]{prev,next,play})nav.addView(v,new LinearLayout.LayoutParams(0,-2,1));root.addView(nav);
  clearHistory=button("ล้างเฉพาะภาพประวัติ",this::confirmClearHistory);root.addView(clearHistory);
  export=button("ส่งออก Time-lapse MP4",this::exportVideo);StudioStyle.darkButton(export,true);root.addView(export);cancel=button("ยกเลิกงาน",()->{epoch++;copyEpoch++;state.setText("กำลังหยุดงาน…");});root.addView(cancel);
  Button back=button("กลับ",this::finish);root.addView(back);StudioStyle.content(this,root,true);controls();
 }
 private TextView label(String s,int size){TextView t=new TextView(this);t.setTextColor(StudioLayout.DARK_TEXT);t.setTextSize(size);t.setText(s);t.setPadding(0,dp(3),0,dp(3));return t;}
 private Button button(String text,Runnable run){Button b=new Button(this);b.setText(text);StudioStyle.darkButton(b,false);b.setOnClickListener(v->run.run());return b;}
 private void controls(){if(choose==null)return;boolean ready=!busy&&!choosingFile&&visible&&idle();choose.setEnabled(ready);prev.setEnabled(ready&&selected>0);next.setEnabled(ready&&selected+1<revisions.length);play.setEnabled(ready&&revisions.length>=2);export.setEnabled(ready&&revisions.length>=2);cancel.setEnabled(busy&&!choosingFile);clearHistory.setEnabled(ready&&!project.isEmpty());}
 @Override protected void onResume(){super.onResume();visible=true;if(renderer!=null)renderer.attachLocal();controls();if(ProjectSelection.valid(requestedProject)){String id=requestedProject;requestedProject=null;loadProject(id);}}
 @Override protected void onPause(){visible=false;epoch++;if(renderer!=null)renderer.detach();super.onPause();}
 @Override protected void onDestroy(){closed=true;visible=false;epoch++;copyEpoch++;if(renderer!=null)renderer.detach();worker.shutdownNow();replaceImage(null);if(prepared!=null)prepared.delete();super.onDestroy();}
 private long begin(String message){busy=true;long t=++epoch;state.setText(message);controls();return t;}
 private void finishJob(long ticket,String message){runOnUiThread(()->{if(closed)return;busy=false;if(epoch==ticket)state.setText(message);else state.setText("หยุดงานแล้ว");controls();});}
 private void chooseProject(){
  if(busy||!idle())return;long t=begin("อ่านรายชื่อโปรเจกต์ในเครื่อง");
  worker.execute(()->{try{
   java.util.List<CreatorProjectStore.Revision> rows=store.projects();ArrayList<String> labels=new ArrayList<>(),ids=new ArrayList<>();
   for(CreatorProjectStore.Revision row:rows){if(!allowed(t))throw new IOException("Cancelled");try{String name=new JSONObject(RigDraftArchive.load(row.file).meta).optString("name","Draft");labels.add(name+" · R"+row.number);ids.add(row.id);}catch(Exception ignored){}}
   runOnUiThread(()->{if(closed)return;busy=false;controls();if(!allowed(t))return;if(ids.isEmpty()){state.setText("ไม่พบ Rig Draft ที่อ่านได้");return;}state.setText("เลือกโปรเจกต์สำหรับ Replay");new AlertDialog.Builder(this).setTitle("โปรเจกต์ในเครื่อง").setItems(labels.toArray(new String[0]),(d,i)->loadProject(ids.get(i))).setNegativeButton("ปิด",null).show();});
  }catch(Exception|OutOfMemoryError e){finishJob(t,"อ่านโปรเจกต์ไม่สำเร็จ");}});
 }
 private void loadProject(String id){
  if(busy||!idle())return;long t=begin("อ่าน Revision ที่ยังเก็บอยู่");
  worker.execute(()->{try{java.util.List<CreatorProjectStore.Revision> rows=store.revisions(id);List<Long> visuals=store.visualRevisions(id);long[] values=new long[rows.size()+visuals.size()];for(int i=0;i<rows.size();i++)values[i]=rows.get(i).number;for(int i=0;i<visuals.size();i++)values[rows.size()+i]=visuals.get(i);long[] found=ReplayTimeline.retained(values);
   runOnUiThread(()->{if(closed)return;busy=false;controls();if(!allowed(t))return;project=id;revisions=found;selected=0;replaceImage(null);controls();if(found.length==0){state.setText("ไม่มี Revision ที่ยังเก็บอยู่");return;}showRevision(0);});
  }catch(Exception|OutOfMemoryError e){finishJob(t,"อ่าน Revision ไม่สำเร็จ");}});
 }
 private Bitmap render(String id,long revision,long ticket)throws Exception{
  if(!allowed(ticket))throw new InterruptedIOException("Cancelled");
  byte[] visual=store.readVisual(id,revision);if(visual!=null)try{return LibraryThumbnail.decode(visual,384);}catch(Exception ignored){}
  RigDraftArchive.Data archive=null;for(CreatorProjectStore.Revision row:store.revisions(id))if(row.number==revision){archive=RigDraftArchive.load(row.file);break;}if(archive==null)throw new IOException("Revision removed");
  String mesh=MeshPack.validateDraft(archive.mesh);byte[] png=renderer.captureLocal(ModelLibrary.draftMonitorHtml(this,mesh),HubPreviewContract.command(new JSONObject(),mesh),false,()->allowed(ticket));if(!allowed(ticket))throw new InterruptedIOException("Cancelled");
  Bitmap b=BitmapFactory.decodeByteArray(png,0,png.length);if(b==null)throw new IOException("Snapshot decode failed");return b;
 }
 private void replaceImage(Bitmap b){if(image!=null)image.setImageBitmap(b);Bitmap old=displayed;displayed=b;if(old!=null&&old!=b&&!old.isRecycled())old.recycle();}
 private void confirmClearHistory(){if(busy||project.isEmpty())return;String id=project;new AlertDialog.Builder(this).setTitle("ล้างเฉพาะภาพประวัติ?").setMessage("ไฟล์ Draft และ Revision ที่แก้ไขได้จะไม่ถูกลบ").setNegativeButton("ยกเลิก",null).setPositiveButton("ล้าง",(d,w)->{long t=begin("ล้างภาพประวัติ");worker.execute(()->{try{store.clearVisual(id);runOnUiThread(()->{if(closed)return;busy=false;controls();if(allowed(t))loadProject(id);});}catch(Exception e){finishJob(t,"ล้างภาพประวัติไม่สำเร็จ");}});}).show();}
 private void display(Bitmap b,int index,long ticket){runOnUiThread(()->{if(!allowed(ticket)){b.recycle();return;}selected=index;replaceImage(b);state.setText("Revision "+revisions[index]+" · "+(index+1)+" / "+revisions.length+" ที่ยังเก็บอยู่");});}
 private void showRevision(int i){if(busy||i<0||i>=revisions.length)return;long t=begin("เรนเดอร์ Revision "+revisions[i]);String id=project;long rev=revisions[i];
  worker.execute(()->{try{Bitmap b=render(id,rev,t);display(b,i,t);finishJob(t,"Revision "+rev+" · "+(i+1)+" / "+revisions.length+" ที่ยังเก็บอยู่");}catch(Exception|OutOfMemoryError e){finishJob(t,"เรนเดอร์ Revision ไม่สำเร็จ");}});
 }
 private void play(){if(busy||revisions.length<2)return;long t=begin("เล่นย้อนหลังจาก Revision จริง");String id=project;long[] timeline=revisions.clone();
  worker.execute(()->{try{for(int i=0;i<timeline.length;i++){Bitmap b=render(id,timeline[i],t);display(b,i,t);for(int j=0;j<10;j++){if(!allowed(t))throw new InterruptedIOException("Cancelled");Thread.sleep(100);}}finishJob(t,"เล่นย้อนหลังเสร็จ · "+timeline.length+" Revision");}catch(Exception|OutOfMemoryError e){finishJob(t,"Replay หยุดหรือเรนเดอร์ไม่สำเร็จ");}});
 }
 private void exportVideo(){if(busy||revisions.length<2)return;long t=begin("เตรียม Time-lapse MP4 จาก Revision จริง");String id=project;long[] timeline=revisions.clone();
  worker.execute(()->{File file=null;try{
   if(getCacheDir().getUsableSpace()<64L*1024*1024)throw new IOException("Insufficient space");file=File.createTempFile("revision-replay-",".mp4",getCacheDir());
   ReplayVideo.encode(file,timeline.length,index->{runOnUiThread(()->{if(allowed(t))state.setText("เรนเดอร์ MP4 · "+(index+1)+"/"+timeline.length);});return render(id,timeline[index],t);},()->allowed(t));
   File result=file;runOnUiThread(()->{if(!allowed(t)){result.delete();if(!closed){busy=false;controls();}return;}prepared=result;busy=false;choosingFile=true;controls();state.setText("MP4 พร้อมบันทึก");try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/mp4").putExtra(Intent.EXTRA_TITLE,"SBR-Revision-Replay.mp4"),SAVE_MP4);}catch(Exception e){choosingFile=false;prepared.delete();prepared=null;state.setText("เปิดตัวเลือกไฟล์ไม่ได้");controls();}});
  }catch(Exception|OutOfMemoryError e){if(file!=null)file.delete();finishJob(t,"ส่งออกไม่สำเร็จ · ตรวจ Renderer, AVC encoder และพื้นที่ว่าง");}});
 }
 @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(SbrApplication.recoveryBlocked()||isFinishing())return;if(req!=SAVE_MP4)return;choosingFile=false;File file=prepared;prepared=null;if(file==null){controls();return;}if(result!=RESULT_OK||data==null||data.getData()==null){file.delete();state.setText("ยกเลิกบันทึก MP4");controls();return;}
  Uri dest=data.getData();busy=true;copying=true;long ticket=++copyEpoch;state.setText("บันทึก MP4");controls();worker.execute(()->{boolean ok=false;try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(dest,"wt")){if(out==null)throw new IOException("Output unavailable");byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){if(!ReplayCopyGate.allowed(closed,ticket,copyEpoch,Thread.currentThread().isInterrupted()))throw new InterruptedIOException("Cancelled");out.write(buffer,0,n);}out.flush();ok=ReplayCopyGate.allowed(closed,ticket,copyEpoch,Thread.currentThread().isInterrupted());}catch(Exception e){}finally{file.delete();}final boolean saved=ok;runOnUiThread(()->{if(!closed){busy=false;copying=false;state.setText(saved&&ticket==copyEpoch?"บันทึก Time-lapse MP4 สำเร็จ":"หยุดหรือบันทึกไม่สำเร็จ · ไฟล์ปลายทางอาจไม่สมบูรณ์");controls();}});});
 }
}
