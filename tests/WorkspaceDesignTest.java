package com.sbr.avatar;
public final class WorkspaceDesignTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  ok(!WorkspaceDesign.libraryOverview(600)&&!WorkspaceDesign.libraryOverview(880));
  ok(WorkspaceDesign.libraryColumns(360,false)==1&&WorkspaceDesign.libraryColumns(600,false)==2);
  ok(WorkspaceDesign.libraryColumns(900,false)==3&&WorkspaceDesign.libraryColumns(1200,false)==4&&WorkspaceDesign.libraryColumns(1400,false)==4&&WorkspaceDesign.libraryColumns(1400,true)==1);
  ok(WorkspaceDesign.monitorWide(1080,640)&&!WorkspaceDesign.monitorWide(900,1200));
  ok(WorkspaceDesign.matchesLayer("Hair Front","Head","hair"," front ")&&WorkspaceDesign.matchesLayer("ตา","ใบหน้า","eye","ใบหน้า")&&!WorkspaceDesign.matchesLayer("Hair Front","Head","hair","mouth"));
  System.out.println("WorkspaceDesignTest passed");
 }
}
