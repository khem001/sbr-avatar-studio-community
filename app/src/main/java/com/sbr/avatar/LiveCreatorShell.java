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
 private final TextView heading;private final LinearLayout body;private final Button panelButton,focusButton;private final WorkspacePanels workspacePanels;private boolean showLayers;
 LiveCreatorShell(Activity a,Runnable settings,Runnable stop,Runnable replay){
  super(a);setPadding(dp(6),dp(4),dp(6),dp(6));
  canvas=new FrameLayout(a);canvas.setBackground(StudioStyle.shape(a,StudioLayout.DARK_CANVAS,14,StudioLayout.DARK_LINE));
  TextView empty=new TextView(a);empty.setText("รอ Revision");empty.setTextColor(StudioLayout.DARK_MUTED);empty.setTextSize(16);empty.setGravity(Gravity.CENTER);canvas.addView(empty,new FrameLayout.LayoutParams(-1,-1));
  workspacePanels=new WorkspacePanels(a,"live");setOrientation(VERTICAL);
  LinearLayout workspaceBar=new LinearLayout(a);workspaceBar.setGravity(Gravity.CENTER_VERTICAL);
  Button back=new Button(a);back.setText("‹");back.setContentDescription("กลับไปตั้งค่า Connect");StudioStyle.darkButton(back,false);back.setOnClickListener(v->settings.run());workspaceBar.addView(back,new LayoutParams(dp(48),-2));
  heading=new TextView(a);heading.setText("Connect");heading.setTextSize(16);heading.setTextColor(StudioLayout.DARK_TEXT);heading.setSingleLine(true);heading.setEllipsize(android.text.TextUtils.TruncateAt.END);workspaceBar.addView(heading,new LayoutParams(0,-2,1));
  panelButton=new Button(a);panelButton.setOnClickListener(v->{showLayers=!showLayers;layout(a.getResources().getConfiguration());});workspaceBar.addView(panelButton,new LayoutParams(-2,-2));
  Button settingsButton=new Button(a);settingsButton.setText("แผง");settingsButton.setContentDescription("ตั้งค่าขนาดและการแสดงแผง");StudioStyle.darkButton(settingsButton,false);settingsButton.setOnClickListener(v->workspacePanels.show(true,()->layout(a.getResources().getConfiguration())));workspaceBar.addView(settingsButton,new LayoutParams(-2,-2));
  focusButton=new Button(a);StudioStyle.darkButton(focusButton,false);focusButton.setContentDescription("ขยาย Canvas หรือคืนแผง");focusButton.setOnClickListener(v->workspacePanels.toggleFocus(()->layout(a.getResources().getConfiguration())));workspaceBar.addView(focusButton,new LayoutParams(-2,-2));addView(workspaceBar);
  body=new LinearLayout(a);addView(body,new LayoutParams(-1,0,1));revision=new LiveRevisionWorkspace(a,canvas);panel=new LiveCreatorPanel(a,settings,stop,replay);
  body.addView(revision.layers());body.addView(canvas);body.addView(panel);
  layout(a.getResources().getConfiguration());
 }
 void selectedProject(){heading.setText("Revision");heading.setContentDescription("Live Creator อ่านอย่างเดียว");}
 private int dp(int n){return StudioStyle.dp(getContext(),n);}
 void layout(Configuration c){
  boolean wide=WorkspaceDesign.monitorWide(c.screenWidthDp,c.screenHeightDp);body.setOrientation(wide?HORIZONTAL:VERTICAL);
  WorkspaceDesign.MonitorPanels visible=WorkspaceDesign.monitorPanels(wide,workspacePanels.hideLayers,workspacePanels.hideTools,showLayers);
  panelButton.setVisibility(visible.selector?VISIBLE:GONE);
  StudioStyle.darkButton(panelButton,false);panelButton.setText(visible.selectedLayers?"งาน":"Layers");panelButton.setContentDescription(visible.selectedLayers?"แสดงสถานะงาน":"แสดง Layers");
  focusButton.setText(workspacePanels.focused()?"คืนแผง":"Canvas");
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
