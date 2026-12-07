package com.sbr.avatar;

/** Pure layout policy; widths are Android configuration dp, not physical pixels. */
final class EditorWorkspace {
 enum Tab {
  PROJECT("Project"), LAYERS("Layers"), MESH("Mesh"), RIG("Rig"), PHYSICS("Physics"), TEST("Test");
  final String title;
  Tab(String t){title=t;}
 }
 static boolean wide(int w,int h){return w>=840&&h>=360&&w>h;}
 static int inspectorWidth(int w){return Math.max(320,Math.min(420,w*38/100));}
 static boolean editKeyforms(Tab tab){return tab==Tab.RIG;}
 private EditorWorkspace(){}
}
