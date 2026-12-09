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
 private final TextView heading;private final LinearLayout body,compactTools;private final Button layerButton,reviewButton,focusButton;private final WorkspacePanels workspacePanels;private boolean showLayers;
 LiveCreatorShell(Activity a,FrameLayout poseHost,Runnable settings,Runnable stop,Runnable replay){
  super(a);setPadding(dp(10),dp(10),dp(10),dp(10));
  canvas=new FrameLayout(a);canvas.setBackground(StudioStyle.shape(a,0xff191625,14,0xff41354f));
  TextView empty=new TextView(a);empty.setText("Canvas · Live Revision\nรอ Draft ที่บันทึกจริงหรือ Pose Preview");empty.setTextColor(0xffcbbbe7);empty.setTextSize(16);empty.setGravity(Gravity.CENTER);canvas.addView(empty,new FrameLayout.LayoutParams(-1,-1));canvas.addView(poseHost,new FrameLayout.LayoutParams(-1,-1));
  workspacePanels=new WorkspacePanels(a,"live");setOrientation(VERTICAL);heading=new TextView(a);heading.setText("Live Creator Workspace");heading.setTextSize(20);heading.setTextColor(0xfff8f4ff);heading.setPadding(dp(4),0,0,dp(8));addView(heading);
  Button settingsButton=new Button(a);settingsButton.setText("Workspace · แผงเครื่องมือ");StudioStyle.darkButton(settingsButton,false);settingsButton.setOnClickListener(v->workspacePanels.show(true,()->layout(a.getResources().getConfiguration())));LinearLayout workspaceBar=new LinearLayout(a);workspaceBar.addView(settingsButton,new LayoutParams(0,-2,1));
  focusButton=new Button(a);focusButton.setText("Canvas");StudioStyle.darkButton(focusButton,false);focusButton.setContentDescription("ขยาย Canvas หรือคืนแผง");focusButton.setOnClickListener(v->{workspacePanels.toggleFocus(()->layout(a.getResources().getConfiguration()));});workspaceBar.addView(focusButton,new LayoutParams(-2,-2));addView(workspaceBar);
  compactTools=new LinearLayout(a);layerButton=new Button(a);reviewButton=new Button(a);layerButton.setText("Layers");reviewButton.setText("Live Creator");for(Button b:new Button[]{layerButton,reviewButton})compactTools.addView(b,new LayoutParams(0,-2,1));addView(compactTools);
  body=new LinearLayout(a);addView(body,new LayoutParams(-1,0,1));revision=new LiveRevisionWorkspace(a,canvas);panel=new LiveCreatorPanel(a,settings,stop,replay);
  body.addView(revision.layers());body.addView(canvas);body.addView(panel);
  layerButton.setOnClickListener(v->{showLayers=true;layout(a.getResources().getConfiguration());});reviewButton.setOnClickListener(v->{showLayers=false;layout(a.getResources().getConfiguration());});layout(a.getResources().getConfiguration());
 }
 void selectedProject(){heading.setText("Live Creator · ดูโปรเจกต์ที่เลือก (อ่านอย่างเดียว)");}
 private int dp(int n){return StudioStyle.dp(getContext(),n);}
 void layout(Configuration c){
  boolean wide=WorkspaceDesign.monitorWide(c.screenWidthDp,c.screenHeightDp);body.setOrientation(wide?HORIZONTAL:VERTICAL);
  WorkspaceDesign.MonitorPanels visible=WorkspaceDesign.monitorPanels(wide,workspacePanels.hideLayers,workspacePanels.hideTools,showLayers);
  compactTools.setVisibility(visible.selector?VISIBLE:GONE);
  StudioStyle.darkButton(layerButton,visible.selectedLayers);StudioStyle.darkButton(reviewButton,!visible.selectedLayers);
  focusButton.setText(workspacePanels.focused()?"คืนแผง":"ขยาย Canvas");
  boolean left=visible.left,right=visible.right;
  View layers=revision.layers();layers.setVisibility(left?VISIBLE:GONE);panel.setVisibility(right?VISIBLE:GONE);
  int leftWidth=EditorWorkspace.layerWidthPercent(c.screenWidthDp,workspacePanels.layerMode);
  LayoutParams lp=wide?new LayoutParams(dp(leftWidth),-1):new LayoutParams(-1,0,1);if(wide)lp.rightMargin=dp(8);layers.setLayoutParams(lp);
  // Keep the renderer attached while adjusting sizes; compact Layers appears beneath Canvas.
  if(!wide&&body.indexOfChild(canvas)!=0){body.removeView(layers);body.addView(layers,1);}
  if(wide&&body.indexOfChild(layers)!=0){body.removeView(layers);body.addView(layers,0);}
  LayoutParams size=wide?new LayoutParams(0,-1,1):new LayoutParams(-1,0,EditorWorkspace.compactCanvasWeightPercent(workspacePanels.toolsMode));if(right){if(wide)size.rightMargin=dp(8);else size.bottomMargin=dp(8);}else if(!wide&&left)size.bottomMargin=dp(8);canvas.setLayoutParams(size);
  panel.setLayoutParams(wide?new LayoutParams(dp(EditorWorkspace.propertyWidthPercent(c.screenWidthDp,workspacePanels.toolsMode,left,leftWidth)),-1):new LayoutParams(-1,0,1));
 }
}
