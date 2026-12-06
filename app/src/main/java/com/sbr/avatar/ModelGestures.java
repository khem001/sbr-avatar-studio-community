package com.sbr.avatar;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.MotionEvent;
import android.view.View;
import android.view.ScaleGestureDetector;
import android.webkit.WebView;

/** Manipulate model coordinates, not a magnified screenshot of the WebView. */
final class ModelGestures implements View.OnTouchListener {
 private final Context context;private final WebView web;private final String key;private final SharedPreferences prefs;
 private final ScaleGestureDetector scale;private float zoom,x,y,lastX,lastY;private int pointer=-1;private boolean multi;
 private long lastApply;
 ModelGestures(Context c,WebView w,String id){context=c;web=w;key=ModelDisplay.key(id,false);prefs=c.getSharedPreferences("avatar",0);
  scale=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
   @Override public boolean onScaleBegin(ScaleGestureDetector d){multi=true;return true;}
   @Override public boolean onScale(ScaleGestureDetector d){zoom=clamp(zoom*d.getScaleFactor(),50,350);apply(false);return true;}
  });scale.setQuickScaleEnabled(false);
 }
 private float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
 private void apply(boolean save){long now=android.os.SystemClock.uptimeMillis();if(!save&&now-lastApply<24)return;lastApply=now;
  int z=Math.round(zoom),xx=Math.round(x),yy=Math.round(y),f=ModelDisplay.get(context,key+"frame",0,0,3);
  web.evaluateJavascript("if(window.sbrSetView)window.sbrSetView("+z+","+xx+","+yy+",'"+ModelDisplay.FRAMES[f]+"');",null);
  if(save)prefs.edit().putInt(key+"zoom",z).putInt(key+"x",xx).putInt(key+"y",yy).apply();
 }
 @Override public boolean onTouch(View v,MotionEvent e){
  int a=e.getActionMasked();
  if(a==MotionEvent.ACTION_DOWN){zoom=ModelDisplay.get(context,key+"zoom",100,50,350);x=ModelDisplay.get(context,key+"x",0,-100,100);y=ModelDisplay.get(context,key+"y",0,-100,100);pointer=e.getPointerId(0);lastX=e.getX();lastY=e.getY();multi=false;v.getParent().requestDisallowInterceptTouchEvent(true);}
  if(e.getPointerCount()>1)multi=true;scale.onTouchEvent(e);
  if(a==MotionEvent.ACTION_MOVE&&!multi&&!scale.isInProgress()){int idx=e.findPointerIndex(pointer);if(idx>=0){float nx=e.getX(idx),ny=e.getY(idx);x=clamp(x+(nx-lastX)*100/Math.max(1,v.getWidth()),-65,65);y=clamp(y+(ny-lastY)*100/Math.max(1,v.getHeight()),-65,65);lastX=nx;lastY=ny;apply(false);}}
  if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){apply(true);v.getParent().requestDisallowInterceptTouchEvent(false);pointer=-1;}
  return true;
 }
}
