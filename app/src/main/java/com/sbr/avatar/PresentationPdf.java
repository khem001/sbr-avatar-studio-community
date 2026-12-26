package com.sbr.avatar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.IOException;
import java.util.concurrent.ExecutorService;

/** A user-selected, trusted local PDF. All renderer access is serialized on the
 * existing presentation image worker. UI requests coalesce; no page cache. */
final class PresentationPdf extends FrameLayout {
 private final Uri source;
 private final ExecutorService worker;
 private final Handler main=new Handler(Looper.getMainLooper());
 private final ImageView pageView;
 private final TextView message;
 private final Runnable firstReady;
 private final boolean interactive;
 private volatile boolean disposed;
 // Renderer is accessed exclusively on worker. Everything else is main-thread.
 private PdfRenderer renderer;
 private DiagnosticLog.MemoryTrack memory; // Same serial image worker.
 private int count,desired,wantedW,wantedH;
 private boolean pending,ready;
 private final Runnable resizeRender=()->enqueue();
 private float touchX,touchY;
 private boolean single;
 PresentationPdf(Context c,Uri source,ExecutorService worker,boolean interactive,Runnable firstReady){
  super(c);this.source=source;this.worker=worker;this.interactive=interactive;this.firstReady=firstReady;
  setBackgroundColor(StudioLayout.DARK_BG);setClickable(interactive);setFocusable(interactive);
  pageView=new ImageView(c);pageView.setScaleType(ImageView.ScaleType.FIT_CENTER);pageView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
  addView(pageView,new LayoutParams(-1,-1));
  message=new TextView(c);message.setTextColor(Color.WHITE);message.setBackgroundColor(StudioLayout.DARK_PANEL);message.setGravity(Gravity.CENTER);message.setText("กำลังเปิด PDF");
  addView(message,new LayoutParams(-1,-2,Gravity.CENTER));setContentDescription("สไลด์ PDF");
 }
 boolean ready(){return ready&&!disposed;}
 @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
  super.onSizeChanged(w,h,oldW,oldH);wantedW=w;wantedH=h;requestSizeRender();
 }
 private void requestSizeRender(){
  main.removeCallbacks(resizeRender);removeCallbacks(resizeRender);
  if(disposed||wantedW<2||wantedH<2)return;
  // Preview drag can resize on every display frame. Preserve the old page
  // while moving, then render at the final size. Live changes coalesce on vsync.
  if(interactive)postOnAnimation(resizeRender);else main.postDelayed(resizeRender,120);
 }
 private void openRenderer()throws IOException{
  if(renderer!=null)return;
  ParcelFileDescriptor fd=getContext().getContentResolver().openFileDescriptor(source,"r");
  if(fd==null)throw new IOException("PDF unavailable");
  try{renderer=new PdfRenderer(fd);}catch(IOException|RuntimeException|LinkageError|OutOfMemoryError e){try{fd.close();}catch(IOException ignored){}throw e;}
 }
 private void enqueue(){
  if(disposed||pending||wantedW<2||wantedH<2)return;
  final int requested=desired,w=wantedW,h=wantedH;pending=true;
  final DiagnosticLog log=DiagnosticLog.get(getContext());final long ticket=log.performance()?log.ticket():-1,started=android.os.SystemClock.elapsedRealtime();
  worker.execute(()->{
   Bitmap bitmap=null;int pages=0,index=0;String error=null;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;
   try{
    if(disposed){log.job(ticket,DiagnosticLog.Event.PRESENTATION_PDF_RENDER,DiagnosticLog.Outcome.CANCELLED,started,0,0);return;}
    if(memory==null)memory=log.trackMemory(DiagnosticLog.MemoryScope.PRESENTATION_PDF);
    if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.BEFORE);
    openRenderer();pages=renderer.getPageCount();if(pages<1)throw new IOException("Empty PDF");
    index=StreamGeometry.presentationPageIndex(requested,0,pages);
    try(PdfRenderer.Page page=renderer.openPage(index)){
     int[] size=StreamGeometry.presentationPdfSize(page.getWidth(),page.getHeight(),w,h);
     if(size[0]<1||size[1]<1)throw new IOException("PDF dimensions");
     bitmap=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);bitmap.eraseColor(Color.WHITE);
     Matrix transform=new Matrix();transform.setScale(size[0]/(float)page.getWidth(),size[1]/(float)page.getHeight());
     page.render(bitmap,null,transform,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
    }
   }catch(Exception|LinkageError|OutOfMemoryError e){
    outcome=e instanceof OutOfMemoryError?DiagnosticLog.Outcome.OOM:e instanceof LinkageError?DiagnosticLog.Outcome.NATIVE_ERROR:DiagnosticLog.Outcome.ERROR;
    if(bitmap!=null){bitmap.recycle();bitmap=null;}
    error=e instanceof SecurityException?"PDF ต้องใช้รหัสผ่านหรือไม่มีสิทธิ์อ่าน":"เปิดหรือแสดง PDF ไม่สำเร็จ · ตรวจไฟล์ในเครื่อง";
   }
   log.job(ticket,DiagnosticLog.Event.PRESENTATION_PDF_RENDER,disposed&&outcome==DiagnosticLog.Outcome.OK?DiagnosticLog.Outcome.CANCELLED:outcome,started,bitmap==null?0:bitmap.getWidth(),bitmap==null?0:bitmap.getHeight());
   if(bitmap!=null&&memory!=null)memory.mark(DiagnosticStore.MemoryPhase.READY);
   final Bitmap result=bitmap;final int total=pages,actual=index;final String failure=error;
   main.post(()->complete(requested,w,h,total,actual,result,failure));
  });
 }
 private void complete(int requested,int w,int h,int total,int actual,Bitmap result,String error){
  pending=false;
  if(disposed){if(result!=null)result.recycle();return;}
  if(total>0){count=total;desired=StreamGeometry.presentationPageIndex(desired,0,count);}
  if(w!=wantedW||h!=wantedH||actual!=desired&&error==null||requested!=desired&&error!=null){
   if(result!=null)result.recycle();if(w!=wantedW||h!=wantedH)requestSizeRender();else enqueue();return;
  }
  if(error!=null||result==null){message.setText(error==null?"แสดง PDF ไม่สำเร็จ":error);message.setVisibility(View.VISIBLE);return;}
  pageView.setImageBitmap(result);message.setVisibility(View.GONE);
  setContentDescription("PDF หน้า "+(actual+1)+" จาก "+count+(interactive?" · แตะซ้ายหรือขวาเพื่อเปลี่ยนหน้า":""));
  if(!ready){ready=true;firstReady.run();}
 }
 void step(int delta){
  if(disposed||!interactive)return;
  if(count<1){enqueue();return;}
  int next=StreamGeometry.presentationPageIndex(desired,delta,count);
  if(next==desired){if(message.getVisibility()==View.VISIBLE)enqueue();return;}
  desired=next;enqueue();
 }
 @Override public boolean performClick(){super.performClick();return true;}
 @Override public boolean onTouchEvent(MotionEvent e){
  if(!interactive||disposed)return false;
  switch(e.getActionMasked()){
   case MotionEvent.ACTION_DOWN:touchX=e.getX();touchY=e.getY();single=true;return true;
   case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_CANCEL:single=false;return true;
   case MotionEvent.ACTION_UP:
    if(single){float dx=e.getX()-touchX,dy=e.getY()-touchY;int slop=android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
     if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy))step(dx<0?1:-1);
     else if(Math.abs(dx)<=slop&&Math.abs(dy)<=slop){step(touchX<getWidth()/2f?-1:1);performClick();}
    }
    single=false;return true;
   default:return true;
  }
 }
 @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
  super.onInitializeAccessibilityNodeInfo(info);if(interactive){info.setScrollable(true);info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);}
 }
 @Override public boolean performAccessibilityAction(int action,android.os.Bundle args){
  if(interactive&&action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD){step(1);return true;}
  if(interactive&&action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD){step(-1);return true;}
  return super.performAccessibilityAction(action,args);
 }
 void dispose(){
  if(disposed)return;disposed=true;main.removeCallbacks(resizeRender);removeCallbacks(resizeRender);pageView.setImageDrawable(null);
  worker.execute(()->{
   boolean returned=false;
   try{if(renderer!=null){try{renderer.close();}finally{renderer=null;}}returned=true;}
   finally{if(memory!=null){memory.mark(returned?DiagnosticStore.MemoryPhase.AFTER:DiagnosticStore.MemoryPhase.INCOMPLETE);memory=null;}}
  });
 }
}
