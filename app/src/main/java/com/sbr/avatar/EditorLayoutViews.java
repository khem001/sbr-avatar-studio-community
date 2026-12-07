package com.sbr.avatar;
import android.content.res.Configuration;
import android.view.View;
import android.widget.*;
/** Android layout application separated from editor state, callbacks, storage and rendering. */
final class EditorLayoutViews {
 private EditorLayoutViews(){}
 private static int dp(View v,int n){return StudioStyle.dp(v.getContext(),n);}
 static void image(Configuration c,LinearLayout workspace,View canvas,View tools){
  boolean wide=StudioLayout.rail(c.screenWidthDp,c.screenHeightDp);workspace.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  LinearLayout.LayoutParams size=wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1.2f);
  if(wide)size.rightMargin=dp(workspace,8);else size.bottomMargin=dp(workspace,8);
  canvas.setLayoutParams(size);tools.setLayoutParams(wide?new LinearLayout.LayoutParams(dp(workspace,StudioLayout.imageInspectorWidth(c.screenWidthDp)),-1):new LinearLayout.LayoutParams(-1,0,1));
 }
 static void mesh(Configuration c,LinearLayout body,View layerPane,Button toggle,View stage,View inspector,boolean hidden){
  boolean wide=EditorWorkspace.wide(c.screenWidthDp,c.screenHeightDp),three=StudioLayout.threePane(c.screenWidthDp,c.screenHeightDp);
  body.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  layerPane.setVisibility(three&&!hidden?View.VISIBLE:View.GONE);toggle.setVisibility(three?View.VISIBLE:View.GONE);toggle.setText(hidden?"แสดง Layers":"ซ่อน Layers");
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(body,StudioLayout.layerWidth(c.screenWidthDp)),-1);lp.rightMargin=dp(body,8);layerPane.setLayoutParams(lp);
  stage.setLayoutParams(wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1.25f));
  LinearLayout.LayoutParams ip=wide?new LinearLayout.LayoutParams(dp(body,EditorWorkspace.inspectorWidth(c.screenWidthDp)),-1):new LinearLayout.LayoutParams(-1,0,1);if(wide)ip.leftMargin=dp(body,8);else ip.topMargin=dp(body,8);inspector.setLayoutParams(ip);stage.invalidate();
 }
}
