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
   case 0:c.drawCircle(12,8,4,p);c.drawRoundRect(4,14,20,21,3,3,p);break;
   case 10:x.moveTo(3,11);x.lineTo(12,3);x.lineTo(21,11);x.moveTo(5,10);x.lineTo(5,21);x.lineTo(10,21);x.lineTo(10,15);x.lineTo(14,15);x.lineTo(14,21);x.lineTo(19,21);x.lineTo(19,10);c.drawPath(x,p);break;
   case 1:x.moveTo(12,3);x.lineTo(21,8);x.lineTo(12,13);x.lineTo(3,8);x.close();x.moveTo(3,12);x.lineTo(12,17);x.lineTo(21,12);x.moveTo(3,16);x.lineTo(12,21);x.lineTo(21,16);c.drawPath(x,p);break;
   case 2:c.drawLine(5,20,19,6,p);c.drawLine(4,18,6,20,p);c.drawLine(14,5,19,10,p);c.drawLine(6,3,6,9,p);c.drawLine(3,6,9,6,p);c.drawLine(19,14,19,20,p);c.drawLine(16,17,22,17,p);break;
   case 4:c.drawCircle(6,6,2,p);c.drawCircle(18,6,2,p);c.drawCircle(12,18,2,p);c.drawLine(8,7,16,7,p);c.drawLine(7,8,11,16,p);c.drawLine(17,8,13,16,p);break;
   case 5:c.drawRoundRect(3,4,21,20,2,2,p);c.drawCircle(8,9,1.6f,p);x.moveTo(4,17);x.lineTo(10,12);x.lineTo(13,15);x.lineTo(17,10);x.lineTo(20,14);c.drawPath(x,p);break;
   case 6:c.drawCircle(12,12,2,p);c.drawArc(5,5,19,19,-55,110,false,p);c.drawArc(5,5,19,19,125,110,false,p);c.drawArc(1,1,23,23,-50,100,false,p);c.drawArc(1,1,23,23,130,100,false,p);break;
   case 7:c.drawRoundRect(3,6,16,18,2,2,p);x.moveTo(16,10);x.lineTo(21,7);x.lineTo(21,17);x.lineTo(16,14);c.drawPath(x,p);break;
   case 8:for(int i=0;i<5;i++){float xx=4+i*4,h=(i==2?17:i%2==1?11:6);c.drawLine(xx,12-h/2,xx,12+h/2,p);}break;
   case 9:c.drawRoundRect(3,7,13,13,3,3,p);c.drawRoundRect(11,11,21,17,3,3,p);c.drawLine(9,12,15,12,p);break;
   default:c.drawCircle(12,12,7,p);c.drawCircle(12,12,2.7f,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;c.drawLine(12+7*(float)Math.cos(a),12+7*(float)Math.sin(a),12+10*(float)Math.cos(a),12+10*(float)Math.sin(a),p);}break;
  }c.restore();
 }
 @Override public void setAlpha(int alpha){p.setAlpha(alpha);invalidateSelf();}
 @Override public void setColorFilter(ColorFilter filter){p.setColorFilter(filter);invalidateSelf();}
 @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
