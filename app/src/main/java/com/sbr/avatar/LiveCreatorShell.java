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
 private final LinearLayout body,compactTools;private final Button layerButton,reviewButton;private boolean showLayers;
 LiveCreatorShell(Activity a,FrameLayout poseHost,Runnable settings,Runnable stop,Runnable replay){
  super(a);setPadding(dp(10),dp(10),dp(10),dp(10));
  canvas=new FrameLayout(a);canvas.setBackground(StudioStyle.shape(a,0xff191625,14,0xff41354f));
  TextView empty=new TextView(a);empty.setText("Canvas · Live Revision\nรอ Draft ที่บันทึกจริงหรือ Pose Preview");empty.setTextColor(0xffcbbbe7);empty.setTextSize(16);empty.setGravity(Gravity.CENTER);canvas.addView(empty,new FrameLayout.LayoutParams(-1,-1));canvas.addView(poseHost,new FrameLayout.LayoutParams(-1,-1));
  setOrientation(VERTICAL);TextView heading=new TextView(a);heading.setText("Live Creator Workspace");heading.setTextSize(20);heading.setTextColor(0xfff8f4ff);heading.setPadding(dp(4),0,0,dp(8));addView(heading);
  compactTools=new LinearLayout(a);layerButton=new Button(a);reviewButton=new Button(a);layerButton.setText("Layers");reviewButton.setText("Live Creator");for(Button b:new Button[]{layerButton,reviewButton})compactTools.addView(b,new LayoutParams(0,-2,1));addView(compactTools);
  body=new LinearLayout(a);addView(body,new LayoutParams(-1,0,1));revision=new LiveRevisionWorkspace(a,canvas);panel=new LiveCreatorPanel(a,settings,stop,replay);
  layerButton.setOnClickListener(v->{showLayers=true;layout(a.getResources().getConfiguration());});reviewButton.setOnClickListener(v->{showLayers=false;layout(a.getResources().getConfiguration());});layout(a.getResources().getConfiguration());
 }
 private int dp(int n){return StudioStyle.dp(getContext(),n);}
 void layout(Configuration c){
  boolean wide=WorkspaceDesign.monitorWide(c.screenWidthDp,c.screenHeightDp);body.setOrientation(wide?HORIZONTAL:VERTICAL);body.removeAllViews();
  compactTools.setVisibility(wide?GONE:VISIBLE);StudioStyle.darkButton(layerButton,showLayers);StudioStyle.darkButton(reviewButton,!showLayers);
  if(wide){LayoutParams side=new LayoutParams(0,-1,.8f);side.rightMargin=dp(10);body.addView(revision.layers(),side);}
  LayoutParams size=wide?new LayoutParams(0,-1,1.8f):new LayoutParams(-1,0,1.35f);if(wide)size.rightMargin=dp(10);else size.bottomMargin=dp(6);body.addView(canvas,size);
  if(wide)body.addView(panel,new LayoutParams(0,-1,1));
  else body.addView(showLayers?revision.layers():panel,new LayoutParams(-1,0,1));
 }
}
