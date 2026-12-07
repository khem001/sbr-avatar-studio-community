package com.sbr.avatar;
/** Responsive reference layout, in available dp rather than physical pixels. */
final class WorkspaceDesign {
 private WorkspaceDesign(){}
 static boolean libraryOverview(int width){return width>=880;}
 static int overviewWidth(int width){return Math.min(280,Math.max(232,width/4));}
 static int libraryColumns(int width,boolean list){if(list)return 1;int body=width-(libraryOverview(width)?overviewWidth(width)+12:0);return body>=1040?4:body>=740?3:body>=460?2:1;}
 static boolean monitorWide(int width,int height){return width>=880&&height>=400&&width>height;}
 static boolean matchesLayer(String name,String group,String kind,String query){String q=query==null?"":query.trim().toLowerCase(java.util.Locale.ROOT);return (name+" "+group+" "+kind).toLowerCase(java.util.Locale.ROOT).contains(q);}
}
