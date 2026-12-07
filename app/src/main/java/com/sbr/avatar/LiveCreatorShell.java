package com.sbr.avatar;
import android.app.Activity;
import android.content.res.Configuration;
import android.view.*;
import android.widget.*;
/** Layout only. Keeps the existing renderer and panel instances across orientation changes. */
final class LiveCreatorShell extends LinearLayout {
 final FrameLayout canvas;
 final LiveRevisionWorkspace revision;
 final LiveCreatorPanel panel;
 LiveCreatorShell(Activity a,FrameLayout poseHost,Runnable settings,Runnable stop,Runnable replay){
  super(a);setPadding(dp(10),dp(10),dp(10),dp(10));
  canvas=new FrameLayout(a);canvas.setBackground(StudioStyle.shape(a,0xff191625,14,0xff41354f));
  TextView empty=new TextView(a);empty.setText("Canvas · Live Revision\nรอ Draft ที่บันทึกจริงหรือ Pose Preview");empty.setTextColor(0xffcbbbe7);empty.setTextSize(16);empty.setGravity(Gravity.CENTER);canvas.addView(empty,new FrameLayout.LayoutParams(-1,-1));canvas.addView(poseHost,new FrameLayout.LayoutParams(-1,-1));
  revision=new LiveRevisionWorkspace(a,canvas);panel=new LiveCreatorPanel(a,settings,stop,replay);layout(a.getResources().getConfiguration());
 }
 private int dp(int n){return StudioStyle.dp(getContext(),n);}
 void layout(Configuration c){
  boolean wide=c.screenWidthDp>=840;setOrientation(wide?HORIZONTAL:VERTICAL);removeAllViews();
  if(wide){LayoutParams side=new LayoutParams(0,-1,.8f);side.rightMargin=dp(10);addView(revision.layers(),side);}
  LayoutParams size=wide?new LayoutParams(0,-1,1.8f):new LayoutParams(-1,0,1.2f);if(wide)size.rightMargin=dp(10);else size.bottomMargin=dp(6);addView(canvas,size);
  if(!wide){LayoutParams side=new LayoutParams(-1,0,1);side.bottomMargin=dp(6);addView(revision.layers(),side);}
  addView(panel,wide?new LayoutParams(0,-1,1):new LayoutParams(-1,0,1));
 }
}
