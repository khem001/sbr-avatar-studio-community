package com.sbr.avatar;
import android.content.Context;
import android.graphics.*;
import android.view.*;
/** Touch/pen canvas for one layer. Rig mode draws the authored offset mesh over a neutral reference. */
final class LargeMeshCanvas extends View {
 private final LargeMeshDrag model;private final Bitmap reference;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
 private float scale=1,ox,oy;private int selected=-1,pointer=-1;private float[] before;private boolean rejected;
 LargeMeshCanvas(Context c,LargeMeshDrag model,Bitmap reference){super(c);this.model=model;this.reference=reference;setContentDescription("Mesh vertex editor");setFocusable(true);}
 private float dp(float n){return n*getResources().getDisplayMetrics().density;}
 private float sx(int i){return ox+model.x(i)*scale;}private float sy(int i){return oy+model.y(i)*scale;}
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);c.drawColor(0xff191622);float margin=model.rig?40:0;
  scale=Math.max(.01f,Math.min(Math.max(1,getWidth()-dp(32))/(model.width+2*margin),Math.max(1,getHeight()-dp(32))/(model.height+2*margin)));
  ox=(getWidth()-model.width*scale)/2;oy=(getHeight()-model.height*scale)/2;
  RectF image=new RectF(ox,oy,ox+model.width*scale,oy+model.height*scale);
  paint.setStyle(Paint.Style.FILL);paint.setColor(0xff393344);c.drawRect(image,paint);if(reference!=null&&!reference.isRecycled()){paint.setColor(Color.WHITE);c.drawBitmap(reference,null,image,paint);}
  paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.3f));paint.setColor(0xffb79bff);
  short[] faces=model.mesh.triangles;for(int i=0;i<faces.length;i+=3){int a=faces[i],b=faces[i+1],d=faces[i+2];c.drawLine(sx(a),sy(a),sx(b),sy(b),paint);c.drawLine(sx(b),sy(b),sx(d),sy(d),paint);c.drawLine(sx(d),sy(d),sx(a),sy(a),paint);}
  paint.setStyle(Paint.Style.FILL);
  for(int i=0;i<model.values.length/2;i++){paint.setColor(i==selected?(rejected?0xffff7777:0xfff4d1ff):0xffc8b4ff);c.drawCircle(sx(i),sy(i),dp(i==selected?6:3.5f),paint);}
  if(selected>=0){paint.setTextSize(dp(12));paint.setColor(Color.WHITE);c.drawText("Vertex "+selected+(rejected?" · Mesh ไม่ผ่าน":""),dp(10),dp(16),paint);}
 }
 @Override public boolean onTouchEvent(MotionEvent e){
  int a=e.getActionMasked();
  if(a==MotionEvent.ACTION_DOWN){
   selected=-1;float nearest=dp(24)*dp(24);
   for(int i=0;i<model.values.length/2;i++){float x=sx(i)-e.getX(),y=sy(i)-e.getY(),distance=x*x+y*y;if(distance<=nearest){nearest=distance;selected=i;}}
   if(selected<0)return true;pointer=e.getPointerId(0);before=model.result();rejected=false;getParent().requestDisallowInterceptTouchEvent(true);invalidate();return true;
  }
  if(a==MotionEvent.ACTION_MOVE&&pointer>=0){int i=e.findPointerIndex(pointer);if(i>=0){rejected=!model.move(selected,(e.getX(i)-ox)/scale,(e.getY(i)-oy)/scale);invalidate();}return true;}
  if(a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_POINTER_DOWN){if(before!=null)model.restore(before);finishDrag();return true;}
  if(a==MotionEvent.ACTION_UP){finishDrag();performClick();return true;}
  return true;
 }
 private void finishDrag(){pointer=-1;before=null;getParent().requestDisallowInterceptTouchEvent(false);invalidate();}
 @Override public boolean performClick(){super.performClick();return true;}
}
