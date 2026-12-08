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
 // Width selections 0..2: compact / normal / expanded. Always reserve a usable Canvas.
 static int panelMode(int value){return Math.max(0,Math.min(2,value));}
 static int layerWidth(int w,int mode){int base=StudioLayout.layerWidth(w);return Math.max(160,Math.min(300,base+(panelMode(mode)-1)*48));}
 static int propertyWidth(int w,int mode,boolean layersVisible,int left){int base=inspectorWidth(w)+(panelMode(mode)-1)*80;int available=w-32-320-(layersVisible?left+8:0);return Math.max(220,Math.min(Math.min(500,base),available));}
 static int imageToolsWidth(int w,int mode){return Math.max(220,Math.min(Math.min(500,w-352),StudioLayout.imageInspectorWidth(w)+(panelMode(mode)-1)*80));}
 static float compactCanvasWeight(int mode){return panelMode(mode)==0?2.2f:panelMode(mode)==2?1.15f:1.6f;}
 static int percent(int value){return Math.max(0,Math.min(100,value));}
 static int layerWidthPercent(int w,int percent){return Math.max(160,Math.min(300,StudioLayout.layerWidth(w)+(percent(percent)-50)*96/100));}
 static int propertyWidthPercent(int w,int percent,boolean left,int width){int available=w-32-320-(left?width+8:0);return Math.max(220,Math.min(Math.min(500,inspectorWidth(w)+(percent(percent)-50)*160/100),available));}
 static int imageToolsWidthPercent(int w,int percent){return Math.max(220,Math.min(Math.min(500,w-352),StudioLayout.imageInspectorWidth(w)+(percent(percent)-50)*160/100));}
 static float compactCanvasWeightPercent(int percent){return 2.2f-1.05f*percent(percent)/100f;}
 static boolean editKeyforms(Tab tab){return tab==Tab.RIG;}
 private EditorWorkspace(){}
}
