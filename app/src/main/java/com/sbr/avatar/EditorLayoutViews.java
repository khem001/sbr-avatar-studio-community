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
}
