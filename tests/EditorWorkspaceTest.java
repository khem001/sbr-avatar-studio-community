package com.sbr.avatar;
public final class EditorWorkspaceTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  ok(EditorWorkspace.wide(1000,600));ok(EditorWorkspace.wide(840,500));ok(!EditorWorkspace.wide(839,500));ok(!EditorWorkspace.wide(1000,350));ok(!EditorWorkspace.wide(900,1000));ok(!EditorWorkspace.wide(400,800));
  ok(EditorWorkspace.inspectorWidth(840)==320);ok(EditorWorkspace.inspectorWidth(1000)==380);ok(EditorWorkspace.inspectorWidth(1600)==420);
  for(int w:new int[]{840,880,1024,1080,1200,1600,2048})for(int a=0;a<3;a++)for(int b=0;b<3;b++){
   int left=EditorWorkspace.layerWidth(w,a);boolean three=StudioLayout.threePane(w,600);
   int right=EditorWorkspace.propertyWidth(w,b,three,left);
   ok(w-32-right-(three?left+8:0)>=320);
   ok(EditorWorkspace.imageToolsWidth(w,b)<=w-352);
   ok(EditorWorkspace.compactCanvasWeight(b)>1f);
  }
  for(int w:new int[]{880,1080,1200,1600})for(int a=0;a<=100;a++)for(int b=0;b<=100;b+=5){int left=EditorWorkspace.layerWidthPercent(w,a);boolean three=StudioLayout.threePane(w,600);int right=EditorWorkspace.propertyWidthPercent(w,b,three,left);ok(w-32-right-(three?left+8:0)>=320);ok(EditorWorkspace.imageToolsWidthPercent(w,b)<=w-352);ok(EditorWorkspace.compactCanvasWeightPercent(b)>1f);}
  ok(EditorWorkspace.panelMode(-1)==0&&EditorWorkspace.panelMode(9)==2);
  ok(EditorWorkspace.Tab.values().length==6);
  for(EditorWorkspace.Tab t:EditorWorkspace.Tab.values())ok(EditorWorkspace.editKeyforms(t)==(t==EditorWorkspace.Tab.RIG));
  System.out.println("Tablet workspace breakpoint, inspector width and rig edit gating passed");
 }
}
