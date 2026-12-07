package com.sbr.avatar;
/** Explicit navigation key for local projects, never a file path. */
final class ProjectSelection {
 private ProjectSelection(){}
 static boolean valid(String id){return id!=null&&id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
}
