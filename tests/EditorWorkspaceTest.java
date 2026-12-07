package com.sbr.avatar;
public final class EditorWorkspaceTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  ok(EditorWorkspace.wide(1000,600));ok(EditorWorkspace.wide(840,500));ok(!EditorWorkspace.wide(839,500));ok(!EditorWorkspace.wide(1000,350));ok(!EditorWorkspace.wide(900,1000));ok(!EditorWorkspace.wide(400,800));
  ok(EditorWorkspace.inspectorWidth(840)==320);ok(EditorWorkspace.inspectorWidth(1000)==380);ok(EditorWorkspace.inspectorWidth(1600)==420);
  ok(EditorWorkspace.Tab.values().length==6);
  for(EditorWorkspace.Tab t:EditorWorkspace.Tab.values())ok(EditorWorkspace.editKeyforms(t)==(t==EditorWorkspace.Tab.RIG));
  System.out.println("Tablet workspace breakpoint, inspector width and rig edit gating passed");
 }
}
