package com.sbr.avatar;
import android.content.res.Configuration;
import android.view.View;
import android.widget.*;
/** Apply layout without recreating the editor, canvas or renderer. */
final class EditorLayoutViews {
 private EditorLayoutViews(){}
 private static int dp(View v,int n){return StudioStyle.dp(v.getContext(),n);}
 static void image(Configuration c,LinearLayout workspace,View canvas,View tools,WorkspacePanels config){
  boolean wide=StudioLayout.rail(c.screenWidthDp,c.screenHeightDp);workspace.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  tools.setVisibility(config.hideTools?View.GONE:View.VISIBLE);
  LinearLayout.LayoutParams size=wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,EditorWorkspace.compactCanvasWeightPercent(config.toolsMode));
  if(!config.hideTools){if(wide)size.rightMargin=dp(workspace,8);else size.bottomMargin=dp(workspace,8);}
  canvas.setLayoutParams(size);tools.setLayoutParams(wide?new LinearLayout.LayoutParams(dp(workspace,EditorWorkspace.imageToolsWidthPercent(c.screenWidthDp,config.toolsMode)),-1):new LinearLayout.LayoutParams(-1,0,1));
 }
 static void mesh(Configuration c,LinearLayout body,View layers,View stage,View inspector,WorkspacePanels config){
  boolean wide=EditorWorkspace.wide(c.screenWidthDp,c.screenHeightDp),three=StudioLayout.threePane(c.screenWidthDp,c.screenHeightDp);
  body.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  boolean left=three&&!config.hideLayers;layers.setVisibility(left?View.VISIBLE:View.GONE);inspector.setVisibility(config.hideTools?View.GONE:View.VISIBLE);
  int layerWidth=EditorWorkspace.layerWidthPercent(c.screenWidthDp,config.layerMode);
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(body,layerWidth),-1);lp.rightMargin=dp(body,8);layers.setLayoutParams(lp);
  stage.setLayoutParams(wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,EditorWorkspace.compactCanvasWeightPercent(config.toolsMode)));
  LinearLayout.LayoutParams ip=wide?new LinearLayout.LayoutParams(dp(body,EditorWorkspace.propertyWidthPercent(c.screenWidthDp,config.toolsMode,left,layerWidth)),-1):new LinearLayout.LayoutParams(-1,0,1);if(wide)ip.leftMargin=dp(body,8);else ip.topMargin=dp(body,8);inspector.setLayoutParams(ip);stage.invalidate();
 }
}
