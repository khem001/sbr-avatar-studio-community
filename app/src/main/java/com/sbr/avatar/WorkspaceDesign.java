package com.sbr.avatar;
/** Responsive reference layout, in available dp rather than physical pixels. */
final class WorkspaceDesign {
 private WorkspaceDesign(){}
 static boolean libraryOverview(int width){return false;}
 static int overviewWidth(int width){return Math.min(280,Math.max(232,width/4));}
 static int libraryColumns(int width,boolean list){if(list)return 1;return width>=1100?4:width>=740?3:width>=460?2:1;}
 static boolean monitorWide(int width,int height){return width>=880&&height>=400&&width>height;}
 /** Compact layout must honor independently hidden panels. */
 static final class MonitorPanels {
  final boolean left,right,selector,selectedLayers;
  MonitorPanels(boolean left,boolean right,boolean selector,boolean selectedLayers){this.left=left;this.right=right;this.selector=selector;this.selectedLayers=selectedLayers;}
 }
 static MonitorPanels monitorPanels(boolean wide,boolean hideLayers,boolean hideTools,boolean preferLayers){
  boolean selectedLayers=!hideLayers&&(hideTools||preferLayers);
  return new MonitorPanels(!hideLayers&&(wide||selectedLayers),!hideTools&&(wide||!selectedLayers),!wide&&!hideLayers&&!hideTools,selectedLayers);
 }
 static boolean matchesLayer(String name,String group,String kind,String query){String q=query==null?"":query.trim().toLowerCase(java.util.Locale.ROOT);return (name+" "+group+" "+kind).toLowerCase(java.util.Locale.ROOT).contains(q);}
}
