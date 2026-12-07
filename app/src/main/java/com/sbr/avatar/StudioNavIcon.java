package com.sbr.avatar;
import android.graphics.*;
import android.graphics.drawable.Drawable;
/** Small original stroke icons, no external icon library. */
final class StudioNavIcon extends Drawable {
 private final int kind,size;private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 StudioNavIcon(int kind,int size,int color){this.kind=kind;this.size=size;p.setColor(color);setBounds(0,0,size,size);}
 @Override public int getIntrinsicWidth(){return size;}
 @Override public int getIntrinsicHeight(){return size;}
 @Override public void draw(Canvas c){c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.7f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
  Path x=new Path();
  switch(kind){
   case 0:x.moveTo(3,11);x.lineTo(12,3);x.lineTo(21,11);x.moveTo(5,10);x.lineTo(5,21);x.lineTo(10,21);x.lineTo(10,15);x.lineTo(14,15);x.lineTo(14,21);x.lineTo(19,21);x.lineTo(19,10);c.drawPath(x,p);break;
   case 1:x.moveTo(12,3);x.lineTo(21,8);x.lineTo(12,13);x.lineTo(3,8);x.close();x.moveTo(3,12);x.lineTo(12,17);x.lineTo(21,12);x.moveTo(3,16);x.lineTo(12,21);x.lineTo(21,16);c.drawPath(x,p);break;
   case 2:c.drawLine(5,20,19,6,p);c.drawLine(4,18,6,20,p);c.drawLine(14,5,19,10,p);c.drawLine(6,3,6,9,p);c.drawLine(3,6,9,6,p);c.drawLine(19,14,19,20,p);c.drawLine(16,17,22,17,p);break;
   default:c.drawCircle(12,12,7,p);c.drawCircle(12,12,2.7f,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;c.drawLine(12+7*(float)Math.cos(a),12+7*(float)Math.sin(a),12+10*(float)Math.cos(a),12+10*(float)Math.sin(a),p);}break;
  }c.restore();
 }
 @Override public void setAlpha(int alpha){p.setAlpha(alpha);invalidateSelf();}
 @Override public void setColorFilter(ColorFilter filter){p.setColorFilter(filter);invalidateSelf();}
 @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
