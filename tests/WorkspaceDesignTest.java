package com.sbr.avatar;
public final class WorkspaceDesignTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  ok(!WorkspaceDesign.libraryOverview(600)&&!WorkspaceDesign.libraryOverview(880));
  ok(WorkspaceDesign.libraryColumns(360,false)==1&&WorkspaceDesign.libraryColumns(600,false)==2);
  ok(WorkspaceDesign.libraryColumns(900,false)==3&&WorkspaceDesign.libraryColumns(1200,false)==4&&WorkspaceDesign.libraryColumns(1400,false)==4&&WorkspaceDesign.libraryColumns(1400,true)==1);
  ok(WorkspaceDesign.monitorWide(1080,640)&&!WorkspaceDesign.monitorWide(900,1200));
  ok(WorkspaceDesign.matchesLayer("Hair Front","Head","hair"," front ")&&WorkspaceDesign.matchesLayer("ตา","ใบหน้า","eye","ใบหน้า")&&!WorkspaceDesign.matchesLayer("Hair Front","Head","hair","mouth"));
  for(boolean wide:new boolean[]{false,true})for(boolean hideL:new boolean[]{false,true})for(boolean hideR:new boolean[]{false,true})for(boolean prefer:new boolean[]{false,true}){
   WorkspaceDesign.MonitorPanels p=WorkspaceDesign.monitorPanels(wide,hideL,hideR,prefer);
   ok(!hideL||!p.left);ok(!hideR||!p.right);
   ok(p.selector==(!wide&&!hideL&&!hideR));
   if(wide)ok(p.left==!hideL&&p.right==!hideR);
   else if(hideL&&hideR)ok(!p.left&&!p.right);
   else if(hideR)ok(p.left&&!p.right);
   else if(hideL)ok(!p.left&&p.right);
   else ok(p.left==prefer&&p.right!=prefer);
  }
  System.out.println("WorkspaceDesignTest passed");
 }
}
