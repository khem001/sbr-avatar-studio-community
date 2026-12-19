package com.sbr.avatar;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Process-death recovery for owner restore. Only paths in a private prepared journal
 * may be rolled back. Same-filesystem atomic directory rename is the commit point. */
final class WorkspaceRestoreJournal {
 static final String PREFIX=".workspace-restore-", CLEAN=".workspace-restore-cleanup-";
 private static final String PLAN=".restore-plan-v1";
 interface Metadata {void remove(List<String> models)throws IOException;}
 static File[] children(File dir)throws IOException{
  File[] rows=dir.listFiles();if(rows==null)throw new IOException("Cannot list restore directory");return rows;
 }
 private static File checked(File root,String name)throws IOException{
  File f=new File(root,name).getAbsoluteFile();
  if(!f.getCanonicalFile().equals(f)||Files.isSymbolicLink(f.toPath()))throw new IOException("Invalid restore path");return f;
 }
 static boolean allowed(String path){
  return path.startsWith("models/")&&WorkspaceBackup.allowed(path)||WorkspaceBackup.ikiSource(path)||path.equals("iki-rig-draft-v1")
   ||path.matches("(creator-projects-v1|rig-drafts-v1|rig-texture-projects-v2)/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
 }
 private static void validStage(File root,File stage)throws IOException{
  if(!stage.getAbsoluteFile().equals(checked(root,stage.getName()))||!stage.getName().startsWith(PREFIX)||stage.getName().startsWith(CLEAN)||!stage.isDirectory())throw new IOException("Invalid restore stage");
 }
 static void move(File from,File to)throws IOException{
  if(!from.exists()||to.exists()||!from.getCanonicalFile().equals(from.getAbsoluteFile())||!to.getCanonicalFile().equals(to.getAbsoluteFile()))throw new IOException("Restore move conflict");
  Files.move(from.toPath(),to.toPath(),StandardCopyOption.ATOMIC_MOVE);
 }
 static void prepare(File root,File stage,List<String> paths)throws IOException{
  validStage(root,stage);if(paths.size()>WorkspaceBackup.MAX_ENTRIES||new HashSet<>(paths).size()!=paths.size())throw new IOException("Restore plan limit");
  for(String p:paths){if(!allowed(p)||!checked(stage,p).exists()||checked(root,p).exists())throw new IOException("Restore plan conflict");}
  File tmp=checked(stage,PLAN+".tmp"),dest=checked(stage,PLAN);
  if(dest.exists()||!tmp.createNewFile())throw new IOException("Restore journal exists");
  byte[] plan=("SBR-RESTORE/1\n"+String.join("\n",paths)+(paths.isEmpty()?"":"\n")).getBytes(StandardCharsets.UTF_8);
  if(plan.length>WorkspaceBackup.MAX_MANIFEST){Files.deleteIfExists(tmp.toPath());throw new IOException("Restore plan metadata limit");}
  try(FileOutputStream out=new FileOutputStream(tmp)){out.write(plan);out.getFD().sync();}
  move(tmp,dest);
 }
 private static List<String> read(File stage)throws IOException{
  File file=checked(stage,PLAN);if(!file.isFile()||file.length()>WorkspaceBackup.MAX_MANIFEST)throw new IOException("Invalid restore journal");
  List<String> lines=Files.readAllLines(file.toPath(),StandardCharsets.UTF_8);
  if(lines.isEmpty()||!"SBR-RESTORE/1".equals(lines.remove(0))||lines.size()>WorkspaceBackup.MAX_ENTRIES||new HashSet<>(lines).size()!=lines.size())throw new IOException("Invalid restore journal");
  for(String path:lines)if(!allowed(path))throw new IOException("Invalid restore journal path");return lines;
 }
 static void deleteTree(File file)throws IOException{
  if(Files.isSymbolicLink(file.toPath())){Files.delete(file.toPath());return;}
  if(file.isDirectory())for(File child:children(file))deleteTree(child);
  Files.deleteIfExists(file.toPath());
 }
 /** Commit or completed rollback: journal becomes invisible in one atomic rename.
  * Cleanup failure leaves only a discardable private directory, never a pending transaction. */
 static void finish(File root,File stage)throws IOException{
  validStage(root,stage);File trash=checked(root,CLEAN+UUID.randomUUID());
  move(stage,trash);try{deleteTree(trash);}catch(IOException ignored){}
 }
 static void rollback(File root,File stage,Metadata metadata)throws IOException{
  validStage(root,stage);File journal=checked(stage,PLAN);
  if(!journal.exists()){finish(root,stage);return;}
  List<String> paths=read(stage),models=new ArrayList<>();
  Collections.reverse(paths);
  for(String path:paths){
   File source=checked(stage,path),dest=checked(root,path);
   // A present source was not published or has already been rolled back.
   if(!source.exists()){
    if(!dest.exists())throw new IOException("Missing staged and published restore data");
    if(!source.getParentFile().isDirectory())throw new IOException("Missing staging parent");
    move(dest,source);
   }
   if(path.startsWith("models/"))models.add(path.substring(7));
  }
  metadata.remove(models);
  finish(root,stage);
 }
 static void recover(File root,Metadata metadata)throws IOException{
  for(File file:children(root)){
   String name=file.getName();
   if(name.startsWith(CLEAN)){
    if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))try{deleteTree(file);}catch(IOException ignored){}
   }else if(name.startsWith(PREFIX)){rollback(root,file,metadata);}
  }
 }
}
