package com.sbr.avatar;
import android.app.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
/** Explicit local capture of five actual Mesh test poses. Only one capture renderer at a time. */
final class ExpressionGallery {
 interface Callbacks{void finished();void select(int index);}
 private final Activity activity;private final String model;private final Callbacks callbacks;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final ArrayList<Bitmap> owned=new ArrayList<>();
 private volatile boolean closed;private AlertDialog dialog;private HubPosePreview renderer;
 private TextView status;private LinearLayout cards;
 ExpressionGallery(Activity a,String model,Callbacks callbacks){activity=a;this.model=model;this.callbacks=callbacks;}
 private int dp(int n){return StudioStyle.dp(activity,n);}
 private boolean allowed(){return !closed&&!Thread.currentThread().isInterrupted()&&!HubQueueService.running&&!AvatarService.running&&!AvatarService.streamFinalizing&&!BackgroundVoiceService.busy;}
 void show(){
  LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(12),dp(8),dp(12),dp(8));
  status=new TextView(activity);status.setText("กำลังเตรียมภาพจาก Mesh จริง");body.addView(status);
  FrameLayout host=new FrameLayout(activity);host.setVisibility(View.GONE);body.addView(host,new LinearLayout.LayoutParams(-1,dp(280)));
  HorizontalScrollView sc=new HorizontalScrollView(activity);cards=new LinearLayout(activity);sc.addView(cards);body.addView(sc);renderer=new HubPosePreview(activity,host);renderer.attachLocal();
  dialog=new AlertDialog.Builder(activity).setTitle("Expression Preview · "+ModelLibrary.label(model)).setView(body).setNegativeButton("ปิด",null).create();dialog.setOnDismissListener(d->close());dialog.show();worker.execute(this::capture);
 }
 private void capture(){
  try{
   String mesh=ModelLibrary.editableMesh(activity,model),hash=ThumbnailKey.of(mesh),html=ModelLibrary.benchmarkHtml(activity,mesh);
   for(int i=0;i<ExpressionPresets.count();i++){
    if(!allowed())return;final int index=i;activity.runOnUiThread(()->{if(!closed)status.setText("เรนเดอร์ "+ExpressionPresets.LABELS[index]+" · "+(index+1)+"/"+ExpressionPresets.count());});
    JSONObject pose=new JSONObject();double[] values=ExpressionPresets.normalized(i);for(int n=0;n<values.length;n++)pose.put(HubPreviewContract.BUILTIN[n],values[n]);
    byte[] png=renderer.captureLocal(html,HubPreviewContract.command(pose,mesh),false,this::allowed);
    if(!allowed()||!hash.equals(ThumbnailKey.of(ModelLibrary.editableMesh(activity,model))))throw new java.io.IOException("Model changed");
    Bitmap bitmap=LibraryThumbnail.decode(png,128);activity.runOnUiThread(()->{if(closed){bitmap.recycle();return;}owned.add(bitmap);LinearLayout cell=new LinearLayout(activity);cell.setOrientation(LinearLayout.VERTICAL);cell.setPadding(dp(4),0,dp(4),dp(4));ImageView image=new ImageView(activity);image.setImageBitmap(bitmap);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setBackground(StudioStyle.shape(activity,StudioLayout.BG,8,StudioLayout.LINE));cell.addView(image,new LinearLayout.LayoutParams(dp(108),dp(120)));Button b=new Button(activity);b.setText(ExpressionPresets.LABELS[index]);StudioStyle.button(b,false);b.setOnClickListener(v->{close();callbacks.select(index);});cell.addView(b);cards.addView(cell);});
   }
   activity.runOnUiThread(()->{if(!closed)status.setText("ภาพจาก Renderer จริง · เลือกสีหน้าเพื่อทดสอบใน Studio");});
  }catch(Exception|OutOfMemoryError e){activity.runOnUiThread(()->{if(!closed)status.setText("หยุดสร้างภาพ · ตรวจอุณหภูมิ Renderer หรือข้อมูลโมเดล");});}
 }
 void close(){if(closed)return;closed=true;if(renderer!=null)renderer.detach();worker.shutdownNow();if(cards!=null)cards.removeAllViews();for(Bitmap b:owned)if(!b.isRecycled())b.recycle();owned.clear();if(dialog!=null&&dialog.isShowing())dialog.dismiss();callbacks.finished();}
}
